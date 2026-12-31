package com.lin0721.linmusic.desktop.ui.home

import androidx.compose.animation.BoundsTransform
import androidx.compose.animation.ExperimentalSharedTransitionApi
import androidx.compose.animation.animateBounds
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.LookaheadScope
import com.lin0721.linmusic.desktop.ui.components.LocalUiMotion
import com.lin0721.linmusic.desktop.ui.components.uiTween
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

// 与移动端平板首页一致的重排动画：卡片先按新排版算出目标位置与尺寸，再从旧位置平滑过去
const val LAYOUT_REFLOW_MS = 300

// 首页内容区的 LookaheadScope；右侧栏开合导致列数整体切换时，格子由此做位置与尺寸过渡
val LocalHomeLookaheadScope = staticCompositionLocalOf<LookaheadScope?> { null }

// 拖动调整侧栏宽度期间为 true：内容随宽度逐帧重排，不做过渡动画，否则格子会拖着旧位置滞后
val LocalPaneResizing = compositionLocalOf { false }

@OptIn(ExperimentalSharedTransitionApi::class)
private val HomeReflowBoundsTransform = BoundsTransform { _, _ ->
    tween(LAYOUT_REFLOW_MS, easing = FastOutSlowInEasing)
}

// 只对排版变化本身做动画；列表滚动这类父级整体移动不参与
@OptIn(ExperimentalSharedTransitionApi::class)
@Composable
fun Modifier.homeReflowBounds(): Modifier {
    if (LocalPaneResizing.current || !LocalUiMotion.current.enabled) return this
    val scope = LocalHomeLookaheadScope.current ?: return this
    return this.animateBounds(lookaheadScope = scope, boundsTransform = HomeReflowBoundsTransform)
}

private const val ENTRANCE_DURATION_MS = 220
private const val ENTRANCE_STAGGER_MS = 20L
private const val ENTRANCE_MAX_STAGGER_INDEX = 10

// 仅在首次入场时错峰渐显，滚动回看或分页追加不再重播
@Composable
internal fun rememberDesktopFirstAppearModifier(
    key: Any,
    index: Int,
    animatedKeys: MutableSet<Any>,
    initialBatchLimit: Int,
    offsetPx: Float = 16f
): Modifier {
    val shouldAnimate = remember(key) {
        key !in animatedKeys && index < initialBatchLimit
    }
    if (!shouldAnimate) return Modifier

    val alpha = remember(key) { Animatable(0f) }
    val translateY = remember(key) { Animatable(offsetPx) }
    val alphaSpec = uiTween<Float>(ENTRANCE_DURATION_MS)
    val slideSpec = uiTween<Float>(ENTRANCE_DURATION_MS)

    LaunchedEffect(key) {
        animatedKeys.add(key)
        val delayMs = (index.coerceAtMost(ENTRANCE_MAX_STAGGER_INDEX)) * ENTRANCE_STAGGER_MS
        if (delayMs > 0L) delay(delayMs)
        launch { alpha.animateTo(1f, alphaSpec) }
        launch { translateY.animateTo(0f, slideSpec) }
    }

    return Modifier.graphicsLayer {
        this.alpha = alpha.value
        this.translationY = translateY.value
    }
}
