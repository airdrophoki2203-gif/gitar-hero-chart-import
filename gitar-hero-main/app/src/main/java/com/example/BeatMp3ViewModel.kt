package com.example

import android.app.Application
import android.content.Intent
import android.media.MediaMetadataRetriever
import android.net.Uri
import android.provider.OpenableColumns
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.util.UUID
import java.util.concurrent.atomic.AtomicBoolean

enum class AppScreen {
    HOME,
    GAME,
    RESULTS,
    EDITOR,
    DEBUG,
    SETTINGS,
}

data class AnalysisUiState(
    val isAnalyzing: Boolean = false,
    val targetTrackId: String? = null,
    val targetTitle: String = "",
    val progress: Float = 0f,
    val stageText: String = "",
)

data class UiState(
    val screen: AppScreen = AppScreen.HOME,
    val tracks: List<TrackInfo> = emptyList(),
    val trackStatuses: Map<String, TrackCacheStatus> = emptyMap(),
    val selectedTrackId: String? = null,
    val selectedDifficulty: Difficulty = Difficulty.NORMAL,
    val currentChart: NoteChart? = null,
    val currentDebugData: AudioDebugData? = null,
    val currentRecord: ScoreRecord = ScoreRecord(),
    val analysis: AnalysisUiState = AnalysisUiState(),
    val isPaused: Boolean = false,
    val lastResult: SessionResult? = null,
    val audioOffsetMs: Int = 0,
    val noteSpeed: Float = 1.15f,
    val sfxVolume: Float = 0.55f,
    val laneKeyCodes: IntArray = SettingsManager.DEFAULT_KEY_CODES.clone(),
    val statusMessage: String? = null,
)

class BeatMp3ViewModel(application: Application) : AndroidViewModel(application) {

    val settingsManager = SettingsManager(application)
    val scoreManager = ScoreManager(application)
    val audioEngine = AudioEngine(application)
    val gameEngine = GameEngine(audioEngine, settingsManager)
    val inputController = InputController(application, settingsManager)

    private val beatAnalyzer = BeatAnalyzer()
    private val noteGenerator = NoteGenerator()
    private val memoryAnalysisCache = HashMap<String, AnalysisResult>()
    private val memoryDebugCache = HashMap<String, AudioDebugData>()
    private val cancelFlag = AtomicBoolean(false)

    private val _uiState = MutableStateFlow(
        UiState(
            selectedDifficulty = settingsManager.selectedDifficulty,
            audioOffsetMs = settingsManager.audioOffsetMs,
            noteSpeed = settingsManager.noteSpeed,
            sfxVolume = settingsManager.sfxVolume,
            laneKeyCodes = settingsManager.getAllLaneKeyCodes(),
        )
    )
    val uiState: StateFlow<UiState> = _uiState.asStateFlow()

    val connectedControllerName: StateFlow<String?> = inputController.connectedControllerName

    private var activeAnalysisJob: Job? = null

    init {
        inputController.onLaneDown = { lane -> gameEngine.onLaneDown(lane) }
        inputController.onLaneUp = { lane -> gameEngine.onLaneUp(lane) }
        inputController.onPausePressed = {
            if (_uiState.value.screen == AppScreen.GAME) {
                togglePause()
            }
        }
        loadInitialTracks()
    }

    private fun loadInitialTracks() {
        viewModelScope.launch(Dispatchers.IO) {
            val app = getApplication<Application>()
            val builtIn = BuiltInTrackGenerator.ensureBuiltInTracks(app)
            val userTracks = ChartStorage.loadUserTracks(app)
            val allTracks = userTracks + builtIn
            val diff = _uiState.value.selectedDifficulty
            val statuses = buildStatusMap(app, allTracks, diff)
            val preferredId = settingsManager.lastTrackId
                ?.takeIf { id -> allTracks.any { it.id == id } }
                ?: builtIn.firstOrNull()?.id

            withContext(Dispatchers.Main) {
                _uiState.value = _uiState.value.copy(
                    tracks = allTracks,
                    trackStatuses = statuses,
                    selectedTrackId = preferredId,
                )
                refreshSelectedTrackMeta()
            }
        }
    }

    private fun buildStatusMap(
        app: Application,
        tracks: List<TrackInfo>,
        difficulty: Difficulty,
    ): Map<String, TrackCacheStatus> {
        val analyzingId = _uiState.value.analysis.takeIf { it.isAnalyzing }?.targetTrackId
        val map = HashMap<String, TrackCacheStatus>(tracks.size)
        for (t in tracks) {
            map[t.id] = if (t.id == analyzingId) {
                TrackCacheStatus.ANALYZING
            } else {
                ChartStorage.getTrackCacheStatus(app, t, difficulty)
            }
        }
        return map
    }

    fun getSelectedTrack(): TrackInfo? {
        val state = _uiState.value
        return state.tracks.firstOrNull { it.id == state.selectedTrackId }
            ?: state.tracks.firstOrNull()
    }

    fun selectTrack(trackId: String) {
        if (_uiState.value.selectedTrackId == trackId) return
        settingsManager.lastTrackId = trackId
        _uiState.value = _uiState.value.copy(selectedTrackId = trackId, statusMessage = null)
        refreshSelectedTrackMeta()
    }

    fun selectDifficulty(difficulty: Difficulty) {
        settingsManager.selectedDifficulty = difficulty
        val app = getApplication<Application>()
        _uiState.value = _uiState.value.copy(
            selectedDifficulty = difficulty,
            trackStatuses = buildStatusMap(app, _uiState.value.tracks, difficulty),
        )
        refreshSelectedTrackMeta()
    }

    private fun refreshSelectedTrackMeta() {
        val track = getSelectedTrack() ?: return
        val diff = _uiState.value.selectedDifficulty
        val app = getApplication<Application>()
        val record = scoreManager.getRecord(track.id, diff)
        var chart = ChartStorage.loadChart(app, track.stableCacheKey, diff)

        // Jika chart untuk difficulty ini belum dibuat, tetapi hasil analisis mentah sudah ada di cache,
        // bangun chart secara instan (< 20ms) tanpa perlu decode/analisis MP3 ulang!
        if (chart == null) {
            val cachedAnalysis = memoryAnalysisCache[track.stableCacheKey]
                ?: ChartStorage.loadAnalysis(app, track.stableCacheKey)?.also {
                    memoryAnalysisCache[track.stableCacheKey] = it
                }
            if (cachedAnalysis != null) {
                chart = noteGenerator.generateChart(
                    trackId = track.id,
                    difficulty = diff,
                    analysis = cachedAnalysis,
                    cacheKey = track.stableCacheKey,
                )
                ChartStorage.saveChart(app, track.stableCacheKey, chart)
            }
        }

        val updatedStatuses = _uiState.value.trackStatuses.toMutableMap()
        updatedStatuses[track.id] = when {
            _uiState.value.analysis.isAnalyzing && _uiState.value.analysis.targetTrackId == track.id ->
                TrackCacheStatus.ANALYZING
            chart != null && chart.isCustomEdited -> TrackCacheStatus.READY_CUSTOM
            chart != null -> TrackCacheStatus.READY_CACHED
            else -> TrackCacheStatus.NOT_ANALYZED
        }

        _uiState.value = _uiState.value.copy(
            currentRecord = record,
            currentChart = chart,
            trackStatuses = updatedStatuses,
        )
    }

    /** Impor chart CSV hasil transkripsi eksternal untuk lagu yang sedang dipilih. */
    fun importChartCsvUri(uri: Uri) {
        val app = getApplication<Application>()
        viewModelScope.launch(Dispatchers.IO) {
            try {
                val track = getSelectedTrack() ?: throw IllegalStateException("Pilih lagu MP3 terlebih dahulu.")
                val csv = app.contentResolver.openInputStream(uri)?.bufferedReader()?.use { it.readText() }
                    ?: throw IllegalStateException("File chart tidak bisa dibaca.")
                val rows = csv.lineSequence().filter { it.isNotBlank() }.toList()
                if (rows.size < 2) throw IllegalStateException("CSV chart kosong.")
                val header = rows.first().split(',').map { it.trim().lowercase() }
                fun col(vararg names: String): Int = header.indexOfFirst { it in names }
                val timeCol = col("start_s", "time_s", "time")
                val endCol = col("end_s", "end")
                val laneCol = col("lane")
                val pitchCol = col("midi_pitch", "midi", "pitch")
                val confCol = col("confidence", "conf")
                val sourceCol = col("source", "instrument")
                if (timeCol < 0 || laneCol < 0) throw IllegalStateException("Kolom wajib CSV: start_s dan lane.")
                val parsed = rows.drop(1).mapIndexedNotNull { index, line ->
                    val c = line.split(',').map { it.trim() }
                    try {
                        val seconds = c[timeCol].toDouble()
                        val rawLane = c[laneCol].toInt()
                        val lane = if (rawLane in 1..5) rawLane - 1 else rawLane
                        if (seconds < 0.0 || lane !in 0..4) return@mapIndexedNotNull null
                        val endSeconds = if (endCol >= 0) c.getOrNull(endCol)?.toDoubleOrNull() ?: seconds else seconds
                        val midi = if (pitchCol >= 0) c.getOrNull(pitchCol)?.toDoubleOrNull() ?: 60.0 else 60.0
                        val conf = if (confCol >= 0) c.getOrNull(confCol)?.toFloatOrNull() ?: 0.5f else 0.5f
                        val src = if (sourceCol >= 0) c.getOrNull(sourceCol)?.lowercase() ?: "" else ""
                        val instrument = when (src) {
                            "guitar", "guitar_lead" -> LeadInstrument.GUITAR_LEAD
                            "piano", "piano_keys", "keyboard" -> LeadInstrument.PIANO_KEYS
                            "other", "synth", "synth_lead" -> LeadInstrument.SYNTH_LEAD
                            "trumpet", "brass" -> LeadInstrument.TRUMPET_BRASS
                            "sax", "saxophone" -> LeadInstrument.SAXOPHONE
                            "violin", "strings" -> LeadInstrument.VIOLIN_STRINGS
                            "flute" -> LeadInstrument.FLUTE_WOODWIND
                            else -> LeadInstrument.NONE
                        }
                        Note(
                            id = index.toLong(), timeMs = (seconds * 1000.0).toLong(), lane = lane,
                            durationMs = ((endSeconds - seconds).coerceAtLeast(0.0) * 1000.0).toLong(),
                            energy = conf.coerceIn(0f, 1f), source = NoteSource.MELODY,
                            pitchHz = (440.0 * Math.pow(2.0, (midi - 69.0) / 12.0)).toFloat(),
                            confidence = conf.coerceIn(0f, 1f), instrument = instrument,
                            activityState = MelodyActivityState.MELODY_ACTIVE,
                        )
                    } catch (_: Exception) { null }
                }.sortedBy { it.timeMs }
                if (parsed.isEmpty()) throw IllegalStateException("Tidak ada note valid di CSV.")
                val duration = maxOf(track.durationMs, parsed.maxOf { it.timeMs + it.durationMs })
                val chart = NoteChart(
                    trackId = track.id, difficulty = _uiState.value.selectedDifficulty,
                    bpm = track.bpm, durationMs = duration, notes = parsed,
                    isCustomEdited = true, cacheKey = track.stableCacheKey,
                    bpmConfidence = 1f,
                )
                ChartStorage.saveChart(app, track.stableCacheKey, chart)
                withContext(Dispatchers.Main) {
                    val statuses = _uiState.value.trackStatuses.toMutableMap()
                    statuses[track.id] = TrackCacheStatus.READY_CUSTOM
                    _uiState.value = _uiState.value.copy(
                        currentChart = chart, trackStatuses = statuses,
                        statusMessage = "Chart berhasil diimpor: ${parsed.size} note untuk ${track.title}.",
                    )
                }
            } catch (e: Exception) {
                withContext(Dispatchers.Main) {
                    _uiState.value = _uiState.value.copy(statusMessage = "Impor chart gagal: ${e.message ?: "format CSV tidak valid"}")
                }
            }
        }
    }

    /**
     * Impor file audio MP3/WAV/M4A/OGG via SAF OpenDocument.
     * Menggunakan hash konten file stabil agar file yang sama langsung mengenali cache.
     */
    fun importAudioUri(uri: Uri) {
        val app = getApplication<Application>()
        viewModelScope.launch(Dispatchers.IO) {
            try {
                try {
                    app.contentResolver.takePersistableUriPermission(
                        uri, Intent.FLAG_GRANT_READ_URI_PERMISSION
                    )
                } catch (_: Exception) {
                }

                val displayName = queryDisplayName(uri) ?: "Lagu MP3 Kustom"
                val title = displayName.substringBeforeLast('.').ifBlank { displayName }
                var artist = "Lagu Lokal"
                var durationMs = 0L

                try {
                    val retriever = MediaMetadataRetriever()
                    retriever.setDataSource(app, uri)
                    retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_ARTIST)
                        ?.takeIf { it.isNotBlank() }?.let { artist = it }
                    retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)
                        ?.toLongOrNull()?.let { durationMs = it }
                    retriever.release()
                } catch (_: Exception) {
                }

                // Salin ke penyimpanan internal sementara untuk menghitung sidik jari stabil
                val importDir = File(app.filesDir, "imported").apply { if (!exists()) mkdirs() }
                val ext = displayName.substringAfterLast('.', "mp3").lowercase().take(5)
                val tempFile = File(importDir, "tmp_${UUID.randomUUID().toString().take(8)}.$ext")
                app.contentResolver.openInputStream(uri)?.use { input ->
                    tempFile.outputStream().use { output ->
                        input.copyTo(output, bufferSize = 32768)
                    }
                } ?: throw IllegalStateException("File audio tidak bisa dibaca.")

                if (tempFile.length() < 1024L) {
                    tempFile.delete()
                    throw IllegalStateException("File audio kosong atau rusak.")
                }

                val contentHash = ChartStorage.computeStableFileHash(tempFile)
                val existing = _uiState.value.tracks.firstOrNull { it.contentHash == contentHash }
                if (existing != null) {
                    tempFile.delete()
                    settingsManager.lastTrackId = existing.id
                    withContext(Dispatchers.Main) {
                        _uiState.value = _uiState.value.copy(
                            selectedTrackId = existing.id,
                            statusMessage = "Cache ditemukan: ${existing.title} langsung siap dimainkan!",
                        )
                        refreshSelectedTrackMeta()
                    }
                    return@launch
                }

                val stableFile = File(importDir, "mp3_$contentHash.$ext")
                if (stableFile.exists()) {
                    tempFile.delete()
                } else {
                    tempFile.renameTo(stableFile)
                }

                val trackId = "mp3_$contentHash"
                val newTrack = TrackInfo(
                    id = trackId,
                    title = title,
                    artist = artist,
                    filePath = stableFile.absolutePath,
                    contentHash = contentHash,
                    fileSizeBytes = stableFile.length(),
                    isBuiltIn = false,
                    durationMs = durationMs,
                    bpm = 120f,
                    accentColorIndex = _uiState.value.tracks.size % 5,
                )

                val updated = listOf(newTrack) + _uiState.value.tracks
                ChartStorage.saveUserTracks(app, updated)
                settingsManager.lastTrackId = trackId

                val hasCache = ChartStorage.hasValidAnalysis(app, contentHash)
                val diff = _uiState.value.selectedDifficulty
                val cachedStatus = ChartStorage.getTrackCacheStatus(app, newTrack, diff)

                withContext(Dispatchers.Main) {
                    val statuses = _uiState.value.trackStatuses.toMutableMap()
                    statuses[trackId] = cachedStatus
                    _uiState.value = _uiState.value.copy(
                        tracks = updated,
                        trackStatuses = statuses,
                        selectedTrackId = trackId,
                        statusMessage = if (hasCache) {
                            "Cache valid ditemukan untuk $title!"
                        } else {
                            "Lagu ditambahkan: $title — menganalisis beat..."
                        },
                    )
                    refreshSelectedTrackMeta()
                }

                if (!hasCache) {
                    analyzeAndMaybeOpen(newTrack, diff, forceReanalyze = false, openScreen = null)
                }
            } catch (e: Exception) {
                withContext(Dispatchers.Main) {
                    _uiState.value = _uiState.value.copy(
                        statusMessage = e.message ?: app.getString(R.string.error_load_audio)
                    )
                }
            }
        }
    }

    fun deleteUserTrack(trackId: String) {
        val track = _uiState.value.tracks.firstOrNull { it.id == trackId } ?: return
        if (track.isBuiltIn) return
        if (_uiState.value.analysis.isAnalyzing && _uiState.value.analysis.targetTrackId == trackId) {
            cancelAnalysis()
        }
        val app = getApplication<Application>()
        track.filePath?.let { File(it).delete() }
        ChartStorage.deleteForTrack(app, track.stableCacheKey)
        memoryAnalysisCache.remove(track.stableCacheKey)
        memoryDebugCache.remove(track.stableCacheKey)
        val updated = _uiState.value.tracks.filterNot { it.id == trackId }
        ChartStorage.saveUserTracks(app, updated)
        val nextSelected = updated.firstOrNull()?.id
        _uiState.value = _uiState.value.copy(
            tracks = updated,
            selectedTrackId = nextSelected,
            trackStatuses = buildStatusMap(app, updated, _uiState.value.selectedDifficulty),
        )
        refreshSelectedTrackMeta()
    }

    fun startSelectedGame() {
        val track = getSelectedTrack() ?: return
        val diff = _uiState.value.selectedDifficulty
        val app = getApplication<Application>()
        val saved = ChartStorage.loadChart(app, track.stableCacheKey, diff)
        if (saved != null && saved.notes.isNotEmpty()) {
            launchGame(track, saved)
            return
        }
        val cachedAnalysis = memoryAnalysisCache[track.stableCacheKey]
            ?: ChartStorage.loadAnalysis(app, track.stableCacheKey)
        if (cachedAnalysis != null) {
            memoryAnalysisCache[track.stableCacheKey] = cachedAnalysis
            val chart = noteGenerator.generateChart(track.id, diff, cachedAnalysis, track.stableCacheKey)
            ChartStorage.saveChart(app, track.stableCacheKey, chart)
            launchGame(track, chart)
            return
        }
        analyzeAndMaybeOpen(track, diff, forceReanalyze = false, openScreen = AppScreen.GAME)
    }

    fun openEditorForSelected() {
        val track = getSelectedTrack() ?: return
        val diff = _uiState.value.selectedDifficulty
        val saved = ChartStorage.loadChart(getApplication(), track.stableCacheKey, diff)
        if (saved != null && saved.notes.isNotEmpty()) {
            audioEngine.stopAndRelease()
            _uiState.value = _uiState.value.copy(currentChart = saved, screen = AppScreen.EDITOR)
            prepareEditorAudio(track)
        } else {
            analyzeAndMaybeOpen(track, diff, forceReanalyze = false, openScreen = AppScreen.EDITOR)
        }
    }

    fun openDebugForSelected() {
        val track = getSelectedTrack() ?: return
        val diff = _uiState.value.selectedDifficulty
        val app = getApplication<Application>()
        val key = track.stableCacheKey
        val savedChart = ChartStorage.loadChart(app, key, diff)
        val cachedAnalysis = memoryAnalysisCache[key] ?: ChartStorage.loadAnalysis(app, key)
        val cachedDebug = memoryDebugCache[key] ?: ChartStorage.loadDebugData(app, key, cachedAnalysis)
        if (savedChart != null && savedChart.notes.isNotEmpty() && cachedDebug != null) {
            memoryDebugCache[key] = cachedDebug
            audioEngine.stopAndRelease()
            _uiState.value = _uiState.value.copy(
                currentChart = savedChart,
                currentDebugData = cachedDebug,
                screen = AppScreen.DEBUG,
            )
            prepareEditorAudio(track)
        } else {
            analyzeAndMaybeOpen(track, diff, forceReanalyze = (cachedDebug == null), openScreen = AppScreen.DEBUG)
        }
    }

    fun reanalyzeSelected() {
        val track = getSelectedTrack() ?: return
        val diff = _uiState.value.selectedDifficulty
        memoryAnalysisCache.remove(track.stableCacheKey)
        memoryDebugCache.remove(track.stableCacheKey)
        analyzeAndMaybeOpen(track, diff, forceReanalyze = true, openScreen = null)
    }

    fun cancelAnalysis() {
        cancelFlag.set(true)
        activeAnalysisJob?.cancel()
        activeAnalysisJob = null
        val app = getApplication<Application>()
        val statuses = buildStatusMap(app, _uiState.value.tracks, _uiState.value.selectedDifficulty)
        _uiState.value = _uiState.value.copy(
            analysis = AnalysisUiState(isAnalyzing = false),
            trackStatuses = statuses,
            statusMessage = "Analisis dibatalkan.",
        )
    }

    fun regenerateChartForEditor(): NoteChart? {
        val track = getSelectedTrack() ?: return null
        val diff = _uiState.value.selectedDifficulty
        val app = getApplication<Application>()
        val cachedAnalysis = memoryAnalysisCache[track.stableCacheKey]
            ?: ChartStorage.loadAnalysis(app, track.stableCacheKey)
        if (cachedAnalysis != null) {
            memoryAnalysisCache[track.stableCacheKey] = cachedAnalysis
            val fresh = noteGenerator.generateChart(track.id, diff, cachedAnalysis, track.stableCacheKey)
            ChartStorage.saveChart(app, track.stableCacheKey, fresh)
            _uiState.value = _uiState.value.copy(currentChart = fresh)
            return fresh
        }
        analyzeAndMaybeOpen(track, diff, forceReanalyze = true, openScreen = AppScreen.EDITOR)
        return null
    }

    private fun analyzeAndMaybeOpen(
        track: TrackInfo,
        difficulty: Difficulty,
        forceReanalyze: Boolean,
        openScreen: AppScreen?,
    ) {
        if (activeAnalysisJob?.isActive == true) return
        val app = getApplication<Application>()
        cancelFlag.set(false)

        val analyzingStatuses = _uiState.value.trackStatuses.toMutableMap()
        analyzingStatuses[track.id] = TrackCacheStatus.ANALYZING
        _uiState.value = _uiState.value.copy(
            trackStatuses = analyzingStatuses,
            analysis = AnalysisUiState(
                isAnalyzing = true,
                targetTrackId = track.id,
                targetTitle = track.title,
                progress = 0.03f,
                stageText = "Menyiapkan analisis cepat...",
            ),
            statusMessage = null,
        )

        activeAnalysisJob = viewModelScope.launch(Dispatchers.Default) {
            try {
                val key = track.stableCacheKey
                var debugData: AudioDebugData? = if (!forceReanalyze) {
                    memoryDebugCache[key] ?: ChartStorage.loadDebugData(app, key, null)
                } else null

                val analysis = if (!forceReanalyze) {
                    memoryAnalysisCache[key] ?: ChartStorage.loadAnalysis(app, key)
                } else {
                    null
                } ?: beatAnalyzer.analyzeTrackWithDebug(
                    context = app,
                    track = track,
                    isCancelled = { cancelFlag.get() },
                    onProgress = { progress, stage ->
                        if (!cancelFlag.get()) {
                            _uiState.value = _uiState.value.copy(
                                analysis = _uiState.value.analysis.copy(
                                    isAnalyzing = true,
                                    progress = progress.coerceIn(0f, 1f),
                                    stageText = stage,
                                )
                            )
                        }
                    },
                ).let { (fresh, freshDebug) ->
                    memoryAnalysisCache[key] = fresh
                    memoryDebugCache[key] = freshDebug
                    ChartStorage.saveAnalysis(app, key, fresh)
                    debugData = freshDebug
                    fresh
                }

                if (cancelFlag.get()) throw CancellationException("Analisis dibatalkan")

                val updatedTracks = _uiState.value.tracks.map { t ->
                    if (t.id == track.id) {
                        t.copy(bpm = analysis.bpm, durationMs = analysis.durationMs)
                    } else t
                }
                if (!track.isBuiltIn) ChartStorage.saveUserTracks(app, updatedTracks)
                val freshTrack = updatedTracks.firstOrNull { it.id == track.id } ?: track

                val chart = noteGenerator.generateChart(track.id, difficulty, analysis, key)
                ChartStorage.saveChart(app, key, chart)

                val validation = noteGenerator.lastValidationReport ?: ChartValidator.validate(chart, analysis)
                val finalDebug = (debugData ?: ChartStorage.loadDebugData(app, key, analysis))
                    ?.copy(
                        onsets = analysis.onsets,
                        waveformPeaks = analysis.waveformPeaks,
                        validation = validation,
                        activitySegments = analysis.activitySegments,
                        leadMelodyOnsets = analysis.leadMelodyOnsets,
                        accompanimentOnsets = analysis.accompanimentOnsets,
                    )
                if (finalDebug != null) {
                    memoryDebugCache[key] = finalDebug
                    ChartStorage.saveDebugData(app, key, finalDebug)
                }

                val melodyCount = chart.notes.count { it.source.isMelodic }
                val drumCount = chart.notes.count { it.source == NoteSource.DRUM }

                withContext(Dispatchers.Main) {
                    val statuses = _uiState.value.trackStatuses.toMutableMap()
                    statuses[track.id] = TrackCacheStatus.READY_CACHED
                    _uiState.value = _uiState.value.copy(
                        tracks = updatedTracks,
                        trackStatuses = statuses,
                        currentChart = if (_uiState.value.selectedTrackId == track.id) chart else _uiState.value.currentChart,
                        currentDebugData = if (_uiState.value.selectedTrackId == track.id) finalDebug else _uiState.value.currentDebugData,
                        currentRecord = scoreManager.getRecord(track.id, difficulty),
                        analysis = AnalysisUiState(isAnalyzing = false),
                        statusMessage = if (openScreen == null) {
                            "Siap! ${analysis.bpm.toInt()} BPM • ${chart.notes.size} note ($melodyCount melodi, $drumCount drum) • Valid ${validation.alignedPercent.toInt()}%"
                        } else null,
                    )
                    when (openScreen) {
                        AppScreen.GAME -> launchGame(freshTrack, chart)
                        AppScreen.EDITOR -> {
                            _uiState.value = _uiState.value.copy(screen = AppScreen.EDITOR)
                            prepareEditorAudio(freshTrack)
                        }
                        AppScreen.DEBUG -> {
                            _uiState.value = _uiState.value.copy(screen = AppScreen.DEBUG)
                            prepareEditorAudio(freshTrack)
                        }
                        else -> Unit
                    }
                }
            } catch (_: CancellationException) {
                withContext(Dispatchers.Main) {
                    val statuses = buildStatusMap(app, _uiState.value.tracks, _uiState.value.selectedDifficulty)
                    _uiState.value = _uiState.value.copy(
                        trackStatuses = statuses,
                        analysis = AnalysisUiState(isAnalyzing = false),
                        statusMessage = "Analisis dibatalkan.",
                    )
                }
            } catch (e: Exception) {
                withContext(Dispatchers.Main) {
                    val statuses = buildStatusMap(app, _uiState.value.tracks, _uiState.value.selectedDifficulty)
                    _uiState.value = _uiState.value.copy(
                        trackStatuses = statuses,
                        analysis = AnalysisUiState(isAnalyzing = false),
                        statusMessage = e.message ?: app.getString(R.string.error_load_audio),
                    )
                }
            }
        }
    }

    private fun launchGame(track: TrackInfo, chart: NoteChart) {
        inputController.clearAllPressed()
        gameEngine.loadChart(chart)
        _uiState.value = _uiState.value.copy(
            currentChart = chart,
            isPaused = false,
            screen = AppScreen.GAME,
            statusMessage = null,
        )
        audioEngine.prepare(
            track = track,
            onPrepared = { durationMs ->
                if (_uiState.value.screen == AppScreen.GAME && durationMs > 0L) {
                    gameEngine.start()
                }
            },
            onError = { msg ->
                _uiState.value = _uiState.value.copy(
                    screen = AppScreen.HOME,
                    statusMessage = msg,
                )
            },
            onCompleted = { finishCurrentSong() },
        )
    }

    fun togglePause() {
        if (_uiState.value.screen != AppScreen.GAME) return
        if (gameEngine.isPaused) {
            gameEngine.resume()
            _uiState.value = _uiState.value.copy(isPaused = false)
        } else {
            gameEngine.pause()
            _uiState.value = _uiState.value.copy(isPaused = true)
        }
    }

    fun restartGame() {
        val track = getSelectedTrack() ?: return
        val chart = _uiState.value.currentChart ?: return
        launchGame(track, chart)
    }

    fun exitToHome() {
        gameEngine.stop()
        audioEngine.stopAndRelease()
        inputController.clearAllPressed()
        _uiState.value = _uiState.value.copy(isPaused = false, screen = AppScreen.HOME)
        refreshSelectedTrackMeta()
    }

    fun finishCurrentSong() {
        if (gameEngine.isFinished) return
        gameEngine.markFinished()
        inputController.clearAllPressed()
        val track = getSelectedTrack() ?: return
        val chart = _uiState.value.currentChart ?: return
        val result = scoreManager.recordSession(
            trackId = track.id,
            trackTitle = track.title,
            difficulty = chart.difficulty,
            score = gameEngine.score,
            accuracy = gameEngine.getAccuracyPercent(),
            maxCombo = gameEngine.maxCombo,
            perfectCount = gameEngine.perfectCount,
            greatCount = gameEngine.greatCount,
            goodCount = gameEngine.goodCount,
            missCount = gameEngine.missCount,
        )
        _uiState.value = _uiState.value.copy(
            lastResult = result,
            currentRecord = scoreManager.getRecord(track.id, chart.difficulty),
            isPaused = false,
            screen = AppScreen.RESULTS,
        )
    }

    private fun prepareEditorAudio(track: TrackInfo) {
        audioEngine.prepare(
            track = track,
            onPrepared = {},
            onError = { msg -> _uiState.value = _uiState.value.copy(statusMessage = msg) },
            onCompleted = {},
        )
    }

    fun toggleEditorPlayback(): Boolean {
        return if (audioEngine.isPlaying()) {
            audioEngine.pause()
            false
        } else {
            audioEngine.play()
            true
        }
    }

    fun seekEditor(positionMs: Long) = audioEngine.seekTo(positionMs)

    fun saveEditedChart(updatedChart: NoteChart) {
        val track = getSelectedTrack()
        val cacheKey = track?.stableCacheKey ?: updatedChart.cacheKey
        val saved = updatedChart.copy(isCustomEdited = true, cacheKey = cacheKey)
        ChartStorage.saveChart(getApplication(), cacheKey, saved)
        val statuses = _uiState.value.trackStatuses.toMutableMap()
        if (track != null) statuses[track.id] = TrackCacheStatus.READY_CUSTOM
        _uiState.value = _uiState.value.copy(
            currentChart = saved,
            trackStatuses = statuses,
            statusMessage = "Chart kustom disimpan (${saved.notes.size} note)",
        )
    }

    fun openSettings() {
        _uiState.value = _uiState.value.copy(screen = AppScreen.SETTINGS)
    }

    fun updateAudioOffset(offsetMs: Int) {
        settingsManager.audioOffsetMs = offsetMs
        _uiState.value = _uiState.value.copy(audioOffsetMs = settingsManager.audioOffsetMs)
    }

    fun adjustAudioOffsetBy(deltaMs: Int) {
        updateAudioOffset(settingsManager.audioOffsetMs + deltaMs)
    }

    fun updateNoteSpeed(speed: Float) {
        settingsManager.noteSpeed = speed
        _uiState.value = _uiState.value.copy(noteSpeed = settingsManager.noteSpeed)
    }

    fun updateSfxVolume(volume: Float) {
        // Suara efek note-hit dinonaktifkan permanen agar hanya audio MP3 asli yang terdengar
        settingsManager.sfxVolume = 0f
        _uiState.value = _uiState.value.copy(sfxVolume = 0f)
    }

    fun bindLaneKey(lane: Int, keyCode: Int) {
        settingsManager.setLaneKeyCode(lane, keyCode)
        inputController.rebuildKeyMap()
        _uiState.value = _uiState.value.copy(laneKeyCodes = settingsManager.getAllLaneKeyCodes())
    }

    fun resetKeyBindings() {
        settingsManager.resetKeyBindings()
        inputController.rebuildKeyMap()
        _uiState.value = _uiState.value.copy(laneKeyCodes = settingsManager.getAllLaneKeyCodes())
    }

    fun resetAllScores() {
        scoreManager.clearAll()
        refreshSelectedTrackMeta()
        _uiState.value = _uiState.value.copy(statusMessage = "Semua skor tinggi telah direset.")
    }

    fun playCalibrateTick() = audioEngine.playCalibrateTick()

    override fun onCleared() {
        super.onCleared()
        cancelFlag.set(true)
        activeAnalysisJob?.cancel()
        inputController.release()
        audioEngine.releaseAll()
    }

    private fun queryDisplayName(uri: Uri): String? {
        return try {
            getApplication<Application>().contentResolver.query(
                uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null
            )?.use { cursor ->
                if (cursor.moveToFirst()) cursor.getString(0) else null
            }
        } catch (_: Exception) {
            null
        }
    }
}
