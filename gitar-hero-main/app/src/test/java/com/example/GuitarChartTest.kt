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
 * Pengujian menyeluruh sistem deteksi Guitar-First & Drum-Fallback pada 6 skenario nyata:
 * 1. Gitar elektrik dominan + drum bermain bersamaan (drum wajib disupresi!).
 * 2. Gitar akustik petikan bersih dengan variasi pitch.
 * 3. Riff gitar rock cepat (jarak pendek 150–190ms).
 * 4. Petikan lambat bernada panjang (hold/sustain) vs pendek (staccato).
 * 5. Bagian instrumental drum saja tanpa gitar (fallback DRUM aktif).
 * 6. Jeda/hening gitar di tengah lagu (bagian kosong tidak diisi note palsu!).
 */
class GuitarChartTest {

    private val analyzer = BeatAnalyzer()
    private val generator = NoteGenerator()
    private val sr = 11025

    private fun addGuitarPluck(
        out: FloatArray,
        startSec: Double,
        freqHz: Double,
        decayRate: Double,
        durSec: Double,
        overdrive: Boolean = false,
        amp: Double = 0.72,
    ) {
        val start = (startSec * sr).toInt()
        val len = (durSec * sr).toInt()
        var phase = 0.0
        for (i in 0 until len) {
            val pos = start + i
            if (pos !in out.indices) break
            val t = i.toDouble() / sr
            phase += 2.0 * PI * freqHz / sr
            // Attack petikan tajam lalu dering harmonik senar gitar
            val attack = (t / 0.008).coerceAtMost(1.0)
            val env = attack * exp(-t * decayRate)
            var tone = sin(phase) * 0.55 +
                sin(phase * 2.0) * 0.34 +
                sin(phase * 3.0) * 0.22 +
                sin(phase * 4.0) * 0.14
            if (overdrive) {
                tone = tanh(tone * 2.3)
            }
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

    private fun addSnare(out: FloatArray, startSec: Double, amp: Double = 0.58) {
        val start = (startSec * sr).toInt()
        val len = (0.12 * sr).toInt()
        var rng = 9876543L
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
    fun `electric guitar dominant suppresses overlapping offbeat drums`() {
        val audio = FloatArray((12.0 * sr).toInt())
        val guitarTimes = listOf(0.50, 1.10, 1.70, 2.30, 2.90, 3.50, 4.10, 4.70, 5.30, 5.90, 6.50, 7.10, 7.70, 8.30, 8.90, 9.50)
        val guitarPitches = listOf(164.8, 196.0, 220.0, 246.9, 293.7, 329.6, 293.7, 246.9)
        for ((idx, t) in guitarTimes.withIndex()) {
            addGuitarPluck(audio, t, guitarPitches[idx % guitarPitches.size], decayRate = 4.2, durSec = 0.50, overdrive = true, amp = 0.78)
        }
        // Tambahkan kick drum di sela-sela waktu yang TIDAK dipetik gitar!
        for (k in 0..18) {
            val drumT = 0.80 + k * 0.60
            if (drumT < 10.5) addKick(audio, drumT, amp = 0.68)
        }

        val analysis = analyzer.analyzeMonoSamples(audio, sr)
        val guitarDetected = analysis.onsets.filter { it.source.isMelodic }
        assertTrue("Expected electric guitar plucks detected, got ${guitarDetected.size}", guitarDetected.size >= 10)

        // Sebagian besar event di chart harus bertipe melodi (bukan drum duplikat!)
        val chart = generator.generateChart("elec_dom", Difficulty.HARD, analysis)
        val guitarRatio = chart.notes.count { it.source.isMelodic }.toDouble() / chart.notes.size.coerceAtLeast(1)
        assertTrue("Expected guitar-dominant chart, got melodyRatio=$guitarRatio", guitarRatio >= 0.75)

        // Mayoritas note harus berada dekat waktu petikan gitar asli
        var aligned = 0
        for (n in chart.notes) {
            if (guitarTimes.any { abs(it * 1000.0 - n.timeMs) <= 80.0 }) aligned++
        }
        val alignRatio = aligned.toDouble() / chart.notes.size.coerceAtLeast(1)
        assertTrue(
            "Notes did not align with guitar plucks: alignRatio=$alignRatio; notes=${chart.notes.take(8).map { "${it.timeMs}:${it.source}" }}; onsets=${guitarDetected.take(8).map { "${it.timeMs}:${it.isLegatoTransition}:${"%.2f".format(it.strength)}" }}",
            alignRatio >= 0.65,
        )
    }

    @Test
    fun `acoustic guitar picking follows real attack times and detects pitches`() {
        val audio = FloatArray((10.0 * sr).toInt())
        val plucks = listOf(
            0.50 to 196.0, // G3
            1.05 to 246.9, // B3
            1.60 to 293.7, // D4
            2.15 to 392.0, // G4
            2.70 to 493.9, // B4
            3.25 to 392.0, // G4
            3.80 to 293.7, // D4
            4.35 to 246.9, // B3
            4.90 to 196.0, // G3
            5.45 to 220.0, // A3
            6.00 to 261.6, // C4
            6.55 to 329.6, // E4
            7.10 to 392.0, // G4
            7.65 to 523.3, // C5
        )
        for ((t, hz) in plucks) {
            addGuitarPluck(audio, t, hz, decayRate = 4.6, durSec = 0.48, overdrive = false, amp = 0.80)
        }

        val analysis = analyzer.analyzeMonoSamples(audio, sr)
        val guitarOnsets = analysis.onsets.filter { it.source.isMelodic }
        assertTrue("Expected most acoustic plucks detected, got ${guitarOnsets.size}/${plucks.size}", guitarOnsets.size >= 10)

        val pitchBearing = guitarOnsets.count { it.pitchHz > 80f && it.pitchConfidence >= 0.35f }
        assertTrue("Expected guitar pitch detection on acoustic plucks, got $pitchBearing", pitchBearing >= 6)

        val chart = generator.generateChart("acoustic", Difficulty.HARD, analysis)
        var closeCount = 0
        for ((t, _) in plucks) {
            val ms = (t * 1000.0).toLong()
            if (chart.notes.any { abs(it.timeMs - ms) <= 75L }) closeCount++
        }
        assertTrue(
            "Expected acoustic chart to follow plucks, matched $closeCount/${plucks.size}; notes=${chart.notes.take(8).map { "${it.timeMs}:${it.source}" }}; onsets=${guitarOnsets.take(8).map { "${it.timeMs}:${it.isLegatoTransition}:${"%.2f".format(it.strength)}" }}",
            closeCount >= 9,
        )
    }

    @Test
    fun `fast rock guitar riff captures rapid spacing without dropping plucks`() {
        val audio = FloatArray((8.0 * sr).toInt())
        val riffFreqs = doubleArrayOf(164.8, 196.0, 220.0, 246.9, 293.7, 329.6)
        val pluckTimes = ArrayList<Double>()
        var t = 0.50
        var i = 0
        while (t < 6.20) {
            pluckTimes.add(t)
            addGuitarPluck(audio, t, riffFreqs[i % riffFreqs.size], decayRate = 9.5, durSec = 0.16, overdrive = true, amp = 0.82)
            t += 0.175 // ~175ms rapid picking!
            i++
        }

        val analysis = analyzer.analyzeMonoSamples(audio, sr)
        val chart = generator.generateChart("fast_riff", Difficulty.EXPERT, analysis)
        assertTrue("Fast riff should produce dense rapid notes, got ${chart.notes.size}", chart.notes.size >= 18)

        val uniqueTimes = chart.notes.map { it.timeMs }.distinct().sorted()
        val gaps = uniqueTimes.zipWithNext { a, b -> b - a }
        val avgGap = gaps.average()
        assertTrue("Expected rapid note spacing (~175ms), got avgGap=${avgGap}ms", avgGap in 105.0..280.0)
    }

    @Test
    fun `slow guitar differentiates sustained ringing notes from short staccato plucks`() {
        val audio = FloatArray((10.0 * sr).toInt())
        // 3 nada panjang (sustain ~0.85s) lalu 3 petikan pendek staccato (~0.10s)
        val longTimes = listOf(0.50, 2.00, 3.50)
        val shortTimes = listOf(5.20, 6.20, 7.20)
        for ((idx, t) in longTimes.withIndex()) {
            addGuitarPluck(audio, t, 220.0 + idx * 55.0, decayRate = 0.85, durSec = 0.95, overdrive = true, amp = 0.80)
        }
        for ((idx, t) in shortTimes.withIndex()) {
            addGuitarPluck(audio, t, 293.7 + idx * 45.0, decayRate = 18.0, durSec = 0.12, overdrive = false, amp = 0.80)
        }

        val analysis = analyzer.analyzeMonoSamples(audio, sr)
        val chart = generator.generateChart("sustain_test", Difficulty.NORMAL, analysis)

        val longNotes = longTimes.mapNotNull { t ->
            chart.notes.minByOrNull { abs(it.timeMs - (t * 1000.0).toLong()) }
                ?.takeIf { abs(it.timeMs - (t * 1000.0).toLong()) <= 90L }
        }
        val shortNotes = shortTimes.mapNotNull { t ->
            chart.notes.minByOrNull { abs(it.timeMs - (t * 1000.0).toLong()) }
                ?.takeIf { abs(it.timeMs - (t * 1000.0).toLong()) <= 90L }
        }
        assertTrue("Expected long ringing notes detected as sustain hold notes, got=${longNotes.map { it.durationMs }}", longNotes.any { it.durationMs >= 260L })
        assertTrue("Expected short staccato plucks to remain short tap notes, got=${shortNotes.map { it.durationMs }}", shortNotes.all { it.durationMs == 0L })
    }

    @Test
    fun `drum-only instrumental section uses drum fallback`() {
        val audio = FloatArray((9.0 * sr).toInt())
        val drumTimes = ArrayList<Double>()
        var t = 0.50
        var idx = 0
        while (t < 8.0) {
            drumTimes.add(t)
            if (idx % 2 == 0) addKick(audio, t, amp = 0.88) else addSnare(audio, t, amp = 0.78)
            t += 0.50
            idx++
        }

        val analysis = analyzer.analyzeMonoSamples(audio, sr)
        assertTrue("Expected drum-only events detected, got ${analysis.onsets.size}", analysis.onsets.size >= 8)

        val chart = generator.generateChart("drum_only", Difficulty.HARD, analysis)
        assertTrue("Chart should fall back to drum notes when no guitar plays", chart.notes.size >= 8)
    }

    @Test
    fun `guitar pause stays completely empty with zero phantom notes`() {
        val audio = FloatArray((12.0 * sr).toInt())
        // Bagian 1: gitar aktif (0.5s .. 3.5s)
        var t = 0.50
        var i = 0
        val freqs = doubleArrayOf(196.0, 246.9, 293.7, 329.6, 392.0)
        while (t <= 3.50) {
            addGuitarPluck(audio, t, freqs[i % freqs.size], decayRate = 5.0, durSec = 0.35, overdrive = true, amp = 0.80)
            t += 0.45
            i++
        }
        // Bagian 2: JEDA TOTAL (3.9s .. 7.8s) -> BENAR-BENAR HENING!
        // Bagian 3: gitar kembali bermain (8.0s .. 11.0s)
        t = 8.00
        while (t <= 11.00) {
            addGuitarPluck(audio, t, freqs[i % freqs.size], decayRate = 5.0, durSec = 0.35, overdrive = true, amp = 0.80)
            t += 0.45
            i++
        }

        val analysis = analyzer.analyzeMonoSamples(audio, sr)
        val chart = generator.generateChart("pause_test", Difficulty.HARD, analysis)

        val beforePause = chart.notes.count { it.timeMs in 300L..3800L }
        val duringPause = chart.notes.count { it.timeMs in 4200L..7600L }
        val afterPause = chart.notes.count { it.timeMs in 7800L..11400L }

        assertTrue("Expected notes before pause, got $beforePause", beforePause >= 4)
        assertEquals("Expected ZERO phantom notes during guitar pause, got $duringPause", 0, duringPause)
        assertTrue("Expected notes after guitar resumes, got $afterPause", afterPause >= 4)
    }
}
