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
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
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
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.rememberVectorPainter
import androidx.compose.ui.layout.layout
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.lin0721.linmusic.core.ui.icons.MelodiaIcons
import com.lin0721.linmusic.core.ui.icons.Sparkle
import kotlin.math.roundToInt

private const val BREATH_MS = 1400

@Stable
class AiGuideRevealState internal constructor() {
    internal val pacer = AiGuideRevealPacer()
    internal var frame by mutableStateOf(pacer.frame)

    // 须是快照状态，否则参数未变的正文组件会跳过重组
    var segments by mutableStateOf(emptyList<AiGuideSegment>())
        internal set
    var documentId by mutableIntStateOf(0)
        private set

    // 只在起停时变化，读它不会逐帧重组
    val settled: Boolean by derivedStateOf { frame.settled }

    internal fun publish() {
        frame = pacer.frame
        documentId = pacer.documentId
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
        state.pacer.submit(document.plain, completed, animate && !fromCache)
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

// 全屏导听正文：首行固定在顶部，生成中不自动滚动
@Composable
fun AiGuideRevealPage(
    state: AiGuideRevealState,
    scrollState: ScrollState,
    completed: Boolean,
    verticalPadding: Dp,
    footerSpacing: Dp,
    modifier: Modifier = Modifier,
    horizontalPadding: Dp = 0.dp,
    maxContentWidth: Dp = Dp.Unspecified,
    footer: @Composable (visible: Boolean) -> Unit,
    article: @Composable () -> Unit
) {
    val documentId = state.documentId
    LaunchedEffect(documentId) {
        // 整篇换掉时回到开头，缓存命中快时中间没有空闲态可借机复位
        if (documentId > 0) scrollState.scrollTo(0)
    }

    Column(
        modifier = modifier
            .verticalScroll(scrollState)
            .padding(horizontal = horizontalPadding, vertical = verticalPadding),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Column(Modifier.widthIn(max = maxContentWidth).fillMaxWidth()) {
            article()
            Column(Modifier.fillMaxWidth().padding(top = footerSpacing)) {
                footer(completed && state.settled)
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
