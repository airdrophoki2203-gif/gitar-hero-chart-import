package com.example

import android.content.Context
import android.media.MediaCodec
import android.media.MediaExtractor
import android.media.MediaFormat
import android.net.Uri
import java.io.File
import java.io.FileInputStream
import java.nio.ByteOrder
import java.util.concurrent.CancellationException
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.ln
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin
import kotlin.math.sqrt

data class DetectedOnset(
    val timeMs: Long,
    val strength: Float,
    val bassRatio: Float,
    val midRatio: Float,
    val highRatio: Float,
    val centroidNorm: Float,
    val sustainMs: Long = 0L,
    val source: NoteSource = NoteSource.MELODY,
    val melodyScore: Float = 0.5f,
    val drumScore: Float = 0.2f,
    val pitchHz: Float = 0f,
    val pitchConfidence: Float = 0f,
    val harmonicRatio: Float = 0.5f,
    val spectralFlatness: Float = 0.3f,
    val isChordLike: Boolean = false,
    val polyPitchCount: Int = 1,
    val salience: Float = 0.5f,
    val isLegatoTransition: Boolean = false,
    val localProminence: Float = 0.5f,
    val confidence: Float = 0.7f,
    val instrument: LeadInstrument = LeadInstrument.NONE,
    val isFiller: Boolean = false,
    val switchReason: String = "",
)

data class AnalysisResult(
    val bpm: Float,
    val durationMs: Long,
    val onsets: List<DetectedOnset>,
    val beatGridMs: List<Long>,
    val waveformPeaks: List<Float>,
    val bpmConfidence: Float = 0.7f,
    val leadMelodyOnsets: List<DetectedOnset> = emptyList(),
    val accompanimentOnsets: List<DetectedOnset> = emptyList(),
    val activitySegments: List<MelodyActivitySegment> = emptyList(),
)

/**
 * BeatAnalyzer v9 — Lead Melody Priority System (2-Jalur Terpisah + Klasifikasi Instrumen + Segmentasi Frasa):
 *
 * 1. PRIORITAS 1 — MELODI UTAMA (`leadMelodyOnsets`):
 *    Mengekstrak satu jalur melodi utama paling menonjol (gitar lead/solo, piano/keyboard, terompet,
 *    saksofon, biola, flute, synth, atau bass melodis solo) memakai harmonik, kontinuitas kontur pitch,
 *    prominensi lokal, dan ciri timbre skala-invarian (BUKAN volume terbesar saja).
 * 2. PRIORITAS 2 — DETEKSI AKHIR MELODI (`activitySegments`):
 *    Membedakan jeda pendek antarnada dalam satu frasa (`MELODY_ACTIVE`) dari jeda panjang saat melodi
 *    benar-benar berhenti (`MELODY_INACTIVE`) memakai onset, sustain, kontur pitch, dan confidence.
 * 3. PRIORITAS 3 — INSTRUMEN PENGIRING (`accompanimentOnsets`):
 *    Dipisahkan penuh ke jalur kedua dengan urutan: Melodi Sekunder -> Drum/Perkusi -> Ritme lainnya.
 *    Hanya aktif pada segmen `MELODY_INACTIVE` tanpa bertabrakan dengan melodi utama.
 */
class BeatAnalyzer {

    companion object {
        private const val TARGET_RATE = 11025
        private const val FFT_SIZE = 1024
        private const val HOP_SIZE = 256
        private const val MAX_WAVEFORM_BUCKETS = 320
        private const val MAX_DEBUG_COLS = 260
        private const val CODEC_TIMEOUT_US = 8_000L
        private const val MIN_BPM = 62f
        private const val MAX_BPM = 192f
        private const val MELODY_GUARD_BEFORE_MS = 280L
        private const val MELODY_GUARD_AFTER_MS = 380L
        private const val MIN_MELODY_GAP_MS = 70L
        private const val MIN_LEGATO_GAP_MS = 125L
        private const val MIN_DRUM_GAP_MS = 110L
        private const val MIN_SECONDARY_GAP_MS = 160L
        private const val PHRASE_GAP_END_MS = 1050L
    }

    private data class DualStreamResult(
        val leadMelodyOnsets: List<DetectedOnset>,
        val accompanimentOnsets: List<DetectedOnset>,
        val activitySegments: List<MelodyActivitySegment>,
        val mergedOnsets: List<DetectedOnset>,
    )

    /** Data debug terakhir dari panggilan analyzeTrack / analyzeMonoSamples */
    var lastDebugData: AudioDebugData? = null
        private set

    private val hannWindow = FloatArray(FFT_SIZE) { i ->
        (0.5f - 0.5f * cos(2.0 * PI * i / (FFT_SIZE - 1))).toFloat()
    }
    private val cosTable = FloatArray(FFT_SIZE / 2)
    private val sinTable = FloatArray(FFT_SIZE / 2)

    init {
        for (i in 0 until FFT_SIZE / 2) {
            val angle = -2.0 * PI * i / FFT_SIZE
            cosTable[i] = cos(angle).toFloat()
            sinTable[i] = sin(angle).toFloat()
        }
    }

    fun analyzeTrack(
        context: Context,
        track: TrackInfo,
        isCancelled: () -> Boolean = { false },
        onProgress: (Float, String) -> Unit = { _, _ -> },
    ): AnalysisResult {
        return analyzeTrackWithDebug(context, track, isCancelled, onProgress).first
    }

    fun analyzeTrackWithDebug(
        context: Context,
        track: TrackInfo,
        isCancelled: () -> Boolean = { false },
        onProgress: (Float, String) -> Unit = { _, _ -> },
    ): Pair<AnalysisResult, AudioDebugData> {
        if (isCancelled()) throw CancellationException("Analisis dibatalkan")
        onProgress(0.04f, "Tahap 1/6: Menyiapkan dekoder audio...")

        val waveformRaw = ArrayList<Float>(512)
        val rawFrames: ArrayList<MelodyDetector.SpectralFrame>
        var detectedDurationMs = track.durationMs
        var effRate = TARGET_RATE

        val filePath = track.filePath
        if (filePath != null && File(filePath).exists() && filePath.endsWith(".wav", ignoreCase = true)) {
            val res = decodeWavDownsampled(File(filePath), waveformRaw, isCancelled) { p ->
                onProgress(0.04f + p * 0.54f, "Tahap 1/6: Menganalisis spektrum seluruh lagu...")
            }
            rawFrames = res.first
            detectedDurationMs = res.second
            effRate = res.third
        } else {
            val uri = track.uriString?.let { Uri.parse(it) }
            val res = decodeWithMediaCodecDownsampled(context, filePath, uri, waveformRaw, isCancelled) { p ->
                onProgress(0.04f + p * 0.54f, "Tahap 1/6: Mendekode audio & bank semitone...")
            }
            rawFrames = res.first
            detectedDurationMs = max(detectedDurationMs, res.second)
            effRate = res.third
        }

        if (isCancelled()) throw CancellationException("Analisis dibatalkan")
        val pair = finalizeAnalysisWithDebug(
            rawFrames = rawFrames,
            waveformRaw = waveformRaw,
            durationMs = detectedDurationMs,
            effRate = effRate,
            fallbackBpm = track.bpm.takeIf { it > 0f } ?: 120f,
            isCancelled = isCancelled,
            onProgress = onProgress,
        )
        lastDebugData = pair.second
        return pair
    }

    /**
     * Entry point DSP murni (tanpa Context Android) untuk pengujian menyeluruh
     * terhadap intro lembut, piano tanpa drum, terompet, gitar, interlude, tempo cepat/lambat, dan full-band.
     */
    fun analyzeMonoSamples(
        samples: FloatArray,
        sampleRate: Int,
        isCancelled: () -> Boolean = { false },
    ): AnalysisResult {
        val sr = sampleRate.coerceAtLeast(4000)
        val stride = (sr / TARGET_RATE).coerceAtLeast(1)
        val effRate = sr.toDouble() / stride
        val windowCenterOffsetMs = ((FFT_SIZE * 370.0) / effRate).toLong()

        val real = FloatArray(FFT_SIZE)
        val imag = FloatArray(FFT_SIZE)
        val prevMag = FloatArray(FFT_SIZE / 2)
        val prevSemitone = FloatArray(MelodyDetector.SEMITONE_COUNT)
        val ring = FloatArray(FFT_SIZE)
        var ringPos = 0
        var hopAccum = 0
        var downCount = 0L
        var acc = 0f
        var accCount = 0
        var prevRms = 0f

        val frames = ArrayList<MelodyDetector.SpectralFrame>((samples.size / (stride * HOP_SIZE)) + 16)
        val waveformRaw = ArrayList<Float>(512)
        var peakBucket = 0f
        val bucketSize = max(1, (samples.size / stride) / 320)
        var bucketCount = 0

        for (i in samples.indices) {
            if ((i and 8191) == 0 && isCancelled()) throw CancellationException("Analisis dibatalkan")
            acc += samples[i]
            accCount++
            if (accCount >= stride) {
                val mono = acc / accCount
                acc = 0f
                accCount = 0

                val a = abs(mono)
                if (a > peakBucket) peakBucket = a
                bucketCount++
                if (bucketCount >= bucketSize) {
                    waveformRaw.add(peakBucket)
                    peakBucket = 0f
                    bucketCount = 0
                }

                ring[ringPos] = mono
                ringPos = (ringPos + 1) and (FFT_SIZE - 1)
                hopAccum++
                downCount++

                if (hopAccum >= HOP_SIZE) {
                    hopAccum = 0
                    val endMs = ((downCount * 1000.0) / effRate).toLong()
                    val centerMs = (endMs - windowCenterOffsetMs).coerceAtLeast(0L)
                    val ff = computeSpectralFrame(
                        ring, ringPos, real, imag, prevMag, prevSemitone, prevRms, effRate.toInt(), centerMs
                    )
                    prevRms = ff.rms
                    frames.add(ff)
                }
            }
        }
        if (bucketCount > 0) waveformRaw.add(peakBucket)

        val durationMs = ((samples.size * 1000.0) / sr).toLong()
        val pair = finalizeAnalysisWithDebug(
            rawFrames = frames,
            waveformRaw = waveformRaw,
            durationMs = durationMs,
            effRate = effRate.toInt(),
            fallbackBpm = 120f,
            isCancelled = isCancelled,
        )
        lastDebugData = pair.second
        return pair.first
    }

    private fun finalizeAnalysisWithDebug(
        rawFrames: List<MelodyDetector.SpectralFrame>,
        waveformRaw: List<Float>,
        durationMs: Long,
        effRate: Int,
        fallbackBpm: Float,
        isCancelled: () -> Boolean,
        onProgress: (Float, String) -> Unit = { _, _ -> },
    ): Pair<AnalysisResult, AudioDebugData> {
        if (rawFrames.isEmpty()) {
            val emptyResult = AnalysisResult(
                bpm = fallbackBpm,
                durationMs = max(durationMs, 30_000L),
                onsets = emptyList(),
                beatGridMs = emptyList(),
                waveformPeaks = emptyList(),
                bpmConfidence = 0f,
            )
            val emptyDebug = AudioDebugData(
                durationMs = emptyResult.durationMs,
                spectrogramCols = 0,
                spectrogramBands = MelodyDetector.DEBUG_SPEC_BANDS,
                spectrogramMinHz = MelodyDetector.DEBUG_SPEC_MIN_HZ,
                spectrogramMaxHz = MelodyDetector.DEBUG_SPEC_MAX_HZ,
                spectrogramValues = FloatArray(0),
                contourTimesMs = LongArray(0),
                contourPitchHz = FloatArray(0),
                contourConfidence = FloatArray(0),
                melodyActive = BooleanArray(0),
            )
            return emptyResult to emptyDebug
        }

        val hopMs = (HOP_SIZE * 1000.0 / effRate.coerceAtLeast(4000)).toFloat()

        onProgress(0.64f, "Tahap 2/6: Memisahkan melodi harmonik vs drum...")
        val hpss = MelodyDetector.computeHpssScores(rawFrames)

        if (isCancelled()) throw CancellationException("Analisis dibatalkan")
        onProgress(0.72f, "Tahap 3/6: Melacak pitch & kontur melodi...")
        val contourHz = MelodyDetector.trackMelodyContour(rawFrames)

        if (isCancelled()) throw CancellationException("Analisis dibatalkan")
        onProgress(0.82f, "Tahap 4/6: Memisahkan jalur melodi utama vs pengiring...")
        val totalDurationHint = max(durationMs, rawFrames.last().timeMs + 400L)
        val dualStream = pickDualStreamMelodyEvents(
            frames = rawFrames,
            hpss = hpss,
            contourHz = contourHz,
            hopMs = hopMs,
            durationMs = totalDurationHint,
            isCancelled = isCancelled,
        )

        if (isCancelled()) throw CancellationException("Analisis dibatalkan")
        onProgress(0.92f, "Tahap 5/6: Menyelaraskan tempo visual & data debug...")
        val (estimatedBpm, confidence) = estimateBpmAccurate(rawFrames, hopMs, isCancelled)
        val totalDuration = max(totalDurationHint, rawFrames.last().timeMs + 400L)
        val beatGrid = buildBeatGrid(rawFrames, dualStream.mergedOnsets, estimatedBpm, confidence, totalDuration)
        val waveformPeaks = downsampleWaveform(waveformRaw, MAX_WAVEFORM_BUCKETS)

        val debugData = buildDebugData(
            frames = rawFrames,
            hpss = hpss,
            contourHz = contourHz,
            dualStream = dualStream,
            waveformPeaks = waveformPeaks,
            durationMs = totalDuration,
        )

        if (isCancelled()) throw CancellationException("Analisis dibatalkan")
        onProgress(0.97f, "Tahap 6/6: Validasi & penyusunan chart 5 jalur...")

        return AnalysisResult(
            bpm = estimatedBpm,
            durationMs = totalDuration,
            onsets = dualStream.mergedOnsets,
            beatGridMs = beatGrid,
            waveformPeaks = waveformPeaks,
            bpmConfidence = confidence,
            leadMelodyOnsets = dualStream.leadMelodyOnsets,
            accompanimentOnsets = dualStream.accompanimentOnsets,
            activitySegments = dualStream.activitySegments,
        ) to debugData
    }

    private fun buildDebugData(
        frames: List<MelodyDetector.SpectralFrame>,
        hpss: Array<MelodyDetector.HpssFrameScores>,
        contourHz: FloatArray,
        dualStream: DualStreamResult,
        waveformPeaks: List<Float>,
        durationMs: Long,
    ): AudioDebugData {
        val n = frames.size
        val bands = MelodyDetector.DEBUG_SPEC_BANDS
        val cols = min(MAX_DEBUG_COLS, n).coerceAtLeast(1)
        val specValues = FloatArray(cols * bands)
        val contourTimes = LongArray(cols)
        val contourPitch = FloatArray(cols)
        val contourConf = FloatArray(cols)
        val melodyActive = BooleanArray(cols)
        val contourInsts = Array(cols) { LeadInstrument.NONE }
        val segments = dualStream.activitySegments

        var maxSpecVal = 0.01f
        for (c in 0 until cols) {
            val s = (c.toLong() * n / cols).toInt()
            val e = (((c + 1).toLong() * n / cols).toInt()).coerceAtLeast(s + 1).coerceAtMost(n)
            var bestPitch = 0f
            var bestConf = 0f
            val midTime = frames[(s + e - 1) / 2].timeMs

            for (b in 0 until bands) {
                var peak = 0f
                for (i in s until e) {
                    val v = frames[i].debugBands[b]
                    if (v > peak) peak = v
                }
                specValues[c * bands + b] = peak
                if (peak > maxSpecVal) maxSpecVal = peak
            }

            for (i in s until e) {
                val p = contourHz[i]
                val cf = frames[i].pitchConfidence
                if (p > 0f && cf >= bestConf) {
                    bestPitch = p
                    bestConf = cf
                }
            }
            contourTimes[c] = midTime
            contourPitch[c] = bestPitch
            contourConf[c] = max(bestConf, hpss[(s + e - 1) / 2].tonalStability * 0.7f).coerceIn(0f, 1f)
            val seg = findSegmentAt(segments, midTime)
            melodyActive[c] = seg?.state == MelodyActivityState.MELODY_ACTIVE
            contourInsts[c] = seg?.instrument ?: LeadInstrument.NONE
        }

        val invMax = 1f / maxSpecVal
        for (i in specValues.indices) {
            val norm = (specValues[i] * invMax).coerceIn(0f, 1f)
            specValues[i] = sqrt(norm)
        }

        return AudioDebugData(
            durationMs = durationMs,
            spectrogramCols = cols,
            spectrogramBands = bands,
            spectrogramMinHz = MelodyDetector.DEBUG_SPEC_MIN_HZ,
            spectrogramMaxHz = MelodyDetector.DEBUG_SPEC_MAX_HZ,
            spectrogramValues = specValues,
            contourTimesMs = contourTimes,
            contourPitchHz = contourPitch,
            contourConfidence = contourConf,
            melodyActive = melodyActive,
            onsets = dualStream.mergedOnsets,
            waveformPeaks = waveformPeaks,
            validation = null,
            activitySegments = segments,
            leadMelodyOnsets = dualStream.leadMelodyOnsets,
            accompanimentOnsets = dualStream.accompanimentOnsets,
            contourInstruments = contourInsts,
        )
    }

    private fun findSegmentAt(
        segments: List<MelodyActivitySegment>,
        timeMs: Long,
        preferState: MelodyActivityState? = null,
    ): MelodyActivitySegment? {
        if (preferState != null) {
            for (s in segments) {
                if (s.state == preferState && timeMs >= s.startMs && timeMs < s.endMs) return s
            }
            for (s in segments) {
                if (s.state == preferState && timeMs in s.startMs..s.endMs) return s
            }
        }
        for (s in segments) {
            if (timeMs >= s.startMs && timeMs < s.endMs) return s
        }
        return segments.lastOrNull { it.startMs <= timeMs } ?: segments.firstOrNull()
    }

    private fun decodeWavDownsampled(
        file: File,
        waveformOut: ArrayList<Float>,
        isCancelled: () -> Boolean,
        onProgress: (Float) -> Unit,
    ): Triple<ArrayList<MelodyDetector.SpectralFrame>, Long, Int> {
        val frames = ArrayList<MelodyDetector.SpectralFrame>(2048)
        val real = FloatArray(FFT_SIZE)
        val imag = FloatArray(FFT_SIZE)
        val prevMag = FloatArray(FFT_SIZE / 2)
        val prevSemitone = FloatArray(MelodyDetector.SEMITONE_COUNT)
        val ring = FloatArray(FFT_SIZE)
        var ringPos = 0
        var hopAccum = 0
        var downCount = 0L
        var prevRms = 0f

        var sampleRate = 22050
        var channels = 1
        var bitsPerSample = 16
        var dataBytes = (file.length() - 44L).coerceAtLeast(0L)

        FileInputStream(file).use { fis ->
            val header = ByteArray(44)
            if (fis.read(header) == 44) {
                channels = ((header[22].toInt() and 0xFF) or ((header[23].toInt() and 0xFF) shl 8)).coerceAtLeast(1)
                sampleRate = (
                    (header[24].toInt() and 0xFF) or
                        ((header[25].toInt() and 0xFF) shl 8) or
                        ((header[26].toInt() and 0xFF) shl 16) or
                        ((header[27].toInt() and 0xFF) shl 24)
                    ).coerceAtLeast(8000)
                bitsPerSample = ((header[34].toInt() and 0xFF) or ((header[35].toInt() and 0xFF) shl 8)).coerceAtLeast(8)
                val parsedData = (
                    (header[40].toLong() and 0xFFL) or
                        ((header[41].toLong() and 0xFFL) shl 8) or
                        ((header[42].toLong() and 0xFFL) shl 16) or
                        ((header[43].toLong() and 0xFFL) shl 24)
                    )
                if (parsedData in 1L..file.length()) dataBytes = parsedData
            }

            val bytesPerSample = (bitsPerSample / 8).coerceAtLeast(1)
            val frameBytes = bytesPerSample * channels
            val totalSrcFrames = (dataBytes / frameBytes).coerceAtLeast(1L)
            val durationMs = (totalSrcFrames * 1000L) / sampleRate
            val stride = (sampleRate / TARGET_RATE).coerceAtLeast(1)
            val effRate = sampleRate.toDouble() / stride
            val windowCenterOffsetMs = ((FFT_SIZE * 370.0) / effRate).toLong()

            val chunk = ByteArray(16384)
            var bytesReadTotal = 0L
            var peakBucket = 0f
            val totalDownSamples = max(1L, totalSrcFrames / stride)
            val bucketSize = max(1L, totalDownSamples / 640L)
            var bucketCount = 0L
            var lastEmit = 0L
            var acc = 0f
            var accCount = 0

            while (true) {
                if (isCancelled()) throw CancellationException("Analisis dibatalkan")
                val read = fis.read(chunk)
                if (read <= 0) break
                bytesReadTotal += read

                val framesInChunk = read / frameBytes
                var f = 0
                while (f < framesInChunk) {
                    val base = f * frameBytes
                    val monoSrc = if (bitsPerSample == 16) {
                        var chSum = 0f
                        for (c in 0 until channels) {
                            val pos = base + c * 2
                            val lo = chunk[pos].toInt() and 0xFF
                            val hi = chunk[pos + 1].toInt()
                            chSum += ((hi shl 8) or lo).toShort().toInt() / 32768f
                        }
                        chSum / channels
                    } else {
                        ((chunk[base].toInt() and 0xFF) - 128) / 128f
                    }
                    acc += monoSrc
                    accCount++
                    if (accCount >= stride) {
                        val mono = acc / accCount
                        acc = 0f
                        accCount = 0

                        val a = abs(mono)
                        if (a > peakBucket) peakBucket = a
                        bucketCount++
                        if (bucketCount >= bucketSize) {
                            waveformOut.add(peakBucket)
                            peakBucket = 0f
                            bucketCount = 0L
                        }

                        ring[ringPos] = mono
                        ringPos = (ringPos + 1) and (FFT_SIZE - 1)
                        hopAccum++
                        downCount++

                        if (hopAccum >= HOP_SIZE) {
                            hopAccum = 0
                            val endMs = ((downCount * 1000.0) / effRate).toLong()
                            val centerMs = (endMs - windowCenterOffsetMs).coerceAtLeast(0L)
                            val ff = computeSpectralFrame(
                                ring, ringPos, real, imag, prevMag, prevSemitone, prevRms, effRate.toInt(), centerMs
                            )
                            prevRms = ff.rms
                            frames.add(ff)
                        }
                    }
                    f++
                }
                if (bytesReadTotal - lastEmit >= 131072L) {
                    lastEmit = bytesReadTotal
                    onProgress((bytesReadTotal.toFloat() / dataBytes.coerceAtLeast(1L)).coerceIn(0f, 1f))
                }
            }
            if (bucketCount > 0L) waveformOut.add(peakBucket)
            return Triple(frames, durationMs, effRate.toInt())
        }
    }

    private fun decodeWithMediaCodecDownsampled(
        context: Context,
        filePath: String?,
        uri: Uri?,
        waveformOut: ArrayList<Float>,
        isCancelled: () -> Boolean,
        onProgress: (Float) -> Unit,
    ): Triple<ArrayList<MelodyDetector.SpectralFrame>, Long, Int> {
        val frames = ArrayList<MelodyDetector.SpectralFrame>(3072)
        val extractor = MediaExtractor()
        var codec: MediaCodec? = null
        var sampleRate = 44100
        var channels = 2
        var durationUs = 0L

        try {
            when {
                filePath != null && File(filePath).exists() -> extractor.setDataSource(filePath)
                uri != null -> extractor.setDataSource(context, uri, null)
                else -> return Triple(frames, 0L, TARGET_RATE)
            }

            var audioTrackIndex = -1
            var selectedFormat: MediaFormat? = null
            for (i in 0 until extractor.trackCount) {
                val fmt = extractor.getTrackFormat(i)
                val mime = fmt.getString(MediaFormat.KEY_MIME) ?: continue
                if (mime.startsWith("audio/")) {
                    audioTrackIndex = i
                    selectedFormat = fmt
                    break
                }
            }
            if (audioTrackIndex < 0 || selectedFormat == null) {
                return Triple(frames, 0L, TARGET_RATE)
            }

            extractor.selectTrack(audioTrackIndex)
            val mime = selectedFormat.getString(MediaFormat.KEY_MIME) ?: return Triple(frames, 0L, TARGET_RATE)
            sampleRate = if (selectedFormat.containsKey(MediaFormat.KEY_SAMPLE_RATE)) {
                selectedFormat.getInteger(MediaFormat.KEY_SAMPLE_RATE).coerceAtLeast(8000)
            } else 44100
            channels = if (selectedFormat.containsKey(MediaFormat.KEY_CHANNEL_COUNT)) {
                selectedFormat.getInteger(MediaFormat.KEY_CHANNEL_COUNT).coerceAtLeast(1)
            } else 2
            durationUs = if (selectedFormat.containsKey(MediaFormat.KEY_DURATION)) {
                selectedFormat.getLong(MediaFormat.KEY_DURATION)
            } else 0L

            var stride = (sampleRate / TARGET_RATE).coerceAtLeast(1)
            var effRate = sampleRate.toDouble() / stride
            var windowCenterOffsetMs = ((FFT_SIZE * 370.0) / effRate).toLong()

            codec = MediaCodec.createDecoderByType(mime)
            codec.configure(selectedFormat, null, null, 0)
            codec.start()

            val real = FloatArray(FFT_SIZE)
            val imag = FloatArray(FFT_SIZE)
            val prevMag = FloatArray(FFT_SIZE / 2)
            val prevSemitone = FloatArray(MelodyDetector.SEMITONE_COUNT)
            val ring = FloatArray(FFT_SIZE)
            var ringPos = 0
            var hopAccum = 0
            var tempShorts = ShortArray(4096)
            var acc = 0f
            var accCount = 0
            var prevRms = 0f
            var streamOriginPtsUs = -1L
            var decodedFrames = 0L
            var maxEndMs = 0L

            val bufferInfo = MediaCodec.BufferInfo()
            var inputDone = false
            var outputDone = false
            var peakBucket = 0f
            val estDownSamples = max(1L, ((if (durationUs > 0L) durationUs else 180_000_000L) * effRate.toLong()) / 1_000_000L)
            val bucketSize = max(1L, estDownSamples / 640L)
            var bucketCount = 0L
            var lastProgressMs = 0L

            while (!outputDone) {
                if (isCancelled()) throw CancellationException("Analisis dibatalkan")

                if (!inputDone) {
                    val inIdx = codec.dequeueInputBuffer(CODEC_TIMEOUT_US)
                    if (inIdx >= 0) {
                        val inBuf = codec.getInputBuffer(inIdx)
                        if (inBuf != null) {
                            val sampleSize = extractor.readSampleData(inBuf, 0)
                            if (sampleSize < 0) {
                                codec.queueInputBuffer(
                                    inIdx, 0, 0, 0L, MediaCodec.BUFFER_FLAG_END_OF_STREAM
                                )
                                inputDone = true
                            } else {
                                codec.queueInputBuffer(inIdx, 0, sampleSize, extractor.sampleTime, 0)
                                extractor.advance()
                            }
                        }
                    }
                }

                val outIdx = codec.dequeueOutputBuffer(bufferInfo, CODEC_TIMEOUT_US)
                if (outIdx == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED) {
                    val outFmt = codec.outputFormat
                    if (outFmt.containsKey(MediaFormat.KEY_SAMPLE_RATE)) {
                        sampleRate = outFmt.getInteger(MediaFormat.KEY_SAMPLE_RATE).coerceAtLeast(8000)
                    }
                    if (outFmt.containsKey(MediaFormat.KEY_CHANNEL_COUNT)) {
                        channels = outFmt.getInteger(MediaFormat.KEY_CHANNEL_COUNT).coerceAtLeast(1)
                    }
                    stride = (sampleRate / TARGET_RATE).coerceAtLeast(1)
                    effRate = sampleRate.toDouble() / stride
                    windowCenterOffsetMs = ((FFT_SIZE * 370.0) / effRate).toLong()
                    acc = 0f
                    accCount = 0
                    if (frames.isEmpty()) decodedFrames = 0L
                } else if (outIdx >= 0) {
                    val outBuf = codec.getOutputBuffer(outIdx)
                    if (outBuf != null && bufferInfo.size > 0) {
                        if (streamOriginPtsUs < 0L) {
                            streamOriginPtsUs = bufferInfo.presentationTimeUs.coerceAtLeast(0L)
                        }
                        val ptsMs = ((bufferInfo.presentationTimeUs - streamOriginPtsUs).coerceAtLeast(0L)) / 1000.0
                        val sampleClockMs = (decodedFrames * 1000.0) / sampleRate
                        // Gunakan jam sampel PCM monotonik agar bebas jitter paket MP3;
                        // hanya resinkronisasi bila PTS benar-benar melompat > 45ms (mis. gap/padding).
                        val bufStartMs = if (abs(ptsMs - sampleClockMs) > 45.0) {
                            decodedFrames = ((ptsMs * sampleRate) / 1000.0).toLong().coerceAtLeast(0L)
                            ptsMs
                        } else {
                            sampleClockMs
                        }

                        outBuf.position(bufferInfo.offset)
                        outBuf.limit(bufferInfo.offset + bufferInfo.size)
                        outBuf.order(ByteOrder.LITTLE_ENDIAN)
                        val shortBuf = outBuf.asShortBuffer()
                        val remaining = shortBuf.remaining()
                        if (remaining > tempShorts.size) {
                            tempShorts = ShortArray(remaining)
                        }
                        shortBuf.get(tempShorts, 0, remaining)
                        val frameCount = remaining / channels

                        var f = 0
                        while (f < frameCount) {
                            val base = f * channels
                            val monoSrc = if (channels >= 2) {
                                (tempShorts[base].toInt() + tempShorts[base + 1].toInt()) / 65536f
                            } else {
                                tempShorts[base].toInt() / 32768f
                            }
                            acc += monoSrc
                            accCount++

                            if (accCount >= stride) {
                                val mono = acc / accCount
                                acc = 0f
                                accCount = 0

                                val absVal = abs(mono)
                                if (absVal > peakBucket) peakBucket = absVal
                                bucketCount++
                                if (bucketCount >= bucketSize) {
                                    waveformOut.add(peakBucket)
                                    peakBucket = 0f
                                    bucketCount = 0L
                                }

                                ring[ringPos] = mono
                                ringPos = (ringPos + 1) and (FFT_SIZE - 1)
                                hopAccum++

                                if (hopAccum >= HOP_SIZE) {
                                    hopAccum = 0
                                    val offsetInsideBufMs = (f * 1000.0) / sampleRate
                                    val trueEndMs = (bufStartMs + offsetInsideBufMs).toLong()
                                    val centerMs = (trueEndMs - windowCenterOffsetMs).coerceAtLeast(0L)
                                    if (trueEndMs > maxEndMs) maxEndMs = trueEndMs
                                    val ff = computeSpectralFrame(
                                        ring, ringPos, real, imag, prevMag, prevSemitone, prevRms, effRate.toInt(), centerMs
                                    )
                                    prevRms = ff.rms
                                    frames.add(ff)
                                }
                            }
                            f++
                        }
                        decodedFrames += frameCount

                        val currentMs = bufferInfo.presentationTimeUs / 1000L
                        if (durationUs > 0L && currentMs - lastProgressMs >= 450L) {
                            lastProgressMs = currentMs
                            onProgress((bufferInfo.presentationTimeUs.toFloat() / durationUs).coerceIn(0f, 1f))
                        }
                    }
                    codec.releaseOutputBuffer(outIdx, false)
                    if ((bufferInfo.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM) != 0) {
                        outputDone = true
                    }
                }
            }
            if (bucketCount > 0L) waveformOut.add(peakBucket)
            val totalDurationMs = max(durationUs / 1000L, maxEndMs)
            return Triple(frames, totalDurationMs, effRate.toInt())
        } catch (ce: CancellationException) {
            throw ce
        } catch (_: Exception) {
            return Triple(frames, durationUs / 1000L, TARGET_RATE)
        } finally {
            try { codec?.stop() } catch (_: Exception) {}
            try { codec?.release() } catch (_: Exception) {}
            try { extractor.release() } catch (_: Exception) {}
        }
    }

    private fun computeSpectralFrame(
        ring: FloatArray,
        ringPos: Int,
        real: FloatArray,
        imag: FloatArray,
        prevMag: FloatArray,
        prevSemitone: FloatArray,
        prevRms: Float,
        sampleRate: Int,
        timeMs: Long,
    ): MelodyDetector.SpectralFrame {
        var energySum = 0f
        val mask = FFT_SIZE - 1
        for (i in 0 until FFT_SIZE) {
            val s = ring[(ringPos + i) and mask]
            energySum += s * s
            real[i] = s * hannWindow[i]
            imag[i] = 0f
        }
        val rms = sqrt(energySum / FFT_SIZE)

        fftRadix2(real, imag)

        val half = FFT_SIZE / 2
        val binHz = sampleRate.toFloat() / FFT_SIZE
        val magSpec = FloatArray(half)
        val semitoneBins = FloatArray(MelodyDetector.SEMITONE_COUNT)
        val debugBands = FloatArray(MelodyDetector.DEBUG_SPEC_BANDS)

        val dLogMin = ln(MelodyDetector.DEBUG_SPEC_MIN_HZ)
        val dLogSpan = ln(MelodyDetector.DEBUG_SPEC_MAX_HZ) - dLogMin

        var subBassPwr = 0f
        var lowMidPwr = 0f
        var melodyPwr = 0f
        var midHighPwr = 0f
        var highAirPwr = 0f
        var bassPwr = 0f
        var midPwr = 0f
        var highPwr = 0f

        var melodyFlux = 0f
        var drumFlux = 0f
        var broadbandFlux = 0f

        var logSum = 0.0
        var arithSum = 0.0
        var melodyBinCount = 0
        var top1 = 0f
        var top2 = 0f
        var top3 = 0f
        var top4 = 0f
        var weightedFreq = 0f
        var magTotal = 0f
        var harmWeightedFreq = 0f
        var harmMagTotal = 0f

        val ln12Inv = 12.0 / ln(2.0)

        for (k in 1 until half) {
            val re = real[k]
            val im = imag[k]
            val mag = sqrt(re * re + im * im)
            val pwr = mag * mag
            val logMag = ln(1f + mag * 6f)
            magSpec[k] = logMag
            val diff = logMag - prevMag[k]
            val freq = k * binHz

            if (freq in MelodyDetector.DEBUG_SPEC_MIN_HZ..MelodyDetector.DEBUG_SPEC_MAX_HZ) {
                val bIdx = (((ln(freq) - dLogMin) / dLogSpan) * MelodyDetector.DEBUG_SPEC_BANDS)
                    .toInt().coerceIn(0, MelodyDetector.DEBUG_SPEC_BANDS - 1)
                if (logMag > debugBands[bIdx]) debugBands[bIdx] = logMag
            }

            if (diff > 0f) {
                when {
                    freq < 185f -> {
                        drumFlux += diff * 1.45f
                        broadbandFlux += diff * 1.15f
                    }
                    freq <= 3600f -> {
                        val mw = if (freq in 230f..2400f) 1.38f else 1.02f
                        melodyFlux += diff * mw
                        broadbandFlux += diff * 1.10f
                    }
                    else -> {
                        drumFlux += diff * 1.15f
                        broadbandFlux += diff * 0.65f
                    }
                }
            }
            prevMag[k] = logMag

            // Proyeksi ke 65-semitone bank (D2=MIDI 38 .. F#7=MIDI 102)
            if (freq in 70f..3100f) {
                val midi = 69.0 + ln12Inv * ln(freq / 440.0)
                val sIdx = (midi - MelodyDetector.BASE_MIDI + 0.5).toInt()
                if (sIdx in 0 until MelodyDetector.SEMITONE_COUNT) {
                    if (logMag > semitoneBins[sIdx]) semitoneBins[sIdx] = logMag
                }
            }

            when {
                freq < 175f -> subBassPwr += pwr
                freq <= 3600f -> {
                    melodyPwr += pwr
                    if (freq < 420f) lowMidPwr += pwr else midHighPwr += pwr

                    val safeMag = mag.coerceAtLeast(1e-5f)
                    logSum += ln(safeMag)
                    arithSum += safeMag
                    melodyBinCount++

                    if (mag > top1) { top4 = top3; top3 = top2; top2 = top1; top1 = mag }
                    else if (mag > top2) { top4 = top3; top3 = top2; top2 = mag }
                    else if (mag > top3) { top4 = top3; top3 = mag }
                    else if (mag > top4) { top4 = mag }

                    harmWeightedFreq += freq * pwr
                    harmMagTotal += pwr
                }
                else -> highAirPwr += pwr
            }

            when {
                freq < 240f -> bassPwr += pwr
                freq < 1800f -> midPwr += pwr
                else -> highPwr += pwr
            }
            if (freq in 65f..4800f) {
                weightedFreq += freq * mag
                magTotal += mag
            }
        }

        // Perubahan positif pada bank 65-semitone (menangkap petikan arpeggio di atas senar berdengung, biola, flute, sax, piano/gitar lembut!)
        var salienceFlux = 0f
        for (i in 0 until MelodyDetector.SEMITONE_COUNT) {
            val cur = semitoneBins[i]
            val delta = cur - prevSemitone[i]
            if (delta > 0.09f) {
                salienceFlux += delta * MelodyDetector.melodyRegisterWeights[i]
            }
            prevSemitone[i] = cur
        }
        salienceFlux *= 0.64f

        val spectralFlatness = if (melodyBinCount > 4 && arithSum > 1e-4) {
            val geoMean = exp(logSum / melodyBinCount)
            val ariMean = arithSum / melodyBinCount
            (geoMean / ariMean).toFloat().coerceIn(0f, 1f)
        } else 0.5f

        val mMagSum = arithSum.toFloat().coerceAtLeast(1e-4f)
        val tonalPeakRatio = ((top1 + top2 + top3 + top4) / mMagSum).coerceIn(0f, 1f)

        val allowLowSoloBass = (midHighPwr < subBassPwr * 0.25f) && spectralFlatness < 0.44f
        val poly = if (rms >= 0.005f &&
            (melodyPwr > subBassPwr * 0.09f || (lowMidPwr > subBassPwr * 0.20f && spectralFlatness < 0.50f) || allowLowSoloBass)
        ) {
            MelodyDetector.extractHarmonicPolyphony(
                semitoneBins = semitoneBins,
                magSpectrum = magSpec,
                binHz = binHz,
                spectralFlatness = spectralFlatness,
                allowLowSoloBass = allowLowSoloBass,
            )
        } else {
            MelodyDetector.PolyExtraction(
                salienceBins = FloatArray(MelodyDetector.SEMITONE_COUNT),
                polyPitchesHz = FloatArray(MelodyDetector.MAX_POLY_PEAKS),
                polySaliences = FloatArray(MelodyDetector.MAX_POLY_PEAKS),
                polyCount = 0,
                topPitchHz = 0f,
                confidence = 0f,
                isChordLike = false,
                topVoiceDominance = 0f,
                rawPeakEnergy = 0f,
            )
        }

        var primaryPitchHz = poly.topPitchHz
        var pitchConf = poly.confidence
        // Jangan biarkan autocorrelation sinyal penuh (yang mengandung bass pengiring keras!)
        // membajak pitch melodi utama turun ke register bass (< 175 Hz) atau melompat ke frekuensi palsu tinggi!
        if (rms >= 0.007f && spectralFlatness < 0.58f && poly.polyCount <= 2 && poly.confidence < 0.45f) {
            val (acHz, acConf) = MelodyDetector.estimatePitchAutocorr(ring, ringPos, sampleRate, maxHz = 1050f)
            val acBlockedByMelody = !allowLowSoloBass && acHz < 175f && primaryPitchHz >= 180f && midHighPwr > subBassPwr * 0.14f
            if (!acBlockedByMelody && acHz in 72f..1050f && acConf >= 0.46f) {
                if (primaryPitchHz <= 0f) {
                    primaryPitchHz = acHz
                    pitchConf = acConf
                } else {
                    val semiDiff = abs(MelodyDetector.hzToMidi(acHz) - MelodyDetector.hzToMidi(primaryPitchHz))
                    when {
                        semiDiff <= 1.5f -> {
                            primaryPitchHz = acHz
                            pitchConf = max(pitchConf, acConf)
                        }
                        poly.polyCount == 1 && semiDiff <= 10f && acConf > pitchConf + 0.18f && !(acHz < 175f && !allowLowSoloBass) -> {
                            primaryPitchHz = acHz
                            pitchConf = acConf
                        }
                        else -> Unit
                    }
                }
            }
        }

        val energyRise = max(0f, rms - prevRms) * 14f
        val totalBroadFlux = broadbandFlux + energyRise

        val centroidHz = if (magTotal > 1e-4f) weightedFreq / magTotal else 700f
        val centroidNorm = ((ln(centroidHz.coerceIn(75f, 4200f)) - ln(75f)) /
            (ln(4200f) - ln(75f))).coerceIn(0f, 1f)
        val harmCentroidHz = if (harmMagTotal > 1e-4f) harmWeightedFreq / harmMagTotal else centroidHz

        val bSqrt = sqrt(bassPwr)
        val mSqrt = sqrt(midPwr)
        val hSqrt = sqrt(highPwr)
        val bandSum = (bSqrt + mSqrt + hSqrt).coerceAtLeast(1e-4f)

        val harmProf = MelodyDetector.computeHarmonicProfile(magSpec, binHz, primaryPitchHz)
        val attackSharpness = (max(0f, rms - prevRms) / rms.coerceAtLeast(0.01f)).coerceIn(0f, 1f)

        return MelodyDetector.SpectralFrame(
            timeMs = timeMs,
            rms = rms,
            subBassEnergy = sqrt(subBassPwr),
            lowMidEnergy = sqrt(lowMidPwr),
            melodyBandEnergy = sqrt(melodyPwr),
            highAirEnergy = sqrt(highAirPwr),
            melodyFlux = melodyFlux,
            salienceFlux = salienceFlux,
            drumFlux = drumFlux,
            broadbandFlux = totalBroadFlux,
            spectralFlatness = spectralFlatness,
            tonalPeakRatio = tonalPeakRatio,
            centroidNorm = centroidNorm,
            bassRatio = bSqrt / bandSum,
            midRatio = mSqrt / bandSum,
            highRatio = hSqrt / bandSum,
            semitoneBins = semitoneBins,
            salienceBins = poly.salienceBins,
            polyPitchesHz = poly.polyPitchesHz,
            polySaliences = poly.polySaliences,
            polyCount = poly.polyCount,
            primaryPitchHz = primaryPitchHz,
            pitchConfidence = pitchConf,
            isChordLike = poly.isChordLike,
            topVoiceDominance = poly.topVoiceDominance,
            harmonicCentroidHz = harmCentroidHz,
            rawPeakEnergy = poly.rawPeakEnergy,
            debugBands = debugBands,
            attackSharpness = attackSharpness,
            fundamentalPurity = harmProf.fundamentalPurity,
            harmonicBrightness = harmProf.harmonicBrightness,
            oddEvenRatio = harmProf.oddEvenRatio,
            h1ToH5Presence = harmProf.presentHarmonics,
            estimatedInstrument = LeadInstrument.NONE,
        )
    }

    /**
     * Seleksi event melodi adaptif lokal:
     * - Tidak lagi membuang intro/interlude/solo lembut akibat dominasi energi chorus global!
     * - Membedakan nada melodi di atas bass/kick berat vs hantaman kick murni menggunakan stabilitas harmonik.
     * - Menangkap serangan tajam (Pass A), perubahan pitch legato (Pass B), dan fallback drum saat jeda melodi (Pass C).
     */
    private fun pickDualStreamMelodyEvents(
        frames: List<MelodyDetector.SpectralFrame>,
        hpss: Array<MelodyDetector.HpssFrameScores>,
        contourHz: FloatArray,
        hopMs: Float,
        durationMs: Long,
        isCancelled: () -> Boolean,
    ): DualStreamResult {
        val n = frames.size
        if (n < 6) {
            val emptySeg = listOf(
                MelodyActivitySegment(
                    startMs = 0L,
                    endMs = durationMs.coerceAtLeast(1L),
                    state = MelodyActivityState.MELODY_INACTIVE,
                    instrument = LeadInstrument.NONE,
                    reason = "Audio terlalu pendek atau hening",
                )
            )
            return DualStreamResult(emptyList(), emptyList(), emptySeg, emptyList())
        }

        val melodyPrefix = FloatArray(n + 1)
        val drumPrefix = FloatArray(n + 1)
        val rmsPrefix = FloatArray(n + 1)
        val melEnergyPrefix = FloatArray(n + 1)
        val mSample = FloatArray(n)
        val dSample = FloatArray(n)
        val rmsSample = FloatArray(n)

        var maxRms = 0.01f
        var maxMelodyEnergy = 0.01f

        for (i in 0 until n) {
            val f = frames[i]
            val m = hpss[i].melodyActivation
            val d = hpss[i].drumActivation
            melodyPrefix[i + 1] = melodyPrefix[i] + m
            drumPrefix[i + 1] = drumPrefix[i] + d
            rmsPrefix[i + 1] = rmsPrefix[i] + f.rms
            melEnergyPrefix[i + 1] = melEnergyPrefix[i] + max(f.melodyBandEnergy, f.lowMidEnergy * 0.8f)
            mSample[i] = m
            dSample[i] = d
            rmsSample[i] = f.rms
            if (f.rms > maxRms) maxRms = f.rms
            if (f.melodyBandEnergy > maxMelodyEnergy) maxMelodyEnergy = f.melodyBandEnergy
        }
        mSample.sort()
        dSample.sort()
        rmsSample.sort()

        val mP98 = mSample[(n * 0.98f).toInt().coerceIn(0, n - 1)].coerceAtLeast(0.06f)
        val dP98 = dSample[(n * 0.98f).toInt().coerceIn(0, n - 1)].coerceAtLeast(0.06f)
        val noiseFloor = max(0.0042f, min(rmsSample[(n * 0.12f).toInt().coerceIn(0, n - 1)] * 2.2f, maxRms * 0.025f))

        val onsetRadius = max(5, (280f / hopMs).toInt())
        val sectionRadius = max(18, (2200f / hopMs).toInt())

        val rawLeadEvents = ArrayList<DetectedOnset>(n / 5)
        val secondaryEvents = ArrayList<DetectedOnset>(n / 10)
        val drumEvents = ArrayList<DetectedOnset>(n / 8)
        var lastMelodyMs = -MIN_MELODY_GAP_MS
        var lastMelodySustainMs = 0L
        var lastMelodyPitchHz = 0f

        // Pass A: PRIORITAS 1 — Serangan melodi utama (gitar lead, piano, terompet, sax, synth, bass solo)
        for (i in 2 until n - 2) {
            if ((i and 255) == 0 && isCancelled()) throw CancellationException("Analisis dibatalkan")
            val f = frames[i]
            if (f.timeMs < 110L || f.rms < noiseFloor) continue

            val mAct = hpss[i].melodyActivation
            if (mAct < hpss[i - 1].melodyActivation || mAct < hpss[i + 1].melodyActivation) continue
            if (mAct <= hpss[i - 2].melodyActivation && mAct <= hpss[i + 2].melodyActivation) continue

            val wStart = max(0, i - onsetRadius)
            val wEnd = min(n - 1, i + onsetRadius)
            val mMean = (melodyPrefix[wEnd + 1] - melodyPrefix[wStart]) / (wEnd - wStart + 1)

            val sStart = max(0, i - sectionRadius)
            val sEnd = min(n - 1, i + sectionRadius)
            val sLen = (sEnd - sStart + 1).coerceAtLeast(1)
            val sectionMelMean = (melEnergyPrefix[sEnd + 1] - melEnergyPrefix[sStart]) / sLen
            val sectionActMean = (melodyPrefix[sEnd + 1] - melodyPrefix[sStart]) / sLen
            val localFloorRef = max(sectionActMean * 0.46f, mP98 * 0.018f)
            val mThresh = max(mMean * 1.35f + localFloorRef, mP98 * 0.025f)

            val hScore = hpss[i].harmonicRatio
            val preFrame1 = frames[max(0, i - 1)]
            val preFrame2 = frames[max(0, i - 2)]
            val preFrame3 = frames[max(0, i - 3)]
            val bodyFrame = frames[min(n - 1, i + 1)]
            val sustainFrame = frames[min(n - 1, i + 2)]
            val tailFrame = frames[min(n - 1, i + 3)]
            val preMelEnergy = min(preFrame1.melodyBandEnergy, preFrame2.melodyBandEnergy)
            val preMelAvg = (preFrame1.melodyBandEnergy + preFrame2.melodyBandEnergy + preFrame3.melodyBandEnergy) / 3f
            val preLowMid = min(preFrame1.lowMidEnergy, preFrame2.lowMidEnergy)
            val peakMelEnergy = max(f.melodyBandEnergy, max(bodyFrame.melodyBandEnergy, sustainFrame.melodyBandEnergy))
            val peakLowMid = max(f.lowMidEnergy, max(bodyFrame.lowMidEnergy, sustainFrame.lowMidEnergy))
            val bodyMinFlat = min(f.spectralFlatness, min(bodyFrame.spectralFlatness, min(sustainFrame.spectralFlatness, tailFrame.spectralFlatness)))
            val bodyTonality = max(1f - bodyFrame.spectralFlatness, max(1f - sustainFrame.spectralFlatness, 1f - tailFrame.spectralFlatness))
            val bodyMaxConf = max(f.pitchConfidence, max(bodyFrame.pitchConfidence, max(sustainFrame.pitchConfidence, tailFrame.pitchConfidence)))
            val peakPitchConf = bodyMaxConf
            val bodyMaxHarm = max(hScore, max(hpss[min(n - 1, i + 1)].harmonicRatio, hpss[min(n - 1, i + 2)].harmonicRatio))
            val bodyMinPerc = min(hpss[i].percussiveRatio, min(hpss[min(n - 1, i + 1)].percussiveRatio, hpss[min(n - 1, i + 2)].percussiveRatio))
            val localEnergyOk = peakMelEnergy >= max(sectionMelMean * 0.34f, 0.04f)

            val hasNewSemitonePluck = f.salienceFlux >= 0.22f && peakPitchConf >= 0.38f &&
                bodyTonality >= 0.44f && peakMelEnergy >= preMelAvg * 0.88f &&
                bodyMinFlat < 0.56f
            // Judge percussive noise by the note BODY (40-120ms post-onset), NOT just the noisy pick/hi-hat transient frame!
            // A real guitar/piano/vocal note struck with a hi-hat clears up (bodyMinFlat < 0.46, bodyMaxConf >= 0.45).
            // A snare/hi-hat/kick stays flat and low-confidence through its body.
            val onsetIsPercussiveNoise = (bodyMinFlat >= 0.48f && bodyMaxConf < 0.48f) ||
                (bodyMinPerc >= bodyMaxHarm + 0.14f && bodyMaxConf < 0.50f) ||
                (f.spectralFlatness >= 0.66f && bodyMinFlat >= 0.44f && bodyMaxConf < 0.44f)
            val kickDominant = f.drumFlux > f.melodyFlux * 1.25f && peakMelEnergy < preMelAvg * 1.22f && !hasNewSemitonePluck
            val melRising = !kickDominant && !onsetIsPercussiveNoise && (
                peakMelEnergy >= preMelEnergy * 1.14f ||
                    (f.salienceFlux >= 0.28f && peakMelEnergy >= preMelAvg * 0.88f) ||
                    hasNewSemitonePluck
                )
            val lowMidRising = peakLowMid >= preLowMid * 1.14f
            val notNoteOffClick = max(sustainFrame.melodyBandEnergy, tailFrame.melodyBandEnergy) >=
                max(preFrame2.melodyBandEnergy * 0.40f, f.melodyBandEnergy * 0.30f) ||
                max(sustainFrame.lowMidEnergy, tailFrame.lowMidEnergy) >= f.lowMidEnergy * 0.32f

            val subMax = max(f.subBassEnergy, bodyFrame.subBassEnergy)
            val bestMelPitchNow = max(bodyFrame.primaryPitchHz, sustainFrame.primaryPitchHz)
            val candPitchNow = contourHz[min(n - 1, i + 1)].takeIf { it > 0f } ?: bodyFrame.primaryPitchHz
            val gapSincePrevLead = f.timeMs - lastMelodyMs
            val insidePrevHoldWindow = gapSincePrevLead <= max(900L, lastMelodySustainMs + 180L)
            val midiDiffFromPrev = if (lastMelodyPitchHz > 0f && candPitchNow > 0f) {
                abs(MelodyDetector.hzToMidi(candPitchNow) - MelodyDetector.hzToMidi(lastMelodyPitchHz))
            } else 99f
            val isRealNewPitchJump = midiDiffFromPrev >= 1.2f && peakPitchConf >= 0.40f && hpss[i].tonalStability >= 0.30f

            val strongTonalAnchor = peakPitchConf >= 0.40f && hpss[i].tonalStability >= 0.30f &&
                bestMelPitchNow >= 165f &&
                bodyMinFlat < 0.48f &&
                melRising &&
                (f.melodyFlux >= f.drumFlux * 0.42f || isRealNewPitchJump) &&
                peakMelEnergy >= subMax * 0.22f
            val isMelodicBass = bestMelPitchNow in 72f..195f &&
                peakPitchConf >= 0.50f && bodyTonality >= 0.60f && hpss[i].tonalStability >= 0.44f &&
                lowMidRising && !kickDominant && !onsetIsPercussiveNoise &&
                hpss[i].percussiveRatio < 0.44f &&
                bodyFrame.melodyBandEnergy < bodyFrame.lowMidEnergy * 1.85f
            val notPureKick = (peakMelEnergy >= subMax * 0.62f && melRising) || strongTonalAnchor || isMelodicBass
            val notPureNoise = !onsetIsPercussiveNoise &&
                (bodyMaxHarm >= 0.30f || (bodyTonality >= 0.44f && peakPitchConf >= 0.38f)) &&
                (max(bodyFrame.melodyBandEnergy, sustainFrame.melodyBandEnergy) >= bodyFrame.highAirEnergy * 0.38f || peakPitchConf >= 0.44f)
            val isMelodicAttack = (f.melodyFlux >= f.drumFlux * 0.42f && melRising) ||
                (bodyMaxHarm >= 0.40f && f.salienceFlux >= 0.22f && !kickDominant && !onsetIsPercussiveNoise) ||
                strongTonalAnchor ||
                isMelodicBass

            // Clear tonal body onset (e.g. guitar/piano/vocal attack next to a loud hi-hat/snare whose broadband flux inflated mMean)
            val strongTonalBodyBypass = strongTonalAnchor &&
                bodyMaxConf >= 0.48f &&
                bodyMinFlat < 0.42f &&
                bodyMaxHarm >= bodyMinPerc &&
                peakMelEnergy >= preMelAvg * 1.40f &&
                f.melodyFlux >= f.drumFlux * 1.15f &&
                mAct >= max(sectionActMean * 0.55f, mP98 * 0.04f)
            val thresholdOk = mAct >= mThresh || strongTonalBodyBypass

            val samePitchVibratoRipple = gapSincePrevLead >= 110L &&
                ((insidePrevHoldWindow && midiDiffFromPrev <= 1.25f && peakMelEnergy < preMelAvg * 1.30f && f.salienceFlux < 0.34f) ||
                    (gapSincePrevLead <= 620L && midiDiffFromPrev <= 0.65f && peakMelEnergy < preMelAvg * 1.18f && f.salienceFlux < 0.25f))
            // Suppress spurious re-triggers on the exact same pitch caused by loud snare/kick/bass hits over a sustaining note,
            // without killing genuine repeated guitar/piano notes in compressed rock MP3s.
            val samePitchDrumBleed = gapSincePrevLead in 110L..540L &&
                midiDiffFromPrev <= 0.90f &&
                (f.drumFlux > f.melodyFlux * 0.55f ||
                    (bodyMinPerc >= bodyMaxHarm + 0.08f && f.salienceFlux < 0.36f) ||
                    (gapSincePrevLead <= 340L && midiDiffFromPrev <= 0.45f && bodyMinPerc >= 0.42f && f.salienceFlux < 0.30f) ||
                    (f.salienceFlux < 0.28f && peakMelEnergy < preMelAvg * 1.45f))

            if (thresholdOk && localEnergyOk && notNoteOffClick && notPureKick && notPureNoise && isMelodicAttack && !samePitchVibratoRipple && !samePitchDrumBleed) {
                val globalStrength = (mAct / mP98).coerceIn(0f, 1f)
                val localProm = (mAct / max(mMean * 2.2f, mP98 * 0.05f)).coerceIn(0f, 1f)
                val blendedStrength = max(globalStrength, localProm * 0.85f).coerceIn(0f, 1f)
                val conf = (
                    hScore * 0.30f +
                        peakPitchConf * 0.32f +
                        hpss[i].tonalStability * 0.20f +
                        localProm * 0.18f
                    ).coerceIn(0f, 1f)

                var bestPitchHz = contourHz[i].takeIf { it > 0f } ?: f.primaryPitchHz
                var bestPitchConf = f.pitchConfidence
                var bestSalience = f.topVoiceDominance
                for (k in 1..3) {
                    val idx = i + k
                    if (idx < n && frames[idx].pitchConfidence > bestPitchConf) {
                        val cand = contourHz[idx].takeIf { it > 0f } ?: frames[idx].primaryPitchHz
                        if (cand > 0f) {
                            bestPitchHz = cand
                            bestPitchConf = frames[idx].pitchConfidence
                            bestSalience = max(bestSalience, frames[idx].topVoiceDominance)
                        }
                    }
                }

                val sustainMs = MelodyDetector.estimateMelodySustainMs(
                    frames, hpss, contourHz, i, hopMs, max(sectionMelMean, maxMelodyEnergy * 0.10f)
                )

                // Reject spurious same-pitch echo inside the previous note's sustain tail (drum/bass bleed or brass vibrato)
                // while preserving genuine repeated staccato plucks (which have low drumFlux/sub-bass jump & real salience rise).
                val bestMidiDiff = if (lastMelodyPitchHz > 0f && bestPitchHz > 0f) {
                    abs(MelodyDetector.hzToMidi(bestPitchHz) - MelodyDetector.hzToMidi(lastMelodyPitchHz))
                } else 99f
                val drumOrBassSpiked = f.drumFlux > f.melodyFlux * 0.35f ||
                    f.subBassEnergy > min(preFrame1.subBassEnergy, preFrame2.subBassEnergy) * 1.30f
                val isSustainTailEcho = lastMelodySustainMs >= 180L &&
                    gapSincePrevLead in 110L..(lastMelodySustainMs + 220L).coerceAtMost(850L) &&
                    bestMidiDiff <= 0.85f &&
                    sustainMs < 180L &&
                    (drumOrBassSpiked || f.salienceFlux < 0.34f)
                // Catch a snare/kick hit right after a real guitar/piano note on the EXACT same resolved pitch
                // (even when the previous note's sustainMs dropped to 0 due to drum activity).
                val isSamePitchPercEcho = gapSincePrevLead in 110L..360L &&
                    bestMidiDiff <= 0.55f &&
                    hpss[i].percussiveRatio >= 0.40f &&
                    hpss[i].percussiveRatio >= hScore &&
                    conf < 0.62f
                if (isSustainTailEcho || isSamePitchPercEcho) continue

                val inst = MelodyDetector.classifyInstrument(
                    frames = frames,
                    contourHz = contourHz,
                    onsetIdx = i,
                    pitchHz = bestPitchHz,
                    sustainMs = sustainMs,
                    isLegato = false,
                    hopMs = hopMs,
                    allowLowSoloBass = isMelodicBass && !strongTonalAnchor,
                )

                // Pisahkan suara melodi sekunder/ritme yang terlalu rendah & lemah jika melodi jelas tidak dominan
                val isStrongLead = conf >= 0.26f || (bestPitchConf >= 0.34f && bestPitchHz >= 165f) || isMelodicBass
                if (!isStrongLead) {
                    secondaryEvents.add(
                        DetectedOnset(
                            timeMs = f.timeMs,
                            strength = blendedStrength * 0.85f,
                            bassRatio = f.bassRatio,
                            midRatio = f.midRatio,
                            highRatio = f.highRatio,
                            centroidNorm = if (bestPitchHz > 0f) MelodyDetector.pitchHzToNorm(bestPitchHz) else f.centroidNorm,
                            sustainMs = sustainMs,
                            source = NoteSource.SECONDARY,
                            melodyScore = hScore,
                            drumScore = hpss[i].percussiveRatio,
                            pitchHz = bestPitchHz,
                            pitchConfidence = bestPitchConf,
                            harmonicRatio = hScore,
                            spectralFlatness = f.spectralFlatness,
                            isChordLike = f.isChordLike,
                            polyPitchCount = max(f.polyCount, bodyFrame.polyCount).coerceAtLeast(1),
                            salience = bestSalience,
                            isLegatoTransition = false,
                            localProminence = localProm,
                            confidence = conf,
                            instrument = if (f.isChordLike) LeadInstrument.RHYTHM_ACC else LeadInstrument.SECONDARY_MELODY,
                            isFiller = true,
                        )
                    )
                    continue
                }

                val gapFromPrev = f.timeMs - lastMelodyMs
                if (gapFromPrev < MIN_MELODY_GAP_MS) {
                    val prev = rawLeadEvents.lastOrNull()
                    if (prev != null && blendedStrength > prev.strength * 1.25f) {
                        rawLeadEvents.removeAt(rawLeadEvents.lastIndex)
                    } else {
                        continue
                    }
                } else if (gapFromPrev < 120L) {
                    val prev = rawLeadEvents.lastOrNull()
                    if (prev != null && prev.strength < blendedStrength * 0.55f) {
                        rawLeadEvents.removeAt(rawLeadEvents.lastIndex)
                    }
                }

                val chordConfirmed = (f.isChordLike || bodyFrame.isChordLike) &&
                    max(f.polyCount, bodyFrame.polyCount) >= 2 &&
                    bestSalience < 0.78f

                rawLeadEvents.add(
                    DetectedOnset(
                        timeMs = f.timeMs,
                        strength = blendedStrength,
                        bassRatio = f.bassRatio,
                        midRatio = f.midRatio,
                        highRatio = f.highRatio,
                        centroidNorm = if (bestPitchConf >= 0.14f && bestPitchHz > 0f) {
                            MelodyDetector.pitchHzToNorm(bestPitchHz)
                        } else {
                            f.centroidNorm
                        },
                        sustainMs = sustainMs,
                        source = NoteSource.MELODY,
                        melodyScore = bodyMaxHarm,
                        drumScore = bodyMinPerc,
                        pitchHz = bestPitchHz,
                        pitchConfidence = bestPitchConf,
                        harmonicRatio = bodyMaxHarm,
                        spectralFlatness = bodyMinFlat,
                        isChordLike = chordConfirmed,
                        polyPitchCount = max(f.polyCount, bodyFrame.polyCount).coerceAtLeast(1),
                        salience = bestSalience,
                        isLegatoTransition = false,
                        localProminence = localProm,
                        confidence = conf,
                        instrument = inst,
                        isFiller = false,
                    )
                )
                lastMelodyMs = f.timeMs
                lastMelodySustainMs = sustainMs
                if (bestPitchHz > 0f) lastMelodyPitchHz = bestPitchHz
            }
        }

        // Pass B: Transisi melodi LEGATO adaptif lokal (biola, flute, saksofon, synth/solo halus)
        var lastLegatoMs = -MIN_LEGATO_GAP_MS
        var lastStablePitchHz = lastMelodyPitchHz
        var i = 3
        while (i < n - 3) {
            if ((i and 255) == 0 && isCancelled()) throw CancellationException("Analisis dibatalkan")
            val f = frames[i]
            val cHz = contourHz[i]
            val sStart = max(0, i - sectionRadius)
            val sEnd = min(n - 1, i + sectionRadius)
            val sectionMelMean = (melEnergyPrefix[sEnd + 1] - melEnergyPrefix[sStart]) / (sEnd - sStart + 1).coerceAtLeast(1)

            if (cHz > 0f &&
                f.rms >= noiseFloor &&
                f.pitchConfidence >= 0.30f &&
                f.spectralFlatness < 0.58f &&
                max(f.melodyBandEnergy, f.lowMidEnergy * 0.9f) >= max(sectionMelMean * 0.38f, 0.045f) &&
                (f.timeMs - lastLegatoMs) >= MIN_LEGATO_GAP_MS
            ) {
                val prevHz = contourHz[i - 1]
                val nextHz = contourHz[i + 1]
                val next2Hz = contourHz[i + 2]
                if (prevHz > 0f && nextHz > 0f && next2Hz > 0f) {
                    val curMidi = MelodyDetector.hzToMidi(cHz)
                    val prevMidi = MelodyDetector.hzToMidi(prevHz)
                    val nextMidi = MelodyDetector.hzToMidi(nextHz)
                    val next2Midi = MelodyDetector.hzToMidi(next2Hz)

                    val jumpFromPrev = abs(curMidi - prevMidi)
                    val stableAhead = abs(nextMidi - curMidi) <= 0.90f && abs(next2Midi - curMidi) <= 1.05f
                    val farFromLastStable = lastStablePitchHz <= 0f ||
                        abs(curMidi - MelodyDetector.hzToMidi(lastStablePitchHz)) >= 1.75f

                    if (jumpFromPrev >= 1.75f && stableAhead && farFromLastStable) {
                        if (!isCloseToExistingMelody(f.timeMs, rawLeadEvents, 115L)) {
                            val sustainMs = MelodyDetector.estimateMelodySustainMs(
                                frames, hpss, contourHz, i, hopMs, max(sectionMelMean, maxMelodyEnergy * 0.10f)
                            )
                            val conf = (f.pitchConfidence * 0.50f + hpss[i].tonalStability * 0.32f +
                                (1f - f.spectralFlatness) * 0.18f).coerceIn(0.32f, 0.95f)
                            val strength = (0.45f + f.pitchConfidence * 0.42f).coerceIn(0.38f, 0.92f)
                            val inst = MelodyDetector.classifyInstrument(
                                frames = frames,
                                contourHz = contourHz,
                                onsetIdx = i,
                                pitchHz = cHz,
                                sustainMs = sustainMs,
                                isLegato = true,
                                hopMs = hopMs,
                                allowLowSoloBass = cHz < 165f,
                            )
                            rawLeadEvents.add(
                                DetectedOnset(
                                    timeMs = f.timeMs,
                                    strength = strength,
                                    bassRatio = f.bassRatio,
                                    midRatio = f.midRatio,
                                    highRatio = f.highRatio,
                                    centroidNorm = MelodyDetector.pitchHzToNorm(cHz),
                                    sustainMs = sustainMs,
                                    source = NoteSource.MELODY,
                                    melodyScore = max(hpss[i].harmonicRatio, 0.62f),
                                    drumScore = hpss[i].percussiveRatio,
                                    pitchHz = cHz,
                                    pitchConfidence = f.pitchConfidence,
                                    harmonicRatio = hpss[i].harmonicRatio,
                                    spectralFlatness = f.spectralFlatness,
                                    isChordLike = false,
                                    polyPitchCount = f.polyCount.coerceAtLeast(1),
                                    salience = f.topVoiceDominance,
                                    isLegatoTransition = true,
                                    localProminence = 0.72f,
                                    confidence = conf,
                                    instrument = inst,
                                    isFiller = false,
                                )
                            )
                            lastLegatoMs = f.timeMs
                            lastStablePitchHz = cHz
                        }
                    } else if (stableAhead) {
                        lastStablePitchHz = cHz
                    }
                }
            }
            i++
        }

        rawLeadEvents.sortBy { it.timeMs }
        // 1) Prune percussive snare/hi-hat/tom leaks (drumScore clearly exceeds harmonicRatio & high spectral flatness)
        // 2) Prune isolated single-kick low-frequency (<160Hz) spikes with no melodic neighbors
        // 3) When an upper lead melody clearly exists (median >= 260Hz), drop weak percussive low-register pad/kick thumps!
        val nonPercLead = rawLeadEvents.filter { ev ->
            val isHighNoiseHit = ev.spectralFlatness >= 0.48f && ev.pitchConfidence < 0.48f && ev.sustainMs == 0L
            val isPercussiveLeak = ev.drumScore >= ev.harmonicRatio + 0.12f &&
                (ev.spectralFlatness >= 0.44f || (ev.sustainMs == 0L && ev.pitchConfidence < 0.52f))
            val isLowUnsustainedThump = ev.pitchHz in 1f..220f &&
                ev.sustainMs == 0L &&
                ev.drumScore >= ev.harmonicRatio + 0.05f
            val isBroadbandSnareCrack = ev.drumScore >= ev.harmonicRatio + 0.06f &&
                ev.spectralFlatness >= 0.44f &&
                ev.pitchConfidence < 0.52f
            !isHighNoiseHit && !isPercussiveLeak && !isLowUnsustainedThump && !isBroadbandSnareCrack
        }
        val strongUpperLead = nonPercLead.filter { it.pitchHz >= 260f && it.confidence >= 0.42f }
        val hasUpperLead = strongUpperLead.size >= 4
        val upperMedianHz = if (hasUpperLead) {
            val s = strongUpperLead.map { it.pitchHz }.sorted()
            s[s.size / 2]
        } else 0f
        val filteredLeadEvents = nonPercLead.filter { ev ->
            val isIsolatedLowSpike = ev.pitchHz in 1f..170f &&
                ev.sustainMs == 0L &&
                (ev.drumScore >= ev.harmonicRatio * 0.72f ||
                    (ev.pitchHz < 125f && nonPercLead.count { other ->
                        other !== ev && other.pitchHz in 72f..200f &&
                            other.harmonicRatio >= other.drumScore &&
                            (other.sustainMs >= 100L || other.spectralFlatness < 0.25f) &&
                            abs(other.timeMs - ev.timeMs) <= 1800L
                    } < 2)) &&
                nonPercLead.count { other ->
                    other !== ev && other.pitchHz in 72f..200f &&
                        other.harmonicRatio >= other.drumScore &&
                        (other.sustainMs >= 100L || other.drumScore < other.harmonicRatio * 0.68f) &&
                        abs(other.timeMs - ev.timeMs) <= 1800L
                } < 2
            val isLowPadDrumThump = hasUpperLead &&
                ev.pitchHz in 1f..235f &&
                (ev.drumScore >= ev.harmonicRatio + 0.04f ||
                    (ev.pitchHz < upperMedianHz * 0.42f && ev.confidence < 0.58f) ||
                    (ev.pitchHz < 140f && ev.sustainMs == 0L))
            !isIsolatedLowSpike && !isLowPadDrumThump
        }
        val smoothedLeadEvents = MelodyDetector.smoothPhraseInstruments(filteredLeadEvents)

        // Pass C: PRIORITAS 3 — Jalur Pengiring (Terpisah!)
        // 1) Melodi sekunder / ritme kord (diproses terpisah dari melodi utama)
        var lastSecMs = -MIN_SECONDARY_GAP_MS
        for (idx in 2 until n - 2) {
            val f = frames[idx]
            if (f.timeMs < 110L || f.rms < noiseFloor * 1.25f) continue
            if ((f.timeMs - lastSecMs) < MIN_SECONDARY_GAP_MS) continue
            val isTonalFiller = f.isChordLike && f.pitchConfidence >= 0.25f &&
                f.spectralFlatness < 0.54f && f.salienceFlux >= 0.18f &&
                !isCloseToExistingMelody(f.timeMs, smoothedLeadEvents, 180L)
            if (isTonalFiller) {
                secondaryEvents.add(
                    DetectedOnset(
                        timeMs = f.timeMs,
                        strength = (f.salienceFlux * 0.7f).coerceIn(0.25f, 0.85f),
                        bassRatio = f.bassRatio,
                        midRatio = f.midRatio,
                        highRatio = f.highRatio,
                        centroidNorm = if (f.primaryPitchHz > 0f) MelodyDetector.pitchHzToNorm(f.primaryPitchHz) else f.centroidNorm,
                        sustainMs = 0L,
                        source = NoteSource.SECONDARY,
                        melodyScore = hpss[idx].harmonicRatio,
                        drumScore = hpss[idx].percussiveRatio,
                        pitchHz = f.primaryPitchHz,
                        pitchConfidence = f.pitchConfidence,
                        harmonicRatio = hpss[idx].harmonicRatio,
                        spectralFlatness = f.spectralFlatness,
                        isChordLike = true,
                        polyPitchCount = f.polyCount.coerceAtLeast(1),
                        salience = f.topVoiceDominance,
                        isLegatoTransition = false,
                        localProminence = 0.5f,
                        confidence = (f.pitchConfidence * 0.65f + hpss[idx].harmonicRatio * 0.35f).coerceIn(0.25f, 0.80f),
                        instrument = LeadInstrument.RHYTHM_ACC,
                        isFiller = true,
                    )
                )
                lastSecMs = f.timeMs
            }
        }

        // 2) Drum / Perkusi (kick, snare, hi-hat)
        var lastDrumMs = -MIN_DRUM_GAP_MS
        for (idx in 2 until n - 2) {
            if ((idx and 255) == 0 && isCancelled()) throw CancellationException("Analisis dibatalkan")
            val f = frames[idx]
            if (f.timeMs < 110L || f.rms < noiseFloor * 1.4f) continue

            val dAct = hpss[idx].drumActivation
            if (dAct < hpss[idx - 1].drumActivation || dAct < hpss[idx + 1].drumActivation) continue
            if (dAct <= hpss[idx - 2].drumActivation && dAct <= hpss[idx + 2].drumActivation) continue

            val wStart = max(0, idx - onsetRadius)
            val wEnd = min(n - 1, idx + onsetRadius)
            val dMean = (drumPrefix[wEnd + 1] - drumPrefix[wStart]) / (wEnd - wStart + 1)
            val dThresh = dMean * 1.38f + dP98 * 0.08f

            if (dAct >= dThresh && (f.timeMs - lastDrumMs) >= MIN_DRUM_GAP_MS) {
                val strength = (dAct / dP98).coerceIn(0f, 1f)
                val localProm = (dAct / max(dMean * 2.1f, dP98 * 0.06f)).coerceIn(0f, 1f)
                drumEvents.add(
                    DetectedOnset(
                        timeMs = f.timeMs,
                        strength = max(strength, localProm * 0.78f).coerceIn(0f, 1f),
                        bassRatio = f.bassRatio,
                        midRatio = f.midRatio,
                        highRatio = f.highRatio,
                        centroidNorm = f.centroidNorm,
                        sustainMs = 0L,
                        source = NoteSource.DRUM,
                        melodyScore = hpss[idx].harmonicRatio,
                        drumScore = hpss[idx].percussiveRatio,
                        pitchHz = 0f,
                        pitchConfidence = 0f,
                        harmonicRatio = hpss[idx].harmonicRatio,
                        spectralFlatness = f.spectralFlatness,
                        isChordLike = false,
                        polyPitchCount = 1,
                        salience = 0.25f,
                        isLegatoTransition = false,
                        localProminence = localProm,
                        confidence = (hpss[idx].percussiveRatio * 0.42f + localProm * 0.36f).coerceIn(0f, 0.78f),
                        instrument = LeadInstrument.DRUMS,
                        isFiller = true,
                    )
                )
                lastDrumMs = f.timeMs
            }
        }

        val rawAccompaniment = (secondaryEvents + drumEvents).sortedBy { it.timeMs }

        // PRIORITAS 2 — Deteksi aktivitas melodi utama (MELODY_ACTIVE vs MELODY_INACTIVE) & alasan pergantian
        val activitySegments = MelodyDetector.buildMelodyActivitySegments(
            leadEvents = smoothedLeadEvents,
            accompanimentEvents = rawAccompaniment,
            frames = frames,
            contourHz = contourHz,
            durationMs = durationMs,
            phraseGapThresholdMs = PHRASE_GAP_END_MS,
        )

        // Tempelkan alasan aktif/pergantian pada setiap event melodi utama
        val leadMelodyOnsets = smoothedLeadEvents.map { ev ->
            val seg = findSegmentAt(activitySegments, ev.timeMs, preferState = MelodyActivityState.MELODY_ACTIVE)
            ev.copy(
                isFiller = false,
                switchReason = seg?.reason ?: "Prioritas melodi utama: ${ev.instrument.displayName}",
            )
        }

        // Susun mergedOnsets yang PATUH pada aturan prioritas:
        // - SEMUA leadMelodyOnsets masuk lebih dulu.
        // - Accompaniment hanya boleh mengisi segmen MELODY_INACTIVE sesuai urutan:
        //   1) SECONDARY_MELODY  2) DRUMS  3) RHYTHM_ACC
        // - Tidak boleh bertabrakan dengan guard buffer melodi utama!
        val merged = ArrayList<DetectedOnset>(leadMelodyOnsets.size + rawAccompaniment.size / 2)
        merged.addAll(leadMelodyOnsets)

        val inactiveSegments = activitySegments.filter { it.state == MelodyActivityState.MELODY_INACTIVE }
        for (seg in inactiveSegments) {
            val segStart = seg.startMs
            val segEnd = seg.endMs
            val hasNextLead = leadMelodyOnsets.any { it.timeMs >= segEnd }
            val hasPrevLead = leadMelodyOnsets.any { it.timeMs <= segStart }
            val allowedStart = if (hasPrevLead) segStart + MELODY_GUARD_AFTER_MS else segStart
            val allowedEnd = if (hasNextLead) segEnd - MELODY_GUARD_BEFORE_MS else segEnd
            if (allowedEnd <= allowedStart) continue

            val candidates = rawAccompaniment.filter { it.timeMs in allowedStart..allowedEnd }
            if (candidates.isEmpty()) continue

            val secMel = candidates.filter { it.instrument == LeadInstrument.SECONDARY_MELODY && it.confidence >= 0.30f }
            val drums = candidates.filter {
                it.instrument == LeadInstrument.DRUMS &&
                    if (leadMelodyOnsets.isEmpty()) it.confidence >= 0.28f else (it.confidence >= 0.42f && it.strength >= 0.38f)
            }
            val rhythm = candidates.filter { it.instrument == LeadInstrument.RHYTHM_ACC && it.confidence >= 0.34f }

            val chosenFiller = when {
                secMel.isNotEmpty() -> secMel
                drums.isNotEmpty() -> drums
                else -> rhythm
            }
            for (filler in chosenFiller) {
                merged.add(filler.copy(isFiller = true, switchReason = seg.reason))
            }
        }

        merged.sortBy { it.timeMs }
        return DualStreamResult(
            leadMelodyOnsets = leadMelodyOnsets,
            accompanimentOnsets = rawAccompaniment,
            activitySegments = activitySegments,
            mergedOnsets = merged,
        )
    }

    private fun isCloseToExistingMelody(
        timeMs: Long,
        melodyEvents: List<DetectedOnset>,
        toleranceMs: Long,
    ): Boolean {
        for (e in melodyEvents) {
            if (abs(e.timeMs - timeMs) <= toleranceMs) return true
        }
        return false
    }

    private fun fftRadix2(real: FloatArray, imag: FloatArray) {
        val n = real.size
        var j = 0
        for (i in 1 until n) {
            var bit = n shr 1
            while ((j and bit) != 0) {
                j = j xor bit
                bit = bit shr 1
            }
            j = j xor bit
            if (i < j) {
                val tr = real[i]; real[i] = real[j]; real[j] = tr
                val ti = imag[i]; imag[i] = imag[j]; imag[j] = ti
            }
        }
        var len = 2
        while (len <= n) {
            val halfLen = len shr 1
            val step = n / len
            var i = 0
            while (i < n) {
                var tableIdx = 0
                for (k in 0 until halfLen) {
                    val c = cosTable[tableIdx]
                    val s = sinTable[tableIdx]
                    val uR = real[i + k]
                    val uI = imag[i + k]
                    val vR = real[i + k + halfLen] * c - imag[i + k + halfLen] * s
                    val vI = real[i + k + halfLen] * s + imag[i + k + halfLen] * c
                    real[i + k] = uR + vR
                    imag[i + k] = uI + vI
                    real[i + k + halfLen] = uR - vR
                    imag[i + k + halfLen] = uI - vI
                    tableIdx += step
                }
                i += len
            }
            len = len shl 1
        }
    }

    private fun estimateBpmAccurate(
        frames: List<MelodyDetector.SpectralFrame>,
        hopMs: Float,
        isCancelled: () -> Boolean,
    ): Pair<Float, Float> {
        if (frames.size < 40) return 120f to 0f

        val minLag = max(4, ((60_000f / MAX_BPM) / hopMs).toInt())
        val maxLag = min(frames.size / 2, ((60_000f / MIN_BPM) / hopMs).toInt())
        if (maxLag <= minLag + 2) return 120f to 0f

        val lagCount = maxLag - minLag + 1
        val accumScores = FloatArray(lagCount)

        val winLen = min(frames.size, 900)
        val starts = if (frames.size <= winLen + 100) {
            intArrayOf(0)
        } else {
            val maxStart = frames.size - winLen
            intArrayOf(
                (maxStart * 0.15f).toInt(),
                (maxStart * 0.50f).toInt(),
                (maxStart * 0.85f).toInt(),
            )
        }

        val env = FloatArray(winLen)
        for (start in starts) {
            var mean = 0f
            var energy = 0f
            for (i in 0 until winLen) {
                val f = frames[start + i]
                env[i] = f.broadbandFlux
                mean += f.broadbandFlux
                energy += f.rms
            }
            mean /= winLen
            val weight = (energy / winLen).coerceAtLeast(0.01f)
            for (i in 0 until winLen) env[i] = max(0f, env[i] - mean)

            for (lag in minLag..maxLag) {
                if (lag % 8 == 0 && isCancelled()) throw CancellationException("Analisis dibatalkan")
                var sum = 0f
                val cnt = winLen - lag
                if (cnt <= 0) continue
                var i = 0
                while (i < cnt) {
                    sum += env[i] * env[i + lag]
                    i++
                }
                accumScores[lag - minLag] += (sum / cnt) * weight
            }
        }

        var meanScore = 0f
        var bestIdx = 0
        var bestScore = -1f
        for (idx in 0 until lagCount) {
            val lag = minLag + idx
            val bpmAtLag = 60_000f / (lag * hopMs)
            val prior = (1f - 0.10f * abs((bpmAtLag - 122f) / 70f)).coerceAtLeast(0.84f)
            val s = accumScores[idx] * prior
            accumScores[idx] = s
            meanScore += s
            if (s > bestScore) {
                bestScore = s
                bestIdx = idx
            }
        }
        meanScore /= lagCount.coerceAtLeast(1)

        var refinedLag = (minLag + bestIdx).toFloat()
        if (bestIdx in 1 until (lagCount - 1)) {
            val y1 = accumScores[bestIdx - 1]
            val y2 = accumScores[bestIdx]
            val y3 = accumScores[bestIdx + 1]
            val denom = (y1 - 2f * y2 + y3)
            if (abs(denom) > 1e-6f) {
                val delta = (0.5f * (y1 - y3) / denom).coerceIn(-0.5f, 0.5f)
                refinedLag += delta
            }
        }

        var bpm = 60_000f / (refinedLag * hopMs)
        while (bpm < 64f) bpm *= 2f
        while (bpm > 190f) bpm /= 2f
        val roundedBpm = ((bpm * 10f).toInt() / 10f)

        val ratio = if (meanScore > 1e-6f) bestScore / meanScore else 1f
        val confidence = ((ratio - 1.25f) / 1.85f).coerceIn(0f, 1f)
        return roundedBpm to confidence
    }

    private fun buildBeatGrid(
        frames: List<MelodyDetector.SpectralFrame>,
        onsets: List<DetectedOnset>,
        bpm: Float,
        confidence: Float,
        durationMs: Long,
    ): List<Long> {
        val beatMs = (60_000.0 / bpm.coerceIn(MIN_BPM, MAX_BPM))
        val endMs = max(durationMs, frames.lastOrNull()?.timeMs ?: 0L)
        val grid = ArrayList<Long>((endMs / beatMs).toInt() + 6)

        if (onsets.isEmpty()) {
            var t = 0.0
            while (t <= endMs) {
                grid.add(t.toLong())
                t += beatMs
            }
            return grid
        }

        val sampleOnsets = onsets.take(80)
        var bestPhase = sampleOnsets.first().timeMs % beatMs.toLong()
        var bestScore = -1.0
        val phaseSteps = 60
        val window = beatMs * 0.12
        for (s in 0 until phaseSteps) {
            val phase = beatMs * s / phaseSteps.toDouble()
            var score = 0.0
            for (o in sampleOnsets) {
                val dist = ((o.timeMs - phase) % beatMs + beatMs) % beatMs
                val err = min(dist, beatMs - dist)
                if (err < window) {
                    val weight = o.strength * (if (o.source.isMelodic) 1.25 else 0.9)
                    score += weight * (1.0 - err / window)
                }
            }
            if (score > bestScore) {
                bestScore = score
                bestPhase = phase.toLong()
            }
        }

        var onsetCursor = 0
        var t = bestPhase.toDouble()
        val snapLimit = if (confidence >= 0.45f) 28.0 else 42.0
        val lockGain = if (confidence >= 0.45f) 0.35 else 0.55

        while (t <= endMs) {
            while (onsetCursor < onsets.size && onsets[onsetCursor].timeMs < t - snapLimit) {
                onsetCursor++
            }
            var bestOnsetMs: Long? = null
            var bestErr = snapLimit
            var idx = onsetCursor
            while (idx < onsets.size && onsets[idx].timeMs <= t + snapLimit) {
                val err = abs(onsets[idx].timeMs - t)
                if (err < bestErr && onsets[idx].strength >= 0.25f) {
                    bestErr = err
                    bestOnsetMs = onsets[idx].timeMs
                }
                idx++
            }
            val emitted = if (bestOnsetMs != null) {
                val locked = t + (bestOnsetMs - t) * lockGain
                t = locked
                locked.toLong().coerceAtLeast(0L)
            } else {
                t.toLong().coerceAtLeast(0L)
            }
            if (grid.isEmpty() || emitted - grid.last() >= (beatMs * 0.45).toLong()) {
                grid.add(emitted)
            }
            t += beatMs
        }
        return grid
    }

    private fun downsampleWaveform(raw: List<Float>, targetCount: Int): List<Float> {
        if (raw.isEmpty()) return emptyList()
        var globalMax = 0.01f
        for (v in raw) if (v > globalMax) globalMax = v
        if (raw.size <= targetCount) {
            return raw.map { (it / globalMax).coerceIn(0f, 1f) }
        }
        val out = ArrayList<Float>(targetCount)
        val step = raw.size.toFloat() / targetCount
        for (i in 0 until targetCount) {
            val s = (i * step).toInt()
            val e = min(raw.size, ((i + 1) * step).toInt().coerceAtLeast(s + 1))
            var m = 0f
            for (j in s until e) if (raw[j] > m) m = raw[j]
            out.add((m / globalMax).coerceIn(0f, 1f))
        }
        return out
    }
}
