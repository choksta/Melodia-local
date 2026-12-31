package com.lin0721.linmusic.feature.home.ui.platform

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Text
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.LookaheadScope
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.lin0721.linmusic.LocalBottomOverlayInset
import com.lin0721.linmusic.core.i18n.S
import com.lin0721.linmusic.core.platform.UnifiedPlaylist
import com.lin0721.linmusic.core.platform.repository.UnifiedDailySong
import com.lin0721.linmusic.core.source.MusicPlatform
import com.lin0721.linmusic.core.ui.components.MelodiaButton
import com.lin0721.linmusic.core.ui.theme.InfoCardRadius
import com.lin0721.linmusic.core.ui.theme.LocalUiMotion
import com.lin0721.linmusic.core.ui.theme.MelodiaColors
import com.lin0721.linmusic.core.ui.theme.RadiusCompact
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
import kotlinx.coroutines.launch
import java.time.LocalDate

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun PlatformQqRecommendPage(
    uiState: HomeUiState,
    recentItems: List<HomeSectionCard>,
    isLoggedIn: Boolean,
    isRefreshing: Boolean,
    fmState: PlatformPersonalFmUiState,
    listState: LazyListState,
    onRefresh: () -> Unit,
    onRetry: () -> Unit,
    onLoadMorePlaylists: () -> Unit,
    onOpenDaily: () -> Unit,
    onPlayDailySong: (Int) -> Unit,
    onPlaylistClick: (UnifiedPlaylist) -> Unit,
    onRecentCardClick: (HomeSectionCard) -> Unit,
    onOpenLogin: () -> Unit,
    onFmPlayOrToggle: () -> Unit,
    modifier: Modifier = Modifier
) {
    val density = rememberPlatformHomeDensity()
    val motion = LocalUiMotion.current
    val scope = rememberCoroutineScope()
    var dailyExpanded by rememberSaveable("QQ") { mutableStateOf(false) }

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
                            val platformState = feed.platformState(MusicPlatform.QQ)
                            val dailySongs = platformState?.dailySongs.orEmpty()
                            val playlists = platformState?.playlists.orEmpty()
                            val hasMorePlaylists = platformState?.hasMore == true

                            item(key = "qq_daily") {
                                QqDailyPanel(
                                    density = density,
                                    isLoggedIn = isLoggedIn,
                                    dailySongs = dailySongs,
                                    expanded = dailyExpanded,
                                    onToggleExpanded = toggleDailyExpanded,
                                    onOpenDaily = onOpenDaily,
                                    onPlayAll = { onPlayDailySong(0) },
                                    onPlaySong = onPlayDailySong,
                                    onLoginClick = onOpenLogin,
                                    onRetry = onRetry
                                )
                            }
                            if (isLoggedIn) {
                                item(key = "qq_guess_you_like") {
                                    QqGuessYouLikeBar(
                                        state = fmState,
                                        fallbackCoverUrls = dailySongs.map { it.track.coverUrl }.filter { it.isNotBlank() }.take(3),
                                        onPlayOrToggle = onFmPlayOrToggle,
                                        modifier = Modifier.padding(horizontal = HomeEdgePadding)
                                    )
                                }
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
private fun QqDailyPanel(
    density: PlatformHomeDensity,
    isLoggedIn: Boolean,
    dailySongs: List<UnifiedDailySong>,
    expanded: Boolean,
    onToggleExpanded: () -> Unit,
    onOpenDaily: () -> Unit,
    onPlayAll: () -> Unit,
    onPlaySong: (Int) -> Unit,
    onLoginClick: () -> Unit,
    onRetry: () -> Unit
) {
    val h = S.home
    val today = remember(dailySongs) { LocalDate.now() }
    val weekdayLabel = h.weekdayShort(today.dayOfWeek.value)
    val columns = when (density) {
        PlatformHomeDensity.Compact -> 3
        PlatformHomeDensity.ExpandedPortrait -> 5
        PlatformHomeDensity.ExpandedLandscape, PlatformHomeDensity.ShortLandscape -> 6
    }
    val collapsedCount = if (density == PlatformHomeDensity.ShortLandscape) columns else columns * 2
    val isShort = density == PlatformHomeDensity.ShortLandscape
    val subtitle = if (!isLoggedIn) {
        h.qqDailyLoginPrompt
    } else {
        h.dailyDateWeekdayCount(today.monthValue, today.dayOfMonth, weekdayLabel, dailySongs.size)
    }

    val panelModifier = Modifier
        .fillMaxWidth()
        .padding(horizontal = HomeEdgePadding)

    if (density == PlatformHomeDensity.ExpandedLandscape) {
        Row(
            modifier = panelModifier,
            horizontalArrangement = Arrangement.spacedBy(24.dp),
            verticalAlignment = Alignment.Top
        ) {
            Column(modifier = Modifier.width(172.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text(
                    text = today.dayOfMonth.toString(),
                    color = MelodiaColors.Accent,
                    fontSize = 120.sp,
                    fontWeight = FontWeight.Black,
                    lineHeight = 112.sp
                )
                Column(modifier = Modifier.clickable(enabled = isLoggedIn, onClick = onOpenDaily)) {
                    Text(
                        text = h.dailyRecommendTitle,
                        color = MelodiaColors.TextPrimary,
                        fontSize = 32.sp,
                        fontWeight = FontWeight.Bold,
                        maxLines = 1
                    )
                    Text(
                        text = subtitle,
                        color = MelodiaColors.TextSecondary,
                        fontSize = 13.sp,
                        modifier = Modifier.padding(top = 2.dp)
                    )
                }
                Spacer(Modifier.height(6.dp))
                MelodiaButton(onClick = if (isLoggedIn) onPlayAll else onLoginClick) {
                    Text(if (isLoggedIn) h.playAll else h.goToLogin)
                }
            }
            Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                QqDailyCoverWall(
                    isLoggedIn = isLoggedIn,
                    columns = columns,
                    collapsedCount = collapsedCount,
                    dailySongs = dailySongs,
                    expanded = expanded,
                    onToggleExpanded = onToggleExpanded,
                    onPlaySong = onPlaySong,
                    onRetry = onRetry
                )
            }
        }
    } else if (isShort) {
        Column(modifier = panelModifier, verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Row(
                    modifier = Modifier
                        .weight(1f)
                        .clickable(enabled = isLoggedIn, onClick = onOpenDaily),
                    verticalAlignment = Alignment.Bottom,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Text(
                        text = today.dayOfMonth.toString(),
                        color = MelodiaColors.Accent,
                        fontSize = 34.sp,
                        fontWeight = FontWeight.Black,
                        lineHeight = 32.sp
                    )
                    Text(
                        text = h.dailyRecommendTitle,
                        color = MelodiaColors.TextPrimary,
                        fontSize = 20.sp,
                        fontWeight = FontWeight.Bold,
                        maxLines = 1,
                        modifier = Modifier.padding(bottom = 2.dp)
                    )
                    Text(
                        text = subtitle,
                        color = MelodiaColors.TextSecondary,
                        fontSize = 12.sp,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.padding(bottom = 3.dp)
                    )
                }
                if (isLoggedIn) {
                    PlatformCirclePlayButton(
                        contentDescription = h.playDailyRecommendDesc,
                        onClick = onPlayAll,
                        size = 38.dp,
                        iconSize = 20.dp
                    )
                } else {
                    MelodiaButton(onClick = onLoginClick) {
                        Text(h.goToLogin)
                    }
                }
            }
            QqDailyCoverWall(
                isLoggedIn = isLoggedIn,
                columns = columns,
                collapsedCount = collapsedCount,
                dailySongs = dailySongs,
                expanded = expanded,
                onToggleExpanded = onToggleExpanded,
                onPlaySong = onPlaySong,
                onRetry = onRetry
            )
        }
    } else {
        Column(modifier = panelModifier, verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(14.dp)
            ) {
                Text(
                    text = today.dayOfMonth.toString(),
                    color = MelodiaColors.Accent,
                    fontSize = 92.sp,
                    fontWeight = FontWeight.Black,
                    lineHeight = 86.sp
                )
                Column(
                    modifier = Modifier
                        .weight(1f)
                        .clickable(enabled = isLoggedIn, onClick = onOpenDaily)
                ) {
                    Text(
                        text = h.dailyRecommendTitle,
                        color = MelodiaColors.TextPrimary,
                        fontSize = if (density == PlatformHomeDensity.Compact) 26.sp else 32.sp,
                        fontWeight = FontWeight.Bold,
                        maxLines = 1
                    )
                    Text(
                        text = subtitle,
                        color = MelodiaColors.TextSecondary,
                        fontSize = 13.sp,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                if (isLoggedIn) {
                    PlatformCirclePlayButton(
                        contentDescription = h.playDailyRecommendDesc,
                        onClick = onPlayAll,
                        size = 44.dp,
                        iconSize = 22.dp
                    )
                } else {
                    MelodiaButton(onClick = onLoginClick) {
                        Text(h.goToLogin)
                    }
                }
            }
            QqDailyCoverWall(
                isLoggedIn = isLoggedIn,
                columns = columns,
                collapsedCount = collapsedCount,
                dailySongs = dailySongs,
                expanded = expanded,
                onToggleExpanded = onToggleExpanded,
                onPlaySong = onPlaySong,
                onRetry = onRetry
            )
        }
    }
}

@Composable
private fun QqDailyCoverWall(
    isLoggedIn: Boolean,
    columns: Int,
    collapsedCount: Int,
    dailySongs: List<UnifiedDailySong>,
    expanded: Boolean,
    onToggleExpanded: () -> Unit,
    onPlaySong: (Int) -> Unit,
    onRetry: () -> Unit
) {
    val h = S.home
    if (!isLoggedIn) {
        // 横屏左侧大字和登录键有两行封面高
        val wide = rememberPlatformHomeDensity() == PlatformHomeDensity.ExpandedLandscape
        PlatformColumnGrid(
            items = List(if (wide) collapsedCount else columns) { it },
            columns = columns,
            horizontalSpacing = 10.dp,
            verticalSpacing = 10.dp
        ) { _, _, itemMod ->
            Box(
                modifier = itemMod
                    .aspectRatio(1f)
                    .clip(RoundedCornerShape(RadiusCompact))
                    .background(MelodiaColors.Overlay.copy(alpha = 0.08f))
                    .homeReflowBounds()
            )
        }
        return
    }
    if (dailySongs.isEmpty()) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(InfoCardRadius))
                .background(MelodiaColors.Overlay.copy(alpha = 0.06f))
                .padding(vertical = 28.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Text(text = h.emptyContent, color = MelodiaColors.TextSecondary, fontSize = 13.sp)
            MelodiaButton(onClick = onRetry) {
                Text(S.common.retry)
            }
        }
        return
    }
    val expandState = rememberExpandState(expanded)
    val head = dailySongs.take(collapsedCount)
    val tail = dailySongs.drop(collapsedCount)
    Column(modifier = Modifier.fillMaxWidth()) {
        PlatformColumnGrid(
            items = head,
            columns = columns,
            horizontalSpacing = 10.dp,
            verticalSpacing = 12.dp
        ) { index, item, itemMod ->
            QqDailySongTile(
                item = item,
                onClick = { onPlaySong(index) },
                modifier = itemMod.homeReflowBounds()
            )
        }
        if (tail.isNotEmpty()) {
            PlatformExpandable(state = expandState) {
                PlatformColumnGrid(
                    items = tail,
                    columns = columns,
                    horizontalSpacing = 10.dp,
                    verticalSpacing = 12.dp,
                    modifier = Modifier.padding(top = 12.dp)
                ) { index, item, itemMod ->
                    QqDailySongTile(
                        item = item,
                        onClick = { onPlaySong(index + collapsedCount) },
                        modifier = itemMod
                    )
                }
            }
        }
    }
    if (dailySongs.size > collapsedCount) {
        PlatformMoreRow(
            text = if (expanded) h.collapse else h.expandAllSongs(dailySongs.size),
            onClick = onToggleExpanded
        )
    }
}

@Composable
private fun QqDailySongTile(
    item: UnifiedDailySong,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    Column(modifier = modifier.clickable(onClick = onClick)) {
        PlatformCoverImage(
            url = item.track.coverUrl,
            contentDescription = item.track.name,
            modifier = Modifier.fillMaxWidth().aspectRatio(1f),
            cornerRadius = RadiusCompact,
            sizeParam = "300y300"
        )
        Text(
            text = item.track.name,
            color = MelodiaColors.TextPrimary,
            fontSize = 13.sp,
            fontWeight = FontWeight.Medium,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.padding(top = 5.dp)
        )
        Text(
            text = item.track.artistNames,
            color = MelodiaColors.TextSecondary,
            fontSize = 11.5.sp,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
    }
}
