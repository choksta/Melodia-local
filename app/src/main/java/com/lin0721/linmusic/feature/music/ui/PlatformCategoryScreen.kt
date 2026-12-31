package com.lin0721.linmusic.feature.music.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyGridScope
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.lin0721.linmusic.LocalBottomOverlayInset
import com.lin0721.linmusic.core.i18n.S
import com.lin0721.linmusic.core.platform.PlatformMessages
import com.lin0721.linmusic.core.platform.UnifiedPlaylist
import com.lin0721.linmusic.core.platform.repository.PlaylistCategorySort
import com.lin0721.linmusic.core.platform.repository.UnifiedPlaylistTag
import com.lin0721.linmusic.core.source.MusicPlatform
import com.lin0721.linmusic.core.ui.components.EmptyState
import com.lin0721.linmusic.core.ui.components.ErrorState
import com.lin0721.linmusic.core.ui.components.LoadMoreError
import com.lin0721.linmusic.core.ui.components.ShortSplitBackdrop
import com.lin0721.linmusic.core.ui.components.ShortSplitContentTop
import com.lin0721.linmusic.core.ui.components.ShortSplitDetailScaffold
import com.lin0721.linmusic.core.ui.components.ShortSplitPaneActions
import com.lin0721.linmusic.core.ui.components.ShortSplitPaneTitle
import com.lin0721.linmusic.core.ui.components.ShortSplitTabsTop
import com.lin0721.linmusic.core.ui.components.ToastManager
import com.lin0721.linmusic.core.ui.components.UnderlineTabRow
import com.lin0721.linmusic.core.ui.icons.MelodiaIcons
import com.lin0721.linmusic.core.ui.theme.LocalMelodiaShortHeight
import com.lin0721.linmusic.core.ui.theme.MelodiaSpacing
import com.lin0721.linmusic.core.ui.theme.rememberMelodiaGridColumns
import com.lin0721.linmusic.feature.home.ui.LoadingIndicator
import com.lin0721.linmusic.feature.home.ui.withCoverParam
import org.koin.androidx.compose.koinViewModel
import org.koin.core.qualifier.named

private const val LOAD_MORE_THRESHOLD = 4

// 分类歌单页，三平台共用；第一张歌单放大，其余进网格
@Composable
fun PlatformCategoryScreen(
    platform: MusicPlatform,
    category: UnifiedPlaylistTag,
    viewModel: PlatformCategoryPlaylistsViewModel = koinViewModel(
        key = "category_${platform.name}_${category.id}_${category.name}",
        qualifier = named(platform.name)
    ),
    onBack: () -> Unit,
    onPlaylistClick: (UnifiedPlaylist) -> Unit
) {
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()
    val isFeaturedPlaying by viewModel.isFeaturedPlaying.collectAsStateWithLifecycle()

    LaunchedEffect(viewModel) { viewModel.load(category) }
    LaunchedEffect(viewModel) { viewModel.toastEvent.collect { ToastManager.showToast(it) } }

    if (LocalMelodiaShortHeight.current) {
        val featured = uiState.featured
        ShortSplitDetailScaffold(
            backdrop = if (featured?.coverUrl.isNullOrBlank()) {
                ShortSplitBackdrop.Solid()
            } else {
                ShortSplitBackdrop.Image(url = featured.coverUrl, title = category.name)
            },
            onBack = onBack,
            leftPaneContent = {
                ShortSplitPaneTitle(
                    title = category.name,
                    subtitle = featured?.name.orEmpty(),
                    fontSize = if (featured != null) 32.sp else 40.sp
                )
                if (featured != null) {
                    ShortSplitPaneActions(
                        isPlaying = isFeaturedPlaying,
                        onPlay = viewModel::toggleFeatured,
                        onShuffle = { viewModel.playFeatured(shuffle = true) }
                    )
                }
            }
        ) {
            if (uiState.disabled) {
                Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    EmptyState(icon = MelodiaIcons.Library, title = PlatformMessages.searchDisabledError(platform))
                }
            } else {
                Column(modifier = Modifier.fillMaxSize()) {
                    if (uiState.sorts.size > 1 && (featured != null || uiState.list != CategoryPlaylistsListState.Loading)) {
                        UnderlineTabRow(
                            items = uiState.sorts.map { it.label(platform, S) },
                            selectedIndex = uiState.sorts.indexOf(uiState.selectedSort),
                            onSelected = { viewModel.selectSort(uiState.sorts[it]) },
                            modifier = Modifier.padding(top = ShortSplitTabsTop)
                        )
                    }
                    CategoryPlaylistsGrid(
                        platform = platform,
                        categoryName = category.name,
                        uiState = uiState,
                        isFeaturedPlaying = isFeaturedPlaying,
                        onSelectSort = viewModel::selectSort,
                        onToggleFeatured = viewModel::toggleFeatured,
                        onShuffleFeatured = { viewModel.playFeatured(shuffle = true) },
                        onPlaylistClick = onPlaylistClick,
                        onRetry = viewModel::retry,
                        onLoadMore = viewModel::loadMore,
                        inShortSplit = true
                    )
                }
            }
        }
        return
    }

    CategoryDetailScaffold(title = category.name, coverUrl = uiState.featured?.coverUrl.orEmpty(), onBack = onBack) {
        if (uiState.disabled) {
            Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                EmptyState(icon = MelodiaIcons.Library, title = PlatformMessages.searchDisabledError(platform))
            }
        } else {
            CategoryPlaylistsGrid(
                platform = platform,
                categoryName = category.name,
                uiState = uiState,
                isFeaturedPlaying = isFeaturedPlaying,
                onSelectSort = viewModel::selectSort,
                onToggleFeatured = viewModel::toggleFeatured,
                onShuffleFeatured = { viewModel.playFeatured(shuffle = true) },
                onPlaylistClick = onPlaylistClick,
                onRetry = viewModel::retry,
                onLoadMore = viewModel::loadMore
            )
        }
    }
}

@Composable
private fun CategoryPlaylistsGrid(
    platform: MusicPlatform,
    categoryName: String,
    uiState: CategoryPlaylistsUiState,
    isFeaturedPlaying: Boolean,
    onSelectSort: (PlaylistCategorySort) -> Unit,
    onToggleFeatured: () -> Unit,
    onShuffleFeatured: () -> Unit,
    onPlaylistClick: (UnifiedPlaylist) -> Unit,
    onRetry: () -> Unit,
    onLoadMore: () -> Unit,
    // 大图与排序已放进分栏，网格只剩歌单
    inShortSplit: Boolean = false
) {
    val strings = S
    val gridState = rememberLazyGridState()
    val featured = uiState.featured
    val loaded = uiState.list as? CategoryPlaylistsListState.Success
    val nearEnd by remember(gridState) {
        derivedStateOf {
            val info = gridState.layoutInfo
            val lastVisible = info.visibleItemsInfo.lastOrNull()?.index ?: 0
            info.totalItemsCount > 0 && lastVisible >= info.totalItemsCount - LOAD_MORE_THRESHOLD
        }
    }
    LaunchedEffect(nearEnd, loaded) {
        if (nearEnd && loaded != null && loaded.hasMore && !loaded.isLoadingMore && loaded.loadMoreError == null) onLoadMore()
    }

    LazyVerticalGrid(
        columns = if (inShortSplit) {
            GridCells.Adaptive(112.dp)
        } else {
            GridCells.Fixed(rememberMelodiaGridColumns(compact = 2, expandedPortrait = 4, expandedLandscape = 6))
        },
        state = gridState,
        horizontalArrangement = Arrangement.spacedBy(MelodiaSpacing.sm),
        verticalArrangement = Arrangement.spacedBy(MelodiaSpacing.md),
        contentPadding = PaddingValues(
            start = MelodiaSpacing.md,
            end = MelodiaSpacing.md,
            top = if (inShortSplit && uiState.sorts.size <= 1) ShortSplitContentTop else MelodiaSpacing.sm,
            bottom = LocalBottomOverlayInset.current + MelodiaSpacing.md
        ),
        modifier = Modifier.fillMaxSize()
    ) {
        if (!inShortSplit && featured != null) {
            fullSpanItem("hero") {
                CategoryDetailHero(
                    hero = CategoryHero(
                        key = featured.id.canonical,
                        coverUrl = featured.coverUrl,
                        title = featured.name,
                        subtitle = featured.blurb().ifEmpty {
                            if (featured.playCount > 0L) strings.search.formatCompactCount(featured.playCount) else ""
                        }
                    ),
                    isPlaying = isFeaturedPlaying,
                    isLoading = uiState.isFeaturedLoading,
                    onPlay = onToggleFeatured,
                    onShuffle = onShuffleFeatured,
                    onOpen = { onPlaylistClick(featured) }
                )
            }
        }
        // 首次加载时先不露出，免得大图出来后往下跳
        if (!inShortSplit && uiState.sorts.size > 1 && (featured != null || uiState.list != CategoryPlaylistsListState.Loading)) {
            fullSpanItem("sorts") {
                UnderlineTabRow(
                    items = uiState.sorts.map { it.label(platform, strings) },
                    selectedIndex = uiState.sorts.indexOf(uiState.selectedSort),
                    onSelected = { onSelectSort(uiState.sorts[it]) },
                    contentPadding = PaddingValues()
                )
            }
        }
        when (val list = uiState.list) {
            CategoryPlaylistsListState.Loading -> fullSpanItem("loading") { StateBox { LoadingIndicator() } }
            CategoryPlaylistsListState.Empty -> fullSpanItem("empty") {
                StateBox { EmptyState(icon = MelodiaIcons.Library, title = S.home.kugouMusicEmptyPlaylists) }
            }
            is CategoryPlaylistsListState.Error -> fullSpanItem("error") {
                StateBox { ErrorState(message = list.message, onRetry = onRetry) }
            }
            is CategoryPlaylistsListState.Success -> {
                items(list.playlists, key = { it.id.canonical }) { playlist ->
                    PlatformCoverCard(
                        coverUrl = playlist.coverUrl.withCoverParam("300y300"),
                        title = playlist.name,
                        onClick = { onPlaylistClick(playlist) }
                    ) {
                        val blurb = playlist.blurb()
                        if (uiState.selectedSort == PlaylistCategorySort.FEATURED && blurb.isNotEmpty()) {
                            Text(
                                text = blurb,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                fontSize = 12.sp,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        } else if (playlist.playCount > 0L) {
                            PlayCount(playlist.playCount)
                        }
                    }
                }
                list.loadMoreError?.let { message ->
                    fullSpanItem("load_more_error") { LoadMoreError(message, onLoadMore) }
                }
                if (list.isLoadingMore) fullSpanItem("loading_more") { LoadingMoreIndicator() }
            }
        }
    }
}

private fun LazyGridScope.fullSpanItem(key: String, content: @Composable () -> Unit) {
    item(key = key, span = { GridItemSpan(maxLineSpan) }) { content() }
}

@Composable
private fun StateBox(content: @Composable () -> Unit) {
    Box(modifier = Modifier.fillMaxWidth().height(240.dp), contentAlignment = Alignment.Center) { content() }
}

private fun UnifiedPlaylist.blurb(): String = description?.trim().orEmpty()
