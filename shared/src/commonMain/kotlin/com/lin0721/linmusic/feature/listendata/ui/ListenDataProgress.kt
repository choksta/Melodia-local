package com.lin0721.linmusic.feature.listendata.ui

import com.lin0721.linmusic.core.ui.theme.DataEnterStaggerFraction

// 把总进度换算成组内第 index 项的进度：前 DataEnterStaggerFraction 用于错开各项起始，
// 余下比例是单项自身的生长时长，于是首项先动、末项收尾时整组同时结束
fun itemProgress(total: Float, index: Int, count: Int): Float {
    if (count <= 1) return total
    val start = DataEnterStaggerFraction * index / (count - 1)
    val span = 1f - DataEnterStaggerFraction
    return ((total - start) / span).coerceIn(0f, 1f)
}

// 数值按进度递增；进度未走完时向下取整，避免提前显示终值
fun Int.byProgress(progress: Float): Int = (this * progress).toInt()
