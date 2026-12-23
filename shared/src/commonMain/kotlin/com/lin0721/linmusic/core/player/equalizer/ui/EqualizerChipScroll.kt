package com.lin0721.linmusic.core.player.equalizer.ui

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.SizeTransform
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.gestures.animateScrollBy
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.runtime.Composable
import com.lin0721.linmusic.core.player.equalizer.EqualizerPresets

// 仅在目标未完整可见时滚动最小距离，点击已可见的预设时整排不动
suspend fun LazyListState.revealItem(index: Int) {
    if (index < 0) return
    val info = layoutInfo
    val item = info.visibleItemsInfo.firstOrNull { it.index == index }
    if (item == null) {
        animateScrollToItem(index)
        return
    }
    val start = info.viewportStartOffset
    val end = info.viewportEndOffset
    val delta = when {
        item.offset < start -> item.offset - start
        item.offset + item.size > end -> item.offset + item.size - end
        else -> return
    }
    animateScrollBy(delta.toFloat())
}

// 刚保存的预设沿用"自定义"的列表 key，Chip 原地换名而不是一出一进
fun presetChipKey(presetId: String, handoffPresetId: String?): String =
    if (presetId == handoffPresetId) EqualizerPresets.CUSTOM_ID else presetId

// 名称变化时淡入淡出并平滑过渡宽度
@Composable
fun AnimatedChipLabel(label: String, content: @Composable (String) -> Unit) {
    AnimatedContent(
        targetState = label,
        transitionSpec = {
            fadeIn(tween(220, delayMillis = 60)) togetherWith fadeOut(tween(120)) using
                SizeTransform(clip = false) { _, _ -> tween(260) }
        },
        label = "eqChipLabel"
    ) { text -> content(text) }
}
