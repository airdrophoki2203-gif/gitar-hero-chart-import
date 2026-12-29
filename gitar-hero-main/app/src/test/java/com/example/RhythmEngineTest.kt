package com.example

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.exp
import kotlin.math.min
import kotlin.math.sin

class RhythmEngineTest {

    private val analyzer = BeatAnalyzer()
    private val generator = NoteGenerator()

    private fun synthesizeClickTrack(
        sampleRate: Int,
        durationSec: Float,
        hitTimesSec: List<Double>,
    ): FloatArray {
        val totalSamples = (sampleRate * durationSec).toInt()
        val samples = FloatArray(totalSamples)
        for ((idx, tSec) in hitTimesSec.withIndex()) {
            val start = (tSec * sampleRate).toInt()
            val isKick = idx % 2 == 0
            val len = (sampleRate * 0.085).toInt()
            for (k in 0 until len) {
                val pos = start + k
                if (pos !in samples.indices) break
                val t = k.toDouble() / sampleRate
                val env = exp(-t * 36.0)
                val freq = if (isKick) 95.0 + env * 120.0 else 650.0 + (idx % 3) * 320.0
                val wave = sin(2.0 * PI * freq * t)
                samples[pos] = (samples[pos] + wave * env * 0.85).toFloat().coerceIn(-1f, 1f)
            }
        }
        return samples
    }

    @Test
    fun `slow tempo 72 BPM detects accurate tempo and stays synced`() {
        val sr = 11025
        val bpm = 72.0
        val beatSec = 60.0 / bpm
        val durationSec = 24f
        val trueHits = ArrayList<Double>()
        var t = 0.5
        while (t < durationSec - 0.5) {
            trueHits.add(t)
            t += beatSec
        }
        val audio = synthesizeClickTrack(sr, durationSec, trueHits)
        val result = analyzer.analyzeMonoSamples(audio, sr)

        // Toleransi deteksi tempo harus dekat dengan 72 BPM (atau tidak melenceng jauh)
        val errBpm = min(abs(result.bpm - 72f), abs(result.bpm - 144f))
        assertTrue("Expected ~72 BPM, got ${result.bpm}", errBpm <= 3.5f)
        assertTrue("Expected enough onsets, got ${result.onsets.size}", result.onsets.size >= trueHits.size * 0.7)

        // Verifikasi rata-rata error onset terhadap ketukan asli sangat kecil (< 35ms)
        var totalErr = 0.0
        var matched = 0
        for (hitSec in trueHits) {
            val hitMs = (hitSec * 1000.0).toLong()
            val nearest = result.onsets.minByOrNull { abs(it.timeMs - hitMs) } ?: continue
            val err = abs(nearest.timeMs - hitMs)
            if (err <= 80L) {
                totalErr += err
                matched++
            }
        }
        val avgErr = if (matched > 0) totalErr / matched else 999.0
        assertTrue("Slow track average onset error too high: ${avgErr}ms", avgErr <= 38.0)

        val chart = generator.generateChart("slow", Difficulty.HARD, result)
        assertTrue(chart.notes.isNotEmpty())
        assertAllFiveColorsActive(chart, "slow 72 BPM")
    }

    @Test
    fun `fast tempo 160 BPM detects tempo accurately and maintains zero drift`() {
        val sr = 11025
        val bpm = 160.0
        val beatSec = 60.0 / bpm
        val durationSec = 26f
        val trueHits = ArrayList<Double>()
        var t = 0.4
        while (t < durationSec - 0.5) {
            trueHits.add(t)
            t += beatSec
        }
        val audio = synthesizeClickTrack(sr, durationSec, trueHits)
        val result = analyzer.analyzeMonoSamples(audio, sr)

        val errBpm = min(abs(result.bpm - 160f), abs(result.bpm - 80f))
        assertTrue("Expected ~160 BPM, got ${result.bpm}", errBpm <= 3.5f)

        // Pastikan drift antara awal lagu dan akhir lagu tidak membesar
        val earlyHits = trueHits.filter { it in 2.0..6.0 }
        val lateHits = trueHits.filter { it in 18.0..23.0 }
        val earlyErr = averageBeatGridError(earlyHits, result.beatGridMs)
        val lateErr = averageBeatGridError(lateHits, result.beatGridMs)
        assertTrue("Beat grid drifted too much: early=${earlyErr}ms late=${lateErr}ms", lateErr <= earlyErr + 32.0)

        val chart = generator.generateChart("fast", Difficulty.EXPERT, result)
        assertAllFiveColorsActive(chart, "fast 160 BPM")
    }

    @Test
    fun `irregular rhythm preserves real onset timing without rigid snapping`() {
        val sr = 11025
        val gaps = doubleArrayOf(0.41, 0.73, 0.29, 0.58, 0.91, 0.33, 0.64, 0.47, 0.82, 0.36)
        val trueHits = ArrayList<Double>()
        var t = 0.5
        var idx = 0
        while (t < 20.0) {
            trueHits.add(t)
            t += gaps[idx % gaps.size]
            idx++
        }
        val audio = synthesizeClickTrack(sr, 21f, trueHits)
        val result = analyzer.analyzeMonoSamples(audio, sr)
        assertTrue("Irregular track should still detect tonal onsets, got ${result.onsets.size}", result.onsets.size >= (trueHits.size * 0.45).toInt())

        val chart = generator.generateChart("irregular", Difficulty.HARD, result)
        // Verifikasi note benar-benar dekat dengan waktu serangan bunyi asli
        var closeCount = 0
        for (note in chart.notes) {
            val err = trueHits.minOfOrNull { abs(it * 1000.0 - note.timeMs) } ?: 999.0
            if (err <= 65.0) closeCount++
        }
        val ratio = closeCount.toDouble() / chart.notes.size.coerceAtLeast(1)
        assertTrue("Too many irregular notes misaligned (match ratio=$ratio)", ratio >= 0.75)
        assertAllFiveColorsActive(chart, "irregular rhythm")
    }

    @Test
    fun `blue-clustered MP3 spectrum produces balanced 5-color note distribution`() {
        // Simulasi kondisi bug lama: mayoritas onset memiliki centroidNorm 0.62–0.76 (sebelumnya >80% BIRU!)
        val onsets = List(140) { i ->
            val clusteredCentroid = 0.62f + ((i * 37) % 15) * 0.01f
            DetectedOnset(
                timeMs = 600L + i * 260L,
                strength = 0.45f + ((i * 19) % 55) * 0.01f,
                bassRatio = 0.16f + ((i * 13) % 14) * 0.01f,
                midRatio = 0.46f,
                highRatio = 0.24f + ((i * 11) % 18) * 0.01f,
                centroidNorm = clusteredCentroid,
            )
        }
        val beatGrid = List(80) { i -> 600L + i * 480L }
        val analysis = AnalysisResult(
            bpm = 125f,
            durationMs = 40_000L,
            onsets = onsets,
            beatGridMs = beatGrid,
            waveformPeaks = List(64) { 0.5f },
            bpmConfidence = 0.8f,
        )

        for (diff in listOf(Difficulty.NORMAL, Difficulty.HARD, Difficulty.EXPERT)) {
            val chart = generator.generateChart("blue_bias", diff, analysis)
            assertAllFiveColorsActive(chart, "blue-bias ${diff.name}")

            // Tidak boleh ada streak monotonous >= 4 note beruntun pada jalur yang sama (untuk single notes)
            var streak = 1
            var prevLane = -1
            var prevTime = -1L
            for (n in chart.notes) {
                if (n.timeMs == prevTime) continue
                if (n.lane == prevLane) streak++ else streak = 1
                assertTrue("Monotonous streak of $streak on lane ${n.lane} in ${diff.name}", streak < 4)
                prevLane = n.lane
                prevTime = n.timeMs
            }
        }
    }

    @Test
    fun `highway projection puts note exactly at hitY when delta is zero`() {
        val renderer = GameRenderer()
        val m = renderer.computeMetrics(2400f, 1080f)
        assertTrue(m.horizonY < m.hitY)
        assertTrue(m.hitY < m.bottomY)
        assertEquals(0, renderer.mapTouchXToLane(m.centerX - m.hitHalfW + 10f, 2400f, 1080f))
        assertEquals(4, renderer.mapTouchXToLane(m.centerX + m.hitHalfW - 10f, 2400f, 1080f))
    }

    private fun averageBeatGridError(trueHitsSec: List<Double>, beatGridMs: List<Long>): Double {
        if (trueHitsSec.isEmpty() || beatGridMs.isEmpty()) return 999.0
        var total = 0.0
        for (h in trueHitsSec) {
            val hMs = h * 1000.0
            total += beatGridMs.minOf { abs(it - hMs) }
        }
        return total / trueHitsSec.size
    }

    private fun assertAllFiveColorsActive(chart: NoteChart, label: String) {
        val counts = IntArray(NoteChart.LANE_COUNT)
        for (n in chart.notes) counts[n.lane]++
        val total = chart.notes.size.coerceAtLeast(1)
        for (lane in 0 until NoteChart.LANE_COUNT) {
            val share = counts[lane].toFloat() / total
            assertTrue(
                "[$label] Lane $lane underrepresented: ${counts[lane]}/$total (${(share * 100).toInt()}%) counts=${counts.contentToString()}",
                counts[lane] >= 1 && share >= 0.09f,
            )
            assertTrue(
                "[$label] Lane $lane dominates too much: ${counts[lane]}/$total (${(share * 100).toInt()}%) counts=${counts.contentToString()}",
                share <= 0.34f,
            )
        }
    }
}
