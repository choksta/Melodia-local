package com.lin0721.linmusic.desktop.ui.home

import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.lin0721.linmusic.core.i18n.S
import com.lin0721.linmusic.core.platform.PlatformMessages
import com.lin0721.linmusic.core.platform.toDisplayTrack
import com.lin0721.linmusic.core.player.PlaybackController
import com.lin0721.linmusic.desktop.ui.components.HoverScrollbarBox
import com.lin0721.linmusic.desktop.ui.components.LoadMoreError
import com.lin0721.linmusic.desktop.ui.components.TabBar
import com.lin0721.linmusic.desktop.ui.theme.DesktopColors
import com.lin0721.linmusic.desktop.ui.track.TrackRow
import com.lin0721.linmusic.feature.music.ui.PlatformSceneDetailViewModel

private const val SCENE_LOAD_MORE_THRESHOLD = 6

// 酷狗场景详情：头部与分类歌单页相同，下面按标签分歌曲
@Composable
fun PlatformSceneDetailPage(
    viewModel: PlatformSceneDetailViewModel,
    controller: PlaybackController,
    modifier: Modifier = Modifier
) {
    val state by viewModel.uiState.collectAsState()
    val isPlaying by viewModel.isPlaying.collectAsState()
    val nowPlaying by controller.nowPlaying.collectAsState()
    val scene = state.scene
    val tab = state.currentTab
    val displayTracks = remember(tab.tracks) { tab.tracks.map { it.toDisplayTrack() } }
    val listState = rememberLazyListState()

    LaunchedEffect(Unit) { viewModel.loadIfNeeded() }

    val nearEnd by remember(listState) {
        derivedStateOf {
            val info = listState.layoutInfo
            val lastVisible = info.visibleItemsInfo.lastOrNull()?.index ?: 0
            info.totalItemsCount > 0 && lastVisible >= info.totalItemsCount - SCENE_LOAD_MORE_THRESHOLD
        }
    }
    LaunchedEffect(nearEnd, tab) {
        if (nearEnd && tab.tracks.isNotEmpty() && tab.hasMore && !tab.isLoading && !tab.isLoadingMore && tab.loadMoreError == null) {
            viewModel.loadMore()
        }
    }

    if (state.disabled) {
        Box(modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
            Text(PlatformMessages.searchDisabledError(scene.platform), color = DesktopColors.TextGray)
        }
        return
    }
    HoverScrollbarBox(listState) {
        LazyColumn(state = listState, modifier = modifier.fillMaxSize(), contentPadding = PaddingValues(bottom = 28.dp)) {
            item(key = "header") {
                val count = scene.songCount.takeIf { it > 0 }
                    ?.let { S.home.sceneSongCount(S.playlist.formatCompactPlayCount(it.toLong())) }
                FeaturedDetailHero(
                    hero = FeaturedHero(
                        key = "scene_${scene.id}",
                        coverUrl = scene.coverUrl,
                        overline = S.player.queue.fmGroupScene,
                        title = scene.displayName,
                        subtitle = listOfNotNull(scene.subtitle.takeIf { it.isNotBlank() }, count).joinToString(" · ")
                    ),
                    isPlaying = isPlaying,
                    isLoading = false,
                    onPlay = viewModel::togglePlay,
                    onShuffle = { viewModel.playAll(shuffle = true) }
                )
            }
            if (scene.tags.size > 1) {
                item(key = "tags") {
                    TabBar(
                        tabs = scene.tags,
                        selected = scene.tags.firstOrNull { it.id == state.selectedTagId } ?: scene.tags.first(),
                        label = { it.name },
                        onSelect = { viewModel.selectTag(it.id) },
                        modifier = Modifier
                            .horizontalScroll(rememberScrollState())
                            .padding(start = 24.dp, end = 24.dp, bottom = 12.dp)
                    )
                }
            }
            val error = tab.error
            when {
                tab.tracks.isNotEmpty() -> {
                    itemsIndexed(displayTracks, key = { _, track -> "${state.selectedTagId}_${track.id}" }) { index, track ->
                        TrackRow(
                            index = index,
                            track = track,
                            isCurrent = nowPlaying?.songId == track.id,
                            onPlay = { viewModel.playSong(index) },
                            checkAvailability = false,
                            modifier = Modifier.padding(horizontal = 16.dp)
                        )
                    }
                    if (tab.isLoadingMore) {
                        item(key = "loading_more") {
                            Box(Modifier.fillMaxWidth().padding(16.dp), contentAlignment = Alignment.Center) {
                                CircularProgressIndicator(color = DesktopColors.Accent)
                            }
                        }
                    }
                    tab.loadMoreError?.let { message ->
                        item(key = "load_more_error") { LoadMoreError(message, viewModel::retryLoadMore) }
                    }
                }
                error != null -> item(key = "error") {
                    HomeTabError(error, viewModel::refresh, Modifier.fillMaxWidth().height(220.dp))
                }
                tab.isLoading || tab.hasMore -> item(key = "loading") {
                    HomeTabLoading(Modifier.fillMaxWidth().height(220.dp))
                }
                else -> item(key = "empty") {
                    Box(Modifier.fillMaxWidth().height(220.dp), contentAlignment = Alignment.Center) {
                        Text(S.home.emptyContent, color = DesktopColors.TextGray)
                    }
                }
            }
        }
    }
}
