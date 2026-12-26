package com.lin0721.linmusic.feature.listendata.ui

import kotlin.math.roundToInt

// 按左右内边距均匀计算第 index 个数据点的横坐标
fun chartPointX(
    index: Int,
    count: Int,
    widthPx: Float,
    horizontalInsetPx: Float = 0f
): Float {
    val safeWidth = widthPx.coerceAtLeast(0f)
    if (count <= 1) return safeWidth / 2f
    val inset = horizontalInsetPx.coerceIn(0f, safeWidth / 2f)
    val usableWidth = (safeWidth - inset * 2f).coerceAtLeast(0f)
    val clampedIndex = index.coerceIn(0, count - 1)
    return inset + usableWidth * clampedIndex / (count - 1)
}

// 将横向坐标映射到最近数据点索引，空列表返回 -1
fun nearestChartIndex(
    xPx: Float,
    count: Int,
    widthPx: Float,
    horizontalInsetPx: Float = 0f
): Int {
    if (count <= 0) return -1
    if (count == 1) return 0
    val safeWidth = widthPx.coerceAtLeast(0f)
    val inset = horizontalInsetPx.coerceIn(0f, safeWidth / 2f)
    val usableWidth = safeWidth - inset * 2f
    if (usableWidth <= 0f) return 0
    val ratio = ((xPx - inset) / usableWidth).coerceIn(0f, 1f)
    return (ratio * (count - 1)).roundToInt().coerceIn(0, count - 1)
}

// 将居中对齐 anchorX 的标签左侧坐标钳制在容器内
fun clampFloatingLabelX(
    anchorX: Float,
    labelWidthPx: Float,
    containerWidthPx: Float
): Float {
    val maxLeft = (containerWidthPx - labelWidthPx).coerceAtLeast(0f)
    return (anchorX - labelWidthPx / 2f).coerceIn(0f, maxLeft)
}
