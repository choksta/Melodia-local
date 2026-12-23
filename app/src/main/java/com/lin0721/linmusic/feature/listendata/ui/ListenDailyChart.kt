package com.lin0721.linmusic.feature.listendata.ui

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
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
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.lin0721.linmusic.core.i18n.S
import com.lin0721.linmusic.core.ui.theme.LocalUiMotion
import com.lin0721.linmusic.core.ui.theme.MelodiaColors
import com.lin0721.linmusic.core.ui.theme.MelodiaSpacing
import com.lin0721.linmusic.core.ui.theme.melodiaNumberStyle
import com.lin0721.linmusic.feature.listendata.domain.DayDuration
import kotlin.math.roundToInt

private val ChartHeight = 132.dp
private val TooltipShape = RoundedCornerShape(8.dp)

@Composable
fun ListenDailyChartSection(
    days: List<DayDuration>,
    listenDays: Int,
    peakDayIndex: Int,
    dailyAverageMinutes: Int?,
    vsPreviousPercent: Int?,
    songCount: Int,
    progress: Float,
    selectedIndex: Int?,
    onSelect: (Int?) -> Unit
) {
    if (days.isEmpty()) return
    val ld = S.social.listenData
    val safePeakIndex = when {
        peakDayIndex in days.indices -> peakDayIndex
        else -> days.indices.maxByOrNull { days[it].minutes } ?: 0
    }
    val peakDay = days[safePeakIndex]
    val displayListenDays = if (listenDays > 0) listenDays else days.count { it.minutes > 0 }

    Column(modifier = Modifier.fillMaxWidth().padding(top = MelodiaSpacing.lg)) {
        SectionEyebrow(text = ld.dailyDurationTitle)

        if (peakDay.minutes > 0) {
            Text(
                text = ld.dailyStatement(displayListenDays, peakDay.fullLabel, peakDay.minutes),
                color = MelodiaColors.TextPrimary,
                fontSize = 20.sp,
                fontWeight = FontWeight.Bold,
                lineHeight = 28.sp
            )
        }

        // 指标行：日均 / 比上一期 / 歌曲数
        Row(
            modifier = Modifier.fillMaxWidth().padding(top = MelodiaSpacing.md),
            horizontalArrangement = Arrangement.spacedBy(MelodiaSpacing.lg)
        ) {
            if (dailyAverageMinutes != null) {
                MetricItem(
                    valueText = dailyAverageMinutes.byProgress(progress).toString(),
                    label = ld.dailyAverageLabel,
                    valueColor = MelodiaColors.TextPrimary
                )
            }
            if (vsPreviousPercent != null) {
                val sign = if (vsPreviousPercent >= 0) "+" else ""
                MetricItem(
                    valueText = "$sign$vsPreviousPercent%",
                    label = ld.vsPreviousPeriodLabel,
                    valueColor = if (vsPreviousPercent >= 0) MelodiaColors.Success else MelodiaColors.TextSecondary
                )
            }
            if (songCount > 0) {
                MetricItem(
                    valueText = songCount.byProgress(progress).toString(),
                    label = ld.unitSongsFallback,
                    valueColor = MelodiaColors.TextPrimary
                )
            }
        }

        Spacer(Modifier.height(MelodiaSpacing.md + MelodiaSpacing.xs))

        AreaCurveChart(
            days = days,
            peakIndex = safePeakIndex,
            progress = progress,
            selectedIndex = selectedIndex,
            onSelect = onSelect
        )
    }
}

@Composable
private fun MetricItem(
    valueText: String,
    label: String,
    valueColor: Color
) {
    Column {
        Text(
            text = valueText,
            style = melodiaNumberStyle(
                LocalTextStyle.current.copy(
                    color = valueColor,
                    fontSize = 20.sp,
                    fontWeight = FontWeight.Bold
                )
            ),
            maxLines = 1
        )
        Text(
            text = label,
            color = MelodiaColors.TextTertiary,
            fontSize = 11.sp,
            maxLines = 1,
            modifier = Modifier.padding(top = MelodiaSpacing.xxs)
        )
    }
}

@Composable
private fun AreaCurveChart(
    days: List<DayDuration>,
    peakIndex: Int,
    progress: Float,
    selectedIndex: Int?,
    onSelect: (Int?) -> Unit
) {
    val ld = S.social.listenData
    val motion = LocalUiMotion.current
    val density = LocalDensity.current
    val accent = MelodiaColors.Accent
    val accentText = MelodiaColors.AccentText
    val guideColor = MelodiaColors.Divider
    val pageFill = MelodiaColors.PageFill
    val maxMinutes = remember(days) { days.maxOf { it.minutes }.coerceAtLeast(1) }
    val selectedDay = selectedIndex?.let { days.getOrNull(it) }
    val activeDotScale by animateFloatAsState(
        targetValue = if (selectedDay != null) 1f else 0f,
        animationSpec = motion.spring(dampingRatio = 0.55f, stiffness = 420f),
        label = "chart_dot_scale"
    )
    val peakAlpha = ((progress - 0.65f) / 0.35f).coerceIn(0f, 1f)

    BoxWithConstraints(modifier = Modifier.fillMaxWidth().height(ChartHeight)) {
        val widthPx = with(density) { maxWidth.toPx() }
        val heightPx = with(density) { maxHeight.toPx() }
        val topPaddingPx = with(density) { 26.dp.toPx() }
        val bottomPaddingPx = with(density) { 10.dp.toPx() }
        val usableHeight = (heightPx - topPaddingPx - bottomPaddingPx).coerceAtLeast(1f)

        val points = remember(days, maxMinutes, widthPx, topPaddingPx, usableHeight) {
            days.mapIndexed { index, day ->
                val x = if (days.size <= 1) widthPx / 2f else widthPx * index / (days.size - 1)
                val y = topPaddingPx + usableHeight * (1f - day.minutes.toFloat() / maxMinutes)
                Offset(x, y)
            }
        }

        Canvas(modifier = Modifier.fillMaxSize()) {
            if (points.isEmpty()) return@Canvas

            val linePath = Path().apply {
                moveTo(points.first().x, points.first().y)
                for (i in 1 until points.size) {
                    val prev = points[i - 1]
                    val curr = points[i]
                    val cx = (prev.x + curr.x) / 2f
                    cubicTo(cx, prev.y, cx, curr.y, curr.x, curr.y)
                }
            }
            val fillPath = Path().apply {
                addPath(linePath)
                lineTo(points.last().x, heightPx)
                lineTo(points.first().x, heightPx)
                close()
            }

            clipRect(right = size.width * progress) {
                drawPath(
                    path = fillPath,
                    brush = Brush.verticalGradient(
                        0f to accent.copy(alpha = 0.36f),
                        1f to accent.copy(alpha = 0f),
                        startY = topPaddingPx,
                        endY = heightPx
                    )
                )
                drawPath(
                    path = linePath,
                    color = accent,
                    style = Stroke(width = 2.4.dp.toPx(), cap = StrokeCap.Round)
                )
            }

            if (selectedIndex != null && selectedIndex in points.indices && activeDotScale > 0.01f) {
                val p = points[selectedIndex]
                drawLine(
                    color = guideColor,
                    start = Offset(p.x, topPaddingPx * 0.6f),
                    end = Offset(p.x, heightPx),
                    strokeWidth = 1.dp.toPx()
                )
                drawCircle(
                    color = accent.copy(alpha = 0.28f),
                    radius = 9.dp.toPx() * activeDotScale,
                    center = p
                )
                drawCircle(
                    color = pageFill,
                    radius = 5.dp.toPx() * activeDotScale,
                    center = p
                )
                drawCircle(
                    color = accent,
                    radius = 3.2.dp.toPx() * activeDotScale,
                    center = p
                )
            }
        }

        // 未选中时显示峰值标签
        if (selectedDay == null && peakIndex in points.indices && days[peakIndex].minutes > 0) {
            val peakPoint = points[peakIndex]
            val estHalfWidthPx = with(density) { 26.dp.toPx() }
            val clampedX = (peakPoint.x - estHalfWidthPx).coerceIn(0f, (widthPx - estHalfWidthPx * 2f).coerceAtLeast(0f))
            Text(
                text = ld.shortMinutes(days[peakIndex].minutes),
                style = melodiaNumberStyle(
                    LocalTextStyle.current.copy(
                        color = accentText,
                        fontSize = 11.sp,
                        fontWeight = FontWeight.SemiBold
                    )
                ),
                maxLines = 1,
                modifier = Modifier
                    .offset { IntOffset(clampedX.roundToInt(), (peakPoint.y - 22.dp.toPx()).coerceAtLeast(0f).roundToInt()) }
                    .alpha(peakAlpha)
            )
        }

        // 选中日浮动气泡
        if (selectedDay != null && selectedIndex != null && selectedIndex in points.indices) {
            val selPoint = points[selectedIndex]
            val estHalfWidthPx = with(density) { 54.dp.toPx() }
            val clampedX = (selPoint.x - estHalfWidthPx).coerceIn(0f, (widthPx - estHalfWidthPx * 2f).coerceAtLeast(0f))
            val tipY = (selPoint.y - with(density) { 34.dp.toPx() }).coerceAtLeast(0f)
            Box(
                modifier = Modifier
                    .offset { IntOffset(clampedX.roundToInt(), tipY.roundToInt()) }
                    .clip(TooltipShape)
                    .background(MelodiaColors.TextPrimary)
                    .padding(horizontal = 9.dp, vertical = 4.dp)
            ) {
                Text(
                    text = ld.dailyDetailTrailing(selectedDay.fullLabel, selectedDay.minutes),
                    style = melodiaNumberStyle(
                        LocalTextStyle.current.copy(
                            color = MelodiaColors.InverseText,
                            fontSize = 11.sp,
                            fontWeight = FontWeight.SemiBold
                        )
                    ),
                    maxLines = 1
                )
            }
        }

        // 按列划分点击命中区
        Row(modifier = Modifier.fillMaxSize()) {
            days.forEachIndexed { index, _ ->
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxSize()
                        .clickable(
                            interactionSource = remember { MutableInteractionSource() },
                            indication = null
                        ) { onSelect(if (selectedIndex == index) null else index) }
                )
            }
        }
    }

    // 横轴标签
    Row(modifier = Modifier.fillMaxWidth().padding(top = MelodiaSpacing.xs)) {
        days.forEachIndexed { index, day ->
            Text(
                text = day.label,
                color = if (selectedIndex == index) MelodiaColors.TextPrimary else MelodiaColors.TextTertiary,
                fontSize = 11.sp,
                textAlign = TextAlign.Center,
                maxLines = 1,
                modifier = Modifier.weight(1f)
            )
        }
    }
}
