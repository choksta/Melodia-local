package com.lin0721.linmusic.feature.home.ui.platform

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.ContentTransform
import androidx.compose.animation.SizeTransform
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearOutSlowInEasing
import androidx.compose.animation.core.MutableTransitionState
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.heightIn
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.dp
import com.lin0721.linmusic.core.ui.theme.LocalUiMotion
import com.lin0721.linmusic.core.ui.theme.UiMotion
import com.lin0721.linmusic.core.ui.theme.uiEnter
import com.lin0721.linmusic.core.ui.theme.uiExit
import com.lin0721.linmusic.core.ui.theme.uiTween

internal const val HomeContentSwitchMs = 220
internal const val HomeIconSwitchMs = 140
internal const val HomeFmDimMs = 150
private const val EXPAND_MS = 300
private const val COLLAPSE_MS = 260
private const val EXPAND_FADE_MS = 150
private const val SWITCH_OUT_MS = 110
private const val SWITCH_IN_DELAY_MS = 40

// 占位高度上限约一屏，否则从展开的长列表切走时转圈会落到屏幕外
private val MaxHeldHeight = 560.dp

// 封面、图标原地交叉淡变
internal fun UiMotion.crossfade(durationMs: Int = HomeContentSwitchMs): ContentTransform =
    transform(fadeIn(tween(durationMs)) togetherWith fadeOut(tween(durationMs)))

// 带文字的内容让旧的先退、新的再进，避免两份文字叠出重影
internal fun UiMotion.fadeThrough(): ContentTransform = transform(
    ContentTransform(
        targetContentEnter = fadeIn(tween(HomeContentSwitchMs - SWITCH_IN_DELAY_MS, delayMillis = SWITCH_IN_DELAY_MS)),
        initialContentExit = fadeOut(tween(SWITCH_OUT_MS)),
        sizeTransform = SizeTransform(clip = false) { _, _ -> tween(HomeContentSwitchMs) }
    )
)

// 整页从加载、出错变成内容时淡入；首次进入页面时直接显示
@Composable
internal fun rememberStateFade(stateKey: Any): Modifier {
    val initialKey = remember { stateKey }
    val alpha = remember(stateKey) { Animatable(if (stateKey == initialKey) 1f else 0f) }
    val spec = uiTween<Float>(HomeContentSwitchMs)
    LaunchedEffect(alpha) { alpha.animateTo(1f, spec) }
    return Modifier.graphicsLayer { this.alpha = alpha.value }
}

@Composable
internal fun rememberExpandState(expanded: Boolean): MutableTransitionState<Boolean> =
    remember { MutableTransitionState(expanded) }.apply { targetState = expanded }

// 折叠部分：展开时向下推开，收起时原路收回。收起动画结束前内容要留着，不能先消失
@Composable
internal fun PlatformExpandable(
    state: MutableTransitionState<Boolean>,
    content: @Composable () -> Unit
) {
    AnimatedVisibility(
        visibleState = state,
        enter = uiEnter(
            expandVertically(tween(EXPAND_MS), expandFrom = Alignment.Top) +
                fadeIn(tween(EXPAND_FADE_MS, easing = LinearOutSlowInEasing))
        ),
        exit = uiExit(
            shrinkVertically(tween(COLLAPSE_MS), shrinkTowards = Alignment.Top) +
                fadeOut(tween(COLLAPSE_MS))
        )
    ) {
        content()
    }
}

// 同一位置的内容互换，高度不同时平滑过渡。
// isLoading 为真的占位沿用上一份内容的高度，避免下方区块先塌上来再弹回去
@Composable
internal fun <S> PlatformContentSwitch(
    targetState: S,
    contentKey: (S) -> Any?,
    modifier: Modifier = Modifier,
    contentAlignment: Alignment = Alignment.TopStart,
    isLoading: (S) -> Boolean = { false },
    content: @Composable (S) -> Unit
) {
    val motion = LocalUiMotion.current
    val density = LocalDensity.current
    var contentHeight by remember { mutableStateOf(0.dp) }
    AnimatedContent(
        targetState = targetState,
        contentKey = contentKey,
        contentAlignment = contentAlignment,
        transitionSpec = { motion.fadeThrough() },
        label = "platform_content_switch",
        modifier = modifier
    ) { state ->
        if (isLoading(state)) {
            Box(Modifier.heightIn(min = contentHeight.coerceAtMost(MaxHeldHeight)), contentAlignment = Alignment.Center) { content(state) }
        } else {
            Box(Modifier.onSizeChanged { contentHeight = with(density) { it.height.toDp() } }) { content(state) }
        }
    }
}
