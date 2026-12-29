package com.example

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AutoGraph
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.EditNote
import androidx.compose.material.icons.rounded.FolderOpen
import androidx.compose.material.icons.rounded.Gamepad
import androidx.compose.material.icons.rounded.MusicNote
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Settings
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
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalInspectionMode
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.compose.AsyncImage
import com.example.ui.theme.DiffEasy
import com.example.ui.theme.DiffExpert
import com.example.ui.theme.DiffHard
import com.example.ui.theme.DiffNormal
import com.example.ui.theme.LaneColors
import com.example.ui.theme.NeonCyan
import com.example.ui.theme.NeonGold
import com.example.ui.theme.NeonMagenta
import com.example.ui.theme.StageAbyss
import com.example.ui.theme.StageBorder
import com.example.ui.theme.StageObsidian
import com.example.ui.theme.StageSurface
import com.example.ui.theme.StageSurfaceHigh
import com.example.ui.theme.TextMuted
import com.example.ui.theme.TextPrimary
import com.example.ui.theme.TextSecondary
import kotlin.math.abs

@Composable
fun SongSelectScreen(
    uiState: UiState,
    connectedController: String?,
    onSelectTrack: (String) -> Unit,
    onDeleteTrack: (String) -> Unit,
    onSelectDifficulty: (Difficulty) -> Unit,
    onPickMp3: () -> Unit,
    onPickChart: () -> Unit,
    onPlay: () -> Unit,
    onEditChart: () -> Unit,
    onOpenDebug: () -> Unit = {},
    onReanalyze: () -> Unit,
    onCancelAnalysis: () -> Unit,
    onOpenSettings: () -> Unit,
) {
    val selectedTrack = uiState.tracks.firstOrNull { it.id == uiState.selectedTrackId }
        ?: uiState.tracks.firstOrNull()
    val selectedStatus = selectedTrack?.let { uiState.trackStatuses[it.id] } ?: TrackCacheStatus.NOT_ANALYZED
    val isSelectedAnalyzing = uiState.analysis.isAnalyzing && uiState.analysis.targetTrackId == selectedTrack?.id
    val isChartReady = selectedStatus == TrackCacheStatus.READY_CACHED || selectedStatus == TrackCacheStatus.READY_CUSTOM

    val previewBackdrop = if (LocalInspectionMode.current) {
        painterResource(R.drawable.img_concert_arena_live)
    } else null
    val previewCover = if (LocalInspectionMode.current) {
        painterResource(R.drawable.img_cover_cyber_drive)
    } else null

    Box(modifier = Modifier.fillMaxSize().background(StageObsidian)) {
        AsyncImage(
            model = R.drawable.img_concert_arena_live,
            contentDescription = null,
            placeholder = previewBackdrop,
            error = previewBackdrop,
            contentScale = ContentScale.Crop,
            modifier = Modifier.fillMaxSize(),
        )
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(
                    Brush.verticalGradient(
                        listOf(
                            StageObsidian.copy(alpha = 0.72f),
                            StageObsidian.copy(alpha = 0.62f),
                            StageObsidian.copy(alpha = 0.90f),
                        )
                    )
                )
        )

        Column(
            modifier = Modifier
                .fillMaxSize()
                .windowInsetsPadding(WindowInsets.safeDrawing)
                .padding(horizontal = 16.dp, vertical = 10.dp),
        ) {
            // Top Header
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Row(
                        horizontalArrangement = Arrangement.spacedBy(3.dp),
                        modifier = Modifier.padding(end = 10.dp),
                    ) {
                        LaneColors.forEachIndexed { idx, col ->
                            Box(
                                modifier = Modifier
                                    .width(4.dp)
                                    .height((14 + (2 - abs(idx - 2)) * 6).dp)
                                    .clip(RoundedCornerShape(2.dp))
                                    .background(col)
                            )
                        }
                    }
                    Column {
                        Row(verticalAlignment = Alignment.Bottom) {
                            Text("BEAT ", style = MaterialTheme.typography.headlineMedium, color = NeonCyan)
                            Text("MP3", style = MaterialTheme.typography.headlineMedium, color = NeonMagenta)
                            Spacer(modifier = Modifier.width(8.dp))
                            Surface(
                                shape = RoundedCornerShape(6.dp),
                                color = StageSurfaceHigh.copy(alpha = 0.85f),
                                border = BorderStroke(1.dp, NeonCyan.copy(alpha = 0.35f)),
                            ) {
                                Text(
                                    text = stringResource(R.string.app_subtitle),
                                    style = MaterialTheme.typography.labelSmall,
                                    color = TextPrimary,
                                    modifier = Modifier.padding(horizontal = 7.dp, vertical = 2.dp),
                                )
                            }
                        }
                        Text(
                            text = stringResource(R.string.label_offline_badge),
                            style = MaterialTheme.typography.labelSmall,
                            color = TextSecondary,
                        )
                    }
                }

                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Surface(
                        shape = RoundedCornerShape(20.dp),
                        color = StageSurface.copy(alpha = 0.85f),
                        border = BorderStroke(
                            1.dp,
                            if (connectedController != null) LaneColors[0].copy(alpha = 0.7f) else StageBorder
                        ),
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.Gamepad,
                                contentDescription = stringResource(R.string.label_controller),
                                tint = if (connectedController != null) LaneColors[0] else TextSecondary,
                                modifier = Modifier.size(16.dp),
                            )
                            Spacer(modifier = Modifier.width(6.dp))
                            Text(
                                text = connectedController ?: "Sentuh / BT",
                                style = MaterialTheme.typography.labelSmall,
                                color = if (connectedController != null) LaneColors[0] else TextSecondary,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                    }

                    Button(
                        onClick = onPickMp3,
                        colors = ButtonDefaults.buttonColors(containerColor = NeonMagenta, contentColor = TextPrimary),
                        shape = RoundedCornerShape(12.dp),
                        contentPadding = PaddingValues(horizontal = 14.dp),
                        modifier = Modifier.height(48.dp).testTag("pick_mp3_button"),
                    ) {
                        Icon(Icons.Rounded.FolderOpen, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(modifier = Modifier.width(6.dp))
                        Text(stringResource(R.string.action_pick_mp3), style = MaterialTheme.typography.labelLarge)
                    }

                    OutlinedButton(
                        onClick = onPickChart,
                        shape = RoundedCornerShape(12.dp),
                        contentPadding = PaddingValues(horizontal = 10.dp),
                        modifier = Modifier.height(48.dp),
                    ) {
                        Text("IMPOR CHART", style = MaterialTheme.typography.labelSmall)
                    }

                    IconButton(
                        onClick = onOpenSettings,
                        modifier = Modifier
                            .clip(CircleShape)
                            .background(StageSurface.copy(alpha = 0.85f))
                            .border(1.dp, StageBorder, CircleShape)
                            .testTag("settings_button"),
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Settings,
                            contentDescription = stringResource(R.string.action_settings),
                            tint = NeonCyan,
                            modifier = Modifier.size(22.dp),
                        )
                    }
                }
            }

            Spacer(modifier = Modifier.height(10.dp))

            // Main Split Landscape Hub
            Row(
                modifier = Modifier.fillMaxWidth().weight(1f),
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                // LEFT: Song Library with Title, Duration, BPM, and Analysis Status
                Surface(
                    shape = RoundedCornerShape(18.dp),
                    color = StageAbyss.copy(alpha = 0.80f),
                    border = BorderStroke(1.dp, StageBorder.copy(alpha = 0.8f)),
                    modifier = Modifier.weight(0.47f).fillMaxHeight(),
                ) {
                    Column(modifier = Modifier.fillMaxSize().padding(10.dp)) {
                        Row(
                            modifier = Modifier.fillMaxWidth().padding(horizontal = 6.dp, vertical = 4.dp),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text(
                                text = "DAFTAR LAGU (${uiState.tracks.size})",
                                style = MaterialTheme.typography.labelLarge,
                                color = TextSecondary,
                            )
                            Text(
                                text = "CACHE AKTIF",
                                style = MaterialTheme.typography.labelSmall,
                                color = LaneColors[0].copy(alpha = 0.9f),
                            )
                        }
                        Spacer(modifier = Modifier.height(4.dp))
                        LazyColumn(
                            modifier = Modifier.fillMaxSize(),
                            verticalArrangement = Arrangement.spacedBy(6.dp),
                        ) {
                            items(uiState.tracks, key = { it.id }) { track ->
                                val isSelected = track.id == selectedTrack?.id
                                val accent = LaneColors[track.accentColorIndex % LaneColors.size]
                                val status = uiState.trackStatuses[track.id] ?: TrackCacheStatus.NOT_ANALYZED
                                val progress = if (uiState.analysis.isAnalyzing && uiState.analysis.targetTrackId == track.id) {
                                    uiState.analysis.progress
                                } else null
                                TrackRowCard(
                                    track = track,
                                    accent = accent,
                                    isSelected = isSelected,
                                    cacheStatus = status,
                                    analysisProgress = progress,
                                    onClick = { onSelectTrack(track.id) },
                                    onDelete = if (!track.isBuiltIn) { { onDeleteTrack(track.id) } } else null,
                                )
                            }
                        }
                    }
                }

                // RIGHT: Track Detail, Status Bar, Progress + Cancel, Difficulty & Play
                Surface(
                    shape = RoundedCornerShape(18.dp),
                    color = StageAbyss.copy(alpha = 0.86f),
                    border = BorderStroke(
                        1.dp,
                        Brush.linearGradient(
                            listOf(NeonCyan.copy(alpha = 0.55f), NeonMagenta.copy(alpha = 0.45f))
                        )
                    ),
                    modifier = Modifier.weight(0.53f).fillMaxHeight(),
                ) {
                    if (selectedTrack != null) {
                        Column(
                            modifier = Modifier.fillMaxSize().padding(14.dp),
                            verticalArrangement = Arrangement.SpaceBetween,
                        ) {
                            // Top: Cover + Title + Duration + Status
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(12.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Box(
                                    modifier = Modifier
                                        .size(76.dp)
                                        .clip(RoundedCornerShape(14.dp))
                                        .border(
                                            1.5.dp,
                                            LaneColors[selectedTrack.accentColorIndex % LaneColors.size],
                                            RoundedCornerShape(14.dp)
                                        )
                                ) {
                                    AsyncImage(
                                        model = R.drawable.img_cover_cyber_drive,
                                        contentDescription = selectedTrack.title,
                                        placeholder = previewCover,
                                        error = previewCover,
                                        contentScale = ContentScale.Crop,
                                        modifier = Modifier.fillMaxSize().aspectRatio(1f),
                                    )
                                }

                                Column(modifier = Modifier.weight(1f)) {
                                    Row(verticalAlignment = Alignment.CenterVertically) {
                                        Text(
                                            text = selectedTrack.title,
                                            style = MaterialTheme.typography.titleLarge.copy(fontSize = 21.sp),
                                            color = TextPrimary,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis,
                                            modifier = Modifier.weight(1f, fill = false),
                                        )
                                        Spacer(modifier = Modifier.width(6.dp))
                                        CacheStatusPill(status = selectedStatus)
                                    }
                                    Text(
                                        text = selectedTrack.artist,
                                        style = MaterialTheme.typography.bodyMedium,
                                        color = TextSecondary,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                    Spacer(modifier = Modifier.height(5.dp))
                                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                        MiniStatChip(
                                            label = "BPM",
                                            value = (uiState.currentChart?.bpm ?: selectedTrack.bpm).toInt().toString(),
                                            accent = NeonCyan,
                                        )
                                        MiniStatChip(
                                            label = "DURASI",
                                            value = formatDurationMs(selectedTrack.durationMs),
                                            accent = TextSecondary,
                                        )
                                        MiniStatChip(
                                            label = "NOTE",
                                            value = uiState.currentChart?.notes?.size?.toString() ?: "—",
                                            accent = NeonMagenta,
                                        )
                                    }
                                }
                            }

                            // Middle: Live Inline Progress + Cancel Bar when analyzing, OR Difficulty & High Score
                            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                AnimatedVisibility(visible = uiState.analysis.isAnalyzing) {
                                    Surface(
                                        shape = RoundedCornerShape(12.dp),
                                        color = StageSurfaceHigh.copy(alpha = 0.94f),
                                        border = BorderStroke(1.2.dp, NeonCyan.copy(alpha = 0.7f)),
                                        modifier = Modifier.fillMaxWidth(),
                                    ) {
                                        Column(modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp)) {
                                            Row(
                                                modifier = Modifier.fillMaxWidth(),
                                                horizontalArrangement = Arrangement.SpaceBetween,
                                                verticalAlignment = Alignment.CenterVertically,
                                            ) {
                                                Row(
                                                    verticalAlignment = Alignment.CenterVertically,
                                                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                                                    modifier = Modifier.weight(1f),
                                                ) {
                                                    Icon(
                                                        imageVector = Icons.Rounded.AutoGraph,
                                                        contentDescription = null,
                                                        tint = NeonCyan,
                                                        modifier = Modifier.size(16.dp),
                                                    )
                                                    Text(
                                                        text = "${uiState.analysis.stageText} (${(uiState.analysis.progress * 100).toInt()}%)",
                                                        style = MaterialTheme.typography.labelSmall,
                                                        color = TextPrimary,
                                                        maxLines = 1,
                                                        overflow = TextOverflow.Ellipsis,
                                                    )
                                                }
                                                OutlinedButton(
                                                    onClick = onCancelAnalysis,
                                                    shape = RoundedCornerShape(8.dp),
                                                    border = BorderStroke(1.dp, LaneColors[1].copy(alpha = 0.8f)),
                                                    contentPadding = PaddingValues(horizontal = 10.dp),
                                                    modifier = Modifier.height(48.dp).testTag("cancel_analysis_button"),
                                                ) {
                                                    Icon(
                                                        imageVector = Icons.Rounded.Close,
                                                        contentDescription = stringResource(R.string.action_cancel_analysis),
                                                        tint = LaneColors[1],
                                                        modifier = Modifier.size(16.dp),
                                                    )
                                                    Spacer(Modifier.width(4.dp))
                                                    Text(
                                                        text = "Batal",
                                                        style = MaterialTheme.typography.labelSmall,
                                                        color = LaneColors[1],
                                                    )
                                                }
                                            }
                                            Spacer(modifier = Modifier.height(6.dp))
                                            LinearProgressIndicator(
                                                progress = { uiState.analysis.progress },
                                                color = NeonCyan,
                                                trackColor = StageObsidian,
                                                modifier = Modifier
                                                    .fillMaxWidth()
                                                    .height(7.dp)
                                                    .clip(RoundedCornerShape(4.dp)),
                                            )
                                        }
                                    }
                                }

                                // Difficulty Selector
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                                ) {
                                    Difficulty.entries.forEach { diff ->
                                        val isSelected = diff == uiState.selectedDifficulty
                                        val color = difficultyColor(diff)
                                        Surface(
                                            shape = RoundedCornerShape(10.dp),
                                            color = if (isSelected) color.copy(alpha = 0.24f) else StageSurface,
                                            border = BorderStroke(
                                                if (isSelected) 1.8.dp else 1.dp,
                                                if (isSelected) color else StageBorder
                                            ),
                                            modifier = Modifier
                                                .weight(1f)
                                                .height(48.dp)
                                                .clip(RoundedCornerShape(10.dp))
                                                .clickable { onSelectDifficulty(diff) }
                                                .testTag("diff_${diff.name.lowercase()}"),
                                        ) {
                                            Column(
                                                horizontalAlignment = Alignment.CenterHorizontally,
                                                verticalArrangement = Arrangement.Center,
                                            ) {
                                                Text(
                                                    text = diff.displayName,
                                                    style = MaterialTheme.typography.labelLarge.copy(fontSize = 11.sp),
                                                    color = if (isSelected) color else TextSecondary,
                                                )
                                                Text(
                                                    text = "${diff.maxLaneIndex + 1} jalur",
                                                    style = MaterialTheme.typography.labelSmall.copy(fontSize = 9.sp),
                                                    color = if (isSelected) TextPrimary else TextMuted,
                                                )
                                            }
                                        }
                                    }
                                }

                                // High Score Card
                                Surface(
                                    shape = RoundedCornerShape(12.dp),
                                    color = StageSurface.copy(alpha = 0.9f),
                                    border = BorderStroke(1.dp, StageBorder),
                                    modifier = Modifier.fillMaxWidth(),
                                ) {
                                    Row(
                                        modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 8.dp),
                                        horizontalArrangement = Arrangement.SpaceBetween,
                                        verticalAlignment = Alignment.CenterVertically,
                                    ) {
                                        Column {
                                            Text(stringResource(R.string.label_high_score), style = MaterialTheme.typography.labelSmall, color = TextSecondary)
                                            Text(
                                                text = "%,d".format(uiState.currentRecord.highScore),
                                                style = MaterialTheme.typography.titleLarge.copy(fontWeight = FontWeight.Bold),
                                                color = NeonGold,
                                            )
                                        }
                                        Row(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
                                            Column(horizontalAlignment = Alignment.End) {
                                                Text("AKURASI", style = MaterialTheme.typography.labelSmall, color = TextSecondary)
                                                Text(
                                                    text = if (uiState.currentRecord.playCount > 0) "%.1f%%".format(uiState.currentRecord.bestAccuracy) else "-",
                                                    style = MaterialTheme.typography.titleMedium,
                                                    color = NeonCyan,
                                                )
                                            }
                                            Column(horizontalAlignment = Alignment.End) {
                                                Text("COMBO", style = MaterialTheme.typography.labelSmall, color = TextSecondary)
                                                Text(
                                                    text = if (uiState.currentRecord.playCount > 0) "${uiState.currentRecord.bestCombo}x" else "-",
                                                    style = MaterialTheme.typography.titleMedium,
                                                    color = LaneColors[0],
                                                )
                                            }
                                            Surface(
                                                shape = CircleShape,
                                                color = StageSurfaceHigh,
                                                border = BorderStroke(1.5.dp, rankColor(uiState.currentRecord.bestRank)),
                                                modifier = Modifier.size(36.dp),
                                            ) {
                                                Box(contentAlignment = Alignment.Center) {
                                                    Text(
                                                        text = uiState.currentRecord.bestRank,
                                                        style = MaterialTheme.typography.labelLarge,
                                                        color = rankColor(uiState.currentRecord.bestRank),
                                                    )
                                                }
                                            }
                                        }
                                    }
                                }
                            }

                            // Bottom Actions: Chart Editor, Re-Scan, Play / Cancel
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                OutlinedButton(
                                    onClick = onEditChart,
                                    enabled = !isSelectedAnalyzing,
                                    shape = RoundedCornerShape(12.dp),
                                    border = BorderStroke(1.dp, NeonCyan.copy(alpha = 0.65f)),
                                    contentPadding = PaddingValues(horizontal = 10.dp),
                                    modifier = Modifier.height(50.dp).testTag("edit_chart_button"),
                                ) {
                                    Icon(Icons.Rounded.EditNote, null, tint = NeonCyan, modifier = Modifier.size(18.dp))
                                    Spacer(Modifier.width(4.dp))
                                    Text("Chart", color = NeonCyan, style = MaterialTheme.typography.labelLarge.copy(fontSize = 11.sp))
                                }

                                OutlinedButton(
                                    onClick = onOpenDebug,
                                    enabled = !isSelectedAnalyzing,
                                    shape = RoundedCornerShape(12.dp),
                                    border = BorderStroke(1.dp, NeonGold.copy(alpha = 0.65f)),
                                    contentPadding = PaddingValues(horizontal = 10.dp),
                                    modifier = Modifier.height(50.dp).testTag("debug_audio_button"),
                                ) {
                                    Icon(Icons.Rounded.AutoGraph, null, tint = NeonGold, modifier = Modifier.size(18.dp))
                                    Spacer(Modifier.width(4.dp))
                                    Text("Debug", color = NeonGold, style = MaterialTheme.typography.labelLarge.copy(fontSize = 11.sp))
                                }

                                OutlinedButton(
                                    onClick = onReanalyze,
                                    enabled = !uiState.analysis.isAnalyzing,
                                    shape = RoundedCornerShape(12.dp),
                                    border = BorderStroke(1.dp, StageBorder),
                                    contentPadding = PaddingValues(horizontal = 10.dp),
                                    modifier = Modifier.height(50.dp).testTag("reanalyze_button"),
                                ) {
                                    Icon(Icons.Rounded.Refresh, stringResource(R.string.action_reanalyze), tint = TextSecondary, modifier = Modifier.size(18.dp))
                                    Spacer(Modifier.width(4.dp))
                                    Text("Scan", color = TextSecondary, style = MaterialTheme.typography.labelLarge.copy(fontSize = 11.sp))
                                }

                                Button(
                                    onClick = onPlay,
                                    enabled = !isSelectedAnalyzing,
                                    colors = ButtonDefaults.buttonColors(
                                        containerColor = if (isChartReady) LaneColors[0] else NeonCyan,
                                        contentColor = StageObsidian,
                                    ),
                                    shape = RoundedCornerShape(12.dp),
                                    modifier = Modifier.weight(1f).height(50.dp).testTag("play_button"),
                                ) {
                                    Icon(Icons.Rounded.PlayArrow, null, modifier = Modifier.size(24.dp))
                                    Spacer(Modifier.width(4.dp))
                                    Text(
                                        text = when {
                                            isSelectedAnalyzing -> "ANALISIS..."
                                            isChartReady -> stringResource(R.string.action_play)
                                            else -> "ANALISIS & MAIN"
                                        },
                                        style = MaterialTheme.typography.labelLarge.copy(fontSize = 14.sp),
                                    )
                                }
                            }
                        }
                    } else {
                        Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                            Text("Pilih atau impor file MP3 untuk mulai bermain", color = TextSecondary)
                        }
                    }
                }
            }

            AnimatedVisibility(
                visible = uiState.statusMessage != null,
                enter = fadeIn(),
                exit = fadeOut(),
            ) {
                Surface(
                    shape = RoundedCornerShape(10.dp),
                    color = StageSurfaceHigh.copy(alpha = 0.94f),
                    border = BorderStroke(1.dp, NeonCyan.copy(alpha = 0.5f)),
                    modifier = Modifier.fillMaxWidth().padding(top = 6.dp),
                ) {
                    Text(
                        text = uiState.statusMessage.orEmpty(),
                        style = MaterialTheme.typography.labelMedium,
                        color = NeonCyan,
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
                    )
                }
            }
        }
    }
}

@Composable
private fun CacheStatusPill(status: TrackCacheStatus) {
    val (label, color) = when (status) {
        TrackCacheStatus.READY_CUSTOM -> "KUSTOM" to NeonGold
        TrackCacheStatus.READY_CACHED -> "SIAP" to LaneColors[0]
        TrackCacheStatus.ANALYZING -> "SCAN..." to NeonCyan
        TrackCacheStatus.NOT_ANALYZED -> "BELUM" to TextMuted
    }
    Surface(
        shape = RoundedCornerShape(6.dp),
        color = color.copy(alpha = 0.16f),
        border = BorderStroke(1.dp, color.copy(alpha = 0.65f)),
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(3.dp),
            modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp),
        ) {
            if (status == TrackCacheStatus.READY_CACHED || status == TrackCacheStatus.READY_CUSTOM) {
                Icon(Icons.Rounded.CheckCircle, contentDescription = null, tint = color, modifier = Modifier.size(11.dp))
            }
            Text(text = label, style = MaterialTheme.typography.labelSmall.copy(fontSize = 9.sp), color = color)
        }
    }
}

@Composable
private fun TrackRowCard(
    track: TrackInfo,
    accent: Color,
    isSelected: Boolean,
    cacheStatus: TrackCacheStatus,
    analysisProgress: Float?,
    onClick: () -> Unit,
    onDelete: (() -> Unit)?,
) {
    Surface(
        shape = RoundedCornerShape(12.dp),
        color = if (isSelected) StageSurfaceHigh else StageSurface.copy(alpha = 0.72f),
        border = BorderStroke(
            if (isSelected) 1.5.dp else 1.dp,
            if (isSelected) accent else StageBorder.copy(alpha = 0.6f),
        ),
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(12.dp))
            .clickable(onClick = onClick)
            .testTag("track_card_${track.id}"),
    ) {
        Column(modifier = Modifier.fillMaxWidth().padding(horizontal = 10.dp, vertical = 8.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Box(
                    modifier = Modifier
                        .size(34.dp)
                        .clip(RoundedCornerShape(9.dp))
                        .background(accent.copy(alpha = 0.18f))
                        .border(1.dp, accent.copy(alpha = 0.6f), RoundedCornerShape(9.dp)),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(Icons.Rounded.MusicNote, contentDescription = null, tint = accent, modifier = Modifier.size(18.dp))
                }
                Spacer(modifier = Modifier.width(10.dp))
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = track.title,
                        style = MaterialTheme.typography.titleMedium,
                        color = TextPrimary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Text(
                        text = "${formatDurationMs(track.durationMs)} • ${track.bpm.toInt()} BPM",
                        style = MaterialTheme.typography.labelSmall,
                        color = TextSecondary,
                        maxLines = 1,
                    )
                }
                CacheStatusPill(status = cacheStatus)
                if (onDelete != null) {
                    IconButton(onClick = onDelete) {
                        Icon(Icons.Rounded.DeleteOutline, contentDescription = "Hapus lagu", tint = TextMuted, modifier = Modifier.size(18.dp))
                    }
                }
            }
            if (analysisProgress != null) {
                Spacer(modifier = Modifier.height(6.dp))
                LinearProgressIndicator(
                    progress = { analysisProgress },
                    color = NeonCyan,
                    trackColor = StageObsidian,
                    modifier = Modifier.fillMaxWidth().height(4.dp).clip(RoundedCornerShape(2.dp)),
                )
            }
        }
    }
}

@Composable
private fun MiniStatChip(label: String, value: String, accent: Color) {
    Surface(
        shape = RoundedCornerShape(8.dp),
        color = StageSurfaceHigh,
        border = BorderStroke(1.dp, accent.copy(alpha = 0.45f)),
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            Text(text = label, style = MaterialTheme.typography.labelSmall, color = TextMuted)
            Text(text = value, style = MaterialTheme.typography.labelMedium, color = accent)
        }
    }
}

fun difficultyColor(difficulty: Difficulty): Color = when (difficulty) {
    Difficulty.EASY -> DiffEasy
    Difficulty.NORMAL -> DiffNormal
    Difficulty.HARD -> DiffHard
    Difficulty.EXPERT -> DiffExpert
}

fun rankColor(rank: String): Color = when (rank) {
    "S+" -> NeonCyan
    "S" -> NeonGold
    "A" -> LaneColors[0]
    "B" -> LaneColors[3]
    "C" -> LaneColors[4]
    "D" -> LaneColors[1]
    else -> TextMuted
}

fun formatDurationMs(ms: Long): String {
    val totalSec = (ms / 1000L).coerceAtLeast(0L)
    val min = totalSec / 60L
    val sec = totalSec % 60L
    return "%d:%02d".format(min, sec)
}
