package com.example

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.exp
import kotlin.math.sin
import kotlin.math.tanh

/**
 * Uji sinkronisasi melodi & timestamp pada SATU lagu lengkap (Intro -> Reff -> Interlude -> Jeda Hening),
 * sekaligus memverifikasi akurasi offset ms, kontur pitch pada 5 jalur, dan nol note palsu.
 */
class SyncAndMelodyAuditTest {

    private val analyzer = BeatAnalyzer()
    private val generator = NoteGenerator()
    private val sr = 11025

    private fun addPiano(out: FloatArray, startSec: Double, freqHz: Double, durSec: Double, amp: Double) {
        val start = (startSec * sr).toInt()
        val len = (durSec * sr).toInt()
        var phase = 0.0
        for (i in 0 until len) {
            val pos = start + i
            if (pos !in out.indices) break
            val t = i.toDouble() / sr
            phase += 2.0 * PI * freqHz / sr
            val attack = (t / 0.005).coerceAtMost(1.0)
            val release = ((durSec - t) / 0.025).coerceIn(0.0, 1.0)
            val env = attack * release * exp(-t * 2.8)
            val tone = sin(phase) * 0.62 + sin(phase * 2.0) * 0.24 + sin(phase * 3.0) * 0.10 + sin(phase * 4.0) * 0.04
            out[pos] = (out[pos] + tone * env * amp).toFloat().coerceIn(-1f, 1f)
        }
    }

    private fun addGuitar(out: FloatArray, startSec: Double, freqHz: Double, durSec: Double, amp: Double) {
        val start = (startSec * sr).toInt()
        val len = (durSec * sr).toInt()
        var phase = 0.0
        for (i in 0 until len) {
            val pos = start + i
            if (pos !in out.indices) break
            val t = i.toDouble() / sr
            phase += 2.0 * PI * freqHz / sr
            val attack = (t / 0.007).coerceAtMost(1.0)
            val release = ((durSec - t) / 0.030).coerceIn(0.0, 1.0)
            val env = attack * release * exp(-t * 3.0)
            val tone = tanh((sin(phase) * 0.56 + sin(phase * 2.0) * 0.32 + sin(phase * 3.0) * 0.20) * 2.0)
            out[pos] = (out[pos] + tone * env * amp).toFloat().coerceIn(-1f, 1f)
        }
    }

    private fun addSustainedTrumpet(out: FloatArray, startSec: Double, freqHz: Double, durSec: Double, amp: Double) {
        val start = (startSec * sr).toInt()
        val len = (durSec * sr).toInt()
        var phase = 0.0
        for (i in 0 until len) {
            val pos = start + i
            if (pos !in out.indices) break
            val t = i.toDouble() / sr
            val vib = 1.0 + sin(2.0 * PI * 5.0 * t) * 0.004 * (t / 0.2).coerceAtMost(1.0)
            phase += 2.0 * PI * freqHz * vib / sr
            val attack = (t / 0.022).coerceAtMost(1.0)
            val release = ((durSec - t) / 0.045).coerceIn(0.0, 1.0)
            val tone = sin(phase) * 0.42 + sin(phase * 2.0) * 0.34 + sin(phase * 3.0) * 0.24 + sin(phase * 4.0) * 0.14
            out[pos] = (out[pos] + tone * attack * release * amp).toFloat().coerceIn(-1f, 1f)
        }
    }

    private fun addKick(out: FloatArray, startSec: Double, amp: Double) {
        val start = (startSec * sr).toInt()
        val len = (0.14 * sr).toInt()
        var phase = 0.0
        for (i in 0 until len) {
            val pos = start + i
            if (pos !in out.indices) break
            val t = i.toDouble() / sr
            val env = exp(-t * 28.0)
            val freq = 52.0 + env * env * 115.0
            phase += 2.0 * PI * freq / sr
            out[pos] = (out[pos] + sin(phase) * env * amp).toFloat().coerceIn(-1f, 1f)
        }
    }

    private fun addBass(out: FloatArray, startSec: Double, freqHz: Double, durSec: Double, amp: Double) {
        val start = (startSec * sr).toInt()
        val len = (durSec * sr).toInt()
        var phase = 0.0
        for (i in 0 until len) {
            val pos = start + i
            if (pos !in out.indices) break
            val t = i.toDouble() / sr
            phase += 2.0 * PI * freqHz / sr
            val env = (t / 0.010).coerceAtMost(1.0) * ((durSec - t) / 0.025).coerceIn(0.0, 1.0) * exp(-t * 2.5)
            val tone = sin(phase) * 0.72 + sin(phase * 2.0) * 0.22 + sin(phase * 3.0) * 0.06
            out[pos] = (out[pos] + tone * env * amp).toFloat().coerceIn(-1f, 1f)
        }
    }

    @Test
    fun `single song audit - intro, reff, interlude, signed timing error, and pitch contour`() {
        val audio = FloatArray((23.0 * sr).toInt())

        // 1. INTRO (0.6..5.6s): piano lembut tanpa drum, nada lambat (1.0s)
        val introTruth = listOf(
            600L to 329.6, // E4
            1600L to 392.0, // G4
            2600L to 440.0, // A4
            3600L to 523.3, // C5
            4600L to 659.3, // E5
        )
        for ((ms, hz) in introTruth) {
            addPiano(audio, ms / 1000.0, hz, durSec = 0.72, amp = 0.11)
        }

        // 2. REFF (7.0..12.6s): gitar melodi cepat naik-turun + kick/bass keras (0.36s spasi!)
        val reffTruth = listOf(
            7000L to 293.7, // D4
            7360L to 329.6, // E4
            7720L to 392.0, // G4
            8080L to 440.0, // A4
            8440L to 523.3, // C5
            8800L to 587.3, // D5
            9160L to 659.3, // E5
            9520L to 587.3, // D5
            9880L to 523.3, // C5
            10240L to 440.0, // A4
            10600L to 392.0, // G4
            10960L to 329.6, // E4
            11320L to 392.0, // G4
            11680L to 440.0, // A4
            12040L to 523.3, // C5
        )
        for ((idx, pair) in reffTruth.withIndex()) {
            val (ms, hz) = pair
            addGuitar(audio, ms / 1000.0, hz, durSec = 0.30, amp = 0.68)
            addBass(audio, ms / 1000.0, 98.0 + (idx % 3) * 12.0, durSec = 0.32, amp = 0.42)
            if (idx % 2 == 0) addKick(audio, (ms + 180L) / 1000.0, amp = 0.72)
        }

        // 3. INTERLUDE (14.2..18.8s): terompet lembut bernada panjang (hold notes!)
        val interludeTruth = listOf(
            14200L to 440.0, // A4
            15700L to 523.3, // C5
            17200L to 587.3, // D5
        )
        for ((ms, hz) in interludeTruth) {
            addSustainedTrumpet(audio, ms / 1000.0, hz, durSec = 1.05, amp = 0.14)
        }

        // 4. OUTRO HENING (19.6..22.8s): tidak ada melodi -> WAJIB 0 note!

        val analysis = analyzer.analyzeMonoSamples(audio, sr)
        val chart = generator.generateChart("audit_song", Difficulty.HARD, analysis)

        fun evalSection(name: String, truth: List<Pair<Long, Double>>, range: LongRange): List<Long> {
            val errors = ArrayList<Long>()
            val secNotes = chart.notes.filter { it.timeMs in range }
            for ((tMs, _) in truth) {
                val nearest = secNotes.minByOrNull { abs(it.timeMs - tMs) }
                if (nearest != null && abs(nearest.timeMs - tMs) <= 75L) {
                    errors.add(nearest.timeMs - tMs)
                }
            }
            val meanSigned = if (errors.isNotEmpty()) errors.average() else 999.0
            val maxAbs = errors.maxOfOrNull { abs(it) } ?: 999L
            println("AUDIT [$name]: matched=${errors.size}/${truth.size}, totalNotes=${secNotes.size}, meanSignedErr=${"%.1f".format(meanSigned)}ms, maxAbsErr=${maxAbs}ms, notes=${secNotes.map { "${it.timeMs}:L${it.lane + 1}:${MelodyDetector.hzToNoteName(it.pitchHz)}:dur=${it.durationMs}:${it.source}" }}")
            return errors
        }

        val introErrs = evalSection("INTRO", introTruth, 300L..6000L)
        val reffErrs = evalSection("REFF", reffTruth, 6700L..12600L)
        val interludeErrs = evalSection("INTERLUDE", interludeTruth, 13900L..19200L)
        val silenceNotes = chart.notes.filter { it.timeMs in 19600L..22800L }

        assertTrue("Intro should match >=4/5 quiet piano notes, got ${introErrs.size}", introErrs.size >= 4)
        assertTrue("Reff should match >=12/15 guitar notes over kick/bass, got ${reffErrs.size}", reffErrs.size >= 12)
        assertTrue("Interlude should match >=2/3 quiet sustained trumpet notes, got ${interludeErrs.size}", interludeErrs.size >= 2)
        assertEquals("Silence outro MUST have 0 phantom notes, got ${silenceNotes.size}", 0, silenceNotes.size)

        // Pastikan rata-rata bias timing dekat 0 ms (<= 35 ms abs!)
        val allErrs = introErrs + reffErrs + interludeErrs
        val meanAbs = allErrs.map { abs(it) }.average()
        assertTrue("Mean absolute timing error must be <= 35ms, got $meanAbs ms", meanAbs <= 35.0)

        // Pastikan saat melodi REFF naik (D4 -> E5), jalur note juga naik ke kanan!
        val climbStart = chart.notes.filter { it.timeMs in 6950L..9250L && it.source.isMelodic }
        if (climbStart.size >= 4) {
            assertTrue(
                "Ascending melody (D4->E5) must climb lanes left-to-right! Got lanes=${climbStart.map { it.lane }}",
                climbStart.last().lane > climbStart.first().lane,
            )
        }

        // Pastikan setiap note di chart benar-benar memiliki timestamp yang cocok persis dengan onset analisis (0 ms drift)
        val report = generator.lastValidationReport!!
        assertEquals("All notes must come directly from real detected onsets (0ms shift)", 0L, report.maxTimingErrorMs)
        assertEquals(100f, report.alignedPercent, 0.01f)
    }

    @Test
    fun `hzToNoteName converts standard musical pitches accurately`() {
        assertEquals("A4", MelodyDetector.hzToNoteName(440f))
        assertEquals("C4", MelodyDetector.hzToNoteName(261.63f))
        assertEquals("E5", MelodyDetector.hzToNoteName(659.25f))
        assertEquals("G3", MelodyDetector.hzToNoteName(196.0f))
        assertEquals("—", MelodyDetector.hzToNoteName(0f))
    }
}
