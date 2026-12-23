package com.lin0721.linmusic.desktop.ui.listendata

import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.hoverable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsHoveredAsState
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
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.input.pointer.PointerIcon
import androidx.compose.ui.input.pointer.onPointerEvent
import androidx.compose.ui.input.pointer.pointerHoverIcon
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.lin0721.linmusic.core.i18n.S
import com.lin0721.linmusic.desktop.ui.components.uiSpring
import com.lin0721.linmusic.desktop.ui.theme.DesktopColors
import com.lin0721.linmusic.desktop.ui.theme.numericTextStyle
import com.lin0721.linmusic.feature.listendata.domain.DayDuration
import com.lin0721.linmusic.feature.listendata.domain.ListenReport
import com.lin0721.linmusic.feature.listendata.domain.TimePeriod
import com.lin0721.linmusic.feature.listendata.domain.YearStat
import com.lin0721.linmusic.feature.listendata.domain.toHoursText
import com.lin0721.linmusic.feature.listendata.ui.itemProgress
import kotlin.math.roundToInt

private const val NO_SELECTION = -1

@Composable
internal fun DailyDurationSection(
    report: ListenReport,
    dailyAverageMinutes: Int?,
    vsPreviousPercent: Int?,
    enterProgress: Float,
    modifier: Modifier = Modifier
) {
    val strings = S.social.listenData
    val days = report.dailyDurations
    if (days.isEmpty()) return

    val peakIdx = report.peakDayIndex.takeIf { it in days.indices }
    val peakDay = peakIdx?.let { days[it] }

    Column(modifier = modifier.fillMaxWidth()) {
        SectionHeader(strings.dailyDurationTitle)
        if (peakDay != null && report.listenDays > 0) {
            val statement = strings.dailyStatement(report.listenDays, peakDay.fullLabel, peakDay.minutes)
            Text(
                text = statement,
                color = DesktopColors.TextPrimary,
                fontSize = 20.sp,
                fontWeight = FontWeight.Bold,
                lineHeight = 28.sp
            )
            Spacer(Modifier.height(14.dp))
        }
        Row(horizontalArrangement = Arrangement.spacedBy(24.dp)) {
            if (dailyAverageMinutes != null && dailyAverageMinutes > 0) {
                MetricItem(
                    value = dailyAverageMinutes.toString(),
                    label = "${strings.dailyAverageLabel} ${strings.unitMinutes}",
                    valueColor = DesktopColors.TextPrimary
                )
            }
            if (vsPreviousPercent != null) {
                val sign = if (vsPreviousPercent >= 0) "+" else ""
                MetricItem(
                    value = "$sign$vsPreviousPercent%",
                    label = strings.vsPreviousPeriodLabel,
                    valueColor = if (vsPreviousPercent >= 0) DesktopColors.Success else DesktopColors.TextGray
                )
            }
            if (report.songCount > 0) {
                MetricItem(
                    value = report.songCount.toString(),
                    label = strings.unitSongsFallback,
                    valueColor = DesktopColors.TextPrimary
                )
            }
        }
        Spacer(Modifier.height(18.dp))
        DailyAreaChart(
            days = days,
            peakIndex = peakIdx ?: NO_SELECTION,
            enterProgress = enterProgress
        )
    }
}

@Composable
private fun MetricItem(value: String, label: String, valueColor: Color) {
    Column {
        Text(
            text = value,
            color = valueColor,
            fontSize = 20.sp,
            fontWeight = FontWeight.Bold,
            style = numericTextStyle()
        )
        Text(text = label, color = DesktopColors.TextTertiary, fontSize = 11.sp)
    }
}

@OptIn(ExperimentalComposeUiApi::class)
@Composable
private fun DailyAreaChart(
    days: List<DayDuration>,
    peakIndex: Int,
    enterProgress: Float
) {
    val strings = S.social.listenData
    val accent = DesktopColors.Accent
    val accentText = DesktopColors.AccentText
    val guideColor = DesktopColors.TextPrimary.copy(alpha = 0.28f)
    val dotBg = DesktopColors.TextPrimary
    val tipBg = DesktopColors.TextPrimary
    val tipFg = DesktopColors.Pane
    val maxMinutes = remember(days) { days.maxOfOrNull { it.minutes }?.coerceAtLeast(1) ?: 1 }

    var selectedIndex by remember(days) { mutableIntStateOf(NO_SELECTION) }
    var hoveredIndex by remember(days) { mutableIntStateOf(NO_SELECTION) }
    val activeIndex = when {
        hoveredIndex in days.indices -> hoveredIndex
        selectedIndex in days.indices -> selectedIndex
        else -> NO_SELECTION
    }
    val bubbleScale by animateFloatAsState(
        targetValue = if (activeIndex != NO_SELECTION) 1f else 0f,
        animationSpec = uiSpring(dampingRatio = 0.6f, stiffness = Spring.StiffnessMedium),
        label = "dailyTipScale"
    )
    val density = LocalDensity.current

    Column(Modifier.fillMaxWidth()) {
        BoxWithConstraints(
            modifier = Modifier
                .fillMaxWidth()
                .height(132.dp)
                .pointerHoverIcon(PointerIcon.Hand)
                .onPointerEvent(PointerEventType.Move) { event ->
                    val x = event.changes.firstOrNull()?.position?.x ?: return@onPointerEvent
                    val w = size.width.toFloat().coerceAtLeast(1f)
                    val idx = if (days.size <= 1) 0 else ((x / w) * (days.size - 1)).roundToInt().coerceIn(0, days.lastIndex)
                    hoveredIndex = idx
                }
                .onPointerEvent(PointerEventType.Exit) { hoveredIndex = NO_SELECTION }
                .clickable(
                    interactionSource = remember { MutableInteractionSource() },
                    indication = null
                ) {
                    if (hoveredIndex in days.indices) {
                        selectedIndex = if (selectedIndex == hoveredIndex) NO_SELECTION else hoveredIndex
                    }
                }
        ) {
            val widthPx = with(density) { maxWidth.toPx() }.coerceAtLeast(1f)
            val heightPx = with(density) { maxHeight.toPx() }.coerceAtLeast(1f)

            fun pointX(index: Int): Float =
                if (days.size <= 1) widthPx / 2f else index.toFloat() / (days.size - 1) * widthPx

            fun pointY(minutes: Int): Float =
                heightPx * (0.86f - (minutes.toFloat() / maxMinutes) * 0.66f)

            Canvas(
                modifier = Modifier
                    .fillMaxSize()
                    .drawWithContent {
                        clipRect(right = size.width * enterProgress) {
                            this@drawWithContent.drawContent()
                        }
                    }
            ) {
                val points = days.mapIndexed { idx, d -> Offset(pointX(idx), pointY(d.minutes)) }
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
                    lineTo(points.last().x, size.height)
                    lineTo(points.first().x, size.height)
                    close()
                }
                drawPath(
                    path = fillPath,
                    brush = Brush.verticalGradient(
                        0f to accent.copy(alpha = 0.4f),
                        1f to accent.copy(alpha = 0f)
                    )
                )
                drawPath(
                    path = linePath,
                    color = accentText,
                    style = Stroke(width = 2.4.dp.toPx(), cap = StrokeCap.Round)
                )
            }

            if (activeIndex in days.indices) {
                val x = pointX(activeIndex)
                val y = pointY(days[activeIndex].minutes)
                Box(
                    Modifier
                        .offset { IntOffset(x.roundToInt(), 0) }
                        .width(1.dp)
                        .height(maxHeight)
                        .background(Brush.verticalGradient(listOf(Color.Transparent, guideColor)))
                )
                Box(
                    Modifier
                        .offset { IntOffset((x - 5.dp.toPx()).roundToInt(), (y - 5.dp.toPx()).roundToInt()) }
                        .size(10.dp)
                        .graphicsLayer {
                            scaleX = bubbleScale
                            scaleY = bubbleScale
                        }
                        .background(dotBg, RoundedCornerShape(999.dp))
                )
                val tipX = x.coerceIn(with(density) { 56.dp.toPx() }, (widthPx - with(density) { 56.dp.toPx() }).coerceAtLeast(with(density) { 56.dp.toPx() }))
                val tipY = (y - with(density) { 36.dp.toPx() }).coerceAtLeast(0f)
                Box(
                    Modifier
                        .offset { IntOffset((tipX - 54.dp.toPx()).roundToInt(), tipY.roundToInt()) }
                        .graphicsLayer {
                            alpha = bubbleScale
                            scaleX = 0.85f + 0.15f * bubbleScale
                            scaleY = 0.85f + 0.15f * bubbleScale
                        }
                        .clip(RoundedCornerShape(8.dp))
                        .background(tipBg)
                        .padding(horizontal = 8.dp, vertical = 4.dp)
                ) {
                    val day = days[activeIndex]
                    Text(
                        text = strings.dailyDetailTrailing(day.fullLabel, day.minutes),
                        color = tipFg,
                        fontSize = 11.sp,
                        fontWeight = FontWeight.SemiBold,
                        style = numericTextStyle(),
                        maxLines = 1
                    )
                }
            } else if (peakIndex in days.indices && enterProgress > 0.65f) {
                val px = pointX(peakIndex)
                val py = pointY(days[peakIndex].minutes)
                val labelAlpha = ((enterProgress - 0.65f) / 0.35f).coerceIn(0f, 1f)
                val clampedX = px.coerceIn(with(density) { 28.dp.toPx() }, (widthPx - with(density) { 28.dp.toPx() }).coerceAtLeast(with(density) { 28.dp.toPx() }))
                Text(
                    text = strings.shortMinutes(days[peakIndex].minutes),
                    color = accentText,
                    fontSize = 11.sp,
                    fontWeight = FontWeight.SemiBold,
                    style = numericTextStyle(),
                    modifier = Modifier
                        .offset { IntOffset((clampedX - 20.dp.toPx()).roundToInt(), (py - 22.dp.toPx()).coerceAtLeast(0f).roundToInt()) }
                        .graphicsLayer { alpha = labelAlpha }
                )
            }
        }
        Spacer(Modifier.height(6.dp))
        BoxWithConstraints(modifier = Modifier.fillMaxWidth().height(16.dp)) {
            val widthPx = with(density) { maxWidth.toPx() }
            days.forEachIndexed { idx, day ->
                if (day.label.isNotBlank()) {
                    val x = if (days.size <= 1) widthPx / 2f else idx.toFloat() / (days.size - 1) * widthPx
                    val offsetPx = (x - with(density) { 12.dp.toPx() }).coerceIn(0f, (widthPx - with(density) { 24.dp.toPx() }).coerceAtLeast(0f))
                    Text(
                        text = day.label,
                        color = DesktopColors.TextTertiary,
                        fontSize = 11.sp,
                        style = numericTextStyle(),
                        modifier = Modifier.offset { IntOffset(offsetPx.roundToInt(), 0) }
                    )
                }
            }
        }
    }
}

@Composable
internal fun TimePeriodSection(
    periods: List<TimePeriod>,
    enterProgress: Float,
    modifier: Modifier = Modifier
) {
    if (periods.isEmpty()) return
    val strings = S.social.listenData
    val totalMinutes = remember(periods) { periods.sumOf { it.minutes }.coerceAtLeast(1) }
    val topIndex = remember(periods) {
        periods.indices.maxByOrNull { periods[it].minutes } ?: 0
    }
    var selectedIndex by remember(periods) { mutableIntStateOf(NO_SELECTION) }
    val displayIndex = if (selectedIndex in periods.indices) selectedIndex else topIndex
    val accent = DesktopColors.Accent
    val accentText = DesktopColors.AccentText
    val trackBg = DesktopColors.Surface

    // 六段颜色全部由当前主题 Accent 按透明度梯度派生，最常听段满色
    val segmentAlphas = remember(periods, topIndex) {
        val ranked = periods.indices.sortedByDescending { periods[it].minutes }
        val alphas = FloatArray(periods.size)
        ranked.forEachIndexed { rank, idx ->
            alphas[idx] = when (rank) {
                0 -> 1f
                1 -> 0.80f
                2 -> 0.62f
                3 -> 0.46f
                4 -> 0.34f
                else -> 0.24f
            }
        }
        alphas
    }

    Column(modifier = modifier.fillMaxWidth()) {
        SectionHeader(strings.timePreferenceTitle)
        val topPeriod = periods[topIndex]
        val topStatement = strings.dayPartStatement(topPeriod.label, topPeriod.sharePercent)
        Text(
            text = buildAnnotatedString {
                append(topStatement)
                val pctText = "${topPeriod.sharePercent}%"
                val idx = topStatement.indexOf(pctText)
                if (idx >= 0) addStyle(SpanStyle(color = accentText), idx, idx + pctText.length)
            },
            color = DesktopColors.TextPrimary,
            fontSize = 18.sp,
            fontWeight = FontWeight.Bold,
            lineHeight = 25.sp
        )
        Spacer(Modifier.height(16.dp))
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(20.dp)
        ) {
            Box(
                modifier = Modifier.size(148.dp),
                contentAlignment = Alignment.Center
            ) {
                Canvas(modifier = Modifier.fillMaxSize()) {
                    val strokePx = 14.dp.toPx()
                    val diameter = size.minDimension - strokePx
                    val topLeft = Offset((size.width - diameter) / 2f, (size.height - diameter) / 2f)
                    val arcSize = Size(diameter, diameter)
                    drawArc(
                        color = trackBg,
                        startAngle = 0f,
                        sweepAngle = 360f,
                        useCenter = false,
                        topLeft = topLeft,
                        size = arcSize,
                        style = Stroke(width = strokePx)
                    )
                    var startAngle = -90f
                    periods.forEachIndexed { idx, period ->
                        val frac = period.minutes.toFloat() / totalMinutes
                        val fullSweep = (frac * 360f - 2.5f).coerceAtLeast(0f)
                        val p = itemProgress(enterProgress, idx, periods.size)
                        val dimmed = selectedIndex != NO_SELECTION && selectedIndex != idx
                        val segAlpha = segmentAlphas[idx] * if (dimmed) 0.28f else 1f
                        if (fullSweep > 0f && p > 0f) {
                            drawArc(
                                color = accent.copy(alpha = segAlpha),
                                startAngle = startAngle,
                                sweepAngle = fullSweep * p,
                                useCenter = false,
                                topLeft = topLeft,
                                size = arcSize,
                                style = Stroke(width = strokePx)
                            )
                        }
                        startAngle += frac * 360f
                    }
                }
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    val shown = periods[displayIndex]
                    Text(
                        text = shown.label,
                        color = DesktopColors.TextPrimary,
                        fontSize = 18.sp,
                        fontWeight = FontWeight.Bold
                    )
                    val sub = if (selectedIndex == NO_SELECTION) {
                        "${shown.sharePercent}%"
                    } else {
                        "${strings.shortMinutes(shown.minutes)} · ${shown.sharePercent}%"
                    }
                    Text(
                        text = sub,
                        color = DesktopColors.TextTertiary,
                        fontSize = 11.sp,
                        style = numericTextStyle()
                    )
                }
            }
            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                periods.forEachIndexed { idx, period ->
                    val interaction = remember { MutableInteractionSource() }
                    val hovered by interaction.collectIsHoveredAsState()
                    val isSelected = selectedIndex == idx
                    val rowAlpha = if (selectedIndex == NO_SELECTION || isSelected) 1f else 0.45f
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(6.dp))
                            .background(
                                when {
                                    isSelected -> DesktopColors.Selected
                                    hovered -> DesktopColors.Hover
                                    else -> Color.Transparent
                                }
                            )
                            .hoverable(interaction)
                            .pointerHoverIcon(PointerIcon.Hand)
                            .clickable {
                                selectedIndex = if (selectedIndex == idx) NO_SELECTION else idx
                            }
                            .graphicsLayer { alpha = rowAlpha }
                            .padding(horizontal = 8.dp, vertical = 4.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Box(
                            Modifier
                                .size(8.dp)
                                .clip(RoundedCornerShape(2.dp))
                                .background(accent.copy(alpha = segmentAlphas[idx]))
                        )
                        Spacer(Modifier.width(8.dp))
                        Text(
                            text = period.label,
                            color = DesktopColors.TextPrimary,
                            fontSize = 12.sp,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f)
                        )
                        Text(
                            text = strings.shortMinutes(period.minutes),
                            color = DesktopColors.TextTertiary,
                            fontSize = 12.sp,
                            style = numericTextStyle()
                        )
                    }
                }
            }
        }
    }
}

@Composable
internal fun YearlyStatsSection(
    stats: List<YearStat>,
    displayYear: Int,
    enterProgress: Float,
    modifier: Modifier = Modifier
) {
    if (stats.isEmpty()) return
    val strings = S.social.listenData
    val sorted = remember(stats) { stats.sortedByDescending { it.year } }
    val maxDuration = remember(stats) { stats.maxOfOrNull { it.durationSeconds }?.coerceAtLeast(1L) ?: 1L }
    val best = remember(stats) { stats.maxByOrNull { it.durationSeconds } }
    val accent = DesktopColors.Accent
    val accentText = DesktopColors.AccentText

    Column(modifier = modifier.fillMaxWidth()) {
        SectionHeader(strings.yearlyStatsTitle)
        if (best != null) {
            val bestText = strings.yearBestStatement(best.year, toHoursText(best.durationSeconds))
            val yearToken = best.year.toString()
            Text(
                text = buildAnnotatedString {
                    append(bestText)
                    val idx = bestText.indexOf(yearToken)
                    if (idx >= 0) addStyle(SpanStyle(color = accentText), idx, idx + yearToken.length)
                },
                color = DesktopColors.TextPrimary,
                fontSize = 20.sp,
                fontWeight = FontWeight.Bold
            )
            Spacer(Modifier.height(16.dp))
        }
        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
            sorted.forEachIndexed { idx, stat ->
                val targetFraction = (stat.durationSeconds.toFloat() / maxDuration).coerceIn(0f, 1f)
                val p = itemProgress(enterProgress, idx, sorted.size)
                val isCurrent = stat.year == displayYear
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    Text(
                        text = stat.year.toString(),
                        color = if (isCurrent) DesktopColors.TextPrimary else DesktopColors.TextGray,
                        fontSize = 13.sp,
                        fontWeight = if (isCurrent) FontWeight.Bold else FontWeight.Normal,
                        style = numericTextStyle(),
                        modifier = Modifier.width(44.dp)
                    )
                    Box(
                        modifier = Modifier
                            .weight(1f)
                            .height(22.dp)
                            .clip(RoundedCornerShape(6.dp))
                            .background(DesktopColors.CardSurface)
                    ) {
                        Box(
                            modifier = Modifier
                                .fillMaxWidth(targetFraction * p)
                                .height(22.dp)
                                .clip(RoundedCornerShape(6.dp))
                                .background(if (isCurrent) accent else DesktopColors.SurfaceLight)
                        )
                    }
                    Text(
                        text = strings.yearStatSummary(stat.playCount, toHoursText(stat.durationSeconds)),
                        color = DesktopColors.TextTertiary,
                        fontSize = 12.sp,
                        style = numericTextStyle(),
                        modifier = Modifier.width(128.dp)
                    )
                }
            }
        }
    }
}
