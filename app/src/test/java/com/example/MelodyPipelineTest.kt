package com.example

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.exp
import kotlin.math.sin
import kotlin.math.tanh

/**
 * Pengujian pipeline deteksi melodi v6 secara menyeluruh untuk skenario dunia nyata:
 * 1. Lagu piano solo tanpa drum (top-voice akurat, 100% melodi, tanpa not palsu).
 * 2. Lagu melodi terompet (harmonik brass kuat, serangan napas lebih halus).
 * 3. Lagu gitar dengan intro melodi lembut (-22 dBFS) lalu reff/chorus keras full band.
 * 4. Lagu dengan interlude piano/gitar pelan di antara dua bagian keras.
 * 5. Dinamika melodi cepat, lambat, nada panjang (sustain/hold), dan jeda hening.
 * 6. Full band dengan vokal sintetis (formant lead), bass pengiring, chord, dan drum —
 *    plus verifikasi `ChartValidator` & kelengkapan `AudioDebugData` (spektrogram, kontur, confidence).
 * 7. Bass melodis solo (82–165 Hz) tanpa instrumen lead di atasnya.
 */
class MelodyPipelineTest {

    private val analyzer = BeatAnalyzer()
    private val generator = NoteGenerator()
    private val sr = 11025

    private fun addPiano(out: FloatArray, startSec: Double, freqHz: Double, durSec: Double, amp: Double = 0.65, decay: Double = 3.0) {
        val start = (startSec * sr).toInt()
        val len = (durSec * sr).toInt()
        var phase = 0.0
        for (i in 0 until len) {
            val pos = start + i
            if (pos !in out.indices) break
            val t = i.toDouble() / sr
            phase += 2.0 * PI * freqHz / sr
            val env = (t / 0.006).coerceAtMost(1.0) * exp(-t * decay)
            val tone = sin(phase) * 0.62 + sin(phase * 2.0) * 0.24 + sin(phase * 3.0) * 0.10 + sin(phase * 4.0) * 0.04
            out[pos] = (out[pos] + tone * env * amp).toFloat().coerceIn(-1f, 1f)
        }
    }

    private fun addGuitar(out: FloatArray, startSec: Double, freqHz: Double, durSec: Double, amp: Double = 0.65, decay: Double = 3.8) {
        val start = (startSec * sr).toInt()
        val len = (durSec * sr).toInt()
        var phase = 0.0
        for (i in 0 until len) {
            val pos = start + i
            if (pos !in out.indices) break
            val t = i.toDouble() / sr
            phase += 2.0 * PI * freqHz / sr
            val env = (t / 0.008).coerceAtMost(1.0) * exp(-t * decay)
            val tone = tanh((sin(phase) * 0.55 + sin(phase * 2.0) * 0.34 + sin(phase * 3.0) * 0.22) * 2.2)
            out[pos] = (out[pos] + tone * env * amp).toFloat().coerceIn(-1f, 1f)
        }
    }

    private fun addSustainedLeadGuitar(out: FloatArray, startSec: Double, freqHz: Double, durSec: Double, amp: Double = 0.62) {
        val start = (startSec * sr).toInt()
        val len = (durSec * sr).toInt()
        var phase = 0.0
        for (i in 0 until len) {
            val pos = start + i
            if (pos !in out.indices) break
            val t = i.toDouble() / sr
            val vib = 1.0 + sin(2.0 * PI * 5.0 * t) * 0.004 * (t / 0.2).coerceAtMost(1.0)
            phase += 2.0 * PI * freqHz * vib / sr
            val attack = (t / 0.010).coerceAtMost(1.0)
            val release = ((durSec - t) / 0.06).coerceIn(0.0, 1.0)
            val body = 0.78 + 0.22 * exp(-t * 2.2)
            val tone = tanh((sin(phase) * 0.54 + sin(phase * 2.0) * 0.32 + sin(phase * 3.0) * 0.20) * 2.0)
            out[pos] = (out[pos] + tone * attack * release * body * amp).toFloat().coerceIn(-1f, 1f)
        }
    }

    private fun addTrumpet(out: FloatArray, startSec: Double, freqHz: Double, durSec: Double, amp: Double = 0.68) {
        val start = (startSec * sr).toInt()
        val len = (durSec * sr).toInt()
        var phase = 0.0
        for (i in 0 until len) {
            val pos = start + i
            if (pos !in out.indices) break
            val t = i.toDouble() / sr
            val vibrato = 1.0 + sin(2.0 * PI * 5.2 * t) * 0.005 * (t / 0.18).coerceAtMost(1.0)
            phase += 2.0 * PI * freqHz * vibrato / sr
            val attack = (t / 0.026).coerceAtMost(1.0)
            val release = ((durSec - t) / 0.04).coerceIn(0.0, 1.0)
            val tone = sin(phase) * 0.40 +
                sin(phase * 2.0) * 0.36 +
                sin(phase * 3.0) * 0.26 +
                sin(phase * 4.0) * 0.18 +
                sin(phase * 5.0) * 0.10
            out[pos] = (out[pos] + tone * attack * release * amp).toFloat().coerceIn(-1f, 1f)
        }
    }

    private fun addVocalLikeLead(out: FloatArray, startSec: Double, freqHz: Double, durSec: Double, amp: Double = 0.56) {
        val start = (startSec * sr).toInt()
        val len = (durSec * sr).toInt()
        var phase = 0.0
        for (i in 0 until len) {
            val pos = start + i
            if (pos !in out.indices) break
            val t = i.toDouble() / sr
            val vib = 1.0 + sin(2.0 * PI * 5.6 * t) * 0.007 * (t / 0.15).coerceAtMost(1.0)
            phase += 2.0 * PI * freqHz * vib / sr
            val attack = (t / 0.032).coerceAtMost(1.0)
            val release = ((durSec - t) / 0.05).coerceIn(0.0, 1.0)
            // Harmonik vokal / synth lead kaya formant di mid-high
            val tone = sin(phase) * 0.36 +
                sin(phase * 2.0) * 0.38 +
                sin(phase * 3.0) * 0.30 +
                sin(phase * 4.0) * 0.18 +
                sin(phase * 5.0) * 0.10
            out[pos] = (out[pos] + tone * attack * release * amp).toFloat().coerceIn(-1f, 1f)
        }
    }

    private fun addBass(out: FloatArray, startSec: Double, freqHz: Double, durSec: Double, amp: Double = 0.55) {
        val start = (startSec * sr).toInt()
        val len = (durSec * sr).toInt()
        var phase = 0.0
        for (i in 0 until len) {
            val pos = start + i
            if (pos !in out.indices) break
            val t = i.toDouble() / sr
            phase += 2.0 * PI * freqHz / sr
            val env = (t / 0.012).coerceAtMost(1.0) * exp(-t * 3.2)
            val tone = sin(phase) * 0.68 + sin(phase * 2.0) * 0.24 + sin(phase * 3.0) * 0.08
            out[pos] = (out[pos] + tone * env * amp).toFloat().coerceIn(-1f, 1f)
        }
    }

    private fun addKick(out: FloatArray, startSec: Double, amp: Double = 0.78) {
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

    private fun addSnare(out: FloatArray, startSec: Double, amp: Double = 0.56) {
        val start = (startSec * sr).toInt()
        val len = (0.12 * sr).toInt()
        var rng = 987654321L
        for (i in 0 until len) {
            val pos = start + i
            if (pos !in out.indices) break
            val t = i.toDouble() / sr
            val env = exp(-t * 34.0)
            rng = (rng * 1664525L + 1013904223L) and 0xFFFFFFFFL
            val noise = ((rng and 0xFFFF).toDouble() / 32768.0) - 1.0
            out[pos] = (out[pos] + noise * env * amp).toFloat().coerceIn(-1f, 1f)
        }
    }

    @Test
    fun `1 - solo piano without drums aligns tightly and validates 100 percent`() {
        val audio = FloatArray((12.0 * sr).toInt())
        val notes = listOf(
            0.60 to 523.3, 1.15 to 587.3, 1.70 to 659.3, 2.25 to 784.0,
            2.80 to 659.3, 3.35 to 587.3, 3.90 to 523.3, 4.45 to 440.0,
            5.00 to 493.9, 5.55 to 523.3, 6.10 to 659.3, 6.65 to 784.0,
            7.20 to 880.0, 7.75 to 784.0, 8.30 to 659.3, 8.85 to 587.3,
            9.40 to 523.3,
        )
        for ((t, hz) in notes) {
            addPiano(audio, t, hz, durSec = 0.48, amp = 0.68, decay = 3.2)
        }

        val analysis = analyzer.analyzeMonoSamples(audio, sr)
        val chart = generator.generateChart("pipe_piano", Difficulty.HARD, analysis)
        val report = generator.lastValidationReport
        assertNotNull("Expected ChartValidationReport to be generated", report)

        val melodyShare = chart.notes.count { it.source.isMelodic }.toDouble() / chart.notes.size.coerceAtLeast(1)
        assertTrue("Piano solo must be >=90% melodic, got $melodyShare", melodyShare >= 0.90)
        assertTrue("Piano solo should detect most notes, got ${chart.notes.size}/${notes.size}", chart.notes.size >= 13)
        assertTrue("ChartValidator alignment should be >=98%, got ${report!!.alignedPercent}%", report.alignedPercent >= 98f)
        assertTrue("Max timing error should be <=12ms, got ${report.maxTimingErrorMs}ms", report.maxTimingErrorMs <= 12L)
    }

    @Test
    fun `2 - trumpet melody without drums captures brass attacks and contour`() {
        val audio = FloatArray((10.5 * sr).toInt())
        val notes = listOf(
            0.50 to 392.0, 1.08 to 440.0, 1.66 to 493.9, 2.24 to 587.3,
            2.82 to 659.3, 3.40 to 784.0, 3.98 to 659.3, 4.56 to 587.3,
            5.14 to 493.9, 5.72 to 440.0, 6.30 to 523.3, 6.88 to 659.3,
            7.46 to 784.0, 8.04 to 659.3,
        )
        for ((t, hz) in notes) {
            addTrumpet(audio, t, hz, durSec = 0.46, amp = 0.72)
        }

        val analysis = analyzer.analyzeMonoSamples(audio, sr)
        val chart = generator.generateChart("pipe_trumpet", Difficulty.HARD, analysis)
        val report = generator.lastValidationReport!!

        var matched = 0
        for ((t, _) in notes) {
            if (chart.notes.any { abs(it.timeMs - (t * 1000.0).toLong()) <= 95L }) matched++
        }
        assertTrue("Trumpet should match >=10/${notes.size} notes, got $matched", matched >= 10)
        assertTrue("Trumpet must be melodic, melodyNotes=${report.melodyNotes}/${report.totalNotes}", report.melodyNotes + report.secondaryNotes >= 9)
        assertTrue("Alignment >=98%, got ${report.alignedPercent}%", report.alignedPercent >= 98f)
    }

    @Test
    fun `3 - quiet guitar intro (-22 dBFS) followed by loud full-band chorus keeps intro intact`() {
        val audio = FloatArray((18.0 * sr).toInt())
        // Intro sangat lembut (0.5s .. 6.2s) ~ amp 0.08 (-22 dBFS), TANPA drum!
        val introNotes = listOf(
            0.60 to 329.6, 1.25 to 392.0, 1.90 to 440.0, 2.55 to 493.9,
            3.20 to 440.0, 3.85 to 392.0, 4.50 to 329.6, 5.15 to 293.7,
        )
        for ((t, hz) in introNotes) {
            addGuitar(audio, t, hz, durSec = 0.56, amp = 0.085, decay = 3.0)
        }

        // Chorus keras full band (7.5s .. 16.5s) ~ amp 0.65 + bass + kick/snare berat!
        val chorusHz = doubleArrayOf(392.0, 440.0, 523.3, 587.3, 659.3, 587.3, 523.3, 440.0)
        var t = 7.60
        var i = 0
        while (t <= 16.20) {
            addGuitar(audio, t, chorusHz[i % chorusHz.size], durSec = 0.44, amp = 0.62, decay = 3.2)
            addBass(audio, t, if (i % 2 == 0) 98.0 else 110.0, durSec = 0.42, amp = 0.50)
            if (i % 2 == 0) addKick(audio, t + 0.22, amp = 0.78) else addSnare(audio, t + 0.22, amp = 0.48)
            t += 0.48
            i++
        }

        val analysis = analyzer.analyzeMonoSamples(audio, sr)
        val chart = generator.generateChart("pipe_quiet_intro", Difficulty.HARD, analysis)

        val introDetected = chart.notes.filter { it.timeMs in 400L..6000L && it.source.isMelodic }
        val chorusDetected = chart.notes.filter { it.timeMs in 7400L..16600L && it.source.isMelodic }

        assertTrue(
            "Quiet guitar intro (-22 dBFS) MUST NOT be dropped by loud chorus! Got ${introDetected.size}/${introNotes.size} intro notes (total notes=${chart.notes.size})",
            introDetected.size >= 5,
        )
        assertTrue(
            "Loud chorus with heavy kick/bass MUST keep guitar melody! Got ${chorusDetected.size} chorus melody notes",
            chorusDetected.size >= 11,
        )
    }

    @Test
    fun `4 - quiet piano interlude sandwiched between loud sections is never skipped`() {
        val audio = FloatArray((20.0 * sr).toInt())
        val loudHz = doubleArrayOf(392.0, 440.0, 523.3, 587.3, 659.3)

        // Bagian A keras (0.4 .. 5.8s)
        var t = 0.50
        var idx = 0
        while (t <= 5.50) {
            addGuitar(audio, t, loudHz[idx % loudHz.size], durSec = 0.42, amp = 0.68)
            addKick(audio, t + 0.23, amp = 0.75)
            t += 0.48
            idx++
        }

        // Interlude piano lembut (7.0 .. 12.6s) ~ amp 0.09 (-21 dBFS)
        val interludeTimes = listOf(7.20, 7.95, 8.70, 9.45, 10.20, 10.95, 11.70)
        val interludeHz = doubleArrayOf(523.3, 587.3, 659.3, 784.0, 659.3, 587.3, 523.3)
        for ((k, itSec) in interludeTimes.withIndex()) {
            addPiano(audio, itSec, interludeHz[k], durSec = 0.62, amp = 0.095, decay = 2.6)
        }

        // Bagian B keras lagi (13.6 .. 18.8s)
        t = 13.80
        idx = 0
        while (t <= 18.60) {
            addGuitar(audio, t, loudHz[idx % loudHz.size], durSec = 0.42, amp = 0.68)
            addSnare(audio, t + 0.23, amp = 0.52)
            t += 0.48
            idx++
        }

        val analysis = analyzer.analyzeMonoSamples(audio, sr)
        val chart = generator.generateChart("pipe_interlude", Difficulty.HARD, analysis)
        val report = generator.lastValidationReport!!

        val interludeNotes = chart.notes.filter { it.timeMs in 6900L..12500L && it.source.isMelodic }
        assertTrue(
            "Quiet interlude MUST be preserved! Got ${interludeNotes.size}/${interludeTimes.size} notes (sections=${report.sections.map { "${it.label}:${it.melodyNotes}" }})",
            interludeNotes.size >= 4,
        )
        assertTrue(
            "All 5 sections in ChartValidationReport should contain notes, got ${report.sections.map { "${it.label}:${it.melodyNotes + it.drumNotes}" }}",
            report.sections.all { it.melodyNotes + it.drumNotes >= 2 },
        )
    }

    @Test
    fun `5 - fast notes, slow notes, sustained hold notes, and silent pause stay truthful`() {
        val audio = FloatArray((16.0 * sr).toInt())

        // Cepat (0.5 .. 2.3s): interval 190ms
        val fastHz = doubleArrayOf(329.6, 392.0, 440.0, 493.9, 523.3, 587.3, 659.3, 587.3, 523.3)
        for (i in fastHz.indices) {
            addGuitar(audio, 0.50 + i * 0.19, fastHz[i], durSec = 0.16, amp = 0.68, decay = 6.5)
        }

        // Jeda hening total (2.7 .. 5.2s) -> HARUS 0 note palsu!

        // Nada panjang / sustain (5.6 .. 9.6s)
        addSustainedLeadGuitar(audio, 5.60, 440.0, durSec = 1.45, amp = 0.66)
        addSustainedLeadGuitar(audio, 7.60, 523.3, durSec = 1.45, amp = 0.66)

        // Lambat (10.2 .. 14.5s): interval ~1.0s
        val slowTimes = listOf(10.20, 11.20, 12.20, 13.20, 14.20)
        val slowHz = doubleArrayOf(392.0, 440.0, 493.9, 587.3, 659.3)
        for (i in slowTimes.indices) {
            addPiano(audio, slowTimes[i], slowHz[i], durSec = 0.72, amp = 0.68, decay = 2.6)
        }

        val analysis = analyzer.analyzeMonoSamples(audio, sr)
        val chart = generator.generateChart("pipe_dynamics", Difficulty.HARD, analysis)

        val fastNotes = chart.notes.filter { it.timeMs in 400L..2500L }
        val pauseNotes = chart.notes.filter { it.timeMs in 3000L..5100L }
        val holdNotes = chart.notes.filter { it.timeMs in 5400L..9400L && it.durationMs >= 260L }
        val slowNotes = chart.notes.filter { it.timeMs in 9900L..14800L }

        assertTrue("Fast section should yield tight notes (>=6), got ${fastNotes.size}", fastNotes.size >= 6)
        assertEquals("Silent pause MUST have ZERO phantom notes, got ${pauseNotes.size}", 0, pauseNotes.size)
        assertTrue("Sustained section should produce hold note(s), got ${chart.notes.filter { it.timeMs in 5400L..9400L }.map { "${it.timeMs}:dur=${it.durationMs}" }}", holdNotes.isNotEmpty())
        assertTrue("Slow section should follow actual 1s spacing (3..6 notes), got ${slowNotes.size}: ${slowNotes.map { "${it.timeMs}:${it.source}:${"%.0f".format(it.pitchHz)}" }}", slowNotes.size in 3..6)
    }

    @Test
    fun `6 - full band with vocal-like lead, chords, bass, drums produces valid debug data`() {
        val audio = FloatArray((15.0 * sr).toInt())
        val leadHz = doubleArrayOf(392.0, 440.0, 493.9, 587.3, 659.3, 587.3, 523.3, 493.9, 440.0, 523.3, 587.3, 659.3)
        var t = 0.50
        var i = 0
        while (t <= 13.50) {
            val hz = leadHz[i % leadHz.size]
            addVocalLikeLead(audio, t, hz, durSec = 0.44, amp = 0.54)
            // Chord pengiring lembut
            if (i % 4 == 0) {
                addPiano(audio, t, 196.0, durSec = 1.6, amp = 0.16, decay = 1.6)
                addPiano(audio, t, 246.9, durSec = 1.6, amp = 0.15, decay = 1.6)
                addPiano(audio, t, 293.7, durSec = 1.6, amp = 0.14, decay = 1.6)
            }
            // Bass & drum
            addBass(audio, t, 98.0 + (i % 3) * 12.0, durSec = 0.40, amp = 0.42)
            if (i % 2 == 0) addKick(audio, t + 0.24, amp = 0.68) else addSnare(audio, t + 0.24, amp = 0.44)
            t += 0.48
            i++
        }

        val analysis = analyzer.analyzeMonoSamples(audio, sr)
        val debug = analyzer.lastDebugData
        val chart = generator.generateChart("pipe_fullband", Difficulty.HARD, analysis)
        val report = generator.lastValidationReport

        assertNotNull("AudioDebugData must be populated", debug)
        assertNotNull("ChartValidationReport must be populated", report)
        assertTrue("Spectrogram cols must be > 40, got ${debug!!.spectrogramCols}", debug.spectrogramCols > 40)
        assertEquals("Spectrogram bands must match 24", MelodyDetector.DEBUG_SPEC_BANDS, debug.spectrogramBands)
        assertTrue("Pitch contour must have active melodic points", debug.contourPitchHz.count { it > 0f } >= 10)
        assertTrue("Confidence curve must contain high-confidence frames", (debug.contourConfidence.maxOrNull() ?: 0f) >= 0.40f)
        assertTrue("Alignment should be >=98%, got ${report!!.alignedPercent}%", report.alignedPercent >= 98f)

        val melodyRatio = chart.notes.count { it.source.isMelodic }.toDouble() / chart.notes.size.coerceAtLeast(1)
        assertTrue("Full band lead melody should stay dominant (>=0.70), got $melodyRatio", melodyRatio >= 0.70)
    }

    @Test
    fun `7 - solo melodic bassline (D2-E3) is detected instead of discarded`() {
        val audio = FloatArray((10.0 * sr).toInt())
        val bassNotes = listOf(
            0.50 to 82.4,  // E2
            1.10 to 98.0,  // G2
            1.70 to 110.0, // A2
            2.30 to 123.5, // B2
            2.90 to 146.8, // D3
            3.50 to 123.5, // B2
            4.10 to 110.0, // A2
            4.70 to 98.0,  // G2
            5.30 to 82.4,  // E2
            5.90 to 98.0,  // G2
            6.50 to 110.0, // A2
            7.10 to 146.8, // D3
        )
        for ((t, hz) in bassNotes) {
            addBass(audio, t, hz, durSec = 0.48, amp = 0.72)
        }

        val analysis = analyzer.analyzeMonoSamples(audio, sr)
        val chart = generator.generateChart("pipe_melodic_bass", Difficulty.HARD, analysis)
        val melodicCount = chart.notes.count { it.source.isMelodic }
        assertTrue(
            "Solo melodic bassline (82-147 Hz) should be detected as melodic notes, got $melodicCount/${chart.notes.size} total",
            melodicCount >= 6,
        )
    }
}
