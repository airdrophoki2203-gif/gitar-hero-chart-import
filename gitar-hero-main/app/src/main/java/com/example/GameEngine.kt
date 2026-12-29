package com.example

import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.sin

/**
 * Partikel efek neon pra-alokasi agar gameplay bebas GC stutter pada Helio G100 / 60-120Hz.
 */
class HitParticle {
    var active = false
    var x = 0f
    var y = 0f
    var vx = 0f
    var vy = 0f
    var life = 0f
    var maxLife = 1f
    var size = 4f
    var lane = 0
}

class ActiveNote(val note: Note) {
    var state: NoteHitState = NoteHitState.PENDING
    var holdProgressMs: Long = 0L
    var lastHoldScoreMs: Long = 0L
}

data class HudSnapshot(
    val score: Int = 0,
    val combo: Int = 0,
    val maxCombo: Int = 0,
    val multiplier: Int = 1,
    val accuracy: Float = 100f,
    val progress: Float = 0f,
    val elapsedMs: Long = 0L,
    val durationMs: Long = 0L,
    val perfectCount: Int = 0,
    val greatCount: Int = 0,
    val goodCount: Int = 0,
    val missCount: Int = 0,
    val lastJudgment: HitJudgment? = null,
    val judgmentPulseId: Long = 0L,
    val rockMeter: Float = 0.62f,
)

/**
 * Inti simulasi gameplay rhythm:
 * - Sinkronisasi presisi dengan waktu AudioEngine + audioOffsetMs
 * - Evaluasi Perfect / Great / Good / Miss & sustain hold ticks
 * - Manajemen combo, multiplier (1x–4x), akurasi, dan pool partikel
 */
class GameEngine(
    private val audioEngine: AudioEngine,
    private val settingsManager: SettingsManager,
) {
    var chart: NoteChart? = null
        private set

    var activeNotes: ArrayList<ActiveNote> = ArrayList()
        private set

    var currentSongTimeMs: Long = 0L
        private set

    var isPaused: Boolean = false
        private set

    var isRunning: Boolean = false
        private set

    var isFinished: Boolean = false
        private set

    // State visual tombol/efek yang dibaca langsung oleh GameRenderer tanpa alokasi Compose State per frame
    val laneHeld = BooleanArray(NoteChart.LANE_COUNT)
    val laneFlash = FloatArray(NoteChart.LANE_COUNT)      // 0..1 glow burst ketika kena note
    val lanePressAnim = FloatArray(NoteChart.LANE_COUNT)  // 0..1 depresi fret
    val laneRipple = FloatArray(NoteChart.LANE_COUNT)     // 0..1 shockwave ring
    val laneFlame = FloatArray(NoteChart.LANE_COUNT)      // 0..1 kobaran api saat hit/hold
    val particles = Array(MAX_PARTICLES) { HitParticle() }
    private var particleCursor = 0

    // Statistik skor
    var score = 0
        private set
    var combo = 0
        private set
    var maxCombo = 0
        private set
    var multiplier = 1
        private set
    var perfectCount = 0
        private set
    var greatCount = 0
        private set
    var goodCount = 0
        private set
    var missCount = 0
        private set

    var lastJudgment: HitJudgment? = null
        private set
    var lastJudgmentTimeSec: Float = 0f
        private set
    var judgmentPulseId: Long = 0L
        private set
    var globalTimeSec: Float = 0f
        private set
    var overdriveGlow: Float = 0f
        private set
    var screenShake: Float = 0f
        private set
    var rockMeter: Float = 0.62f
        private set
    var rockMeterDisplay: Float = 0.62f
        private set
    var perfectFlash: Float = 0f
        private set
    var missFlash: Float = 0f
        private set
    var comboMilestonePulse: Float = 0f
        private set

    private var scanStartIdx = 0
    private var lastFrameNanos = 0L
    private var totalAccuracyWeight = 0f
    private var judgedCount = 0

    fun loadChart(newChart: NoteChart) {
        chart = newChart
        activeNotes = ArrayList(newChart.notes.size)
        for (n in newChart.notes) {
            activeNotes.add(ActiveNote(n))
        }
        resetState()
    }

    fun resetState() {
        scanStartIdx = 0
        currentSongTimeMs = 0L
        isPaused = false
        isRunning = false
        isFinished = false
        score = 0
        combo = 0
        maxCombo = 0
        multiplier = 1
        perfectCount = 0
        greatCount = 0
        goodCount = 0
        missCount = 0
        totalAccuracyWeight = 0f
        judgedCount = 0
        lastJudgment = null
        lastJudgmentTimeSec = -10f
        overdriveGlow = 0f
        screenShake = 0f
        rockMeter = 0.62f
        rockMeterDisplay = 0.62f
        perfectFlash = 0f
        missFlash = 0f
        comboMilestonePulse = 0f
        lastFrameNanos = 0L

        for (an in activeNotes) {
            an.state = NoteHitState.PENDING
            an.holdProgressMs = 0L
            an.lastHoldScoreMs = 0L
        }
        for (i in 0 until NoteChart.LANE_COUNT) {
            laneHeld[i] = false
            laneFlash[i] = 0f
            lanePressAnim[i] = 0f
            laneRipple[i] = 0f
            laneFlame[i] = 0f
        }
        for (p in particles) p.active = false
    }

    fun start() {
        isRunning = true
        isPaused = false
        isFinished = false
        audioEngine.play()
        lastFrameNanos = System.nanoTime()
    }

    fun pause() {
        if (!isRunning || isPaused) return
        isPaused = true
        audioEngine.pause()
    }

    fun resume() {
        if (!isRunning || !isPaused) return
        isPaused = false
        audioEngine.play()
        lastFrameNanos = System.nanoTime()
    }

    fun stop() {
        isRunning = false
        isPaused = false
        audioEngine.pause()
    }

    fun markFinished() {
        isFinished = true
        isRunning = false
        isPaused = false
    }

    fun getAccuracyPercent(): Float {
        if (judgedCount == 0) return 100f
        return ((totalAccuracyWeight / judgedCount) * 100f).coerceIn(0f, 100f)
    }

    fun getProgress(): Float {
        val total = chart?.durationMs?.coerceAtLeast(1L) ?: 1L
        return (currentSongTimeMs.toFloat() / total).coerceIn(0f, 1f)
    }

    fun snapshotHud(): HudSnapshot = HudSnapshot(
        score = score,
        combo = combo,
        maxCombo = maxCombo,
        multiplier = multiplier,
        accuracy = getAccuracyPercent(),
        progress = getProgress(),
        elapsedMs = currentSongTimeMs.coerceAtLeast(0L),
        durationMs = chart?.durationMs ?: 0L,
        perfectCount = perfectCount,
        greatCount = greatCount,
        goodCount = goodCount,
        missCount = missCount,
        lastJudgment = lastJudgment,
        judgmentPulseId = judgmentPulseId,
        rockMeter = rockMeterDisplay,
    )

    fun update(nowNanos: Long) {
        val dt = if (lastFrameNanos == 0L) {
            1f / 60f
        } else {
            ((nowNanos - lastFrameNanos) / 1_000_000_000.0).toFloat().coerceIn(0.001f, 0.05f)
        }
        lastFrameNanos = nowNanos
        globalTimeSec += dt

        // Update animasi visual halus bahkan saat jeda / transisi
        val flashDecay = dt * 4.5f
        val rippleDecay = dt * 3.1f
        val flameDecay = dt * 2.4f
        for (i in 0 until NoteChart.LANE_COUNT) {
            laneFlash[i] = (laneFlash[i] - flashDecay).coerceAtLeast(0f)
            laneRipple[i] = (laneRipple[i] - rippleDecay).coerceAtLeast(0f)
            laneFlame[i] = (laneFlame[i] - flameDecay).coerceAtLeast(0f)
            val targetPress = if (laneHeld[i]) 1f else 0f
            lanePressAnim[i] += (targetPress - lanePressAnim[i]) * (dt * 24f).coerceAtMost(1f)
        }
        screenShake = (screenShake - dt * 5f).coerceAtLeast(0f)
        perfectFlash = (perfectFlash - dt * 3.8f).coerceAtLeast(0f)
        missFlash = (missFlash - dt * 2.9f).coerceAtLeast(0f)
        comboMilestonePulse = (comboMilestonePulse - dt * 1.9f).coerceAtLeast(0f)
        rockMeterDisplay += (rockMeter - rockMeterDisplay) * (dt * 6f).coerceAtMost(1f)
        val targetOverdrive = if (multiplier >= 3) ((multiplier - 2) * 0.5f) else 0f
        overdriveGlow += (targetOverdrive - overdriveGlow) * (dt * 4f).coerceAtMost(1f)
        updateParticles(dt)

        if (!isRunning || isPaused || isFinished) return

        val c = chart ?: return
        // Sinkronisasi audio + kompensasi offset (offset positif menunda note agar pas dengan speaker BT)
        val rawPos = audioEngine.getPositionMs()
        currentSongTimeMs = rawPos - settingsManager.audioOffsetMs

        val missWindow = c.difficulty.missWindowMs

        // Perbarui pointer awal scan agar pencarian note O(1) amortized
        while (scanStartIdx < activeNotes.size) {
            val an = activeNotes[scanStartIdx]
            val endMs = an.note.timeMs + an.note.durationMs
            if (an.state == NoteHitState.HIT || an.state == NoteHitState.MISSED) {
                if (endMs + 250L < currentSongTimeMs) {
                    scanStartIdx++
                    continue
                }
            }
            break
        }

        // Cek note yang terlewat & update sustain hold
        var idx = scanStartIdx
        while (idx < activeNotes.size) {
            val an = activeNotes[idx]
            val n = an.note
            if (n.timeMs > currentSongTimeMs + 400L) break

            if (an.state == NoteHitState.PENDING && currentSongTimeMs - n.timeMs > missWindow) {
                an.state = NoteHitState.MISSED
                registerJudgment(HitJudgment.MISS, n.lane)
            } else if (an.state == NoteHitState.HOLDING) {
                if (laneHeld[n.lane]) {
                    an.holdProgressMs = (currentSongTimeMs - n.timeMs).coerceIn(0L, n.durationMs)
                    laneFlash[n.lane] = maxOf(laneFlash[n.lane], 0.58f)
                    laneFlame[n.lane] = maxOf(laneFlame[n.lane], 0.92f)
                    if (currentSongTimeMs - an.lastHoldScoreMs >= 80L) {
                        an.lastHoldScoreMs = currentSongTimeMs
                        score += 18 * multiplier
                        rockMeter = (rockMeter + 0.008f).coerceAtMost(1f)
                    }
                    if (currentSongTimeMs >= n.timeMs + n.durationMs) {
                        an.state = NoteHitState.HIT
                        score += 60 * multiplier
                        spawnParticles(n.lane, 8)
                    }
                } else {
                    // Lepas sustain sebelum selesai
                    an.state = NoteHitState.HIT
                }
            }
            idx++
        }
    }

    fun onLaneDown(lane: Int) {
        if (lane !in 0 until NoteChart.LANE_COUNT) return
        laneHeld[lane] = true
        if (!isRunning || isPaused || isFinished) return

        val c = chart ?: return
        val diff = c.difficulty

        var bestIdx = -1
        var bestAbsDelta = Long.MAX_VALUE

        var i = scanStartIdx
        while (i < activeNotes.size) {
            val an = activeNotes[i]
            val n = an.note
            val delta = n.timeMs - currentSongTimeMs
            if (delta > diff.missWindowMs) break
            if (n.lane == lane && an.state == NoteHitState.PENDING) {
                val absDelta = abs(delta)
                if (absDelta <= diff.missWindowMs && absDelta < bestAbsDelta) {
                    bestAbsDelta = absDelta
                    bestIdx = i
                }
            }
            i++
        }

        if (bestIdx >= 0) {
            val an = activeNotes[bestIdx]
            val judgment = when {
                bestAbsDelta <= diff.perfectWindowMs -> HitJudgment.PERFECT
                bestAbsDelta <= diff.greatWindowMs -> HitJudgment.GREAT
                bestAbsDelta <= diff.goodWindowMs -> HitJudgment.GOOD
                else -> HitJudgment.MISS
            }
            if (judgment == HitJudgment.MISS) {
                an.state = NoteHitState.MISSED
                registerJudgment(HitJudgment.MISS, lane)
            } else {
                if (an.note.durationMs >= 220L) {
                    an.state = NoteHitState.HOLDING
                    an.lastHoldScoreMs = currentSongTimeMs
                } else {
                    an.state = NoteHitState.HIT
                }
                registerJudgment(judgment, lane)
            }
        } else {
            // Umpan balik visual ringan saat menekan tombol kosong (tanpa menghukum berlebihan di Easy)
            laneRipple[lane] = maxOf(laneRipple[lane], 0.35f)
        }
    }

    fun onLaneUp(lane: Int) {
        if (lane !in 0 until NoteChart.LANE_COUNT) return
        laneHeld[lane] = false
    }

    private fun registerJudgment(judgment: HitJudgment, lane: Int) {
        judgedCount++
        totalAccuracyWeight += judgment.accuracyWeight
        lastJudgment = judgment
        lastJudgmentTimeSec = globalTimeSec
        judgmentPulseId++

        when (judgment) {
            HitJudgment.PERFECT -> {
                perfectCount++
                combo++
                multiplier = computeMultiplier(combo)
                score += judgment.baseScore * multiplier
                rockMeter = (rockMeter + 0.045f).coerceAtMost(1f)
                laneFlash[lane] = 1f
                laneRipple[lane] = 1f
                laneFlame[lane] = 1f
                perfectFlash = maxOf(perfectFlash, 0.28f)
                spawnParticles(lane, 14)
                screenShake = maxOf(screenShake, 0.25f)
                if (combo == 10 || combo == 20 || combo == 30 || (combo > 30 && combo % 25 == 0)) {
                    comboMilestonePulse = 1f
                }
            }
            HitJudgment.GREAT -> {
                greatCount++
                combo++
                multiplier = computeMultiplier(combo)
                score += judgment.baseScore * multiplier
                rockMeter = (rockMeter + 0.028f).coerceAtMost(1f)
                laneFlash[lane] = 0.85f
                laneRipple[lane] = 0.82f
                laneFlame[lane] = 0.86f
                spawnParticles(lane, 9)
            }
            HitJudgment.GOOD -> {
                goodCount++
                combo++
                multiplier = computeMultiplier(combo)
                score += judgment.baseScore * multiplier
                rockMeter = (rockMeter + 0.012f).coerceAtMost(1f)
                laneFlash[lane] = 0.6f
                laneRipple[lane] = 0.6f
                laneFlame[lane] = 0.65f
                spawnParticles(lane, 5)
            }
            HitJudgment.MISS -> {
                missCount++
                combo = 0
                multiplier = 1
                missFlash = maxOf(missFlash, 0.42f)
                rockMeter = (rockMeter - 0.075f).coerceAtLeast(0.05f)
                screenShake = maxOf(screenShake, 0.5f)
            }
        }
        if (combo > maxCombo) maxCombo = combo
    }

    private fun computeMultiplier(currentCombo: Int): Int = when {
        currentCombo >= 30 -> 4
        currentCombo >= 20 -> 3
        currentCombo >= 10 -> 2
        else -> 1
    }

    private fun spawnParticles(lane: Int, count: Int) {
        for (i in 0 until count) {
            val p = particles[particleCursor]
            particleCursor = (particleCursor + 1) % MAX_PARTICLES
            val angle = ((i.toFloat() / count) * Math.PI * 2.0 + globalTimeSec * 3.1).toFloat()
            val speed = 0.22f + (i % 4) * 0.14f
            p.active = true
            p.lane = lane
            p.x = 0f // Relatif terhadap pusat tombol receptor jalur ini
            p.y = 0f
            p.vx = cos(angle) * speed
            p.vy = sin(angle) * speed - 0.35f
            p.life = 0f
            p.maxLife = 0.28f + (i % 3) * 0.10f
            p.size = 4f + (i % 3) * 2.5f
        }
    }

    private fun updateParticles(dt: Float) {
        for (p in particles) {
            if (!p.active) continue
            p.life += dt
            if (p.life >= p.maxLife) {
                p.active = false
            } else {
                p.x += p.vx * dt * 260f
                p.y += p.vy * dt * 260f
                p.vy += dt * 1.4f
            }
        }
    }

    companion object {
        private const val MAX_PARTICLES = 120
    }
}
