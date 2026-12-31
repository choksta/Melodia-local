package com.lin0721.linmusic.feature.player.ui

import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Stable
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Dp

private const val PORTRAIT_TITLE_SCROLL_FRACTION = 0.5f

// 由列表滚动位置推导的视觉指标：顶栏标题显隐、封面缩放、背景层位移
@Stable
class FullPlayerScrollMetrics(private val listState: LazyListState) {

    // 封面滚出视野后没有实测尺寸，沿用最后一次记录的高度做估算
    private var coverHeight by mutableStateOf(1000f)
    // 非快照容器：derivedStateOf 计算块内缓存已滚过项的实测高度，避免经过 fill_gap_* 时按固定 250px 估算跳变
    private val cachedItemHeights = HashMap<Int, Int>()

    val showTitleInBar by derivedStateOf {
        listState.firstVisibleItemIndex > 0 || listState.layoutInfo.visibleItemsInfo.firstOrNull()
            // 平板竖屏首屏是一整项，歌名滚出顶部时就该接上顶栏
            ?.let { it.key == TABLET_PORTRAIT_HERO_KEY && it.offset < -it.size * PORTRAIT_TITLE_SCROLL_FRACTION } == true
    }

    val backgroundTranslationY by derivedStateOf {
        val visibleItems = listState.layoutInfo.visibleItemsInfo
        visibleItems.forEach { item -> cachedItemHeights[item.index] = item.size }
        val coverItem = visibleItems.firstOrNull { it.key == "cover" || it.key == TABLET_PORTRAIT_HERO_KEY }
        if (coverItem != null) {
            coverHeight = coverItem.size.toFloat()
            coverItem.offset.toFloat()
        } else {
            val firstIndex = listState.firstVisibleItemIndex
            val firstOffset = listState.firstVisibleItemScrollOffset
            val subsequentScroll = (1 until firstIndex).sumOf { cachedItemHeights[it] ?: 250 } + firstOffset
            -(coverHeight + subsequentScroll)
        }
    }
}

@Composable
fun rememberFullPlayerScrollMetrics(listState: LazyListState): FullPlayerScrollMetrics =
    remember(listState) { FullPlayerScrollMetrics(listState) }

const val FullPlayerFillGapKeyPrefix = "fill_gap_"
const val FullPlayerFillGapTailKey = "${FullPlayerFillGapKeyPrefix}tail"

private const val FullPlayerPlaybackBaseItemCount = 6

// 计算信息卡片区在 LazyColumn 中的起始下标，需与 fullPlayerPlaybackSection 的 item 插入条件一致
internal fun fullPlayerInfoStartIndex(
    hasFillGap: Boolean,
    hasItemGap: Boolean
): Int {
    val gapItems = if (hasFillGap || hasItemGap) FullPlayerFillGapCount else 0
    val tailItems = if (hasFillGap) 1 else 0
    return FullPlayerPlaybackBaseItemCount + gapItems + tailItems
}

// 统计锚点项之前由撑满留白插入的 fill_gap_* 条目总高度，不含末尾 tail
internal fun sumFillGapHeightBeforeAnchor(
    items: List<Pair<String?, Int>>,
    anchorKey: String
): Int {
    var total = 0
    for ((key, size) in items) {
        if (key == anchorKey) break
        if (key != null && key.startsWith(FullPlayerFillGapKeyPrefix) && key != FullPlayerFillGapTailKey) {
            total += size
        }
    }
    return total
}

// 撑满首屏时，把首屏剩余高度均分给各留白项；只统计 contentKeys 的实测高度，留白项自身变化不会反过来影响计算
@Composable
fun rememberFullPlayerFillGap(
    listState: LazyListState,
    enabled: Boolean,
    gapCount: Int,
    contentKeys: List<String>,
    bottomReserve: Dp,
    paused: Boolean = false
): Dp {
    val density = LocalDensity.current
    val bottomReservePx = with(density) { bottomReserve.roundToPx() }
    // 滚动中项可能移出视野失去实测尺寸，沿用最后一次记录的高度，避免留白随滚动跳变
    val cachedSizes = remember(listState) { HashMap<String, Int>() }
    // 非快照容器：derivedStateOf 计算块内不能写 Compose 状态
    val lastSettledGapPx = remember(listState) { IntArray(1) }
    val gapPx by remember(listState, enabled, gapCount, contentKeys, bottomReservePx, paused) {
        derivedStateOf {
            if (!enabled || gapCount <= 0) return@derivedStateOf 0
            if (paused) return@derivedStateOf lastSettledGapPx[0]
            val info = listState.layoutInfo
            info.visibleItemsInfo.forEach { item ->
                val key = item.key as? String ?: return@forEach
                if (key in contentKeys) cachedSizes[key] = item.size
            }
            // 尚有项未测量过说明首屏已放不下，无需补白
            if (contentKeys.any { it !in cachedSizes }) return@derivedStateOf 0
            val available = info.viewportSize.height - info.beforeContentPadding - bottomReservePx
            val remaining = available - contentKeys.sumOf { cachedSizes.getValue(it) }
            val next = (remaining / gapCount).coerceAtLeast(0)
            lastSettledGapPx[0] = next
            next
        }
    }
    return with(density) { gapPx.toDp() }
}
