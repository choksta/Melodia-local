package com.lin0721.linmusic.feature.home.ui.platform

import androidx.compose.animation.AnimatedContent
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.lin0721.linmusic.core.platform.PlatformCapabilities
import com.lin0721.linmusic.core.platform.PlatformSpecialIds
import com.lin0721.linmusic.core.platform.repository.UnifiedPlaylistTag
import com.lin0721.linmusic.core.platform.repository.UnifiedScene
import com.lin0721.linmusic.core.source.MusicPlatform
import com.lin0721.linmusic.core.ui.components.ToastManager
import com.lin0721.linmusic.core.ui.theme.LocalUiMotion
import com.lin0721.linmusic.feature.home.domain.HomeCardTarget
import com.lin0721.linmusic.feature.home.domain.HomeSection
import com.lin0721.linmusic.feature.home.ui.HomeUiState
import com.lin0721.linmusic.feature.home.ui.HomeViewModel
import com.lin0721.linmusic.feature.home.ui.PlatformPersonalFmViewModel
import com.lin0721.linmusic.feature.music.ui.KUGOU_SCENE_CATEGORY_NAME
import com.lin0721.linmusic.feature.music.ui.PlatformArtistLibraryUiState
import com.lin0721.linmusic.feature.music.ui.PlatformArtistLibraryViewModel
import com.lin0721.linmusic.feature.music.ui.PlatformFollowNewStatus
import com.lin0721.linmusic.feature.music.ui.PlatformFollowNewUiState
import com.lin0721.linmusic.feature.music.ui.PlatformFollowNewViewModel
import com.lin0721.linmusic.feature.music.ui.PlatformHomePage
import com.lin0721.linmusic.feature.music.ui.PlatformMusicUiState
import com.lin0721.linmusic.feature.music.ui.PlatformMusicViewModel
import com.lin0721.linmusic.feature.music.ui.PlatformNewReleaseViewModel
import com.lin0721.linmusic.feature.music.ui.PlatformRadioViewModel
import com.lin0721.linmusic.feature.music.ui.PlatformRankViewModel
import com.lin0721.linmusic.feature.music.ui.PlatformSceneUiState
import com.lin0721.linmusic.feature.music.ui.PlatformSceneViewModel
import com.lin0721.linmusic.feature.music.ui.PlatformStyleRecommendUiState
import com.lin0721.linmusic.feature.music.ui.PlatformStyleRecommendViewModel
import com.lin0721.linmusic.feature.playlist.ui.PlaylistImportState
import org.koin.androidx.compose.koinViewModel
import org.koin.core.qualifier.named

// 酷狗与 QQ 首页内容区容器：管理四个页面的懒加载、滚动位置与私人 FM ViewModel
@Composable
internal fun PlatformHomeContent(
    browsePlatform: MusicPlatform,
    selectedTab: Int,
    showNewWorksFeed: Boolean,
    onShowNewWorksFeedChanged: (Boolean) -> Unit,
    viewModel: HomeViewModel,
    uiState: HomeUiState,
    sections: List<HomeSection>,
    isRefreshing: Boolean,
    isLoggedIn: Boolean,
    isMiniPlayerLiked: Boolean,
    onMiniPlayerLikeClick: () -> Unit,
    onPlaylistEntityClick: (String, Boolean) -> Unit,
    onArtistEntityClick: (String) -> Unit,
    onOpenScene: (UnifiedScene) -> Unit,
    onDailyRecommendClick: () -> Unit,
    onCloudClick: () -> Unit,
    onOpenPlatformLogin: (MusicPlatform) -> Unit,
    onPlatformCategoryClick: (MusicPlatform, UnifiedPlaylistTag) -> Unit,
    modifier: Modifier = Modifier
) {
    val capabilities = PlatformCapabilities.of(browsePlatform)
    val platformMusicViewModel: PlatformMusicViewModel = koinViewModel(
        key = "home_music_${browsePlatform.name}",
        qualifier = named(browsePlatform.name)
    )
    val platformFollowNewViewModel: PlatformFollowNewViewModel? = if (capabilities.supportsFollowNewWorks) {
        koinViewModel(key = "home_follow_new_${browsePlatform.name}", qualifier = named(browsePlatform.name))
    } else {
        null
    }
    val platformRankViewModel: PlatformRankViewModel = koinViewModel(
        key = "home_rank_${browsePlatform.name}",
        qualifier = named(browsePlatform.name)
    )
    val platformNewReleaseViewModel: PlatformNewReleaseViewModel = koinViewModel(
        key = "home_new_${browsePlatform.name}",
        qualifier = named(browsePlatform.name)
    )
    val platformStyleViewModel: PlatformStyleRecommendViewModel? = if (browsePlatform == MusicPlatform.KUGOU) {
        koinViewModel(key = "home_style_${browsePlatform.name}", qualifier = named(browsePlatform.name))
    } else {
        null
    }
    val platformFmViewModel: PlatformPersonalFmViewModel = koinViewModel(
        key = "home_fm_${browsePlatform.name}",
        qualifier = named(browsePlatform.name)
    )
    val platformRadioViewModel: PlatformRadioViewModel = koinViewModel(
        key = "home_radio_${browsePlatform.name}",
        qualifier = named(browsePlatform.name)
    )
    val platformSceneViewModel: PlatformSceneViewModel? = if (browsePlatform == MusicPlatform.KUGOU) {
        koinViewModel(key = "home_scene_${browsePlatform.name}", qualifier = named(browsePlatform.name))
    } else {
        null
    }
    val platformArtistLibraryViewModel: PlatformArtistLibraryViewModel? = if (browsePlatform == MusicPlatform.QQ) {
        koinViewModel(key = "home_artist_lib_${browsePlatform.name}", qualifier = named(browsePlatform.name))
    } else {
        null
    }

    val platformMusicUiState by platformMusicViewModel.uiState.collectAsStateWithLifecycle()
    val platformFollowNewUiState = platformFollowNewViewModel?.uiState?.collectAsStateWithLifecycle()?.value
        ?: PlatformFollowNewUiState.Loading
    val platformFollowNewStatus = platformFollowNewViewModel?.status?.collectAsStateWithLifecycle()?.value
        ?: PlatformFollowNewStatus()
    val platformFollowNewImportState = platformFollowNewViewModel?.importState?.collectAsStateWithLifecycle()?.value
        ?: PlaylistImportState()
    val platformRankUiState by platformRankViewModel.uiState.collectAsStateWithLifecycle()
    val platformRankRefreshing by platformRankViewModel.isRefreshing.collectAsStateWithLifecycle()
    val platformNewReleaseUiState by platformNewReleaseViewModel.uiState.collectAsStateWithLifecycle()
    val platformNewReleaseRefreshing by platformNewReleaseViewModel.isRefreshing.collectAsStateWithLifecycle()
    val platformNewReleaseAlbumStatus = platformNewReleaseViewModel.status.collectAsStateWithLifecycle().value
    val platformStyleUiState = platformStyleViewModel?.uiState?.collectAsStateWithLifecycle()?.value
        ?: PlatformStyleRecommendUiState.Loading
    val platformFmUiState by platformFmViewModel.uiState.collectAsStateWithLifecycle()
    val platformRadioUiState by platformRadioViewModel.uiState.collectAsStateWithLifecycle()
    val platformRadioStatus by platformRadioViewModel.status.collectAsStateWithLifecycle()
    val platformSceneUiState = platformSceneViewModel?.uiState?.collectAsStateWithLifecycle()?.value
        ?: PlatformSceneUiState.Loading
    val platformArtistLibraryUiState = platformArtistLibraryViewModel?.uiState?.collectAsStateWithLifecycle()?.value
        ?: PlatformArtistLibraryUiState.Loading

    var kugouRadioSelected by rememberSaveable(browsePlatform.name) { mutableStateOf(false) }
    var qqCategoryTab by rememberSaveable(browsePlatform.name) { mutableIntStateOf(QQ_CAT_TAB_PLAYLIST) }

    LaunchedEffect(platformFollowNewViewModel) {
        platformFollowNewViewModel?.toastEvent?.collect { ToastManager.showToast(it) }
    }
    LaunchedEffect(platformRankViewModel) {
        platformRankViewModel.toastEvent.collect { ToastManager.showToast(it) }
    }
    LaunchedEffect(platformNewReleaseViewModel) {
        platformNewReleaseViewModel.toastEvent.collect { ToastManager.showToast(it) }
    }
    LaunchedEffect(platformFmViewModel) {
        platformFmViewModel.toastEvent.collect { ToastManager.showToast(it) }
    }
    LaunchedEffect(platformRadioViewModel) {
        platformRadioViewModel.toastEvent.collect { ToastManager.showToast(it) }
    }

    val externalPage = PlatformHomePage.entries.getOrNull(selectedTab) ?: PlatformHomePage.RECOMMEND

    LaunchedEffect(browsePlatform, externalPage, platformMusicViewModel, platformRankViewModel, platformNewReleaseViewModel, platformStyleViewModel, platformFmViewModel) {
        when (externalPage) {
            PlatformHomePage.RECOMMEND -> {
                platformStyleViewModel?.loadIfNeeded()
                platformFmViewModel.loadIfNeeded()
            }
            PlatformHomePage.RANK -> platformRankViewModel.loadIfNeeded()
            PlatformHomePage.NEW -> platformNewReleaseViewModel.loadIfNeeded()
            PlatformHomePage.CATEGORY -> platformMusicViewModel.loadIfNeeded()
        }
    }

    LaunchedEffect(showNewWorksFeed, externalPage, browsePlatform, platformFollowNewViewModel) {
        if (capabilities.supportsFollowNewWorks && externalPage == PlatformHomePage.NEW && showNewWorksFeed) {
            platformFollowNewViewModel?.loadIfNeeded()
        }
    }

    LaunchedEffect(externalPage, browsePlatform, platformMusicUiState, kugouRadioSelected, qqCategoryTab, platformSceneViewModel, platformRadioViewModel, platformArtistLibraryViewModel) {
        if (externalPage != PlatformHomePage.CATEGORY) return@LaunchedEffect
        if (browsePlatform == MusicPlatform.KUGOU) {
            if (kugouRadioSelected) {
                platformRadioViewModel.loadIfNeeded()
            } else {
                val success = platformMusicUiState as? PlatformMusicUiState.Success
                val selectedName = success?.categories?.firstOrNull { it.id == success.selectedCategoryId }?.name
                if (selectedName == KUGOU_SCENE_CATEGORY_NAME) {
                    platformSceneViewModel?.loadIfNeeded()
                }
            }
        } else if (browsePlatform == MusicPlatform.QQ) {
            when (qqCategoryTab) {
                QQ_CAT_TAB_ARTIST -> platformArtistLibraryViewModel?.loadIfNeeded()
                QQ_CAT_TAB_RADIO -> platformRadioViewModel.loadIfNeeded()
            }
        }
    }

    val recommendListState = rememberLazyListState()
    val rankListState = rememberLazyListState()
    val newListState = rememberLazyListState()
    val categoryListState = rememberLazyListState()
    val radioGridState = rememberLazyGridState()
    val artistGridState = rememberLazyGridState()

    val recentItems = remember(sections) {
        sections.filterIsInstance<HomeSection.Quick>().firstOrNull()?.items.orEmpty()
    }

    val navigateTarget: (HomeCardTarget) -> Unit = { target ->
        when (target) {
            is HomeCardTarget.PlaylistEntity -> onPlaylistEntityClick(target.entityId, target.isAlbum)
            HomeCardTarget.Cloud -> onCloudClick()
            else -> Unit
        }
    }

    val onOpenDaily: () -> Unit = {
        val dailyId = PlatformSpecialIds.dailyRecommendId(browsePlatform)
        if (dailyId != null) {
            onPlaylistEntityClick(dailyId, false)
        } else {
            onDailyRecommendClick()
        }
    }

    val motion = LocalUiMotion.current
    AnimatedContent(
        targetState = externalPage,
        transitionSpec = { motion.crossfade() },
        label = "platform_home_page",
        modifier = modifier
    ) { page ->
        when (page) {
            PlatformHomePage.RECOMMEND -> {
                if (browsePlatform == MusicPlatform.KUGOU) {
                    PlatformKugouRecommendPage(
                        uiState = uiState,
                        styleState = platformStyleUiState,
                        recentItems = recentItems,
                        isRefreshing = isRefreshing,
                        fmState = platformFmUiState,
                        isFmLiked = platformFmUiState.isActive && isMiniPlayerLiked,
                        positionFlow = viewModel.playerManager.currentPosition,
                        durationFlow = viewModel.playerManager.duration,
                        listState = recommendListState,
                        onRefresh = { viewModel.refreshHomeData() },
                        onRetry = { viewModel.loadHomeData() },
                        onLoadMorePlaylists = { viewModel.loadMoreShelves() },
                        onOpenDaily = onOpenDaily,
                        onPlayDailySong = { idx -> viewModel.playDailySong(idx) },
                        onSelectStyleTag = { tagId -> platformStyleViewModel?.select(tagId) },
                        onRetryStyle = { platformStyleViewModel?.retry() },
                        onPlayStyleSong = { idx -> platformStyleViewModel?.play(idx) },
                        onPlaylistClick = { playlist -> onPlaylistEntityClick(playlist.id.canonical, false) },
                        onRecentCardClick = { card -> navigateTarget(viewModel.openTargetOf(card)) },
                        onFmPlayOrToggle = platformFmViewModel::playOrToggle,
                        onFmDislike = platformFmViewModel::dislike,
                        onFmToggleLike = onMiniPlayerLikeClick,
                        onFmNext = platformFmViewModel::next,
                        onFmSkipTo = platformFmViewModel::skipTo,
                        onFmSelectMode = platformFmViewModel::selectMode
                    )
                } else {
                    PlatformQqRecommendPage(
                        uiState = uiState,
                        recentItems = recentItems,
                        isLoggedIn = isLoggedIn,
                        isRefreshing = isRefreshing,
                        fmState = platformFmUiState,
                        listState = recommendListState,
                        onRefresh = { viewModel.refreshHomeData() },
                        onRetry = { viewModel.loadHomeData() },
                        onLoadMorePlaylists = { viewModel.loadMoreShelves() },
                        onOpenDaily = onOpenDaily,
                        onPlayDailySong = { idx -> viewModel.playDailySong(idx) },
                        onPlaylistClick = { playlist -> onPlaylistEntityClick(playlist.id.canonical, false) },
                        onRecentCardClick = { card -> navigateTarget(viewModel.openTargetOf(card)) },
                        onOpenLogin = { onOpenPlatformLogin(browsePlatform) },
                        onFmPlayOrToggle = platformFmViewModel::playOrToggle
                    )
                }
            }
            PlatformHomePage.RANK -> {
                if (browsePlatform == MusicPlatform.KUGOU) {
                    PlatformKugouRankPage(
                        uiState = platformRankUiState,
                        listState = rankListState,
                        isRefreshing = platformRankRefreshing,
                        onRefresh = { platformRankViewModel.refresh() },
                        onRetry = { platformRankViewModel.load() },
                        onSelectGroup = { key -> platformRankViewModel.selectGroup(key) },
                        onOpenRank = { rank -> onPlaylistEntityClick(platformRankViewModel.entityIdOf(rank), false) },
                        onPlayRank = { rank -> platformRankViewModel.playRank(rank, 0) }
                    )
                } else {
                    PlatformQqRankPage(
                        uiState = platformRankUiState,
                        listState = rankListState,
                        isRefreshing = platformRankRefreshing,
                        onRefresh = { platformRankViewModel.refresh() },
                        onRetry = { platformRankViewModel.load() },
                        onSelectGroup = { key -> platformRankViewModel.selectGroup(key) },
                        onSelectFeatured = { id -> platformRankViewModel.selectFeatured(id) },
                        onRetryFeatured = { platformRankViewModel.retryFeatured() },
                        onOpenRank = { rank -> onPlaylistEntityClick(platformRankViewModel.entityIdOf(rank), false) },
                        onPlayRank = { rank, idx -> platformRankViewModel.playRank(rank, idx) }
                    )
                }
            }
            PlatformHomePage.NEW -> {
                if (browsePlatform == MusicPlatform.KUGOU) {
                    PlatformKugouNewReleasePage(
                        uiState = platformNewReleaseUiState,
                        albumStatus = platformNewReleaseAlbumStatus,
                        supportsFollowNew = capabilities.supportsFollowNewWorks,
                        followNewSelected = showNewWorksFeed,
                        onFollowNewSelectedChanged = onShowNewWorksFeedChanged,
                        followNewUiState = platformFollowNewUiState,
                        followNewStatus = platformFollowNewStatus,
                        followNewImportState = platformFollowNewImportState,
                        listState = newListState,
                        isRefreshing = platformNewReleaseRefreshing,
                        onRefresh = { platformNewReleaseViewModel.refresh() },
                        onRetry = { platformNewReleaseViewModel.load() },
                        onRetrySongs = { platformNewReleaseViewModel.retrySongs() },
                        onRetryAlbums = { platformNewReleaseViewModel.retryAlbums() },
                        onPlaySong = { idx -> platformNewReleaseViewModel.playSong(idx) },
                        onAlbumClick = { album -> album.id?.let { onPlaylistEntityClick(it.canonical, true) } },
                        onTogglePlayAlbum = { album -> platformNewReleaseViewModel.togglePlayAlbum(album) },
                        onRetryFollowNew = { platformFollowNewViewModel?.load() },
                        onLoadMoreFollowNew = { platformFollowNewViewModel?.loadMore() },
                        onFollowAlbumClick = { album -> onPlaylistEntityClick(album.id.canonical, true) },
                        onFollowTogglePlay = { album -> platformFollowNewViewModel?.togglePlayAlbum(album) },
                        onFollowAddToPlayNext = { album -> platformFollowNewViewModel?.addToPlayNext(album) },
                        onFollowPrepareImportTargets = { onReady -> platformFollowNewViewModel?.prepareImportTargets(onReady) },
                        onFollowAddToPlaylist = { album, pid -> platformFollowNewViewModel?.addToPlaylist(album, pid) },
                        onFollowCreatePlaylistAndAdd = { album, name -> platformFollowNewViewModel?.createPlaylistAndAdd(album, name) }
                    )
                } else {
                    PlatformQqNewReleasePage(
                        uiState = platformNewReleaseUiState,
                        albumStatus = platformNewReleaseAlbumStatus,
                        listState = newListState,
                        isRefreshing = platformNewReleaseRefreshing,
                        onRefresh = { platformNewReleaseViewModel.refresh() },
                        onRetry = { platformNewReleaseViewModel.load() },
                        onSelectSongRegion = { region -> platformNewReleaseViewModel.selectSongRegion(region) },
                        onSelectAlbumRegion = { region -> platformNewReleaseViewModel.selectAlbumRegion(region) },
                        onRetrySongs = { platformNewReleaseViewModel.retrySongs() },
                        onRetryAlbums = { platformNewReleaseViewModel.retryAlbums() },
                        onPlaySong = { idx -> platformNewReleaseViewModel.playSong(idx) },
                        onAlbumClick = { album -> album.id?.let { onPlaylistEntityClick(it.canonical, true) } },
                        onTogglePlayAlbum = { album -> platformNewReleaseViewModel.togglePlayAlbum(album) }
                    )
                }
            }
            PlatformHomePage.CATEGORY -> PlatformCategoryPage(
                platform = browsePlatform,
                uiState = platformMusicUiState,
                sceneUiState = platformSceneUiState,
                remainingSceneTags = { children -> platformSceneViewModel?.remainingTags(children) ?: children },
                radioUiState = platformRadioUiState,
                radioStatus = platformRadioStatus,
                artistLibraryUiState = platformArtistLibraryUiState,
                kugouRadioSelected = kugouRadioSelected,
                onKugouRadioSelected = { kugouRadioSelected = it },
                qqCategoryTab = qqCategoryTab,
                onQqCategoryTabSelected = { qqCategoryTab = it },
                listState = categoryListState,
                radioGridState = radioGridState,
                artistGridState = artistGridState,
                onSelectCategory = { id ->
                    categoryListState.requestScrollToItem(0)
                    platformMusicViewModel.selectCategory(id)
                },
                onLoadCovers = { groupId -> platformMusicViewModel.loadCovers(groupId) },
                onCategoryClick = { tag -> onPlatformCategoryClick(browsePlatform, tag) },
                onOpenScene = onOpenScene,
                onRadioSelectGroup = { idx ->
                    radioGridState.requestScrollToItem(0)
                    platformRadioViewModel.selectGroup(idx)
                },
                onRadioTogglePlay = { station -> platformRadioViewModel.togglePlay(station) },
                onRadioRetry = { platformRadioViewModel.load() },
                onArtistUpdateQuery = { transform ->
                    artistGridState.requestScrollToItem(0)
                    platformArtistLibraryViewModel?.updateQuery(transform)
                },
                onArtistClick = { artist -> artist.id?.let { onArtistEntityClick(it.canonical) } },
                onArtistLoadMore = { platformArtistLibraryViewModel?.loadMore() },
                onArtistRetryLoadMore = { platformArtistLibraryViewModel?.retryLoadMore() },
                onArtistRetry = { platformArtistLibraryViewModel?.refresh() },
                onRetry = { platformMusicViewModel.loadCategories() }
            )
        }
    }
}
