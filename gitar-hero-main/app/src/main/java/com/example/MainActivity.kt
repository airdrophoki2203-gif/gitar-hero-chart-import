package com.example

import android.os.Bundle
import android.view.KeyEvent
import android.view.MotionEvent
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.viewModels
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import com.example.ui.theme.BeatMp3Theme

/**
 * Activity utama landscape fullscreen imersif untuk BEAT MP3 – GUITAR HERO EDITION.
 * Menangani:
 * - Penyembunyian system bars (immersive sticky) + tetap aman di area notch
 * - Penerusan KeyEvent & MotionEvent controller Bluetooth/USB langsung ke InputController
 * - Pemilih file audio MP3/WAV/M4A/OGG bebas izin storage luas (SAF OpenDocument)
 * - Transisi layar mulus dengan manajemen pause/resume otomatis
 */
class MainActivity : ComponentActivity() {

    private val viewModel: BeatMp3ViewModel by viewModels()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        applyImmersiveFullscreen()

        setContent {
            BeatMp3Theme {
                val uiState by viewModel.uiState.collectAsState()
                val connectedController by viewModel.connectedControllerName.collectAsState()

                val audioPickerLauncher = rememberLauncherForActivityResult(
                    contract = ActivityResultContracts.OpenDocument()
                ) { uri ->
                    if (uri != null) viewModel.importAudioUri(uri)
                }
                val chartPickerLauncher = rememberLauncherForActivityResult(
                    contract = ActivityResultContracts.OpenDocument()
                ) { uri ->
                    if (uri != null) viewModel.importChartCsvUri(uri)
                }

                when (uiState.screen) {
                    AppScreen.HOME -> {
                        SongSelectScreen(
                            uiState = uiState,
                            connectedController = connectedController,
                            onSelectTrack = viewModel::selectTrack,
                            onDeleteTrack = viewModel::deleteUserTrack,
                            onSelectDifficulty = viewModel::selectDifficulty,
                            onPickMp3 = {
                                audioPickerLauncher.launch(arrayOf("audio/*"))
                            },
                            onPickChart = {
                                chartPickerLauncher.launch(arrayOf("text/*", "application/vnd.ms-excel", "application/octet-stream"))
                            },
                            onPlay = viewModel::startSelectedGame,
                            onEditChart = viewModel::openEditorForSelected,
                            onOpenDebug = viewModel::openDebugForSelected,
                            onReanalyze = viewModel::reanalyzeSelected,
                            onCancelAnalysis = viewModel::cancelAnalysis,
                            onOpenSettings = viewModel::openSettings,
                        )
                    }

                    AppScreen.GAME -> {
                        GameScreen(
                            uiState = uiState,
                            gameEngine = viewModel.gameEngine,
                            inputController = viewModel.inputController,
                            onTogglePause = viewModel::togglePause,
                            onRestart = viewModel::restartGame,
                            onEditChart = viewModel::openEditorForSelected,
                            onAdjustOffset = viewModel::adjustAudioOffsetBy,
                            onExit = viewModel::exitToHome,
                        )
                    }

                    AppScreen.RESULTS -> {
                        val res = uiState.lastResult
                        if (res != null) {
                            ResultsScreen(
                                result = res,
                                onPlayAgain = viewModel::restartGame,
                                onEditChart = viewModel::openEditorForSelected,
                                onBackHome = viewModel::exitToHome,
                            )
                        } else {
                            viewModel.exitToHome()
                        }
                    }

                    AppScreen.EDITOR -> {
                        val chart = uiState.currentChart
                        val track = viewModel.getSelectedTrack()
                        if (chart != null && track != null) {
                            ChartEditorScreen(
                                chart = chart,
                                trackTitle = track.title,
                                audioEngine = viewModel.audioEngine,
                                onTogglePlay = viewModel::toggleEditorPlayback,
                                onSeek = viewModel::seekEditor,
                                onRegenerate = viewModel::regenerateChartForEditor,
                                onSaveChart = viewModel::saveEditedChart,
                                onBack = viewModel::exitToHome,
                            )
                        } else {
                            viewModel.exitToHome()
                        }
                    }

                    AppScreen.DEBUG -> {
                        val chart = uiState.currentChart
                        val track = viewModel.getSelectedTrack()
                        if (chart != null && track != null) {
                            AudioDebugScreen(
                                trackTitle = track.title,
                                chart = chart,
                                debugData = uiState.currentDebugData,
                                audioEngine = viewModel.audioEngine,
                                onTogglePlay = viewModel::toggleEditorPlayback,
                                onSeek = viewModel::seekEditor,
                                onReanalyze = viewModel::reanalyzeSelected,
                                onBack = viewModel::exitToHome,
                            )
                        } else {
                            viewModel.exitToHome()
                        }
                    }

                    AppScreen.SETTINGS -> {
                        SettingsScreen(
                            uiState = uiState,
                            connectedController = connectedController,
                            inputController = viewModel.inputController,
                            onOffsetChange = viewModel::updateAudioOffset,
                            onSpeedChange = viewModel::updateNoteSpeed,
                            onSfxVolumeChange = viewModel::updateSfxVolume,
                            onBindLaneKey = viewModel::bindLaneKey,
                            onResetKeys = viewModel::resetKeyBindings,
                            onResetScores = viewModel::resetAllScores,
                            onPlayTick = viewModel::playCalibrateTick,
                            onBack = viewModel::exitToHome,
                        )
                    }
                }
            }
        }
    }

    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus)
        if (hasFocus) {
            applyImmersiveFullscreen()
        }
    }

    override fun onPause() {
        super.onPause()
        if (viewModel.uiState.value.screen == AppScreen.GAME && !viewModel.gameEngine.isPaused) {
            viewModel.togglePause()
        }
    }

    override fun dispatchKeyEvent(event: KeyEvent): Boolean {
        val handled = when (event.action) {
            KeyEvent.ACTION_DOWN -> viewModel.inputController.handleKeyDown(event)
            KeyEvent.ACTION_UP -> viewModel.inputController.handleKeyUp(event)
            else -> false
        }
        return if (handled) true else super.dispatchKeyEvent(event)
    }

    override fun onGenericMotionEvent(event: MotionEvent): Boolean {
        return if (viewModel.inputController.handleGenericMotionEvent(event)) {
            true
        } else {
            super.onGenericMotionEvent(event)
        }
    }

    private fun applyImmersiveFullscreen() {
        val controller = WindowCompat.getInsetsController(window, window.decorView)
        controller.systemBarsBehavior =
            WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
        controller.hide(WindowInsetsCompat.Type.systemBars())
    }
}
