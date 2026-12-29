package com.example

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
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
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.AutoFixHigh
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Save
import androidx.compose.material.icons.rounded.Undo
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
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
import kotlin.math.abs
import kotlin.math.roundToLong

/**
 * Editor Chart 5 jalur interaktif untuk menyempurnakan hasil analisis beat otomatis:
 * - Grid horizontal berdasar BPM & waveform energi asli
 * - Ketuk kotak untuk tambah atau hapus note
 * - Pilihan Snap (1/1, 1/2, 1/4 beat)
 * - Live preview audio + playhead bergerak
 * - Undo, Regenerate Otomatis, dan Simpan Offline (JSON)
 */
@Composable
fun ChartEditorScreen(
    chart: NoteChart,
    trackTitle: String,
    audioEngine: AudioEngine,
    onTogglePlay: () -> Boolean,
    onSeek: (Long) -> Unit,
    onRegenerate: () -> NoteChart?,
    onSaveChart: (NoteChart) -> Unit,
    onBack: () -> Unit,
) {
    BackHandler { onBack() }

    val notes = remember(chart) {
        mutableStateListOf<Note>().apply { addAll(chart.notes) }
    }
    val undoStack = remember { mutableListOf<List<Note>>() }
    var snapDivisor by remember { mutableIntStateOf(2) } // 1, 2, atau 4 per beat
    var isPlaying by remember { mutableStateOf(false) }
    var playheadMs by remember { mutableLongStateOf(0L) }
    var savedBanner by remember { mutableStateOf(false) }
    var nextNoteId by remember(chart) {
        mutableLongStateOf((chart.notes.maxOfOrNull { it.id } ?: 0L) + 1L)
    }

    val scrollState = rememberScrollState()
    val pxPerSecond = with(LocalDensity.current) { 128.dp.toPx() }
    val totalSeconds = (chart.durationMs / 1000f).coerceAtLeast(15f)
    val timelineWidthDp = (totalSeconds * 128f).dp
    val beatMs = (60_000f / chart.bpm.coerceAtLeast(60f)).coerceIn(300f, 900f)
    val snapStepMs = (beatMs / snapDivisor).coerceAtLeast(60f)

    // Update playhead halus saat preview lagu diputar
    LaunchedEffect(isPlaying) {
        while (isPlaying) {
            withFrameNanos {
                if (audioEngine.isPlaying()) {
                    playheadMs = audioEngine.getPositionMs()
                } else {
                    isPlaying = false
                }
            }
        }
    }

    fun pushUndo() {
        undoStack.add(notes.toList())
        if (undoStack.size > 30) undoStack.removeAt(0)
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(StageObsidian)
            .windowInsetsPadding(WindowInsets.safeDrawing)
            .padding(horizontal = 14.dp, vertical = 10.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        // Top Toolbar
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                IconButton(
                    onClick = onBack,
                    modifier = Modifier.testTag("editor_back_button"),
                ) {
                    Icon(
                        imageVector = Icons.AutoMirrored.Rounded.ArrowBack,
                        contentDescription = stringResource(R.string.action_back),
                        tint = TextPrimary,
                    )
                }
                Column {
                    Text(
                        text = "${stringResource(R.string.label_editor_title)} • $trackTitle",
                        style = MaterialTheme.typography.titleMedium,
                        color = NeonCyan,
                    )
                    Text(
                        text = "${chart.bpm.toInt()} BPM • ${chart.difficulty.displayName} • ${notes.size} note • ${stringResource(R.string.label_editor_hint)}",
                        style = MaterialTheme.typography.labelSmall,
                        color = TextSecondary,
                    )
                }
            }

            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                // Snap Beat Selector
                listOf(1, 2, 4).forEach { div ->
                    val selected = snapDivisor == div
                    Surface(
                        shape = RoundedCornerShape(8.dp),
                        color = if (selected) NeonCyan.copy(alpha = 0.22f) else StageSurface,
                        border = BorderStroke(1.dp, if (selected) NeonCyan else StageBorder),
                        modifier = Modifier
                            .height(48.dp)
                            .clip(RoundedCornerShape(8.dp))
                            .clickable { snapDivisor = div },
                    ) {
                        Box(contentAlignment = Alignment.Center, modifier = Modifier.padding(horizontal = 10.dp)) {
                            Text(
                                text = "1/$div",
                                style = MaterialTheme.typography.labelMedium,
                                color = if (selected) NeonCyan else TextSecondary,
                            )
                        }
                    }
                }

                IconButton(
                    onClick = {
                        if (undoStack.isNotEmpty()) {
                            val prev = undoStack.removeAt(undoStack.lastIndex)
                            notes.clear()
                            notes.addAll(prev)
                        }
                    },
                    enabled = undoStack.isNotEmpty(),
                ) {
                    Icon(
                        Icons.Rounded.Undo,
                        contentDescription = stringResource(R.string.action_undo),
                        tint = if (undoStack.isNotEmpty()) TextPrimary else TextSecondary.copy(alpha = 0.4f),
                    )
                }

                OutlinedButton(
                    onClick = {
                        val regen = onRegenerate()
                        if (regen != null) {
                            pushUndo()
                            notes.clear()
                            notes.addAll(regen.notes)
                        }
                    },
                    shape = RoundedCornerShape(10.dp),
                    contentPadding = PaddingValues(horizontal = 10.dp),
                    modifier = Modifier.height(48.dp),
                ) {
                    Icon(Icons.Rounded.AutoFixHigh, null, tint = NeonGold, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(4.dp))
                    Text("Auto", color = NeonGold, style = MaterialTheme.typography.labelLarge.copy(fontSize = 11.sp))
                }

                Button(
                    onClick = {
                        val sorted = notes.sortedWith(compareBy<Note> { it.timeMs }.thenBy { it.lane })
                        onSaveChart(chart.copy(notes = sorted, isCustomEdited = true))
                        savedBanner = true
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = NeonCyan, contentColor = StageObsidian),
                    shape = RoundedCornerShape(10.dp),
                    contentPadding = PaddingValues(horizontal = 12.dp),
                    modifier = Modifier.height(48.dp).testTag("editor_save_button"),
                ) {
                    Icon(Icons.Rounded.Save, null, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(4.dp))
                    Text(
                        text = if (savedBanner) "Tersimpan" else stringResource(R.string.action_save),
                        style = MaterialTheme.typography.labelLarge.copy(fontSize = 11.sp),
                    )
                }
            }
        }

        // Main Timeline Grid + Lane Labels
        Surface(
            shape = RoundedCornerShape(16.dp),
            color = StageAbyss,
            border = BorderStroke(1.dp, StageBorder),
            modifier = Modifier.fillMaxWidth().weight(1f),
        ) {
            Row(modifier = Modifier.fillMaxSize()) {
                // Left Fixed 5-Lane Labels
                Column(
                    modifier = Modifier
                        .width(68.dp)
                        .fillMaxHeight()
                        .background(StageSurface)
                        .padding(top = 34.dp),
                ) {
                    val laneNames = listOf("HIJAU", "MERAH", "KUNING", "BIRU", "ORANYE")
                    for (lane in 0 until NoteChart.LANE_COUNT) {
                        Box(
                            contentAlignment = Alignment.Center,
                            modifier = Modifier
                                .fillMaxWidth()
                                .weight(1f)
                                .padding(horizontal = 6.dp, vertical = 3.dp)
                                .clip(RoundedCornerShape(8.dp))
                                .background(LaneColors[lane].copy(alpha = 0.16f)),
                        ) {
                            Text(
                                text = laneNames[lane],
                                style = MaterialTheme.typography.labelSmall.copy(fontSize = 9.sp),
                                color = LaneColors[lane],
                            )
                        }
                    }
                }

                // Right Scrollable Waveform + Beat Grid Canvas
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxHeight()
                        .horizontalScroll(scrollState),
                ) {
                    Canvas(
                        modifier = Modifier
                            .width(timelineWidthDp)
                            .fillMaxHeight()
                            .pointerInput(snapStepMs, chart.durationMs) {
                                detectTapGestures { offset ->
                                    val headerH = 34.dp.toPx()
                                    val tappedMs = ((offset.x / pxPerSecond) * 1000f)
                                        .toLong()
                                        .coerceIn(0L, chart.durationMs)

                                    if (offset.y <= headerH) {
                                        // Tap ruler atas -> lompat playhead
                                        playheadMs = tappedMs
                                        onSeek(tappedMs)
                                        return@detectTapGestures
                                    }

                                    val gridH = (size.height - headerH).coerceAtLeast(1f)
                                    val lane = (((offset.y - headerH) / gridH) * NoteChart.LANE_COUNT)
                                        .toInt()
                                        .coerceIn(0, NoteChart.LANE_COUNT - 1)

                                    val anchor = chart.beatGridMs.firstOrNull() ?: 0L
                                    val snappedMs = (
                                        ((tappedMs - anchor) / snapStepMs).roundToLong() * snapStepMs + anchor
                                        ).toLong().coerceIn(200L, chart.durationMs)

                                    val matchTolerance = (snapStepMs * 0.48f).toLong().coerceAtLeast(45L)
                                    val existingIdx = notes.indexOfFirst {
                                        it.lane == lane && abs(it.timeMs - snappedMs) <= matchTolerance
                                    }

                                    pushUndo()
                                    if (existingIdx >= 0) {
                                        notes.removeAt(existingIdx)
                                    } else {
                                        notes.add(
                                            Note(
                                                id = nextNoteId++,
                                                timeMs = snappedMs,
                                                lane = lane,
                                                durationMs = 0L,
                                                energy = 0.85f,
                                                isUserEdited = true,
                                            )
                                        )
                                    }
                                }
                            }
                    ) {
                        val headerH = 34.dp.toPx()
                        val gridH = (size.height - headerH).coerceAtLeast(1f)
                        val laneH = gridH / NoteChart.LANE_COUNT

                        // Ruler atas
                        drawRect(
                            color = StageSurfaceHigh,
                            topLeft = Offset.Zero,
                            size = Size(size.width, headerH),
                        )

                        // Background 5 baris jalur
                        for (lane in 0 until NoteChart.LANE_COUNT) {
                            val y = headerH + lane * laneH
                            drawRect(
                                color = if (lane % 2 == 0) StageAbyss else StageSurface.copy(alpha = 0.45f),
                                topLeft = Offset(0f, y),
                                size = Size(size.width, laneH),
                            )
                            drawLine(
                                color = StageBorder.copy(alpha = 0.55f),
                                start = Offset(0f, y),
                                end = Offset(size.width, y),
                                strokeWidth = 1f,
                            )
                        }

                        // Waveform energi audio di belakang grid
                        val peaks = chart.waveformPeaks
                        if (peaks.isNotEmpty()) {
                            val barStepX = size.width / peaks.size
                            val midY = headerH + gridH * 0.5f
                            for (i in peaks.indices) {
                                val amp = peaks[i].coerceIn(0f, 1f) * (gridH * 0.44f)
                                val x = i * barStepX
                                drawLine(
                                    color = NeonCyan.copy(alpha = 0.14f),
                                    start = Offset(x, midY - amp),
                                    end = Offset(x, midY + amp),
                                    strokeWidth = (barStepX * 0.65f).coerceAtLeast(1.5f),
                                )
                            }
                        }

                        // Garis beat dan subdivisi snap
                        val beats = chart.beatGridMs
                        if (beats.isNotEmpty()) {
                            for (idx in beats.indices) {
                                val bt = beats[idx]
                                val bx = (bt / 1000f) * pxPerSecond
                                val isMeasure = idx % 4 == 0
                                drawLine(
                                    color = if (isMeasure) NeonCyan.copy(alpha = 0.55f) else Color.White.copy(alpha = 0.18f),
                                    start = Offset(bx, if (isMeasure) 0f else headerH),
                                    end = Offset(bx, size.height),
                                    strokeWidth = if (isMeasure) 2.2f else 1f,
                                )
                                if (snapDivisor > 1) {
                                    for (s in 1 until snapDivisor) {
                                        val subX = ((bt + s * snapStepMs) / 1000f) * pxPerSecond
                                        drawLine(
                                            color = Color.White.copy(alpha = 0.07f),
                                            start = Offset(subX, headerH),
                                            end = Offset(subX, size.height),
                                            strokeWidth = 0.8f,
                                        )
                                    }
                                }
                            }
                        }

                        // Gambar semua note di chart
                        for (n in notes) {
                            val nx = (n.timeMs / 1000f) * pxPerSecond
                            val ny = headerH + n.lane * laneH + laneH * 0.5f
                            val col = LaneColors[n.lane]
                            if (n.durationMs > 120L) {
                                val w = (n.durationMs / 1000f) * pxPerSecond
                                drawRoundRect(
                                    color = col.copy(alpha = 0.45f),
                                    topLeft = Offset(nx, ny - laneH * 0.16f),
                                    size = Size(w, laneH * 0.32f),
                                    cornerRadius = CornerRadius(6f, 6f),
                                )
                            }
                            drawCircle(
                                color = col,
                                radius = (laneH * 0.34f).coerceAtMost(20f),
                                center = Offset(nx, ny),
                            )
                            drawCircle(
                                color = Color.White,
                                radius = (laneH * 0.15f).coerceAtMost(8f),
                                center = Offset(nx, ny),
                            )
                        }

                        // Playhead merah-magenta
                        val px = (playheadMs / 1000f) * pxPerSecond
                        drawLine(
                            color = NeonMagenta,
                            start = Offset(px, 0f),
                            end = Offset(px, size.height),
                            strokeWidth = 3.5f,
                        )
                    }
                }
            }
        }

        // Bottom Transport Bar
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Button(
                onClick = { isPlaying = onTogglePlay() },
                colors = ButtonDefaults.buttonColors(
                    containerColor = if (isPlaying) NeonMagenta else NeonCyan,
                    contentColor = if (isPlaying) TextPrimary else StageObsidian,
                ),
                shape = RoundedCornerShape(12.dp),
                modifier = Modifier.height(48.dp).testTag("editor_play_button"),
            ) {
                Icon(
                    imageVector = if (isPlaying) Icons.Rounded.Pause else Icons.Rounded.PlayArrow,
                    contentDescription = null,
                    modifier = Modifier.size(20.dp),
                )
                Spacer(Modifier.width(6.dp))
                Text(
                    text = if (isPlaying) "Jeda" else "Putar Preview",
                    style = MaterialTheme.typography.labelLarge,
                )
            }

            Text(
                text = "${formatDurationMs(playheadMs)} / ${formatDurationMs(chart.durationMs)}",
                style = MaterialTheme.typography.labelMedium,
                color = NeonCyan,
            )

            Spacer(modifier = Modifier.weight(1f))

            Text(
                text = "Ketuk ruler atas untuk pindah posisi lagu • Snap 1/$snapDivisor beat",
                style = MaterialTheme.typography.labelSmall,
                color = TextSecondary,
            )
        }
    }
}
