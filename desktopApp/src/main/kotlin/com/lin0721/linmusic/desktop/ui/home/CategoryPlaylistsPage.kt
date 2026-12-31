package com.lin0721.linmusic.desktop.ui.home

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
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
import androidx.compose.ui.unit.sp
import com.lin0721.linmusic.core.i18n.S
import com.lin0721.linmusic.core.platform.PlatformMessages
import com.lin0721.linmusic.core.platform.UnifiedPlaylist
import com.lin0721.linmusic.core.platform.repository.PlaylistCategorySort
import com.lin0721.linmusic.core.platform.repository.UnifiedPlaylistTag
import com.lin0721.linmusic.core.source.MusicPlatform
import com.lin0721.linmusic.desktop.ui.components.HoverScrollbarBox
import com.lin0721.linmusic.desktop.ui.components.LoadMoreError
import com.lin0721.linmusic.desktop.ui.home.platform.PlatformTabHeading
import com.lin0721.linmusic.desktop.ui.home.platform.formatCompactPlayCount
import com.lin0721.linmusic.desktop.ui.search.PageTitle
import com.lin0721.linmusic.desktop.ui.theme.DesktopColors
import com.lin0721.linmusic.feature.music.ui.CategoryPlaylistsListState
import com.lin0721.linmusic.feature.music.ui.CategoryPlaylistsUiState
import com.lin0721.linmusic.feature.music.ui.PlatformCategoryPlaylistsViewModel
import com.lin0721.linmusic.feature.music.ui.label

private const val LOAD_MORE_ROW_THRESHOLD = 2
private val GridPadding = 24.dp
// 卡片自带 8dp 内边距，扣掉后封面才和标题左对齐
private val CardRowPadding = GridPadding - 8.dp
private val GridSpacing = 8.dp

// 三平台共用的分类歌单页：第一张歌单放大，其余按排序进网格
@Composable
fun CategoryPlaylistsPage(
    platform: MusicPlatform,
    category: UnifiedPlaylistTag,
    viewModel: PlatformCategoryPlaylistsViewModel,
    onPlaylistClick: (UnifiedPlaylist) -> Unit,
    modifier: Modifier = Modifier
) {
    LaunchedEffect(category) { viewModel.load(category) }
    val state by viewModel.uiState.collectAsState()
    val isFeaturedPlaying by viewModel.isFeaturedPlaying.collectAsState()

    if (state.disabled) {
        Box(modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
            Text(PlatformMessages.searchDisabledError(platform), color = DesktopColors.TextGray)
        }
        return
    }
    val scrollState = rememberLazyListState()
    val loaded = state.list as? CategoryPlaylistsListState.Success
    val nearEnd by remember(scrollState) {
        derivedStateOf {
            val info = scrollState.layoutInfo
            val lastVisible = info.visibleItemsInfo.lastOrNull()?.index ?: 0
            info.totalItemsCount > 0 && lastVisible >= info.totalItemsCount - LOAD_MORE_ROW_THRESHOLD
        }
    }
    LaunchedEffect(nearEnd, loaded) {
        if (nearEnd && loaded != null && loaded.hasMore && !loaded.isLoadingMore && loaded.loadMoreError == null) {
            viewModel.loadMore()
        }
    }

    // 头部底色要铺满左右，网格只能按行排进列表
    BoxWithConstraints(modifier.fillMaxSize()) {
        val columns = ((maxWidth - CardRowPadding * 2 + GridSpacing) / (CardWidth + GridSpacing)).toInt().coerceAtLeast(1)
        HoverScrollbarBox(scrollState) {
            LazyColumn(
                state = scrollState,
                modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(bottom = 28.dp),
                verticalArrangement = Arrangement.spacedBy(16.dp)
            ) {
                item(key = "header") {
                    val featured = state.featured
                    if (featured == null) {
                        Box(Modifier.padding(start = GridPadding, end = GridPadding, top = GridPadding)) { PageTitle(category.name) }
                    } else {
                        FeaturedDetailHero(
                            hero = FeaturedHero(
                                key = featured.id.canonical,
                                coverUrl = featured.coverUrl,
                                overline = category.name,
                                title = featured.name,
                                subtitle = featured.blurb() ?: playCountText(featured)
                            ),
                            isPlaying = isFeaturedPlaying,
                            isLoading = state.isFeaturedLoading,
                            onPlay = viewModel::toggleFeatured,
                            onShuffle = { viewModel.playFeatured(shuffle = true) },
                            onOpen = { onPlaylistClick(featured) }
                        )
                    }
                }
                if (state.sorts.size > 1) {
                    item(key = "sorts") {
                        Row(
                            Modifier.padding(horizontal = GridPadding),
                            horizontalArrangement = Arrangement.spacedBy(20.dp)
                        ) {
                            state.sorts.forEach { sort ->
                                PlatformTabHeading(
                                    text = sort.label(platform, S),
                                    selected = sort == state.selectedSort,
                                    onClick = { viewModel.selectSort(sort) },
                                    fontSize = 16.sp
                                )
                            }
                        }
                    }
                }
                playlistItems(state, columns, onPlaylistClick, viewModel::retry, viewModel::loadMore)
            }
        }
    }
}

private fun LazyListScope.playlistItems(
    state: CategoryPlaylistsUiState,
    columns: Int,
    onPlaylistClick: (UnifiedPlaylist) -> Unit,
    onRetry: () -> Unit,
    onLoadMore: () -> Unit
) {
    when (val list = state.list) {
        CategoryPlaylistsListState.Loading -> item(key = "loading") { HomeTabLoading(Modifier.fillMaxWidth().height(240.dp)) }
        is CategoryPlaylistsListState.Error -> item(key = "error") {
            HomeTabError(list.message, onRetry, Modifier.fillMaxWidth().height(240.dp))
        }
        CategoryPlaylistsListState.Empty -> item(key = "empty") {
            Box(Modifier.fillMaxWidth().height(240.dp), contentAlignment = Alignment.Center) {
                Text(S.desktop.categoryEmptyPlaylistsHint, color = DesktopColors.TextGray)
            }
        }
        is CategoryPlaylistsListState.Success -> {
            items(list.playlists.chunked(columns), key = { row -> row.first().id.canonical }) { row ->
                Row(
                    Modifier.fillMaxWidth().padding(horizontal = CardRowPadding),
                    horizontalArrangement = Arrangement.spacedBy(GridSpacing)
                ) {
                    row.forEach { playlist ->
                        val blurb = playlist.blurb().takeIf { state.selectedSort == PlaylistCategorySort.FEATURED }
                        Box(Modifier.weight(1f)) {
                            CardTile(playlist.coverUrl, playlist.name, blurb ?: playCountText(playlist)) { onPlaylistClick(playlist) }
                        }
                    }
                    repeat(columns - row.size) { Spacer(Modifier.weight(1f)) }
                }
            }
            if (list.isLoadingMore) {
                item(key = "loading_more") {
                    Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
                        CircularProgressIndicator(color = DesktopColors.Accent)
                    }
                }
            }
            list.loadMoreError?.let { message ->
                item(key = "load_more_error") { LoadMoreError(message, onLoadMore) }
            }
        }
    }
}

private fun UnifiedPlaylist.blurb(): String? = description?.trim()?.takeIf { it.isNotEmpty() }

private fun playCountText(playlist: UnifiedPlaylist): String =
    if (playlist.playCount > 0L) formatCompactPlayCount(playlist.playCount) else playlist.creator?.nickname.orEmpty()
