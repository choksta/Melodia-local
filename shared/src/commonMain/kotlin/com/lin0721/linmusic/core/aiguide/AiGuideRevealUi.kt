package com.lin0721.linmusic.core.aiguide

import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Image
import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.text.BasicText
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.rememberVectorPainter
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.layout
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.lin0721.linmusic.core.ui.icons.MelodiaIcons
import com.lin0721.linmusic.core.ui.icons.Sparkle
import kotlin.math.abs
import kotlin.math.roundToInt

// 首行与最新一行相对视口高度的位置
private const val LEAD_FRACTION = 0.45f
private const val ANCHOR_FRACTION = 0.55f
private const val RESUME_FRACTION = 0.08f
private const val SETTLE_FRAMES = 2
private const val BREATH_MS = 1400

@Stable
class AiGuideRevealState internal constructor() {
    internal val pacer = AiGuideRevealPacer()
    internal var frame by mutableStateOf(pacer.frame)
    internal var pressed = false

    // 须是快照状态，否则参数未变的正文组件会跳过重组
    var segments by mutableStateOf(emptyList<AiGuideSegment>())
        internal set
    var documentId by mutableIntStateOf(0)
        private set
    var live by mutableStateOf(false)
        private set

    // 只在起停时变化，读它不会逐帧重组
    val settled: Boolean by derivedStateOf { frame.settled }

    internal fun publish() {
        frame = pacer.frame
        documentId = pacer.documentId
        live = pacer.live
    }
}

@Composable
fun rememberAiGuideReveal(
    text: String,
    completed: Boolean,
    fromCache: Boolean,
    animate: Boolean,
    transform: (List<AiGuideSection>) -> List<AiGuideSection> = { it }
): AiGuideRevealState {
    val state = remember { AiGuideRevealState() }
    // 组合期间提交，新文本与旧进度不会错配出一帧
    remember(text, completed, fromCache, animate) {
        val document = aiGuideDocument(text, completed, transform)
        state.segments = document.segments
        state.pacer.submit(document.plain, completed, animate && !fromCache, fromCache)
        state.publish()
    }
    LaunchedEffect(state, text, completed, animate) {
        while (!state.pacer.frame.settled) {
            withFrameNanos { state.frame = state.pacer.advance(it) }
        }
    }
    return state
}

@Composable
fun AiGuideRevealText(
    state: AiGuideRevealState,
    titleStyle: TextStyle,
    bodyStyle: TextStyle,
    sectionSpacing: Dp,
    titleSpacing: Dp,
    modifier: Modifier = Modifier
) {
    Column(modifier.fillMaxWidth()) {
        var afterTitle = false
        state.segments.forEachIndexed { index, segment ->
            val spacing = when {
                index == 0 -> 0.dp
                segment.startsSection -> sectionSpacing
                afterTitle -> titleSpacing
                else -> 0.dp
            }
            afterTitle = segment.isTitle
            key(state.documentId, index) {
                RevealSegment(state, segment, if (segment.isTitle) titleStyle else bodyStyle, spacing)
            }
        }
    }
}

private class TextLayoutHolder {
    var result: TextLayoutResult? = null
}

@Composable
private fun RevealSegment(state: AiGuideRevealState, segment: AiGuideSegment, style: TextStyle, spacing: Dp) {
    val slice by remember(state, segment.start, segment.text.length) {
        derivedStateOf { state.frame.slice(segment.start, segment.text.length) }
    }
    val current = slice
    if (current == AiGuideSlice.Hidden) return

    val holder = remember { TextLayoutHolder() }
    val partial = current as? AiGuideSlice.Partial
    val content = if (partial == null) {
        AnnotatedString(segment.text)
    } else {
        fadedText(segment.text, partial, style.color)
    }
    // 按整段排版保证换行稳定，高度只算到已露出的那一行
    val clip = if (partial != null && partial.end < segment.text.length) {
        Modifier.clipToBounds().layout { measurable, constraints ->
            val placeable = measurable.measure(constraints)
            val result = holder.result
            val height = if (result == null) {
                placeable.height
            } else {
                val offset = (partial.end - 1).coerceIn(0, result.layoutInput.text.length)
                result.getLineBottom(result.getLineForOffset(offset)).roundToInt()
                    .coerceAtMost(placeable.height)
            }
            layout(placeable.width, height) { placeable.place(0, 0) }
        }
    } else {
        Modifier
    }
    BasicText(
        text = content,
        style = style,
        onTextLayout = { holder.result = it },
        modifier = Modifier.padding(top = spacing).fillMaxWidth().then(clip)
    )
}

private fun fadedText(text: String, slice: AiGuideSlice.Partial, color: Color): AnnotatedString {
    val builder = AnnotatedString.Builder(text)
    slice.fades.forEach { fade ->
        builder.addStyle(SpanStyle(color = color.copy(alpha = color.alpha * fade.alpha)), fade.start, fade.end)
    }
    if (slice.end < text.length) builder.addStyle(SpanStyle(color = Color.Transparent), slice.end, text.length)
    return builder.toAnnotatedString()
}

// 按住时暂停自动跟随
fun Modifier.aiGuidePressTracker(state: AiGuideRevealState): Modifier = pointerInput(state) {
    awaitPointerEventScope {
        while (true) {
            val event = awaitPointerEvent(PointerEventPass.Initial)
            state.pressed = event.changes.any { it.pressed }
        }
    }
}

@Composable
fun AiGuideFollowEffect(
    state: AiGuideRevealState,
    scrollState: ScrollState,
    completed: Boolean,
    animate: Boolean,
    anchorFraction: Float,
    contentEnd: () -> Int,
    onFinished: () -> Unit = {}
) {
    val documentId = state.documentId
    val follower = remember(state, documentId) { AiGuideFollower(snapPending = state.frame.visible > 0) }
    val latestContentEnd by rememberUpdatedState(contentEnd)
    val latestFinished by rememberUpdatedState(onFinished)

    LaunchedEffect(follower) {
        // 整篇换掉时也回到开头，缓存命中快时中间没有空闲态可借机复位
        if (documentId > 0 || state.frame.visible == 0) scrollState.scrollTo(0)
    }
    if (!state.live) return
    LaunchedEffect(follower, completed, animate) {
        var lastNanos = 0L
        var settledFrames = 0
        while (settledFrames < SETTLE_FRAMES) {
            val now = withFrameNanos { it }
            val delta = if (lastNanos == 0L) 0f else (now - lastNanos) / 1e9f
            lastNanos = now
            val viewport = scrollState.viewportSize
            val target = (latestContentEnd() - (viewport * anchorFraction).roundToInt()).coerceAtLeast(0)
            val distance = follower.step(
                value = scrollState.value,
                maxValue = scrollState.maxValue,
                target = target,
                resumeRange = (viewport * RESUME_FRACTION).roundToInt(),
                busy = state.pressed || scrollState.isScrollInProgress,
                deltaSec = delta,
                snap = !animate
            )
            if (distance != 0f) {
                scrollState.dispatchRawDelta(distance)
                follower.onScrolled(scrollState.value)
            }
            val arrived = !follower.following || abs(minOf(target, scrollState.maxValue) - scrollState.value) <= 1
            settledFrames = if (completed && state.frame.settled && arrived) settledFrames + 1 else 0
        }
        latestFinished()
    }
}

// 全屏导听正文：生成中的文章从视口中部起笔并跟随最新一行
@Composable
fun AiGuideRevealPage(
    state: AiGuideRevealState,
    scrollState: ScrollState,
    completed: Boolean,
    animate: Boolean,
    verticalPadding: Dp,
    footerSpacing: Dp,
    modifier: Modifier = Modifier,
    horizontalPadding: Dp = 0.dp,
    maxContentWidth: Dp = Dp.Unspecified,
    footer: @Composable (visible: Boolean) -> Unit,
    article: @Composable () -> Unit
) {
    BoxWithConstraints(modifier.aiGuidePressTracker(state)) {
        val density = LocalDensity.current
        val basePx = with(density) { verticalPadding.roundToPx() }
        val liveEdgePx = (constraints.maxHeight * LEAD_FRACTION).roundToInt().coerceAtLeast(basePx)
        // 生成完后收掉起笔留白，同步回滚等量距离，画面不动
        var collapsedPx by remember(state.documentId) { mutableIntStateOf(0) }
        val leadPx = if (state.live) (liveEdgePx - collapsedPx).coerceAtLeast(basePx) else basePx
        val tailPx = if (state.live) liveEdgePx else basePx
        var articlePx by remember { mutableIntStateOf(0) }

        AiGuideFollowEffect(
            state = state,
            scrollState = scrollState,
            completed = completed,
            animate = animate,
            anchorFraction = ANCHOR_FRACTION,
            contentEnd = { leadPx + articlePx },
            onFinished = {
                val removable = minOf(leadPx - basePx, scrollState.value)
                if (removable > 0) {
                    collapsedPx += removable
                    scrollState.dispatchRawDelta(-removable.toFloat())
                }
            }
        )

        Column(
            modifier = Modifier
                .fillMaxWidth()
                .verticalScroll(scrollState)
                .padding(horizontal = horizontalPadding),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Column(Modifier.widthIn(max = maxContentWidth).fillMaxWidth()) {
                Spacer(Modifier.height(with(density) { leadPx.toDp() }))
                Column(Modifier.fillMaxWidth().onSizeChanged { articlePx = it.height }) {
                    article()
                }
                Column(Modifier.fillMaxWidth().padding(top = footerSpacing)) {
                    footer(completed && state.settled)
                }
                Spacer(Modifier.height(with(density) { tailPx.toDp() }))
            }
        }
    }
}

// 尚未出字时的呼吸提示
@Composable
fun AiGuideWaiting(
    text: String,
    iconTint: Color,
    textStyle: TextStyle,
    iconSize: Dp,
    spacing: Dp,
    modifier: Modifier = Modifier
) {
    val transition = rememberInfiniteTransition(label = "aiGuideWaiting")
    val breath = transition.animateFloat(
        initialValue = 0f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(tween(BREATH_MS, easing = FastOutSlowInEasing), RepeatMode.Reverse),
        label = "aiGuideBreath"
    )
    Column(
        modifier = modifier,
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(spacing)
    ) {
        Image(
            painter = rememberVectorPainter(MelodiaIcons.Sparkle),
            contentDescription = null,
            colorFilter = ColorFilter.tint(iconTint),
            modifier = Modifier.size(iconSize).graphicsLayer {
                alpha = 0.4f + 0.6f * breath.value
                scaleX = 0.9f + 0.18f * breath.value
                scaleY = 0.9f + 0.18f * breath.value
            }
        )
        BasicText(text = text, style = textStyle)
    }
}
