package com.example

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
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
import androidx.compose.material.icons.rounded.LibraryMusic
import androidx.compose.material.icons.rounded.Replay
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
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
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.compose.AsyncImage
import com.example.ui.theme.JudgeGood
import com.example.ui.theme.JudgeGreat
import com.example.ui.theme.JudgeMiss
import com.example.ui.theme.JudgePerfect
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

@Composable
fun ResultsScreen(
    result: SessionResult,
    onPlayAgain: () -> Unit,
    onEditChart: () -> Unit,
    onBackHome: () -> Unit,
) {
    BackHandler { onBackHome() }
    val previewBackdrop = if (LocalInspectionMode.current) {
        painterResource(R.drawable.img_concert_arena_live)
    } else null
    val totalJudged = (result.perfectCount + result.greatCount + result.goodCount + result.missCount)
        .coerceAtLeast(1)
    val badgeColor = rankColor(result.rank)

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
                        listOf(StageObsidian.copy(alpha = 0.78f), StageObsidian.copy(alpha = 0.90f))
                    )
                )
        )

        Column(
            modifier = Modifier
                .fillMaxSize()
                .windowInsetsPadding(WindowInsets.safeDrawing)
                .padding(horizontal = 24.dp, vertical = 14.dp),
            verticalArrangement = Arrangement.SpaceBetween,
        ) {
            // Header
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column {
                    Text(
                        text = stringResource(R.string.label_results),
                        style = MaterialTheme.typography.headlineMedium,
                        color = NeonCyan,
                    )
                    Text(
                        text = "${result.trackTitle} • ${result.difficulty.displayName}",
                        style = MaterialTheme.typography.bodyLarge,
                        color = TextSecondary,
                    )
                }
                if (result.isNewHighScore) {
                    Surface(
                        shape = RoundedCornerShape(20.dp),
                        color = NeonGold.copy(alpha = 0.18f),
                        border = BorderStroke(1.5.dp, NeonGold),
                    ) {
                        Text(
                            text = stringResource(R.string.label_new_high_score),
                            style = MaterialTheme.typography.labelLarge,
                            color = NeonGold,
                            modifier = Modifier.padding(horizontal = 14.dp, vertical = 6.dp),
                        )
                    }
                }
            }

            // Center Summary Card
            Surface(
                shape = RoundedCornerShape(22.dp),
                color = StageAbyss.copy(alpha = 0.88f),
                border = BorderStroke(1.5.dp, badgeColor.copy(alpha = 0.65f)),
                modifier = Modifier.fillMaxWidth().weight(1f).padding(vertical = 12.dp),
            ) {
                Row(
                    modifier = Modifier.fillMaxSize().padding(20.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(24.dp),
                ) {
                    // Rank Circle + Score
                    Column(
                        horizontalAlignment = Alignment.CenterHorizontally,
                        modifier = Modifier.weight(0.38f),
                    ) {
                        Box(
                            contentAlignment = Alignment.Center,
                            modifier = Modifier
                                .size(96.dp)
                                .clip(CircleShape)
                                .background(badgeColor.copy(alpha = 0.14f))
                                .border(4.dp, badgeColor, CircleShape),
                        ) {
                            Text(
                                text = result.rank,
                                style = MaterialTheme.typography.displayLarge.copy(fontSize = 38.sp),
                                color = badgeColor,
                            )
                        }
                        Spacer(modifier = Modifier.height(10.dp))
                        Text(
                            text = stringResource(R.string.label_score),
                            style = MaterialTheme.typography.labelSmall,
                            color = TextSecondary,
                        )
                        Text(
                            text = "%,d".format(result.score),
                            style = MaterialTheme.typography.displayMedium.copy(fontWeight = FontWeight.ExtraBold),
                            color = TextPrimary,
                        )
                    }

                    // Stats & Judgment Bars
                    Column(
                        modifier = Modifier.weight(0.62f),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(12.dp),
                        ) {
                            ResultStatTile("AKURASI", "%.1f%%".format(result.accuracy), NeonCyan, Modifier.weight(1f))
                            ResultStatTile("MAX COMBO", "${result.maxCombo}x", NeonGold, Modifier.weight(1f))
                            ResultStatTile("TERTINGGI", "%,d".format(maxOf(result.score, result.previousHighScore)), NeonMagenta, Modifier.weight(1f))
                        }

                        Spacer(modifier = Modifier.height(2.dp))
                        JudgmentBarRow("PERFECT", result.perfectCount, totalJudged, JudgePerfect)
                        JudgmentBarRow("GREAT", result.greatCount, totalJudged, JudgeGreat)
                        JudgmentBarRow("GOOD", result.goodCount, totalJudged, JudgeGood)
                        JudgmentBarRow("MISS", result.missCount, totalJudged, JudgeMiss)
                    }
                }
            }

            // Actions
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                OutlinedButton(
                    onClick = onBackHome,
                    shape = RoundedCornerShape(12.dp),
                    border = BorderStroke(1.dp, StageBorder),
                    modifier = Modifier.weight(1f).height(50.dp).testTag("results_home_button"),
                ) {
                    Icon(Icons.Rounded.LibraryMusic, null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(6.dp))
                    Text(stringResource(R.string.action_choose_song), style = MaterialTheme.typography.labelLarge)
                }
                OutlinedButton(
                    onClick = onEditChart,
                    shape = RoundedCornerShape(12.dp),
                    border = BorderStroke(1.dp, NeonCyan.copy(alpha = 0.65f)),
                    modifier = Modifier.weight(1f).height(50.dp),
                ) {
                    Icon(Icons.Rounded.EditNote, null, tint = NeonCyan, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(6.dp))
                    Text(stringResource(R.string.action_edit_chart), color = NeonCyan, style = MaterialTheme.typography.labelLarge)
                }
                Button(
                    onClick = onPlayAgain,
                    colors = ButtonDefaults.buttonColors(containerColor = NeonCyan, contentColor = StageObsidian),
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier.weight(1.2f).height(50.dp).testTag("results_play_again_button"),
                ) {
                    Icon(Icons.Rounded.Replay, null, modifier = Modifier.size(20.dp))
                    Spacer(Modifier.width(6.dp))
                    Text(stringResource(R.string.action_play_again), style = MaterialTheme.typography.labelLarge)
                }
            }
        }
    }
}

@Composable
private fun ResultStatTile(label: String, value: String, color: Color, modifier: Modifier) {
    Surface(
        shape = RoundedCornerShape(12.dp),
        color = StageSurface,
        border = BorderStroke(1.dp, color.copy(alpha = 0.4f)),
        modifier = modifier,
    ) {
        Column(
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 7.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Text(text = label, style = MaterialTheme.typography.labelSmall, color = TextSecondary)
            Text(text = value, style = MaterialTheme.typography.titleLarge, color = color)
        }
    }
}

@Composable
private fun JudgmentBarRow(label: String, count: Int, total: Int, color: Color) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelMedium,
            color = color,
            modifier = Modifier.width(68.dp),
        )
        LinearProgressIndicator(
            progress = { (count.toFloat() / total).coerceIn(0f, 1f) },
            color = color,
            trackColor = StageSurfaceHigh,
            modifier = Modifier.weight(1f).height(8.dp).clip(RoundedCornerShape(4.dp)),
        )
        Text(
            text = count.toString(),
            style = MaterialTheme.typography.labelMedium,
            color = TextPrimary,
            modifier = Modifier.width(40.dp),
        )
    }
}
