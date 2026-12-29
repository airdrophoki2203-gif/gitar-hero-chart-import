package com.example

import androidx.activity.compose.BackHandler
import androidx.compose.animation.animateColorAsState
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.DeleteSweep
import androidx.compose.material.icons.rounded.Gamepad
import androidx.compose.material.icons.rounded.GraphicEq
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.ui.theme.LaneColors
import com.example.ui.theme.NeonCyan
import com.example.ui.theme.NeonGold
import com.example.ui.theme.NeonMagenta
import com.example.ui.theme.StageAbyss
import com.example.ui.theme.StageBorder
import com.example.ui.theme.StageObsidian
import com.example.ui.theme.StageSurface
import com.example.ui.theme.StageSurfaceHigh
import com.example.ui.theme.TextPrimary
import com.example.ui.theme.TextSecondary
import kotlinx.coroutines.delay

@Composable
fun SettingsScreen(
    uiState: UiState,
    connectedController: String?,
    inputController: InputController,
    onOffsetChange: (Int) -> Unit,
    onSpeedChange: (Float) -> Unit,
    onSfxVolumeChange: (Float) -> Unit,
    onBindLaneKey: (Int, Int) -> Unit,
    onResetKeys: () -> Unit,
    onResetScores: () -> Unit,
    onPlayTick: () -> Unit,
    onBack: () -> Unit,
) {
    BackHandler { onBack() }

    var listeningLane by remember { mutableIntStateOf(-1) }
    var calibrating by remember { mutableStateOf(false) }
    var pulseOn by remember { mutableStateOf(false) }

    // Tangkap tombol Bluetooth/USB secara langsung saat user memilih jalur untuk di-bind
    DisposableEffect(listeningLane) {
        if (listeningLane >= 0) {
            inputController.onKeyCaptureListener = { keyCode ->
                onBindLaneKey(listeningLane, keyCode)
                listeningLane = -1
                true
            }
        } else {
            inputController.onKeyCaptureListener = null
        }
        onDispose { inputController.onKeyCaptureListener = null }
    }

    // Kalibrator sinkronisasi audio (beep setiap 500ms = 120 BPM)
    LaunchedEffect(calibrating) {
        while (calibrating) {
            pulseOn = true
            onPlayTick()
            delay(110L)
            pulseOn = false
            delay(390L)
        }
        pulseOn = false
    }

    val pulseColor by animateColorAsState(
        targetValue = if (pulseOn) NeonCyan else StageSurfaceHigh,
        label = "syncPulse",
    )

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(StageObsidian)
            .windowInsetsPadding(WindowInsets.safeDrawing)
            .padding(horizontal = 16.dp, vertical = 10.dp),
    ) {
        // Header
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                IconButton(
                    onClick = {
                        calibrating = false
                        listeningLane = -1
                        onBack()
                    },
                    modifier = Modifier.testTag("settings_back_button"),
                ) {
                    Icon(Icons.AutoMirrored.Rounded.ArrowBack, stringResource(R.string.action_back), tint = TextPrimary)
                }
                Text(
                    text = stringResource(R.string.action_settings).uppercase(),
                    style = MaterialTheme.typography.headlineMedium,
                    color = NeonCyan,
                )
            }
            OutlinedButton(
                onClick = onResetScores,
                shape = RoundedCornerShape(10.dp),
                border = BorderStroke(1.dp, LaneColors[1].copy(alpha = 0.65f)),
                modifier = Modifier.height(48.dp),
            ) {
                Icon(Icons.Rounded.DeleteSweep, null, tint = LaneColors[1], modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(6.dp))
                Text(stringResource(R.string.action_reset_scores), color = LaneColors[1], style = MaterialTheme.typography.labelLarge.copy(fontSize = 11.sp))
            }
        }

        Spacer(modifier = Modifier.height(10.dp))

        // Two-Column Landscape Settings
        Row(
            modifier = Modifier.fillMaxWidth().weight(1f),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            // Left: Audio Sync & Speed
            Surface(
                shape = RoundedCornerShape(18.dp),
                color = StageAbyss,
                border = BorderStroke(1.dp, StageBorder),
                modifier = Modifier.weight(1f).fillMaxHeight(),
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxSize()
                        .verticalScroll(rememberScrollState())
                        .padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Icon(Icons.Rounded.GraphicEq, null, tint = NeonCyan, modifier = Modifier.size(20.dp))
                        Text("SINKRONISASI & VISUAL", style = MaterialTheme.typography.labelLarge, color = NeonCyan)
                    }

                    // Audio Offset Slider + Calibrator
                    Column {
                        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                            Text(stringResource(R.string.label_offset), style = MaterialTheme.typography.titleMedium, color = TextPrimary)
                            Text(
                                text = "${if (uiState.audioOffsetMs >= 0) "+" else ""}${uiState.audioOffsetMs} ms",
                                style = MaterialTheme.typography.labelMedium,
                                color = NeonGold,
                            )
                        }
                        Text(
                            text = "Geser positif (+) jika menggunakan headset Bluetooth",
                            style = MaterialTheme.typography.labelSmall,
                            color = TextSecondary,
                        )
                        Slider(
                            value = uiState.audioOffsetMs.toFloat(),
                            onValueChange = { onOffsetChange(it.toInt()) },
                            valueRange = -350f..350f,
                            colors = SliderDefaults.colors(thumbColor = NeonGold, activeTrackColor = NeonGold),
                        )
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                        ) {
                            Button(
                                onClick = { calibrating = !calibrating },
                                colors = ButtonDefaults.buttonColors(
                                    containerColor = if (calibrating) NeonMagenta else StageSurfaceHigh,
                                    contentColor = TextPrimary,
                                ),
                                shape = RoundedCornerShape(10.dp),
                                modifier = Modifier.height(48.dp).testTag("calibrate_button"),
                            ) {
                                Text(
                                    text = if (calibrating) "Hentikan Tes" else stringResource(R.string.action_calibrate),
                                    style = MaterialTheme.typography.labelLarge.copy(fontSize = 11.sp),
                                )
                            }
                            Box(
                                modifier = Modifier
                                    .size(26.dp)
                                    .clip(CircleShape)
                                    .background(pulseColor)
                            )
                        }
                    }

                    // Note Speed Slider
                    Column {
                        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                            Text(stringResource(R.string.label_note_speed), style = MaterialTheme.typography.titleMedium, color = TextPrimary)
                            Text(
                                text = "%.2fx".format(uiState.noteSpeed),
                                style = MaterialTheme.typography.labelMedium,
                                color = NeonCyan,
                            )
                        }
                        Slider(
                            value = uiState.noteSpeed,
                            onValueChange = onSpeedChange,
                            valueRange = 0.7f..2.0f,
                            colors = SliderDefaults.colors(thumbColor = NeonCyan, activeTrackColor = NeonCyan),
                        )
                    }

                    // Note-Hit SFX Status (permanen nonaktif agar hanya musik MP3 asli yang terdengar)
                    Surface(
                        shape = RoundedCornerShape(12.dp),
                        color = StageSurfaceHigh,
                        border = BorderStroke(1.dp, StageBorder),
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Column(
                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
                            verticalArrangement = Arrangement.spacedBy(2.dp),
                        ) {
                            Text(
                                text = "Suara Sentuh Note: NONAKTIF",
                                style = MaterialTheme.typography.titleSmall,
                                color = NeonCyan,
                            )
                            Text(
                                text = "Hanya audio MP3 asli yang diputar selama gameplay.",
                                style = MaterialTheme.typography.bodySmall,
                                color = TextSecondary,
                            )
                        }
                    }
                }
            }

            // Right: Bluetooth/USB Controller & Keyboard Mapper
            Surface(
                shape = RoundedCornerShape(18.dp),
                color = StageAbyss,
                border = BorderStroke(1.dp, StageBorder),
                modifier = Modifier.weight(1f).fillMaxHeight(),
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxSize()
                        .verticalScroll(rememberScrollState())
                        .padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            Icon(Icons.Rounded.Gamepad, null, tint = LaneColors[0], modifier = Modifier.size(20.dp))
                            Text("CONTROLLER BT / USB", style = MaterialTheme.typography.labelLarge, color = LaneColors[0])
                        }
                        IconButton(onClick = onResetKeys) {
                            Icon(Icons.Rounded.Refresh, "Reset tombol", tint = TextSecondary, modifier = Modifier.size(20.dp))
                        }
                    }

                    Text(
                        text = "Terdeteksi: ${connectedController ?: stringResource(R.string.label_no_controller)}",
                        style = MaterialTheme.typography.labelSmall,
                        color = if (connectedController != null) LaneColors[0] else TextSecondary,
                    )
                    Text(
                        text = "Ketuk jalur di bawah lalu tekan tombol di gamepad / keyboard Bluetooth atau USB. Preset bawaan 1–5, Z–B, L2/L1/X/R1/R2 juga aktif otomatis.",
                        style = MaterialTheme.typography.bodyMedium,
                        color = TextSecondary,
                    )

                    val laneLabels = listOf("Jalur 1 (Hijau)", "Jalur 2 (Merah)", "Jalur 3 (Kuning)", "Jalur 4 (Biru)", "Jalur 5 (Oranye)")
                    for (lane in 0 until NoteChart.LANE_COUNT) {
                        val color = LaneColors[lane]
                        val isListening = listeningLane == lane
                        val keyCode = uiState.laneKeyCodes.getOrElse(lane) { 0 }
                        Surface(
                            shape = RoundedCornerShape(10.dp),
                            color = if (isListening) color.copy(alpha = 0.25f) else StageSurface,
                            border = BorderStroke(
                                if (isListening) 1.8.dp else 1.dp,
                                if (isListening) color else color.copy(alpha = 0.45f)
                            ),
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(48.dp)
                                .clip(RoundedCornerShape(10.dp))
                                .clickable { listeningLane = if (isListening) -1 else lane },
                        ) {
                            Row(
                                modifier = Modifier.fillMaxSize().padding(horizontal = 12.dp),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                    Box(modifier = Modifier.size(12.dp).clip(CircleShape).background(color))
                                    Text(laneLabels[lane], style = MaterialTheme.typography.titleMedium, color = TextPrimary)
                                }
                                Text(
                                    text = if (isListening) stringResource(R.string.label_press_key) else SettingsManager.formatKeyLabel(keyCode),
                                    style = MaterialTheme.typography.labelLarge,
                                    color = if (isListening) Color.White else color,
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}
