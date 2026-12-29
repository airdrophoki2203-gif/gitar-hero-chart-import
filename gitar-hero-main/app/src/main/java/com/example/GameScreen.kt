package com.example

import android.view.MotionEvent
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.EditNote
import androidx.compose.material.icons.rounded.ExitToApp
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Replay
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInteropFilter
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalInspectionMode
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.compose.AsyncImage
import com.example.ui.theme.JetBrainsMonoFontFamily
import com.example.ui.theme.JudgeGood
import com.example.ui.theme.JudgeGreat
import com.example.ui.theme.JudgeMiss
import com.example.ui.theme.JudgePerfect
import com.example.ui.theme.NeonCyan
import com.example.ui.theme.NeonGold
import com.example.ui.theme.NeonMagenta
import com.example.ui.theme.OrbitronFontFamily
import com.example.ui.theme.StageObsidian
import com.example.ui.theme.StageSurface
import com.example.ui.theme.TextPrimary
import com.example.ui.theme.TextSecondary
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin

/**
 * Layar Gameplay Beat MP3 – Guitar Hero Edition:
 * - Panggung konser sinematik original (gitaris kiri, drummer kanan, laser & lampu sorot)
 * - Highway 3D lebar simetris dengan 5 tombol arcade fret besar (sentuh langsung)
 * - Flash visual PERFECT, vignette tepi MISS, denyut overdrive x3/x4, dan transisi intro/outro
 * - HUD arcade lengkap: Progress bar, Judul/Waktu, Combo/Streak animasi, Pause,
 *   Amp Score Box (SCORE + MULTIPLIER + ACCURACY + MISS), serta Vacuum-Tube Rock Meter
 */
@OptIn(ExperimentalComposeUiApi::class)
@Composable
fun GameScreen(
    uiState: UiState,
    gameEngine: GameEngine,
    inputController: InputController,
    onTogglePause: () -> Unit,
    onRestart: () -> Unit,
    onEditChart: () -> Unit,
    onAdjustOffset: (Int) -> Unit = {},
    onExit: () -> Unit,
) {
    BackHandler { onTogglePause() }

    val renderer = remember { GameRenderer() }
    var frameTick by remember { mutableLongStateOf(0L) }
    var hud by remember { mutableStateOf(HudSnapshot()) }
    var viewSize by remember { mutableStateOf(IntSize(1, 1)) }
    val previewBackdrop = if (LocalInspectionMode.current) {
        painterResource(R.drawable.img_concert_arena_live)
    } else null

    LaunchedEffect(Unit) {
        var hudAccum = 0
        while (true) {
            withFrameNanos { nowNanos ->
                gameEngine.update(nowNanos)
                frameTick = nowNanos
                hudAccum++
                if (hudAccum >= 2) {
                    hudAccum = 0
                    hud = gameEngine.snapshotHud()
                }
            }
        }
    }

    val selectedTrack = uiState.tracks.firstOrNull { it.id == uiState.selectedTrackId }
    val isOverdrive = hud.multiplier >= 3
    val progressColor = if (isOverdrive) NeonCyan else Color(0xFF8CF54E)
    val comboPulse = gameEngine.comboMilestonePulse
    val perfectFlash = gameEngine.perfectFlash
    val missFlash = gameEngine.missFlash

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Color(0xFF06040A))
            .onSizeChanged { viewSize = it }
            .pointerInteropFilter { event ->
                if (uiState.isPaused) return@pointerInteropFilter false
                val w = viewSize.width.coerceAtLeast(1).toFloat()
                val h = viewSize.height.coerceAtLeast(1).toFloat()
                when (event.actionMasked) {
                    MotionEvent.ACTION_DOWN,
                    MotionEvent.ACTION_POINTER_DOWN,
                    MotionEvent.ACTION_MOVE -> {
                        var mask = 0
                        for (p in 0 until event.pointerCount) {
                            val px = event.getX(p)
                            val py = event.getY(p)
                            if (py >= h * 0.22f) {
                                val lane = renderer.mapTouchXToLane(px, w, h)
                                mask = mask or (1 shl lane)
                            }
                        }
                        inputController.setTouchLanes(mask)
                        true
                    }
                    MotionEvent.ACTION_UP,
                    MotionEvent.ACTION_POINTER_UP -> {
                        val upIdx = event.actionIndex
                        var mask = 0
                        for (p in 0 until event.pointerCount) {
                            if (p == upIdx) continue
                            val px = event.getX(p)
                            val py = event.getY(p)
                            if (py >= h * 0.22f) {
                                val lane = renderer.mapTouchXToLane(px, w, h)
                                mask = mask or (1 shl lane)
                            }
                        }
                        inputController.setTouchLanes(mask)
                        true
                    }
                    MotionEvent.ACTION_CANCEL -> {
                        inputController.setTouchLanes(0)
                        true
                    }
                    else -> false
                }
            }
    ) {
        // Panggung konser sinematik original Beat MP3
        AsyncImage(
            model = R.drawable.img_concert_arena_live,
            contentDescription = null,
            placeholder = previewBackdrop,
            error = previewBackdrop,
            contentScale = ContentScale.Crop,
            modifier = Modifier.fillMaxSize(),
        )
        // Vignette kontras lembut agar musisi tetap terlihat & note tetap sangat jelas
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(
                    Brush.radialGradient(
                        colors = listOf(
                            Color(0xFF1A0E2A).copy(alpha = 0.16f),
                            Color(0xFF0E081A).copy(alpha = 0.34f),
                            Color(0xFF06040A).copy(alpha = 0.68f),
                        ),
                        radius = 960f,
                    )
                )
        )

        // Flash halus layar saat PERFECT hit
        if (perfectFlash > 0.01f) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(
                        Brush.radialGradient(
                            colors = listOf(
                                NeonCyan.copy(alpha = perfectFlash * 0.32f),
                                Color.White.copy(alpha = perfectFlash * 0.14f),
                                Color.Transparent,
                            ),
                            radius = 850f,
                        )
                    )
            )
        }

        // Highway 3D + inlay Beat MP3 + note permata/puck + api + 5 tombol arcade fret besar
        Canvas(modifier = Modifier.fillMaxSize()) {
            renderer.draw(this, gameEngine, uiState.noteSpeed, frameTick)
        }

        // Flash merah tipis di tepi layar saat MISS
        if (missFlash > 0.01f) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(
                        Brush.radialGradient(
                            colors = listOf(
                                Color.Transparent,
                                Color.Transparent,
                                Color(0xFFFF1744).copy(alpha = missFlash * 0.42f),
                            ),
                            radius = 900f,
                        )
                    )
            )
        }

        // Transisi intro non-blocking saat awal lagu (0..1.8 detik)
        val introAlpha = when {
            hud.elapsedMs in 0L..1200L -> 1f
            hud.elapsedMs in 1201L..1950L -> 1f - ((hud.elapsedMs - 1200L) / 750f)
            else -> 0f
        }.coerceIn(0f, 1f)
        if (introAlpha > 0.02f && !uiState.isPaused && selectedTrack != null) {
            Column(
                horizontalAlignment = Alignment.CenterHorizontally,
                modifier = Modifier
                    .align(Alignment.Center)
                    .padding(bottom = 120.dp)
                    .graphicsLayer {
                        alpha = introAlpha
                        val s = 0.92f + introAlpha * 0.10f
                        scaleX = s
                        scaleY = s
                    },
            ) {
                Surface(
                    shape = RoundedCornerShape(16.dp),
                    color = StageObsidian.copy(alpha = 0.78f),
                    border = BorderStroke(1.5.dp, NeonCyan.copy(alpha = 0.8f)),
                ) {
                    Column(
                        horizontalAlignment = Alignment.CenterHorizontally,
                        modifier = Modifier.padding(horizontal = 24.dp, vertical = 10.dp),
                    ) {
                        Text(
                            text = selectedTrack.title,
                            style = MaterialTheme.typography.titleLarge.copy(
                                fontFamily = OrbitronFontFamily,
                                fontWeight = FontWeight.ExtraBold,
                            ),
                            color = TextPrimary,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                        Text(
                            text = "${uiState.selectedDifficulty.displayName.uppercase()} • MULAI!",
                            style = MaterialTheme.typography.labelLarge,
                            color = NeonGold,
                        )
                    }
                }
            }
        }

        // Transisi outro halus pada 2.2 detik terakhir lagu
        val remainingMs = hud.durationMs - hud.elapsedMs
        val outroAlpha = if (hud.durationMs > 5000L && remainingMs in 0L..2200L) {
            (1f - remainingMs / 2200f).coerceIn(0f, 1f)
        } else 0f
        if (outroAlpha > 0.02f && !uiState.isPaused) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(StageObsidian.copy(alpha = outroAlpha * 0.42f)),
            )
            Surface(
                shape = RoundedCornerShape(14.dp),
                color = StageObsidian.copy(alpha = 0.82f * outroAlpha),
                border = BorderStroke(1.5.dp, NeonGold.copy(alpha = 0.85f * outroAlpha)),
                modifier = Modifier
                    .align(Alignment.Center)
                    .padding(bottom = 120.dp)
                    .graphicsLayer { alpha = outroAlpha },
            ) {
                Text(
                    text = "SELESAI!",
                    style = MaterialTheme.typography.headlineMedium.copy(
                        fontFamily = OrbitronFontFamily,
                        fontWeight = FontWeight.ExtraBold,
                    ),
                    color = NeonGold,
                    modifier = Modifier.padding(horizontal = 24.dp, vertical = 8.dp),
                )
            }
        }

        // Progress bar tipis tepi paling atas (berubah cyan saat overdrive x3/x4)
        LinearProgressIndicator(
            progress = { hud.progress },
            color = progressColor,
            trackColor = Color.Black.copy(alpha = 0.72f),
            modifier = Modifier
                .fillMaxWidth()
                .height(4.dp)
                .align(Alignment.TopCenter),
        )

        // Safe-area HUD overlays
        Box(
            modifier = Modifier
                .fillMaxSize()
                .windowInsetsPadding(WindowInsets.safeDrawing)
                .padding(horizontal = 12.dp, vertical = 8.dp),
        ) {
            // TOP BAR: Song Title + Time | Animated Combo Streak | Overdrive Tag + Pause
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .align(Alignment.TopCenter),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(modifier = Modifier.weight(1f, fill = false)) {
                    Text(
                        text = selectedTrack?.title ?: "Beat MP3",
                        style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
                        color = TextPrimary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Text(
                        text = "${uiState.selectedDifficulty.displayName} • ${formatDurationMs(hud.elapsedMs)} / ${formatDurationMs(hud.durationMs)}",
                        style = MaterialTheme.typography.labelSmall,
                        color = TextSecondary,
                    )
                }

                // Combo / Streak Badge beranimasi (pulse saat milestone)
                if (hud.combo >= 2) {
                    val streakScale = 1f + comboPulse * 0.24f
                    val badgeBorder = if (isOverdrive) NeonCyan else Color(0xFFFFB300)
                    Surface(
                        shape = RoundedCornerShape(12.dp),
                        color = Color(0xFF14101C).copy(alpha = 0.88f),
                        border = BorderStroke(1.5.dp, badgeBorder.copy(alpha = 0.85f)),
                        modifier = Modifier.graphicsLayer {
                            scaleX = streakScale
                            scaleY = streakScale
                        },
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 3.dp),
                        ) {
                            Text(
                                text = "${hud.combo}",
                                style = MaterialTheme.typography.headlineMedium.copy(fontSize = 20.sp),
                                color = if (isOverdrive) NeonCyan else Color(0xFFFFD54F),
                            )
                            Text(
                                text = if (isOverdrive) "OVERDRIVE" else "COMBO",
                                style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Bold),
                                color = if (isOverdrive) NeonGold else TextSecondary,
                            )
                        }
                    }
                }

                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Text(
                        text = "%.1f%%".format(hud.accuracy),
                        style = MaterialTheme.typography.titleMedium.copy(
                            fontFamily = OrbitronFontFamily,
                            fontWeight = FontWeight.Bold,
                        ),
                        color = progressColor,
                    )
                    IconButton(
                        onClick = onTogglePause,
                        modifier = Modifier
                            .clip(CircleShape)
                            .background(Color(0xFF18141F).copy(alpha = 0.90f))
                            .border(1.5.dp, Color(0xFF9EA5B5).copy(alpha = 0.72f), CircleShape)
                            .testTag("pause_button"),
                    ) {
                        Icon(
                            imageVector = if (uiState.isPaused) Icons.Rounded.PlayArrow else Icons.Rounded.Pause,
                            contentDescription = stringResource(R.string.action_pause),
                            tint = TextPrimary,
                            modifier = Modifier.size(22.dp),
                        )
                    }
                }
            }

            // Judgment popup tepat di atas puncak papan gitar
            val judge = gameEngine.lastJudgment
            val ageSec = gameEngine.globalTimeSec - gameEngine.lastJudgmentTimeSec
            if (judge != null && ageSec in 0f..0.60f) {
                val alpha = (1f - (ageSec / 0.60f)).coerceIn(0f, 1f)
                val popScale = 1f + (1f - (ageSec / 0.13f).coerceIn(0f, 1f)) * 0.28f
                val color = when (judge) {
                    HitJudgment.PERFECT -> JudgePerfect
                    HitJudgment.GREAT -> JudgeGreat
                    HitJudgment.GOOD -> JudgeGood
                    HitJudgment.MISS -> JudgeMiss
                }
                Text(
                    text = judge.label,
                    style = MaterialTheme.typography.headlineMedium.copy(
                        fontSize = 25.sp,
                        fontWeight = FontWeight.ExtraBold,
                    ),
                    color = color,
                    modifier = Modifier
                        .align(Alignment.TopCenter)
                        .padding(top = 48.dp)
                        .graphicsLayer {
                            this.alpha = alpha
                            scaleX = popScale
                            scaleY = popScale
                        },
                )
            }

            // Side HUD relatif terhadap tinggi layar: sejajar vertikal di tengah-atas flank kiri & kanan,
            // jauh di atas zona sentuh ibu jari dan bebas tabrakan dengan fretboard 3D.
            BoxWithConstraints(
                modifier = Modifier.fillMaxSize(),
            ) {
                val sideHudTopOffset = (maxHeight * 0.30f).coerceAtLeast(56.dp)
                val sideEdgePad = (maxWidth * 0.012f).coerceIn(4.dp, 20.dp)

                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(top = sideHudTopOffset, start = sideEdgePad, end = sideEdgePad),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    // LEFT: Modern Beat MP3 Arcade Amp Score Box + Accuracy + Miss
                    VintageAmpScoreBox(
                        score = hud.score,
                        multiplier = hud.multiplier,
                        accuracy = hud.accuracy,
                        missCount = hud.missCount,
                        isOverdrive = isOverdrive,
                    )

                    // RIGHT: Vacuum-Tube Analog Rock Meter Dial (sejajar vertikal dengan SCORE)
                    RockMeterGauge(
                        value = hud.rockMeter,
                        isOverdrive = isOverdrive,
                    )
                }
            }
        }

        // Pause Overlay
        AnimatedVisibility(
            visible = uiState.isPaused,
            enter = fadeIn(),
            exit = fadeOut(),
        ) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(StageObsidian.copy(alpha = 0.80f)),
                contentAlignment = Alignment.Center,
            ) {
                Surface(
                    shape = RoundedCornerShape(22.dp),
                    color = StageSurface,
                    border = BorderStroke(1.5.dp, Color(0xFFFFB300).copy(alpha = 0.7f)),
                    modifier = Modifier.width(330.dp),
                ) {
                    Column(
                        modifier = Modifier.padding(20.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Text(
                            text = stringResource(R.string.label_paused),
                            style = MaterialTheme.typography.headlineMedium,
                            color = NeonGold,
                        )
                        Text(
                            text = "Skor: %,d  •  Akurasi: %.1f%%  •  Miss: %d".format(
                                hud.score,
                                hud.accuracy,
                                hud.missCount,
                            ),
                            style = MaterialTheme.typography.labelMedium,
                            color = TextSecondary,
                        )
                        // Kalibrasi timing cepat tanpa keluar dari lagu
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            OutlinedButton(
                                onClick = { onAdjustOffset(-10) },
                                shape = RoundedCornerShape(10.dp),
                                contentPadding = PaddingValues(horizontal = 8.dp),
                                modifier = Modifier.weight(1f).height(48.dp).testTag("pause_offset_minus"),
                            ) {
                                Text("-10ms", style = MaterialTheme.typography.labelMedium, color = NeonCyan)
                            }
                            Text(
                                text = "Sync: ${if (uiState.audioOffsetMs >= 0) "+" else ""}${uiState.audioOffsetMs}ms",
                                style = MaterialTheme.typography.labelSmall,
                                color = TextPrimary,
                            )
                            OutlinedButton(
                                onClick = { onAdjustOffset(10) },
                                shape = RoundedCornerShape(10.dp),
                                contentPadding = PaddingValues(horizontal = 8.dp),
                                modifier = Modifier.weight(1f).height(48.dp).testTag("pause_offset_plus"),
                            ) {
                                Text("+10ms", style = MaterialTheme.typography.labelMedium, color = NeonCyan)
                            }
                        }
                        Spacer(modifier = Modifier.height(2.dp))
                        Button(
                            onClick = onTogglePause,
                            colors = ButtonDefaults.buttonColors(containerColor = NeonCyan, contentColor = StageObsidian),
                            shape = RoundedCornerShape(12.dp),
                            modifier = Modifier.fillMaxWidth().height(48.dp).testTag("resume_button"),
                        ) {
                            Icon(Icons.Rounded.PlayArrow, null, modifier = Modifier.size(20.dp))
                            Spacer(Modifier.width(6.dp))
                            Text(stringResource(R.string.action_resume), style = MaterialTheme.typography.labelLarge)
                        }
                        OutlinedButton(
                            onClick = onRestart,
                            shape = RoundedCornerShape(12.dp),
                            border = BorderStroke(1.dp, NeonMagenta.copy(alpha = 0.7f)),
                            modifier = Modifier.fillMaxWidth().height(48.dp).testTag("restart_button"),
                        ) {
                            Icon(Icons.Rounded.Replay, null, tint = NeonMagenta, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(6.dp))
                            Text(stringResource(R.string.action_restart), color = NeonMagenta, style = MaterialTheme.typography.labelLarge)
                        }
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            OutlinedButton(
                                onClick = onEditChart,
                                shape = RoundedCornerShape(12.dp),
                                modifier = Modifier.weight(1f).height(48.dp),
                            ) {
                                Icon(Icons.Rounded.EditNote, null, modifier = Modifier.size(18.dp))
                                Spacer(Modifier.width(4.dp))
                                Text("Chart", style = MaterialTheme.typography.labelLarge.copy(fontSize = 11.sp))
                            }
                            OutlinedButton(
                                onClick = onExit,
                                shape = RoundedCornerShape(12.dp),
                                modifier = Modifier.weight(1f).height(48.dp).testTag("exit_game_button"),
                            ) {
                                Icon(Icons.Rounded.ExitToApp, null, modifier = Modifier.size(18.dp))
                                Spacer(Modifier.width(4.dp))
                                Text(stringResource(R.string.action_exit), style = MaterialTheme.typography.labelLarge.copy(fontSize = 11.sp))
                            }
                        }
                    }
                }
            }
        }
    }
}

/**
 * Kotak Amplifier Score & Multiplier modern Beat MP3:
 * - Layar digital SCORE hijau/cyan di atas
 * - Tabung multiplier Nixie/neon oranye/cyan menyala (x1..x4)
 * - Baris kompak ACCURACY % dan MISS counter di dasar panel
 */
@Composable
private fun VintageAmpScoreBox(
    score: Int,
    multiplier: Int,
    accuracy: Float,
    missCount: Int,
    isOverdrive: Boolean,
    modifier: Modifier = Modifier,
) {
    val frameColor = if (isOverdrive) NeonCyan else Color(0xFFC2B26B)
    val scoreColor = if (isOverdrive) NeonCyan else Color(0xFF9BFF62)
    val multGlow = if (isOverdrive) NeonCyan else Color(0xFFFF8C00)
    val multText = if (isOverdrive) Color(0xFFE0F7FA) else Color(0xFFFFAB2E)

    Box(
        modifier = modifier
            .width(114.dp)
            .height(144.dp),
    ) {
        Canvas(modifier = Modifier.fillMaxSize()) {
            val w = size.width
            val h = size.height
            drawRoundRect(
                color = Color.Black.copy(alpha = 0.74f),
                topLeft = Offset(3f, 5f),
                size = Size(w - 2f, h - 2f),
                cornerRadius = CornerRadius(12f, 12f),
            )
            drawRoundRect(
                brush = Brush.verticalGradient(listOf(Color(0xFF232533), Color(0xFF101219))),
                topLeft = Offset.Zero,
                size = Size(w, h),
                cornerRadius = CornerRadius(10f, 10f),
            )
            drawRoundRect(
                color = frameColor.copy(alpha = 0.90f),
                topLeft = Offset(2f, 2f),
                size = Size(w - 4f, h - 4f),
                cornerRadius = CornerRadius(9f, 9f),
                style = Stroke(width = 3.2f),
            )
            // Layar LCD score bagian atas
            drawRoundRect(
                color = Color(0xFF07110D),
                topLeft = Offset(8f, 8f),
                size = Size(w - 16f, 28f),
                cornerRadius = CornerRadius(5f, 5f),
            )
            drawRoundRect(
                color = frameColor.copy(alpha = 0.52f),
                topLeft = Offset(8f, 8f),
                size = Size(w - 16f, 28f),
                cornerRadius = CornerRadius(5f, 5f),
                style = Stroke(width = 1.5f),
            )
            // Lingkaran tabung multiplier
            val cx = w * 0.5f
            val cy = h * 0.55f
            val rad = w * 0.30f
            drawCircle(
                brush = Brush.radialGradient(
                    colors = listOf(
                        multGlow.copy(alpha = 0.48f),
                        Color(0xFF1F1426),
                        Color(0xFF0A0810),
                    ),
                    center = Offset(cx, cy),
                    radius = rad,
                ),
                radius = rad,
                center = Offset(cx, cy),
            )
            drawCircle(
                brush = Brush.verticalGradient(listOf(Color(0xFFF3E29F), frameColor, Color(0xFF4F3E19))),
                radius = rad,
                center = Offset(cx, cy),
                style = Stroke(width = 5.2f),
            )
        }

        // Angka skor digital
        Text(
            text = "%06d".format(score.coerceAtMost(999999)),
            fontFamily = JetBrainsMonoFontFamily,
            fontWeight = FontWeight.Bold,
            fontSize = 15.sp,
            color = scoreColor,
            modifier = Modifier
                .align(Alignment.TopCenter)
                .padding(top = 10.dp),
        )

        // Multiplier menyala di tengah tabung
        Row(
            verticalAlignment = Alignment.Bottom,
            modifier = Modifier
                .align(Alignment.Center)
                .padding(top = 10.dp),
        ) {
            Text(
                text = "×",
                fontFamily = OrbitronFontFamily,
                fontWeight = FontWeight.Bold,
                fontSize = 17.sp,
                color = if (isOverdrive) NeonCyan else Color(0xFFFFD180),
                modifier = Modifier.padding(bottom = 5.dp),
            )
            Text(
                text = "$multiplier",
                fontFamily = OrbitronFontFamily,
                fontWeight = FontWeight.ExtraBold,
                fontSize = 31.sp,
                color = multText,
            )
        }

        // Baris kompak ACCURACY & MISS di dasar amplifier
        Row(
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .fillMaxWidth()
                .padding(horizontal = 10.dp, vertical = 7.dp),
        ) {
            Column(horizontalAlignment = Alignment.Start) {
                Text(
                    text = "ACC",
                    fontSize = 8.sp,
                    color = TextSecondary,
                    lineHeight = 9.sp,
                )
                Text(
                    text = "%.0f%%".format(accuracy),
                    fontFamily = JetBrainsMonoFontFamily,
                    fontWeight = FontWeight.Bold,
                    fontSize = 11.sp,
                    color = scoreColor,
                )
            }
            Column(horizontalAlignment = Alignment.End) {
                Text(
                    text = "MISS",
                    fontSize = 8.sp,
                    color = TextSecondary,
                    lineHeight = 9.sp,
                )
                Text(
                    text = "$missCount",
                    fontFamily = JetBrainsMonoFontFamily,
                    fontWeight = FontWeight.Bold,
                    fontSize = 11.sp,
                    color = if (missCount > 0) JudgeMiss else TextPrimary,
                )
            }
        }
    }
}

/**
 * Rock Meter Analog bertabung vakum di kanan bawah:
 * - 3 tabung kaca bercahaya di atas-kiri bezel (berkilau cyan saat overdrive)
 * - Busur warna Merah (rendah) -> Kuning (sedang) -> Hijau (tinggi)
 * - Jarum bergerak real-time mengikuti performa pemain
 */
@Composable
private fun RockMeterGauge(
    value: Float,
    isOverdrive: Boolean,
    modifier: Modifier = Modifier,
) {
    val clamped = value.coerceIn(0f, 1f)
    val tubeColor = if (isOverdrive) NeonCyan else Color(0xFF9ADCF5)
    Box(
        modifier = modifier
            .width(126.dp)
            .height(106.dp),
    ) {
        Canvas(modifier = Modifier.fillMaxSize()) {
            val w = size.width
            val h = size.height
            val cx = w * 0.56f
            val cy = h * 0.80f
            val outerR = w * 0.44f

            // 3 tabung kaca vakum bercahaya miring
            for (i in 0..2) {
                val bx = w * (0.21f + i * 0.13f)
                val by = h * (0.28f - i * 0.05f)
                drawLine(
                    color = tubeColor.copy(alpha = if (isOverdrive) 0.92f else 0.78f),
                    start = Offset(bx, by + 16f),
                    end = Offset(bx - 10f, by - 12f),
                    strokeWidth = 9.5f,
                    cap = StrokeCap.Round,
                )
                drawLine(
                    color = Color.White.copy(alpha = 0.92f),
                    start = Offset(bx - 1f, by + 12f),
                    end = Offset(bx - 9f, by - 8f),
                    strokeWidth = 3f,
                    cap = StrokeCap.Round,
                )
            }

            // Bezel setengah lingkaran gelap
            drawArc(
                color = Color(0xFF090C10).copy(alpha = 0.92f),
                startAngle = 175f,
                sweepAngle = 190f,
                useCenter = true,
                topLeft = Offset(cx - outerR, cy - outerR),
                size = Size(outerR * 2f, outerR * 2f),
            )
            // Zona Merah
            drawArc(
                color = Color(0xFFD62D2D),
                startAngle = 185f,
                sweepAngle = 56f,
                useCenter = false,
                topLeft = Offset(cx - outerR * 0.78f, cy - outerR * 0.78f),
                size = Size(outerR * 1.56f, outerR * 1.56f),
                style = Stroke(width = outerR * 0.30f),
            )
            // Zona Kuning
            drawArc(
                color = Color(0xFFE5B822),
                startAngle = 241f,
                sweepAngle = 58f,
                useCenter = false,
                topLeft = Offset(cx - outerR * 0.78f, cy - outerR * 0.78f),
                size = Size(outerR * 1.56f, outerR * 1.56f),
                style = Stroke(width = outerR * 0.30f),
            )
            // Zona Hijau
            drawArc(
                color = Color(0xFF4AD93A),
                startAngle = 299f,
                sweepAngle = 56f,
                useCenter = false,
                topLeft = Offset(cx - outerR * 0.78f, cy - outerR * 0.78f),
                size = Size(outerR * 1.56f, outerR * 1.56f),
                style = Stroke(width = outerR * 0.30f),
            )

            // Bezel chrome luar
            drawArc(
                brush = Brush.verticalGradient(
                    if (isOverdrive) {
                        listOf(NeonCyan, Color(0xFF3E4A5E))
                    } else {
                        listOf(Color(0xFFCDE5D2), Color(0xFF3E4A42))
                    }
                ),
                startAngle = 175f,
                sweepAngle = 190f,
                useCenter = false,
                topLeft = Offset(cx - outerR, cy - outerR),
                size = Size(outerR * 2f, outerR * 2f),
                style = Stroke(width = 6f),
            )

            // Jarum penunjuk hidup
            val angleDeg = 188f + clamped * 164f
            val rad = (angleDeg * PI / 180.0)
            val nx = cx + cos(rad).toFloat() * (outerR * 0.86f)
            val ny = cy + sin(rad).toFloat() * (outerR * 0.86f)
            drawLine(
                color = Color.Black.copy(alpha = 0.7f),
                start = Offset(cx, cy + 2f),
                end = Offset(nx, ny + 2f),
                strokeWidth = 6f,
                cap = StrokeCap.Round,
            )
            drawLine(
                color = Color(0xFFF3F6FF),
                start = Offset(cx, cy),
                end = Offset(nx, ny),
                strokeWidth = 3.6f,
                cap = StrokeCap.Round,
            )
            drawCircle(color = Color(0xFFCFD6E0), radius = 7f, center = Offset(cx, cy))
        }

        Text(
            text = "ROCK",
            fontFamily = OrbitronFontFamily,
            fontWeight = FontWeight.ExtraBold,
            fontSize = 11.sp,
            color = if (isOverdrive) NeonCyan else Color(0xFF9BFF62),
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .padding(start = 14.dp, bottom = 3.dp),
        )
    }
}
