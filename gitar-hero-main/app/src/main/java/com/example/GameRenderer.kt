package com.example

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.graphics.lerp
import com.example.ui.theme.LaneColors
import com.example.ui.theme.LaneDarkColors
import kotlin.math.cos
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.sin

/**
 * Renderer 3D Beat MP3 – Guitar Hero Edition:
 * - Highway trapezoid lebar simetris yang selaras dengan panggung konser (gitaris kiri, drummer kanan)
 * - Permukaan fretboard carbon-obsidian/burgundy dengan inlay chevron geometris asli Beat MP3
 * - Garis pembatas jalur tegas + 5 senar baja tengah + garis fret metalik sinkron BPM
 * - Efek pencahayaan Overdrive otomatis saat multiplier x3 / x4 (cyan, gold, magenta)
 * - Note permata/puck 3D glossy ber-bevel dengan bayangan, highlight specular, dan efek MISS retak merah
 * - 5 tombol arcade fret 3D besar di ujung bawah jalur dengan api neon/plasma dan partikel percikan
 */
class GameRenderer {

    private val highwayPath = Path()
    private val tailPath = Path()
    private val flamePath = Path()
    private val laneGlowPath = Path()
    private val inlayPath = Path()

    data class HighwayMetrics(
        val horizonY: Float,
        val hitY: Float,
        val bottomY: Float,
        val topHalfW: Float,
        val hitHalfW: Float,
        val centerX: Float,
        val buttonRadius: Float,
    )

    fun computeMetrics(width: Float, height: Float): HighwayMetrics {
        val centerX = width * 0.5f
        val horizonY = height * 0.24f
        val hitY = height * 0.885f
        val bottomY = height * 1.01f
        val hitHalfW = (width * 0.36f).coerceAtLeast(200f)
        val topHalfW = hitHalfW * 0.29f
        val laneWidthAtHit = (hitHalfW * 2f) / NoteChart.LANE_COUNT
        val buttonRadius = min(laneWidthAtHit * 0.43f, height * 0.115f)
        return HighwayMetrics(horizonY, hitY, bottomY, topHalfW, hitHalfW, centerX, buttonRadius)
    }

    /** Memetakan posisi X sentuhan ke 5 jalur tombol arcade besar di bagian bawah papan. */
    fun mapTouchXToLane(x: Float, width: Float, height: Float): Int {
        val m = computeMetrics(width, height)
        val left = m.centerX - m.hitHalfW
        val span = (m.hitHalfW * 2f).coerceAtLeast(1f)
        val norm = ((x - left) / span).coerceIn(0f, 0.9999f)
        return (norm * NoteChart.LANE_COUNT).toInt().coerceIn(0, NoteChart.LANE_COUNT - 1)
    }

    private fun projectDepth(normalizedTimeAhead: Float): Float {
        val inv = (1f - normalizedTimeAhead).coerceIn(-0.35f, 1.32f)
        return if (inv >= 0f) {
            inv.pow(1.80f)
        } else {
            -(-inv).pow(1.30f)
        }
    }

    private fun laneCenterX(m: HighwayMetrics, lane: Int, depth: Float): Float {
        val halfW = m.topHalfW + (m.hitHalfW - m.topHalfW) * depth
        val laneFrac = (lane + 0.5f) / NoteChart.LANE_COUNT
        return (m.centerX - halfW) + laneFrac * (halfW * 2f)
    }

    private fun laneEdgeX(m: HighwayMetrics, dividerIndex: Int, depth: Float): Float {
        val halfW = m.topHalfW + (m.hitHalfW - m.topHalfW) * depth
        val frac = dividerIndex.toFloat() / NoteChart.LANE_COUNT
        return (m.centerX - halfW) + frac * (halfW * 2f)
    }

    private fun depthY(m: HighwayMetrics, depth: Float): Float =
        m.horizonY + (m.hitY - m.horizonY) * depth

    fun draw(
        scope: DrawScope,
        engine: GameEngine,
        noteSpeed: Float,
        frameTick: Long,
    ) {
        if (frameTick < 0L) return
        val width = scope.size.width
        val height = scope.size.height
        val m = computeMetrics(width, height)

        val shake = engine.screenShake
        val shakeX = if (shake > 0.01f) sin(engine.globalTimeSec * 88f) * shake * 5.5f else 0f
        val shakeY = if (shake > 0.01f) cos(engine.globalTimeSec * 72f) * shake * 3.8f else 0f

        val adjusted = m.copy(
            centerX = m.centerX + shakeX,
            horizonY = m.horizonY + shakeY,
            hitY = m.hitY + shakeY,
            bottomY = m.bottomY + shakeY,
        )

        val bpm = engine.chart?.bpm?.coerceIn(60f, 200f) ?: 120f
        val beatMs = 60_000f / bpm
        val baseApproachMs = (beatMs * 3.25f).coerceIn(1050f, 2150f)
        val lookAheadMs = (baseApproachMs / noteSpeed.coerceIn(0.7f, 2.0f)).coerceIn(720f, 2250f)
        val songTimeMs = engine.currentSongTimeMs

        scope.drawHighwayDeck(adjusted, engine)
        scope.drawBeatFretWires(adjusted, engine.chart, songTimeMs, lookAheadMs, engine.overdriveGlow)
        scope.drawLaneDividersAndStrings(adjusted, engine)
        scope.drawActiveLaneWash(adjusted, engine)
        scope.drawStrikeZoneBridge(adjusted, engine)
        scope.drawReceptorFlames(adjusted, engine)
        scope.drawArcadeFretButtons(adjusted, engine)
        scope.drawGemPuckNotes(adjusted, engine, songTimeMs, lookAheadMs)
        scope.drawParticles(adjusted, engine)
    }

    private fun DrawScope.drawHighwayDeck(m: HighwayMetrics, engine: GameEngine) {
        val bottomDepth = (m.bottomY - m.horizonY) / (m.hitY - m.horizonY)
        val topLeftX = m.centerX - m.topHalfW
        val topRightX = m.centerX + m.topHalfW
        val botLeftX = laneEdgeX(m, 0, bottomDepth)
        val botRightX = laneEdgeX(m, NoteChart.LANE_COUNT, bottomDepth)
        val od = engine.overdriveGlow

        // Aura panggung konser & overdrive di belakang highway
        if (od > 0.02f) {
            val pulse = 0.85f + 0.15f * sin(engine.globalTimeSec * 9f)
            drawRect(
                brush = Brush.radialGradient(
                    colors = listOf(
                        OVERDRIVE_CYAN.copy(alpha = 0.24f * od * pulse),
                        OVERDRIVE_MAGENTA.copy(alpha = 0.18f * od * pulse),
                        OVERDRIVE_GOLD.copy(alpha = 0.10f * od * pulse),
                        Color.Transparent,
                    ),
                    center = Offset(m.centerX, m.hitY * 0.64f),
                    radius = m.hitHalfW * 1.48f,
                )
            )
        } else {
            drawRect(
                brush = Brush.radialGradient(
                    colors = listOf(
                        Color(0xFF7B1F48).copy(alpha = 0.16f),
                        Color(0xFF1A2859).copy(alpha = 0.12f),
                        Color.Transparent,
                    ),
                    center = Offset(m.centerX, m.horizonY + (m.hitY - m.horizonY) * 0.35f),
                    radius = m.hitHalfW * 1.35f,
                )
            )
        }

        // Bentuk trapezoid utama papan gitar
        highwayPath.reset()
        highwayPath.moveTo(topLeftX, m.horizonY)
        highwayPath.lineTo(topRightX, m.horizonY)
        highwayPath.lineTo(botRightX, m.bottomY)
        highwayPath.lineTo(botLeftX, m.bottomY)
        highwayPath.close()

        // Base fretboard carbon-obsidian dengan sentuhan burgundy halus
        drawPath(
            path = highwayPath,
            brush = Brush.verticalGradient(
                colors = listOf(
                    Color(0xFF171122).copy(alpha = 0.88f),
                    Color(0xFF1B101E).copy(alpha = 0.94f),
                    Color(0xFF0E0913).copy(alpha = 0.98f),
                ),
                startY = m.horizonY,
                endY = m.bottomY,
            ),
        )

        // Inlay chevron geometris asli Beat MP3 yang bergulir halus + tekstur karbon
        clipPath(highwayPath) {
            val scrollPhase = ((engine.currentSongTimeMs.coerceAtLeast(0L) % 2400L) / 2400f)
            val chevronBaseColor = if (od > 0.1f) {
                OVERDRIVE_CYAN.copy(alpha = 0.14f + od * 0.14f)
            } else {
                Color(0xFF6B324C).copy(alpha = 0.18f)
            }
            val chevronEdgeColor = if (od > 0.1f) {
                OVERDRIVE_GOLD.copy(alpha = 0.16f + od * 0.16f)
            } else {
                Color(0xFF9C4B66).copy(alpha = 0.14f)
            }

            // Garis perspektif halus berirama (motif Beat MP3)
            for (row in -1..5) {
                val rawD = (row * 0.22f) + scrollPhase * 0.22f
                val dTop = rawD.coerceIn(0f, 1.25f)
                val dMid = (rawD + 0.085f).coerceIn(0f, 1.32f)
                if (dMid <= 0.02f || dTop >= 1.18f) continue

                val yTop = depthY(m, dTop)
                val yMid = depthY(m, dMid)
                val hwTop = m.topHalfW + (m.hitHalfW - m.topHalfW) * dTop
                val hwMid = m.topHalfW + (m.hitHalfW - m.topHalfW) * dMid
                val insetTop = hwTop * 0.28f
                val insetMid = hwMid * 0.28f

                inlayPath.reset()
                inlayPath.moveTo(m.centerX - hwTop + insetTop, yTop)
                inlayPath.lineTo(m.centerX, yMid)
                inlayPath.lineTo(m.centerX + hwTop - insetTop, yTop)
                inlayPath.lineTo(m.centerX + hwMid - insetMid, yTop + (yMid - yTop) * 0.26f)
                inlayPath.lineTo(m.centerX, yMid + (yMid - yTop) * 0.26f)
                inlayPath.lineTo(m.centerX - hwMid + insetMid, yTop + (yMid - yTop) * 0.26f)
                inlayPath.close()

                drawPath(path = inlayPath, color = chevronBaseColor)
                drawPath(
                    path = inlayPath,
                    color = chevronEdgeColor,
                    style = Stroke(width = 1.4f + dMid * 2.0f),
                )
            }

            // Subtle glow pada tiap jalur di dekat strike zone agar mata cepat mengunci warna
            for (lane in 0 until NoteChart.LANE_COUNT) {
                val lxTop = laneEdgeX(m, lane, 0.55f)
                val rxTop = laneEdgeX(m, lane + 1, 0.55f)
                val lxBot = laneEdgeX(m, lane, 1.0f)
                val rxBot = laneEdgeX(m, lane + 1, 1.0f)
                laneGlowPath.reset()
                laneGlowPath.moveTo(lxTop, depthY(m, 0.55f))
                laneGlowPath.lineTo(rxTop, depthY(m, 0.55f))
                laneGlowPath.lineTo(rxBot, m.hitY)
                laneGlowPath.lineTo(lxBot, m.hitY)
                laneGlowPath.close()
                drawPath(
                    path = laneGlowPath,
                    brush = Brush.verticalGradient(
                        colors = listOf(Color.Transparent, LaneColors[lane].copy(alpha = 0.08f)),
                        startY = depthY(m, 0.55f),
                        endY = m.hitY,
                    ),
                )
            }

            // Gradient kedalaman atas-bawah agar note selalu kontras tajam
            drawRect(
                brush = Brush.verticalGradient(
                    colors = listOf(
                        Color.Black.copy(alpha = 0.56f),
                        Color.Transparent,
                        Color.Transparent,
                        Color.Black.copy(alpha = 0.36f),
                    ),
                    startY = m.horizonY,
                    endY = m.bottomY,
                )
            )
        }

        // Rel sisi chrome ber-bevel + aura neon overdrive
        drawHighwayRail(topLeftX, m.horizonY, botLeftX, m.bottomY, od, engine.globalTimeSec)
        drawHighwayRail(topRightX, m.horizonY, botRightX, m.bottomY, od, engine.globalTimeSec + 1.1f)

        // Bar metalik datar di puncak fretboard (horizon)
        drawLine(
            color = Color(0xFF0A0A12),
            start = Offset(topLeftX - 5f, m.horizonY),
            end = Offset(topRightX + 5f, m.horizonY),
            strokeWidth = 7.5f,
        )
        drawLine(
            brush = Brush.horizontalGradient(
                if (od > 0.12f) {
                    listOf(OVERDRIVE_MAGENTA, OVERDRIVE_CYAN, OVERDRIVE_GOLD, OVERDRIVE_CYAN, OVERDRIVE_MAGENTA)
                } else {
                    listOf(Color(0xFF6B7285), Color(0xFFEEF2FC), Color(0xFF6B7285))
                }
            ),
            start = Offset(topLeftX - 3f, m.horizonY),
            end = Offset(topRightX + 3f, m.horizonY),
            strokeWidth = 3.0f,
        )
    }

    private fun DrawScope.drawHighwayRail(
        x1: Float,
        y1: Float,
        x2: Float,
        y2: Float,
        overdrive: Float,
        timeSec: Float,
    ) {
        // Bayangan luar gelap
        drawLine(
            color = Color.Black.copy(alpha = 0.88f),
            start = Offset(x1, y1),
            end = Offset(x2, y2),
            strokeWidth = 18f,
            cap = StrokeCap.Round,
        )
        // Aura overdrive di luar rel
        if (overdrive > 0.05f) {
            val shimmer = 0.72f + 0.28f * sin(timeSec * 12f)
            val railGlow = if (overdrive >= 0.75f) OVERDRIVE_GOLD else OVERDRIVE_CYAN
            drawLine(
                color = railGlow.copy(alpha = 0.50f * overdrive * shimmer),
                start = Offset(x1, y1),
                end = Offset(x2, y2),
                strokeWidth = 24f,
                cap = StrokeCap.Round,
            )
        }
        // Badan chrome metalik
        drawLine(
            color = Color(0xFF7B8296),
            start = Offset(x1, y1),
            end = Offset(x2, y2),
            strokeWidth = 10.5f,
            cap = StrokeCap.Round,
        )
        // Highlight specular atau garis neon overdrive
        drawLine(
            color = if (overdrive > 0.15f) {
                lerp(Color(0xFFF0F4FF), OVERDRIVE_CYAN, overdrive * 0.7f)
            } else {
                Color(0xFFF0F4FF)
            },
            start = Offset(x1, y1),
            end = Offset(x2, y2),
            strokeWidth = 3.2f,
            cap = StrokeCap.Round,
        )
    }

    private fun DrawScope.drawBeatFretWires(
        m: HighwayMetrics,
        chart: NoteChart?,
        songTimeMs: Long,
        lookAheadMs: Float,
        overdrive: Float,
    ) {
        val beats = chart?.beatGridMs ?: return
        if (beats.isEmpty()) return

        var lo = 0
        var hi = beats.size - 1
        while (lo < hi) {
            val mid = (lo + hi) ushr 1
            if (beats[mid] < songTimeMs - 150L) lo = mid + 1 else hi = mid
        }

        var idx = lo
        while (idx < beats.size) {
            val delta = beats[idx] - songTimeMs
            if (delta > lookAheadMs) break
            val depth = projectDepth(delta / lookAheadMs)
            if (depth in 0.0f..1.14f) {
                val y = depthY(m, depth)
                val lx = laneEdgeX(m, 0, depth)
                val rx = laneEdgeX(m, NoteChart.LANE_COUNT, depth)
                val isMeasure = idx % 4 == 0
                val wireAlpha = (0.30f + depth * 0.70f).coerceIn(0.22f, 1f)
                val thick = (if (isMeasure) 3.4f else 1.7f) * (0.55f + depth * 0.72f)
                drawLine(
                    color = Color.Black.copy(alpha = 0.65f * wireAlpha),
                    start = Offset(lx, y + 2f),
                    end = Offset(rx, y + 2f),
                    strokeWidth = thick + 1.6f,
                )
                val wireColor = when {
                    overdrive > 0.25f && isMeasure -> OVERDRIVE_CYAN
                    isMeasure -> Color(0xFFE9EEFA)
                    else -> Color(0xFF9EA6BA)
                }
                drawLine(
                    color = wireColor.copy(alpha = wireAlpha),
                    start = Offset(lx, y),
                    end = Offset(rx, y),
                    strokeWidth = thick,
                )
            }
            idx++
        }
    }

    /** Pembatas jalur yang tegas sekaligus 5 senar baja tengah di setiap jalur. */
    private fun DrawScope.drawLaneDividersAndStrings(m: HighwayMetrics, engine: GameEngine) {
        val bottomDepth = (m.bottomY - m.horizonY) / (m.hitY - m.horizonY)
        val od = engine.overdriveGlow

        // 4 garis pembatas jalur tipis tegas agar 5 jalur sangat jelas terbaca
        for (div in 1 until NoteChart.LANE_COUNT) {
            val sx = laneEdgeX(m, div, 0f)
            val ex = laneEdgeX(m, div, bottomDepth)
            drawLine(
                color = if (od > 0.2f) {
                    OVERDRIVE_CYAN.copy(alpha = 0.24f + od * 0.14f)
                } else {
                    Color(0xFFD5DCF0).copy(alpha = 0.22f)
                },
                start = Offset(sx, m.horizonY),
                end = Offset(ex, m.bottomY),
                strokeWidth = 1.6f,
            )
        }

        // 5 senar baja melilit tepat di TENGAH setiap jalur
        for (lane in 0 until NoteChart.LANE_COUNT) {
            val sx = laneCenterX(m, lane, 0f)
            val ex = laneCenterX(m, lane, bottomDepth)
            val lit = maxOf(engine.laneFlash[lane], engine.lanePressAnim[lane] * 0.45f)

            drawLine(
                color = Color.Black.copy(alpha = 0.78f),
                start = Offset(sx + 1f, m.horizonY),
                end = Offset(ex + 2f, m.bottomY),
                strokeWidth = 6.2f,
            )
            drawLine(
                color = if (lit > 0.18f) Color(0xFFE3EAF6) else Color(0xFF6B7387),
                start = Offset(sx, m.horizonY),
                end = Offset(ex, m.bottomY),
                strokeWidth = 4.0f,
            )
            drawLine(
                color = if (lit > 0.18f) LaneColors[lane].copy(alpha = 0.94f) else Color(0xFFB8C1D1).copy(alpha = 0.74f),
                start = Offset(sx, m.horizonY),
                end = Offset(ex, m.bottomY),
                strokeWidth = 1.4f,
            )
        }
    }

    private fun DrawScope.drawActiveLaneWash(m: HighwayMetrics, engine: GameEngine) {
        for (lane in 0 until NoteChart.LANE_COUNT) {
            val glow = maxOf(engine.laneFlash[lane] * 0.36f, engine.lanePressAnim[lane] * 0.18f)
            if (glow <= 0.01f) continue
            val color = LaneColors[lane]
            laneGlowPath.reset()
            laneGlowPath.moveTo(laneEdgeX(m, lane, 0.08f), depthY(m, 0.08f))
            laneGlowPath.lineTo(laneEdgeX(m, lane + 1, 0.08f), depthY(m, 0.08f))
            laneGlowPath.lineTo(laneEdgeX(m, lane + 1, 1.0f), m.hitY)
            laneGlowPath.lineTo(laneEdgeX(m, lane, 1.0f), m.hitY)
            laneGlowPath.close()
            drawPath(
                path = laneGlowPath,
                brush = Brush.verticalGradient(
                    colors = listOf(Color.Transparent, color.copy(alpha = glow)),
                    startY = depthY(m, 0.08f),
                    endY = m.hitY,
                ),
            )
        }
    }

    /** Garis strike-zone metalik tipis yang menyatukan ke-5 tombol fret di bagian bawah. */
    private fun DrawScope.drawStrikeZoneBridge(m: HighwayMetrics, engine: GameEngine) {
        val lx = laneEdgeX(m, 0, 1.0f)
        val rx = laneEdgeX(m, NoteChart.LANE_COUNT, 1.0f)
        val od = engine.overdriveGlow
        drawLine(
            color = Color.Black.copy(alpha = 0.8f),
            start = Offset(lx, m.hitY + 3f),
            end = Offset(rx, m.hitY + 3f),
            strokeWidth = 9f,
        )
        drawLine(
            brush = Brush.horizontalGradient(
                if (od > 0.15f) {
                    listOf(OVERDRIVE_MAGENTA, OVERDRIVE_CYAN, OVERDRIVE_GOLD, OVERDRIVE_CYAN, OVERDRIVE_MAGENTA)
                } else {
                    listOf(Color(0xFF454B5C), Color(0xFFD5DCEB), Color(0xFF454B5C))
                }
            ),
            start = Offset(lx, m.hitY),
            end = Offset(rx, m.hitY),
            strokeWidth = 3.2f,
        )
    }

    /** Kobaran api oranye-kuning-putih (bercampur plasma cyan saat overdrive) ketika note kena hit. */
    private fun DrawScope.drawReceptorFlames(m: HighwayMetrics, engine: GameEngine) {
        val baseR = m.buttonRadius
        val t = engine.globalTimeSec
        val od = engine.overdriveGlow

        for (lane in 0 until NoteChart.LANE_COUNT) {
            val intensity = engine.laneFlame[lane]
            if (intensity <= 0.03f) continue
            val cx = laneCenterX(m, lane, 1.0f)
            val cy = m.hitY - baseR * 0.1f

            val outerGlowColor = if (od > 0.35f) OVERDRIVE_CYAN else Color(0xFFFF5500)
            val midGlowColor = if (od > 0.35f) OVERDRIVE_GOLD else Color(0xFFFFD600)

            drawCircle(
                brush = Brush.radialGradient(
                    colors = listOf(
                        midGlowColor.copy(alpha = 0.56f * intensity),
                        outerGlowColor.copy(alpha = 0.36f * intensity),
                        Color.Transparent,
                    ),
                    center = Offset(cx, cy - baseR * 0.55f),
                    radius = baseR * 2.20f,
                ),
                radius = baseR * 2.20f,
                center = Offset(cx, cy - baseR * 0.55f),
            )

            val flameH = baseR * (1.85f + intensity * 1.50f)
            val sway = sin(t * 26f + lane * 1.9f) * baseR * 0.22f
            val sway2 = cos(t * 32f + lane * 2.3f) * baseR * 0.18f

            flamePath.reset()
            flamePath.moveTo(cx - baseR * 0.85f, cy + baseR * 0.08f)
            flamePath.quadraticTo(cx - baseR * 0.95f, cy - flameH * 0.55f, cx + sway, cy - flameH)
            flamePath.quadraticTo(cx + baseR * 0.95f, cy - flameH * 0.55f, cx + baseR * 0.85f, cy + baseR * 0.08f)
            flamePath.close()
            drawPath(
                path = flamePath,
                brush = Brush.verticalGradient(
                    colors = if (od > 0.35f) {
                        listOf(
                            OVERDRIVE_MAGENTA.copy(alpha = 0.20f),
                            OVERDRIVE_CYAN.copy(alpha = 0.85f * intensity),
                            OVERDRIVE_GOLD.copy(alpha = 0.92f * intensity),
                        )
                    } else {
                        listOf(
                            Color(0xFFFF3D00).copy(alpha = 0.18f),
                            Color(0xFFFF7A00).copy(alpha = 0.85f * intensity),
                            Color(0xFFFFD600).copy(alpha = 0.92f * intensity),
                        )
                    },
                    startY = cy - flameH,
                    endY = cy,
                ),
            )

            val innerH = flameH * 0.66f
            flamePath.reset()
            flamePath.moveTo(cx - baseR * 0.45f, cy + baseR * 0.04f)
            flamePath.quadraticTo(cx - baseR * 0.42f, cy - innerH * 0.5f, cx + sway2, cy - innerH)
            flamePath.quadraticTo(cx + baseR * 0.42f, cy - innerH * 0.5f, cx + baseR * 0.45f, cy + baseR * 0.04f)
            flamePath.close()
            drawPath(
                path = flamePath,
                brush = Brush.verticalGradient(
                    colors = listOf(
                        Color(0xFFFFF59D).copy(alpha = 0.28f),
                        Color.White.copy(alpha = 0.94f * intensity),
                    ),
                    startY = cy - innerH,
                    endY = cy,
                ),
            )
        }
    }

    /** 5 tombol arcade fret 3D besar di ujung bawah jalur (area sentuh langsung). */
    private fun DrawScope.drawArcadeFretButtons(m: HighwayMetrics, engine: GameEngine) {
        val baseR = m.buttonRadius
        val squashY = 0.54f

        for (lane in 0 until NoteChart.LANE_COUNT) {
            val cx = laneCenterX(m, lane, 1.0f)
            val color = LaneColors[lane]
            val darkColor = LaneDarkColors[lane]
            val press = engine.lanePressAnim[lane]
            val flash = engine.laneFlash[lane]
            val ripple = engine.laneRipple[lane]

            val scale = 1f - press * 0.045f + flash * 0.10f
            val rx = baseR * scale
            val ry = baseR * squashY * scale
            val cy = m.hitY + press * 6f

            // Glow bawah saat ditekan atau hit
            if (press > 0.08f || flash > 0.08f) {
                drawOval(
                    brush = Brush.radialGradient(
                        colors = listOf(
                            color.copy(alpha = 0.50f * maxOf(press * 0.65f, flash)),
                            Color.Transparent,
                        ),
                        center = Offset(cx, cy),
                        radius = rx * 1.45f,
                    ),
                    topLeft = Offset(cx - rx * 1.45f, cy - ry * 1.45f),
                    size = Size(rx * 2.90f, ry * 2.90f),
                )
            }

            // Shockwave ring menyebar saat hit
            if (ripple > 0.02f) {
                val expand = 1f + (1f - ripple) * 0.98f
                drawOval(
                    color = color.copy(alpha = ripple * 0.85f),
                    topLeft = Offset(cx - rx * expand, cy - ry * expand),
                    size = Size(rx * 2f * expand, ry * 2f * expand),
                    style = Stroke(width = 4.6f * ripple + 1f),
                )
            }

            // Dudukan bawah 3D gelap
            drawOval(
                color = Color(0xFF07070D).copy(alpha = 0.94f),
                topLeft = Offset(cx - rx * 1.06f, cy - ry * 0.78f + 9f),
                size = Size(rx * 2.12f, ry * 2.04f),
            )

            // Bezel chrome metalik luar
            drawOval(
                brush = Brush.verticalGradient(
                    colors = listOf(Color(0xFFEEF2FA), Color(0xFF5E667A), Color(0xFF171A24)),
                    startY = cy - ry * 1.05f,
                    endY = cy + ry * 1.05f,
                ),
                topLeft = Offset(cx - rx * 1.04f, cy - ry * 1.04f),
                size = Size(rx * 2.08f, ry * 2.08f),
            )

            // Cincin warna fret tebal (Hijau/Merah/Kuning/Biru/Oranye)
            drawOval(
                brush = Brush.verticalGradient(
                    colors = listOf(color, darkColor),
                    startY = cy - ry * 0.92f,
                    endY = cy + ry * 0.92f,
                ),
                topLeft = Offset(cx - rx * 0.92f, cy - ry * 0.92f),
                size = Size(rx * 1.84f, ry * 1.84f),
            )

            // Kubah dalam cekung arcade (menyala penuh saat ditekan/hit)
            drawOval(
                brush = Brush.radialGradient(
                    colors = if (press > 0.18f || flash > 0.12f) {
                        listOf(Color.White.copy(alpha = 0.96f), color, darkColor)
                    } else {
                        listOf(Color(0xFF2B2F3D), Color(0xFF10131C), Color(0xFF06070B))
                    },
                    center = Offset(cx, cy - ry * 0.14f),
                    radius = rx * 0.86f,
                ),
                topLeft = Offset(cx - rx * 0.72f, cy - ry * 0.72f),
                size = Size(rx * 1.44f, ry * 1.44f),
            )

            // Ring tipis dalam perak-putih
            drawOval(
                color = if (flash > 0.1f || press > 0.18f) Color.White else color.copy(alpha = 0.82f),
                topLeft = Offset(cx - rx * 0.72f, cy - ry * 0.72f),
                size = Size(rx * 1.44f, ry * 1.44f),
                style = Stroke(width = 2.4f),
            )
        }
    }

    /** Note berbentuk permata / puck gitar 3D glossy dengan efek MISS retak merah. */
    private fun DrawScope.drawGemPuckNotes(
        m: HighwayMetrics,
        engine: GameEngine,
        songTimeMs: Long,
        lookAheadMs: Float,
    ) {
        val list = engine.activeNotes
        if (list.isEmpty()) return

        val minTimeCutoff = songTimeMs - 1150L
        var lo = 0
        var hi = list.size - 1
        while (lo < hi) {
            val mid = (lo + hi) ushr 1
            if (list[mid].note.timeMs + list[mid].note.durationMs < minTimeCutoff) lo = mid + 1 else hi = mid
        }

        var end = lo
        while (end < list.size && list[end].note.timeMs <= songTimeMs + lookAheadMs.toLong()) {
            end++
        }

        for (i in end - 1 downTo lo) {
            val an = list[i]
            if (an.state == NoteHitState.HIT) continue
            val note = an.note
            val color = LaneColors[note.lane]
            val darkColor = LaneDarkColors[note.lane]
            val isMissed = an.state == NoteHitState.MISSED

            val headTime = if (an.state == NoteHitState.HOLDING) songTimeMs else note.timeMs
            val headDepth = projectDepth((headTime - songTimeMs) / lookAheadMs)

            // Ekor sustain menyala tepat di atas senar tengah
            if (note.durationMs >= 160L) {
                val tailDepth = projectDepth(((note.timeMs + note.durationMs) - songTimeMs) / lookAheadMs)
                    .coerceAtLeast(0.01f)
                val clampedHead = headDepth.coerceIn(0.01f, 1.12f)
                if (tailDepth < clampedHead) {
                    val tx = laneCenterX(m, note.lane, tailDepth)
                    val ty = depthY(m, tailDepth)
                    val hx = laneCenterX(m, note.lane, clampedHead)
                    val hy = depthY(m, clampedHead)
                    val topW = ((m.topHalfW + (m.hitHalfW - m.topHalfW) * tailDepth) * 2f / NoteChart.LANE_COUNT) * 0.145f
                    val botW = ((m.topHalfW + (m.hitHalfW - m.topHalfW) * clampedHead) * 2f / NoteChart.LANE_COUNT) * 0.145f

                    tailPath.reset()
                    tailPath.moveTo(tx - topW, ty)
                    tailPath.lineTo(tx + topW, ty)
                    tailPath.lineTo(hx + botW, hy)
                    tailPath.lineTo(hx - botW, hy)
                    tailPath.close()

                    val isHolding = an.state == NoteHitState.HOLDING
                    drawPath(
                        path = tailPath,
                        color = when {
                            isMissed -> MISS_DARK.copy(alpha = 0.36f)
                            isHolding -> color.copy(alpha = 0.94f)
                            else -> color.copy(alpha = 0.64f)
                        },
                    )
                    drawLine(
                        color = if (isMissed) MISS_CRACK.copy(alpha = 0.45f) else Color.White.copy(alpha = if (isHolding) 0.96f else 0.62f),
                        start = Offset(tx, ty),
                        end = Offset(hx, hy),
                        strokeWidth = if (isHolding) 5.0f else 2.5f,
                    )
                }
            }

            if (headDepth < 0.01f || headDepth > 1.22f) continue
            val cx = laneCenterX(m, note.lane, headDepth)
            val cy = depthY(m, headDepth)
            val rx = m.buttonRadius * (0.29f + headDepth * 0.69f)
            val ry = rx * 0.50f
            val skirtH = rx * 0.34f
            val alpha = if (isMissed) 0.52f else (headDepth * 1.45f + 0.30f).coerceIn(0.30f, 1f)

            // 1. Bayangan jatuh lembut di atas fretboard
            drawOval(
                color = Color.Black.copy(alpha = 0.62f * alpha),
                topLeft = Offset(cx - rx * 1.05f, cy - ry * 0.52f + skirtH * 1.15f),
                size = Size(rx * 2.10f, ry * 1.88f),
            )

            // 2. Silinder samping 3D berwarna (atau merah gelap jika MISS)
            drawOval(
                color = if (isMissed) MISS_DARK.copy(alpha = alpha) else color.copy(alpha = alpha),
                topLeft = Offset(cx - rx, cy - ry + skirtH * 0.56f),
                size = Size(rx * 2f, ry * 2f),
            )
            drawRect(
                brush = Brush.horizontalGradient(
                    colors = if (isMissed) {
                        listOf(Color(0xFF280B12).copy(alpha = alpha), MISS_DARK.copy(alpha = alpha), Color(0xFF280B12).copy(alpha = alpha))
                    } else {
                        listOf(darkColor.copy(alpha = alpha), color.copy(alpha = alpha), darkColor.copy(alpha = alpha))
                    },
                    startX = cx - rx,
                    endX = cx + rx,
                ),
                topLeft = Offset(cx - rx, cy),
                size = Size(rx * 2f, skirtH * 0.56f),
            )

            // 3. Tutup atas bevel chrome luar
            drawOval(
                color = if (isMissed) MISS_CRACK.copy(alpha = alpha) else Color(0xFFF5F8FF).copy(alpha = alpha),
                topLeft = Offset(cx - rx * 1.01f, cy - ry * 1.01f),
                size = Size(rx * 2.02f, ry * 2.02f),
            )
            // Permukaan glossy berwarna permata
            drawOval(
                brush = Brush.radialGradient(
                    colors = if (isMissed) {
                        listOf(MISS_CRACK.copy(alpha = alpha), MISS_DARK.copy(alpha = alpha), Color(0xFF1F070C).copy(alpha = alpha))
                    } else {
                        listOf(Color.White.copy(alpha = 0.88f * alpha), color.copy(alpha = alpha), darkColor.copy(alpha = alpha))
                    },
                    center = Offset(cx, cy - ry * 0.24f),
                    radius = rx * 1.12f,
                ),
                topLeft = Offset(cx - rx * 0.90f, cy - ry * 0.90f),
                size = Size(rx * 1.80f, ry * 1.80f),
            )

            // 4. Kubah putih terang & highlight specular atau garis retak X untuk MISS
            if (isMissed) {
                val crossX = rx * 0.48f
                val crossY = ry * 0.50f
                val strokeW = (rx * 0.14f).coerceAtLeast(2.2f)
                drawLine(
                    color = Color(0xFFFFD6DC).copy(alpha = alpha * 0.9f),
                    start = Offset(cx - crossX, cy - crossY),
                    end = Offset(cx + crossX, cy + crossY),
                    strokeWidth = strokeW,
                    cap = StrokeCap.Round,
                )
                drawLine(
                    color = Color(0xFFFFD6DC).copy(alpha = alpha * 0.9f),
                    start = Offset(cx + crossX, cy - crossY),
                    end = Offset(cx - crossX, cy + crossY),
                    strokeWidth = strokeW,
                    cap = StrokeCap.Round,
                )
            } else {
                drawOval(
                    color = Color.White.copy(alpha = 0.36f * alpha),
                    topLeft = Offset(cx - rx * 0.60f, cy - ry * 0.72f),
                    size = Size(rx * 1.20f, ry * 1.12f),
                )
                drawOval(
                    brush = Brush.radialGradient(
                        colors = listOf(
                            Color.White.copy(alpha = alpha),
                            Color(0xFFEEF5FF).copy(alpha = 0.94f * alpha),
                            color.copy(alpha = 0.32f * alpha),
                        ),
                        center = Offset(cx, cy - ry * 0.36f),
                        radius = rx * 0.56f,
                    ),
                    topLeft = Offset(cx - rx * 0.48f, cy - ry * 0.66f),
                    size = Size(rx * 0.96f, ry * 0.92f),
                )
                // Specular arc atas untuk kesan permata kaca 3D
                drawArc(
                    color = Color.White.copy(alpha = 0.78f * alpha),
                    startAngle = 205f,
                    sweepAngle = 70f,
                    useCenter = false,
                    topLeft = Offset(cx - rx * 0.80f, cy - ry * 0.82f),
                    size = Size(rx * 1.60f, ry * 1.60f),
                    style = Stroke(width = (rx * 0.08f).coerceAtLeast(1.4f), cap = StrokeCap.Round),
                )
            }
        }
    }

    private fun DrawScope.drawParticles(m: HighwayMetrics, engine: GameEngine) {
        val od = engine.overdriveGlow
        for (p in engine.particles) {
            if (!p.active) continue
            val t = p.life / p.maxLife
            val alpha = (1f - t).coerceIn(0f, 1f)
            val baseX = laneCenterX(m, p.lane, 1.0f)
            val color = if (od > 0.35f) {
                when {
                    t < 0.28f -> Color.White
                    t < 0.62f -> OVERDRIVE_CYAN
                    else -> OVERDRIVE_GOLD
                }
            } else {
                when {
                    t < 0.25f -> Color.White
                    t < 0.6f -> Color(0xFFFFD600)
                    else -> Color(0xFFFF6D00)
                }
            }
            drawCircle(
                color = color.copy(alpha = alpha),
                radius = p.size * 1.18f * (1f - t * 0.45f),
                center = Offset(baseX + p.x, m.hitY + p.y),
            )
        }
    }

    companion object {
        private val OVERDRIVE_CYAN = Color(0xFF00E5FF)
        private val OVERDRIVE_GOLD = Color(0xFFFFC400)
        private val OVERDRIVE_MAGENTA = Color(0xFFFF2E93)
        private val MISS_DARK = Color(0xFF6B1422)
        private val MISS_CRACK = Color(0xFFFF3855)
    }
}
