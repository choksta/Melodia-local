package com.lin0721.linmusic.feature.player.ui

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.spring
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListLayoutInfo
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import com.lin0721.linmusic.core.i18n.S
import androidx.compose.ui.draw.clip
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.lin0721.linmusic.core.player.domain.LyricLine
import com.lin0721.linmusic.core.player.domain.lyricLineKey
import com.lin0721.linmusic.core.plugin.LayoutAlign
import com.lin0721.linmusic.core.plugin.LayoutLyricsStyle
import kotlin.math.roundToInt
import com.lin0721.linmusic.core.ui.interaction.pressable
import com.lin0721.linmusic.core.ui.components.verticalEdgeFade
import com.lin0721.linmusic.core.ui.theme.MelodiaColors
import com.lin0721.linmusic.core.ui.theme.MelodiaPress
import com.lin0721.linmusic.core.ui.theme.MelodiaSpacing
import com.lin0721.linmusic.core.ui.theme.PillRadius
import com.lin0721.linmusic.core.ui.theme.uiSpring
import com.lin0721.linmusic.core.ui.theme.uiTween
import com.lin0721.linmusic.feature.player.presentation.LyricSpringEngine
import com.lin0721.linmusic.feature.player.presentation.isActiveLine
import com.lin0721.linmusic.core.ui.icons.MelodiaIcons
import com.lin0721.linmusic.core.ui.icons.Play

// 全屏歌词列表区：加载态/空态、播放行自动定位与居中拖动定位覆盖层
@Composable
fun FullScreenLyricsList(
    lyrics: List<LyricLine>,
    currentIndex: Int,
    // 高亮集合非空时按集合，否则退回当前行。
    activeIndices: Set<Int>? = null,
    isLoading: Boolean,
    isUserScrolling: Boolean,
    highlightColor: Color,
    currentPositionProvider: () -> Long,
    lazyListState: LazyListState,
    viewportHeightPx: Float,
    onViewportHeightChange: (Float) -> Unit,
    gestureModifier: Modifier,
    modifier: Modifier = Modifier.fillMaxSize(),
    centerFirstLine: Boolean = false,
    // 按排版后的真实行高居中；字号远大于默认值时，估算行高会让当前行偏到底部
    centerByMeasuredHeight: Boolean = false,
    playNearTop: Boolean = false,
    topInsetPx: Float = 0f,
    fontSize: Int = 22,
    // 插件声明的歌词样式，在用户设置之上叠加
    lyricsStyle: LayoutLyricsStyle? = null,
    alignment: String = "left",
    secondaryMode: String = "translation",
    lineSpacing: Int = 24,
    secondarySpacing: Int = 6,
    advancedKaraokeEffect: Boolean = true,
    springScrollEnabled: Boolean = false,
    sungColor: Color? = null,
    harmonySungColor: Color? = null,
    harmonyUnsungColor: Color? = null,
    translationColor: Color? = null,
    romanizationColor: Color? = null,
    isPlaying: Boolean = true,
    // 以下为宽屏播放器用：关掉居中线与播放胶囊、关掉列表自带拖动（由外层按命中规则接管）、上报每行文字范围
    showSeekGuide: Boolean = true,
    userScrollEnabled: Boolean = true,
    onLineTextBounds: ((index: Int, bounds: Rect) -> Unit)? = null,
    maxContentWidth: Dp = 760.dp,
    loadingColor: Color = MaterialTheme.colorScheme.primary,
    onSeek: (Long) -> Unit,
    onLyricClick: (LyricLine) -> Unit
) {
    val fontScale = lyricsStyle?.fontScale ?: 1f
    val fontSize = (fontSize * fontScale).roundToInt().coerceAtLeast(1)
    val lineSpacing = (lineSpacing * (lyricsStyle?.lineSpacing ?: 1f)).roundToInt()
    val alignment = when (lyricsStyle?.align) {
        LayoutAlign.START -> "left"
        LayoutAlign.CENTER -> "center"
        else -> alignment
    }
    val density = LocalDensity.current
    val configuration = LocalConfiguration.current
    val defaultHalfViewportDp = remember(configuration.screenHeightDp) { (configuration.screenHeightDp / 2).dp }
    val halfViewportPadding = if (viewportHeightPx > 0f) with(density) { (viewportHeightPx / 2f).toDp() } else defaultHalfViewportDp
    val edgeFadeHeightPx = with(density) { EdgeFadeHeight.toPx() }
    val playbackTopFade = if (playNearTop && !isUserScrolling) 24.dp else EdgeFadeHeight
    val playbackTopFadePx = with(density) { playbackTopFade.toPx() }
    val effectiveTopInsetPx = if (topInsetPx > 0f) topInsetPx else edgeFadeHeightPx
    val effectiveTopInsetDp = with(density) { effectiveTopInsetPx.toDp() }
    val lineSpacingPx = with(density) { lineSpacing.coerceAtLeast(0).dp.toPx() }
    val activeLyricScale = lyricsStyle?.activeScale ?: DefaultFullScreenLyricScale
    val pinFirstLine = playNearTop && !centerFirstLine && currentIndex <= 0

    val springEngine = remember { LyricSpringEngine() }
    var springFrameTick by remember { mutableLongStateOf(0L) }
    var springAnimating by remember { mutableStateOf(false) }
    var previousLyrics by remember { mutableStateOf<List<LyricLine>?>(null) }

    val resetSpring: () -> Unit = {
        val wasActive = springEngine.isActive || springAnimating
        springEngine.reset()
        springAnimating = false
        if (wasActive) {
            springFrameTick++
        }
    }
    val startSpring: () -> Unit = {
        springFrameTick++
        if (springEngine.isActive) {
            springAnimating = true
        }
    }

    LaunchedEffect(lyrics) {
        resetSpring()
    }

    LaunchedEffect(isUserScrolling) {
        if (isUserScrolling) {
            resetSpring()
        }
    }

    LaunchedEffect(springScrollEnabled) {
        if (!springScrollEnabled) {
            resetSpring()
        }
    }

    LaunchedEffect(springAnimating) {
        if (!springAnimating) return@LaunchedEffect
        while (true) {
            val active = withFrameNanos { frameNanos ->
                val stillActive = springEngine.step(frameNanos)
                springFrameTick++
                stillActive
            }
            if (!active) {
                springAnimating = false
                break
            }
        }
    }

    LaunchedEffect(
        currentIndex, lyrics, isUserScrolling, viewportHeightPx, fontSize, secondaryMode,
        lineSpacing, secondarySpacing, centerFirstLine, centerByMeasuredHeight, playNearTop, topInsetPx,
        edgeFadeHeightPx, playbackTopFadePx, activeLyricScale, springScrollEnabled
    ) {
        if (isUserScrolling || viewportHeightPx <= 0f) return@LaunchedEffect

        val lyricsChanged = lyrics !== previousLyrics
        if (lyricsChanged) {
            previousLyrics = lyrics
            resetSpring()
        }

        val useSpringScroll = !lyricsChanged && springScrollEnabled

        // 关闭首行居中时，前奏和首行都停在列表顶部。
        val pinCenteredStart = !playNearTop &&
            (currentIndex < 0 || (currentIndex == 0 && !centerFirstLine && !centerByMeasuredHeight))
        if (pinFirstLine || pinCenteredStart) {
            if (lyrics.isNotEmpty()) {
                val desiredOffsetPx = effectiveTopInsetPx.toInt()
                if (!useSpringScroll) {
                    lazyListState.springScrollToCentreClassic(
                        targetIndex = 0,
                        desiredOffsetPx = desiredOffsetPx,
                        fallbackScrollOffsetPx = 0
                    )
                } else {
                    lazyListState.springShiftScroll(
                        targetIndex = 0,
                        viewportHeightPx = viewportHeightPx,
                        lineSpacingPx = lineSpacingPx,
                        springEngine = springEngine,
                        onResetSpring = resetSpring,
                        onSpringStarted = startSpring,
                        computeDelta = { itemOffset, _, _ -> itemOffset - desiredOffsetPx.toFloat() },
                        fallbackScroll = {
                            lazyListState.springScrollToCentreClassic(
                                targetIndex = 0,
                                desiredOffsetPx = desiredOffsetPx,
                                fallbackScrollOffsetPx = 0
                            )
                        }
                    )
                }
            }
            return@LaunchedEffect
        }
        val playbackIndex = currentIndex.coerceAtLeast(0)
        if (playbackIndex !in lyrics.indices) return@LaunchedEffect

        // 刚换歌词时布局信息还是旧列表的，等新列表排完再量。
        if (lyricsChanged) withFrameNanos { }
        val precedingIndex = (playbackIndex - 1).takeIf { playNearTop && it >= 0 }
        val fadeInsetPx = playbackTopFadePx.coerceAtMost(viewportHeightPx / 2f)
        val bottomFadeInsetPx = edgeFadeHeightPx.coerceAtMost(viewportHeightPx / 2f)
        val scaleOverflowFraction = (activeLyricScale - 1f).coerceAtLeast(0f) / 2f
        val initialTopPx = if (playNearTop) fadeInsetPx + lineSpacingPx else viewportHeightPx / 2f
        val computeDelta: (Float, Float, LazyListLayoutInfo) -> Float = { itemOffset, itemSize, info ->
            val desiredTop = if (playNearTop) {
                // 上一句占第一行，使用含换行、译文和和声的实测高度。两行放不下时优先显示当前句。
                val precedingSize = info.visibleItemsInfo.firstOrNull { it.index == precedingIndex }
                    ?.size?.toFloat() ?: itemSize
                val scaleOverflow = itemSize * scaleOverflowFraction
                val minimumTop = fadeInsetPx + scaleOverflow
                val maximumTop = (viewportHeightPx - bottomFadeInsetPx - itemSize - scaleOverflow)
                    .coerceAtLeast(minimumTop)
                val precedingHeight = precedingSize * (1f + scaleOverflowFraction)
                (fadeInsetPx + precedingHeight + lineSpacingPx).coerceIn(minimumTop, maximumTop)
            } else {
                // 按实际行高居中，开头不足半屏时由列表的起始边界限位。
                viewportHeightPx / 2f - itemSize / 2f
            }
            itemOffset - (info.viewportStartOffset + desiredTop)
        }
        val useClassicAnimation = !centerFirstLine && !centerByMeasuredHeight && !playNearTop
        val scrollToAnchor: suspend () -> Unit = {
            lazyListState.springScrollToAnchor(
                targetIndex = playbackIndex,
                initialTopPx = initialTopPx,
                precedingIndex = precedingIndex,
                computeDelta = computeDelta,
                dampingRatio = if (useClassicAnimation) 0.82f else Spring.DampingRatioNoBouncy,
                stiffness = if (useClassicAnimation) 360f else 260f
            )
        }
        val precedingIsMeasured = precedingIndex == null ||
            lazyListState.layoutInfo.visibleItemsInfo.any { it.index == precedingIndex }
        if (!useSpringScroll || !precedingIsMeasured) {
            resetSpring()
            scrollToAnchor()
        } else {
            lazyListState.springShiftScroll(
                targetIndex = playbackIndex,
                viewportHeightPx = viewportHeightPx,
                lineSpacingPx = lineSpacingPx,
                springEngine = springEngine,
                onResetSpring = resetSpring,
                onSpringStarted = startSpring,
                computeDelta = computeDelta,
                fallbackScroll = scrollToAnchor
            )
        }
    }

    val centerLineIndex by remember {
        derivedStateOf {
            val layoutInfo = lazyListState.layoutInfo
            val visibleItems = layoutInfo.visibleItemsInfo
            if (visibleItems.isEmpty()) return@derivedStateOf -1
            val viewportCenter = (layoutInfo.viewportStartOffset + layoutInfo.viewportEndOffset) / 2f
            var minDistance = Float.MAX_VALUE
            var closestIndex = -1
            for (item in visibleItems) {
                val itemCenter = item.offset + item.size / 2f
                val distance = kotlin.math.abs(itemCenter - viewportCenter)
                if (distance < minDistance) {
                    minDistance = distance
                    closestIndex = item.index
                }
            }
            closestIndex
        }
    }

    Box(
        modifier = modifier,
        contentAlignment = Alignment.Center
    ) {
        Box(
            modifier = Modifier
                .fillMaxHeight()
                .fillMaxWidth()
                .widthIn(max = maxContentWidth)
        ) {
            // 切换歌词源时保留当前列表，后台完成后再替换，避免移除列表后重新排版。
            if (isLoading && lyrics.isEmpty()) {
                CircularProgressIndicator(
                    color = loadingColor,
                    modifier = Modifier.size(32.dp).align(Alignment.Center)
                )
            } else if (lyrics.isEmpty()) {
                Text(
                    text = S.player.lyrics.noLyrics,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    fontSize = 18.sp,
                    modifier = Modifier.align(Alignment.Center)
                )
            } else {
            CenterTargetLine(
                visible = isUserScrolling && showSeekGuide,
                modifier = Modifier
                    .fillMaxWidth()
                    .height(1.dp)
                    .align(Alignment.Center)
            )

            LazyColumn(
                state = lazyListState,
                userScrollEnabled = userScrollEnabled,
                modifier = Modifier
                    .fillMaxSize()
                    .verticalEdgeFade(top = if (pinFirstLine && !isUserScrolling) 0.dp else playbackTopFade)
                    .then(gestureModifier)
                    .onSizeChanged { onViewportHeightChange(it.height.toFloat()) },
                verticalArrangement = Arrangement.spacedBy(lineSpacing.coerceAtLeast(0).dp),
                contentPadding = PaddingValues(
                    top = if (centerFirstLine) halfViewportPadding else effectiveTopInsetDp,
                    // 保留足够的底部留白，让末行也能滚到靠上的播放位置。
                    bottom = if (playNearTop) {
                        with(density) { (viewportHeightPx - edgeFadeHeightPx).coerceAtLeast(0f).toDp() }
                    } else if (centerFirstLine) {
                        halfViewportPadding
                    } else {
                        with(density) { (viewportHeightPx / 2f).toDp() }
                    }
                ),
                horizontalAlignment = when (alignment) {
                    "center" -> Alignment.CenterHorizontally
                    "right" -> Alignment.End
                    else -> Alignment.Start
                }
            ) {
                itemsIndexed(items = lyrics, key = ::lyricLineKey) { index, line ->
                    val isCurrent = isActiveLine(
                        index = index,
                        primaryIndex = currentIndex,
                        activeIndices = activeIndices.orEmpty()
                    )
                    val isCenterTarget = index == centerLineIndex && isUserScrolling && showSeekGuide
                    val distance = kotlin.math.abs(index - currentIndex).coerceAtMost(5)
                    val springOffsetProvider = remember(index, springEngine) {
                        {
                            @Suppress("UNUSED_VARIABLE")
                            val tick = springFrameTick
                            springEngine.offsetOf(index)
                        }
                    }

                    FullScreenLyricsRow(
                        index = index,
                        line = line,
                        isCurrent = isCurrent,
                        isCenterTarget = isCenterTarget,
                        hideAbovePlayback = playNearTop && !isUserScrolling && index < currentIndex - 1,
                        distance = distance,
                        highlightColor = highlightColor,
                        sungColor = sungColor,
                        harmonySungColor = harmonySungColor,
                        harmonyUnsungColor = harmonyUnsungColor,
                        translationColor = translationColor,
                        romanizationColor = romanizationColor,
                        currentPositionProvider = currentPositionProvider,
                        fontSize = fontSize,
                        alignment = alignment,
                        activeScale = lyricsStyle?.activeScale,
                        inactiveBlur = if (isUserScrolling) 0f else lyricsStyle?.inactiveBlur ?: 0f,
                        secondaryMode = secondaryMode,
                        secondarySpacing = secondarySpacing,
                        advancedKaraokeEffect = advancedKaraokeEffect,
                        isPlaying = isPlaying,
                        springOffsetProvider = springOffsetProvider,
                        onTextBoundsInRoot = onLineTextBounds?.let { report -> { bounds -> report(index, bounds) } },
                        onClick = { onLyricClick(line) }
                    )
                }
            }

            PlayCapsule(
                visible = isUserScrolling && showSeekGuide && centerLineIndex in lyrics.indices,
                targetLine = lyrics.getOrNull(centerLineIndex),
                onSeek = onSeek,
                modifier = Modifier
                    .align(Alignment.CenterEnd)
                    .padding(end = MelodiaSpacing.md)
            )
        }
    }
}
}

// 用户滚动时出现的居中虚线基准，标示"松手即跳转"的目标位置
@Composable
private fun CenterTargetLine(visible: Boolean, modifier: Modifier = Modifier) {
    AnimatedVisibility(
        visible = visible,
        enter = fadeIn(uiSpring(dampingRatio = 0.85f, stiffness = 300f)),
        exit = fadeOut(uiTween(180)),
        modifier = modifier
    ) {
        val lineColor = MelodiaColors.Overlay.copy(alpha = 0.2f)
        Canvas(modifier = Modifier.fillMaxSize()) {
            drawLine(
                color = lineColor,
                start = Offset(0f, 0f),
                end = Offset(size.width, 0f),
                pathEffect = PathEffect.dashPathEffect(floatArrayOf(15f, 15f), 0f),
                strokeWidth = 1f
            )
        }
    }
}

// 居中虚线右侧的跳转胶囊，显示目标行时间并点击定位播放
@Composable
private fun PlayCapsule(
    visible: Boolean,
    targetLine: LyricLine?,
    onSeek: (Long) -> Unit,
    modifier: Modifier = Modifier
) {
    AnimatedVisibility(
        visible = visible,
        enter = fadeIn(uiSpring(dampingRatio = 0.82f, stiffness = 380f)) +
                scaleIn(
                    initialScale = 0.82f,
                    animationSpec = uiSpring(dampingRatio = 0.75f, stiffness = 400f)
                ),
        exit = fadeOut(uiTween(160)) +
                scaleOut(
                    targetScale = 0.85f,
                    animationSpec = uiTween(160)
                ),
        modifier = modifier
    ) {
        if (targetLine != null) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier
                    .pressable(MelodiaPress.Pill) { onSeek(targetLine.timeMs) }
                    .clip(RoundedCornerShape(PillRadius))
                    .background(MelodiaColors.Overlay.copy(alpha = 0.2f))
                    .padding(horizontal = 14.dp, vertical = MelodiaSpacing.sm)
            ) {
                Icon(
                    imageVector = MelodiaIcons.Play,
                    contentDescription = S.player.lyrics.seekHereDesc,
                    tint = MaterialTheme.colorScheme.onSurface,
                    modifier = Modifier.size(16.dp)
                )
                Spacer(modifier = Modifier.width(MelodiaSpacing.xs))
                Text(
                    text = formatTime(targetLine.timeMs),
                    color = MaterialTheme.colorScheme.onSurface,
                    fontSize = 12.sp,
                    fontWeight = FontWeight.Bold
                )
            }
        }
    }
}

// 合理跨度内瞬时滚动列表，并交给弹簧物理引擎按行错峰弹性归位；大跨度跳转回退常规滚动
private suspend fun LazyListState.springShiftScroll(
    targetIndex: Int,
    viewportHeightPx: Float,
    lineSpacingPx: Float,
    springEngine: LyricSpringEngine,
    onResetSpring: () -> Unit,
    onSpringStarted: () -> Unit,
    computeDelta: (itemOffset: Float, itemSize: Float, layoutInfo: LazyListLayoutInfo) -> Float,
    fallbackScroll: suspend () -> Unit
) {
    val layoutInfo = this.layoutInfo
    if (layoutInfo.totalItemsCount == 0 || targetIndex !in 0 until layoutInfo.totalItemsCount) return
    val visibleItems = layoutInfo.visibleItemsInfo
    if (visibleItems.isEmpty()) {
        onResetSpring()
        fallbackScroll()
        return
    }

    val visibleItem = visibleItems.find { it.index == targetIndex }
    val initialDelta = if (visibleItem != null) {
        computeDelta(visibleItem.offset.toFloat(), visibleItem.size.toFloat(), layoutInfo)
    } else {
        val first = visibleItems.first()
        val last = visibleItems.last()
        when (targetIndex) {
            last.index + 1 -> {
                val estOffset = last.offset + last.size + lineSpacingPx
                computeDelta(estOffset, last.size.toFloat(), layoutInfo)
            }
            first.index - 1 -> {
                val estOffset = first.offset - first.size - lineSpacingPx
                computeDelta(estOffset, first.size.toFloat(), layoutInfo)
            }
            else -> null
        }
    }

    if (initialDelta == null || kotlin.math.abs(initialDelta) > viewportHeightPx * 1.2f) {
        onResetSpring()
        fallbackScroll()
        return
    }

    if (kotlin.math.abs(initialDelta) <= 1f) return

    val preScrollPositions = visibleItems.associate { it.index to it.offset.toFloat() }
    var totalConsumed = 0f
    this.scroll {
        totalConsumed += scrollBy(initialDelta)
        // 目标行刚进入视口时按真实尺寸补一次微调，避免行高估算偏差导致未居中
        if (visibleItem == null) {
            val postLayout = this@springShiftScroll.layoutInfo
            val landed = postLayout.visibleItemsInfo.find { it.index == targetIndex }
            if (landed != null) {
                val fineDelta = computeDelta(landed.offset.toFloat(), landed.size.toFloat(), postLayout)
                if (kotlin.math.abs(fineDelta) > 1f) {
                    totalConsumed += scrollBy(fineDelta)
                }
            }
        }
    }

    if (kotlin.math.abs(totalConsumed) > 0.5f) {
        // 补齐滚后新入场但超出滚前邻居缓存的可见项，按总位移反推滚前位置，避免新行静止重叠
        val mergedPositions = preScrollPositions.toMutableMap()
        this.layoutInfo.visibleItemsInfo.forEach { item ->
            if (item.index !in mergedPositions) {
                mergedPositions[item.index] = item.offset.toFloat() + totalConsumed
            }
        }
        springEngine.onScrollShift(
            anchorIndex = targetIndex,
            scrollDeltaPx = totalConsumed,
            visibleItemPositions = mergedPositions
        )
        onSpringStarted()
    }
}

// 按真实行高将目标行滚到播放位置。
private suspend fun LazyListState.springScrollToAnchor(
    targetIndex: Int,
    initialTopPx: Float,
    precedingIndex: Int?,
    computeDelta: (itemOffset: Float, itemSize: Float, layoutInfo: LazyListLayoutInfo) -> Float,
    dampingRatio: Float,
    stiffness: Float
) {
    if (layoutInfo.totalItemsCount == 0 || targetIndex !in 0 until layoutInfo.totalItemsCount) return
    var visibleItem = layoutInfo.visibleItemsInfo.find { it.index == targetIndex }
    val precedingIsMeasured = precedingIndex == null ||
        layoutInfo.visibleItemsInfo.any { it.index == precedingIndex }

    // 跳转后先让目标行及用于定位的上一行进入视口，再按实测高度微调。
    if (visibleItem == null || !precedingIsMeasured) {
        scrollToItem(index = targetIndex, scrollOffset = (layoutInfo.beforeContentPadding - initialTopPx).roundToInt())
        withFrameNanos { }
        visibleItem = layoutInfo.visibleItemsInfo.find { it.index == targetIndex }
    }

    if (visibleItem != null) {
        val deltaToScroll = computeDelta(visibleItem.offset.toFloat(), visibleItem.size.toFloat(), layoutInfo)
        val canScrollTowardAnchor = if (deltaToScroll < 0f) canScrollBackward else canScrollForward

        if (canScrollTowardAnchor && kotlin.math.abs(deltaToScroll) > 0.5f) {
            var previousValue = 0f
            val anim = Animatable(0f)
            val springSpec = spring<Float>(
                dampingRatio = dampingRatio,
                stiffness = stiffness
            )
            this.scroll {
                anim.animateTo(
                    targetValue = deltaToScroll,
                    animationSpec = springSpec
                ) {
                    val delta = this.value - previousValue
                    scrollBy(delta)
                    previousValue = this.value
                }
            }
        }
    }
}

// 原样式：物理弹簧阻尼居中平滑滚动，首行吸顶
private suspend fun LazyListState.springScrollToCentreClassic(
    targetIndex: Int,
    desiredOffsetPx: Int,
    fallbackScrollOffsetPx: Int,
    dampingRatio: Float = 0.82f,
    stiffness: Float = 360f
) {
    val layoutInfo = this.layoutInfo
    val visibleItem = layoutInfo.visibleItemsInfo.find { it.index == targetIndex }

    if (visibleItem != null) {
        val currentOffset = visibleItem.offset
        val deltaToScroll = (currentOffset - desiredOffsetPx).toFloat()

        if (kotlin.math.abs(deltaToScroll) > 1f) {
            var previousValue = 0f
            val anim = Animatable(0f)
            val springSpec = spring<Float>(
                dampingRatio = dampingRatio,
                stiffness = stiffness
            )
            this.scroll {
                anim.animateTo(
                    targetValue = deltaToScroll,
                    animationSpec = springSpec
                ) {
                    val delta = this.value - previousValue
                    scrollBy(delta)
                    previousValue = this.value
                }
            }
            return
        }
    }

    this.animateScrollToItem(index = targetIndex, scrollOffset = fallbackScrollOffsetPx)
}

// 默认歌词视口边缘羽化高度
private val EdgeFadeHeight = 32.dp
