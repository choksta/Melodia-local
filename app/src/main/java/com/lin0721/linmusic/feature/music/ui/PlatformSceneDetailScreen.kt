package com.lin0721.linmusic.feature.music.ui

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.lin0721.linmusic.LocalBottomOverlayInset
import com.lin0721.linmusic.core.format.formatDuration
import com.lin0721.linmusic.core.i18n.S
import com.lin0721.linmusic.core.platform.PlatformMessages
import com.lin0721.linmusic.core.platform.repository.UnifiedScene
import com.lin0721.linmusic.core.platform.toDisplayTrack
import com.lin0721.linmusic.core.player.PlaybackController
import com.lin0721.linmusic.core.ui.components.EmptyState
import com.lin0721.linmusic.core.ui.components.ErrorState
import com.lin0721.linmusic.core.ui.components.LoadMoreError
import com.lin0721.linmusic.core.ui.components.ShortSplitBackdrop
import com.lin0721.linmusic.core.ui.components.ShortSplitDetailScaffold
import com.lin0721.linmusic.core.ui.components.ShortSplitPaneActions
import com.lin0721.linmusic.core.ui.components.ShortSplitPaneTitle
import com.lin0721.linmusic.core.ui.components.ShortSplitTabsTop
import com.lin0721.linmusic.core.ui.components.SongRow
import com.lin0721.linmusic.core.ui.components.SongRowData
import com.lin0721.linmusic.core.ui.components.UnderlineTabRow
import com.lin0721.linmusic.core.ui.icons.MelodiaIcons
import com.lin0721.linmusic.core.ui.theme.LocalMelodiaShortHeight
import com.lin0721.linmusic.core.ui.theme.MelodiaSpacing
import com.lin0721.linmusic.feature.home.ui.LoadingIndicator
import com.lin0721.linmusic.feature.home.ui.platform.PlatformHomeDensity
import com.lin0721.linmusic.feature.home.ui.platform.PlatformMiniChipRow
import com.lin0721.linmusic.feature.home.ui.platform.rememberPlatformHomeDensity
import org.koin.androidx.compose.koinViewModel
import org.koin.compose.koinInject
import org.koin.core.parameter.parametersOf

private const val SCENE_LOAD_MORE_THRESHOLD = 6

// 酷狗场景详情：按场景标签分页签听歌
@Composable
fun PlatformSceneDetailScreen(
    scene: UnifiedScene,
    viewModel: PlatformSceneDetailViewModel = koinViewModel(
        key = "scene_${scene.platform.name}_${scene.id}",
        parameters = { parametersOf(scene) }
    ),
    controller: PlaybackController = koinInject(),
    onBack: () -> Unit
) {
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()
    val isPlaying by viewModel.isPlaying.collectAsStateWithLifecycle()
    val nowPlaying by controller.nowPlaying.collectAsStateWithLifecycle()
    val playWhenReady by controller.playWhenReady.collectAsStateWithLifecycle()

    LaunchedEffect(viewModel) { viewModel.loadIfNeeded() }

    if (LocalMelodiaShortHeight.current) {
        val count = scene.songCount.takeIf { it > 0 }
            ?.let { S.home.sceneSongCount(S.search.formatCompactCount(it.toLong())) }
        ShortSplitDetailScaffold(
            backdrop = if (scene.coverUrl.isBlank()) {
                ShortSplitBackdrop.Solid()
            } else {
                ShortSplitBackdrop.Image(url = scene.coverUrl, title = scene.displayName)
            },
            onBack = onBack,
            leftPaneContent = {
                ShortSplitPaneTitle(
                    title = scene.displayName,
                    subtitle = listOfNotNull(scene.subtitle.takeIf { it.isNotBlank() }, count).joinToString(" · "),
                    fontSize = if (scene.coverUrl.isBlank()) 40.sp else 32.sp
                )
                ShortSplitPaneActions(
                    isPlaying = isPlaying,
                    onPlay = viewModel::togglePlay,
                    onShuffle = { viewModel.playAll(shuffle = true) }
                )
            }
        ) {
            if (uiState.disabled) {
                Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    EmptyState(icon = MelodiaIcons.Library, title = PlatformMessages.searchDisabledError(scene.platform))
                }
            } else {
                Column(modifier = Modifier.fillMaxSize()) {
                    if (scene.tags.size > 1) {
                        UnderlineTabRow(
                            items = remember(scene) { scene.tags.map { it.name } },
                            selectedIndex = scene.tags.indexOfFirst { it.id == uiState.selectedTagId },
                            onSelected = { viewModel.selectTag(scene.tags[it].id) },
                            modifier = Modifier.padding(top = ShortSplitTabsTop)
                        )
                    }
                    SceneTrackList(
                        uiState = uiState,
                        isPlaying = isPlaying,
                        currentSongId = nowPlaying?.songId,
                        isSongPlaying = playWhenReady,
                        onTogglePlay = viewModel::togglePlay,
                        onShuffle = { viewModel.playAll(shuffle = true) },
                        onSelectTag = viewModel::selectTag,
                        onPlaySong = viewModel::playSong,
                        onRetry = viewModel::refresh,
                        onLoadMore = viewModel::loadMore,
                        onRetryLoadMore = viewModel::retryLoadMore,
                        showHeroAndTags = false
                    )
                }
            }
        }
        return
    }

    CategoryDetailScaffold(title = scene.displayName, coverUrl = scene.coverUrl, onBack = onBack) {
        if (uiState.disabled) {
            Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                EmptyState(icon = MelodiaIcons.Library, title = PlatformMessages.searchDisabledError(scene.platform))
            }
        } else {
            SceneTrackList(
                uiState = uiState,
                isPlaying = isPlaying,
                currentSongId = nowPlaying?.songId,
                isSongPlaying = playWhenReady,
                onTogglePlay = viewModel::togglePlay,
                onShuffle = { viewModel.playAll(shuffle = true) },
                onSelectTag = viewModel::selectTag,
                onPlaySong = viewModel::playSong,
                onRetry = viewModel::refresh,
                onLoadMore = viewModel::loadMore,
                onRetryLoadMore = viewModel::retryLoadMore
            )
        }
    }
}

@Composable
private fun SceneTrackList(
    uiState: PlatformSceneDetailUiState,
    isPlaying: Boolean,
    currentSongId: Long?,
    isSongPlaying: Boolean,
    onTogglePlay: () -> Unit,
    onShuffle: () -> Unit,
    onSelectTag: (Long) -> Unit,
    onPlaySong: (Int) -> Unit,
    onRetry: () -> Unit,
    onLoadMore: () -> Unit,
    onRetryLoadMore: () -> Unit,
    showHeroAndTags: Boolean = true
) {
    val scene = uiState.scene
    val tab = uiState.currentTab
    val tracks = remember(tab.tracks) { tab.tracks.map { it.toDisplayTrack() } }
    val listState = rememberLazyListState()
    val nearEnd by remember(listState) {
        derivedStateOf {
            val info = listState.layoutInfo
            val lastVisible = info.visibleItemsInfo.lastOrNull()?.index ?: 0
            info.totalItemsCount > 0 && lastVisible >= info.totalItemsCount - SCENE_LOAD_MORE_THRESHOLD
        }
    }
    LaunchedEffect(nearEnd, tab) {
        if (nearEnd && tab.tracks.isNotEmpty() && tab.hasMore && !tab.isLoading && !tab.isLoadingMore && tab.loadMoreError == null) {
            onLoadMore()
        }
    }

    LazyColumn(
        state = listState,
        contentPadding = PaddingValues(
            top = if (showHeroAndTags) MelodiaSpacing.sm else 0.dp,
            bottom = LocalBottomOverlayInset.current + MelodiaSpacing.md
        ),
        modifier = Modifier.fillMaxSize()
    ) {
        if (showHeroAndTags) {
            item(key = "hero") {
                val count = scene.songCount.takeIf { it > 0 }
                    ?.let { S.home.sceneSongCount(S.search.formatCompactCount(it.toLong())) }
                CategoryDetailHero(
                    hero = CategoryHero(
                        key = "scene_${scene.id}",
                        coverUrl = scene.coverUrl,
                        title = scene.displayName,
                        subtitle = listOfNotNull(scene.subtitle.takeIf { it.isNotBlank() }, count).joinToString(" · ")
                    ),
                    isPlaying = isPlaying,
                    onPlay = onTogglePlay,
                    onShuffle = onShuffle,
                    modifier = Modifier.padding(horizontal = MelodiaSpacing.md)
                )
            }
            if (scene.tags.size > 1) {
                item(key = "tags") {
                    val labels = remember(scene) { scene.tags.map { it.name } }
                    val selectedIndex = scene.tags.indexOfFirst { it.id == uiState.selectedTagId }
                    val onSelected: (Int) -> Unit = { onSelectTag(scene.tags[it].id) }
                    val tabModifier = Modifier.padding(top = 12.dp, bottom = MelodiaSpacing.xs)
                    if (rememberPlatformHomeDensity() == PlatformHomeDensity.ExpandedLandscape) {
                        PlatformMiniChipRow(
                            items = labels,
                            selectedIndex = selectedIndex,
                            onSelected = onSelected,
                            modifier = tabModifier,
                            contentPadding = PaddingValues(horizontal = MelodiaSpacing.md)
                        )
                    } else {
                        UnderlineTabRow(items = labels, selectedIndex = selectedIndex, onSelected = onSelected, modifier = tabModifier)
                    }
                }
            }
        }
        val error = tab.error
        when {
            tracks.isNotEmpty() -> {
                itemsIndexed(tracks, key = { _, track -> "${uiState.selectedTagId}_${track.id}" }) { index, track ->
                    SongRow(
                        data = SongRowData(
                            id = track.id,
                            title = track.name,
                            artist = track.ar.joinToString(" / ") { it.name },
                            coverUrl = track.al.picUrl,
                            isVip = track.fee == 1,
                            durationText = track.dt.takeIf { it > 0L }?.let(::formatDuration),
                            checkAvailability = false
                        ),
                        isActive = track.id == currentSongId,
                        isPlaying = isSongPlaying,
                        onClick = { onPlaySong(index) }
                    )
                }
                tab.loadMoreError?.let { message ->
                    item(key = "load_more_error") { LoadMoreError(message, onRetryLoadMore) }
                }
                if (tab.isLoadingMore) item(key = "loading_more") { LoadingMoreIndicator() }
            }
            error != null -> item(key = "error") { ErrorState(message = error, onRetry = onRetry) }
            tab.isLoading || tab.hasMore -> item(key = "loading") { LoadingIndicator() }
            else -> item(key = "empty") { EmptyState(icon = MelodiaIcons.Library, title = S.home.emptyContent) }
        }
    }
}
