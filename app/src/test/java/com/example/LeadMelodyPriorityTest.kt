package com.example

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.exp
import kotlin.math.sin
import kotlin.math.tanh

/**
 * Mandatory test suite for the Lead Melody Priority System (v9):
 * 1. Intro gitar solo
 * 2. Reff dengan gitar lead, bass, dan drum
 * 3. Interlude piano
 * 4. Solo terompet
 * 5. Bagian lagu yang hanya berisi drum
 * 6. Bagian lagu dengan jeda melodi hening
 * 7. Lagu yang melodi utamanya berganti dari gitar ke piano
 * Plus: quiet lead over loud bass/drum (not volume-only), pure pitch-to-lane monotonicity,
 * zero filler/lead overlap, and debug output verification.
 */
class LeadMelodyPriorityTest {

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
            val env = (t / 0.008).coerceAtMost(1.0) * exp(-t * 3.8)
            val tone = tanh((sin(phase) * 0.55 + sin(phase * 2.0) * 0.34 + sin(phase * 3.0) * 0.22) * 2.2)
            out[pos] = (out[pos] + tone * env * amp).toFloat().coerceIn(-1f, 1f)
        }
    }

    private fun addPiano(out: FloatArray, startSec: Double, freqHz: Double, durSec: Double, amp: Double = 0.62, decay: Double = 3.0) {
        val start = (startSec * sr).toInt()
        val len = (durSec * sr).toInt()
        var phase = 0.0
        for (i in 0 until len) {
            val pos = start + i
            if (pos !in out.indices) break
            val t = i.toDouble() / sr
            phase += 2.0 * PI * freqHz / sr
            val env = (t / 0.005).coerceAtMost(1.0) * exp(-t * decay)
            val tone = sin(phase) * 0.68 + sin(phase * 2.0) * 0.21 + sin(phase * 3.0) * 0.08 + sin(phase * 4.0) * 0.03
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
            val attack = (t / 0.030).coerceAtMost(1.0)
            val release = ((durSec - t) / 0.04).coerceIn(0.0, 1.0)
            val env = attack * release
            val tone = sin(phase) * 0.36 +
                sin(phase * 2.0) * 0.38 +
                sin(phase * 3.0) * 0.28 +
                sin(phase * 4.0) * 0.20 +
                sin(phase * 5.0) * 0.12
            out[pos] = (out[pos] + tone * env * amp).toFloat().coerceIn(-1f, 1f)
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
            val tone = sin(phase) * 0.78 + sin(phase * 2.0) * 0.20
            out[pos] = (out[pos] + tone * env * amp).toFloat().coerceIn(-1f, 1f)
        }
    }

    private fun addKick(out: FloatArray, startSec: Double, amp: Double = 0.85) {
        val start = (startSec * sr).toInt()
        val len = (0.14 * sr).toInt()
        var phase = 0.0
        for (i in 0 until len) {
            val pos = start + i
            if (pos !in out.indices) break
            val t = i.toDouble() / sr
            val freq = 140.0 * exp(-t * 24.0) + 46.0
            phase += 2.0 * PI * freq / sr
            val env = exp(-t * 19.0)
            out[pos] = (out[pos] + sin(phase) * env * amp).toFloat().coerceIn(-1f, 1f)
        }
    }

    private fun addSnare(out: FloatArray, startSec: Double, amp: Double = 0.60) {
        val start = (startSec * sr).toInt()
        val len = (0.11 * sr).toInt()
        var seed = (startSec * 1000).toLong() * 6364136223846793005L + 1442695040888963407L
        for (i in 0 until len) {
            val pos = start + i
            if (pos !in out.indices) break
            val t = i.toDouble() / sr
            seed = seed * 6364136223846793005L + 1442695040888963407L
            val noise = ((seed ushr 33).toDouble() / Int.MAX_VALUE.toDouble()) * 2.0 - 1.0
            val body = sin(2.0 * PI * 190.0 * t) * exp(-t * 28.0) * 0.45
            val env = exp(-t * 24.0)
            out[pos] = (out[pos] + (noise * 0.65 * env + body) * amp).toFloat().coerceIn(-1f, 1f)
        }
    }

    private fun printChartDebug(label: String, result: AnalysisResult, chart: NoteChart) {
        println("=== $label ===")
        println("Segments (${result.activitySegments.size}):")
        result.activitySegments.forEach { seg ->
            println("  [${seg.startMs}..${seg.endMs}ms] ${seg.state} | ${seg.instrument.displayName} | avgPitch=${"%.1f".format(seg.avgPitchHz)}Hz | conf=${"%.2f".format(seg.avgConfidence)} | reason=${seg.reason}")
        }
        println("Lead stream: ${result.leadMelodyOnsets.size}, Acc stream: ${result.accompanimentOnsets.size}, Generated notes: ${chart.notes.size}")
        chart.notes.take(24).forEach { n ->
            val pitchName = if (n.pitchHz > 0f) "${MelodyDetector.hzToNoteName(n.pitchHz)} (${"%.0f".format(n.pitchHz)}Hz)" else "-"
            println("  t=${n.timeMs}ms dur=${n.durationMs}ms lane=${n.lane} ${n.activityState} filler=${n.isFiller} inst=${n.instrument.displayName} pitch=$pitchName reason=${n.switchReason}")
        }
    }

    private fun assertNoOverlapBetweenLeadAndFiller(notes: List<Note>) {
        val lead = notes.filter { !it.isFiller }
        val filler = notes.filter { it.isFiller }
        for (f in filler) {
            val fEnd = f.timeMs + f.durationMs.coerceAtLeast(0L)
            for (l in lead) {
                val lEnd = l.timeMs + l.durationMs.coerceAtLeast(0L)
                val collides = abs(f.timeMs - l.timeMs) < 120L || (f.timeMs < lEnd && fEnd > l.timeMs)
                assertFalse(
                    "Filler note at ${f.timeMs}ms (${f.instrument}) collides with lead note at ${l.timeMs}ms..${lEnd}ms (${l.instrument})",
                    collides
                )
            }
        }
    }

    @Test
    fun scenario1_guitarSoloIntro_prioritizesLeadGuitarAndPreservesContour() {
        val durationSec = 6.0
        val pcm = FloatArray((durationSec * sr).toInt())
        val notes = listOf(
            Triple(0.4, 329.63, 0.35), // E4
            Triple(0.85, 392.00, 0.35), // G4
            Triple(1.30, 440.00, 0.35), // A4
            Triple(1.75, 493.88, 0.35), // B4
            Triple(2.20, 587.33, 0.90), // D5 (sustained hold)
            Triple(3.25, 493.88, 0.35), // B4
            Triple(3.70, 440.00, 0.35), // A4
            Triple(4.15, 392.00, 0.35), // G4
            Triple(4.60, 329.63, 0.80)  // E4 (sustained hold)
        )
        notes.forEach { (t, f, d) -> addGuitar(pcm, t, f, d, amp = 0.72) }

        val res = analyzer.analyzeMonoSamples(pcm, sr)
        val chart = generator.generateChart("guitar_solo", Difficulty.NORMAL, res)
        printChartDebug("Scenario 1: Intro Gitar Solo", res, chart)

        assertTrue("Expected lead notes for guitar solo, got ${chart.notes.size}", chart.notes.size >= 6)
        assertTrue("All solo notes should be lead melody (not filler)", chart.notes.all { !it.isFiller })
        assertTrue("All solo notes should be MELODY_ACTIVE", chart.notes.all { it.activityState == MelodyActivityState.MELODY_ACTIVE })
        assertTrue("Expected at least one sustained hold note", chart.notes.any { it.durationMs >= 250L })

        // Verify pure linear pitch contour: ascending first half -> descending second half
        val ascending = chart.notes.filter { it.timeMs in 300L..2500L }
        assertTrue("Ascending phrase should move to higher lanes", ascending.size >= 4 && ascending.last().lane > ascending.first().lane)
        val descending = chart.notes.filter { it.timeMs in 2100L..5000L }
        assertTrue("Descending phrase should move to lower lanes", descending.size >= 4 && descending.last().lane < descending.first().lane)
        // Check strictly non-decreasing pitch->lane for the ascending run
        for (i in 1 until ascending.size) {
            if (ascending[i].pitchHz > ascending[i - 1].pitchHz * 1.03f) {
                assertTrue("Ascending pitch should not jump to a lower lane: ${ascending[i - 1]} -> ${ascending[i]}", ascending[i].lane >= ascending[i - 1].lane)
            }
        }
    }

    @Test
    fun scenario2_chorusWithLeadGuitarBassAndDrums_suppressesBassAndDrums() {
        val durationSec = 7.0
        val pcm = FloatArray((durationSec * sr).toInt())
        val leadSeq = listOf(
            0.4 to 392.00, 0.85 to 440.00, 1.30 to 493.88, 1.75 to 587.33,
            2.20 to 659.25, 2.65 to 587.33, 3.10 to 493.88, 3.55 to 440.00,
            4.00 to 392.00, 4.45 to 440.00, 4.90 to 493.88, 5.35 to 659.25
        )
        leadSeq.forEach { (t, f) -> addGuitar(pcm, t, f, 0.36, amp = 0.62) }
        // Heavy bass & drums running underneath (even louder than the lead!)
        var t = 0.25
        while (t < 6.0) {
            addKick(pcm, t, amp = 0.90)
            addSnare(pcm, t + 0.225, amp = 0.65)
            addBass(pcm, t, 82.41, 0.22, amp = 0.72) // E2 bass
            t += 0.45
        }

        val res = analyzer.analyzeMonoSamples(pcm, sr)
        val chart = generator.generateChart("chorus_mix", Difficulty.HARD, res)
        printChartDebug("Scenario 2: Reff Gitar Lead + Bass + Drum", res, chart)

        val duringLead = chart.notes.filter { it.timeMs in 350L..5600L }
        assertTrue("Expected lead notes during chorus, got ${duringLead.size}", duringLead.size >= 8)
        assertTrue("Drums/filler must NOT intrude while lead guitar is active", duringLead.none { it.isFiller })
        assertTrue("Lead notes should track guitar register (>=250Hz), not bass (<150Hz)", duringLead.count { it.pitchHz >= 250f } >= duringLead.size * 0.8)
        assertNoOverlapBetweenLeadAndFiller(chart.notes)
    }

    @Test
    fun scenario3_pianoInterlude_prioritizesPianoMelody() {
        val durationSec = 6.0
        val pcm = FloatArray((durationSec * sr).toInt())
        val melody = listOf(
            0.4 to 523.25, // C5
            0.9 to 587.33, // D5
            1.4 to 659.25, // E5
            1.9 to 659.25, // E5 repeated -> same lane!
            2.4 to 783.99, // G5
            2.9 to 659.25, // E5
            3.4 to 587.33, // D5
            3.9 to 523.25  // C5
        )
        melody.forEach { (t, f) ->
            addPiano(pcm, t, f, 0.46, amp = 0.68)
            // Softer left-hand accompaniment chord
            addPiano(pcm, t, f / 2.0, 0.46, amp = 0.22)
        }

        val res = analyzer.analyzeMonoSamples(pcm, sr)
        val chart = generator.generateChart("piano_interlude", Difficulty.NORMAL, res)
        printChartDebug("Scenario 3: Interlude Piano", res, chart)

        assertTrue("Expected piano lead notes, got ${chart.notes.size}", chart.notes.size >= 6)
        assertTrue("No filler should appear during active piano melody", chart.notes.all { !it.isFiller })
        // Repeated pitch E5 at 1.4s and 1.9s must land on the exact same lane
        val e5a = chart.notes.minByOrNull { abs(it.timeMs - 1400L) }
        val e5b = chart.notes.minByOrNull { abs(it.timeMs - 1900L) }
        if (e5a != null && e5b != null && abs(e5a.pitchHz - e5b.pitchHz) / e5a.pitchHz < 0.05f) {
            assertEquals("Repeated same pitch must stay on same lane (no color balancing)", e5a.lane, e5b.lane)
        }
    }

    @Test
    fun scenario4_trumpetSolo_prioritizesBrassWithSustains() {
        val durationSec = 6.0
        val pcm = FloatArray((durationSec * sr).toInt())
        val notes = listOf(
            Triple(0.4, 349.23, 0.45), // F4
            Triple(0.95, 440.00, 0.45), // A4
            Triple(1.50, 523.25, 0.95), // C5 (long sustained brass)
            Triple(2.60, 587.33, 0.45), // D5
            Triple(3.15, 523.25, 0.45), // C5
            Triple(3.70, 440.00, 0.85)  // A4 (sustained)
        )
        notes.forEach { (t, f, d) -> addTrumpet(pcm, t, f, d, amp = 0.70) }

        val res = analyzer.analyzeMonoSamples(pcm, sr)
        val chart = generator.generateChart("trumpet_solo", Difficulty.NORMAL, res)
        printChartDebug("Scenario 4: Solo Terompet", res, chart)

        assertTrue("Expected trumpet lead notes, got ${chart.notes.size}", chart.notes.size >= 5)
        assertTrue("Trumpet notes should be marked MELODY_ACTIVE", chart.notes.all { it.activityState == MelodyActivityState.MELODY_ACTIVE })
        assertTrue("Long sustained trumpet notes should produce hold notes", chart.notes.any { it.durationMs >= 250L })
    }

    @Test
    fun scenario5_drumsOnlySection_marksMelodyInactiveAndUsesDrumFiller() {
        val durationSec = 5.0
        val pcm = FloatArray((durationSec * sr).toInt())
        var t = 0.4
        while (t < 4.5) {
            addKick(pcm, t, amp = 0.88)
            addSnare(pcm, t + 0.5, amp = 0.65)
            t += 1.0
        }

        val res = analyzer.analyzeMonoSamples(pcm, sr)
        val chart = generator.generateChart("drums_only", Difficulty.NORMAL, res)
        printChartDebug("Scenario 5: Drums Only", res, chart)

        assertTrue("Drums-only song should mark MELODY_INACTIVE segments", res.activitySegments.any { it.state == MelodyActivityState.MELODY_INACTIVE })
        assertTrue("Drums should be allowed as filler when melody is inactive", chart.notes.isNotEmpty())
        assertTrue("Drum-only notes must be flagged as filler / MELODY_INACTIVE", chart.notes.all { it.isFiller && it.activityState == MelodyActivityState.MELODY_INACTIVE })
        assertTrue("Switch reason should describe inactive melody fallback", chart.notes.all { it.switchReason.isNotBlank() })
    }

    @Test
    fun scenario6_melodyWithSilentPause_doesNotForceFillSilence() {
        val durationSec = 7.0
        val pcm = FloatArray((durationSec * sr).toInt())
        // Phrase 1: 0.4s..2.1s
        addGuitar(pcm, 0.40, 392.00, 0.35, 0.70)
        addGuitar(pcm, 0.85, 440.00, 0.35, 0.70)
        addGuitar(pcm, 1.30, 493.88, 0.35, 0.70)
        addGuitar(pcm, 1.75, 587.33, 0.35, 0.70)
        // Silent rest: 2.2s..4.5s (2.3 seconds of silence!)
        // Phrase 2: 4.5s..6.1s
        addGuitar(pcm, 4.50, 587.33, 0.35, 0.70)
        addGuitar(pcm, 4.95, 493.88, 0.35, 0.70)
        addGuitar(pcm, 5.40, 440.00, 0.35, 0.70)
        addGuitar(pcm, 5.85, 392.00, 0.35, 0.70)

        val res = analyzer.analyzeMonoSamples(pcm, sr)
        val chart = generator.generateChart("melody_pause", Difficulty.NORMAL, res)
        printChartDebug("Scenario 6: Jeda Melodi Hening", res, chart)

        val notesInSilence = chart.notes.filter { it.timeMs in 2400L..4250L }
        assertTrue("Silent pause must NOT be force-filled; found $notesInSilence", notesInSilence.isEmpty())
        assertTrue("Should detect phrase-end MELODY_INACTIVE segment", res.activitySegments.any { it.state == MelodyActivityState.MELODY_INACTIVE && it.startMs in 1900L..3200L })
        assertTrue("Should detect both phrases", chart.notes.any { it.timeMs < 2200L } && chart.notes.any { it.timeMs > 4300L })
    }

    @Test
    fun scenario7_songSwitchingGuitarToDrumBreakToPiano_switchesCleanlyWithNoOverlap() {
        val durationSec = 14.0
        val pcm = FloatArray((durationSec * sr).toInt())

        // 0.5 - 4.0s: Guitar lead + bass/drum accompaniment
        val guitarPhrase = listOf(0.5 to 329.63, 0.95 to 392.00, 1.40 to 440.00, 1.85 to 493.88, 2.30 to 587.33, 2.75 to 493.88, 3.20 to 440.00, 3.65 to 392.00)
        guitarPhrase.forEach { (t, f) -> addGuitar(pcm, t, f, 0.36, amp = 0.68) }
        var dt = 0.5
        while (dt < 4.0) {
            addKick(pcm, dt, amp = 0.68)
            addBass(pcm, dt, 82.41, 0.25, amp = 0.45)
            dt += 0.45
        }

        // 4.3 - 6.8s: Lead stops -> drum break filler allowed
        var breakT = 4.6
        while (breakT <= 6.5) {
            addKick(pcm, breakT, amp = 0.85)
            addSnare(pcm, breakT + 0.35, amp = 0.65)
            breakT += 0.70
        }

        // 7.4 - 11.2s: Piano lead takes over (plus soft drums underneath which must be ignored)
        val pianoPhrase = listOf(7.4 to 523.25, 7.9 to 587.33, 8.4 to 659.25, 8.9 to 783.99, 9.4 to 659.25, 9.9 to 587.33, 10.4 to 523.25, 10.9 to 440.00)
        pianoPhrase.forEach { (t, f) -> addPiano(pcm, t, f, 0.42, amp = 0.70) }
        var dt2 = 7.4
        while (dt2 < 11.2) {
            addKick(pcm, dt2, amp = 0.60)
            dt2 += 0.50
        }

        val res = analyzer.analyzeMonoSamples(pcm, sr)
        val chart = generator.generateChart("guitar_to_piano", Difficulty.HARD, res)
        val report = ChartValidator.validate(chart, res)
        printChartDebug("Scenario 7: Guitar -> Drum Break -> Piano", res, chart)

        val guitarNotes = chart.notes.filter { it.timeMs in 400L..4000L }
        val breakNotes = chart.notes.filter { it.timeMs in 4550L..6850L }
        val pianoNotes = chart.notes.filter { it.timeMs in 7300L..11400L }

        assertTrue("Guitar section should have active lead notes", guitarNotes.count { !it.isFiller } >= 5)
        assertTrue("Guitar section must suppress drums", guitarNotes.none { it.isFiller })
        assertTrue("Drum break should be filled with MELODY_INACTIVE drum filler", breakNotes.any { it.isFiller && it.activityState == MelodyActivityState.MELODY_INACTIVE })
        assertTrue("Piano section should return to MELODY_ACTIVE lead notes", pianoNotes.count { !it.isFiller } >= 5)
        assertTrue("Piano section must suppress drums", pianoNotes.none { it.isFiller })
        assertTrue("Must have distinct MELODY_ACTIVE and MELODY_INACTIVE segments", report.activeSegmentCount >= 2 && report.inactiveSegmentCount >= 1)
        assertNoOverlapBetweenLeadAndFiller(chart.notes)

        // Check that timestamps match original audio (zero BPM-grid drift)
        val pianoHit = pianoNotes.minByOrNull { abs(it.timeMs - 8400L) }
        assertTrue("Piano E5 timestamp should stay close to 8400ms (got ${pianoHit?.timeMs})", pianoHit != null && abs(pianoHit.timeMs - 8400L) <= 65L)

        // Check instrument classification on both halves
        val guitarInstSet = guitarNotes.filter { !it.isFiller }.map { it.instrument }.toSet()
        val pianoInstSet = pianoNotes.filter { !it.isFiller }.map { it.instrument }.toSet()
        println("Guitar section instruments: $guitarInstSet | Piano section instruments: $pianoInstSet")
        assertTrue("Guitar section should detect guitar or melodic lead (not DRUMS/NONE)", guitarInstSet.none { it == LeadInstrument.DRUMS || it == LeadInstrument.NONE })
        assertTrue("Piano section should detect piano or melodic lead (not DRUMS/NONE)", pianoInstSet.none { it == LeadInstrument.DRUMS || it == LeadInstrument.NONE })
    }

    @Test
    fun dualStream_shortGapDoesNotEndMelodyPhrase() {
        val durationSec = 4.5
        val pcm = FloatArray((durationSec * sr).toInt())
        // 500ms gaps between notes (intra-phrase articulation, NOT phrase end)
        val phrase = listOf(0.4 to 392.0, 0.9 to 440.0, 1.4 to 493.88, 1.9 to 587.33, 2.4 to 659.25)
        phrase.forEach { (t, f) -> addGuitar(pcm, t, f, 0.30, amp = 0.65) }
        // Loud drum hit right inside the short 500ms inter-note gap must be suppressed
        addKick(pcm, 0.68, amp = 0.90)
        addKick(pcm, 1.18, amp = 0.90)
        addKick(pcm, 1.68, amp = 0.90)

        val res = analyzer.analyzeMonoSamples(pcm, sr)
        val chart = generator.generateChart("short_gap", Difficulty.HARD, res)
        printChartDebug("Intra-phrase short gap test", res, chart)

        val duringPhrase = chart.notes.filter { it.timeMs in 350L..2700L }
        assertTrue("Short gaps within a melody phrase must NOT trigger drum filler", duringPhrase.none { it.isFiller })
        assertTrue("Lead phrase should remain a continuous MELODY_ACTIVE segment", res.activitySegments.count { it.state == MelodyActivityState.MELODY_ACTIVE && it.startMs < 2600L } == 1)
    }
}
