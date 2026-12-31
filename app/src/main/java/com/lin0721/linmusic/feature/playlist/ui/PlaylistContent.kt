package com.lin0721.linmusic.feature.playlist.ui

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.gestures.scrollBy
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material3.*
import com.lin0721.linmusic.LocalOpenSongComments
import com.lin0721.linmusic.core.comment.domain.SongCommentRequest
import com.lin0721.linmusic.feature.playlist.domain.AlbumWork
import com.lin0721.linmusic.feature.playlist.domain.AlbumWorkListItem
import com.lin0721.linmusic.feature.playlist.domain.buildAlbumWorkList
import com.lin0721.linmusic.feature.playlist.domain.findAlbumWorkHeaderKey
import com.lin0721.linmusic.feature.playlist.domain.findAlbumWorkItemIndex
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.onPlaced
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.lin0721.linmusic.LocalBottomOverlayInset
import com.lin0721.linmusic.core.model.Track
import com.lin0721.linmusic.core.platform.repository.RankFilter
import com.lin0721.linmusic.core.platform.repository.UnifiedRankPeriod
import com.lin0721.linmusic.core.plugin.isPluginCollectionId
import com.lin0721.linmusic.core.source.MusicPlatform
import com.lin0721.linmusic.core.ui.back.MelodiaBackHandler
import com.lin0721.linmusic.core.ui.components.PlaylistCollectItem
import com.lin0721.linmusic.core.ui.components.PlaylistCollectSheet
import com.lin0721.linmusic.core.ui.components.PlaylistCollectState
import com.lin0721.linmusic.core.ui.components.TrackSelectionOverlay
import com.lin0721.linmusic.core.ui.components.rememberSelectionBottomPadding
import com.lin0721.linmusic.core.ui.components.SelectionAction
import com.lin0721.linmusic.core.ui.components.TrackSelectionUi
import com.lin0721.linmusic.core.ui.theme.LocalUiMotion
import com.lin0721.linmusic.core.model.PlaylistDetail
import com.lin0721.linmusic.core.ui.theme.FallbackBase
import com.lin0721.linmusic.core.ui.theme.LocalMelodiaShortHeight
import com.lin0721.linmusic.core.ui.theme.MelodiaColors
import com.lin0721.linmusic.core.ui.theme.MelodiaOrientationClass
import com.lin0721.linmusic.core.ui.theme.rememberMelodiaOrientationClass
import com.lin0721.linmusic.core.ui.theme.usesMelodiaTabletSizing
import com.lin0721.linmusic.core.ui.theme.headerCoverBase
import com.lin0721.linmusic.core.ui.theme.melodiaStatusBarTopPadding
import com.lin0721.linmusic.core.ui.theme.uiEnter
import com.lin0721.linmusic.core.ui.theme.uiExit
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.launch
import kotlinx.coroutines.flow.Flow
import com.lin0721.linmusic.core.ui.components.CollectPromptEffect
import com.lin0721.linmusic.core.ui.components.CollectPromptEvent
import com.lin0721.linmusic.core.ui.components.rememberShowLikedBadge
import kotlin.math.max

// TopBar 操作区高度（不含状态栏）
private val TOP_BAR_HEIGHT = 56.dp
// 封面固定尺寸
private val COVER_MAX_SIZE = 260.dp

private enum class PlaylistLayout { PHONE, PHONE_LANDSCAPE, TABLET_PORTRAIT, TABLET_LANDSCAPE }

// ────────────────────────────────────────────────────────────────────────────
// 主内容：折叠状态计算 + 各区块装配
// ────────────────────────────────────────────────────────────────────────────
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun PlaylistContent(
    playlist: PlaylistDetail,
    totalTrackCount: Int,
    currentTrackId: String?,
    isPlaying: Boolean,
    likedSongIds: Set<Long>,
    unplayableIds: Set<Long> = emptySet(),
    externalPlatforms: Map<Long, MusicPlatform> = emptyMap(),
    showTrackIndex: Boolean = false,
    collectState: PlaylistCollectState,
    isLoggedIn: Boolean,
    recommendedSongs: List<Track>,
    onBack: () -> Unit,
    onArtistClick: (Long) -> Unit,
    onAlbumClick: (Long) -> Unit,
    onToggleLike: (Long, Boolean) -> Unit,
    onPlaySong: (Track) -> Unit,
    onPlayRecommendedSong: (Track) -> Unit,
    onAddToPlayNext: (Track) -> Unit,
    onPlayAll: () -> Unit,
    onShuffleToggle: () -> Unit,
    isShuffleActive: Boolean,
    isCurrentlyPlayingThis: Boolean,
    onLikeClick: (Long) -> Unit,
    onQuickLike: (Long) -> Unit,
    collectPromptEvents: Flow<CollectPromptEvent>,
    onSaveCollection: (Long, List<PlaylistCollectItem>) -> Unit,
    onSaveNewCollection: (String, Long) -> Unit,
    onRequireLogin: () -> Unit,
    onRefreshRecommendations: () -> Unit,
    onAddRecommendSong: (Track) -> Unit,
    isSubscribed: Boolean,
    onSubscribeClick: () -> Unit,
    onCommentsClick: () -> Unit,
    onMoreClick: () -> Unit,
    isLikedSongsPlaylistView: Boolean = false,
    onShareClick: () -> Unit = {},
    onDownloadClick: () -> Unit = {},
    onDownloadSongClick: (Track) -> Unit = {},
    onHistoryClick: () -> Unit = {},
    historyDates: List<String> = emptyList(),
    historySongsLoading: Boolean = false,
    showHistoryDatePicker: Boolean = false,
    selectedHistoryDate: String = "今天",
    onSelectedHistoryDateChange: (String) -> Unit = {},
    onLoadHistoryDetail: (String) -> Unit = {},
    onLoadDailyRecommend: () -> Unit = {},
    onReduceRecommend: (Long) -> Unit = {},
    canRemoveFromPlaylist: Boolean = false,
    onRemoveFromPlaylist: (Long) -> Unit = {},
    onAddMusicClick: () -> Unit = {},
    onEditOrderClick: () -> Unit = {},
    onEditInfoClick: () -> Unit = {},
    hasMoreTracks: Boolean = false,
    isLoadingMoreTracks: Boolean = false,
    loadMoreTracksError: String? = null,
    onLoadMoreTracks: () -> Unit = {},
    onLocateTrack: (Long) -> Unit = {},
    onCreatorClick: (Long) -> Unit = {},
    trackPlayCounts: Map<Long, Int> = emptyMap(),
    selectionUi: TrackSelectionUi = TrackSelectionUi(),
    selectionActions: List<SelectionAction> = emptyList(),
    onToggleSelectAll: (List<Long>) -> Unit = {},
    onExitSelection: () -> Unit = {},
    onNavigateToPrivateChat: (Long) -> Unit = {},
    artistEntityIds: Map<Long, String> = emptyMap(),
    albumEntityIds: Map<Long, String> = emptyMap(),
    onArtistEntityClick: ((String) -> Unit)? = null,
    onAlbumEntityClick: ((String) -> Unit)? = null,
    canSubscribe: Boolean? = null,
    canComment: Boolean? = null,
    canShare: Boolean? = null,
    isKugou: Boolean = false,
    platform: MusicPlatform = if (isKugou) MusicPlatform.KUGOU else MusicPlatform.NETEASE,
    overlayLikedHeart: Boolean = false,
    resolveSongLink: ((Track) -> String?)? = null,
    resolveCommentRequest: ((Track) -> SongCommentRequest?)? = null,
    rank: PlaylistRankState? = null,
    onSelectRankPeriod: (UnifiedRankPeriod) -> Unit = {},
    onSelectRankFilter: (RankFilter) -> Unit = {},
    onRetryRankSwitch: () -> Unit = {},
    isAlbum: Boolean = false,
    albumWorks: List<AlbumWork> = emptyList(),
    onPlayWork: (AlbumWork) -> Unit = {},
    onAddWorkToPlayNext: (AlbumWork) -> Unit = {}
) {
    val motion = LocalUiMotion.current
    val density = LocalDensity.current

    val isDailyRecommend = playlist.id == -1L || playlist.id == -2L
    // 搜索栏统一为 item 0，无需按是否每日推荐区分初始位置
    val listState = rememberLazyListState()
    val coroutineScope = rememberCoroutineScope()

    val canLoadMoreTracks = hasMoreTracks && !isLoadingMoreTracks && loadMoreTracksError == null
    LaunchedEffect(listState, canLoadMoreTracks) {
        if (!canLoadMoreTracks) return@LaunchedEffect
        snapshotFlow {
            val info = listState.layoutInfo
            val lastVisible = info.visibleItemsInfo.lastOrNull()?.index ?: -1
            lastVisible >= info.totalItemsCount - 3
        }
            .distinctUntilChanged()
            .collect { if (it) onLoadMoreTracks() }
    }

    var searchQuery by remember { mutableStateOf("") }
    var sortOption by remember { mutableStateOf(PlaylistSortOption.DEFAULT) }
    var showSortSheet by remember { mutableStateOf(false) }
    var animateSortTransition by remember { mutableStateOf(false) }
    LaunchedEffect(animateSortTransition, sortOption) {
        if (!animateSortTransition) return@LaunchedEffect
        delay(500L)
        animateSortTransition = false
    }
    val sortedTracks = remember(playlist.tracks, sortOption) { sortOption.sort(playlist.tracks) }
    val filteredTracks = remember(sortedTracks, searchQuery) {
        if (searchQuery.isBlank()) sortedTracks
        else sortedTracks.filter {
            it.name.contains(searchQuery, true) || it.ar.any { a -> a.name.contains(searchQuery, true) }
        }
    }
    var collapsedWorkKeys by remember(playlist.id) { mutableStateOf(emptySet<String>()) }
    val effectiveWorks = remember(albumWorks, searchQuery, sortOption) {
        effectiveAlbumWorks(albumWorks, searchQuery, sortOption)
    }
    val albumWorkItems = remember(filteredTracks, effectiveWorks, collapsedWorkKeys) {
        if (effectiveWorks.isEmpty()) emptyList()
        else buildAlbumWorkList(filteredTracks, effectiveWorks, collapsedWorkKeys)
    }
    val hasWorkGroups = remember(albumWorkItems) {
        albumWorkItems.any { it is AlbumWorkListItem.Header }
    }
    val showOwnedActionPills = canRemoveFromPlaylist && !isDailyRecommend
    val isPluginCollection = isPluginCollectionId(playlist.id)
    val subscribeAllowed = canSubscribe ?: (!isLikedSongsPlaylistView && !canRemoveFromPlaylist && !isPluginCollection)
    val commentAllowed = canComment ?: !isPluginCollection
    val shareAllowed = canShare ?: !isPluginCollection

    // ── 定位当前播放歌曲：目标不在已加载/未过滤出的范围内时展示悬浮按钮
    val targetTrackId = currentTrackId?.toLongOrNull()
    // 混排的外部歌曲不在 trackIds 里，插入点未加载时也不在 tracks 里
    val belongsToPlaylist = remember(playlist.trackIds, playlist.tracks, externalPlatforms, targetTrackId) {
        targetTrackId != null && (
            playlist.trackIds.any { it.id == targetTrackId } ||
                playlist.tracks.any { it.id == targetTrackId } ||
                externalPlatforms.containsKey(targetTrackId)
            )
    }
    val isShortHeight = LocalMelodiaShortHeight.current
    val windowOrientation = rememberMelodiaOrientationClass()
    val layout = when {
        isShortHeight -> PlaylistLayout.PHONE_LANDSCAPE
        !usesMelodiaTabletSizing -> PlaylistLayout.PHONE
        windowOrientation == MelodiaOrientationClass.Landscape -> PlaylistLayout.TABLET_LANDSCAPE
        else -> PlaylistLayout.TABLET_PORTRAIT
    }
    // 分栏时头部和日期行固定在列表外，只有手机横屏的专辑头部仍在列表里
    val dateRowInList = layout == PlaylistLayout.PHONE || layout == PlaylistLayout.TABLET_PORTRAIT
    val headerInList = dateRowInList || (isShortHeight && isAlbum)
    var settledLayout by remember { mutableStateOf(layout) }
    var settledHeaderInList by remember { mutableStateOf(headerInList) }
    SideEffect {
        if (settledLayout != layout) {
            // 列表按 key 找回原来的首行，新布局多出的头部会被顶到视口外，停在头部时要主动回顶
            val atHeader = listState.firstVisibleItemIndex == 0 &&
                (settledHeaderInList || listState.firstVisibleItemScrollOffset == 0)
            if (atHeader) listState.requestScrollToItem(0)
            settledLayout = layout
            settledHeaderInList = headerInList
        }
    }
    val trackListStartIndex = (if (headerInList) 1 else 0) +
        (if (showOwnedActionPills) 1 else 0) +
        (if (playlist.id == -1L && showHistoryDatePicker && dateRowInList) 1 else 0) +
        (if (playlist.id == -2L && dateRowInList) 1 else 0)

    val targetIndexInFiltered = remember(filteredTracks, albumWorkItems, hasWorkGroups, targetTrackId) {
        when {
            targetTrackId == null -> -1
            hasWorkGroups -> findAlbumWorkItemIndex(albumWorkItems, targetTrackId)
            else -> filteredTracks.indexOfFirst { it.id == targetTrackId }
        }
    }
    val rankSwitching = rank != null && (rank.isSwitching || rank.switchError != null)
    val songsHidden = historySongsLoading || rankSwitching
    val isTargetVisibleOnScreen by remember(targetIndexInFiltered, trackListStartIndex, songsHidden) {
        derivedStateOf {
            if (targetIndexInFiltered < 0 || songsHidden) return@derivedStateOf false
            val itemIndex = trackListStartIndex + targetIndexInFiltered
            listState.layoutInfo.visibleItemsInfo.any { it.index == itemIndex }
        }
    }
    val showLocateButton = belongsToPlaylist && !songsHidden && !isTargetVisibleOnScreen

    // 从封面提取的主色调，默认为深灰色
    var dominantColor by remember { mutableStateOf(FallbackBase) }

    // 获取系统状态栏高度
    val statusBarHeight = melodiaStatusBarTopPadding()
    // Overlay 总高度：状态栏 + 操作区(56dp)
    val overlayHeight = TOP_BAR_HEIGHT + statusBarHeight

    var pendingLocateTrackId by remember { mutableStateOf<Long?>(null) }
    LaunchedEffect(pendingLocateTrackId, filteredTracks, albumWorkItems, effectiveWorks, hasWorkGroups, collapsedWorkKeys) {
        val id = pendingLocateTrackId ?: return@LaunchedEffect
        val headerKey = if (effectiveWorks.isNotEmpty()) findAlbumWorkHeaderKey(effectiveWorks, id) else null
        if (headerKey != null && headerKey in collapsedWorkKeys) {
            // 先展开目标所在组，等下一轮扁平列表重建后再滚动定位
            collapsedWorkKeys = collapsedWorkKeys - headerKey
            return@LaunchedEffect
        }
        val index = if (hasWorkGroups) {
            findAlbumWorkItemIndex(albumWorkItems, id)
        } else {
            filteredTracks.indexOfFirst { it.id == id }
        }
        if (index < 0) return@LaunchedEffect
        val itemIndex = trackListStartIndex + index
        // 先粗定位让目标行进入可测量范围，再用真实测量结果二次校正，使其停在屏幕正中央
        motion.scrollToItem(listState, itemIndex)
        val info = listState.layoutInfo
        val itemInfo = info.visibleItemsInfo.find { it.index == itemIndex }
        if (itemInfo != null) {
            // 可视区域顶部：竖屏避开顶栏，平板横屏避开顶部渐隐高度，手机横屏贴顶
            val overlayHeightPx = when {
                isShortHeight -> 0f
                layout == PlaylistLayout.TABLET_LANDSCAPE -> with(density) { TabletTopFadeHeight.toPx() }
                else -> with(density) { overlayHeight.toPx() }
            }
            val visibleTop = info.viewportStartOffset + overlayHeightPx
            val visibleCenter = (visibleTop + info.viewportEndOffset) / 2f
            val itemCenter = itemInfo.offset + itemInfo.size / 2f
            val delta = itemCenter - visibleCenter
            if (kotlin.math.abs(delta) > 1f) motion.scrollBy(listState, delta)
        }
        pendingLocateTrackId = null
    }

    // 折叠进度 0f→1f（从封面完整显示到完全折叠）；header 恒为 item 0，两种歌单共用同一套计算
    // 手机榜单头部没有封面，折叠得更早
    val collapseThresholdPx = with(density) {
        (if (rank != null && layout == PlaylistLayout.PHONE) 120.dp else 300.dp).toPx()
    }
    val progress by remember(collapseThresholdPx) {
        derivedStateOf {
            if (listState.firstVisibleItemIndex == 0) {
                (listState.firstVisibleItemScrollOffset / collapseThresholdPx).coerceIn(0f, 1f)
            } else {
                1f
            }
        }
    }

    val coverSize: Dp     = COVER_MAX_SIZE

    // 播放按钮停靠位：按钮中心正好卡在顶栏下边缘
    val dockedYPx = with(density) { (overlayHeight - 28.dp).toPx() }
    // 按钮在完全未滚动时的基准 Y（由 PlaylistHeaderItem 里那个透明占位按钮上报，
    // 只在滚到顶部时才接受更新，滚动过程中不重新测量）
    // 用listState.firstVisibleItemScrollOffset 做数学换算得到实时位置
    // 已知问题：切换播放/暂停图标会让按钮跳一下，根因还没查清楚，先放着
    // 各布局头部高度不同，换布局后重新测
    var playButtonBaselineYPx by remember(layout) { mutableFloatStateOf(Float.MAX_VALUE) }

    var collectSongId by remember { mutableStateOf<Long?>(null) }
    CollectPromptEffect(collectPromptEvents) { songId ->
        collectSongId = songId
        onLikeClick(songId)
    }
    val showLikedBadge = rememberShowLikedBadge()
    // 平板展开播放面板时页面不从屏幕顶端开始，位置要相对页面算
    val pageCoordinates = remember { arrayOfNulls<LayoutCoordinates>(1) }
    val onPlayButtonPositioned: (LayoutCoordinates) -> Unit = { button ->
        val page = pageCoordinates[0]
        val scrollOffset = listState.firstVisibleItemScrollOffset
        // 在分栏布局里滚动过再转回来，头部首次出现时已不在顶部，补上滚动量当基准
        val canMeasure = scrollOffset == 0 || playButtonBaselineYPx == Float.MAX_VALUE
        if (page?.isAttached == true && listState.firstVisibleItemIndex == 0 && canMeasure) {
            playButtonBaselineYPx = page.localPositionOf(button).y + scrollOffset
        }
    }
    var activeSongMoreOptions by remember { mutableStateOf<Track?>(null) }

    val searchBarRevealState = rememberSearchBarRevealState(
        listState        = listState,
        isDailyRecommend = isDailyRecommend
    )
    val searchFullyRevealed = searchBarRevealState.isOpen

    // 搜索展开中拦截系统返回：先关搜索，不直接退出歌单页
    MelodiaBackHandler(
        enabled = searchBarRevealState.isOpen,
        onProgress = { searchBarRevealState.onBackProgress(it.progress) },
        onCancel = { searchBarRevealState.onBackCancel() },
        onBack = { searchBarRevealState.close() }
    )
    BackHandler(enabled = selectionUi.active) {
        onExitSelection()
    }

    // 页内返回键与系统返回一致：先退多选、再关搜索，最后才离开
    val onHeaderBack: () -> Unit = {
        when {
            selectionUi.active -> onExitSelection()
            searchBarRevealState.isOpen -> searchBarRevealState.close()
            else -> onBack()
        }
    }
    val scrollToTop: () -> Unit = {
        coroutineScope.launch { motion.scrollToItem(listState, 0) }
    }

    val locateCurrentTrack: () -> Unit = {
        targetTrackId?.let { id ->
            animateSortTransition = false
            if (searchQuery.isNotEmpty()) searchQuery = ""
            pendingLocateTrackId = id
            if (sortedTracks.none { it.id == id }) onLocateTrack(id)
        }
    }

    val openAlbumArtist: (Long) -> Unit = { artistId ->
        val entityId = artistEntityIds[artistId]
        if (entityId != null && onArtistEntityClick != null) onArtistEntityClick(entityId) else onArtistClick(artistId)
    }

    // 歌曲区，上下排和左右分栏共用；矮屏专辑左栏已有整张封面，行内改用序号
    val isShortAlbum = isShortHeight && isAlbum
    val trackItems: LazyListScope.() -> Unit = {
        if (hasWorkGroups) {
            playlistAlbumWorkItems(
                items              = albumWorkItems,
                totalTrackCount    = filteredTracks.size,
                collapsedKeys      = collapsedWorkKeys,
                currentTrackId     = currentTrackId,
                isPlaying          = isPlaying,
                likedSongIds       = likedSongIds,
                isLoggedIn         = isLoggedIn,
                onPlaySong         = onPlaySong,
                onToggleWork       = { headerKey ->
                    collapsedWorkKeys = if (headerKey in collapsedWorkKeys) {
                        collapsedWorkKeys - headerKey
                    } else {
                        collapsedWorkKeys + headerKey
                    }
                },
                onPlayWork         = onPlayWork,
                onAddWorkToPlayNext = onAddWorkToPlayNext,
                onLikeClick        = onLikeClick,
                onQuickLike        = onQuickLike,
                showLikedBadge     = showLikedBadge,
                onOpenCollectSheet = { collectSongId = it },
                onMoreClick        = { activeSongMoreOptions = it },
                trackPlayCounts    = trackPlayCounts,
                unplayableIds      = unplayableIds,
                selectionUi        = selectionUi,
                externalPlatforms  = externalPlatforms,
                showIndex          = showTrackIndex || isShortAlbum,
                showCover          = !isShortAlbum,
                animateItems       = pendingLocateTrackId == null,
                onSwipeToQueue     = onAddToPlayNext
            )
        } else {
            playlistTrackItems(
                tracks             = filteredTracks,
                currentTrackId     = currentTrackId,
                isPlaying          = isPlaying,
                likedSongIds       = likedSongIds,
                isLoggedIn         = isLoggedIn,
                onPlaySong         = onPlaySong,
                onLikeClick        = onLikeClick,
                onQuickLike        = onQuickLike,
                showLikedBadge     = showLikedBadge,
                onOpenCollectSheet = { collectSongId = it },
                onToggleLike       = onToggleLike,
                onMoreClick        = { activeSongMoreOptions = it },
                trackPlayCounts    = trackPlayCounts,
                unplayableIds      = unplayableIds,
                selectionUi        = selectionUi,
                externalPlatforms  = externalPlatforms,
                showIndex          = showTrackIndex || isShortAlbum,
                showCover          = !isShortAlbum,
                rank               = rank,
                animateItems       = animateSortTransition && searchQuery.isEmpty() && pendingLocateTrackId == null,
                onSwipeToQueue     = onAddToPlayNext
            )
        }
    }

    if (isShortHeight) {
        PlaylistShortSplitContent(
            playlist = playlist,
            isAlbum = isAlbum,
            isDailyRecommend = isDailyRecommend,
            totalTrackCount = totalTrackCount,
            filteredTracks = filteredTracks,
            trackItems = trackItems,
            listState = listState,
            currentTrackId = currentTrackId,
            isPlaying = isPlaying,
            showTrackIndex = showTrackIndex,
            recommendedSongs = recommendedSongs,
            dominantColor = dominantColor,
            onColorCalculated = { dominantColor = it },
            searchQuery = searchQuery,
            onSearchQueryChange = { searchQuery = it },
            searchBarRevealState = searchBarRevealState,
            sortOption = sortOption,
            onSortOptionReset = { sortOption = PlaylistSortOption.DEFAULT },
            onOpenSortSheet = { showSortSheet = true },
            onBack = onHeaderBack,
            onPlayRecommendedSong = onPlayRecommendedSong,
            onAddToPlayNext = onAddToPlayNext,
            onPlayAll = onPlayAll,
            onShuffleToggle = onShuffleToggle,
            isShuffleActive = isShuffleActive,
            isCurrentlyPlayingThis = isCurrentlyPlayingThis,
            isSubscribed = isSubscribed,
            onSubscribeClick = onSubscribeClick,
            onCommentsClick = onCommentsClick,
            onMoreClick = onMoreClick,
            isLikedSongsPlaylistView = isLikedSongsPlaylistView,
            canRemoveFromPlaylist = canRemoveFromPlaylist,
            onShareClick = onShareClick,
            onDownloadClick = onDownloadClick,
            onCreatorClick = onCreatorClick,
            artistEntityIds = artistEntityIds,
            onArtistClick = openAlbumArtist,
            historyDates = historyDates,
            historySongsLoading = historySongsLoading,
            showHistoryDatePicker = showHistoryDatePicker,
            selectedHistoryDate = selectedHistoryDate,
            onSelectedHistoryDateChange = onSelectedHistoryDateChange,
            onLoadHistoryDetail = onLoadHistoryDetail,
            onLoadDailyRecommend = onLoadDailyRecommend,
            onAddMusicClick = onAddMusicClick,
            onEditOrderClick = onEditOrderClick,
            onEditInfoClick = onEditInfoClick,
            isLoadingMoreTracks = isLoadingMoreTracks,
            loadMoreTracksError = loadMoreTracksError,
            onLoadMoreTracks = onLoadMoreTracks,
            showLocateButton = showLocateButton,
            onLocateClick = locateCurrentTrack,
            selectionUi = selectionUi,
            selectionActions = selectionActions,
            onToggleSelectAll = onToggleSelectAll,
            onExitSelection = onExitSelection,
            canSubscribe = subscribeAllowed,
            canComment = commentAllowed,
            canShare = shareAllowed,
            isKugou = isKugou,
            platform = platform,
            overlayLikedHeart = overlayLikedHeart,
            rank = rank,
            onSelectRankPeriod = onSelectRankPeriod,
            onSelectRankFilter = onSelectRankFilter,
            onRetryRankSwitch = onRetryRankSwitch,
            onRefreshRecommendations = onRefreshRecommendations,
            onAddRecommendSong = onAddRecommendSong
        )
    } else if (layout == PlaylistLayout.TABLET_LANDSCAPE) {
        PlaylistTabletLandscapeContent(
            playlist = playlist,
            isAlbum = isAlbum,
            isDailyRecommend = isDailyRecommend,
            totalTrackCount = totalTrackCount,
            filteredTracks = filteredTracks,
            trackItems = trackItems,
            listState = listState,
            currentTrackId = currentTrackId,
            isPlaying = isPlaying,
            showTrackIndex = showTrackIndex,
            recommendedSongs = recommendedSongs,
            statusBarHeight = statusBarHeight,
            overlayHeight = overlayHeight,
            dominantColor = dominantColor,
            onColorCalculated = { dominantColor = it },
            searchQuery = searchQuery,
            onSearchQueryChange = { searchQuery = it },
            searchBarRevealState = searchBarRevealState,
            sortOption = sortOption,
            onSortOptionReset = { sortOption = PlaylistSortOption.DEFAULT },
            onOpenSortSheet = { showSortSheet = true },
            onBack = onHeaderBack,
            onPlayRecommendedSong = onPlayRecommendedSong,
            onAddToPlayNext = onAddToPlayNext,
            onPlayAll = onPlayAll,
            onShuffleToggle = onShuffleToggle,
            isShuffleActive = isShuffleActive,
            isCurrentlyPlayingThis = isCurrentlyPlayingThis,
            isSubscribed = isSubscribed,
            onSubscribeClick = onSubscribeClick,
            onCommentsClick = onCommentsClick,
            onMoreClick = onMoreClick,
            isLikedSongsPlaylistView = isLikedSongsPlaylistView,
            canRemoveFromPlaylist = canRemoveFromPlaylist,
            onShareClick = onShareClick,
            onDownloadClick = onDownloadClick,
            onCreatorClick = onCreatorClick,
            artistEntityIds = artistEntityIds,
            onArtistClick = openAlbumArtist,
            historyDates = historyDates,
            historySongsLoading = historySongsLoading,
            showHistoryDatePicker = showHistoryDatePicker,
            selectedHistoryDate = selectedHistoryDate,
            onSelectedHistoryDateChange = onSelectedHistoryDateChange,
            onLoadHistoryDetail = onLoadHistoryDetail,
            onLoadDailyRecommend = onLoadDailyRecommend,
            onAddMusicClick = onAddMusicClick,
            onEditOrderClick = onEditOrderClick,
            onEditInfoClick = onEditInfoClick,
            isLoadingMoreTracks = isLoadingMoreTracks,
            loadMoreTracksError = loadMoreTracksError,
            onLoadMoreTracks = onLoadMoreTracks,
            showLocateButton = showLocateButton,
            onLocateClick = locateCurrentTrack,
            onScrollToTop = scrollToTop,
            selectionUi = selectionUi,
            selectionActions = selectionActions,
            onToggleSelectAll = onToggleSelectAll,
            onExitSelection = onExitSelection,
            canSubscribe = subscribeAllowed,
            canComment = commentAllowed,
            canShare = shareAllowed,
            isKugou = isKugou,
            platform = platform,
            overlayLikedHeart = overlayLikedHeart,
            rank = rank,
            onSelectRankPeriod = onSelectRankPeriod,
            onSelectRankFilter = onSelectRankFilter,
            onRetryRankSwitch = onRetryRankSwitch,
            onRefreshRecommendations = onRefreshRecommendations,
            onAddRecommendSong = onAddRecommendSong
        )
    } else Box(modifier = Modifier.fillMaxSize().onPlaced { pageCoordinates[0] = it }) {

        // ── 1. 滚动内容：整体随 revealPx 下移，让出顶部空间给搜索栏 ───────────
        LazyColumn(
            state          = listState,
            contentPadding = PaddingValues(bottom = LocalBottomOverlayInset.current + 16.dp + rememberSelectionBottomPadding(selectionUi.active)),
            modifier       = Modifier
                .graphicsLayer { translationY = searchBarRevealState.revealPx }
                .nestedScroll(searchBarRevealState.connection)
        ) {
            // Item 0：全出血 Hero；搜索展开意图确定后淡出收起，让出空间给搜索结果
            item(key = "header") {
                Box(modifier = Modifier.heightIn(min = 1.dp)) {
                    AnimatedVisibility(
                        visible = !searchFullyRevealed,
                        enter   = uiEnter(fadeIn() + expandVertically(expandFrom = Alignment.Top)),
                        exit    = uiExit(fadeOut() + shrinkVertically(shrinkTowards = Alignment.Top))
                    ) {
                        if (layout == PlaylistLayout.TABLET_PORTRAIT) {
                            PlaylistTabletPortraitHeader(
                                playlist = playlist,
                                totalTrackCount = totalTrackCount,
                                progressProvider = { progress },
                                overlayHeight = overlayHeight,
                                dominantColor = dominantColor,
                                onColorCalculated = { dominantColor = it },
                                onPlayAll = onPlayAll,
                                onShuffleToggle = onShuffleToggle,
                                isShuffleActive = isShuffleActive,
                                isCurrentlyPlayingThis = isCurrentlyPlayingThis,
                                isSubscribed = isSubscribed,
                                onSubscribeClick = onSubscribeClick,
                                onCommentsClick = onCommentsClick,
                                onMoreClick = onMoreClick,
                                isLikedSongsPlaylistView = isLikedSongsPlaylistView,
                                isOwnedPlaylist = canRemoveFromPlaylist,
                                onShareClick = onShareClick,
                                onDownloadClick = onDownloadClick,
                                selectedHistoryDate = selectedHistoryDate,
                                onCreatorClick = onCreatorClick,
                                onPlayButtonPositioned = onPlayButtonPositioned,
                                canSubscribe = subscribeAllowed,
                                canComment = commentAllowed,
                                canShare = shareAllowed,
                                isKugou = isKugou,
                                platform = platform,
                                overlayLikedHeart = overlayLikedHeart,
                                isAlbum = isAlbum,
                                artistEntityIds = artistEntityIds,
                                onArtistClick = openAlbumArtist,
                                rank = rank,
                                onSelectRankPeriod = onSelectRankPeriod,
                                onSelectRankFilter = onSelectRankFilter
                            )
                            return@AnimatedVisibility
                        }
                        if (rank != null) {
                            PlaylistRankHeader(
                                playlist = playlist,
                                rank = rank,
                                statusBarHeight = statusBarHeight,
                                dominantColor = dominantColor,
                                onColorCalculated = { dominantColor = it },
                                isShuffleActive = isShuffleActive,
                                onShuffleToggle = onShuffleToggle,
                                onMoreClick = onMoreClick,
                                onSelectPeriod = onSelectRankPeriod,
                                onSelectFilter = onSelectRankFilter,
                                onPlayButtonPositioned = onPlayButtonPositioned
                            )
                            return@AnimatedVisibility
                        }
                        PlaylistHeaderItem(
                            playlist            = playlist,
                            totalTrackCount     = totalTrackCount,
                            coverSize           = coverSize,
                            progressProvider    = { progress },
                            statusBarHeight     = statusBarHeight,
                            dominantColor       = dominantColor,
                            onColorCalculated   = { dominantColor = it },
                            onPlayAll              = onPlayAll,
                            onShuffleToggle        = onShuffleToggle,
                            isShuffleActive        = isShuffleActive,
                            isCurrentlyPlayingThis = isCurrentlyPlayingThis,
                            isSubscribed        = isSubscribed,
                            onSubscribeClick    = onSubscribeClick,
                            onCommentsClick     = onCommentsClick,
                            onMoreClick         = onMoreClick,
                            isLikedSongsPlaylistView = isLikedSongsPlaylistView,
                            isOwnedPlaylist     = canRemoveFromPlaylist,
                            onShareClick        = onShareClick,
                            onDownloadClick     = onDownloadClick,
                            onHistoryClick      = onHistoryClick,
                            selectedHistoryDate = selectedHistoryDate,
                            onCreatorClick      = onCreatorClick,
                            onPlayButtonPositioned = onPlayButtonPositioned,
                            canSubscribe = subscribeAllowed,
                            canComment = commentAllowed,
                            canShare = shareAllowed,
                            isKugou = isKugou,
                            platform = platform,
                            overlayLikedHeart = overlayLikedHeart,
                            isAlbum = isAlbum,
                            artistEntityIds = artistEntityIds,
                            onArtistClick = openAlbumArtist
                        )
                    }
                }
            }

            if (playlist.id == -1L && showHistoryDatePicker) {
                item(key = "history_date_picker") {
                    PlaylistHistoryDateRow(
                        historyDates                = historyDates,
                        selectedHistoryDate         = selectedHistoryDate,
                        onSelectedHistoryDateChange = onSelectedHistoryDateChange,
                        onLoadHistoryDetail         = onLoadHistoryDetail,
                        onLoadDailyRecommend        = onLoadDailyRecommend
                    )
                }
            }

            if (playlist.id == -2L) {
                item(key = "user_record_filter") {
                    PlaylistRecordFilterRow(
                        selectedHistoryDate         = selectedHistoryDate,
                        onSelectedHistoryDateChange = onSelectedHistoryDateChange,
                        onLoadHistoryDetail         = onLoadHistoryDetail
                    )
                }
            }

            playlistBodyItems(
                playlist = playlist,
                showOwnedActionPills = showOwnedActionPills,
                searchFullyRevealed = searchFullyRevealed,
                sortOption = sortOption,
                onAddMusicClick = onAddMusicClick,
                onEditOrderClick = onEditOrderClick,
                onSortOptionReset = { sortOption = PlaylistSortOption.DEFAULT },
                onOpenSortSheet = { showSortSheet = true },
                onEditInfoClick = onEditInfoClick,
                historySongsLoading = historySongsLoading,
                rank = rank,
                onRetryRankSwitch = onRetryRankSwitch,
                trackItems = trackItems,
                isLoadingMoreTracks = isLoadingMoreTracks,
                loadMoreTracksError = loadMoreTracksError,
                onLoadMoreTracks = onLoadMoreTracks,
                recommendedSongs = recommendedSongs,
                currentTrackId = currentTrackId,
                isPlaying = isPlaying,
                onRefreshRecommendations = onRefreshRecommendations,
                onPlayRecommendedSong = onPlayRecommendedSong,
                onAddRecommendSong = onAddRecommendSong,
                onAddToPlayNext = onAddToPlayNext,
                searchBarRevealState = searchBarRevealState,
                recommendShowIndex = showTrackIndex
            )
        }

        // ── 2. 搜索栏浮层：隐藏时整体位移到屏幕外上方，随 revealPx 跟手展开 ─────
        if (!isDailyRecommend) {
            SearchBarItem(
                query              = searchQuery,
                onQueryChange      = { searchQuery = it },
                topPadding         = overlayHeight,
                backgroundColor    = dominantColor,
                modifier           = Modifier
                    .onSizeChanged { searchBarRevealState.searchBarHeightPx = it.height.toFloat() }
                    .graphicsLayer {
                        translationY = searchBarRevealState.revealPx - searchBarRevealState.searchBarHeightPx
                    }
            )
        }

        // ── 3. 固定 Overlay ───────────────────────────────────────────────
        PlaylistTopBar(
            title            = playlist.name,
            progressProvider = { if (searchFullyRevealed) 1f else progress },
            overlayHeight    = overlayHeight,
            statusBarHeight  = statusBarHeight,
            dominantColor    = dominantColor,
            onBack           = onHeaderBack,
            onScrollToTop    = scrollToTop
        )

        val visibleTrackIds = remember(filteredTracks) { filteredTracks.map { it.id } }
        val selectionHeaderColor = headerCoverBase(dominantColor, 0.35f) ?: MelodiaColors.Background
        TrackSelectionOverlay(
            selectionUi = selectionUi,
            actions = selectionActions,
            visibleIds = visibleTrackIds,
            headerColor = selectionHeaderColor,
            onToggleSelectAll = onToggleSelectAll,
            onExit = onExitSelection
        )

        // 播放按钮跟手滑动、到位后锁停；搜索展开到位后一并隐藏
        if (!isDailyRecommend && !searchFullyRevealed && !selectionUi.active) {
            PlaylistDockedPlayButton(
                dockedOffsetYProvider = {
                    val naturalY = if (listState.firstVisibleItemIndex == 0) {
                        playButtonBaselineYPx - listState.firstVisibleItemScrollOffset
                    } else {
                        -Float.MAX_VALUE
                    }
                    max(naturalY, dockedYPx)
                },
                isCurrentlyPlayingThis = isCurrentlyPlayingThis,
                onPlayAll              = onPlayAll
            )
        }

        // 定位到正在播放的歌曲，只有目标属于本歌单且不在可见范围内才出现
        if (showLocateButton && !selectionUi.active) {
            PlaylistLocateFab(
                isLoadingMoreTracks = isLoadingMoreTracks,
                onClick = locateCurrentTrack
            )
        }
    }

    if (collectSongId != null) {
        PlaylistCollectSheet(
            songId = collectSongId!!,
            collectState = collectState,
            onDismiss = { collectSongId = null },
            onSaveCollection = onSaveCollection,
            onSaveNewCollection = onSaveNewCollection
        )
    }

    var shareTarget by remember { mutableStateOf<Pair<Track, Boolean>?>(null) }

    if (activeSongMoreOptions != null) {
        val track = activeSongMoreOptions!!
        val openSongComments = LocalOpenSongComments.current
        val commentRequest = remember(track, resolveCommentRequest) { resolveCommentRequest?.invoke(track) }
        // 外部混排或酷狗曲目不走网易云下载/好友分享
        val isExternal = track.id in externalPlatforms
        val isKugouOrExternal = isExternal || isKugou || track.id < 0L
        val hasLinkedArtist = track.ar.any { it.id > 0L || it.id in artistEntityIds }
        val hasLinkedAlbum = track.al.id > 0L || track.al.id in albumEntityIds
        PlaylistSongOptionsSheet(
            track = track,
            isLiked = track.id in likedSongIds,
            isLoggedIn = isLoggedIn,
            onDismiss = { activeSongMoreOptions = null },
            onAddToPlayNext = onAddToPlayNext,
            onToggleLike = onToggleLike,
            onCollectClick = { songId ->
                collectSongId = songId
                onLikeClick(songId)
            },
            onArtistClick = onArtistClick,
            onAlbumClick = onAlbumClick,
            onRequireLogin = onRequireLogin,
            canRemoveFromPlaylist = canRemoveFromPlaylist,
            onRemoveFromPlaylist = onRemoveFromPlaylist,
            onDownloadClick = onDownloadSongClick.takeIf { !isExternal && (isKugou || track.id > 0L) },
            showArtistOption = if (isKugou) hasLinkedArtist else !isExternal,
            showAlbumOption = if (isKugou) hasLinkedAlbum else !isExternal,
            onReduceRecommend = if (playlist.id == -1L && selectedHistoryDate == "今天" && isLoggedIn) {
                { onReduceRecommend(it.id) }
            } else {
                null
            },
            onCommentsClick = commentRequest?.let { req -> { openSongComments(req) } },
            onShareClick = { clickedTrack ->
                shareTarget = clickedTrack to !isKugouOrExternal
            },
            artistEntityIds = artistEntityIds,
            albumEntityIds = albumEntityIds,
            onArtistEntityClick = onArtistEntityClick,
            onAlbumEntityClick = onAlbumEntityClick
        )
    }

    shareTarget?.let { (targetTrack, isNetease) ->
        com.lin0721.linmusic.feature.player.share.TrackShareCardSheet(
            track = targetTrack,
            isNetease = isNetease,
            songLink = resolveSongLink?.invoke(targetTrack),
            onDismiss = { shareTarget = null },
            onNavigateToPrivateChat = onNavigateToPrivateChat
        )
    }

    if (showSortSheet) {
        PlaylistSortSheet(
            sortOption = sortOption,
            onSortOptionChange = {
                if (it != sortOption) animateSortTransition = true
                sortOption = it
                showSortSheet = false
            },
            onDismiss = { showSortSheet = false }
        )
    }
}

