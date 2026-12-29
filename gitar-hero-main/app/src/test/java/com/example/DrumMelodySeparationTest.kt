package com.example

import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.exp
import kotlin.math.sin
import kotlin.math.tanh

/**
 * Stress test simulating a REAL full-band MP3 rock/pop mix:
 * - Acoustic kick with sub punch + beater click
 * - Acoustic snare with 195Hz shell body + bright broadband noise crack
 * - Steady 8th-note hi-hats
 * - Sustained background rhythm guitar chord pad
 * - Clean lead guitar melody (with sustained notes & realistic 1.2–1.5s rests)
 */
class DrumMelodySeparationTest {

    private val analyzer = BeatAnalyzer()
    private val generator = NoteGenerator()
    private val sr = 11025

    private fun addGuitar(out: FloatArray, startSec: Double, freqHz: Double, durSec: Double, amp: Double = 0.62) {
        val start = (startSec * sr).toInt()
        val len = (durSec * sr).toInt()
        var phase = 0.0
        for (i in 0 until len) {
            val pos = start + i
            if (pos !in out.indices) break
            val t = i.toDouble() / sr
            phase += 2.0 * PI * freqHz / sr
            val env = (t / 0.008).coerceAtMost(1.0) * exp(-t * 3.4)
            val tone = tanh((sin(phase) * 0.55 + sin(phase * 2.0) * 0.34 + sin(phase * 3.0) * 0.22) * 2.2)
            out[pos] = (out[pos] + tone * env * amp).toFloat().coerceIn(-1f, 1f)
        }
    }

    private fun addChordPad(out: FloatArray, startSec: Double, freqs: List<Double>, durSec: Double, amp: Double = 0.14) {
        val start = (startSec * sr).toInt()
        val len = (durSec * sr).toInt()
        val phases = DoubleArray(freqs.size)
        for (i in 0 until len) {
            val pos = start + i
            if (pos !in out.indices) break
            val t = i.toDouble() / sr
            val env = (t / 0.04).coerceAtMost(1.0) * ((durSec - t) / 0.06).coerceIn(0.0, 1.0)
            var s = 0.0
            for (k in freqs.indices) {
                phases[k] += 2.0 * PI * freqs[k] / sr
                s += sin(phases[k]) * 0.7 + sin(phases[k] * 2.0) * 0.2
            }
            out[pos] = (out[pos] + (s / freqs.size) * env * amp).toFloat().coerceIn(-1f, 1f)
        }
    }

    private fun addRealisticKick(out: FloatArray, startSec: Double, amp: Double = 0.90) {
        val start = (startSec * sr).toInt()
        val len = (0.16 * sr).toInt()
        var phase = 0.0
        var seed = (startSec * 10000).toLong() * 6364136223846793005L + 1L
        for (i in 0 until len) {
            val pos = start + i
            if (pos !in out.indices) break
            val t = i.toDouble() / sr
            val freq = 165.0 * exp(-t * 28.0) + 48.0
            phase += 2.0 * PI * freq / sr
            seed = seed * 6364136223846793005L + 1442695040888963407L
            val noise = ((seed ushr 33).toDouble() / Int.MAX_VALUE.toDouble()) * 2.0 - 1.0
            val click = noise * exp(-t * 140.0) * 0.35
            val body = sin(phase) * exp(-t * 17.0)
            out[pos] = (out[pos] + (body + click) * amp).toFloat().coerceIn(-1f, 1f)
        }
    }

    private fun addRealisticSnare(out: FloatArray, startSec: Double, amp: Double = 0.85) {
        val start = (startSec * sr).toInt()
        val len = (0.17 * sr).toInt()
        var seed = (startSec * 20000).toLong() * 6364136223846793005L + 17L
        for (i in 0 until len) {
            val pos = start + i
            if (pos !in out.indices) break
            val t = i.toDouble() / sr
            seed = seed * 6364136223846793005L + 1442695040888963407L
            val noise = ((seed ushr 33).toDouble() / Int.MAX_VALUE.toDouble()) * 2.0 - 1.0
            val shell = sin(2.0 * PI * 195.0 * t) * exp(-t * 22.0) * 0.65 +
                sin(2.0 * PI * 330.0 * t) * exp(-t * 30.0) * 0.30
            val wire = noise * exp(-t * 16.0) * 0.80
            out[pos] = (out[pos] + (shell + wire) * amp).toFloat().coerceIn(-1f, 1f)
        }
    }

    private fun addHiHat(out: FloatArray, startSec: Double, amp: Double = 0.38) {
        val start = (startSec * sr).toInt()
        val len = (0.06 * sr).toInt()
        var seed = (startSec * 30000).toLong() * 6364136223846793005L + 99L
        var prev = 0.0
        for (i in 0 until len) {
            val pos = start + i
            if (pos !in out.indices) break
            val t = i.toDouble() / sr
            seed = seed * 6364136223846793005L + 1442695040888963407L
            val noise = ((seed ushr 33).toDouble() / Int.MAX_VALUE.toDouble()) * 2.0 - 1.0
            // Simple high-pass filter so energy is bright 3k-5kHz
            val hp = noise - prev
            prev = noise
            out[pos] = (out[pos] + hp * exp(-t * 55.0) * amp).toFloat().coerceIn(-1f, 1f)
        }
    }

    @Test
    fun realisticRockMix_snareKickHiHatMustNotLeakIntoLeadMelody() {
        val durationSec = 9.0
        val pcm = FloatArray((durationSec * sr).toInt())

        // Background chord pad continuously underneath (just like a real MP3!)
        addChordPad(pcm, 0.2, listOf(164.81, 196.00, 246.94), 4.0, amp = 0.22)
        addChordPad(pcm, 4.2, listOf(130.81, 196.00, 261.63), 4.2, amp = 0.22)

        // Lead guitar plays 8 REAL notes ONLY, on off-drum times so we can measure exact drum leakage!
        val guitarTimes = listOf(
            0.50 to 392.00, // G4
            1.10 to 440.00, // A4
            1.70 to 493.88, // B4
            2.30 to 587.33, // D5
            // 1.3s gap between bars (guitar rests while drums keep playing!)
            4.50 to 659.25, // E5
            5.10 to 587.33, // D5
            5.70 to 493.88, // B4
            6.30 to 440.00, // A4
        )
        guitarTimes.forEach { (t, f) -> addGuitar(pcm, t, f, 0.48, amp = 0.58) }

        // FULL acoustic rock drum kit firing RIGHT between the guitar notes!
        val snareTimes = listOf(0.80, 1.40, 2.00, 2.95, 3.55, 4.80, 5.40, 6.00, 6.95)
        val kickTimes = listOf(0.25, 2.65, 3.25, 3.85, 4.25, 6.65, 7.25)
        val hatTimes = (0..30).map { 0.25 + it * 0.25 }.filter { it < 8.0 }

        kickTimes.forEach { addRealisticKick(pcm, it, amp = 0.92) }
        snareTimes.forEach { addRealisticSnare(pcm, it, amp = 0.88) }
        hatTimes.forEach { addHiHat(pcm, it, amp = 0.42) }

        val res = analyzer.analyzeMonoSamples(pcm, sr)
        val chart = generator.generateChart("rock_mix", Difficulty.HARD, res)

        println("=== Realistic Rock Mix Separation Audit ===")
        println("Expected guitar notes: ${guitarTimes.size}, Snare hits: ${snareTimes.size}, Kick hits: ${kickTimes.size}")
        println("Detected lead stream: ${res.leadMelodyOnsets.size}, Acc stream: ${res.accompanimentOnsets.size}, Chart notes: ${chart.notes.size}")
        res.activitySegments.forEach { s ->
            println("  SEG [${s.startMs}..${s.endMs}ms] ${s.state} | ${s.instrument.shortLabel} | ${s.reason}")
        }
        var drumLeakedAsLead = 0
        var matchedGuitar = 0
        var fillerDrums = 0
        chart.notes.forEach { n ->
            val tSec = n.timeMs / 1000.0
            val nearGuitar = guitarTimes.any { abs(it.first - tSec) <= 0.11 }
            val nearSnare = snareTimes.any { abs(it - tSec) <= 0.11 }
            val nearKick = kickTimes.any { abs(it - tSec) <= 0.11 }
            val tag = when {
                nearGuitar -> "GUITAR_OK"
                n.isFiller -> { fillerDrums++; "FILLER(${n.instrument.shortLabel})" }
                nearSnare -> { drumLeakedAsLead++; "LEAK_SNARE!!!" }
                nearKick -> { drumLeakedAsLead++; "LEAK_KICK!!!" }
                else -> "OTHER_LEAK!!!"
            }
            if (nearGuitar && !n.isFiller) matchedGuitar++
            println("  NOTE t=${n.timeMs}ms dur=${n.durationMs}ms lane=${n.lane} filler=${n.isFiller} inst=${n.instrument.shortLabel} pitch=${"%.0f".format(n.pitchHz)}Hz drumScore=${"%.2f".format(res.leadMelodyOnsets.find { it.timeMs == n.timeMs }?.drumScore ?: -1f)} conf=${"%.2f".format(n.confidence)} => $tag")
        }
        println("SUMMARY: matchedGuitar=$matchedGuitar/${guitarTimes.size}, drumLeakedAsLead=$drumLeakedAsLead, fillerDrums=$fillerDrums")

        assertTrue("Expected at least 7/8 guitar notes detected, got $matchedGuitar", matchedGuitar >= 7)
        assertTrue("Snare/kick must NOT leak as lead melody! Found $drumLeakedAsLead leaked drum hits in chart!", drumLeakedAsLead == 0)
    }

    @Test
    fun realisticDrumsOnly_withSnareAndPad_doesNotTurnSnareIntoLeadMelody() {
        val durationSec = 5.0
        val pcm = FloatArray((durationSec * sr).toInt())
        addChordPad(pcm, 0.2, listOf(164.81, 246.94), 4.4, amp = 0.16)
        var t = 0.4
        while (t < 4.4) {
            addRealisticKick(pcm, t, amp = 0.90)
            addRealisticSnare(pcm, t + 0.4, amp = 0.88)
            addHiHat(pcm, t + 0.2, amp = 0.40)
            addHiHat(pcm, t + 0.6, amp = 0.40)
            t += 0.8
        }

        val res = analyzer.analyzeMonoSamples(pcm, sr)
        println("=== Realistic Drums + Pad (NO lead melody) ===")
        println("Lead stream leaked: ${res.leadMelodyOnsets.size}")
        res.leadMelodyOnsets.forEach { o ->
            println("  LEAKED LEAD t=${o.timeMs}ms pitch=${"%.0f".format(o.pitchHz)}Hz conf=${"%.2f".format(o.confidence)} hRatio=${"%.2f".format(o.harmonicRatio)} dScore=${"%.2f".format(o.drumScore)} flat=${"%.2f".format(o.spectralFlatness)} sust=${o.sustainMs}ms inst=${o.instrument.shortLabel}")
        }
        val percussiveLeaks = res.leadMelodyOnsets.filter { it.drumScore >= it.harmonicRatio || it.spectralFlatness >= 0.44f }
        assertTrue("Snare/hi-hat/kick noise must NOT leak into lead stream! Found ${percussiveLeaks.size}", percussiveLeaks.isEmpty())
    }

    @Test
    fun distortedCompressedRockMp3_leadMelodyMustDominateOverDrums() {
        val durationSec = 10.5
        val pcm = FloatArray((durationSec * sr).toInt())

        // Continuous bass + rhythm chord bed (realistic dense rock arrangement)
        addChordPad(pcm, 0.2, listOf(82.41, 164.81, 196.00, 246.94), 4.6, amp = 0.28)
        addChordPad(pcm, 4.8, listOf(98.00, 146.83, 196.00, 246.94), 5.2, amp = 0.28)

        // Distorted lead guitar with slapback reverb tail (12 clear melody notes, with a 1.35s rest between bars)
        val guitarTimes = listOf(
            0.55 to 392.00, // G4
            1.05 to 440.00, // A4
            1.55 to 493.88, // B4
            2.05 to 587.33, // D5
            2.55 to 659.25, // E5
            3.10 to 587.33, // D5
            // 1.4s phrase rest (drums keep pounding - must NOT flood with drums!)
            4.55 to 493.88, // B4
            5.05 to 587.33, // D5
            5.55 to 659.25, // E5
            6.05 to 783.99, // G5
            6.60 to 659.25, // E5
            7.20 to 587.33, // D5
        )
        guitarTimes.forEach { (t, f) ->
            // Main distorted guitar pick
            addGuitar(pcm, t, f, 0.44, amp = 0.62)
            // Subtle slapback reverb tail
            addGuitar(pcm, t + 0.14, f, 0.30, amp = 0.18)
        }

        // Loud steady rock drums (kick, loud snare, constant 8th-note hi-hats raising flatness)
        var t = 0.25
        while (t < 8.4) {
            addRealisticKick(pcm, t, amp = 0.90)
            addRealisticSnare(pcm, t + 0.50, amp = 0.88)
            addHiHat(pcm, t, amp = 0.42)
            addHiHat(pcm, t + 0.25, amp = 0.45)
            addHiHat(pcm, t + 0.50, amp = 0.42)
            addHiHat(pcm, t + 0.75, amp = 0.45)
            t += 1.0
        }

        // Loudness-war master bus soft clipping (simulates compressed MP3 mix)
        for (i in pcm.indices) {
            pcm[i] = tanh(pcm[i] * 1.45).toFloat().coerceIn(-1f, 1f)
        }

        val res = analyzer.analyzeMonoSamples(pcm, sr)
        val chart = generator.generateChart("distorted_rock_mp3", Difficulty.HARD, res)

        val melodyNotes = chart.notes.filter { !it.isFiller && it.instrument != LeadInstrument.DRUMS }
        val drumNotes = chart.notes.filter { it.instrument == LeadInstrument.DRUMS }
        val drumsDuringMelodySection = drumNotes.filter { it.timeMs <= 8000L }
        val totalNotes = chart.notes.size.coerceAtLeast(1)
        val melodyPct = melodyNotes.size * 100f / totalNotes
        val drumPct = drumNotes.size * 100f / totalNotes

        var matchedGuitar = 0
        guitarTimes.forEach { (gt, _) ->
            if (melodyNotes.any { abs(it.timeMs / 1000.0 - gt) <= 0.13 }) matchedGuitar++
        }

        println("=== Distorted Compressed Rock MP3 Stress Test ===")
        println("Chart total=${chart.notes.size}, melody=${melodyNotes.size} (${"%.1f".format(melodyPct)}%), drums=${drumNotes.size} (${"%.1f".format(drumPct)}%), drumsDuringMelody=${drumsDuringMelodySection.size}")
        println("Matched guitar: $matchedGuitar/${guitarTimes.size}")
        println("Lead stream=${res.leadMelodyOnsets.size}, Acc stream=${res.accompanimentOnsets.size}")
        chart.notes.forEach { n ->
            println("  NOTE t=${n.timeMs}ms dur=${n.durationMs}ms lane=${n.lane} filler=${n.isFiller} inst=${n.instrument.shortLabel} pitch=${"%.0f".format(n.pitchHz)}Hz conf=${"%.2f".format(n.confidence)}")
        }

        assertTrue("Expected at least 9/12 distorted guitar notes detected, got $matchedGuitar", matchedGuitar >= 9)
        assertTrue("ZERO drums should interrupt the active guitar melody or short 1.4s rest! Found ${drumsDuringMelodySection.size}", drumsDuringMelodySection.isEmpty())
        assertTrue("Lead melody MUST dominate (>=75%) over drums in rock MP3! Got melody=${"%.1f".format(melodyPct)}%, drums=${"%.1f".format(drumPct)}%", melodyPct >= 75f)
        assertTrue("Drums must NOT dominate (<=25%) in rock MP3! Got drums=${"%.1f".format(drumPct)}%", drumPct <= 25f)
    }
}

