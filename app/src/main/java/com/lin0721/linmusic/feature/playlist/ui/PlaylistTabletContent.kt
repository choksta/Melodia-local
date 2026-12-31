package com.lin0721.linmusic.feature.playlist.ui

import androidx.compose.animation.animateColorAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.layoutId
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.max
import androidx.compose.ui.unit.sp
import com.lin0721.linmusic.LocalBottomOverlayInset
import com.lin0721.linmusic.core.i18n.S
import com.lin0721.linmusic.core.model.PlaylistDetail
import com.lin0721.linmusic.core.model.Track
import com.lin0721.linmusic.core.platform.repository.RankFilter
import com.lin0721.linmusic.core.platform.repository.UnifiedRankPeriod
import com.lin0721.linmusic.core.source.MusicPlatform
import com.lin0721.linmusic.core.ui.components.MelodiaIconButton
import com.lin0721.linmusic.core.ui.components.SelectionAction
import com.lin0721.linmusic.core.ui.components.TrackSelectionOverlay
import com.lin0721.linmusic.core.ui.components.TrackSelectionUi
import com.lin0721.linmusic.core.ui.components.UnderlineTabRow
import com.lin0721.linmusic.core.ui.components.rememberSelectionBottomPadding
import com.lin0721.linmusic.core.ui.components.verticalEdgeFade
import com.lin0721.linmusic.core.ui.icons.ChevronLeft
import com.lin0721.linmusic.core.ui.icons.MelodiaIcons
import com.lin0721.linmusic.core.ui.theme.MelodiaColors
import com.lin0721.linmusic.core.ui.theme.MelodiaSpacing
import com.lin0721.linmusic.core.ui.theme.headerCoverBase
import com.lin0721.linmusic.core.ui.theme.smoothVerticalGradient
import com.lin0721.linmusic.core.ui.theme.uiTween

private val TabletGradientHeight = 520.dp
private val TabletContentTopOffset = 8.dp
private val TabletCoverTextGap = 24.dp
internal val TabletTopFadeHeight = 20.dp
private val TabletPortraitCoverSize = 264.dp
private val TabletPortraitInfoGap = 28.dp

// 图标按钮自带 8dp 留白，起点少留一截才与歌曲封面对齐
private val TabletActionsPadding = PaddingValues(start = MelodiaSpacing.sm, end = MelodiaSpacing.md)

// 平板横屏歌单页：左栏固定封面与信息，右栏顶部固定按钮/筛选，歌曲在下方单独滚动并从顶部淡出
@Composable
internal fun PlaylistTabletLandscapeContent(
    playlist: PlaylistDetail,
    isAlbum: Boolean,
    isDailyRecommend: Boolean,
    totalTrackCount: Int,
    filteredTracks: List<Track>,
    trackItems: LazyListScope.() -> Unit,
    listState: LazyListState,
    currentTrackId: String?,
    isPlaying: Boolean,
    showTrackIndex: Boolean,
    recommendedSongs: List<Track>,
    statusBarHeight: Dp,
    overlayHeight: Dp,
    dominantColor: Color,
    onColorCalculated: (Color) -> Unit,
    searchQuery: String,
    onSearchQueryChange: (String) -> Unit,
    searchBarRevealState: SearchBarRevealState,
    sortOption: PlaylistSortOption,
    onSortOptionReset: () -> Unit,
    onOpenSortSheet: () -> Unit,
    onBack: () -> Unit,
    onPlayRecommendedSong: (Track) -> Unit,
    onAddToPlayNext: (Track) -> Unit,
    onPlayAll: () -> Unit,
    onShuffleToggle: () -> Unit,
    isShuffleActive: Boolean,
    isCurrentlyPlayingThis: Boolean,
    isSubscribed: Boolean,
    onSubscribeClick: () -> Unit,
    onCommentsClick: () -> Unit,
    onMoreClick: () -> Unit,
    isLikedSongsPlaylistView: Boolean,
    canRemoveFromPlaylist: Boolean,
    onShareClick: () -> Unit,
    onDownloadClick: () -> Unit,
    onCreatorClick: (Long) -> Unit,
    onArtistClick: (Long) -> Unit,
    artistEntityIds: Map<Long, String>,
    historyDates: List<String>,
    historySongsLoading: Boolean,
    showHistoryDatePicker: Boolean,
    selectedHistoryDate: String,
    onSelectedHistoryDateChange: (String) -> Unit,
    onLoadHistoryDetail: (String) -> Unit,
    onLoadDailyRecommend: () -> Unit,
    onAddMusicClick: () -> Unit,
    onEditOrderClick: () -> Unit,
    onEditInfoClick: () -> Unit,
    isLoadingMoreTracks: Boolean,
    loadMoreTracksError: String?,
    onLoadMoreTracks: () -> Unit,
    showLocateButton: Boolean,
    onLocateClick: () -> Unit,
    onScrollToTop: () -> Unit,
    selectionUi: TrackSelectionUi,
    selectionActions: List<SelectionAction>,
    onToggleSelectAll: (List<Long>) -> Unit,
    onExitSelection: () -> Unit,
    canSubscribe: Boolean,
    canComment: Boolean,
    canShare: Boolean,
    isKugou: Boolean,
    platform: MusicPlatform,
    overlayLikedHeart: Boolean,
    rank: PlaylistRankState?,
    onSelectRankPeriod: (UnifiedRankPeriod) -> Unit,
    onSelectRankFilter: (RankFilter) -> Unit,
    onRetryRankSwitch: () -> Unit,
    onRefreshRecommendations: () -> Unit,
    onAddRecommendSong: (Track) -> Unit
) {
    val density = LocalDensity.current
    val bottomOverlayInset = LocalBottomOverlayInset.current
    val searchFullyRevealed = searchBarRevealState.isOpen
    var showDescriptionSheet by remember { mutableStateOf(false) }

    val animatedDominant by animateColorAsState(
        targetValue = dominantColor,
        animationSpec = uiTween(800),
        label = "playlist_tablet_color"
    )
    val gradientTop = headerCoverBase(animatedDominant, 0.35f) ?: MelodiaColors.PageFill
    val bgDark = MelodiaColors.PageFill

    val displayPlaylist = rememberRankDisplayPlaylist(playlist, rank)

    BoxWithConstraints(
        modifier = Modifier
            .fillMaxSize()
            .background(bgDark)
    ) {
        val metrics = computePlaylistTabletMetrics(maxWidth.value)
        // 底栏随多选和横幅伸缩，封面按出现过的最大高度让位，免得跟着忽大忽小
        var maxBottomInset by remember(metrics) { mutableStateOf(bottomOverlayInset) }
        SideEffect { maxBottomInset = max(maxBottomInset, bottomOverlayInset) }
        // 整页一层固定不滚的封面取色渐隐
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(TabletGradientHeight)
                .background(Brush.smoothVerticalGradient(from = gradientTop, to = bgDark))
        )

        Layout(
            modifier = Modifier.fillMaxSize(),
            content = {
                // 左上返回键：样式与 PlaylistTopBar 一致
                Box(
                    modifier = Modifier
                        .layoutId("back")
                        .height(overlayHeight)
                        .padding(top = statusBarHeight, start = 12.dp),
                    contentAlignment = Alignment.CenterStart
                ) {
                    MelodiaIconButton(onClick = onBack) {
                        Icon(
                            imageVector = MelodiaIcons.ChevronLeft,
                            contentDescription = S.common.back,
                            tint = MaterialTheme.colorScheme.onSurface,
                            modifier = Modifier.size(32.dp)
                        )
                    }
                }

                PlaylistCoverCard(
                    coverUrl = playlist.coverImgUrl,
                    title = playlist.name,
                    coverSize = metrics.coverSizeDp.dp,
                    onColorCalculated = onColorCalculated,
                    overlayLikedHeart = overlayLikedHeart,
                    modifier = Modifier.layoutId("cover")
                )

                // 左栏信息块，封面缩到下限仍放不下时自身滚动
                Column(
                    modifier = Modifier
                        .layoutId("info")
                        .verticalScroll(rememberScrollState())
                ) {
                    PlaylistMetaBlock(
                        playlist = displayPlaylist,
                        totalTrackCount = totalTrackCount,
                        selectedHistoryDate = selectedHistoryDate,
                        isKugou = isKugou,
                        platform = platform,
                        isAlbum = isAlbum,
                        artistEntityIds = artistEntityIds,
                        onCreatorClick = onCreatorClick,
                        onArtistClick = onArtistClick,
                        onOpenDescription = { showDescriptionSheet = true },
                        titleFontSize = metrics.titleFontSizeSp.sp,
                        large = true,
                        showExpand = false
                    )
                    if (rank != null) {
                        Spacer(Modifier.height(MelodiaSpacing.xs))
                        Box(modifier = Modifier.offset(x = -MelodiaSpacing.sm)) {
                            RankPeriodPicker(rank = rank, onSelect = onSelectRankPeriod)
                        }
                    }
                }

                // 右栏容器（从顶部 0 开始，方便多选顶栏落在按钮行上方的空白处）
                Box(modifier = Modifier.layoutId("right")) {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(overlayHeight)
                            .pointerInput(onScrollToTop) { detectTapGestures { onScrollToTop() } }
                    )
                    Column(
                        modifier = Modifier
                            .fillMaxSize()
                            .padding(top = overlayHeight + TabletContentTopOffset)
                    ) {
                        // 固定在右栏顶部的按钮行 / 日期行 / 筛选行
                        when {
                            playlist.id == -1L -> if (showHistoryDatePicker) {
                                PlaylistHistoryDateRow(
                                    historyDates = historyDates,
                                    selectedHistoryDate = selectedHistoryDate,
                                    onSelectedHistoryDateChange = onSelectedHistoryDateChange,
                                    onLoadHistoryDetail = onLoadHistoryDetail,
                                    onLoadDailyRecommend = onLoadDailyRecommend,
                                    transparent = true
                                )
                            }
                            playlist.id == -2L -> {
                                PlaylistRecordFilterRow(
                                    selectedHistoryDate = selectedHistoryDate,
                                    onSelectedHistoryDateChange = onSelectedHistoryDateChange,
                                    onLoadHistoryDetail = onLoadHistoryDetail,
                                    transparent = true
                                )
                            }
                            rank != null -> {
                                PlaylistHeaderActionsRow(
                                    isSubscribed = false,
                                    onSubscribeClick = {},
                                    onCommentsClick = {},
                                    onShareClick = {},
                                    onDownloadClick = {},
                                    onMoreClick = onMoreClick,
                                    onShuffleToggle = onShuffleToggle,
                                    isShuffleActive = isShuffleActive,
                                    isCurrentlyPlayingThis = isCurrentlyPlayingThis,
                                    onPlayAll = onPlayAll,
                                    canSubscribe = false,
                                    canComment = false,
                                    canShare = false,
                                    isLikedSongsPlaylistView = false,
                                    isOwnedPlaylist = false,
                                    modifier = Modifier.fillMaxWidth().padding(TabletActionsPadding)
                                )
                                if (rank.filters.size > 1) {
                                    UnderlineTabRow(
                                        items = rank.filters.map { it.label(S) },
                                        selectedIndex = rank.filters.indexOf(rank.selectedFilter),
                                        onSelected = { onSelectRankFilter(rank.filters[it]) },
                                        counts = rank.filters.map { rank.filterCounts[it] ?: 0 },
                                        modifier = Modifier.padding(top = 4.dp)
                                    )
                                }
                            }
                            else -> {
                                PlaylistHeaderActionsRow(
                                    isSubscribed = isSubscribed,
                                    onSubscribeClick = onSubscribeClick,
                                    onCommentsClick = onCommentsClick,
                                    onShareClick = onShareClick,
                                    onDownloadClick = onDownloadClick,
                                    onMoreClick = onMoreClick,
                                    onShuffleToggle = onShuffleToggle,
                                    isShuffleActive = isShuffleActive,
                                    isCurrentlyPlayingThis = isCurrentlyPlayingThis,
                                    onPlayAll = onPlayAll,
                                    canSubscribe = canSubscribe,
                                    canComment = canComment,
                                    canShare = canShare,
                                    isLikedSongsPlaylistView = isLikedSongsPlaylistView,
                                    isOwnedPlaylist = canRemoveFromPlaylist,
                                    modifier = Modifier.fillMaxWidth().padding(TabletActionsPadding)
                                )
                            }
                        }

                        // 歌曲滚动区：顶部用渐变蒙版擦淡，停在顶部时留出淡出高度避免第一首半透明
                        Box(modifier = Modifier.weight(1f).fillMaxWidth().clipToBounds()) {
                            LazyColumn(
                                state = listState,
                                contentPadding = PaddingValues(
                                    top = TabletTopFadeHeight,
                                    bottom = bottomOverlayInset + 16.dp + rememberSelectionBottomPadding(selectionUi.active)
                                ),
                                modifier = Modifier
                                    .fillMaxSize()
                                    .graphicsLayer { translationY = searchBarRevealState.revealPx }
                                    .verticalEdgeFade(top = TabletTopFadeHeight, bottom = 0.dp)
                                    .nestedScroll(searchBarRevealState.connection)
                            ) {
                                playlistBodyItems(
                                    playlist = playlist,
                                    showOwnedActionPills = canRemoveFromPlaylist && !isDailyRecommend,
                                    searchFullyRevealed = searchFullyRevealed,
                                    sortOption = sortOption,
                                    onAddMusicClick = onAddMusicClick,
                                    onEditOrderClick = onEditOrderClick,
                                    onSortOptionReset = onSortOptionReset,
                                    onOpenSortSheet = onOpenSortSheet,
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

                            if (!isDailyRecommend) {
                                SearchBarItem(
                                    query = searchQuery,
                                    onQueryChange = onSearchQueryChange,
                                    topPadding = 0.dp,
                                    backgroundColor = dominantColor,
                                    transparent = true,
                                    modifier = Modifier
                                        .onSizeChanged { searchBarRevealState.searchBarHeightPx = it.height.toFloat() }
                                        .graphicsLayer {
                                            translationY = searchBarRevealState.revealPx - searchBarRevealState.searchBarHeightPx
                                        }
                                )
                            }
                        }
                    }

                    val visibleTrackIds = remember(filteredTracks) { filteredTracks.map { it.id } }
                    TrackSelectionOverlay(
                        selectionUi = selectionUi,
                        actions = selectionActions,
                        visibleIds = visibleTrackIds,
                        headerColor = Color.Transparent,
                        onToggleSelectAll = onToggleSelectAll,
                        onExit = onExitSelection
                    )

                    if (showLocateButton && !selectionUi.active) {
                        PlaylistLocateFab(
                            isLoadingMoreTracks = isLoadingMoreTracks,
                            onClick = onLocateClick
                        )
                    }
                }
            }
        ) { measurables, constraints ->
            val pageWidthPx = constraints.maxWidth
            val pageHeightPx = constraints.maxHeight

            val leftPaddingPx = with(density) { metrics.leftPaddingDp.dp.roundToPx() }
            val rightStartPx = with(density) { metrics.rightStartDp.dp.roundToPx() }
            val rightPaddingPx = with(density) { metrics.rightPaddingDp.dp.roundToPx() }
            val coverTopPx = with(density) { (overlayHeight + TabletContentTopOffset).roundToPx() }
            val gapPx = with(density) { TabletCoverTextGap.roundToPx() }
            val bottomInsetPx = with(density) { (max(maxBottomInset, bottomOverlayInset) + 16.dp).roundToPx() }

            val backMeasurable = measurables.first { it.layoutId == "back" }
            val coverMeasurable = measurables.first { it.layoutId == "cover" }
            val infoMeasurable = measurables.first { it.layoutId == "info" }
            val rightMeasurable = measurables.first { it.layoutId == "right" }

            val backPlaceable = backMeasurable.measure(Constraints())
            // 先按目标封面宽量文字高度，再扣掉底栏高度反推封面最大高度，防止矮平板遮挡
            val desiredCoverPx = with(density) { metrics.coverSizeDp.dp.roundToPx() }
            val availableLeftHeightPx = (pageHeightPx - coverTopPx - bottomInsetPx).coerceAtLeast(0)
            val minCoverPx = with(density) { TABLET_MIN_COVER_DP.dp.roundToPx() }
            val infoPlaceable = infoMeasurable.measure(
                Constraints(
                    minWidth = desiredCoverPx,
                    maxWidth = desiredCoverPx,
                    maxHeight = (availableLeftHeightPx - minCoverPx - gapPx).coerceAtLeast(0)
                )
            )
            val textHeightDp = with(density) { infoPlaceable.height.toDp().value }
            val clampedCoverDp = clampTabletCoverSizeForHeight(
                desiredCoverDp = metrics.coverSizeDp,
                availableHeightDp = with(density) { availableLeftHeightPx.toDp().value },
                textHeightDp = textHeightDp,
                textGapDp = TabletCoverTextGap.value
            )
            val actualCoverPx = with(density) { clampedCoverDp.dp.roundToPx() }
            val coverPlaceable = coverMeasurable.measure(
                Constraints.fixed(actualCoverPx, actualCoverPx)
            )
            val rightWidthPx = (pageWidthPx - rightStartPx - rightPaddingPx).coerceAtLeast(0)
            val rightPlaceable = rightMeasurable.measure(
                Constraints.fixed(rightWidthPx, pageHeightPx)
            )

            layout(pageWidthPx, pageHeightPx) {
                backPlaceable.placeRelative(0, 0)
                coverPlaceable.placeRelative(leftPaddingPx, coverTopPx)
                infoPlaceable.placeRelative(leftPaddingPx, coverTopPx + actualCoverPx + gapPx)
                rightPlaceable.placeRelative(rightStartPx, 0)
            }
        }
    }

    if (showDescriptionSheet) {
        PlaylistDescriptionSheet(
            playlist = playlist,
            overlayLikedHeart = overlayLikedHeart,
            onDismiss = { showDescriptionSheet = false }
        )
    }
}

// 榜单简介是多行说明，精简成一段摘要
@Composable
private fun rememberRankDisplayPlaylist(playlist: PlaylistDetail, rank: PlaylistRankState?): PlaylistDetail =
    remember(playlist, rank?.updateNote) {
        val summary = rank?.let { rankIntroSummary(playlist.description, it.updateNote) }
        if (summary.isNullOrBlank()) playlist else playlist.copy(description = summary)
    }

// 平板竖屏头部：封面靠左与歌名信息排一行，按钮行通栏在下，沿用现有顶栏渐显与播放键停靠
@Composable
internal fun PlaylistTabletPortraitHeader(
    playlist: PlaylistDetail,
    totalTrackCount: Int,
    progressProvider: () -> Float,
    overlayHeight: Dp,
    dominantColor: Color,
    onColorCalculated: (Color) -> Unit,
    onPlayAll: () -> Unit,
    onShuffleToggle: () -> Unit,
    isShuffleActive: Boolean,
    isCurrentlyPlayingThis: Boolean,
    isSubscribed: Boolean,
    onSubscribeClick: () -> Unit,
    onCommentsClick: () -> Unit,
    onMoreClick: () -> Unit,
    isLikedSongsPlaylistView: Boolean,
    isOwnedPlaylist: Boolean,
    onShareClick: () -> Unit,
    onDownloadClick: () -> Unit,
    selectedHistoryDate: String,
    onCreatorClick: (Long) -> Unit,
    onPlayButtonPositioned: (LayoutCoordinates) -> Unit,
    canSubscribe: Boolean,
    canComment: Boolean,
    canShare: Boolean,
    isKugou: Boolean,
    overlayLikedHeart: Boolean,
    platform: MusicPlatform,
    isAlbum: Boolean,
    artistEntityIds: Map<Long, String>,
    onArtistClick: (Long) -> Unit,
    rank: PlaylistRankState? = null,
    onSelectRankPeriod: (UnifiedRankPeriod) -> Unit = {},
    onSelectRankFilter: (RankFilter) -> Unit = {}
) {
    var showDescriptionSheet by remember { mutableStateOf(false) }
    val animatedDominant by animateColorAsState(
        targetValue = dominantColor,
        animationSpec = uiTween(800),
        label = "playlist_tablet_portrait_color"
    )
    val gradientTop = headerCoverBase(animatedDominant, 0.35f) ?: MelodiaColors.PageFill
    val bgDark = MelodiaColors.PageFill
    val displayPlaylist = rememberRankDisplayPlaylist(playlist, rank)

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .background(Brush.smoothVerticalGradient(from = gradientTop, to = bgDark))
            .padding(top = overlayHeight + TabletContentTopOffset)
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = MelodiaSpacing.md),
            verticalAlignment = Alignment.CenterVertically
        ) {
            PlaylistCoverCard(
                coverUrl = playlist.coverImgUrl,
                title = playlist.name,
                coverSize = TabletPortraitCoverSize,
                onColorCalculated = onColorCalculated,
                overlayLikedHeart = overlayLikedHeart,
                modifier = Modifier.graphicsLayer {
                    alpha = 1f - (progressProvider() / 0.65f).coerceIn(0f, 1f)
                }
            )
            Spacer(Modifier.width(TabletPortraitInfoGap))
            Column(modifier = Modifier.weight(1f)) {
                PlaylistMetaBlock(
                    playlist = displayPlaylist,
                    totalTrackCount = totalTrackCount,
                    selectedHistoryDate = selectedHistoryDate,
                    isKugou = isKugou,
                    platform = platform,
                    isAlbum = isAlbum,
                    artistEntityIds = artistEntityIds,
                    onCreatorClick = onCreatorClick,
                    onArtistClick = onArtistClick,
                    onOpenDescription = { showDescriptionSheet = true },
                    titleModifier = Modifier.graphicsLayer {
                        alpha = 1f - ((progressProvider() - 0.4f) / 0.4f).coerceIn(0f, 1f)
                    },
                    titleFontSize = 30.sp,
                    large = true
                )
                if (rank != null) {
                    Spacer(Modifier.height(MelodiaSpacing.xs))
                    Box(modifier = Modifier.offset(x = -MelodiaSpacing.sm)) {
                        RankPeriodPicker(rank = rank, onSelect = onSelectRankPeriod)
                    }
                }
            }
        }

        if (rank != null) {
            PlaylistHeaderActionsRow(
                isSubscribed = false,
                onSubscribeClick = {},
                onCommentsClick = {},
                onShareClick = {},
                onDownloadClick = {},
                onMoreClick = onMoreClick,
                onShuffleToggle = onShuffleToggle,
                isShuffleActive = isShuffleActive,
                isCurrentlyPlayingThis = isCurrentlyPlayingThis,
                onPlayAll = onPlayAll,
                canSubscribe = false,
                canComment = false,
                canShare = false,
                isLikedSongsPlaylistView = false,
                isOwnedPlaylist = false,
                showPlayButton = false,
                onPlayButtonPositioned = onPlayButtonPositioned,
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(TabletActionsPadding)
                    .padding(top = 20.dp, bottom = MelodiaSpacing.sm)
            )
            if (rank.filters.size > 1) {
                UnderlineTabRow(
                    items = rank.filters.map { it.label(S) },
                    selectedIndex = rank.filters.indexOf(rank.selectedFilter),
                    onSelected = { onSelectRankFilter(rank.filters[it]) },
                    counts = rank.filters.map { rank.filterCounts[it] ?: 0 }
                )
            }
            Spacer(Modifier.height(MelodiaSpacing.sm))
        } else if (playlist.id != -1L && playlist.id != -2L) {
            PlaylistHeaderActionsRow(
                isSubscribed = isSubscribed,
                onSubscribeClick = onSubscribeClick,
                onCommentsClick = onCommentsClick,
                onShareClick = onShareClick,
                onDownloadClick = onDownloadClick,
                onMoreClick = onMoreClick,
                onShuffleToggle = onShuffleToggle,
                isShuffleActive = isShuffleActive,
                isCurrentlyPlayingThis = isCurrentlyPlayingThis,
                onPlayAll = onPlayAll,
                canSubscribe = canSubscribe,
                canComment = canComment,
                canShare = canShare,
                isLikedSongsPlaylistView = isLikedSongsPlaylistView,
                isOwnedPlaylist = isOwnedPlaylist,
                showPlayButton = false,
                onPlayButtonPositioned = onPlayButtonPositioned,
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(TabletActionsPadding)
                    .padding(top = 20.dp, bottom = 12.dp)
            )
        } else {
            Spacer(Modifier.height(MelodiaSpacing.md))
        }
    }

    if (showDescriptionSheet) {
        PlaylistDescriptionSheet(
            playlist = playlist,
            overlayLikedHeart = overlayLikedHeart,
            onDismiss = { showDescriptionSheet = false }
        )
    }
}
