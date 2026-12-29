package com.example

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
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
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Refresh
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
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableLongStateOf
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
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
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
import com.example.ui.theme.TextMuted
import com.example.ui.theme.TextPrimary
import com.example.ui.theme.TextSecondary
import kotlin.math.abs
import kotlin.math.ln
import kotlin.math.max
import kotlin.math.min

/**
 * Mode Debug Audio — Visualisasi menyeluruh alur Audio -> Deteksi Melodi -> Note Chart:
 * 1. Waveform audio seluruh lagu.
 * 2. Spektrogram log 24-pita (80 Hz – 4 kHz) + kontur pitch/melodi utama.
 * 3. Marker timestamp onset (MELODY / SECONDARY / DRUM).
 * 4. Strip 5-jalur NoteChart & sustain bar yang benar-benar dimainkan.
 * 5. Kurva tingkat keyakinan deteksi + laporan validasi per segmen (Intro/Verse/Reff/Interlude/Outro).
 */
@Composable
fun AudioDebugScreen(
    trackTitle: String,
    chart: NoteChart,
    debugData: AudioDebugData?,
    audioEngine: AudioEngine,
    onTogglePlay: () -> Boolean,
    onSeek: (Long) -> Unit,
    onReanalyze: () -> Unit,
    onBack: () -> Unit,
) {
    BackHandler { onBack() }

    val totalDurationMs = (debugData?.durationMs ?: chart.durationMs).coerceAtLeast(1000L)
    var isPlaying by remember { mutableStateOf(audioEngine.isPlaying()) }
    var playheadMs by remember { mutableLongStateOf(audioEngine.getPositionMs()) }
    var zoomWindowSec by remember { mutableStateOf<Int?>(null) } // null = FULL song
    var scrollFraction by remember { mutableFloatStateOf(0f) }
    var showSyncTable by remember { mutableStateOf(false) }

    val windowMs = when (zoomWindowSec) {
        null -> totalDurationMs
        else -> (zoomWindowSec!! * 1000L).coerceAtMost(totalDurationMs)
    }
    val maxStartMs = (totalDurationMs - windowMs).coerceAtLeast(0L)
    val viewStartMs = (maxStartMs * scrollFraction).toLong()
    val viewEndMs = (viewStartMs + windowMs).coerceAtMost(totalDurationMs)

    val report = remember(chart, debugData) {
        debugData?.validation ?: ChartValidator.validate(
            chart = chart,
            analysis = AnalysisResult(
                bpm = chart.bpm,
                durationMs = chart.durationMs,
                onsets = debugData?.onsets ?: emptyList(),
                beatGridMs = chart.beatGridMs,
                waveformPeaks = chart.waveformPeaks,
            ),
        )
    }

    LaunchedEffect(isPlaying) {
        while (isPlaying) {
            withFrameNanos {
                val pos = audioEngine.getPositionMs()
                playheadMs = pos
                if (!audioEngine.isPlaying()) {
                    isPlaying = false
                }
                if (zoomWindowSec != null && maxStartMs > 0L) {
                    if (pos > viewEndMs - windowMs / 6 || pos < viewStartMs) {
                        scrollFraction = ((pos - windowMs / 4).toFloat() / maxStartMs).coerceIn(0f, 1f)
                    }
                }
            }
        }
    }

    DisposableEffect(Unit) {
        onDispose {
            audioEngine.pause()
        }
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(StageObsidian)
            .windowInsetsPadding(WindowInsets.safeDrawing)
            .padding(horizontal = 12.dp, vertical = 8.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        // Top Header Controls
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            IconButton(
                onClick = onBack,
                modifier = Modifier
                    .clip(CircleShape)
                    .background(StageSurface)
                    .testTag("debug_back_button"),
            ) {
                Icon(
                    imageVector = Icons.AutoMirrored.Rounded.ArrowBack,
                    contentDescription = "Kembali",
                    tint = TextPrimary,
                )
            }

            Column(modifier = Modifier.weight(1f)) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text(
                        text = "MODE DEBUG AUDIO",
                        style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Bold),
                        color = NeonCyan,
                    )
                    Surface(
                        shape = RoundedCornerShape(6.dp),
                        color = StageSurfaceHigh,
                        border = BorderStroke(1.dp, NeonMagenta.copy(alpha = 0.55f)),
                    ) {
                        Text(
                            text = "${chart.difficulty.displayName} • ${chart.bpm.toInt()} BPM",
                            style = MaterialTheme.typography.labelSmall.copy(fontSize = 9.sp),
                            color = TextPrimary,
                            modifier = Modifier.padding(horizontal = 6.dp, vertical = 1.dp),
                        )
                    }
                }
                Text(
                    text = "$trackTitle  (${formatDurationMs(playheadMs)} / ${formatDurationMs(totalDurationMs)})",
                    style = MaterialTheme.typography.titleSmall,
                    color = TextPrimary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }

            // Toggle GRAFIK vs TABEL SINKRON
            Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                listOf(false to "GRAFIK", true to "TABEL").forEach { (isTable, label) ->
                    val selected = showSyncTable == isTable
                    Surface(
                        shape = RoundedCornerShape(8.dp),
                        color = if (selected) NeonGold.copy(alpha = 0.22f) else StageSurface,
                        border = BorderStroke(1.dp, if (selected) NeonGold else StageBorder),
                        modifier = Modifier
                            .height(48.dp)
                            .clip(RoundedCornerShape(8.dp))
                            .clickable { showSyncTable = isTable }
                            .padding(horizontal = 10.dp)
                            .testTag(if (isTable) "debug_table_tab" else "debug_chart_tab"),
                    ) {
                        Box(contentAlignment = Alignment.Center) {
                            Text(
                                text = label,
                                style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Bold),
                                color = if (selected) NeonGold else TextSecondary,
                            )
                        }
                    }
                }
            }

            // Zoom buttons (only relevant in chart mode)
            if (!showSyncTable) {
                Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    listOf(null to "FULL", 20 to "20s", 8 to "8s").forEach { (sec, label) ->
                        val selected = zoomWindowSec == sec
                        Surface(
                            shape = RoundedCornerShape(8.dp),
                            color = if (selected) NeonCyan.copy(alpha = 0.22f) else StageSurface,
                            border = BorderStroke(1.dp, if (selected) NeonCyan else StageBorder),
                            modifier = Modifier
                                .height(48.dp)
                                .clip(RoundedCornerShape(8.dp))
                                .clickable {
                                    zoomWindowSec = sec
                                    if (sec != null && maxStartMs > 0L) {
                                        scrollFraction = (playheadMs.toFloat() / totalDurationMs).coerceIn(0f, 1f)
                                    } else {
                                        scrollFraction = 0f
                                    }
                                }
                                .padding(horizontal = 10.dp),
                        ) {
                            Box(contentAlignment = Alignment.Center) {
                                Text(
                                    text = label,
                                    style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Bold),
                                    color = if (selected) NeonCyan else TextSecondary,
                                )
                            }
                        }
                    }
                }
            }

            IconButton(
                onClick = {
                    val nowPlaying = onTogglePlay()
                    isPlaying = nowPlaying
                    playheadMs = audioEngine.getPositionMs()
                },
                modifier = Modifier
                    .clip(CircleShape)
                    .background(if (isPlaying) NeonMagenta else LaneColors[0])
                    .testTag("debug_play_button"),
            ) {
                Icon(
                    imageVector = if (isPlaying) Icons.Rounded.Pause else Icons.Rounded.PlayArrow,
                    contentDescription = if (isPlaying) "Jeda" else "Putar",
                    tint = StageObsidian,
                )
            }

            OutlinedButton(
                onClick = onReanalyze,
                shape = RoundedCornerShape(10.dp),
                border = BorderStroke(1.dp, StageBorder),
                contentPadding = PaddingValues(horizontal = 10.dp),
                modifier = Modifier.height(48.dp).testTag("debug_rescan_button"),
            ) {
                Icon(Icons.Rounded.Refresh, contentDescription = null, tint = TextSecondary, modifier = Modifier.size(16.dp))
                Spacer(Modifier.width(4.dp))
                Text("Scan", style = MaterialTheme.typography.labelSmall, color = TextSecondary)
            }
        }

        // Live Lead Melody Priority Telemetry Bar (mengikuti playhead)
        val activeSeg = remember(debugData?.activitySegments, playheadMs) {
            val segs = debugData?.activitySegments ?: emptyList()
            segs.firstOrNull { playheadMs >= it.startMs && playheadMs < it.endMs }
                ?: segs.lastOrNull { it.startMs <= playheadMs }
                ?: segs.firstOrNull()
        }
        val liveContourPitchHz = remember(debugData, playheadMs) {
            val times = debugData?.contourTimesMs ?: LongArray(0)
            val pitches = debugData?.contourPitchHz ?: FloatArray(0)
            var bestHz = 0f
            var bestDiff = Long.MAX_VALUE
            for (i in times.indices) {
                val d = abs(times[i] - playheadMs)
                if (d < bestDiff) {
                    bestDiff = d
                    bestHz = pitches.getOrElse(i) { 0f }
                }
            }
            if (bestDiff <= 350L) bestHz else 0f
        }
        val isMelodyNow = activeSeg?.state == MelodyActivityState.MELODY_ACTIVE
        val stateBadgeColor = if (isMelodyNow) LaneColors[0] else LaneColors[4]
        val prioritizedInst = activeSeg?.instrument ?: LeadInstrument.NONE
        val livePitchText = when {
            liveContourPitchHz > 20f -> "${MelodyDetector.hzToNoteName(liveContourPitchHz)} (${liveContourPitchHz.toInt()} Hz)"
            (activeSeg?.avgPitchHz ?: 0f) > 20f -> "${MelodyDetector.hzToNoteName(activeSeg!!.avgPitchHz)} (${activeSeg.avgPitchHz.toInt()} Hz)"
            else -> "—"
        }
        val switchReasonText = activeSeg?.reason?.takeIf { it.isNotBlank() }
            ?: if (isMelodyNow) "Prioritas melodi utama aktif" else "Tidak ada melodi utama aktif"

        Surface(
            shape = RoundedCornerShape(10.dp),
            color = StageSurface,
            border = BorderStroke(1.dp, stateBadgeColor.copy(alpha = 0.55f)),
            modifier = Modifier.fillMaxWidth().testTag("debug_priority_banner"),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth().padding(horizontal = 10.dp, vertical = 5.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Surface(
                    shape = RoundedCornerShape(6.dp),
                    color = stateBadgeColor.copy(alpha = 0.22f),
                    border = BorderStroke(1.dp, stateBadgeColor),
                ) {
                    Text(
                        text = if (isMelodyNow) "MELODY ACTIVE" else "MELODY INACTIVE",
                        style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Bold, fontSize = 9.sp),
                        color = stateBadgeColor,
                        modifier = Modifier.padding(horizontal = 7.dp, vertical = 2.dp),
                    )
                }
                Text(
                    text = "Prioritas: ${prioritizedInst.displayName}",
                    style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Bold, fontSize = 10.sp),
                    color = TextPrimary,
                    maxLines = 1,
                )
                Text(
                    text = "Pitch: $livePitchText",
                    style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Bold, fontSize = 10.sp),
                    color = NeonGold,
                    maxLines = 1,
                )
                Text(
                    text = switchReasonText,
                    style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.sp),
                    color = TextSecondary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f),
                )
            }
        }

        // Main Synchronized Timeline Canvas
        Surface(
            shape = RoundedCornerShape(14.dp),
            color = StageAbyss,
            border = BorderStroke(1.dp, StageBorder),
            modifier = Modifier
                .fillMaxWidth()
                .weight(1f),
        ) {
            if (showSyncTable) {
                NoteSyncTable(
                    chart = chart,
                    onsets = debugData?.onsets ?: emptyList(),
                    playheadMs = playheadMs,
                    onSeekNote = { ms ->
                        onSeek(ms)
                        playheadMs = ms
                    },
                )
            } else if (debugData == null || debugData.spectrogramCols == 0) {
                Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    Text(
                        text = "Data spektrogram belum tersedia. Tekan tombol Scan untuk membuat ulang analisis prioritas melodi.",
                        color = TextSecondary,
                        style = MaterialTheme.typography.bodyMedium,
                    )
                }
            } else {
                Column(modifier = Modifier.fillMaxSize().padding(8.dp)) {
                    // Legend Row
                    Row(
                        modifier = Modifier.fillMaxWidth().padding(bottom = 4.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                            LegendDot(color = NeonCyan, label = "Waveform / Onset Melodi")
                            LegendDot(color = NeonGold, label = "Kontur Pitch")
                            LegendDot(color = LaneColors[4], label = "Drum Fallback")
                            LegendDot(color = LaneColors[0], label = "Keyakinan")
                        }
                        Text(
                            text = "${formatDurationMs(viewStartMs)} – ${formatDurationMs(viewEndMs)} (ketuk grafik untuk seek)",
                            style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.sp),
                            color = TextMuted,
                        )
                    }

                    Canvas(
                        modifier = Modifier
                            .fillMaxWidth()
                            .weight(1f)
                            .clip(RoundedCornerShape(8.dp))
                            .background(Color(0xFF070A12))
                            .pointerInput(viewStartMs, viewEndMs) {
                                detectTapGestures { offset ->
                                    val frac = (offset.x / size.width.toFloat().coerceAtLeast(1f)).coerceIn(0f, 1f)
                                    val targetMs = (viewStartMs + (viewEndMs - viewStartMs) * frac).toLong()
                                    onSeek(targetMs)
                                    playheadMs = targetMs
                                }
                            }
                            .testTag("debug_timeline_canvas"),
                    ) {
                        val w = size.width
                        val h = size.height
                        val spanMs = (viewEndMs - viewStartMs).coerceAtLeast(1L).toFloat()

                        // Pembagian vertikal 4 lapisan yang selaras 100% di sumbu waktu X:
                        val waveTop = 4f
                        val waveH = h * 0.17f
                        val specTop = waveTop + waveH + 6f
                        val specH = h * 0.42f
                        val notesTop = specTop + specH + 8f
                        val notesH = h * 0.20f
                        val confTop = notesTop + notesH + 6f
                        val confH = (h - confTop - 4f).coerceAtLeast(14f)

                        // 1. Waveform
                        val peaks = debugData.waveformPeaks
                        if (peaks.isNotEmpty()) {
                            val midY = waveTop + waveH * 0.5f
                            val barCount = peaks.size
                            for (i in 0 until barCount) {
                                val tMs = (i.toFloat() / barCount) * totalDurationMs
                                if (tMs < viewStartMs || tMs > viewEndMs) continue
                                val x = ((tMs - viewStartMs) / spanMs) * w
                                val amp = peaks[i].coerceIn(0f, 1f) * (waveH * 0.46f)
                                drawLine(
                                    color = NeonCyan.copy(alpha = 0.72f),
                                    start = Offset(x, midY - max(1.5f, amp)),
                                    end = Offset(x, midY + max(1.5f, amp)),
                                    strokeWidth = max(1.5f, w / 260f),
                                )
                            }
                        }

                        // 2. Spectrogram Heatmap (80 Hz .. 4 kHz)
                        val cols = debugData.spectrogramCols
                        val bands = debugData.spectrogramBands
                        val spec = debugData.spectrogramValues
                        val colW = (w / max(1f, cols * (spanMs / totalDurationMs))).coerceAtLeast(2f)
                        val bandH = specH / bands

                        for (c in 0 until cols) {
                            val tMs = debugData.contourTimesMs.getOrElse(c) {
                                (c.toLong() * totalDurationMs / cols)
                            }
                            if (tMs < viewStartMs || tMs > viewEndMs) continue
                            val x = ((tMs - viewStartMs) / spanMs) * w

                            // Latar tipis menandakan zona melodi aktif
                            if (debugData.melodyActive.getOrElse(c) { false }) {
                                drawRect(
                                    color = Color(0xFF0C2330),
                                    topLeft = Offset(x, specTop),
                                    size = Size(colW + 0.8f, specH),
                                )
                            }
                            for (b in 0 until bands) {
                                val v = spec[c * bands + b]
                                if (v < 0.08f) continue
                                val y = specTop + specH - (b + 1) * bandH
                                drawRect(
                                    color = spectrogramColor(v),
                                    topLeft = Offset(x, y),
                                    size = Size(colW + 0.8f, bandH + 0.6f),
                                )
                            }
                        }

                        // 2b. Kontur Pitch/Melodi Utama (Overlay Garis Emas)
                        val logMin = ln(debugData.spectrogramMinHz)
                        val logSpan = (ln(debugData.spectrogramMaxHz) - logMin).coerceAtLeast(0.1f)
                        val contourPath = Path()
                        var pathOpen = false
                        for (c in debugData.contourTimesMs.indices) {
                            val tMs = debugData.contourTimesMs[c]
                            val hz = debugData.contourPitchHz[c]
                            if (tMs < viewStartMs || tMs > viewEndMs || hz <= 0f) {
                                pathOpen = false
                                continue
                            }
                            val x = ((tMs - viewStartMs) / spanMs) * w
                            val normY = ((ln(hz.coerceIn(debugData.spectrogramMinHz, debugData.spectrogramMaxHz)) - logMin) / logSpan).coerceIn(0f, 1f)
                            val y = specTop + specH - normY * specH
                            if (!pathOpen) {
                                contourPath.moveTo(x, y)
                                pathOpen = true
                            } else {
                                contourPath.lineTo(x, y)
                            }
                        }
                        drawPath(contourPath, color = NeonGold, style = Stroke(width = 2.6f, cap = StrokeCap.Round))

                        // 2c. Marker Timestamp Onset (sepanjang bawah spektrogram)
                        for (o in debugData.onsets) {
                            if (o.timeMs < viewStartMs || o.timeMs > viewEndMs) continue
                            val x = ((o.timeMs - viewStartMs) / spanMs) * w
                            val color = when (o.source) {
                                NoteSource.DRUM -> LaneColors[4]
                                NoteSource.SECONDARY -> NeonMagenta
                                else -> NeonCyan
                            }
                            drawLine(
                                color = color.copy(alpha = 0.85f),
                                start = Offset(x, specTop + specH - 12f),
                                end = Offset(x, specTop + specH),
                                strokeWidth = if (o.isLegatoTransition) 1.8f else 2.2f,
                            )
                        }

                        // 3. Strip 5-Jalur NoteChart Asli
                        val laneH = notesH / NoteChart.LANE_COUNT
                        for (lane in 0 until NoteChart.LANE_COUNT) {
                            val ly = notesTop + lane * laneH
                            drawLine(
                                color = Color.White.copy(alpha = 0.08f),
                                start = Offset(0f, ly),
                                end = Offset(w, ly),
                                strokeWidth = 1f,
                            )
                        }
                        for (n in chart.notes) {
                            val noteEnd = n.timeMs + n.durationMs
                            if (noteEnd < viewStartMs || n.timeMs > viewEndMs) continue
                            val x = ((n.timeMs - viewStartMs) / spanMs) * w
                            val y = notesTop + (NoteChart.LANE_COUNT - 1 - n.lane) * laneH + laneH * 0.5f
                            val col = LaneColors[n.lane % LaneColors.size]
                            if (n.durationMs > 0L) {
                                val ex = ((min(noteEnd, viewEndMs) - viewStartMs) / spanMs) * w
                                drawRoundRect(
                                    color = col.copy(alpha = 0.55f),
                                    topLeft = Offset(x, y - laneH * 0.20f),
                                    size = Size(max(4f, ex - x), laneH * 0.40f),
                                    cornerRadius = CornerRadius(3f, 3f),
                                )
                            }
                            drawCircle(color = col, radius = max(3.5f, laneH * 0.34f), center = Offset(x, y))
                        }

                        // 4. Kurva Tingkat Keyakinan Deteksi
                        val confPath = Path()
                        var cOpen = false
                        for (c in debugData.contourTimesMs.indices) {
                            val tMs = debugData.contourTimesMs[c]
                            if (tMs < viewStartMs || tMs > viewEndMs) continue
                            val x = ((tMs - viewStartMs) / spanMs) * w
                            val cv = debugData.contourConfidence[c].coerceIn(0f, 1f)
                            val y = confTop + confH - cv * (confH - 2f)
                            if (!cOpen) {
                                confPath.moveTo(x, y)
                                cOpen = true
                            } else {
                                confPath.lineTo(x, y)
                            }
                        }
                        drawLine(
                            color = Color.White.copy(alpha = 0.14f),
                            start = Offset(0f, confTop + confH * 0.5f),
                            end = Offset(w, confTop + confH * 0.5f),
                            strokeWidth = 1f,
                        )
                        drawPath(confPath, color = LaneColors[0], style = Stroke(width = 2.0f, cap = StrokeCap.Round))

                        // Garis Playhead Audio Aktif
                        if (playheadMs in viewStartMs..viewEndMs) {
                            val px = ((playheadMs - viewStartMs) / spanMs) * w
                            drawLine(
                                color = Color.White,
                                start = Offset(px, 0f),
                                end = Offset(px, h),
                                strokeWidth = 2.5f,
                            )
                        }
                    }

                    if (zoomWindowSec != null && maxStartMs > 0L) {
                        Slider(
                            value = scrollFraction,
                            onValueChange = { scrollFraction = it },
                            colors = SliderDefaults.colors(
                                thumbColor = NeonCyan,
                                activeTrackColor = NeonCyan,
                                inactiveTrackColor = StageSurfaceHigh,
                            ),
                            modifier = Modifier.fillMaxWidth().height(24.dp),
                        )
                    }
                }
            }
        }

        // Bottom Validation & Section Coverage Panel
        Surface(
            shape = RoundedCornerShape(12.dp),
            color = StageSurface,
            border = BorderStroke(1.dp, StageBorder),
            modifier = Modifier.fillMaxWidth(),
        ) {
            Column(modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    report.sections.forEach { sec ->
                        val activeCol = when {
                            sec.melodyNotes > 0 -> LaneColors[0]
                            sec.drumNotes > 0 -> LaneColors[4]
                            else -> LaneColors[1]
                        }
                        Surface(
                            shape = RoundedCornerShape(7.dp),
                            color = activeCol.copy(alpha = 0.14f),
                            border = BorderStroke(1.dp, activeCol.copy(alpha = 0.5f)),
                            modifier = Modifier.weight(1f),
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 6.dp, vertical = 3.dp),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Text(sec.label, style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.sp), color = TextPrimary)
                                Text(
                                    text = "M:${sec.melodyNotes} D:${sec.drumNotes}",
                                    style = MaterialTheme.typography.labelSmall.copy(fontSize = 9.sp, fontWeight = FontWeight.Bold),
                                    color = activeCol,
                                )
                            }
                        }
                    }
                }
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        text = report.summaryNote,
                        style = MaterialTheme.typography.labelSmall,
                        color = NeonCyan,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f),
                    )
                    Spacer(Modifier.width(8.dp))
                    Text(
                        text = "Conf ${(report.avgConfidence * 100).toInt()}% • Err ≤${report.maxTimingErrorMs}ms • Tolak ${report.rejectedLowConfidenceCount}",
                        style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.sp),
                        color = TextSecondary,
                    )
                }
            }
        }
    }
}

@Composable
private fun LegendDot(color: Color, label: String) {
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
        Box(modifier = Modifier.size(8.dp).clip(CircleShape).background(color))
        Text(text = label, style = MaterialTheme.typography.labelSmall.copy(fontSize = 9.sp), color = TextSecondary)
    }
}

private fun spectrogramColor(value: Float): Color {
    val v = value.coerceIn(0f, 1f)
    return when {
        v < 0.25f -> Color(0xFF0B1426).copy(alpha = 0.55f + v)
        v < 0.55f -> lerpColor(Color(0xFF143D75), Color(0xFFAA26A8), (v - 0.25f) / 0.30f)
        v < 0.82f -> lerpColor(Color(0xFFAA26A8), Color(0xFFFF8F24), (v - 0.55f) / 0.27f)
        else -> lerpColor(Color(0xFFFF8F24), Color(0xFFFFF59D), (v - 0.82f) / 0.18f)
    }
}

private fun lerpColor(a: Color, b: Color, t: Float): Color {
    val k = t.coerceIn(0f, 1f)
    return Color(
        red = a.red + (b.red - a.red) * k,
        green = a.green + (b.green - a.green) * k,
        blue = a.blue + (b.blue - a.blue) * k,
        alpha = a.alpha + (b.alpha - a.alpha) * k,
    )
}

@Composable
private fun NoteSyncTable(
    chart: NoteChart,
    onsets: List<DetectedOnset>,
    playheadMs: Long,
    onSeekNote: (Long) -> Unit,
) {
    val rows = remember(chart.notes, onsets, chart.durationMs) {
        val dur = chart.durationMs.coerceAtLeast(1L)
        val labels = arrayOf("Intro", "Verse", "Reff", "Interlude", "Outro")
        chart.notes.map { note ->
            val nearest = findNearestOnsetForDebug(onsets, note.timeMs)
            val deltaMs = if (nearest != null) note.timeMs - nearest.timeMs else null
            val secIdx = ((note.timeMs * 5L) / dur).toInt().coerceIn(0, 4)
            DebugSyncRow(
                note = note,
                onset = nearest,
                deltaMs = deltaMs,
                section = labels[secIdx],
            )
        }
    }

    Column(modifier = Modifier.fillMaxSize().padding(8.dp)) {
        // Table Header
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .background(StageSurfaceHigh, RoundedCornerShape(6.dp))
                .padding(horizontal = 8.dp, vertical = 5.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text("# / Waktu", style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Bold, fontSize = 10.sp), color = NeonCyan, modifier = Modifier.weight(1.05f))
            Text("Status", style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Bold, fontSize = 10.sp), color = NeonCyan, modifier = Modifier.weight(0.95f))
            Text("Instrumen", style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Bold, fontSize = 10.sp), color = NeonCyan, modifier = Modifier.weight(0.95f))
            Text("Pitch", style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Bold, fontSize = 10.sp), color = NeonGold, modifier = Modifier.weight(1.05f))
            Text("Dur / Lane", style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Bold, fontSize = 10.sp), color = NeonCyan, modifier = Modifier.weight(0.95f))
            Text("Alasan Sumber", style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Bold, fontSize = 10.sp), color = TextSecondary, modifier = Modifier.weight(1.9f))
        }
        Spacer(Modifier.height(4.dp))
        if (rows.isEmpty()) {
            Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                Text("Belum ada note untuk diperiksa.", color = TextSecondary, style = MaterialTheme.typography.bodyMedium)
            }
        } else {
            LazyColumn(modifier = Modifier.fillMaxSize(), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                itemsIndexed(rows) { idx, row ->
                    val isNearPlayhead = abs(row.note.timeMs - playheadMs) <= 220L
                    val isActive = row.note.activityState == MelodyActivityState.MELODY_ACTIVE && !row.note.isFiller
                    val stateColor = if (isActive) LaneColors[0] else LaneColors[4]
                    val pitchHz = if (row.note.pitchHz > 0f) row.note.pitchHz else (row.onset?.pitchHz ?: 0f)
                    val pitchText = if (pitchHz > 20f) {
                        "${MelodyDetector.hzToNoteName(pitchHz)} (${pitchHz.toInt()}Hz)"
                    } else "—"
                    val durMs = if (row.note.durationMs > 0L) row.note.durationMs else (row.onset?.sustainMs ?: 0L)
                    val instLabel = if (row.note.instrument != LeadInstrument.NONE) {
                        row.note.instrument.shortLabel
                    } else if (row.note.source == NoteSource.DRUM) "DRUM" else "MELODI"
                    val reason = row.note.switchReason.ifBlank {
                        if (isActive) "Prioritas melodi utama" else "Pengisi saat jeda melodi"
                    }
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(6.dp))
                            .background(if (isNearPlayhead) NeonCyan.copy(alpha = 0.16f) else StageSurface.copy(alpha = 0.65f))
                            .clickable { onSeekNote(row.note.timeMs) }
                            .padding(horizontal = 8.dp, vertical = 6.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            text = "${idx + 1}. ${row.note.timeMs}ms",
                            style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.sp, fontWeight = FontWeight.Bold),
                            color = TextPrimary,
                            maxLines = 1,
                            modifier = Modifier.weight(1.05f),
                        )
                        Text(
                            text = if (isActive) "ACTIVE" else "INACTIVE",
                            style = MaterialTheme.typography.labelSmall.copy(fontSize = 9.sp, fontWeight = FontWeight.Bold),
                            color = stateColor,
                            maxLines = 1,
                            modifier = Modifier.weight(0.95f),
                        )
                        Text(
                            text = instLabel,
                            style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.sp, fontWeight = FontWeight.Bold),
                            color = if (isActive) NeonCyan else LaneColors[4],
                            maxLines = 1,
                            modifier = Modifier.weight(0.95f),
                        )
                        Text(
                            text = pitchText,
                            style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.sp, fontWeight = FontWeight.Medium),
                            color = NeonGold,
                            maxLines = 1,
                            modifier = Modifier.weight(1.05f),
                        )
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(4.dp),
                            modifier = Modifier.weight(0.95f),
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(8.dp)
                                    .clip(CircleShape)
                                    .background(LaneColors[row.note.lane % LaneColors.size])
                            )
                            Text(
                                text = "L${row.note.lane + 1} ${if (durMs > 0L) "${durMs}ms" else "tap"}",
                                style = MaterialTheme.typography.labelSmall.copy(fontSize = 9.sp),
                                color = TextSecondary,
                                maxLines = 1,
                            )
                        }
                        Text(
                            text = reason,
                            style = MaterialTheme.typography.labelSmall.copy(fontSize = 9.sp),
                            color = TextSecondary,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1.9f),
                        )
                    }
                }
            }
        }
    }
}

private data class DebugSyncRow(
    val note: Note,
    val onset: DetectedOnset?,
    val deltaMs: Long?,
    val section: String,
)

private fun findNearestOnsetForDebug(onsets: List<DetectedOnset>, timeMs: Long): DetectedOnset? {
    if (onsets.isEmpty()) return null
    var lo = 0
    var hi = onsets.lastIndex
    while (lo <= hi) {
        val mid = (lo + hi) ushr 1
        if (onsets[mid].timeMs < timeMs) lo = mid + 1 else hi = mid - 1
    }
    var best: DetectedOnset? = null
    var bestErr = Long.MAX_VALUE
    for (idx in listOf(lo - 1, lo, lo + 1)) {
        if (idx in onsets.indices) {
            val err = abs(onsets[idx].timeMs - timeMs)
            if (err < bestErr) {
                bestErr = err
                best = onsets[idx]
            }
        }
    }
    return best
}

