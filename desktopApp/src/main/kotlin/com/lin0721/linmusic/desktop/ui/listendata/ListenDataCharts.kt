package com.lin0721.linmusic.desktop.ui.listendata

import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.hoverable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsHoveredAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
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
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.LineHeightStyle
import androidx.compose.ui.text.style.TextOverflow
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
import com.lin0721.linmusic.feature.listendata.ui.chartPointX
import com.lin0721.linmusic.feature.listendata.ui.clampFloatingLabelX
import com.lin0721.linmusic.feature.listendata.ui.itemProgress
import com.lin0721.linmusic.feature.listendata.ui.nearestChartIndex
import kotlin.math.roundToInt

private const val NO_SELECTION = -1
private val DailyFloatingTrackHeight = 30.dp
private val DailyChartHeight = 116.dp
private val DailyChartHorizontalInset = 10.dp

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
        Spacer(Modifier.height(8.dp))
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
    val dotRing = DesktopColors.Pane
    val tipBg = DesktopColors.TextPrimary
    val tipFg = DesktopColors.Pane
    val density = LocalDensity.current
    val horizontalInsetPx = with(density) { DailyChartHorizontalInset.toPx() }
    val maxMinutes = remember(days) { days.maxOfOrNull { it.minutes }?.coerceAtLeast(1) ?: 1 }
    val labeledEntries = remember(days) {
        days.mapIndexedNotNull { idx, day ->
            if (day.label.isNotBlank()) idx to day.label else null
        }
    }

    var selectedIndex by remember(days) { mutableIntStateOf(NO_SELECTION) }
    var hoveredIndex by remember(days) { mutableIntStateOf(NO_SELECTION) }
    val activeIndex = when {
        hoveredIndex in days.indices -> hoveredIndex
        selectedIndex in days.indices -> selectedIndex
        else -> NO_SELECTION
    }
    val currentDays by rememberUpdatedState(days)
    val currentSelectedIndex by rememberUpdatedState(selectedIndex)
    val bubbleScale by animateFloatAsState(
        targetValue = if (activeIndex != NO_SELECTION) 1f else 0f,
        animationSpec = uiSpring(dampingRatio = 0.6f, stiffness = Spring.StiffnessMedium),
        label = "dailyTipScale"
    )
    val peakAlpha = ((enterProgress - 0.65f) / 0.35f).coerceIn(0f, 1f)
    val floatingAnchorIndex = when {
        activeIndex in days.indices -> activeIndex
        peakIndex in days.indices && days[peakIndex].minutes > 0 -> peakIndex
        else -> NO_SELECTION
    }

    Column(Modifier.fillMaxWidth()) {
        // 顶部独立悬浮轨，避免气泡与峰值标签压线
        Layout(
            content = {
                if (activeIndex in days.indices) {
                    val day = days[activeIndex]
                    Box(
                        contentAlignment = Alignment.Center,
                        modifier = Modifier
                            .graphicsLayer {
                                alpha = bubbleScale
                                scaleX = 0.85f + 0.15f * bubbleScale
                                scaleY = 0.85f + 0.15f * bubbleScale
                            }
                            .clip(RoundedCornerShape(8.dp))
                            .background(tipBg)
                            .padding(horizontal = 10.dp, vertical = 5.dp)
                    ) {
                        Text(
                            text = strings.dailyDetailTrailing(day.fullLabel, day.minutes),
                            color = tipFg,
                            fontSize = 11.sp,
                            lineHeight = 14.sp,
                            fontWeight = FontWeight.SemiBold,
                            style = numericTextStyle().copy(
                                lineHeightStyle = LineHeightStyle(
                                    alignment = LineHeightStyle.Alignment.Center,
                                    trim = LineHeightStyle.Trim.Both
                                )
                            ),
                            maxLines = 1
                        )
                    }
                } else if (floatingAnchorIndex in days.indices && enterProgress > 0.65f) {
                    Text(
                        text = strings.shortMinutes(days[floatingAnchorIndex].minutes),
                        color = accentText,
                        fontSize = 11.sp,
                        lineHeight = 14.sp,
                        fontWeight = FontWeight.SemiBold,
                        style = numericTextStyle().copy(
                            lineHeightStyle = LineHeightStyle(
                                alignment = LineHeightStyle.Alignment.Center,
                                trim = LineHeightStyle.Trim.Both
                            )
                        ),
                        maxLines = 1,
                        modifier = Modifier.graphicsLayer { alpha = peakAlpha }
                    )
                }
            },
            modifier = Modifier
                .fillMaxWidth()
                .height(DailyFloatingTrackHeight)
        ) { measurables, constraints ->
            val childConstraints = constraints.copy(minWidth = 0, minHeight = 0)
            val placeables = measurables.map { it.measure(childConstraints) }
            val containerWidth = constraints.maxWidth.toFloat()
            val anchorX = if (floatingAnchorIndex in days.indices) {
                chartPointX(floatingAnchorIndex, days.size, containerWidth, horizontalInsetPx)
            } else {
                containerWidth / 2f
            }
            layout(constraints.maxWidth, constraints.maxHeight) {
                placeables.forEach { placeable ->
                    val x = clampFloatingLabelX(
                        anchorX = anchorX,
                        labelWidthPx = placeable.width.toFloat(),
                        containerWidthPx = containerWidth
                    )
                    val y = (constraints.maxHeight - placeable.height).coerceAtLeast(0)
                    placeable.placeRelative(x.roundToInt(), y)
                }
            }
        }

        Spacer(Modifier.height(4.dp))

        Column(
            modifier = Modifier
                .fillMaxWidth()
                .pointerHoverIcon(PointerIcon.Hand)
                .onPointerEvent(PointerEventType.Move) { event ->
                    val x = event.changes.firstOrNull()?.position?.x ?: return@onPointerEvent
                    val idx = nearestChartIndex(
                        xPx = x,
                        count = currentDays.size,
                        widthPx = size.width.toFloat(),
                        horizontalInsetPx = horizontalInsetPx
                    )
                    hoveredIndex = idx
                }
                .onPointerEvent(PointerEventType.Exit) { hoveredIndex = NO_SELECTION }
                .pointerInput(horizontalInsetPx) {
                    detectHorizontalDragGestures(
                        onDragStart = { offset ->
                            val idx = nearestChartIndex(
                                xPx = offset.x,
                                count = currentDays.size,
                                widthPx = size.width.toFloat(),
                                horizontalInsetPx = horizontalInsetPx
                            )
                            if (idx >= 0) {
                                hoveredIndex = idx
                                selectedIndex = idx
                            }
                        },
                        onHorizontalDrag = { change, _ ->
                            change.consume()
                            val idx = nearestChartIndex(
                                xPx = change.position.x,
                                count = currentDays.size,
                                widthPx = size.width.toFloat(),
                                horizontalInsetPx = horizontalInsetPx
                            )
                            if (idx >= 0) {
                                hoveredIndex = idx
                                selectedIndex = idx
                            }
                        },
                        onDragEnd = {
                            hoveredIndex = NO_SELECTION
                            selectedIndex = NO_SELECTION
                        },
                        onDragCancel = {
                            hoveredIndex = NO_SELECTION
                            selectedIndex = NO_SELECTION
                        }
                    )
                }
                .pointerInput(horizontalInsetPx) {
                    detectTapGestures { offset ->
                        val idx = nearestChartIndex(
                            xPx = offset.x,
                            count = currentDays.size,
                            widthPx = size.width.toFloat(),
                            horizontalInsetPx = horizontalInsetPx
                        )
                        if (idx >= 0) {
                            selectedIndex = if (currentSelectedIndex == idx) NO_SELECTION else idx
                        }
                    }
                }
        ) {
            Canvas(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(DailyChartHeight)
            ) {
                if (days.isEmpty()) return@Canvas
                val topPaddingPx = 10.dp.toPx()
                val bottomPaddingPx = 10.dp.toPx()
                val usableHeight = (size.height - topPaddingPx - bottomPaddingPx).coerceAtLeast(1f)
                val points = days.mapIndexed { idx, d ->
                    val x = chartPointX(idx, days.size, size.width, horizontalInsetPx)
                    val y = topPaddingPx + usableHeight * (1f - d.minutes.toFloat() / maxMinutes)
                    Offset(x, y)
                }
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
                clipRect(right = size.width * enterProgress) {
                    drawPath(
                        path = fillPath,
                        brush = Brush.verticalGradient(
                            0f to accent.copy(alpha = 0.4f),
                            1f to accent.copy(alpha = 0f),
                            startY = topPaddingPx,
                            endY = size.height
                        )
                    )
                    drawPath(
                        path = linePath,
                        color = accentText,
                        style = Stroke(width = 2.4.dp.toPx(), cap = StrokeCap.Round)
                    )
                }
                if (activeIndex in points.indices && bubbleScale > 0.01f) {
                    val p = points[activeIndex]
                    drawLine(
                        color = guideColor,
                        start = Offset(p.x, 0f),
                        end = Offset(p.x, size.height),
                        strokeWidth = 1.dp.toPx()
                    )
                    drawCircle(
                        color = accent.copy(alpha = 0.28f),
                        radius = 9.dp.toPx() * bubbleScale,
                        center = p
                    )
                    drawCircle(
                        color = dotRing,
                        radius = 5.dp.toPx() * bubbleScale,
                        center = p
                    )
                    drawCircle(
                        color = accent,
                        radius = 3.2.dp.toPx() * bubbleScale,
                        center = p
                    )
                }
            }

            Spacer(Modifier.height(6.dp))

            Layout(
                content = {
                    labeledEntries.forEach { (idx, label) ->
                        val active = activeIndex == idx
                        Text(
                            text = label,
                            color = if (active) DesktopColors.TextPrimary else DesktopColors.TextTertiary,
                            fontSize = 11.sp,
                            fontWeight = if (active) FontWeight.SemiBold else FontWeight.Normal,
                            style = numericTextStyle(),
                            maxLines = 1
                        )
                    }
                },
                modifier = Modifier.fillMaxWidth()
            ) { measurables, constraints ->
                val childConstraints = constraints.copy(minWidth = 0, minHeight = 0)
                val placeables = measurables.map { it.measure(childConstraints) }
                val rowHeight = placeables.maxOfOrNull { it.height } ?: 0
                val containerWidth = constraints.maxWidth.toFloat()
                layout(constraints.maxWidth, rowHeight) {
                    placeables.forEachIndexed { idx, placeable ->
                        val dataIndex = labeledEntries.getOrNull(idx)?.first ?: return@forEachIndexed
                        val anchorX = chartPointX(dataIndex, days.size, containerWidth, horizontalInsetPx)
                        val x = clampFloatingLabelX(
                            anchorX = anchorX,
                            labelWidthPx = placeable.width.toFloat(),
                            containerWidthPx = containerWidth
                        )
                        placeable.placeRelative(x.roundToInt(), 0)
                    }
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
