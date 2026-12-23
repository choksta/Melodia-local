package com.lin0721.linmusic.feature.listendata.ui

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.LocalTextStyle
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.lin0721.linmusic.core.i18n.S
import com.lin0721.linmusic.core.ui.theme.LocalUiMotion
import com.lin0721.linmusic.core.ui.theme.MelodiaColors
import com.lin0721.linmusic.core.ui.theme.MelodiaSpacing
import com.lin0721.linmusic.core.ui.theme.melodiaNumberStyle
import com.lin0721.linmusic.feature.listendata.domain.TimePeriod

private val RingSize = 148.dp
private val RingStroke = 14.dp
private const val RingSegmentGapDegrees = 3f

// 由主色按透明度梯度派生六段颜色，最常听时段保持满色，跟随皮肤主色变化
private fun periodSegmentColors(periods: List<TimePeriod>, accent: Color): List<Color> {
    if (periods.isEmpty()) return emptyList()
    val alphaSteps = listOf(0.82f, 0.66f, 0.52f, 0.38f, 0.25f, 0.16f)
    val rankByIndex = periods.indices
        .sortedByDescending { periods[it].minutes }
        .withIndex()
        .associate { (rank, idx) -> idx to rank }
    return periods.indices.map { index ->
        val rank = rankByIndex[index] ?: periods.lastIndex
        val alpha = if (rank == 0) 1f else alphaSteps.getOrElse(rank - 1) { 0.16f }
        accent.copy(alpha = alpha)
    }
}

@Composable
fun ListenPeriodRingSection(
    periods: List<TimePeriod>,
    progress: Float,
    selectedIndex: Int?,
    onSelect: (Int?) -> Unit
) {
    if (periods.isEmpty()) return
    val ld = S.social.listenData
    val totalMinutes = remember(periods) { periods.sumOf { it.minutes } }
    if (totalMinutes <= 0) return

    val topIndex = remember(periods) {
        periods.indices.maxByOrNull { periods[it].minutes } ?: 0
    }
    val topPeriod = periods[topIndex]
    val topPercent = if (topPeriod.sharePercent > 0) topPeriod.sharePercent else topPeriod.minutes * 100 / totalMinutes
    val accent = MelodiaColors.Accent
    val trackColor = MelodiaColors.Overlay.copy(alpha = 0.08f)
    val segmentColors = remember(periods, accent) { periodSegmentColors(periods, accent) }

    val activeIndex = selectedIndex?.takeIf { it in periods.indices }
    val displayIndex = activeIndex ?: topIndex
    val displayPeriod = periods[displayIndex]
    val displayPercent = if (displayPeriod.sharePercent > 0) {
        displayPeriod.sharePercent
    } else {
        displayPeriod.minutes * 100 / totalMinutes
    }

    val motion = LocalUiMotion.current

    Column(modifier = Modifier.fillMaxWidth().padding(top = MelodiaSpacing.lg)) {
        SectionEyebrow(text = ld.timePreferenceTitle)

        Text(
            text = ld.dayPartStatement(topPeriod.label, topPercent),
            color = MelodiaColors.TextPrimary,
            fontSize = 18.sp,
            fontWeight = FontWeight.Bold,
            lineHeight = 26.sp
        )

        Row(
            modifier = Modifier.fillMaxWidth().padding(top = MelodiaSpacing.md),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(MelodiaSpacing.lg)
        ) {
            Box(
                modifier = Modifier.size(RingSize),
                contentAlignment = Alignment.Center
            ) {
                Canvas(modifier = Modifier.fillMaxSize().padding(RingStroke / 2)) {
                    drawArc(
                        color = trackColor,
                        startAngle = 0f,
                        sweepAngle = 360f,
                        useCenter = false,
                        style = Stroke(width = RingStroke.toPx())
                    )
                    var startAngle = -90f
                    periods.forEachIndexed { index, period ->
                        val fraction = period.minutes.toFloat() / totalMinutes
                        val fullSweep = fraction * 360f
                        val segProgress = itemProgress(progress, index, periods.size)
                        val sweep = ((fullSweep - RingSegmentGapDegrees).coerceAtLeast(0f)) * segProgress
                        val segAlpha = if (activeIndex == null || activeIndex == index) 1f else 0.28f
                        if (sweep > 0.2f) {
                            drawArc(
                                color = segmentColors[index].copy(alpha = segmentColors[index].alpha * segAlpha),
                                startAngle = startAngle,
                                sweepAngle = sweep,
                                useCenter = false,
                                style = Stroke(width = RingStroke.toPx(), cap = StrokeCap.Butt)
                            )
                        }
                        startAngle += fullSweep
                    }
                }

                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Text(
                        text = displayPeriod.label,
                        color = MelodiaColors.TextPrimary,
                        fontSize = 18.sp,
                        fontWeight = FontWeight.Bold,
                        maxLines = 1
                    )
                    val subtitle = if (activeIndex == null) {
                        "$displayPercent%"
                    } else {
                        "${ld.shortMinutes(displayPeriod.minutes)} · $displayPercent%"
                    }
                    Text(
                        text = subtitle,
                        style = melodiaNumberStyle(
                            LocalTextStyle.current.copy(
                                color = MelodiaColors.TextTertiary,
                                fontSize = 11.sp
                            )
                        ),
                        maxLines = 1,
                        modifier = Modifier.padding(top = MelodiaSpacing.xxs)
                    )
                }
            }

            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(MelodiaSpacing.xs + 2.dp)
            ) {
                periods.forEachIndexed { index, period ->
                    val isSelected = activeIndex == index
                    val targetAlpha = if (activeIndex == null || isSelected) 1f else 0.38f
                    val rowAlpha by animateFloatAsState(
                        targetValue = targetAlpha,
                        animationSpec = motion.spring(dampingRatio = 0.8f, stiffness = 420f),
                        label = "period_legend_alpha"
                    )
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier
                            .fillMaxWidth()
                            .alpha(rowAlpha)
                            .clip(RoundedCornerShape(6.dp))
                            .background(if (isSelected) MelodiaColors.CardSurface else Color.Transparent)
                            .clickable(
                                interactionSource = remember { MutableInteractionSource() },
                                indication = null
                            ) { onSelect(if (isSelected) null else index) }
                            .padding(horizontal = MelodiaSpacing.xs + 2.dp, vertical = 3.dp)
                    ) {
                        Box(
                            modifier = Modifier
                                .size(8.dp)
                                .clip(RoundedCornerShape(2.dp))
                                .background(segmentColors[index])
                        )
                        Spacer(Modifier.width(MelodiaSpacing.sm))
                        Text(
                            text = period.label,
                            color = if (isSelected) MelodiaColors.TextPrimary else MelodiaColors.TextSecondary,
                            fontSize = 12.sp,
                            fontWeight = if (isSelected) FontWeight.SemiBold else FontWeight.Normal,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f)
                        )
                        Text(
                            text = ld.shortMinutes(period.minutes),
                            style = melodiaNumberStyle(
                                LocalTextStyle.current.copy(
                                    color = if (isSelected) MelodiaColors.TextPrimary else MelodiaColors.TextTertiary,
                                    fontSize = 12.sp
                                )
                            ),
                            maxLines = 1
                        )
                    }
                }
            }
        }
    }
}
