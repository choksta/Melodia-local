package com.lin0721.linmusic.feature.listendata.ui

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.LocalTextStyle
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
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
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.PlatformTextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.LineHeightStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.lin0721.linmusic.core.i18n.S
import com.lin0721.linmusic.core.ui.theme.LocalUiMotion
import com.lin0721.linmusic.core.ui.theme.MelodiaColors
import com.lin0721.linmusic.core.ui.theme.MelodiaSpacing
import com.lin0721.linmusic.core.ui.theme.melodiaNumberStyle
import com.lin0721.linmusic.feature.listendata.domain.DayDuration
import kotlin.math.roundToInt

private val FloatingTrackHeight = 30.dp
private val ChartHeight = 116.dp
private val ChartHorizontalInset = 10.dp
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

        Spacer(Modifier.height(MelodiaSpacing.sm))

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
    val haptic = LocalHapticFeedback.current
    val accent = MelodiaColors.Accent
    val accentText = MelodiaColors.AccentText
    val guideColor = MelodiaColors.Divider
    val pageFill = MelodiaColors.PageFill
    val horizontalInsetPx = with(density) { ChartHorizontalInset.toPx() }
    val maxMinutes = remember(days) { days.maxOf { it.minutes }.coerceAtLeast(1) }
    val labeledEntries = remember(days) {
        days.mapIndexedNotNull { index, day ->
            if (day.label.isNotBlank()) index to day.label else null
        }
    }
    val selectedDay = selectedIndex?.let { days.getOrNull(it) }
    val currentDays by rememberUpdatedState(days)
    val currentSelectedIndex by rememberUpdatedState(selectedIndex)
    val currentOnSelect by rememberUpdatedState(onSelect)
    val activeDotScale by animateFloatAsState(
        targetValue = if (selectedDay != null) 1f else 0f,
        animationSpec = motion.spring(dampingRatio = 0.55f, stiffness = 420f),
        label = "chart_dot_scale"
    )
    val peakAlpha = ((progress - 0.65f) / 0.35f).coerceIn(0f, 1f)

    val floatingAnchorIndex = when {
        selectedDay != null -> selectedIndex
        peakIndex in days.indices && days[peakIndex].minutes > 0 -> peakIndex
        else -> -1
    }

    Column(modifier = Modifier.fillMaxWidth()) {
        // 顶部独立悬浮轨，避免气泡和峰值标签压线
        Layout(
            content = {
                if (selectedDay != null) {
                    Box(
                        contentAlignment = Alignment.Center,
                        modifier = Modifier
                            .clip(TooltipShape)
                            .background(MelodiaColors.TextPrimary)
                            .padding(horizontal = 10.dp, vertical = 5.dp)
                    ) {
                        Text(
                            text = ld.dailyDetailTrailing(selectedDay.fullLabel, selectedDay.minutes),
                            style = melodiaNumberStyle(
                                LocalTextStyle.current.copy(
                                    color = MelodiaColors.InverseText,
                                    fontSize = 11.sp,
                                    lineHeight = 14.sp,
                                    fontWeight = FontWeight.SemiBold,
                                    platformStyle = PlatformTextStyle(includeFontPadding = false),
                                    lineHeightStyle = LineHeightStyle(
                                        alignment = LineHeightStyle.Alignment.Center,
                                        trim = LineHeightStyle.Trim.Both
                                    )
                                )
                            ),
                            maxLines = 1
                        )
                    }
                } else if (floatingAnchorIndex in days.indices) {
                    Text(
                        text = ld.shortMinutes(days[floatingAnchorIndex].minutes),
                        style = melodiaNumberStyle(
                            LocalTextStyle.current.copy(
                                color = accentText,
                                fontSize = 11.sp,
                                lineHeight = 14.sp,
                                fontWeight = FontWeight.SemiBold,
                                platformStyle = PlatformTextStyle(includeFontPadding = false),
                                lineHeightStyle = LineHeightStyle(
                                    alignment = LineHeightStyle.Alignment.Center,
                                    trim = LineHeightStyle.Trim.Both
                                )
                            )
                        ),
                        maxLines = 1,
                        modifier = Modifier.alpha(peakAlpha)
                    )
                }
            },
            modifier = Modifier
                .fillMaxWidth()
                .height(FloatingTrackHeight)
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

        // 手势区域覆盖曲线与横轴刻度，便于拇指沿底部滑动查看每天数据
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .pointerInput(horizontalInsetPx) {
                    detectHorizontalDragGestures(
                        onDragStart = { offset ->
                            val idx = nearestChartIndex(
                                xPx = offset.x,
                                count = currentDays.size,
                                widthPx = size.width.toFloat(),
                                horizontalInsetPx = horizontalInsetPx
                            )
                            if (idx >= 0 && idx != currentSelectedIndex) {
                                currentOnSelect(idx)
                                haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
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
                            if (idx >= 0 && idx != currentSelectedIndex) {
                                currentOnSelect(idx)
                                haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                            }
                        },
                        onDragEnd = { currentOnSelect(null) },
                        onDragCancel = { currentOnSelect(null) }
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
                            currentOnSelect(if (currentSelectedIndex == idx) null else idx)
                        }
                    }
                }
        ) {
            Canvas(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(ChartHeight)
            ) {
                if (days.isEmpty()) return@Canvas
                val topPaddingPx = 10.dp.toPx()
                val bottomPaddingPx = 10.dp.toPx()
                val usableHeight = (size.height - topPaddingPx - bottomPaddingPx).coerceAtLeast(1f)
                val points = days.mapIndexed { index, day ->
                    val x = chartPointX(index, days.size, size.width, horizontalInsetPx)
                    val y = topPaddingPx + usableHeight * (1f - day.minutes.toFloat() / maxMinutes)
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

                clipRect(right = size.width * progress) {
                    drawPath(
                        path = fillPath,
                        brush = Brush.verticalGradient(
                            0f to accent.copy(alpha = 0.36f),
                            1f to accent.copy(alpha = 0f),
                            startY = topPaddingPx,
                            endY = size.height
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
                        start = Offset(p.x, 0f),
                        end = Offset(p.x, size.height),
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

            Spacer(Modifier.height(MelodiaSpacing.xs))

            // 横轴刻度按数据点坐标居中对齐并钳制在容器内
            Layout(
                content = {
                    labeledEntries.forEach { (index, label) ->
                        val active = selectedIndex == index
                        Text(
                            text = label,
                            color = if (active) MelodiaColors.TextPrimary else MelodiaColors.TextTertiary,
                            fontSize = 11.sp,
                            fontWeight = if (active) FontWeight.SemiBold else FontWeight.Normal,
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
