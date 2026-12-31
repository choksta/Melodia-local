package com.lin0721.linmusic.feature.home.ui.platform

import androidx.compose.animation.core.MutableTransitionState
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Text
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.Saver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.layout.LookaheadScope
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.lin0721.linmusic.LocalBottomOverlayInset
import com.lin0721.linmusic.core.i18n.S
import com.lin0721.linmusic.core.platform.UnifiedPlaylist
import com.lin0721.linmusic.core.platform.UnifiedTrack
import com.lin0721.linmusic.core.platform.repository.UnifiedDailySong
import com.lin0721.linmusic.core.player.PersonalFmMode
import com.lin0721.linmusic.core.source.MusicPlatform
import com.lin0721.linmusic.core.ui.components.MelodiaButton
import com.lin0721.linmusic.core.ui.components.UnderlineTabRow
import com.lin0721.linmusic.core.ui.theme.LocalUiMotion
import com.lin0721.linmusic.core.ui.theme.MelodiaColors
import com.lin0721.linmusic.feature.home.domain.HomeSectionCard
import com.lin0721.linmusic.feature.home.ui.ErrorContent
import com.lin0721.linmusic.feature.home.ui.HomeEdgePadding
import com.lin0721.linmusic.feature.home.ui.HomeSectionSpacing
import com.lin0721.linmusic.feature.home.ui.HomeUiState
import com.lin0721.linmusic.feature.home.ui.LoadingIndicator
import com.lin0721.linmusic.feature.home.ui.LocalHomeLookaheadScope
import com.lin0721.linmusic.feature.home.ui.PlatformPersonalFmUiState
import com.lin0721.linmusic.feature.home.ui.RecentPlaySection
import com.lin0721.linmusic.feature.home.ui.homeReflowBounds
import com.lin0721.linmusic.feature.music.ui.PlatformStyleRecommendUiState
import com.lin0721.linmusic.feature.music.ui.PlatformStyleSongsState
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import java.time.LocalDate

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun PlatformKugouRecommendPage(
    uiState: HomeUiState,
    styleState: PlatformStyleRecommendUiState,
    recentItems: List<HomeSectionCard>,
    isRefreshing: Boolean,
    fmState: PlatformPersonalFmUiState,
    isFmLiked: Boolean,
    positionFlow: StateFlow<Long>,
    durationFlow: StateFlow<Long>,
    listState: LazyListState,
    onRefresh: () -> Unit,
    onRetry: () -> Unit,
    onLoadMorePlaylists: () -> Unit,
    onOpenDaily: () -> Unit,
    onPlayDailySong: (Int) -> Unit,
    onSelectStyleTag: (String?) -> Unit,
    onRetryStyle: () -> Unit,
    onPlayStyleSong: (Int) -> Unit,
    onPlaylistClick: (UnifiedPlaylist) -> Unit,
    onRecentCardClick: (HomeSectionCard) -> Unit,
    onFmPlayOrToggle: () -> Unit,
    onFmDislike: () -> Unit,
    onFmToggleLike: () -> Unit,
    onFmNext: () -> Unit,
    onFmSkipTo: (Int) -> Unit,
    onFmSelectMode: (PersonalFmMode) -> Unit,
    modifier: Modifier = Modifier
) {
    val density = rememberPlatformHomeDensity()
    val motion = LocalUiMotion.current
    val scope = rememberCoroutineScope()
    var dailyExpanded by rememberSaveable("KUGOU") { mutableStateOf(false) }

    val toggleDailyExpanded = {
        val collapsing = dailyExpanded
        dailyExpanded = !dailyExpanded
        if (collapsing && (listState.firstVisibleItemIndex > 0 || listState.firstVisibleItemScrollOffset > 0)) {
            scope.launch { motion.scrollToItem(listState, 0) }
        }
    }

    PullToRefreshBox(
        isRefreshing = isRefreshing && uiState !is HomeUiState.Loading,
        onRefresh = onRefresh,
        modifier = modifier
            .fillMaxSize()
    ) {
        LookaheadScope {
            CompositionLocalProvider(LocalHomeLookaheadScope provides this) {
                LazyColumn(
                    state = listState,
                    modifier = Modifier.fillMaxSize().then(rememberStateFade(uiState::class)),
                    contentPadding = PaddingValues(
                        top = 8.dp,
                        bottom = LocalBottomOverlayInset.current + 24.dp
                    ),
                    verticalArrangement = Arrangement.spacedBy(HomeSectionSpacing)
                ) {
                    when (uiState) {
                        is HomeUiState.Loading -> item(key = "loading") { LoadingIndicator() }
                        is HomeUiState.Error -> item(key = "error") {
                            ErrorContent(message = uiState.message, onRetry = onRetry)
                        }
                        is HomeUiState.Success -> {
                            val feed = uiState.data
                            val platformState = feed.platformState(MusicPlatform.KUGOU)
                            val dailySongs = platformState?.dailySongs.orEmpty()
                            val playlists = platformState?.playlists.orEmpty()
                            val hasMorePlaylists = platformState?.hasMore == true

                            item(key = "kugou_hero") {
                                KugouHeroSection(
                                    density = density,
                                    dailySongs = dailySongs,
                                    styleState = styleState,
                                    expanded = dailyExpanded,
                                    onToggleExpanded = toggleDailyExpanded,
                                    fmState = fmState,
                                    isFmLiked = isFmLiked,
                                    positionFlow = positionFlow,
                                    durationFlow = durationFlow,
                                    onOpenDaily = onOpenDaily,
                                    onPlayDailySong = onPlayDailySong,
                                    onSelectStyleTag = { tagId ->
                                        dailyExpanded = false
                                        onSelectStyleTag(tagId)
                                    },
                                    onRetryStyle = onRetryStyle,
                                    onPlayStyleSong = onPlayStyleSong,
                                    onFmPlayOrToggle = onFmPlayOrToggle,
                                    onFmDislike = onFmDislike,
                                    onFmToggleLike = onFmToggleLike,
                                    onFmNext = onFmNext,
                                    onFmSkipTo = onFmSkipTo,
                                    onFmSelectMode = onFmSelectMode
                                )
                            }

                            if (playlists.isNotEmpty()) {
                                item(key = "recommend_playlists") {
                                    PlatformRecommendPlaylistRow(
                                        playlists = playlists,
                                        hasMore = hasMorePlaylists,
                                        isLoadingMore = feed.isLoadingMore,
                                        loadMoreError = feed.loadMoreError,
                                        onPlaylistClick = onPlaylistClick,
                                        onLoadMore = onLoadMorePlaylists
                                    )
                                }
                            }

                            if (recentItems.isNotEmpty()) {
                                item(key = "recent_play") {
                                    Column(modifier = Modifier.fillMaxWidth()) {
                                        Text(
                                            text = S.library.recentPlayTitle,
                                            color = MelodiaColors.TextPrimary,
                                            fontSize = 20.sp,
                                            fontWeight = FontWeight.Bold,
                                            maxLines = 1,
                                            modifier = Modifier.padding(start = HomeEdgePadding, end = HomeEdgePadding, bottom = 4.dp)
                                        )
                                        RecentPlaySection(
                                            items = recentItems,
                                            isPersonalFm = fmState.isActive,
                                            onClick = onRecentCardClick
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun KugouHeroSection(
    density: PlatformHomeDensity,
    dailySongs: List<UnifiedDailySong>,
    styleState: PlatformStyleRecommendUiState,
    expanded: Boolean,
    onToggleExpanded: () -> Unit,
    fmState: PlatformPersonalFmUiState,
    isFmLiked: Boolean,
    positionFlow: StateFlow<Long>,
    durationFlow: StateFlow<Long>,
    onOpenDaily: () -> Unit,
    onPlayDailySong: (Int) -> Unit,
    onSelectStyleTag: (String?) -> Unit,
    onRetryStyle: () -> Unit,
    onPlayStyleSong: (Int) -> Unit,
    onFmPlayOrToggle: () -> Unit,
    onFmDislike: () -> Unit,
    onFmToggleLike: () -> Unit,
    onFmNext: () -> Unit,
    onFmSkipTo: (Int) -> Unit,
    onFmSelectMode: (PersonalFmMode) -> Unit
) {
    val selectedTagId = (styleState as? PlatformStyleRecommendUiState.Success)?.selectedTagId
    // 每个口味各用一份：切换时旧列表还在收起，新列表直接从收起态出现
    val expandState = remember(selectedTagId) { MutableTransitionState(expanded) }.apply { targetState = expanded }

    if (density == PlatformHomeDensity.ExpandedLandscape) {
        val heightHolder = rememberSaveable(saver = FmCardHeightSaver) { FmCardHeightHolder() }
        Layout(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = HomeEdgePadding),
            content = {
                KugouDailySection(
                    density = density,
                    dailySongs = dailySongs,
                    styleState = styleState,
                    expanded = expanded,
                    expandState = expandState,
                    onToggleExpanded = onToggleExpanded,
                    onOpenDaily = onOpenDaily,
                    onPlayDailySong = onPlayDailySong,
                    onSelectStyleTag = onSelectStyleTag,
                    onRetryStyle = onRetryStyle,
                    onPlayStyleSong = onPlayStyleSong,
                    edgePadding = 0.dp
                )
                KugouFmVerticalCard(
                    state = fmState,
                    isLiked = isFmLiked,
                    positionFlow = positionFlow,
                    durationFlow = durationFlow,
                    onPlayOrToggle = onFmPlayOrToggle,
                    onDislike = onFmDislike,
                    onToggleLike = onFmToggleLike,
                    onNext = onFmNext,
                    onSkipTo = onFmSkipTo,
                    onSelectMode = onFmSelectMode
                )
            }
        ) { measurables, constraints ->
            val gapPx = 24.dp.roundToPx()
            val fmWidthPx = 300.dp.roundToPx()
            val dailyWidthPx = (constraints.maxWidth - fmWidthPx - gapPx).coerceAtLeast(0)
            val dailyPlaceable = measurables[0].measure(Constraints.fixedWidth(dailyWidthPx))
            // 仅在收起且动画完全静止时更新竖卡参考高度，避免展开/收起途中竖卡跟着拉长
            if (expandState.isIdle && !expandState.currentState) {
                heightHolder.height = dailyPlaceable.height
            }
            val minFmHeight = measurables[1].minIntrinsicHeight(fmWidthPx)
            val fmHeight = maxOf(heightHolder.height, minFmHeight)
            val fmPlaceable = measurables[1].measure(Constraints.fixed(fmWidthPx, fmHeight))
            val totalHeight = maxOf(dailyPlaceable.height, fmPlaceable.height)
            layout(constraints.maxWidth, totalHeight) {
                dailyPlaceable.placeRelative(0, 0)
                fmPlaceable.placeRelative(dailyWidthPx + gapPx, 0)
            }
        }
    } else {
        Column(
            modifier = Modifier.fillMaxWidth(),
            verticalArrangement = Arrangement.spacedBy(HomeSectionSpacing)
        ) {
            KugouDailySection(
                density = density,
                dailySongs = dailySongs,
                styleState = styleState,
                expanded = expanded,
                expandState = expandState,
                onToggleExpanded = onToggleExpanded,
                onOpenDaily = onOpenDaily,
                onPlayDailySong = onPlayDailySong,
                onSelectStyleTag = onSelectStyleTag,
                onRetryStyle = onRetryStyle,
                onPlayStyleSong = onPlayStyleSong,
                edgePadding = HomeEdgePadding
            )
            KugouFmSection(
                state = fmState,
                onPlayOrToggle = onFmPlayOrToggle,
                onNext = onFmNext,
                onSkipTo = onFmSkipTo,
                onSelectMode = onFmSelectMode,
                modifier = Modifier.padding(horizontal = HomeEdgePadding)
            )
        }
    }
}

private val DailyRowHeight = 56.dp
private val DailyRowGap = 6.dp

private class FmCardHeightHolder(var height: Int = 0)

private val FmCardHeightSaver = Saver<FmCardHeightHolder, Int>({ it.height }, { FmCardHeightHolder(it) })

private class KugouDailyPane(
    val tagId: String?,
    val songsState: PlatformStyleSongsState,
    val expandState: MutableTransitionState<Boolean>
)

// 每日推荐直接铺在页面上；edgePadding 由各行自己留，口味页签才能横滑到屏幕边缘
@Composable
private fun KugouDailySection(
    density: PlatformHomeDensity,
    dailySongs: List<UnifiedDailySong>,
    styleState: PlatformStyleRecommendUiState,
    expanded: Boolean,
    expandState: MutableTransitionState<Boolean>,
    onToggleExpanded: () -> Unit,
    onOpenDaily: () -> Unit,
    onPlayDailySong: (Int) -> Unit,
    onSelectStyleTag: (String?) -> Unit,
    onRetryStyle: () -> Unit,
    onPlayStyleSong: (Int) -> Unit,
    edgePadding: Dp,
    modifier: Modifier = Modifier
) {
    val h = S.home
    val styleSuccess = styleState as? PlatformStyleRecommendUiState.Success
    val tags = styleSuccess?.tags.orEmpty()
    val selectedTagId = styleSuccess?.selectedTagId
    val songsState = styleSuccess?.songsState ?: PlatformStyleSongsState.Idle
    val isStyleMode = selectedTagId != null

    val today = remember(dailySongs) { LocalDate.now() }
    val weekdayLabel = h.weekdayShort(today.dayOfWeek.value)
    val columns = if (density == PlatformHomeDensity.Compact) 1 else 2
    val collapsedCount = when (density) {
        PlatformHomeDensity.Compact -> 4
        PlatformHomeDensity.ExpandedPortrait -> 6
        PlatformHomeDensity.ShortLandscape -> 6
        PlatformHomeDensity.ExpandedLandscape -> 10
    }
    val isShort = density == PlatformHomeDensity.ShortLandscape
    // 换口味加载期间沿用上一份的首数，展开行不会先消失再出现
    val countHolder = remember { intArrayOf(0) }
    if (!isStyleMode) {
        countHolder[0] = dailySongs.size
    } else if (songsState !is PlatformStyleSongsState.Loading) {
        countHolder[0] = (songsState as? PlatformStyleSongsState.Success)?.tracks?.size ?: 0
    }
    val totalCount = countHolder[0]
    // 与收起时的列表等高，切口味加载期间不跳
    val collapsedRows = collapsedCount / columns
    val minRowsHeight = DailyRowHeight * collapsedRows + DailyRowGap * (collapsedRows - 1)

    Column(modifier = modifier.fillMaxWidth()) {
        Row(
            modifier = Modifier.fillMaxWidth().padding(horizontal = edgePadding),
            verticalAlignment = Alignment.CenterVertically
        ) {
            if (isShort) {
                Row(
                    modifier = Modifier
                        .weight(1f)
                        .clickable(onClick = onOpenDaily),
                    verticalAlignment = Alignment.Bottom,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Text(
                        text = h.dailyRecommendTitle,
                        color = MelodiaColors.TextPrimary,
                        fontSize = 18.sp,
                        fontWeight = FontWeight.Bold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Text(
                        text = h.dailyDateWeekdayCount(today.monthValue, today.dayOfMonth, weekdayLabel, dailySongs.size),
                        color = MelodiaColors.TextSecondary,
                        fontSize = 12.sp,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.padding(bottom = 1.dp)
                    )
                }
            } else {
                Column(
                    modifier = Modifier
                        .weight(1f)
                        .clickable(onClick = onOpenDaily)
                ) {
                    Text(
                        text = h.dailyRecommendTitle,
                        color = MelodiaColors.TextPrimary,
                        fontSize = 20.sp,
                        fontWeight = FontWeight.Bold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Text(
                        text = h.dailyDateWeekdayCount(today.monthValue, today.dayOfMonth, weekdayLabel, dailySongs.size),
                        color = MelodiaColors.TextSecondary,
                        fontSize = 13.sp,
                        maxLines = 1,
                        modifier = Modifier.padding(top = 2.dp)
                    )
                }
            }
            PlatformCirclePlayButton(
                contentDescription = h.playDailyRecommendDesc,
                onClick = { if (isStyleMode) onPlayStyleSong(0) else onPlayDailySong(0) },
                size = if (isShort) 36.dp else 44.dp,
                iconSize = if (isShort) 18.dp else 24.dp
            )
        }

        if (tags.isNotEmpty()) {
            val tabLabels = remember(tags, h) { listOf(h.dailyForYouToday) + tags.map { it.name } }
            val selectedIndex = remember(tags, selectedTagId) {
                if (selectedTagId == null) 0 else (tags.indexOfFirst { it.id == selectedTagId } + 1).coerceAtLeast(0)
            }
            UnderlineTabRow(
                items = tabLabels,
                selectedIndex = selectedIndex,
                onSelected = { idx ->
                    if (idx == 0) onSelectStyleTag(null) else tags.getOrNull(idx - 1)?.let { onSelectStyleTag(it.id) }
                },
                contentPadding = PaddingValues(horizontal = edgePadding, vertical = 6.dp)
            )
        }

        Box(modifier = Modifier.fillMaxWidth().heightIn(min = minRowsHeight).padding(horizontal = edgePadding)) {
            PlatformContentSwitch(
                targetState = KugouDailyPane(selectedTagId, songsState, expandState),
                contentKey = { if (it.tagId != null) it.tagId to it.songsState::class else null },
                modifier = Modifier.fillMaxWidth()
            ) { pane ->
                val style = pane.tagId != null
                val state = pane.songsState
                when {
                    style && state is PlatformStyleSongsState.Loading -> Box(
                        modifier = Modifier.fillMaxWidth().heightIn(min = minRowsHeight),
                        contentAlignment = Alignment.Center
                    ) {
                        CircularProgressIndicator(
                            color = MelodiaColors.Accent,
                            strokeWidth = 2.dp,
                            modifier = Modifier.size(24.dp)
                        )
                    }
                    style && state is PlatformStyleSongsState.Error -> Column(
                        modifier = Modifier.fillMaxWidth().heightIn(min = minRowsHeight),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.Center
                    ) {
                        Text(
                            text = state.message,
                            color = MelodiaColors.TextSecondary,
                            fontSize = 13.sp,
                            textAlign = TextAlign.Center
                        )
                        Spacer(Modifier.height(10.dp))
                        MelodiaButton(onClick = onRetryStyle) {
                            Text(S.common.retry)
                        }
                    }
                    style -> {
                        val tracks = (state as? PlatformStyleSongsState.Success)?.tracks.orEmpty()
                        if (tracks.isEmpty()) {
                            Box(
                                modifier = Modifier.fillMaxWidth().heightIn(min = minRowsHeight),
                                contentAlignment = Alignment.Center
                            ) {
                                Text(text = h.emptyContent, color = MelodiaColors.TextSecondary, fontSize = 13.sp)
                            }
                        } else {
                            val allItems = tracks.map { UnifiedDailySong(track = it) }
                            KugouExpandableSongGrid(
                                items = allItems,
                                collapsedCount = collapsedCount,
                                columns = columns,
                                expandState = pane.expandState,
                                showSubReason = density != PlatformHomeDensity.Compact,
                                onPlay = onPlayStyleSong
                            )
                        }
                    }
                    else -> {
                        if (dailySongs.isEmpty()) {
                            Box(
                                modifier = Modifier.fillMaxWidth().heightIn(min = minRowsHeight),
                                contentAlignment = Alignment.Center
                            ) {
                                Text(text = h.toastDailyNoSongs, color = MelodiaColors.TextSecondary, fontSize = 13.sp)
                            }
                        } else {
                            KugouExpandableSongGrid(
                                items = dailySongs,
                                collapsedCount = collapsedCount,
                                columns = columns,
                                expandState = pane.expandState,
                                showSubReason = density != PlatformHomeDensity.Compact,
                                onPlay = onPlayDailySong
                            )
                        }
                    }
                }
            }
        }

        if (totalCount > collapsedCount) {
            PlatformMoreRow(
                text = if (expanded) h.collapse else h.expandAllSongs(totalCount),
                onClick = onToggleExpanded,
                modifier = Modifier.padding(horizontal = edgePadding),
                contentAlignment = Alignment.CenterStart
            )
        }
    }
}

@Composable
private fun KugouExpandableSongGrid(
    items: List<UnifiedDailySong>,
    collapsedCount: Int,
    columns: Int,
    expandState: MutableTransitionState<Boolean>,
    showSubReason: Boolean,
    onPlay: (Int) -> Unit
) {
    val head = items.take(collapsedCount)
    val tail = items.drop(collapsedCount)
    Column(modifier = Modifier.fillMaxWidth()) {
        PlatformColumnGrid(
            items = head,
            columns = columns,
            horizontalSpacing = 12.dp,
            verticalSpacing = DailyRowGap
        ) { idx, item, itemMod ->
            KugouDailySongRow(
                item = item,
                showSubReason = showSubReason,
                onClick = { onPlay(idx) },
                modifier = itemMod.homeReflowBounds()
            )
        }
        if (tail.isNotEmpty()) {
            PlatformExpandable(state = expandState) {
                // 间距放在折叠层内，收起后不留空隙；折叠项不挂 homeReflowBounds，避免与高度动画叠两次位移
                PlatformColumnGrid(
                    items = tail,
                    columns = columns,
                    horizontalSpacing = 12.dp,
                    verticalSpacing = DailyRowGap,
                    modifier = Modifier.padding(top = DailyRowGap)
                ) { idx, item, itemMod ->
                    KugouDailySongRow(
                        item = item,
                        showSubReason = showSubReason,
                        onClick = { onPlay(idx + collapsedCount) },
                        modifier = itemMod
                    )
                }
            }
        }
    }
}

@Composable
private fun KugouDailySongRow(
    item: UnifiedDailySong,
    showSubReason: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val track: UnifiedTrack = item.track
    Row(
        modifier = modifier
            .fillMaxWidth()
            .heightIn(min = DailyRowHeight)
            .clip(RoundedCornerShape(8.dp))
            .clickable(onClick = onClick)
            .padding(vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        PlatformCoverImage(
            url = track.coverUrl,
            contentDescription = track.name,
            modifier = Modifier.size(48.dp),
            cornerRadius = 6.dp,
            sizeParam = "200y200"
        )
        Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(
                text = track.name,
                color = MelodiaColors.TextPrimary,
                fontSize = 15.sp,
                fontWeight = FontWeight.Medium,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Text(
                text = item.subtitle(withSubReason = showSubReason),
                color = MelodiaColors.TextSecondary,
                fontSize = 13.sp,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}
