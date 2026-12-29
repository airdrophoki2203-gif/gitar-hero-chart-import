package com.example

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.io.RandomAccessFile
import java.security.MessageDigest

/**
 * Tingkat kesulitan gameplay dengan parameter kerapatan note, jumlah jalur, dan jendela timing.
 */
enum class Difficulty(
    val displayName: String,
    val maxLaneIndex: Int,
    val minSpacingMs: Long,
    val energyThreshold: Float,
    val targetNotesPerSec: Float,
    val maxNotesPerSec: Float,
    val chordProbability: Float,
    val perfectWindowMs: Long,
    val greatWindowMs: Long,
    val goodWindowMs: Long,
    val missWindowMs: Long,
) {
    EASY(
        displayName = "EASY",
        maxLaneIndex = 2,
        minSpacingMs = 420L,
        energyThreshold = 0.36f,
        targetNotesPerSec = 1.25f,
        maxNotesPerSec = 2.1f,
        chordProbability = 0.0f,
        perfectWindowMs = 62L,
        greatWindowMs = 112L,
        goodWindowMs = 158L,
        missWindowMs = 190L,
    ),
    NORMAL(
        displayName = "NORMAL",
        maxLaneIndex = 4,
        minSpacingMs = 230L,
        energyThreshold = 0.25f,
        targetNotesPerSec = 2.25f,
        maxNotesPerSec = 3.7f,
        chordProbability = 0.09f,
        perfectWindowMs = 52L,
        greatWindowMs = 96L,
        goodWindowMs = 138L,
        missWindowMs = 170L,
    ),
    HARD(
        displayName = "HARD",
        maxLaneIndex = 4,
        minSpacingMs = 148L,
        energyThreshold = 0.17f,
        targetNotesPerSec = 3.4f,
        maxNotesPerSec = 5.4f,
        chordProbability = 0.18f,
        perfectWindowMs = 46L,
        greatWindowMs = 86L,
        goodWindowMs = 126L,
        missWindowMs = 152L,
    ),
    EXPERT(
        displayName = "EXPERT",
        maxLaneIndex = 4,
        minSpacingMs = 96L,
        energyThreshold = 0.11f,
        targetNotesPerSec = 4.6f,
        maxNotesPerSec = 7.4f,
        chordProbability = 0.28f,
        perfectWindowMs = 38L,
        greatWindowMs = 74L,
        goodWindowMs = 112L,
        missWindowMs = 138L,
    );

    companion object {
        fun fromName(name: String?): Difficulty =
            entries.firstOrNull { it.name == name } ?: NORMAL
    }
}

enum class HitJudgment(val label: String, val baseScore: Int, val accuracyWeight: Float) {
    PERFECT("PERFECT", 300, 1.0f),
    GREAT("GREAT", 200, 0.78f),
    GOOD("GOOD", 100, 0.45f),
    MISS("MISS", 0, 0.0f),
}

enum class NoteHitState {
    PENDING,
    HOLDING,
    HIT,
    MISSED,
}

enum class TrackCacheStatus {
    NOT_ANALYZED,
    ANALYZING,
    READY_CACHED,
    READY_CUSTOM,
}

enum class NoteSource {
    MELODY,
    SECONDARY,
    DRUM,
    GUITAR; // alias legacy untuk kompatibilitas chart kustom lama

    val isMelodic: Boolean get() = this != DRUM

    companion object {
        fun fromName(name: String?): NoteSource = when (name) {
            DRUM.name -> DRUM
            SECONDARY.name -> SECONDARY
            GUITAR.name -> MELODY
            else -> MELODY
        }
    }
}

/**
 * Klasifikasi sumber instrumen dominan berbasis ciri spektral, harmonik, attack, dan sustain.
 * Digunakan oleh sistem Lead Melody Priority untuk memisahkan jalur melodi utama vs pengiring.
 */
enum class LeadInstrument(
    val displayName: String,
    val shortLabel: String,
    val isLeadCapable: Boolean,
) {
    GUITAR_LEAD("Gitar Lead / Solo", "GITAR", true),
    PIANO_KEYS("Piano / Keyboard", "PIANO", true),
    TRUMPET_BRASS("Terompet / Brass", "TRMPT", true),
    SAXOPHONE("Saksofon", "SAX", true),
    VIOLIN_STRINGS("Biola / Strings", "BIOLA", true),
    FLUTE_WOODWIND("Flute / Tiup", "FLUTE", true),
    SYNTH_LEAD("Synth Lead", "SYNTH", true),
    MELODIC_BASS("Bass Melodis", "BASS", true),
    SECONDARY_MELODY("Melodi Sekunder", "SEKUN", false),
    DRUMS("Drum / Perkusi", "DRUM", false),
    RHYTHM_ACC("Ritme / Pengiring", "RITME", false),
    NONE("Jeda / Hening", "HENING", false);

    companion object {
        fun fromName(name: String?): LeadInstrument =
            entries.firstOrNull { it.name == name } ?: NONE
    }
}

/**
 * Status aktivitas melodi utama pada rentang waktu tertentu.
 */
enum class MelodyActivityState(val label: String) {
    MELODY_ACTIVE("MELODY ACTIVE"),
    MELODY_INACTIVE("MELODY INACTIVE");

    companion object {
        fun fromName(name: String?): MelodyActivityState =
            entries.firstOrNull { it.name == name } ?: MELODY_INACTIVE
    }
}

/**
 * Segmen status aktivitas melodi utama beserta instrumen prioritas dan alasan pergantian sumber.
 */
data class MelodyActivitySegment(
    val startMs: Long,
    val endMs: Long,
    val state: MelodyActivityState,
    val instrument: LeadInstrument,
    val avgPitchHz: Float = 0f,
    val avgConfidence: Float = 0f,
    val reason: String = "",
)

data class Note(
    val id: Long,
    val timeMs: Long,
    val lane: Int,
    val durationMs: Long = 0L,
    val energy: Float = 0.7f,
    val isUserEdited: Boolean = false,
    val source: NoteSource = NoteSource.MELODY,
    val pitchHz: Float = 0f,
    val confidence: Float = 0.7f,
    val instrument: LeadInstrument = LeadInstrument.NONE,
    val isFiller: Boolean = false,
    val activityState: MelodyActivityState = MelodyActivityState.MELODY_ACTIVE,
    val switchReason: String = "",
)

data class SectionCoverage(
    val label: String,
    val startMs: Long,
    val endMs: Long,
    val melodyNotes: Int,
    val drumNotes: Int,
    val avgConfidence: Float,
)

data class ChartValidationReport(
    val totalNotes: Int = 0,
    val melodyNotes: Int = 0,
    val secondaryNotes: Int = 0,
    val drumNotes: Int = 0,
    val alignedPercent: Float = 100f,
    val maxTimingErrorMs: Long = 0L,
    val avgConfidence: Float = 0f,
    val rejectedLowConfidenceCount: Int = 0,
    val sections: List<SectionCoverage> = emptyList(),
    val summaryNote: String = "",
    val activeSegmentCount: Int = 0,
    val inactiveSegmentCount: Int = 0,
    val primaryInstruments: List<String> = emptyList(),
) {
    fun toJson(): JSONObject = JSONObject().apply {
        put("totalNotes", totalNotes)
        put("melodyNotes", melodyNotes)
        put("secondaryNotes", secondaryNotes)
        put("drumNotes", drumNotes)
        put("alignedPercent", alignedPercent.toDouble())
        put("maxTimingErrorMs", maxTimingErrorMs)
        put("avgConfidence", avgConfidence.toDouble())
        put("rejectedLowConfidenceCount", rejectedLowConfidenceCount)
        put("summaryNote", summaryNote)
        put("activeSegmentCount", activeSegmentCount)
        put("inactiveSegmentCount", inactiveSegmentCount)
        val piArr = JSONArray()
        for (p in primaryInstruments) piArr.put(p)
        put("primaryInstruments", piArr)
        val arr = JSONArray()
        for (s in sections) {
            arr.put(
                JSONObject().apply {
                    put("label", s.label)
                    put("startMs", s.startMs)
                    put("endMs", s.endMs)
                    put("melodyNotes", s.melodyNotes)
                    put("drumNotes", s.drumNotes)
                    put("avgConfidence", s.avgConfidence.toDouble())
                }
            )
        }
        put("sections", arr)
    }

    companion object {
        fun fromJson(obj: JSONObject): ChartValidationReport {
            val sec = ArrayList<SectionCoverage>()
            val arr = obj.optJSONArray("sections")
            if (arr != null) {
                for (i in 0 until arr.length()) {
                    val o = arr.getJSONObject(i)
                    sec.add(
                        SectionCoverage(
                            label = o.optString("label", "Bagian ${i + 1}"),
                            startMs = o.optLong("startMs", 0L),
                            endMs = o.optLong("endMs", 0L),
                            melodyNotes = o.optInt("melodyNotes", 0),
                            drumNotes = o.optInt("drumNotes", 0),
                            avgConfidence = o.optDouble("avgConfidence", 0.0).toFloat(),
                        )
                    )
                }
            }
            val pi = ArrayList<String>()
            val piArr = obj.optJSONArray("primaryInstruments")
            if (piArr != null) {
                for (i in 0 until piArr.length()) pi.add(piArr.optString(i, ""))
            }
            return ChartValidationReport(
                totalNotes = obj.optInt("totalNotes", 0),
                melodyNotes = obj.optInt("melodyNotes", 0),
                secondaryNotes = obj.optInt("secondaryNotes", 0),
                drumNotes = obj.optInt("drumNotes", 0),
                alignedPercent = obj.optDouble("alignedPercent", 100.0).toFloat(),
                maxTimingErrorMs = obj.optLong("maxTimingErrorMs", 0L),
                avgConfidence = obj.optDouble("avgConfidence", 0.0).toFloat(),
                rejectedLowConfidenceCount = obj.optInt("rejectedLowConfidenceCount", 0),
                sections = sec,
                summaryNote = obj.optString("summaryNote", ""),
                activeSegmentCount = obj.optInt("activeSegmentCount", 0),
                inactiveSegmentCount = obj.optInt("inactiveSegmentCount", 0),
                primaryInstruments = pi.filter { it.isNotBlank() },
            )
        }
    }
}

/**
 * Snapshot diagnostik ringan untuk Mode Debug Audio:
 * waveform, spektrogram log 24-pita, kontur pitch melodi, confidence curve, status MELODY ACTIVE/INACTIVE,
 * instrumen yang diprioritaskan, dan dua jalur data terpisah (lead melody vs accompaniment).
 */
data class AudioDebugData(
    val durationMs: Long,
    val spectrogramCols: Int,
    val spectrogramBands: Int,
    val spectrogramMinHz: Float,
    val spectrogramMaxHz: Float,
    val spectrogramValues: FloatArray, // ukuran cols * bands, rentang 0..1
    val contourTimesMs: LongArray,
    val contourPitchHz: FloatArray,
    val contourConfidence: FloatArray,
    val melodyActive: BooleanArray,
    val onsets: List<DetectedOnset> = emptyList(),
    val waveformPeaks: List<Float> = emptyList(),
    val validation: ChartValidationReport? = null,
    val activitySegments: List<MelodyActivitySegment> = emptyList(),
    val leadMelodyOnsets: List<DetectedOnset> = emptyList(),
    val accompanimentOnsets: List<DetectedOnset> = emptyList(),
    val contourInstruments: Array<LeadInstrument> = emptyArray(),
) {
    override fun equals(other: Any?): Boolean {
        if (this === other) return true
        if (other !is AudioDebugData) return false
        return durationMs == other.durationMs &&
            spectrogramCols == other.spectrogramCols &&
            spectrogramBands == other.spectrogramBands &&
            spectrogramValues.contentEquals(other.spectrogramValues) &&
            contourTimesMs.contentEquals(other.contourTimesMs) &&
            contourPitchHz.contentEquals(other.contourPitchHz) &&
            contourConfidence.contentEquals(other.contourConfidence) &&
            melodyActive.contentEquals(other.melodyActive) &&
            contourInstruments.contentEquals(other.contourInstruments) &&
            onsets == other.onsets &&
            waveformPeaks == other.waveformPeaks &&
            validation == other.validation &&
            activitySegments == other.activitySegments &&
            leadMelodyOnsets == other.leadMelodyOnsets &&
            accompanimentOnsets == other.accompanimentOnsets
    }

    override fun hashCode(): Int {
        var result = durationMs.hashCode()
        result = 31 * result + spectrogramCols
        result = 31 * result + spectrogramBands
        result = 31 * result + spectrogramValues.contentHashCode()
        result = 31 * result + contourPitchHz.contentHashCode()
        return result
    }
}

data class TrackInfo(
    val id: String,
    val title: String,
    val artist: String,
    val filePath: String? = null,
    val uriString: String? = null,
    val contentHash: String? = null,
    val fileSizeBytes: Long = 0L,
    val isBuiltIn: Boolean = false,
    val durationMs: Long = 0L,
    val bpm: Float = 120f,
    val accentColorIndex: Int = 0,
) {
    /** Kunci cache stabil berbasis hash konten file (jika ada), atau fallback ke id. */
    val stableCacheKey: String
        get() = contentHash?.takeIf { it.isNotBlank() } ?: id

    fun toJson(): JSONObject = JSONObject().apply {
        put("id", id)
        put("title", title)
        put("artist", artist)
        if (filePath != null) put("filePath", filePath)
        if (uriString != null) put("uriString", uriString)
        if (contentHash != null) put("contentHash", contentHash)
        put("fileSizeBytes", fileSizeBytes)
        put("isBuiltIn", isBuiltIn)
        put("durationMs", durationMs)
        put("bpm", bpm.toDouble())
        put("accentColorIndex", accentColorIndex)
    }

    companion object {
        fun fromJson(obj: JSONObject): TrackInfo = TrackInfo(
            id = obj.getString("id"),
            title = obj.getString("title"),
            artist = obj.optString("artist", "Lagu Lokal"),
            filePath = obj.optString("filePath").takeIf { it.isNotEmpty() },
            uriString = obj.optString("uriString").takeIf { it.isNotEmpty() },
            contentHash = obj.optString("contentHash").takeIf { it.isNotEmpty() },
            fileSizeBytes = obj.optLong("fileSizeBytes", 0L),
            isBuiltIn = obj.optBoolean("isBuiltIn", false),
            durationMs = obj.optLong("durationMs", 0L),
            bpm = obj.optDouble("bpm", 120.0).toFloat(),
            accentColorIndex = obj.optInt("accentColorIndex", 0),
        )
    }
}

/**
 * Representasi chart lengkap untuk satu lagu dan satu tingkat kesulitan,
 * termasuk metadata BPM, garis beat, puncak waveform untuk Editor Chart,
 * dan validasi cache stabil.
 */
data class NoteChart(
    val trackId: String,
    val difficulty: Difficulty,
    val bpm: Float,
    val durationMs: Long,
    val notes: List<Note>,
    val beatGridMs: List<Long> = emptyList(),
    val waveformPeaks: List<Float> = emptyList(),
    val isCustomEdited: Boolean = false,
    val cacheKey: String = trackId,
    val cacheVersion: Int = ChartStorage.CACHE_VERSION,
    val bpmConfidence: Float = 0.7f,
) {
    fun toJson(): JSONObject = JSONObject().apply {
        put("cacheVersion", cacheVersion)
        put("cacheKey", cacheKey)
        put("trackId", trackId)
        put("difficulty", difficulty.name)
        put("bpm", bpm.toDouble())
        put("durationMs", durationMs)
        put("isCustomEdited", isCustomEdited)
        put("bpmConfidence", bpmConfidence.toDouble())

        val notesArr = JSONArray()
        for (n in notes) {
            notesArr.put(
                JSONObject().apply {
                    put("id", n.id)
                    put("timeMs", n.timeMs)
                    put("lane", n.lane)
                    put("durationMs", n.durationMs)
                    put("energy", n.energy.toDouble())
                    put("isUserEdited", n.isUserEdited)
                    put("source", n.source.name)
                    if (n.pitchHz > 0f) put("pitchHz", n.pitchHz.toDouble())
                    put("conf", n.confidence.toDouble())
                    put("inst", n.instrument.name)
                    if (n.isFiller) put("filler", true)
                    put("astate", n.activityState.name)
                    if (n.switchReason.isNotEmpty()) put("sreason", n.switchReason)
                }
            )
        }
        put("notes", notesArr)

        val beatArr = JSONArray()
        for (b in beatGridMs) beatArr.put(b)
        put("beatGridMs", beatArr)

        val waveArr = JSONArray()
        for (w in waveformPeaks) waveArr.put(w.toDouble())
        put("waveformPeaks", waveArr)
    }

    companion object {
        const val LANE_COUNT = 5

        fun fromJson(obj: JSONObject): NoteChart {
            val notes = mutableListOf<Note>()
            val notesArr = obj.optJSONArray("notes")
            if (notesArr != null) {
                for (i in 0 until notesArr.length()) {
                    val o = notesArr.getJSONObject(i)
                    notes.add(
                        Note(
                            id = o.optLong("id", i.toLong()),
                            timeMs = o.getLong("timeMs"),
                            lane = o.getInt("lane").coerceIn(0, LANE_COUNT - 1),
                            durationMs = o.optLong("durationMs", 0L),
                            energy = o.optDouble("energy", 0.7).toFloat(),
                            isUserEdited = o.optBoolean("isUserEdited", false),
                            source = NoteSource.fromName(o.optString("source")),
                            pitchHz = o.optDouble("pitchHz", 0.0).toFloat(),
                            confidence = o.optDouble("conf", 0.7).toFloat(),
                            instrument = LeadInstrument.fromName(o.optString("inst")),
                            isFiller = o.optBoolean("filler", false),
                            activityState = MelodyActivityState.fromName(o.optString("astate", MelodyActivityState.MELODY_ACTIVE.name)),
                            switchReason = o.optString("sreason", ""),
                        )
                    )
                }
            }
            val beats = mutableListOf<Long>()
            val beatArr = obj.optJSONArray("beatGridMs")
            if (beatArr != null) {
                for (i in 0 until beatArr.length()) {
                    beats.add(beatArr.getLong(i))
                }
            }
            val waves = mutableListOf<Float>()
            val waveArr = obj.optJSONArray("waveformPeaks")
            if (waveArr != null) {
                for (i in 0 until waveArr.length()) {
                    waves.add(waveArr.getDouble(i).toFloat())
                }
            }
            val trackId = obj.getString("trackId")
            return NoteChart(
                trackId = trackId,
                difficulty = Difficulty.fromName(obj.optString("difficulty")),
                bpm = obj.optDouble("bpm", 120.0).toFloat(),
                durationMs = obj.optLong("durationMs", 0L),
                notes = notes.sortedWith(compareBy<Note> { it.timeMs }.thenBy { it.lane }),
                beatGridMs = beats,
                waveformPeaks = waves,
                isCustomEdited = obj.optBoolean("isCustomEdited", false),
                cacheKey = obj.optString("cacheKey", trackId),
                cacheVersion = obj.optInt("cacheVersion", 1),
                bpmConfidence = obj.optDouble("bpmConfidence", 0.7).toFloat(),
            )
        }
    }
}

/**
 * Sistem cache offline dua lapis:
 * 1) Cache hasil analisis mentah (BPM, onset, beatGrid, waveform) berbasis hash konten file.
 *    Mengganti tingkat kesulitan tidak perlu decode/analisis MP3 ulang!
 * 2) Cache chart jadi & chart hasil edit manual (JSON) agar lagu langsung siap dimainkan.
 */
object ChartStorage {
    const val CACHE_VERSION = 12

    private fun chartsDir(context: Context): File =
        File(context.filesDir, "charts").apply { if (!exists()) mkdirs() }

    private fun analysisDir(context: Context): File =
        File(context.filesDir, "cache_analysis").apply { if (!exists()) mkdirs() }

    private fun debugDir(context: Context): File =
        File(context.filesDir, "cache_debug").apply { if (!exists()) mkdirs() }

    private fun debugFile(context: Context, cacheKey: String): File =
        File(debugDir(context), "${safeKey(cacheKey)}.json")

    private fun safeKey(key: String): String =
        key.replace(Regex("[^a-zA-Z0-9_-]"), "_").take(80)

    private fun chartFile(context: Context, cacheKey: String, difficulty: Difficulty): File =
        File(chartsDir(context), "${safeKey(cacheKey)}_${difficulty.name}.json")

    private fun analysisFile(context: Context, cacheKey: String): File =
        File(analysisDir(context), "${safeKey(cacheKey)}.json")

    /**
     * Menghitung sidik jari file cepat & stabil (ukuran file + SHA-256 64KB awal + 64KB akhir)
     * sehingga file MP3 yang sama selalu mengenali cache walaupun diimpor ulang dengan URI berbeda.
     */
    fun computeStableFileHash(file: File): String {
        return try {
            val md = MessageDigest.getInstance("SHA-256")
            val size = file.length()
            md.update(size.toString().toByteArray())
            val bufSize = 65536
            val buf = ByteArray(bufSize)
            RandomAccessFile(file, "r").use { raf ->
                val headRead = raf.read(buf, 0, minOf(bufSize.toLong(), size).toInt())
                if (headRead > 0) md.update(buf, 0, headRead)
                if (size > bufSize) {
                    raf.seek((size - bufSize).coerceAtLeast(0L))
                    val tailRead = raf.read(buf, 0, bufSize)
                    if (tailRead > 0) md.update(buf, 0, tailRead)
                }
            }
            val digest = md.digest()
            val sb = StringBuilder(24)
            for (i in 0 until 12) {
                sb.append("%02x".format(digest[i]))
            }
            sb.toString()
        } catch (_: Exception) {
            "${file.nameWithoutExtension}_${file.length()}"
        }
    }

    // ---- Chart Cache ----
    fun saveChart(context: Context, cacheKey: String, chart: NoteChart) {
        try {
            val stamped = chart.copy(cacheKey = cacheKey, cacheVersion = CACHE_VERSION)
            chartFile(context, cacheKey, chart.difficulty)
                .writeText(stamped.toJson().toString())
        } catch (_: Exception) {
        }
    }

    fun loadChart(context: Context, cacheKey: String, difficulty: Difficulty): NoteChart? {
        val file = chartFile(context, cacheKey, difficulty)
        if (!file.exists()) return null
        return try {
            val chart = NoteChart.fromJson(JSONObject(file.readText()))
            if (!chart.isCustomEdited && chart.cacheVersion < CACHE_VERSION) {
                null
            } else if (chart.notes.isEmpty()) {
                null
            } else {
                chart
            }
        } catch (_: Exception) {
            null
        }
    }

    // Backwards-compatible convenience helpers
    fun save(context: Context, chart: NoteChart) = saveChart(context, chart.cacheKey, chart)
    fun load(context: Context, trackId: String, difficulty: Difficulty): NoteChart? =
        loadChart(context, trackId, difficulty)

    fun hasValidAnalysis(context: Context, cacheKey: String): Boolean {
        val f = analysisFile(context, cacheKey)
        return f.exists() && f.length() > 32L
    }

    fun getTrackCacheStatus(
        context: Context,
        track: TrackInfo,
        difficulty: Difficulty,
    ): TrackCacheStatus {
        val chart = loadChart(context, track.stableCacheKey, difficulty)
        if (chart != null) {
            return if (chart.isCustomEdited) TrackCacheStatus.READY_CUSTOM else TrackCacheStatus.READY_CACHED
        }
        if (hasValidAnalysis(context, track.stableCacheKey)) {
            return TrackCacheStatus.READY_CACHED
        }
        return TrackCacheStatus.NOT_ANALYZED
    }

    // ---- Analysis Cache (Dual-Stream: Lead Melody + Accompaniment + Activity Segments + BPM + Waveform) ----
    private fun onsetToJson(o: DetectedOnset): JSONObject = JSONObject().apply {
        put("t", o.timeMs)
        put("s", o.strength.toDouble())
        put("b", o.bassRatio.toDouble())
        put("m", o.midRatio.toDouble())
        put("h", o.highRatio.toDouble())
        put("c", o.centroidNorm.toDouble())
        if (o.sustainMs > 0L) put("u", o.sustainMs)
        put("src", o.source.name)
        put("ms", o.melodyScore.toDouble())
        put("ds", o.drumScore.toDouble())
        if (o.pitchHz > 0f) put("ph", o.pitchHz.toDouble())
        if (o.pitchConfidence > 0f) put("pc", o.pitchConfidence.toDouble())
        put("hr", o.harmonicRatio.toDouble())
        put("sf", o.spectralFlatness.toDouble())
        if (o.isChordLike) put("ch", true)
        if (o.polyPitchCount > 1) put("pp", o.polyPitchCount)
        put("sl", o.salience.toDouble())
        if (o.isLegatoTransition) put("lg", true)
        put("lp", o.localProminence.toDouble())
        put("cf", o.confidence.toDouble())
        put("inst", o.instrument.name)
        if (o.isFiller) put("fl", true)
        if (o.switchReason.isNotEmpty()) put("sr", o.switchReason)
    }

    private fun onsetFromJson(o: JSONObject): DetectedOnset = DetectedOnset(
        timeMs = o.getLong("t"),
        strength = o.optDouble("s", 0.5).toFloat(),
        bassRatio = o.optDouble("b", 0.33).toFloat(),
        midRatio = o.optDouble("m", 0.33).toFloat(),
        highRatio = o.optDouble("h", 0.33).toFloat(),
        centroidNorm = o.optDouble("c", 0.5).toFloat(),
        sustainMs = o.optLong("u", 0L),
        source = NoteSource.fromName(o.optString("src")),
        melodyScore = o.optDouble("ms", o.optDouble("gs", 0.5)).toFloat(),
        drumScore = o.optDouble("ds", 0.2).toFloat(),
        pitchHz = o.optDouble("ph", 0.0).toFloat(),
        pitchConfidence = o.optDouble("pc", 0.0).toFloat(),
        harmonicRatio = o.optDouble("hr", 0.5).toFloat(),
        spectralFlatness = o.optDouble("sf", 0.3).toFloat(),
        isChordLike = o.optBoolean("ch", false),
        polyPitchCount = o.optInt("pp", 1),
        salience = o.optDouble("sl", 0.5).toFloat(),
        isLegatoTransition = o.optBoolean("lg", false),
        localProminence = o.optDouble("lp", o.optDouble("s", 0.5)).toFloat(),
        confidence = o.optDouble("cf", 0.7).toFloat(),
        instrument = LeadInstrument.fromName(o.optString("inst")),
        isFiller = o.optBoolean("fl", false),
        switchReason = o.optString("sr", ""),
    )

    private fun segmentToJson(s: MelodyActivitySegment): JSONObject = JSONObject().apply {
        put("s", s.startMs)
        put("e", s.endMs)
        put("st", s.state.name)
        put("in", s.instrument.name)
        if (s.avgPitchHz > 0f) put("p", s.avgPitchHz.toDouble())
        put("c", s.avgConfidence.toDouble())
        if (s.reason.isNotEmpty()) put("r", s.reason)
    }

    private fun segmentFromJson(o: JSONObject): MelodyActivitySegment = MelodyActivitySegment(
        startMs = o.optLong("s", 0L),
        endMs = o.optLong("e", 0L),
        state = MelodyActivityState.fromName(o.optString("st")),
        instrument = LeadInstrument.fromName(o.optString("in")),
        avgPitchHz = o.optDouble("p", 0.0).toFloat(),
        avgConfidence = o.optDouble("c", 0.0).toFloat(),
        reason = o.optString("r", ""),
    )

    fun saveAnalysis(context: Context, cacheKey: String, result: AnalysisResult) {
        try {
            val obj = JSONObject().apply {
                put("cacheVersion", CACHE_VERSION)
                put("bpm", result.bpm.toDouble())
                put("bpmConfidence", result.bpmConfidence.toDouble())
                put("durationMs", result.durationMs)

                val onsetsArr = JSONArray()
                for (o in result.onsets) onsetsArr.put(onsetToJson(o))
                put("onsets", onsetsArr)

                val leadArr = JSONArray()
                for (o in result.leadMelodyOnsets) leadArr.put(onsetToJson(o))
                put("leadOnsets", leadArr)

                val accArr = JSONArray()
                for (o in result.accompanimentOnsets) accArr.put(onsetToJson(o))
                put("accOnsets", accArr)

                val segArr = JSONArray()
                for (s in result.activitySegments) segArr.put(segmentToJson(s))
                put("activitySegments", segArr)

                val beatArr = JSONArray()
                for (b in result.beatGridMs) beatArr.put(b)
                put("beatGridMs", beatArr)

                val waveArr = JSONArray()
                for (w in result.waveformPeaks) waveArr.put(w.toDouble())
                put("waveformPeaks", waveArr)
            }
            analysisFile(context, cacheKey).writeText(obj.toString())
        } catch (_: Exception) {
        }
    }

    fun loadAnalysis(context: Context, cacheKey: String): AnalysisResult? {
        val file = analysisFile(context, cacheKey)
        if (!file.exists()) return null
        return try {
            val obj = JSONObject(file.readText())
            if (obj.optInt("cacheVersion", 0) != CACHE_VERSION) return null
            val onsets = ArrayList<DetectedOnset>()
            val onsetsArr = obj.optJSONArray("onsets")
            if (onsetsArr != null) {
                for (i in 0 until onsetsArr.length()) onsets.add(onsetFromJson(onsetsArr.getJSONObject(i)))
            }
            val leadOnsets = ArrayList<DetectedOnset>()
            val leadArr = obj.optJSONArray("leadOnsets")
            if (leadArr != null) {
                for (i in 0 until leadArr.length()) leadOnsets.add(onsetFromJson(leadArr.getJSONObject(i)))
            }
            val accOnsets = ArrayList<DetectedOnset>()
            val accArr = obj.optJSONArray("accOnsets")
            if (accArr != null) {
                for (i in 0 until accArr.length()) accOnsets.add(onsetFromJson(accArr.getJSONObject(i)))
            }
            val segments = ArrayList<MelodyActivitySegment>()
            val segArr = obj.optJSONArray("activitySegments")
            if (segArr != null) {
                for (i in 0 until segArr.length()) segments.add(segmentFromJson(segArr.getJSONObject(i)))
            }
            val beats = ArrayList<Long>()
            val beatArr = obj.optJSONArray("beatGridMs")
            if (beatArr != null) {
                for (i in 0 until beatArr.length()) beats.add(beatArr.getLong(i))
            }
            val waves = ArrayList<Float>()
            val waveArr = obj.optJSONArray("waveformPeaks")
            if (waveArr != null) {
                for (i in 0 until waveArr.length()) waves.add(waveArr.getDouble(i).toFloat())
            }
            val durationMs = obj.optLong("durationMs", 0L)
            if (durationMs <= 0L || (onsets.isEmpty() && leadOnsets.isEmpty() && accOnsets.isEmpty() && beats.isEmpty())) return null
            AnalysisResult(
                bpm = obj.optDouble("bpm", 120.0).toFloat(),
                durationMs = durationMs,
                onsets = onsets,
                beatGridMs = beats,
                waveformPeaks = waves,
                bpmConfidence = obj.optDouble("bpmConfidence", 0.7).toFloat(),
                leadMelodyOnsets = leadOnsets,
                accompanimentOnsets = accOnsets,
                activitySegments = segments,
            )
        } catch (_: Exception) {
            null
        }
    }

    fun saveDebugData(context: Context, cacheKey: String, data: AudioDebugData) {
        try {
            val obj = JSONObject().apply {
                put("cacheVersion", CACHE_VERSION)
                put("durationMs", data.durationMs)
                put("cols", data.spectrogramCols)
                put("bands", data.spectrogramBands)
                put("minHz", data.spectrogramMinHz.toDouble())
                put("maxHz", data.spectrogramMaxHz.toDouble())
                val hex = StringBuilder(data.spectrogramValues.size * 2)
                for (v in data.spectrogramValues) {
                    val q = (v.coerceIn(0f, 1f) * 255f).toInt()
                    hex.append("%02x".format(q))
                }
                put("specHex", hex.toString())

                val tArr = JSONArray()
                val pArr = JSONArray()
                val cArr = JSONArray()
                val aArr = JSONArray()
                val iArr = JSONArray()
                for (i in data.contourTimesMs.indices) {
                    tArr.put(data.contourTimesMs[i])
                    pArr.put(data.contourPitchHz[i].toDouble())
                    cArr.put(data.contourConfidence[i].toDouble())
                    aArr.put(if (data.melodyActive.getOrElse(i) { false }) 1 else 0)
                    iArr.put(data.contourInstruments.getOrElse(i) { LeadInstrument.NONE }.name)
                }
                put("ct", tArr)
                put("cp", pArr)
                put("cc", cArr)
                put("ca", aArr)
                put("ci", iArr)

                val segArr = JSONArray()
                for (s in data.activitySegments) segArr.put(segmentToJson(s))
                put("segments", segArr)

                if (data.validation != null) {
                    put("validation", data.validation.toJson())
                }
            }
            debugFile(context, cacheKey).writeText(obj.toString())
        } catch (_: Exception) {
        }
    }

    fun loadDebugData(context: Context, cacheKey: String, analysis: AnalysisResult?): AudioDebugData? {
        val file = debugFile(context, cacheKey)
        if (!file.exists()) return null
        return try {
            val obj = JSONObject(file.readText())
            if (obj.optInt("cacheVersion", 0) != CACHE_VERSION) return null
            val cols = obj.optInt("cols", 0)
            val bands = obj.optInt("bands", 0)
            val hex = obj.optString("specHex", "")
            val spec = FloatArray(cols * bands)
            if (hex.length >= spec.size * 2) {
                for (i in spec.indices) {
                    val hi = hex[i * 2].digitToInt(16)
                    val lo = hex[i * 2 + 1].digitToInt(16)
                    spec[i] = ((hi shl 4) or lo) / 255f
                }
            }
            val tArr = obj.optJSONArray("ct") ?: JSONArray()
            val pArr = obj.optJSONArray("cp") ?: JSONArray()
            val cArr = obj.optJSONArray("cc") ?: JSONArray()
            val aArr = obj.optJSONArray("ca") ?: JSONArray()
            val iArr = obj.optJSONArray("ci") ?: JSONArray()
            val len = tArr.length()
            val times = LongArray(len) { tArr.optLong(it, 0L) }
            val pitches = FloatArray(len) { pArr.optDouble(it, 0.0).toFloat() }
            val confs = FloatArray(len) { cArr.optDouble(it, 0.0).toFloat() }
            val actives = BooleanArray(len) { aArr.optInt(it, 0) == 1 }
            val insts = Array(len) { LeadInstrument.fromName(iArr.optString(it, LeadInstrument.NONE.name)) }
            val segs = ArrayList<MelodyActivitySegment>()
            val segArr = obj.optJSONArray("segments")
            if (segArr != null) {
                for (i in 0 until segArr.length()) segs.add(segmentFromJson(segArr.getJSONObject(i)))
            }
            val valObj = obj.optJSONObject("validation")
            AudioDebugData(
                durationMs = obj.optLong("durationMs", analysis?.durationMs ?: 0L),
                spectrogramCols = cols,
                spectrogramBands = bands,
                spectrogramMinHz = obj.optDouble("minHz", 80.0).toFloat(),
                spectrogramMaxHz = obj.optDouble("maxHz", 4000.0).toFloat(),
                spectrogramValues = spec,
                contourTimesMs = times,
                contourPitchHz = pitches,
                contourConfidence = confs,
                melodyActive = actives,
                onsets = analysis?.onsets ?: emptyList(),
                waveformPeaks = analysis?.waveformPeaks ?: emptyList(),
                validation = valObj?.let { ChartValidationReport.fromJson(it) },
                activitySegments = segs.ifEmpty { analysis?.activitySegments ?: emptyList() },
                leadMelodyOnsets = analysis?.leadMelodyOnsets ?: emptyList(),
                accompanimentOnsets = analysis?.accompanimentOnsets ?: emptyList(),
                contourInstruments = insts,
            )
        } catch (_: Exception) {
            null
        }
    }

    fun deleteForTrack(context: Context, cacheKey: String) {
        analysisFile(context, cacheKey).delete()
        debugFile(context, cacheKey).delete()
        Difficulty.entries.forEach { diff ->
            chartFile(context, cacheKey, diff).delete()
        }
    }

    private fun userTracksFile(context: Context): File =
        File(context.filesDir, "user_tracks.json")

    fun saveUserTracks(context: Context, tracks: List<TrackInfo>) {
        try {
            val arr = JSONArray()
            tracks.filter { !it.isBuiltIn }.forEach { arr.put(it.toJson()) }
            userTracksFile(context).writeText(arr.toString())
        } catch (_: Exception) {
        }
    }

    fun loadUserTracks(context: Context): List<TrackInfo> {
        val file = userTracksFile(context)
        if (!file.exists()) return emptyList()
        return try {
            val arr = JSONArray(file.readText())
            val list = mutableListOf<TrackInfo>()
            for (i in 0 until arr.length()) {
                list.add(TrackInfo.fromJson(arr.getJSONObject(i)))
            }
            list
        } catch (_: Exception) {
            emptyList()
        }
    }
}
