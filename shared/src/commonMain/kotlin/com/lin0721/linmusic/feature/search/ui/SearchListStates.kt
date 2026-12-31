package com.lin0721.linmusic.feature.search.ui

import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Stable
import androidx.compose.runtime.saveable.Saver
import androidx.compose.runtime.saveable.rememberSaveable
import com.lin0721.linmusic.core.platform.ExternalBrowsablePlatforms
import com.lin0721.linmusic.core.source.MusicPlatform
import com.lin0721.linmusic.feature.search.domain.SearchType

// 各分类与外部平台各自持有滚动位置，切换 Tab 时互不影响
@Stable
class SearchListStates internal constructor(internal val sessionId: Long) {
    val netease: Map<SearchType, LazyListState> = SearchType.entries.associateWith { LazyListState() }
    val platforms: Map<MusicPlatform, Map<PlatformSearchType, LazyListState>> =
        ExternalBrowsablePlatforms.associateWith { PlatformSearchType.entries.associateWith { LazyListState() } }
    val external: Map<MusicPlatform, LazyListState> = MusicPlatform.entries.associateWith { LazyListState() }

    internal val all: List<LazyListState>
        get() = netease.values + platforms.values.flatMap { it.values } + external.values
}

// 会话编号随位置一起保存，离开期间换过关键词或进程重建后不套用旧位置
private fun searchListStatesSaver(sessionId: Long) = Saver<SearchListStates, Pair<Long, List<Int>>>(
    save = { states ->
        states.sessionId to states.all.flatMap { listOf(it.firstVisibleItemIndex, it.firstVisibleItemScrollOffset) }
    },
    restore = { (savedSessionId, positions) ->
        if (savedSessionId == sessionId) {
            SearchListStates(sessionId).also { states ->
                states.all.zip(positions.chunked(2)) { state, (index, offset) -> state.requestScrollToItem(index, offset) }
            }
        } else {
            null
        }
    }
)

// 返回页面时恢复离开前的位置，新一轮搜索换用全新状态从顶部开始
@Composable
fun rememberSearchListStates(sessionId: Long): SearchListStates =
    rememberSaveable(sessionId, saver = searchListStatesSaver(sessionId)) { SearchListStates(sessionId) }
