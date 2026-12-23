package com.lin0721.linmusic.core.player.equalizer.ui

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.drag
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.lin0721.linmusic.core.player.equalizer.EqualizerBands
import com.lin0721.linmusic.core.player.equalizer.EqualizerCurveMath
import kotlinx.coroutines.launch
import kotlin.math.roundToInt

private enum class BandEditField {
    FREQUENCY,
    GAIN,
    Q
}

private data class EditingBandCell(
    val bandIndex: Int,
    val field: BandEditField
)

@Composable
fun EqualizerCurveEditor(
    gains: List<Float>,
    frequencies: List<Int>,
    qs: List<Float>,
    enabled: Boolean,
    curveColor: Color,
    gridColor: Color,
    zeroLineColor: Color,
    labelColor: Color,
    knobFillColor: Color,
    valueTextColor: Color,
    onDragGain: (bandIndex: Int, gainDb: Float) -> Unit,
    onDragEnd: () -> Unit,
    onGainInput: (bandIndex: Int, gainDb: Float) -> Unit,
    onFrequencyInput: (bandIndex: Int, freqHz: Int) -> Unit,
    onQInput: (bandIndex: Int, q: Float) -> Unit,
    modifier: Modifier = Modifier
) {
    val haptic = LocalHapticFeedback.current
    val density = LocalDensity.current
    val textMeasurer = rememberTextMeasurer()
    val scope = rememberCoroutineScope()
    val focusManager = LocalFocusManager.current

    val normalizedFreqs = remember(frequencies) { EqualizerBands.normalizeFrequencies(frequencies) }
    val normalizedQs = remember(qs) { EqualizerBands.normalizeQs(qs) }

    var activeBand by remember { mutableIntStateOf(-1) }
    var canvasSize by remember { mutableStateOf(IntSize.Zero) }
    var lastSnappedGain by remember { mutableStateOf(0f) }
    var editingCell by remember { mutableStateOf<EditingBandCell?>(null) }

    val currentOnDragGain by rememberUpdatedState(onDragGain)
    val currentOnDragEnd by rememberUpdatedState(onDragEnd)
    val currentGains by rememberUpdatedState(gains)
    val currentFrequencies by rememberUpdatedState(normalizedFreqs)
    val currentOnGainInput by rememberUpdatedState(onGainInput)
    val currentOnFrequencyInput by rememberUpdatedState(onFrequencyInput)
    val currentOnQInput by rememberUpdatedState(onQInput)

    val animatedGains = remember {
        List(EqualizerBands.BAND_COUNT) { index ->
            Animatable(if (enabled) gains.getOrElse(index) { 0f } else 0f)
        }
    }

    val animatedFrequencies = remember {
        List(EqualizerBands.BAND_COUNT) { index ->
            Animatable(normalizedFreqs[index].toFloat())
        }
    }

    // 预设、设备、开关切换时平滑过渡；拖动中的频点由手势直接驱动，不在此处理
    LaunchedEffect(gains, enabled, activeBand) {
        val normalized = EqualizerBands.normalizeGains(gains)
        normalized.forEachIndexed { index, rawTarget ->
            if (activeBand == index && enabled) return@forEachIndexed
            val target = if (enabled) rawTarget else 0f
            launch {
                animatedGains[index].animateTo(
                    targetValue = target,
                    animationSpec = tween(durationMillis = 280, easing = FastOutSlowInEasing)
                )
            }
        }
    }

    LaunchedEffect(normalizedFreqs) {
        normalizedFreqs.forEachIndexed { index, target ->
            launch {
                animatedFrequencies[index].animateTo(
                    targetValue = target.toFloat(),
                    animationSpec = tween(durationMillis = 280, easing = FastOutSlowInEasing)
                )
            }
        }
    }

    LaunchedEffect(enabled) {
        if (!enabled) editingCell = null
    }

    val contentAlpha by animateFloatAsState(
        targetValue = if (enabled) 1f else 0.4f,
        animationSpec = tween(durationMillis = 280, easing = FastOutSlowInEasing),
        label = "eqCurveAlpha"
    )

    val pressProgresses = List(EqualizerBands.BAND_COUNT) { index ->
        animateFloatAsState(
            targetValue = if (activeBand == index && enabled) 1f else 0f,
            animationSpec = spring(
                dampingRatio = Spring.DampingRatioMediumBouncy,
                stiffness = Spring.StiffnessMedium
            ),
            label = "eqKnobPress_$index"
        ).value
    }

    val padLeftPx = with(density) { 28.dp.toPx() }
    val padRightPx = with(density) { 10.dp.toPx() }
    val padTopPx = with(density) { 10.dp.toPx() }
    val padBottomPx = with(density) { 10.dp.toPx() }

    Column(
        modifier = modifier
            .fillMaxWidth()
            .alpha(contentAlpha)
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(210.dp)
                .onSizeChanged { canvasSize = it }
                .pointerInput(enabled) {
                    if (!enabled) return@pointerInput
                    awaitEachGesture {
                        val down = awaitFirstDown(requireUnconsumed = false)
                        val left = padLeftPx
                        val right = (canvasSize.width - padRightPx).coerceAtLeast(left + 1f)
                        val top = padTopPx
                        val bottom = (canvasSize.height - padBottomPx).coerceAtLeast(top + 1f)

                        if (editingCell != null) focusManager.clearFocus()
                        val bandIndex = EqualizerCurveMath.findNearestBandIndex(
                            x = down.position.x,
                            left = left,
                            right = right,
                            frequencies = currentFrequencies
                        )
                        activeBand = bandIndex
                        val initialPrev = currentGains.getOrElse(bandIndex) { 0f }
                        val initialRaw = EqualizerCurveMath.yToGain(down.position.y, top, bottom)
                        val initialNext = EqualizerCurveMath.snapGain(initialRaw)
                        scope.launch { animatedGains[bandIndex].snapTo(initialRaw.coerceIn(MIN_DB, MAX_DB)) }
                        lastSnappedGain = initialNext
                        if (EqualizerCurveMath.crossedZero(initialPrev, initialNext)) {
                            haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                        }
                        currentOnDragGain(bandIndex, initialNext)
                        down.consume()

                        try {
                            drag(down.id) { change ->
                                val rawGain = EqualizerCurveMath.yToGain(change.position.y, top, bottom)
                                scope.launch { animatedGains[bandIndex].snapTo(rawGain.coerceIn(MIN_DB, MAX_DB)) }
                                val nextGain = EqualizerCurveMath.snapGain(rawGain)
                                if (nextGain != lastSnappedGain) {
                                    if (EqualizerCurveMath.crossedZero(lastSnappedGain, nextGain)) {
                                        haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                    }
                                    lastSnappedGain = nextGain
                                    currentOnDragGain(bandIndex, nextGain)
                                }
                                change.consume()
                            }
                        } finally {
                            activeBand = -1
                            currentOnDragEnd()
                        }
                    }
                }
        ) {
            Canvas(modifier = Modifier.fillMaxWidth().height(210.dp)) {
                val left = padLeftPx
                val right = (size.width - padRightPx).coerceAtLeast(left + 1f)
                val top = padTopPx
                val bottom = (size.height - padBottomPx).coerceAtLeast(top + 1f)

                val axisStyle = TextStyle(
                    color = labelColor,
                    fontSize = 10.sp
                )
                val dashEffect = PathEffect.dashPathEffect(floatArrayOf(6f, 6f), 0f)

                // ±12 / ±6 dB 实线网格与刻度
                EqualizerCurveMath.GRID_LINES_DB.forEach { db ->
                    val y = EqualizerCurveMath.gainToY(db, top, bottom)
                    drawLine(
                        color = gridColor,
                        start = Offset(left, y),
                        end = Offset(right, y),
                        strokeWidth = 1.dp.toPx()
                    )
                    val text = if (db > 0f) "+${db.toInt()}" else "${db.toInt()}"
                    val measured = textMeasurer.measure(text, style = axisStyle)
                    drawText(
                        textLayoutResult = measured,
                        topLeft = Offset(
                            x = (left - measured.size.width - 6.dp.toPx()).coerceAtLeast(0f),
                            y = y - measured.size.height / 2f
                        )
                    )
                }

                // 0 dB 虚线
                val zeroY = EqualizerCurveMath.gainToY(0f, top, bottom)
                drawLine(
                    color = zeroLineColor,
                    start = Offset(left, zeroY),
                    end = Offset(right, zeroY),
                    strokeWidth = 1.dp.toPx(),
                    pathEffect = dashEffect
                )
                val zeroMeasured = textMeasurer.measure("0", style = axisStyle)
                drawText(
                    textLayoutResult = zeroMeasured,
                    topLeft = Offset(
                        x = (left - zeroMeasured.size.width - 6.dp.toPx()).coerceAtLeast(0f),
                        y = zeroY - zeroMeasured.size.height / 2f
                    )
                )

                val currentFrameGains = animatedGains.map { it.value }
                val currentFrameFreqs = animatedFrequencies.map { it.value }
                val samples = EqualizerCurveMath.sampleSplineCurve(currentFrameGains, currentFrameFreqs)
                val linePath = Path()
                val areaPath = Path()

                samples.forEachIndexed { index, (freq, db) ->
                    val x = EqualizerCurveMath.frequencyToX(freq, left, right)
                    val y = EqualizerCurveMath.gainToY(db, top, bottom)
                    if (index == 0) {
                        linePath.moveTo(x, y)
                        areaPath.moveTo(x, zeroY)
                        areaPath.lineTo(x, y)
                    } else {
                        linePath.lineTo(x, y)
                        areaPath.lineTo(x, y)
                    }
                    if (index == samples.lastIndex) {
                        areaPath.lineTo(x, zeroY)
                        areaPath.close()
                    }
                }

                drawPath(
                    path = areaPath,
                    brush = Brush.verticalGradient(
                        colors = listOf(
                            curveColor.copy(alpha = 0.22f),
                            curveColor.copy(alpha = 0.05f),
                            curveColor.copy(alpha = 0.22f)
                        ),
                        startY = top,
                        endY = bottom
                    )
                )

                drawPath(
                    path = linePath,
                    color = curveColor,
                    style = Stroke(
                        width = 2.5.dp.toPx(),
                        cap = StrokeCap.Round,
                        join = StrokeJoin.Round
                    )
                )

                // 5 个频点控制点
                currentFrameFreqs.forEachIndexed { index, freq ->
                    val cx = EqualizerCurveMath.frequencyToX(freq.toDouble(), left, right)
                    val cy = EqualizerCurveMath.gainToY(currentFrameGains[index], top, bottom)
                    val center = Offset(cx, cy)
                    val press = pressProgresses[index]

                    if (press > 0.01f) {
                        drawCircle(
                            color = curveColor.copy(alpha = 0.24f * press),
                            radius = (10.dp + 7.dp * press).toPx(),
                            center = center
                        )
                    }

                    val radiusPx = (6.5.dp + 2.5.dp * press).toPx()
                    drawCircle(
                        color = if (press > 0.35f) curveColor else knobFillColor,
                        radius = radiusPx,
                        center = center
                    )
                    drawCircle(
                        color = curveColor,
                        radius = radiusPx,
                        center = center,
                        style = Stroke(width = 2.5.dp.toPx())
                    )
                }
            }
        }

        Spacer(modifier = Modifier.height(4.dp))

        // 曲线下方依次为 频率 / 增益 / Q 三行，均按当前频率对数横坐标对齐并支持原地点击编辑
        Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
            BandParameterRow(
                rowCaption = "Hz",
                field = BandEditField.FREQUENCY,
                enabled = enabled,
                activeBand = activeBand,
                editingCell = editingCell,
                padLeftPx = padLeftPx,
                padRightPx = padRightPx,
                captionColor = labelColor,
                normalTextColor = labelColor,
                highlightColor = curveColor,
                fontSizeSp = 11f,
                useMediumWeight = true,
                keyboardType = KeyboardType.Ascii,
                maxInputLength = MAX_FREQ_INPUT_LENGTH,
                inputWidth = 56.dp,
                frequencyProvider = { index -> animatedFrequencies[index].value },
                displayText = { index -> EqualizerCurveMath.formatFrequencyHz(normalizedFreqs[index]) },
                initialInputText = { index -> EqualizerCurveMath.formatFrequencyHz(normalizedFreqs[index]) },
                parseInput = EqualizerCurveMath::parseFrequencyInput,
                onStartEdit = { index -> editingCell = EditingBandCell(index, BandEditField.FREQUENCY) },
                onCommit = { index, value ->
                    editingCell = null
                    if (value != null) currentOnFrequencyInput(index, value)
                },
                onCancel = { editingCell = null }
            )

            BandParameterRow(
                rowCaption = "dB",
                field = BandEditField.GAIN,
                enabled = enabled,
                activeBand = activeBand,
                editingCell = editingCell,
                padLeftPx = padLeftPx,
                padRightPx = padRightPx,
                captionColor = labelColor,
                normalTextColor = valueTextColor,
                highlightColor = curveColor,
                fontSizeSp = 12f,
                useMediumWeight = true,
                // 纯数字键盘在部分输入法上没有负号
                keyboardType = KeyboardType.Ascii,
                maxInputLength = MAX_GAIN_INPUT_LENGTH,
                inputWidth = 52.dp,
                frequencyProvider = { index -> animatedFrequencies[index].value },
                displayText = { index ->
                    val gain = if (enabled) EqualizerCurveMath.snapGain(animatedGains[index].value) else 0f
                    EqualizerCurveMath.formatGainDb(gain)
                },
                initialInputText = { index ->
                    EqualizerCurveMath.formatGainDb(currentGains.getOrElse(index) { 0f })
                },
                parseInput = EqualizerCurveMath::parseGainInput,
                onStartEdit = { index -> editingCell = EditingBandCell(index, BandEditField.GAIN) },
                onCommit = { index, value ->
                    editingCell = null
                    if (value != null) currentOnGainInput(index, value)
                },
                onCancel = { editingCell = null }
            )

            BandParameterRow(
                rowCaption = "Q",
                field = BandEditField.Q,
                enabled = enabled,
                activeBand = activeBand,
                editingCell = editingCell,
                padLeftPx = padLeftPx,
                padRightPx = padRightPx,
                captionColor = labelColor,
                normalTextColor = labelColor,
                highlightColor = curveColor,
                fontSizeSp = 11f,
                useMediumWeight = false,
                keyboardType = KeyboardType.Decimal,
                maxInputLength = MAX_Q_INPUT_LENGTH,
                inputWidth = 52.dp,
                frequencyProvider = { index -> animatedFrequencies[index].value },
                displayText = { index -> EqualizerCurveMath.formatQ(normalizedQs[index]) },
                initialInputText = { index -> EqualizerCurveMath.formatQ(normalizedQs[index]) },
                parseInput = EqualizerCurveMath::parseQInput,
                onStartEdit = { index -> editingCell = EditingBandCell(index, BandEditField.Q) },
                onCommit = { index, value ->
                    editingCell = null
                    if (value != null) currentOnQInput(index, value)
                },
                onCancel = { editingCell = null }
            )
        }
    }
}

@Composable
private fun <T> BandParameterRow(
    rowCaption: String,
    field: BandEditField,
    enabled: Boolean,
    activeBand: Int,
    editingCell: EditingBandCell?,
    padLeftPx: Float,
    padRightPx: Float,
    captionColor: Color,
    normalTextColor: Color,
    highlightColor: Color,
    fontSizeSp: Float,
    useMediumWeight: Boolean,
    keyboardType: KeyboardType,
    maxInputLength: Int,
    inputWidth: Dp,
    frequencyProvider: (Int) -> Float,
    displayText: (Int) -> String,
    initialInputText: (Int) -> String,
    parseInput: (String) -> T?,
    onStartEdit: (Int) -> Unit,
    onCommit: (Int, T?) -> Unit,
    onCancel: () -> Unit
) {
    Layout(
        modifier = Modifier.fillMaxWidth(),
        content = {
            BasicText(
                text = rowCaption,
                style = TextStyle(
                    color = captionColor,
                    fontSize = 10.sp
                )
            )
            for (index in 0 until EqualizerBands.BAND_COUNT) {
                val isEditing = editingCell == EditingBandCell(index, field) && enabled
                val isSelected = (activeBand == index || isEditing) && enabled
                val valueStyle = TextStyle(
                    color = if (isSelected) highlightColor else normalTextColor,
                    fontSize = fontSizeSp.sp,
                    fontWeight = when {
                        isSelected -> FontWeight.Bold
                        useMediumWeight -> FontWeight.Medium
                        else -> FontWeight.Normal
                    },
                    fontFeatureSettings = "tnum",
                    textAlign = TextAlign.Center
                )
                if (isEditing) {
                    BandValueInputField(
                        initialText = initialInputText(index),
                        keyboardType = keyboardType,
                        maxLength = maxInputLength,
                        fieldWidth = inputWidth,
                        textStyle = valueStyle,
                        cursorColor = highlightColor,
                        underlineColor = highlightColor,
                        parse = parseInput,
                        onCommit = { parsed -> onCommit(index, parsed) },
                        onCancel = onCancel
                    )
                } else {
                    BasicText(
                        text = displayText(index),
                        style = valueStyle,
                        modifier = Modifier
                            .clip(RoundedCornerShape(6.dp))
                            .clickable(enabled = enabled) { onStartEdit(index) }
                            .padding(horizontal = 6.dp, vertical = 3.dp)
                    )
                }
            }
        }
    ) { measurables, constraints ->
        val width = constraints.maxWidth
        val left = padLeftPx
        val right = (width - padRightPx).coerceAtLeast(left + 1f)
        val captionPlaceable = measurables.first().measure(Constraints())
        val bandPlaceables = measurables.drop(1).map { it.measure(Constraints()) }
        val rowHeight = maxOf(
            captionPlaceable.height,
            bandPlaceables.maxOfOrNull { it.height } ?: 0
        )

        val minX = (padLeftPx - 2.dp.toPx()).roundToInt().coerceAtLeast(0)
        val xs = IntArray(bandPlaceables.size) { index ->
            val x = EqualizerCurveMath.frequencyToX(frequencyProvider(index).toDouble(), left, right)
            val maxX = (width - bandPlaceables[index].width).coerceAtLeast(minX)
            (x - bandPlaceables[index].width / 2f).roundToInt().coerceIn(minX, maxX)
        }
        // 相邻频段靠得很近时避免标签互相遮挡
        val minGap = 2.dp.roundToPx()
        for (i in 1 until xs.size) {
            val minAllowed = xs[i - 1] + bandPlaceables[i - 1].width + minGap
            if (xs[i] < minAllowed) xs[i] = minAllowed
        }
        if (bandPlaceables.isNotEmpty()) {
            val lastIdx = bandPlaceables.lastIndex
            val lastMax = (width - bandPlaceables[lastIdx].width).coerceAtLeast(minX)
            if (xs[lastIdx] > lastMax) xs[lastIdx] = lastMax
            for (i in lastIdx - 1 downTo 0) {
                val maxAllowed = (xs[i + 1] - bandPlaceables[i].width - minGap).coerceAtLeast(minX)
                if (xs[i] > maxAllowed) xs[i] = maxAllowed
            }
        }

        layout(width, rowHeight) {
            val captionX = (padLeftPx - 6.dp.toPx() - captionPlaceable.width).roundToInt().coerceAtLeast(0)
            captionPlaceable.placeRelative(captionX, (rowHeight - captionPlaceable.height) / 2)
            bandPlaceables.forEachIndexed { index, placeable ->
                placeable.placeRelative(xs[index], (rowHeight - placeable.height) / 2)
            }
        }
    }
}

@Composable
private fun <T> BandValueInputField(
    initialText: String,
    keyboardType: KeyboardType,
    maxLength: Int,
    fieldWidth: Dp,
    textStyle: TextStyle,
    cursorColor: Color,
    underlineColor: Color,
    parse: (String) -> T?,
    onCommit: (T?) -> Unit,
    onCancel: () -> Unit
) {
    var value by remember(initialText) {
        mutableStateOf(TextFieldValue(initialText, TextRange(0, initialText.length)))
    }
    val focusRequester = remember { FocusRequester() }
    var focused by remember { mutableStateOf(false) }
    var finished by remember { mutableStateOf(false) }

    fun finish(commit: Boolean) {
        if (finished) return
        finished = true
        if (!commit || value.text == initialText) {
            onCancel()
        } else {
            onCommit(parse(value.text))
        }
    }

    LaunchedEffect(Unit) { focusRequester.requestFocus() }

    BasicTextField(
        value = value,
        onValueChange = { if (it.text.length <= maxLength) value = it },
        singleLine = true,
        textStyle = textStyle,
        cursorBrush = SolidColor(cursorColor),
        keyboardOptions = KeyboardOptions(keyboardType = keyboardType, imeAction = ImeAction.Done),
        keyboardActions = KeyboardActions(onDone = { finish(commit = true) }),
        modifier = Modifier
            .width(fieldWidth)
            .focusRequester(focusRequester)
            .onFocusChanged { state ->
                if (state.isFocused) focused = true else if (focused) finish(commit = true)
            }
            .onPreviewKeyEvent { event ->
                when {
                    event.type != KeyEventType.KeyDown -> false
                    event.key == Key.Escape -> {
                        finish(commit = false)
                        true
                    }
                    event.key == Key.Enter || event.key == Key.NumPadEnter -> {
                        finish(commit = true)
                        true
                    }
                    else -> false
                }
            },
        decorationBox = { inner ->
            Box(
                modifier = Modifier
                    .drawBehind {
                        val y = size.height - 1.dp.toPx()
                        drawLine(underlineColor, Offset(0f, y), Offset(size.width, y), strokeWidth = 1.5.dp.toPx())
                    }
                    .padding(horizontal = 4.dp, vertical = 3.dp),
                contentAlignment = Alignment.Center
            ) { inner() }
        }
    )
}

private const val MIN_DB = -12f
private const val MAX_DB = 12f
private const val MAX_FREQ_INPUT_LENGTH = 10
private const val MAX_GAIN_INPUT_LENGTH = 7
private const val MAX_Q_INPUT_LENGTH = 6
