package com.lin0721.linmusic.desktop.ui.home.platform

import androidx.compose.animation.AnimatedContent
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.grid.LazyGridState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.Saver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.unit.dp
import com.lin0721.linmusic.core.platform.PlatformCapabilities
import com.lin0721.linmusic.core.platform.PlatformSpecialIds
import com.lin0721.linmusic.core.platform.repository.UnifiedPlaylistTag
import com.lin0721.linmusic.core.platform.repository.UnifiedScene
import com.lin0721.linmusic.core.player.PersonalFmMode
import com.lin0721.linmusic.core.source.MusicPlatform
import com.lin0721.linmusic.desktop.ui.components.LocalUiMotion
import com.lin0721.linmusic.desktop.ui.home.HomeTabError
import com.lin0721.linmusic.desktop.ui.home.HomeTabLoading
import com.lin0721.linmusic.desktop.ui.home.HomeTabPills
import com.lin0721.linmusic.desktop.ui.home.rememberHomeGradientColor
import com.lin0721.linmusic.desktop.ui.playlist.DAILY_RECOMMEND_NAME
import com.lin0721.linmusic.desktop.ui.shell.LocalDesktopNavigator
import com.lin0721.linmusic.desktop.ui.shell.SongActionSources
import com.lin0721.linmusic.desktop.ui.theme.DesktopColors
import com.lin0721.linmusic.feature.home.domain.HomeCardKind
import com.lin0721.linmusic.feature.home.domain.HomeCardTarget
import com.lin0721.linmusic.feature.home.domain.HomeSection
import com.lin0721.linmusic.feature.home.domain.HomeSectionCard
import com.lin0721.linmusic.feature.home.ui.HomeUiState
import com.lin0721.linmusic.feature.home.ui.HomeViewModel
import com.lin0721.linmusic.feature.home.ui.PlatformPersonalFmViewModel
import com.lin0721.linmusic.feature.music.ui.PlatformArtistLibraryUiState
import com.lin0721.linmusic.feature.music.ui.PlatformArtistLibraryViewModel
import com.lin0721.linmusic.feature.music.ui.PlatformFollowNewStatus
import com.lin0721.linmusic.feature.music.ui.PlatformFollowNewUiState
import com.lin0721.linmusic.feature.music.ui.PlatformFollowNewViewModel
import com.lin0721.linmusic.feature.music.ui.PlatformHomePage
import com.lin0721.linmusic.feature.music.ui.PlatformMusicUiState
import com.lin0721.linmusic.feature.music.ui.PlatformMusicViewModel
import com.lin0721.linmusic.feature.music.ui.PlatformNewReleaseViewModel
import com.lin0721.linmusic.feature.music.ui.PlatformRadioStatus
import com.lin0721.linmusic.feature.music.ui.PlatformRadioUiState
import com.lin0721.linmusic.feature.music.ui.PlatformRadioViewModel
import com.lin0721.linmusic.feature.music.ui.PlatformRankViewModel
import com.lin0721.linmusic.feature.music.ui.PlatformSceneUiState
import com.lin0721.linmusic.feature.music.ui.PlatformSceneViewModel
import com.lin0721.linmusic.feature.music.ui.PlatformStyleRecommendViewModel
import com.lin0721.linmusic.feature.player.ui.PlayerViewModel
import com.lin0721.linmusic.feature.playlist.ui.PlaylistImportState

private val PlatformGradientHeight = 300.dp

// 首项已滚出，页顶渐变整个移到屏外
private const val SCROLLED_AWAY = 10000f

private val CategoryGridStatesSaver = Saver<MutableMap<Int, LazyGridState>, List<Int>>(
    save = { states ->
        states.flatMap { (id, state) -> listOf(id, state.firstVisibleItemIndex, state.firstVisibleItemScrollOffset) }
    },
    restore = { saved ->
        saved.chunked(3).associateTo(mutableMapOf()) { (id, index, offset) -> id to LazyGridState(index, offset) }
    }
)

@Composable
fun PlatformHomeContent(
    platform: MusicPlatform,
    homeViewModel: HomeViewModel,
    platformMusicViewModel: PlatformMusicViewModel,
    platformFollowNewViewModel: PlatformFollowNewViewModel?,
    rankViewModel: PlatformRankViewModel,
    newReleaseViewModel: PlatformNewReleaseViewModel,
    styleRecommendViewModel: PlatformStyleRecommendViewModel,
    personalFmViewModel: PlatformPersonalFmViewModel,
    radioViewModel: PlatformRadioViewModel? = null,
    sceneViewModel: PlatformSceneViewModel? = null,
    artistLibraryViewModel: PlatformArtistLibraryViewModel? = null,
    playerViewModel: PlayerViewModel? = null,
    songActions: SongActionSources? = null,
    selectedTab: Int,
    onTabSelected: (Int) -> Unit,
    onPlaylistClick: (id: Long, title: String) -> Unit,
    onPlatformCategoryClick: (MusicPlatform, UnifiedPlaylistTag) -> Unit,
    onOpenScene: (UnifiedScene) -> Unit = {},
    modifier: Modifier = Modifier
) {
    val navigator = LocalDesktopNavigator.current
    val capabilities = PlatformCapabilities.of(platform)
    val pageIndex = if (selectedTab in PlatformHomePage.entries.indices) selectedTab else 0
    val currentPage = PlatformHomePage.entries[pageIndex]

    val homeUiState by homeViewModel.uiState.collectAsState()
    val sections by homeViewModel.sections.collectAsState()
    val platformAccounts by homeViewModel.platformAccounts.collectAsState()
    val isLoggedIn = platformAccounts[platform] != null

    val rankState by rankViewModel.uiState.collectAsState()
    val newReleaseState by newReleaseViewModel.uiState.collectAsState()
    val newReleaseAlbumStatus by newReleaseViewModel.status.collectAsState()
    val styleState by styleRecommendViewModel.uiState.collectAsState()
    val categoryState by platformMusicViewModel.uiState.collectAsState()
    val fmState by personalFmViewModel.uiState.collectAsState()
    val sceneState = sceneViewModel?.uiState?.collectAsState()?.value ?: PlatformSceneUiState.Empty
    val radioState = radioViewModel?.uiState?.collectAsState()?.value ?: PlatformRadioUiState.Empty
    val radioStatus = radioViewModel?.status?.collectAsState()?.value ?: PlatformRadioStatus()
    val artistState = artistLibraryViewModel?.uiState?.collectAsState()?.value ?: PlatformArtistLibraryUiState.Empty

    val followNewState = platformFollowNewViewModel?.uiState?.collectAsState()?.value ?: PlatformFollowNewUiState.Loading
    val followNewStatus = platformFollowNewViewModel?.status?.collectAsState()?.value ?: PlatformFollowNewStatus()
    val followNewImportState = platformFollowNewViewModel?.importState?.collectAsState()?.value ?: PlaylistImportState()

    val recommendListState = rememberSaveable(platform, saver = LazyListState.Saver) { LazyListState() }
    val rankListState = rememberSaveable(platform, saver = LazyListState.Saver) { LazyListState() }
    val newListState = rememberSaveable(platform, saver = LazyListState.Saver) { LazyListState() }
    val categoryGridStates = rememberSaveable(platform, saver = CategoryGridStatesSaver) { mutableMapOf<Int, LazyGridState>() }
    val selectedCategoryId = (categoryState as? PlatformMusicUiState.Success)?.selectedCategoryId ?: 0
    val gridStateOf = { categoryId: Int -> categoryGridStates.getOrPut(categoryId) { LazyGridState() } }
    val categoryGridState = gridStateOf(selectedCategoryId)
    val radioGridState = rememberSaveable(platform, saver = LazyGridState.Saver) { LazyGridState() }
    val artistGridState = rememberSaveable(platform, saver = LazyGridState.Saver) { LazyGridState() }
    val followNewGridState = rememberSaveable(platform, saver = LazyGridState.Saver) { LazyGridState() }
    var newSubTab by rememberSaveable(platform) { mutableIntStateOf(0) }
    var categorySubTab by rememberSaveable(platform) { mutableIntStateOf(CATEGORY_TAB_PLAYLIST) }

    LaunchedEffect(rankViewModel) { rankViewModel.toastEvent.collect(navigator.showMessage) }
    LaunchedEffect(newReleaseViewModel) { newReleaseViewModel.toastEvent.collect(navigator.showMessage) }
    LaunchedEffect(personalFmViewModel) { personalFmViewModel.toastEvent.collect(navigator.showMessage) }
    LaunchedEffect(radioViewModel) { radioViewModel?.toastEvent?.collect(navigator.showMessage) }
    LaunchedEffect(platformFollowNewViewModel) {
        platformFollowNewViewModel?.toastEvent?.collect(navigator.showMessage)
    }

    LaunchedEffect(platform, currentPage, newSubTab) {
        when (currentPage) {
            PlatformHomePage.RECOMMEND -> {
                personalFmViewModel.loadIfNeeded()
                if (platform == MusicPlatform.KUGOU) styleRecommendViewModel.loadIfNeeded()
            }
            PlatformHomePage.RANK -> rankViewModel.loadIfNeeded()
            PlatformHomePage.NEW -> {
                if (platform == MusicPlatform.KUGOU && newSubTab == 1 && capabilities.supportsFollowNewWorks) {
                    platformFollowNewViewModel?.loadIfNeeded()
                } else {
                    newReleaseViewModel.loadIfNeeded()
                }
            }
            PlatformHomePage.CATEGORY -> platformMusicViewModel.loadIfNeeded()
        }
    }

    val scrollOffset by remember(currentPage, newSubTab, categorySubTab, platform, categoryGridState, followNewGridState) {
        derivedStateOf {
            fun LazyListState.offset() = if (firstVisibleItemIndex == 0) firstVisibleItemScrollOffset.toFloat() else SCROLLED_AWAY
            fun LazyGridState.offset() = if (firstVisibleItemIndex == 0) firstVisibleItemScrollOffset.toFloat() else SCROLLED_AWAY
            when (currentPage) {
                PlatformHomePage.RECOMMEND -> recommendListState.offset()
                PlatformHomePage.RANK -> rankListState.offset()
                PlatformHomePage.NEW ->
                    if (platform == MusicPlatform.KUGOU && newSubTab == 1) followNewGridState.offset() else newListState.offset()
                PlatformHomePage.CATEGORY -> when (categorySubTab) {
                    CATEGORY_TAB_ARTIST -> artistGridState.offset()
                    CATEGORY_TAB_RADIO -> radioGridState.offset()
                    else -> categoryGridState.offset()
                }
            }
        }
    }

    val songDetailState = playerViewModel?.songDetailState?.collectAsState()?.value
    val isFmLiked = songDetailState?.isLiked == true

    val songMenuActions = songActions?.let {
        rememberPlatformSongMenuActions(it, homeViewModel::addUnifiedTrackToPlayNext)
    }

    val heroCoverUrl = remember(homeUiState, platform) {
        (homeUiState as? HomeUiState.Success)?.data?.platformState(platform)?.let { feed ->
            (feed.dailySongs.map { it.track.coverUrl } + feed.playlists.map { it.coverUrl }).firstOrNull { it.isNotBlank() }
        }.orEmpty()
    }
    val gradientColor by rememberHomeGradientColor(slot = "desktop_home_hero_${platform.name}", coverUrl = heroCoverUrl)

    CompositionLocalProvider(LocalPlatformSongMenuActions provides songMenuActions) {
        Column(modifier.fillMaxSize()) {
            HomeTabPills(
                selectedTab = pageIndex,
                onSelect = onTabSelected,
                newWorksSelected = false,
                onNewWorksSelect = {},
                modifier = Modifier.fillMaxWidth().background(gradientColor),
                browsePlatform = platform
            )
            Box(Modifier.weight(1f).clipToBounds()) {
                Box(
                    Modifier
                        .fillMaxWidth()
                        .height(PlatformGradientHeight)
                        .graphicsLayer { translationY = -scrollOffset }
                        .background(Brush.verticalGradient(listOf(gradientColor, DesktopColors.PageFill)))
                )
                val motion = LocalUiMotion.current
                AnimatedContent(
                    targetState = currentPage,
                    transitionSpec = { motion.crossfade() },
                    label = "platform_home_page"
                ) { page ->
                    when (page) {
                        PlatformHomePage.RECOMMEND -> {
                            when (val state = homeUiState) {
                                HomeUiState.Loading -> HomeTabLoading()
                                is HomeUiState.Error -> HomeTabError(state.message, homeViewModel::refreshHomeData)
                                is HomeUiState.Success -> {
                                    val platformState = state.data.platformState(platform)
                                    val recentCards = remember(sections) {
                                        sections.filterIsInstance<HomeSection.Quick>().firstOrNull()?.items.orEmpty()
                                    }
                                    val recommendCards = remember(platformState?.playlists) {
                                        platformState?.playlists.orEmpty().map { pl ->
                                            HomeSectionCard(
                                                platform = pl.id.platform,
                                                kind = HomeCardKind.PLAYLIST,
                                                entityId = pl.id.canonical,
                                                title = pl.name,
                                                caption = if (pl.playCount > 0L) {
                                                    formatCompactPlayCount(pl.playCount)
                                                } else {
                                                    pl.creator?.nickname.orEmpty()
                                                },
                                                coverUrl = pl.coverUrl
                                            )
                                        }
                                    }
                                    PlatformRecommendPage(
                                        state = PlatformRecommendState(
                                            platform = platform,
                                            isLoggedIn = isLoggedIn,
                                            dailySongs = platformState?.dailySongs.orEmpty(),
                                            recommendCards = recommendCards,
                                            recentCards = recentCards,
                                            styleState = styleState,
                                            fmState = fmState,
                                            isFmLiked = isFmLiked,
                                            positionFlow = homeViewModel.playerManager.currentPosition,
                                            durationFlow = homeViewModel.playerManager.duration,
                                            hasMorePlaylists = state.data.hasMore,
                                            isLoadingMorePlaylists = state.data.isLoadingMore,
                                            loadMoreError = state.data.loadMoreError
                                        ),
                                        listState = recommendListState,
                                        onOpenDaily = {
                                            val dailyId = PlatformSpecialIds.dailyRecommendId(platform)
                                            if (dailyId != null) {
                                                navigator.openPlaylistEntity(dailyId, DAILY_RECOMMEND_NAME, false)
                                            }
                                        },
                                        onPlayDaily = { idx -> homeViewModel.playDailySong(idx) },
                                        onSelectStyleTag = styleRecommendViewModel::select,
                                        onRetryStyle = styleRecommendViewModel::retry,
                                        onPlayStyleSong = styleRecommendViewModel::play,
                                        onPlayOrToggleFm = personalFmViewModel::playOrToggle,
                                        onDislikeFm = personalFmViewModel::dislike,
                                        onToggleLikeFm = { playerViewModel?.toggleLike() },
                                        onNextFm = personalFmViewModel::next,
                                        onSkipFmTo = personalFmViewModel::skipTo,
                                        onSelectFmMode = { mode: PersonalFmMode -> personalFmViewModel.selectMode(mode) },
                                        onLoginClick = { navigator.openPlatformLogin(platform) },
                                        onRetryHome = homeViewModel::refreshHomeData,
                                        onCardClick = { card ->
                                            val target = homeViewModel.openTargetOf(card)
                                            when (target) {
                                                is HomeCardTarget.PlaylistEntity -> {
                                                    val num = target.entityId.toLongOrNull()
                                                    if (num != null && !target.isAlbum) onPlaylistClick(num, target.title)
                                                    else navigator.openPlaylistEntity(target.entityId, target.title, target.isAlbum)
                                                }
                                                HomeCardTarget.Cloud -> navigator.openCloud()
                                                else -> homeViewModel.playCard(card, listOf(card), card.title)
                                            }
                                        },
                                        onCardPlay = { card, all, title -> homeViewModel.playCard(card, all, title) },
                                        onLoadMorePlaylists = homeViewModel::loadMoreShelves
                                    )
                                }
                            }
                        }

                        PlatformHomePage.RANK -> PlatformRankPage(
                            platform = platform,
                            uiState = rankState,
                            listState = rankListState,
                            onRetry = rankViewModel::load,
                            onSelectGroup = rankViewModel::selectGroup,
                            onSelectFeatured = rankViewModel::selectFeatured,
                            onRetryFeatured = rankViewModel::retryFeatured,
                            onOpenRank = { rank ->
                                navigator.openPlaylistEntity(rankViewModel.entityIdOf(rank), rank.name, false)
                            },
                            onPlayRank = rankViewModel::playRank
                        )

                        PlatformHomePage.NEW -> PlatformNewReleasePage(
                            platform = platform,
                            uiState = newReleaseState,
                            albumStatus = newReleaseAlbumStatus,
                            listState = newListState,
                            selectedSubTab = newSubTab,
                            onSelectSubTab = { newSubTab = it },
                            onRetry = newReleaseViewModel::load,
                            onRetrySongs = newReleaseViewModel::retrySongs,
                            onRetryAlbums = newReleaseViewModel::retryAlbums,
                            onSelectSongRegion = newReleaseViewModel::selectSongRegion,
                            onSelectAlbumRegion = newReleaseViewModel::selectAlbumRegion,
                            onPlaySong = newReleaseViewModel::playSong,
                            onOpenAlbum = { album ->
                                album.id?.let { navigator.openPlaylistEntity(it.canonical, album.name, true) }
                            },
                            onTogglePlayAlbum = newReleaseViewModel::togglePlayAlbum,
                            followNewState = followNewState,
                            followNewStatus = followNewStatus,
                            followNewImportState = followNewImportState,
                            followNewGridState = followNewGridState,
                            onFollowNewRetry = { platformFollowNewViewModel?.load() },
                            onFollowNewLoadMore = { platformFollowNewViewModel?.loadMore() },
                            onFollowNewAlbumClick = { album ->
                                navigator.openPlaylistEntity(album.id.canonical, album.name, true)
                            },
                            onFollowNewTogglePlay = { platformFollowNewViewModel?.togglePlayAlbum(it) },
                            onFollowNewAddToPlayNext = { platformFollowNewViewModel?.addToPlayNext(it) },
                            onFollowNewPrepareImportTargets = { cb -> platformFollowNewViewModel?.prepareImportTargets(cb) },
                            onFollowNewAddToPlaylist = { album, pid -> platformFollowNewViewModel?.addToPlaylist(album, pid) },
                            onFollowNewCreatePlaylistAndAdd = { album, name, isPrivate ->
                                platformFollowNewViewModel?.createPlaylistAndAdd(album, name, isPrivate)
                            }
                        )

                        PlatformHomePage.CATEGORY -> PlatformCategoryTab(
                            platform = platform,
                            uiState = categoryState,
                            sceneState = sceneState,
                            radioState = radioState,
                            radioStatus = radioStatus,
                            artistState = artistState,
                            selectedTab = categorySubTab,
                            gridStateOf = gridStateOf,
                            radioGridState = radioGridState,
                            artistGridState = artistGridState,
                            remainingSceneTags = { children -> sceneViewModel?.remainingTags(children) ?: children },
                            onSelectTab = { categorySubTab = it },
                            onSelectCategory = platformMusicViewModel::selectCategory,
                            onLoadCovers = platformMusicViewModel::loadCovers,
                            onCategoryClick = { onPlatformCategoryClick(platform, it) },
                            onRetryCategories = platformMusicViewModel::loadCategories,
                            onOpenScene = onOpenScene,
                            onLoadScenesIfNeeded = { sceneViewModel?.loadIfNeeded() },
                            onLoadRadioIfNeeded = { radioViewModel?.loadIfNeeded() },
                            onSelectRadioGroup = {
                                radioGridState.requestScrollToItem(0)
                                radioViewModel?.selectGroup(it)
                            },
                            onToggleRadioPlay = { radioViewModel?.togglePlay(it) },
                            onRetryRadio = { radioViewModel?.load() },
                            onLoadArtistsIfNeeded = { artistLibraryViewModel?.loadIfNeeded() },
                            onUpdateArtistQuery = {
                                artistGridState.requestScrollToItem(0)
                                artistLibraryViewModel?.updateQuery(it)
                            },
                            onLoadMoreArtists = { artistLibraryViewModel?.loadMore() },
                            onRetryLoadMoreArtists = { artistLibraryViewModel?.retryLoadMore() },
                            onRetryArtists = { artistLibraryViewModel?.refresh() },
                            onArtistClick = { artist ->
                                artist.id?.let { navigator.openArtistEntity(it.canonical, artist.name) }
                            }
                        )
                    }
                }
            }
        }
    }
}
