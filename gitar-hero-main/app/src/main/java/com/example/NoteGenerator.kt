package com.example

import kotlin.math.abs
import kotlin.math.ln
import kotlin.math.max

/**
 * Validator hasil NoteChart terhadap timestamp deteksi audio asli & aturan Lead Melody Priority.
 * Memastikan tidak ada not karangan, tidak ada pergeseran ke grid BPM, tidak ada tabrakan
 * pengiring vs melodi utama, dan melaporkan instrumen prioritas + jumlah segmen aktif/inaktif.
 */
object ChartValidator {

    fun validate(
        chart: NoteChart,
        analysis: AnalysisResult,
        rejectedLowConfidenceCount: Int = 0,
    ): ChartValidationReport {
        val totalNotes = chart.notes.size
        val melodyNotes = chart.notes.count { !it.isFiller && it.source.isMelodic }
        val secondaryNotes = chart.notes.count { it.source == NoteSource.SECONDARY || (it.isFiller && it.source.isMelodic) }
        val drumNotes = chart.notes.count { it.source == NoteSource.DRUM }

        val referenceOnsets = if (analysis.leadMelodyOnsets.isNotEmpty() || analysis.accompanimentOnsets.isNotEmpty()) {
            (analysis.leadMelodyOnsets + analysis.accompanimentOnsets).sortedBy { it.timeMs }
        } else {
            analysis.onsets
        }

        var alignedCount = 0
        var maxErr = 0L
        var confSum = 0f

        for (note in chart.notes) {
            confSum += note.confidence
            val nearestErr = if (referenceOnsets.isEmpty()) {
                Long.MAX_VALUE
            } else {
                findNearestOnsetErrorMs(referenceOnsets, note.timeMs)
            }
            if (nearestErr <= 12L) alignedCount++
            if (nearestErr != Long.MAX_VALUE && nearestErr > maxErr) maxErr = nearestErr
        }

        val alignedPct = if (totalNotes > 0) (alignedCount * 100f / totalNotes) else 100f
        val avgConf = if (totalNotes > 0) (confSum / totalNotes) else 0f

        val dur = chart.durationMs.coerceAtLeast(1L)
        val labels = arrayOf("Intro", "Verse", "Reff", "Interlude", "Outro")
        val sections = ArrayList<SectionCoverage>(5)
        for (i in 0 until 5) {
            val start = (dur * i) / 5L
            val end = (dur * (i + 1)) / 5L
            val inSec = chart.notes.filter {
                if (i == 4) it.timeMs in start..end else it.timeMs >= start && it.timeMs < end
            }
            val melC = inSec.count { it.source.isMelodic }
            val drmC = inSec.count { it.source == NoteSource.DRUM }
            val secConf = if (inSec.isNotEmpty()) inSec.map { it.confidence }.average().toFloat() else 0f
            sections.add(SectionCoverage(labels[i], start, end, melC, drmC, secConf))
        }

        val activeSegs = analysis.activitySegments.count { it.state == MelodyActivityState.MELODY_ACTIVE }
        val inactiveSegs = analysis.activitySegments.count { it.state == MelodyActivityState.MELODY_INACTIVE }
        val primaryInsts = chart.notes
            .filter { !it.isFiller && it.instrument.isLeadCapable }
            .groupingBy { it.instrument.shortLabel }
            .eachCount()
            .entries
            .sortedByDescending { it.value }
            .map { "${it.key}(${it.value})" }

        val emptySections = sections.filter { it.melodyNotes + it.drumNotes == 0 }.map { it.label }
        val summary = when {
            totalNotes == 0 -> "Tidak ada not terdeteksi — audio mungkin terlalu sunyi atau hening."
            alignedPct < 98f -> "Peringatan: ${"%.1f".format(alignedPct)}% not selaras onset (cek edit manual)."
            melodyNotes == 0 && drumNotes > 0 -> "Mode pengisi drum penuh ($drumNotes note) — tidak ada melodi utama."
            primaryInsts.isNotEmpty() -> "Prioritas: ${primaryInsts.joinToString(", ")} • Aktif:$activeSegs Jeda:$inactiveSegs" +
                if (emptySections.isNotEmpty()) " • Hening:${emptySections.joinToString(",")}" else ""
            else -> "Valid ${"%.0f".format(alignedPct)}% • M:$melodyNotes Pengisi:${secondaryNotes + drumNotes}"
        }

        return ChartValidationReport(
            totalNotes = totalNotes,
            melodyNotes = melodyNotes,
            secondaryNotes = secondaryNotes,
            drumNotes = drumNotes,
            alignedPercent = alignedPct,
            maxTimingErrorMs = maxErr,
            avgConfidence = avgConf,
            rejectedLowConfidenceCount = rejectedLowConfidenceCount,
            sections = sections,
            summaryNote = summary,
            activeSegmentCount = activeSegs,
            inactiveSegmentCount = inactiveSegs,
            primaryInstruments = primaryInsts,
        )
    }

    private fun findNearestOnsetErrorMs(onsets: List<DetectedOnset>, timeMs: Long): Long {
        var lo = 0
        var hi = onsets.lastIndex
        while (lo <= hi) {
            val mid = (lo + hi) ushr 1
            if (onsets[mid].timeMs < timeMs) lo = mid + 1 else hi = mid - 1
        }
        var best = Long.MAX_VALUE
        if (lo in onsets.indices) best = minOf(best, abs(onsets[lo].timeMs - timeMs))
        if (lo - 1 in onsets.indices) best = minOf(best, abs(onsets[lo - 1].timeMs - timeMs))
        return best
    }
}

/**
 * NoteGenerator v9 — Lead Melody Priority Generator:
 *
 * ATURAN KETAT:
 * 1. Jalur Melodi Utama (`analysis.leadMelodyOnsets`) SELALU menjadi sumber note pertama.
 * 2. Jalur Instrumen Pengiring (`analysis.accompanimentOnsets`) HANYA boleh dipakai pada segmen
 *    `MELODY_INACTIVE` yang cukup panjang, dengan urutan prioritas:
 *    (1) Melodi sekunder -> (2) Drum/perkusi -> (3) Ritme lainnya.
 * 3. Tidak ada penyeimbang warna yang mengacak urutan pitch melodi!
 * 4. Tidak ada chord palsu / note tambahan buatan!
 * 5. Posisi lane mengikuti pitch MIDI asli secara linear (nada naik -> lane naik, nada turun -> lane turun,
 *    nada sama -> lane sama).
 * 6. Nada panjang menjadi hold note; nada cepat tetap berdekatan; jeda melodi hening tidak diisi paksa.
 * 7. Timestamp 100% asli dari serangan audio (nol BPM-grid snapping).
 */
class NoteGenerator {

    companion object {
        private const val FILLER_GUARD_BEFORE_LEAD_MS = 280L
        private const val FILLER_GUARD_AFTER_LEAD_MS = 380L
        private const val MIN_MIDI_SPAN = 8f
    }

    var lastValidationReport: ChartValidationReport? = null
        private set

    fun generateChart(
        trackId: String,
        difficulty: Difficulty,
        analysis: AnalysisResult,
        cacheKey: String = trackId,
    ): NoteChart {
        val maxLane = difficulty.maxLaneIndex.coerceIn(0, NoteChart.LANE_COUNT - 1)
        val laneCountActive = maxLane + 1
        val durationSec = (analysis.durationMs / 1000f).coerceAtLeast(4f)

        // Gunakan 2 jalur terpisah jika tersedia (v9+); fallback ke onsets legacy hanya untuk data lama
        val rawLeadStream = if (analysis.leadMelodyOnsets.isNotEmpty() || analysis.accompanimentOnsets.isNotEmpty()) {
            analysis.leadMelodyOnsets.sortedBy { it.timeMs }
        } else {
            analysis.onsets.filter { it.source.isMelodic && !it.isFiller }.sortedBy { it.timeMs }
        }
        val rawAccStream = if (analysis.leadMelodyOnsets.isNotEmpty() || analysis.accompanimentOnsets.isNotEmpty()) {
            analysis.accompanimentOnsets.sortedBy { it.timeMs }
        } else {
            analysis.onsets.filter { it.source == NoteSource.DRUM || it.isFiller }.sortedBy { it.timeMs }
        }

        val minConfidence = when (difficulty) {
            Difficulty.EASY -> 0.34f
            Difficulty.NORMAL -> 0.27f
            Difficulty.HARD -> 0.22f
            Difficulty.EXPERT -> 0.18f
        }
        val minScore = difficulty.energyThreshold * 0.78f
        var rejectedLowConf = 0

        // ---- PRIORITAS 1: Filter jalur MELODI UTAMA saja ----
        val filteredLead = ArrayList<DetectedOnset>(rawLeadStream.size)
        for (onset in rawLeadStream) {
            val effectiveEnergy = max(onset.strength, onset.localProminence * 0.88f)
            val confOk = onset.confidence >= minConfidence || (onset.pitchConfidence >= 0.40f && onset.pitchHz > 20f)
            val energyOk = if (onset.isLegatoTransition) effectiveEnergy >= minScore * 0.76f else effectiveEnergy >= minScore
            if (confOk && energyOk) {
                filteredLead.add(onset)
            } else {
                rejectedLowConf++
            }
        }

        // Bila ambang terlalu ketat pada audio lembut, selamatkan melodi asli yang berkeyakinan layak
        val leadBase = if (filteredLead.size < 4 && rawLeadStream.isNotEmpty()) {
            val fallbackConf = rawLeadStream.filter { it.confidence >= 0.24f }
            if (fallbackConf.isNotEmpty()) {
                val p30 = fallbackConf.map { max(it.strength, it.localProminence) }.sorted()[(fallbackConf.size * 0.30f).toInt()]
                fallbackConf.filter { max(it.strength, it.localProminence) >= p30 }
            } else {
                rawLeadStream
            }
        } else {
            filteredLead
        }

        val minSpacingForDiff = when (difficulty) {
            Difficulty.EASY -> 340L
            Difficulty.NORMAL -> 195L
            Difficulty.HARD -> 118L
            Difficulty.EXPERT -> 78L
        }

        // Jaga jarak minimum antar-note melodi utama tanpa merusak timestamp asli
        val spacedLead = spaceOnsetsKeepingStrongest(leadBase, minSpacingForDiff)

        // Batasi hanya bila kepadatan ekstrem melebihi batas manusia pada difficulty terkait
        val maxAllowed = (durationSec * difficulty.maxNotesPerSec).toInt().coerceAtLeast(32)
        val finalLead = if (spacedLead.size > maxAllowed) {
            spacedLead.sortedByDescending { it.confidence * 0.50f + it.salience * 0.25f + it.strength * 0.25f }
                .take(maxAllowed)
                .sortedBy { it.timeMs }
        } else {
            spacedLead
        }

        // ---- PRIORITAS 2: Gunakan segmentasi aktivitas melodi (atau hitung ulang bila belum tersedia) ----
        val activitySegments = if (analysis.activitySegments.isNotEmpty()) {
            analysis.activitySegments
        } else {
            MelodyDetector.buildMelodyActivitySegments(
                leadEvents = finalLead,
                accompanimentEvents = rawAccStream,
                frames = emptyList(),
                contourHz = FloatArray(0),
                durationMs = analysis.durationMs,
            )
        }

        // ---- PRIORITAS 3: Ambil PENGIRING HANYA pada segmen MELODY_INACTIVE (nol tabrakan!) ----
        val chosenFillerList = ArrayList<DetectedOnset>()
        val inactiveSegments = activitySegments.filter { it.state == MelodyActivityState.MELODY_INACTIVE }

        for (seg in inactiveSegments) {
            val hasPrevLead = finalLead.any { it.timeMs <= seg.startMs }
            val hasNextLead = finalLead.any { it.timeMs >= seg.endMs }
            val prevLeadNote = finalLead.lastOrNull { it.timeMs <= seg.startMs }
            val prevLeadEnd = prevLeadNote?.let { it.timeMs + max(0L, it.sustainMs) } ?: seg.startMs

            val allowedStart = if (hasPrevLead) max(seg.startMs + FILLER_GUARD_AFTER_LEAD_MS, prevLeadEnd + 220L) else seg.startMs
            val allowedEnd = if (hasNextLead) seg.endMs - FILLER_GUARD_BEFORE_LEAD_MS else seg.endMs
            if (allowedEnd <= allowedStart) continue

            val segDurMs = seg.endMs - seg.startMs
            val allowedDurMs = allowedEnd - allowedStart
            val isMelodicSong = finalLead.isNotEmpty()
            val isLongNonMelodicBreak = !isMelodicSong || (segDurMs >= 2200L && allowedDurMs >= 1200L)
            val isSecondaryBreak = !isMelodicSong || (segDurMs >= 1200L && allowedDurMs >= 600L)
            if (!isSecondaryBreak) continue

            val candidatesInGap = rawAccStream.filter { acc ->
                acc.timeMs in allowedStart..allowedEnd &&
                    !collidesWithAnyLead(acc.timeMs, finalLead, FILLER_GUARD_AFTER_LEAD_MS, FILLER_GUARD_BEFORE_LEAD_MS)
            }
            if (candidatesInGap.isEmpty()) continue

            // Urutan prioritas pengisi: (1) Melodi sekunder -> (2) Drum/perkusi -> (3) Ritme lainnya
            val secMel = candidatesInGap.filter {
                it.instrument == LeadInstrument.SECONDARY_MELODY &&
                    it.confidence >= max(0.30f, minConfidence)
            }
            val drums = if (isLongNonMelodicBreak) {
                candidatesInGap.filter {
                    (it.instrument == LeadInstrument.DRUMS || it.source == NoteSource.DRUM) &&
                        if (!isMelodicSong) {
                            it.confidence >= 0.24f && max(it.strength, it.localProminence) >= minScore * 0.85f
                        } else {
                            it.confidence >= 0.48f && it.strength >= 0.44f
                        }
                }
            } else {
                emptyList()
            }
            val rhythm = if (isLongNonMelodicBreak) {
                candidatesInGap.filter {
                    it.instrument == LeadInstrument.RHYTHM_ACC &&
                        it.confidence >= 0.38f &&
                        max(it.strength, it.localProminence) >= minScore
                }
            } else {
                emptyList()
            }

            val selectedRaw = when {
                secMel.isNotEmpty() -> secMel
                drums.isNotEmpty() -> drums
                else -> rhythm
            }
            if (selectedRaw.isEmpty()) continue
            val spacedFiller = spaceOnsetsKeepingStrongest(selectedRaw, max(minSpacingForDiff, 130L))
            // Keep short intro count-ins clean (Guitar Hero style) unless there is a sustained groove before lead entry
            val isShortIntroCountIn = !hasPrevLead && hasNextLead && seg.endMs <= 4500L && spacedFiller.size < 6
            if (isShortIntroCountIn) continue
            // On melodic songs, never clutter a break with only 1-2 stray drum/rhythm blips
            if (isMelodicSong && secMel.isEmpty() && spacedFiller.size < 3) continue

            val reasonText = seg.reason.ifBlank {
                "Melodi utama tidak aktif → pengisi: ${selectedRaw.firstOrNull()?.instrument?.displayName ?: "Pengiring"}"
            }
            for (f in spacedFiller) {
                chosenFillerList.add(f.copy(isFiller = true, switchReason = reasonText))
            }
        }

        // Gabung jalur utama + pengisi non-bentrok berdasarkan timestamp asli
        val combinedEvents = (finalLead + chosenFillerList).sortedBy { it.timeMs }

        // Hitung rentang pitch MIDI MURNI dari jalur MELODI UTAMA (tidak dicampur bass/drum!)
        val leadMidis = finalLead
            .filter { it.pitchHz > 20f && it.pitchConfidence >= 0.14f }
            .map { MelodyDetector.hzToMidi(it.pitchHz) }
            .sorted()

        val (refLowMidi, refSpanMidi) = if (leadMidis.size >= 2) {
            val pLow = percentileValue(leadMidis, 0.03f)
            val pHigh = percentileValue(leadMidis, 0.97f)
            val rawSpan = (pHigh - pLow)
            if (rawSpan < MIN_MIDI_SPAN) {
                val center = (pLow + pHigh) * 0.5f
                (center - MIN_MIDI_SPAN * 0.5f) to MIN_MIDI_SPAN
            } else {
                pLow to rawSpan
            }
        } else if (leadMidis.size == 1) {
            (leadMidis[0] - 6f) to 12f
        } else {
            48f to 24f // default C3..C5 bila hanya drum
        }

        // Susun rentang pitch per-frasa (60% lokal frasa + 40% global lagu) agar setiap riff/bagian
        // mengalir ekspresif di 5 jalur seperti Guitar Hero namun tetap 100% monoton mengikuti pitch asli
        // (nada naik -> lane kanan, nada turun -> lane kiri, nada sama -> lane sama persis).
        val globalCenter = refLowMidi + refSpanMidi * 0.5f
        val phraseRangeByTime = HashMap<Long, Pair<Float, Float>>()
        if (finalLead.isNotEmpty()) {
            val phrases = ArrayList<MutableList<DetectedOnset>>()
            var curPhrase = mutableListOf(finalLead[0])
            for (k in 1 until finalLead.size) {
                val prev = finalLead[k - 1]
                val cur = finalLead[k]
                val gap = cur.timeMs - (prev.timeMs + max(0L, prev.sustainMs))
                if (gap > 1100L || (cur.instrument != prev.instrument && gap >= 450L)) {
                    phrases.add(curPhrase)
                    curPhrase = mutableListOf(cur)
                } else {
                    curPhrase.add(cur)
                }
            }
            phrases.add(curPhrase)
            for (ph in phrases) {
                val pMidis = ph.filter { it.pitchHz > 20f && it.pitchConfidence >= 0.14f }
                    .map { MelodyDetector.hzToMidi(it.pitchHz) }
                    .sorted()
                val rangePair = if (pMidis.size >= 4) {
                    val locLo = percentileValue(pMidis, 0.05f)
                    val locHi = percentileValue(pMidis, 0.95f)
                    val locSpan = max(locHi - locLo, 9f)
                    val locCenter = (locLo + locHi) * 0.5f
                    val blendedCenter = locCenter * 0.65f + globalCenter * 0.35f
                    val blendedSpan = max(locSpan * 0.65f + refSpanMidi * 0.35f, 9f)
                    (blendedCenter - blendedSpan * 0.5f) to blendedSpan
                } else {
                    refLowMidi to refSpanMidi
                }
                for (ev in ph) phraseRangeByTime[ev.timeMs] = rangePair
            }
        }

        // Susun Note akhir secara MURNI (tanpa penyeimbang warna, tanpa chord palsu!)
        val notes = ArrayList<Note>(combinedEvents.size)
        var nextId = 1L

        for ((idx, onset) in combinedEvents.withIndex()) {
            val eventTime = onset.timeMs.coerceAtLeast(0L)
            val chosenLane = if (onset.source == NoteSource.DRUM) {
                mapDrumToLane(onset, maxLane)
            } else if (onset.pitchHz > 20f && onset.pitchConfidence >= 0.12f) {
                val (localLow, localSpan) = phraseRangeByTime[onset.timeMs] ?: (refLowMidi to refSpanMidi)
                mapPitchMidiToLane(
                    midi = MelodyDetector.hzToMidi(onset.pitchHz),
                    refLowMidi = localLow,
                    refSpanMidi = localSpan,
                    laneCount = laneCountActive,
                )
            } else {
                // Fallback spektral deterministik bila pitchHz benar-benar tidak terdeteksi
                (onset.centroidNorm.coerceIn(0f, 0.9999f) * laneCountActive).toInt().coerceIn(0, maxLane)
            }

            // Sustain/hold note hanya dari durasi dering harmonik nyata nada melodi
            val nextEventTime = combinedEvents.getOrNull(idx + 1)?.timeMs ?: (analysis.durationMs - 150L)
            val availableGap = (nextEventTime - eventTime - 60L).coerceAtLeast(0L)
            val minHold = if (difficulty == Difficulty.EASY) 300L else 210L
            val sustainMs = if (onset.source.isMelodic && !onset.isFiller && onset.sustainMs >= 210L && availableGap >= 180L) {
                val rawHold = onset.sustainMs.coerceAtMost(availableGap).coerceAtMost(2400L)
                if (rawHold >= minHold) rawHold else 0L
            } else {
                0L
            }

            val noteSource = when {
                onset.source == NoteSource.DRUM -> NoteSource.DRUM
                onset.isFiller -> NoteSource.SECONDARY
                else -> NoteSource.MELODY
            }
            val actState = if (onset.isFiller) MelodyActivityState.MELODY_INACTIVE else MelodyActivityState.MELODY_ACTIVE
            val inst = if (onset.instrument != LeadInstrument.NONE) {
                onset.instrument
            } else if (noteSource == NoteSource.DRUM) {
                LeadInstrument.DRUMS
            } else if (onset.isFiller) {
                LeadInstrument.SECONDARY_MELODY
            } else {
                LeadInstrument.GUITAR_LEAD
            }

            notes.add(
                Note(
                    id = nextId++,
                    timeMs = eventTime,
                    lane = chosenLane,
                    durationMs = sustainMs,
                    energy = onset.strength,
                    source = noteSource,
                    pitchHz = if (onset.source.isMelodic) onset.pitchHz else 0f,
                    confidence = onset.confidence,
                    instrument = inst,
                    isFiller = onset.isFiller,
                    activityState = actState,
                    switchReason = onset.switchReason.ifBlank {
                        if (onset.isFiller) "Pengisi saat melodi utama berhenti" else "Prioritas melodi utama: ${inst.displayName}"
                    },
                )
            )
        }

        val sortedNotes = notes.sortedWith(compareBy<Note> { it.timeMs }.thenBy { it.lane })
        val chart = NoteChart(
            trackId = trackId,
            difficulty = difficulty,
            bpm = analysis.bpm,
            durationMs = analysis.durationMs,
            notes = sortedNotes,
            beatGridMs = analysis.beatGridMs,
            waveformPeaks = analysis.waveformPeaks,
            isCustomEdited = false,
            cacheKey = cacheKey,
            cacheVersion = ChartStorage.CACHE_VERSION,
            bpmConfidence = analysis.bpmConfidence,
        )
        lastValidationReport = ChartValidator.validate(chart, analysis, rejectedLowConf)
        return chart
    }

    private fun mapPitchMidiToLane(
        midi: Float,
        refLowMidi: Float,
        refSpanMidi: Float,
        laneCount: Int,
    ): Int {
        val norm = ((midi - refLowMidi) / refSpanMidi.coerceAtLeast(1f)).coerceIn(0f, 0.9999f)
        return (norm * laneCount).toInt().coerceIn(0, laneCount - 1)
    }

    private fun mapDrumToLane(onset: DetectedOnset, maxLane: Int): Int {
        val ratio = when {
            onset.bassRatio >= 0.45f -> 0.08f   // kick / tom rendah -> kiri
            onset.highRatio >= 0.45f -> 0.92f   // hi-hat / cymbal -> kanan
            else -> 0.50f                       // snare / mid-percussion -> tengah
        }
        return (ratio * (maxLane + 1)).toInt().coerceIn(0, maxLane)
    }

    private fun spaceOnsetsKeepingStrongest(
        onsets: List<DetectedOnset>,
        minSpacingMs: Long,
    ): List<DetectedOnset> {
        val out = ArrayList<DetectedOnset>(onsets.size)
        for (o in onsets.sortedBy { it.timeMs }) {
            val prev = out.lastOrNull()
            if (prev == null || (o.timeMs - prev.timeMs) >= minSpacingMs) {
                out.add(o)
            } else {
                val prevPrio = prev.strength * 0.55f + prev.confidence * 0.45f
                val curPrio = o.strength * 0.55f + o.confidence * 0.45f
                if (curPrio > prevPrio * 1.06f) {
                    out[out.lastIndex] = o
                }
            }
        }
        return out
    }

    private fun collidesWithAnyLead(
        timeMs: Long,
        leadEvents: List<DetectedOnset>,
        afterLeadGuardMs: Long,
        beforeLeadGuardMs: Long,
    ): Boolean {
        for (lead in leadEvents) {
            val start = lead.timeMs - beforeLeadGuardMs
            val end = lead.timeMs + max(afterLeadGuardMs, lead.sustainMs + 200L)
            if (timeMs in start..end) return true
        }
        return false
    }

    private fun percentileValue(sorted: List<Float>, fraction: Float): Float {
        if (sorted.isEmpty()) return 60f
        if (sorted.size == 1) return sorted[0]
        val pos = (fraction.coerceIn(0f, 1f) * (sorted.size - 1))
        val lo = pos.toInt().coerceIn(0, sorted.lastIndex)
        val hi = (lo + 1).coerceIn(0, sorted.lastIndex)
        val frac = pos - lo
        return sorted[lo] * (1f - frac) + sorted[hi] * frac
    }
}
