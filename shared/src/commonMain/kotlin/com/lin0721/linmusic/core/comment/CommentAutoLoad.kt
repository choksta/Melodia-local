package com.lin0721.linmusic.core.comment

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue

// 接近末尾时自动翻页；翻页后可见条数没变（整页被屏蔽）就停下，避免连续请求。返回是否需要手动加载
@Composable
fun commentAutoLoad(
    listKey: Any?,
    nearEnd: Boolean,
    visibleCount: Int,
    canLoadMore: Boolean,
    onLoadMore: () -> Unit
): Boolean {
    var requestedCount by remember(listKey) { mutableStateOf<Int?>(null) }
    LaunchedEffect(listKey, nearEnd, visibleCount, canLoadMore) {
        if (nearEnd && canLoadMore && requestedCount != visibleCount) {
            requestedCount = visibleCount
            onLoadMore()
        }
    }
    return canLoadMore && requestedCount == visibleCount
}
