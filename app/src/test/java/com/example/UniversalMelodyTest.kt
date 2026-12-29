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
 * Pengujian menyeluruh Universal Melody Detection System pada 7 skenario karakter musik:
 * A. Gitar elektrik dengan riff dominan + drum.
 * B. Piano instrumental tanpa gitar (termasuk chord pengiring lembut tangan kiri).
 * C. Melodi terompet (karakter harmonik brass kuat & serangan tiupan).
 * D. Biola (serangan gesek halus, vibrato alami, & transisi pitch legato).
 * E. Piano dan drum bersamaan (drum disupresi saat melodi piano aktif).
 * F. Campuran gitar, piano, bass, dan drum sekaligus (bass & drum tidak mendominasi).
 * G. Melodi berhenti (jeda hening & drum break) lalu kembali bermain.
 */
class UniversalMelodyTest {

    private val analyzer = BeatAnalyzer()
    private val generator = NoteGenerator()
    private val sr = 11025

    private fun addGuitar(out: FloatArray, startSec: Double, freqHz: Double, durSec: Double, amp: Double = 0.65) {
        val start = (startSec * sr).toInt()
        val len = (durSec * sr).toInt()
        var phase = 0.0
        for (i in 0 until len) {
            val pos = start + i
            if (pos !in out.indices) break
            val t = i.toDouble() / sr
            phase += 2.0 * PI * freqHz / sr
            val env = (t / 0.008).coerceAtMost(1.0) * exp(-t * 4.2)
            val tone = tanh((sin(phase) * 0.55 + sin(phase * 2.0) * 0.34 + sin(phase * 3.0) * 0.22) * 2.2)
            out[pos] = (out[pos] + tone * env * amp).toFloat().coerceIn(-1f, 1f)
        }
    }

    private fun addPiano(out: FloatArray, startSec: Double, freqHz: Double, durSec: Double, amp: Double = 0.62, decay: Double = 3.2) {
        val start = (startSec * sr).toInt()
        val len = (durSec * sr).toInt()
        var phase = 0.0
        for (i in 0 until len) {
            val pos = start + i
            if (pos !in out.indices) break
            val t = i.toDouble() / sr
            phase += 2.0 * PI * freqHz / sr
            // Hammer piano: serangan cepat + harmonik bersih murni
            val env = (t / 0.006).coerceAtMost(1.0) * exp(-t * decay)
            val tone = sin(phase) * 0.62 + sin(phase * 2.0) * 0.24 + sin(phase * 3.0) * 0.10 + sin(phase * 4.0) * 0.04
            out[pos] = (out[pos] + tone * env * amp).toFloat().coerceIn(-1f, 1f)
        }
    }

    private fun addTrumpet(out: FloatArray, startSec: Double, freqHz: Double, durSec: Double, amp: Double = 0.66) {
        val start = (startSec * sr).toInt()
        val len = (durSec * sr).toInt()
        var phase = 0.0
        for (i in 0 until len) {
            val pos = start + i
            if (pos !in out.indices) break
            val t = i.toDouble() / sr
            val vibrato = 1.0 + sin(2.0 * PI * 5.2 * t) * 0.005 * (t / 0.18).coerceAtMost(1.0)
            phase += 2.0 * PI * freqHz * vibrato / sr
            // Brass envelope: sedikit lebih halus di awal (28ms), harmonik ke-2 & ke-3 kuat!
            val attack = (t / 0.028).coerceAtMost(1.0)
            val release = ((durSec - t) / 0.04).coerceIn(0.0, 1.0)
            val env = attack * release
            val tone = sin(phase) * 0.40 +
                sin(phase * 2.0) * 0.36 +
                sin(phase * 3.0) * 0.26 +
                sin(phase * 4.0) * 0.18 +
                sin(phase * 5.0) * 0.10
            out[pos] = (out[pos] + tone * env * amp).toFloat().coerceIn(-1f, 1f)
        }
    }

    private fun addViolinLegatoPhrase(out: FloatArray, notes: List<Pair<Double, Double>>, noteDurSec: Double, amp: Double = 0.62) {
        // Sinyal biola kontinu (tanpa celah hening!) dengan vibrato halus untuk menguji deteksi legato & bowed
        if (notes.isEmpty()) return
        val endSec = notes.last().first + noteDurSec
        var phase = 0.0
        val startIdx = (notes.first().first * sr).toInt()
        val endIdx = ((endSec * sr).toInt()).coerceAtMost(out.size)
        for (pos in startIdx until endIdx) {
            val t = pos.toDouble() / sr
            val currentNote = notes.lastOrNull { it.first <= t } ?: notes.first()
            val localT = t - currentNote.first
            val vibrato = 1.0 + sin(2.0 * PI * 5.5 * t) * 0.008 // ~±0.14 semitone vibrato alami
            phase += 2.0 * PI * currentNote.second * vibrato / sr
            val bowAmp = if (pos - startIdx < (0.06 * sr)) {
                (pos - startIdx) / (0.06 * sr)
            } else if (endIdx - pos < (0.08 * sr)) {
                (endIdx - pos) / (0.08 * sr)
            } else {
                // Sedikit modulasi tekanan gesek per nada tanpa memutus suara
                0.85 + 0.15 * (localT / 0.05).coerceAtMost(1.0)
            }
            val tone = sin(phase) * 0.50 +
                sin(phase * 2.0) * 0.28 +
                sin(phase * 3.0) * 0.16 +
                sin(phase * 4.0) * 0.08
            out[pos] = (out[pos] + tone * bowAmp * amp).toFloat().coerceIn(-1f, 1f)
        }
    }

    private fun addBassLine(out: FloatArray, startSec: Double, freqHz: Double, durSec: Double, amp: Double = 0.45) {
        val start = (startSec * sr).toInt()
        val len = (durSec * sr).toInt()
        var phase = 0.0
        for (i in 0 until len) {
            val pos = start + i
            if (pos !in out.indices) break
            val t = i.toDouble() / sr
            phase += 2.0 * PI * freqHz / sr
            val env = (t / 0.012).coerceAtMost(1.0) * exp(-t * 3.5)
            val tone = sin(phase) * 0.80 + sin(phase * 2.0) * 0.20
            out[pos] = (out[pos] + tone * env * amp).toFloat().coerceIn(-1f, 1f)
        }
    }

    private fun addKick(out: FloatArray, startSec: Double, amp: Double = 0.72) {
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
        var rng = 1234567L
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
    fun `A - electric guitar riff dominates chart over offbeat drums`() {
        val audio = FloatArray((10.0 * sr).toInt())
        val riffTimes = listOf(0.50, 1.00, 1.50, 2.00, 2.50, 3.00, 3.50, 4.00, 4.50, 5.00, 5.50, 6.00, 6.50, 7.00, 7.50, 8.00)
        val riffHz = doubleArrayOf(196.0, 220.0, 246.9, 293.7, 329.6, 392.0, 329.6, 246.9)
        for ((i, t) in riffTimes.withIndex()) {
            addGuitar(audio, t, riffHz[i % riffHz.size], durSec = 0.44, amp = 0.78)
        }
        for (i in 0..14) {
            addKick(audio, 0.75 + i * 0.50, amp = 0.65)
        }

        val analysis = analyzer.analyzeMonoSamples(audio, sr)
        val chart = generator.generateChart("scen_a", Difficulty.HARD, analysis)
        val melodyShare = chart.notes.count { it.source.isMelodic }.toDouble() / chart.notes.size.coerceAtLeast(1)
        assertTrue("Scenario A: expected guitar melody to dominate, melodyShare=$melodyShare", melodyShare >= 0.75)
        assertTrue("Scenario A: expected at least 11 notes, got ${chart.notes.size}", chart.notes.size >= 11)
    }

    @Test
    fun `B - piano instrumental without guitar detects melody accurately and avoids chord spam`() {
        val audio = FloatArray((11.0 * sr).toInt())
        val melody = listOf(
            0.50 to 523.3, // C5
            1.05 to 587.3, // D5
            1.60 to 659.3, // E5
            2.15 to 784.0, // G5
            2.70 to 659.3, // E5
            3.25 to 587.3, // D5
            3.80 to 523.3, // C5
            4.35 to 440.0, // A4
            4.90 to 493.9, // B4
            5.45 to 523.3, // C5
            6.00 to 659.3, // E5
            6.55 to 784.0, // G5
            7.10 to 880.0, // A5
            7.65 to 784.0, // G5
            8.20 to 659.3, // E5
        )
        // Tambahkan chord pengiring lembut tangan kiri (C3/E3/G3) setiap 4 nada
        for ((idx, pair) in melody.withIndex()) {
            val (t, hz) = pair
            addPiano(audio, t, hz, durSec = 0.50, amp = 0.70, decay = 3.2)
            if (idx % 4 == 0) {
                addPiano(audio, t, 130.8, durSec = 1.4, amp = 0.16, decay = 1.8) // C3 lembut
                addPiano(audio, t, 164.8, durSec = 1.4, amp = 0.14, decay = 1.8) // E3 lembut
                addPiano(audio, t, 196.0, durSec = 1.4, amp = 0.14, decay = 1.8) // G3 lembut
            }
        }

        val analysis = analyzer.analyzeMonoSamples(audio, sr)
        val melodyOnsets = analysis.onsets.filter { it.source.isMelodic }
        assertTrue("Scenario B: expected piano melody detected, got ${melodyOnsets.size}/${melody.size}", melodyOnsets.size >= 11)

        // Verifikasi mayoritas pitch terdeteksi dekat nada piano atas (bukan jatuh ke C3 pengiring!)
        val highPitched = melodyOnsets.count { it.pitchHz >= 380f }
        assertTrue("Scenario B: expected top-voice piano pitches (>=380Hz), got $highPitched/${melodyOnsets.size}", highPitched >= 8)

        val chart = generator.generateChart("scen_b_piano", Difficulty.HARD, analysis)
        assertTrue("Scenario B: piano chart should not explode into spam, got ${chart.notes.size}", chart.notes.size in 10..28)
    }

    @Test
    fun `C - trumpet melody with strong brass harmonics is detected cleanly`() {
        val audio = FloatArray((10.0 * sr).toInt())
        val trumpetNotes = listOf(
            0.50 to 392.0, // G4
            1.10 to 440.0, // A4
            1.70 to 493.9, // B4
            2.30 to 587.3, // D5
            2.90 to 659.3, // E5
            3.50 to 587.3, // D5
            4.10 to 493.9, // B4
            4.70 to 440.0, // A4
            5.30 to 523.3, // C5
            5.90 to 659.3, // E5
            6.50 to 784.0, // G5
            7.10 to 659.3, // E5
        )
        for ((t, hz) in trumpetNotes) {
            addTrumpet(audio, t, hz, durSec = 0.48, amp = 0.72)
        }

        val analysis = analyzer.analyzeMonoSamples(audio, sr)
        val melodyOnsets = analysis.onsets.filter { it.source.isMelodic }
        assertTrue("Scenario C: expected trumpet melody detected, got ${melodyOnsets.size}/${trumpetNotes.size}", melodyOnsets.size >= 8)

        val chart = generator.generateChart("scen_c_trumpet", Difficulty.HARD, analysis)
        var aligned = 0
        for ((t, _) in trumpetNotes) {
            if (chart.notes.any { abs(it.timeMs - (t * 1000.0).toLong()) <= 95L }) aligned++
        }
        assertTrue("Scenario C: trumpet chart should align with melody notes, matched $aligned/${trumpetNotes.size}", aligned >= 7)
    }

    @Test
    fun `D - violin smooth bowed legato phrase detects pitch changes without gaps`() {
        val audio = FloatArray((9.0 * sr).toInt())
        val phrase = listOf(
            0.50 to 392.0, // G4
            1.20 to 440.0, // A4
            1.90 to 493.9, // B4
            2.60 to 587.3, // D5
            3.30 to 659.3, // E5
            4.00 to 587.3, // D5
            4.70 to 493.9, // B4
            5.40 to 440.0, // A4
            6.10 to 523.3, // C5
            6.80 to 659.3, // E5
        )
        addViolinLegatoPhrase(audio, phrase, noteDurSec = 0.70, amp = 0.68)

        val analysis = analyzer.analyzeMonoSamples(audio, sr)
        val melodyOnsets = analysis.onsets.filter { it.source.isMelodic }
        assertTrue(
            "Scenario D: expected violin legato melody changes detected, got ${melodyOnsets.size}/${phrase.size} (legato=${melodyOnsets.count { it.isLegatoTransition }})",
            melodyOnsets.size >= 6,
        )

        val chart = generator.generateChart("scen_d_violin", Difficulty.HARD, analysis)
        assertTrue("Scenario D: expected playable violin notes, got ${chart.notes.size}", chart.notes.size >= 6)
    }

    @Test
    fun `E - piano and drums together prioritizes piano melody over drums`() {
        val audio = FloatArray((10.0 * sr).toInt())
        val pianoTimes = listOf(0.50, 1.05, 1.60, 2.15, 2.70, 3.25, 3.80, 4.35, 4.90, 5.45, 6.00, 6.55, 7.10, 7.65)
        val freqs = doubleArrayOf(523.3, 587.3, 659.3, 784.0, 659.3, 523.3, 440.0)
        for ((i, t) in pianoTimes.withIndex()) {
            addPiano(audio, t, freqs[i % freqs.size], durSec = 0.48, amp = 0.72)
        }
        // Tambahkan kick & snare di sela-sela waktu yang bukan nada piano
        for (i in 0..12) {
            val dt = 0.78 + i * 0.55
            if (i % 2 == 0) addKick(audio, dt, amp = 0.64) else addSnare(audio, dt, amp = 0.45)
        }

        val analysis = analyzer.analyzeMonoSamples(audio, sr)
        val chart = generator.generateChart("scen_e_piano_drum", Difficulty.HARD, analysis)
        val melodyRatio = chart.notes.count { it.source.isMelodic }.toDouble() / chart.notes.size.coerceAtLeast(1)
        assertTrue("Scenario E: expected piano melody to suppress drums, melodyRatio=$melodyRatio", melodyRatio >= 0.75)

        var matched = 0
        for (t in pianoTimes) {
            if (chart.notes.any { abs(it.timeMs - (t * 1000.0).toLong()) <= 85L }) matched++
        }
        assertTrue(
            "Scenario E: expected alignment with piano notes, matched $matched/${pianoTimes.size}; notes=${chart.notes.take(10).map { "${it.timeMs}:${it.source}" }}",
            matched >= 9,
        )
    }

    @Test
    fun `F - full band mix (guitar, piano, bass, drums) keeps melody focused and balanced`() {
        val audio = FloatArray((12.0 * sr).toInt())
        val leadTimes = ArrayList<Double>()
        val scaleHz = doubleArrayOf(261.6, 293.7, 329.6, 392.0, 440.0, 523.3, 587.3, 659.3, 784.0, 659.3, 523.3, 392.0)
        var t = 0.50
        var i = 0
        while (t < 10.5) {
            leadTimes.add(t)
            val hz = scaleHz[i % scaleHz.size]
            // Melodi utama dimainkan bergantian gitar dan piano di atas bass & drum!
            if (i % 2 == 0) addPiano(audio, t, hz, durSec = 0.42, amp = 0.60)
            else addGuitar(audio, t, hz, durSec = 0.42, amp = 0.58)
            addBassLine(audio, t, 82.4 + (i % 4) * 14.0, durSec = 0.44, amp = 0.36)
            if (i % 2 == 0) addKick(audio, t + 0.22, amp = 0.52)
            t += 0.45
            i++
        }

        val analysis = analyzer.analyzeMonoSamples(audio, sr)
        val chart = generator.generateChart("scen_f_fullmix", Difficulty.HARD, analysis)
        val melodyRatio = chart.notes.count { it.source.isMelodic }.toDouble() / chart.notes.size.coerceAtLeast(1)
        assertTrue("Scenario F: expected melodic notes to dominate full mix, melodyRatio=$melodyRatio", melodyRatio >= 0.70)
        assertTrue("Scenario F: expected rich playable chart, got ${chart.notes.size}", chart.notes.size >= 14)

        // Pastikan distribusi warna tidak didominasi 1 warna saja (kelima jalur aktif)
        val counts = IntArray(NoteChart.LANE_COUNT)
        for (n in chart.notes) counts[n.lane]++
        val activeLanes = counts.count { it >= 1 }
        assertTrue("Scenario F: expected at least 4-5 active lanes, got counts=${counts.contentToString()}", activeLanes >= 4)
        val maxShare = counts.max().toDouble() / chart.notes.size.coerceAtLeast(1)
        assertTrue("Scenario F: single lane dominated too much ($maxShare), counts=${counts.contentToString()}", maxShare <= 0.42)
    }

    @Test
    fun `G - melody pause stays silent, drum break falls back, and melody resumes cleanly`() {
        val audio = FloatArray((16.0 * sr).toInt())
        val freqs = doubleArrayOf(392.0, 440.0, 493.9, 587.3, 659.3)

        // Bagian 1 (0.5..3.2s): Melodi piano aktif
        var t = 0.50
        var idx = 0
        while (t <= 3.20) {
            addPiano(audio, t, freqs[idx % freqs.size], durSec = 0.42, amp = 0.76)
            t += 0.48
            idx++
        }

        // Bagian 2 (3.7..7.0s): JEDA TOTAL (hening) -> wajib 0 note palsu!

        // Bagian 3 (7.2..10.6s): Drum-only break (kick/snare) -> fallback DRUM aktif!
        t = 7.40
        idx = 0
        while (t <= 10.40) {
            if (idx % 2 == 0) addKick(audio, t, amp = 0.85) else addSnare(audio, t, amp = 0.72)
            t += 0.55
            idx++
        }

        // Bagian 4 (11.6..14.8s): Melodi terompet kembali bermain!
        t = 11.80
        idx = 0
        while (t <= 14.70) {
            addTrumpet(audio, t, freqs[idx % freqs.size], durSec = 0.45, amp = 0.74)
            t += 0.52
            idx++
        }

        val analysis = analyzer.analyzeMonoSamples(audio, sr)
        val chart = generator.generateChart("scen_g_switch", Difficulty.HARD, analysis)

        val seg1Melody = chart.notes.count { it.timeMs in 300L..3500L && it.source.isMelodic }
        val seg2Silent = chart.notes.count { it.timeMs in 4100L..6700L }
        val seg3Drum = chart.notes.count { it.timeMs in 7300L..10600L }
        val seg4Melody = chart.notes.count { it.timeMs in 11500L..15200L && it.source.isMelodic }

        assertTrue("Scenario G: expected piano melody in segment 1, got $seg1Melody", seg1Melody >= 4)
        assertEquals("Scenario G: expected ZERO phantom notes in silent pause, got $seg2Silent", 0, seg2Silent)
        assertTrue("Scenario G: expected drum fallback notes in drum break, got $seg3Drum", seg3Drum >= 3)
        assertTrue("Scenario G: expected trumpet melody to resume in segment 4, got $seg4Melody", seg4Melody >= 4)
    }
}
