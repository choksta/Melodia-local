package com.lin0721.linmusic.feature.home.ui.platform

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Text
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.LookaheadScope
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.lin0721.linmusic.LocalBottomOverlayInset
import com.lin0721.linmusic.core.i18n.S
import com.lin0721.linmusic.core.platform.PlatformMessages
import com.lin0721.linmusic.core.platform.UnifiedTrack
import com.lin0721.linmusic.core.platform.repository.RankTrend
import com.lin0721.linmusic.core.platform.repository.UnifiedRank
import com.lin0721.linmusic.core.platform.repository.UnifiedRankTrend
import com.lin0721.linmusic.core.source.MusicPlatform
import com.lin0721.linmusic.core.ui.components.EmptyState
import com.lin0721.linmusic.core.ui.components.MelodiaButton
import com.lin0721.linmusic.core.ui.icons.Leaderboard
import com.lin0721.linmusic.core.ui.icons.MelodiaIcons
import com.lin0721.linmusic.core.ui.interaction.pressable
import com.lin0721.linmusic.core.ui.theme.InfoCardRadius
import com.lin0721.linmusic.core.ui.theme.MelodiaColors
import com.lin0721.linmusic.core.ui.theme.MelodiaPress
import com.lin0721.linmusic.core.ui.theme.RadiusCompact
import com.lin0721.linmusic.feature.home.ui.ErrorContent
import com.lin0721.linmusic.feature.home.ui.HomeEdgePadding
import com.lin0721.linmusic.feature.home.ui.HomeSectionSpacing
import com.lin0721.linmusic.feature.home.ui.LoadingIndicator
import com.lin0721.linmusic.feature.home.ui.LocalHomeLookaheadScope
import com.lin0721.linmusic.feature.home.ui.homeReflowBounds
import com.lin0721.linmusic.feature.music.ui.PlatformFeaturedRank
import com.lin0721.linmusic.feature.music.ui.PlatformRankDetailState
import com.lin0721.linmusic.feature.music.ui.PlatformRankGroup
import com.lin0721.linmusic.feature.music.ui.PlatformRankUiState

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun PlatformQqRankPage(
    uiState: PlatformRankUiState,
    listState: LazyListState,
    isRefreshing: Boolean,
    onRefresh: () -> Unit,
    onRetry: () -> Unit,
    onSelectGroup: (Int) -> Unit,
    onSelectFeatured: (Long) -> Unit,
    onRetryFeatured: () -> Unit,
    onOpenRank: (UnifiedRank) -> Unit,
    onPlayRank: (UnifiedRank, Int) -> Unit,
    modifier: Modifier = Modifier
) {
    val density = rememberPlatformHomeDensity()

    PullToRefreshBox(
        isRefreshing = isRefreshing && uiState !is PlatformRankUiState.Loading,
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
                        PlatformRankUiState.Loading -> item(key = "loading") { LoadingIndicator() }
                        PlatformRankUiState.Disabled -> item(key = "disabled") {
                            EmptyState(
                                icon = MelodiaIcons.Leaderboard,
                                title = PlatformMessages.searchDisabledError(MusicPlatform.QQ)
                            )
                        }
                        PlatformRankUiState.Empty -> item(key = "empty") {
                            EmptyState(icon = MelodiaIcons.Leaderboard, title = S.home.emptyContent)
                        }
                        is PlatformRankUiState.Error -> item(key = "error") {
                            ErrorContent(message = uiState.message, onRetry = onRetry)
                        }
                        is PlatformRankUiState.Success -> {
                            val featured = uiState.featured
                            if (featured != null) {
                                item(key = "qq_featured_rank") {
                                    QqFeaturedRankSection(
                                        density = density,
                                        featured = featured,
                                        onSelectFeatured = onSelectFeatured,
                                        onRetryFeatured = onRetryFeatured,
                                        onOpenRank = onOpenRank,
                                        onPlayRank = onPlayRank
                                    )
                                }
                            }
                            if (uiState.groups.isNotEmpty()) {
                                item(key = "qq_other_ranks") {
                                    QqOtherRankGroupsSection(
                                        density = density,
                                        groups = uiState.groups,
                                        selectedGroupKey = uiState.selectedGroupKey,
                                        onSelectGroup = onSelectGroup,
                                        onOpenRank = onOpenRank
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

@Composable
private fun QqFeaturedRankSection(
    density: PlatformHomeDensity,
    featured: PlatformFeaturedRank,
    onSelectFeatured: (Long) -> Unit,
    onRetryFeatured: () -> Unit,
    onOpenRank: (UnifiedRank) -> Unit,
    onPlayRank: (UnifiedRank, Int) -> Unit
) {
    val h = S.home
    val selectedIndex = featured.ranks.indexOfFirst { it.rawRankId == featured.selectedRankId }.coerceAtLeast(0)
    val selectedRank = featured.ranks.getOrNull(selectedIndex) ?: return

    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        PlatformSectionTabRow(
            items = featured.ranks.map { it.name },
            selectedIndex = selectedIndex,
            onSelected = { idx -> featured.ranks.getOrNull(idx)?.let { onSelectFeatured(it.rawRankId) } },
            fontSizeSp = if (density == PlatformHomeDensity.Compact) 18f else 22f
        )

        val detailSuccess = featured.detail as? PlatformRankDetailState.Success
        val totalSongCount = detailSuccess?.page?.totalCount ?: 0
        // 优先用详情返回的更新说明（如「12首歌新上榜」），缺省回退列表字段
        val updateInfo = detailSuccess?.page?.rank?.updateFrequency?.ifBlank { selectedRank.updateFrequency }
            ?: selectedRank.updateFrequency
        val playCount = detailSuccess?.page?.rank?.playCount?.takeIf { it > 0L } ?: selectedRank.playCount
        val metaParts = buildList {
            if (updateInfo.isNotBlank()) add(updateInfo)
            if (playCount > 0L) add(h.playCountLabel(S.search.formatCompactCount(playCount)))
        }
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = HomeEdgePadding),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Text(
                text = metaParts.joinToString("  "),
                color = MelodiaColors.TextSecondary,
                fontSize = 13.sp,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f)
            )
            if (density != PlatformHomeDensity.Compact && totalSongCount > 0) {
                Text(
                    text = h.fullRankSongCount(totalSongCount),
                    color = MelodiaColors.TextSecondary,
                    fontSize = 13.sp,
                    modifier = Modifier.clickable { onOpenRank(selectedRank) }
                )
            }
            if (density == PlatformHomeDensity.Compact) {
                PlatformCirclePlayButton(
                    contentDescription = h.playAll,
                    onClick = { onPlayRank(selectedRank, 0) },
                    size = 42.dp,
                    iconSize = 20.dp
                )
            } else {
                MelodiaButton(onClick = { onPlayRank(selectedRank, 0) }) {
                    Text(h.playAll)
                }
            }
        }

        Box(modifier = Modifier.fillMaxWidth().padding(horizontal = HomeEdgePadding)) {
            PlatformContentSwitch(
                targetState = featured.selectedRankId to featured.detail,
                contentKey = { (rankId, detail) -> rankId to detail::class },
                isLoading = { (_, detail) -> detail is PlatformRankDetailState.Loading },
                modifier = Modifier.fillMaxWidth()
            ) { (_, detail) ->
                when (detail) {
                    PlatformRankDetailState.Loading -> Box(
                        modifier = Modifier.fillMaxWidth().height(220.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        CircularProgressIndicator(
                            color = MelodiaColors.Accent,
                            strokeWidth = 2.dp,
                            modifier = Modifier.size(26.dp)
                        )
                    }
                    is PlatformRankDetailState.Error -> Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(InfoCardRadius))
                            .background(MelodiaColors.Overlay.copy(alpha = 0.06f))
                            .padding(vertical = 32.dp, horizontal = 16.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Text(text = detail.message, color = MelodiaColors.TextSecondary, fontSize = 13.sp, textAlign = TextAlign.Center)
                        MelodiaButton(onClick = onRetryFeatured) { Text(S.common.retry) }
                    }
                    is PlatformRankDetailState.Success -> {
                        val tracks = detail.page.tracks.take(9)
                        if (tracks.isEmpty()) {
                            Box(
                                modifier = Modifier.fillMaxWidth().height(160.dp),
                                contentAlignment = Alignment.Center
                            ) {
                                Text(text = h.toastToplistEmpty, color = MelodiaColors.TextSecondary, fontSize = 13.sp)
                            }
                        } else {
                            val firstTrack = tracks.first()
                            val restTracks = tracks.drop(1)
                            val trends = detail.page.trends
                            val maxMagnitude = remember(restTracks, trends) {
                                restTracks.maxOfOrNull { trendMagnitude(trends[it.id]) } ?: 0f
                            }

                            if (density == PlatformHomeDensity.Compact) {
                                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                    QqCompactFirstCard(
                                        track = firstTrack,
                                        trend = trends[firstTrack.id],
                                        onClick = { onPlayRank(selectedRank, 0) }
                                    )
                                    restTracks.forEachIndexed { idx, track ->
                                        QqRankTrackRow(
                                            rankNumber = idx + 2,
                                            track = track,
                                            trend = trends[track.id],
                                            maxMagnitude = maxMagnitude,
                                            onClick = { onPlayRank(selectedRank, idx + 1) }
                                        )
                                    }
                                    if (totalSongCount > tracks.size) {
                                        PlatformMoreRow(text = h.fullRankSongCount(totalSongCount), onClick = { onOpenRank(selectedRank) })
                                    }
                                }
                            } else {
                                val listColumns = if (density == PlatformHomeDensity.ExpandedLandscape || density == PlatformHomeDensity.ShortLandscape) 2 else 1
                                val firstCardWidth = when (density) {
                                    PlatformHomeDensity.ShortLandscape -> 160.dp
                                    PlatformHomeDensity.ExpandedLandscape -> 264.dp
                                    else -> 228.dp
                                }
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.spacedBy(16.dp),
                                    verticalAlignment = Alignment.Top
                                ) {
                                    QqExpandedFirstCard(
                                        track = firstTrack,
                                        trend = trends[firstTrack.id],
                                        onClick = { onPlayRank(selectedRank, 0) },
                                        modifier = Modifier
                                            .width(firstCardWidth)
                                            .homeReflowBounds()
                                    )
                                    PlatformColumnGrid(
                                        items = restTracks,
                                        columns = listColumns,
                                        horizontalSpacing = 12.dp,
                                        verticalSpacing = 4.dp,
                                        modifier = Modifier.weight(1f)
                                    ) { idx, track, itemMod ->
                                        QqRankTrackRow(
                                            rankNumber = idx + 2,
                                            track = track,
                                            trend = trends[track.id],
                                            maxMagnitude = maxMagnitude,
                                            onClick = { onPlayRank(selectedRank, idx + 1) },
                                            modifier = itemMod.homeReflowBounds()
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

// 手机版第一名：左大号数字、歌名、歌手、涨幅，右 168dp 封面
@Composable
private fun QqCompactFirstCard(
    track: UnifiedTrack,
    trend: UnifiedRankTrend?,
    onClick: () -> Unit
) {
    val trendText = trend?.let { formatTrendLabel(it) }.orEmpty()
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .pressable(MelodiaPress.Card, onClick = onClick)
            .padding(vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text(
                text = "1",
                color = MelodiaColors.Accent,
                fontSize = 64.sp,
                fontWeight = FontWeight.Black,
                lineHeight = 60.sp
            )
            Text(
                text = track.name,
                color = MelodiaColors.TextPrimary,
                fontSize = 20.sp,
                fontWeight = FontWeight.Bold,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis
            )
            Text(
                text = track.artistNames,
                color = MelodiaColors.TextSecondary,
                fontSize = 13.5.sp,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            if (trendText.isNotBlank()) {
                Text(
                    text = trendText,
                    color = MelodiaColors.AccentText,
                    fontSize = 13.sp,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1
                )
            }
        }
        PlatformCoverImage(
            url = track.coverUrl,
            contentDescription = track.name,
            modifier = Modifier.size(168.dp),
            cornerRadius = InfoCardRadius,
            sizeParam = "500y500"
        )
    }
}

// 平板版第一名：封面在上，大号数字压住封面左下角
@Composable
private fun QqExpandedFirstCard(
    track: UnifiedTrack,
    trend: UnifiedRankTrend?,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val trendText = trend?.let { formatTrendLabel(it) }.orEmpty()
    Column(
        modifier = modifier
            .pressable(MelodiaPress.Card, onClick = onClick),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .aspectRatio(1f)
                .clip(RoundedCornerShape(InfoCardRadius))
        ) {
            PlatformCoverImage(
                url = track.coverUrl,
                contentDescription = track.name,
                modifier = Modifier.fillMaxSize(),
                cornerRadius = InfoCardRadius,
                sizeParam = "500y500"
            )
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(
                        Brush.verticalGradient(
                            0.55f to Color.Transparent,
                            1f to Color.Black.copy(alpha = 0.65f)
                        )
                    )
            )
            Text(
                text = "1",
                color = MelodiaColors.Accent,
                fontSize = 84.sp,
                fontWeight = FontWeight.Black,
                lineHeight = 76.sp,
                modifier = Modifier
                    .align(Alignment.BottomStart)
                    .padding(start = 12.dp, bottom = 6.dp)
            )
        }
        Text(
            text = track.name,
            color = MelodiaColors.TextPrimary,
            fontSize = 18.sp,
            fontWeight = FontWeight.Bold,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Text(
                text = track.artistNames,
                color = MelodiaColors.TextSecondary,
                fontSize = 13.sp,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f)
            )
            if (trendText.isNotBlank()) {
                Text(
                    text = trendText,
                    color = MelodiaColors.AccentText,
                    fontSize = 12.5.sp,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1
                )
            }
        }
    }
}

// 第 2 到 9 名：行本身无卡片底色，底色条宽度按涨幅相对第一档比例变化，无涨幅数值时不画
@Composable
private fun QqRankTrackRow(
    rankNumber: Int,
    track: UnifiedTrack,
    trend: UnifiedRankTrend?,
    maxMagnitude: Float,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val magnitude = trendMagnitude(trend)
    val barFraction = if (maxMagnitude > 0f && magnitude > 0f) (magnitude / maxMagnitude).coerceIn(0f, 1f) else 0f
    val trendLabel = trend?.let { formatTrendLabel(it) }.orEmpty()
    val trendColor = when (trend?.trend) {
        RankTrend.UP, RankTrend.SURGE, RankTrend.NEW -> MelodiaColors.AccentText
        else -> MelodiaColors.TextSecondary
    }
    Box(
        modifier = modifier
            .fillMaxWidth()
            .heightIn(min = 60.dp)
            .clip(RoundedCornerShape(RadiusCompact))
            .clickable(onClick = onClick)
    ) {
        if (barFraction > 0f) {
            Box(Modifier.matchParentSize()) {
                Box(
                    Modifier
                        .fillMaxHeight()
                        .fillMaxWidth(barFraction)
                        .background(MelodiaColors.Accent.copy(alpha = 0.14f))
                )
            }
        }
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 8.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Text(
                text = rankNumber.toString(),
                color = MelodiaColors.TextPrimary,
                fontSize = 20.sp,
                fontWeight = FontWeight.Bold,
                modifier = Modifier.width(22.dp),
                textAlign = TextAlign.Center
            )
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
                    text = track.artistNames,
                    color = MelodiaColors.TextSecondary,
                    fontSize = 13.sp,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
            if (trendLabel.isNotBlank()) {
                Text(
                    text = trendLabel,
                    color = trendColor,
                    fontSize = 12.5.sp,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1
                )
            }
        }
    }
}

@Composable
private fun QqOtherRankGroupsSection(
    density: PlatformHomeDensity,
    groups: List<PlatformRankGroup>,
    selectedGroupKey: Int,
    onSelectGroup: (Int) -> Unit,
    onOpenRank: (UnifiedRank) -> Unit
) {
    val h = S.home
    if (density == PlatformHomeDensity.ExpandedLandscape || density == PlatformHomeDensity.ShortLandscape) {
        val shownGroups = groups.take(3)
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = HomeEdgePadding),
            horizontalArrangement = Arrangement.spacedBy(18.dp),
            verticalAlignment = Alignment.Top
        ) {
            shownGroups.forEach { group ->
                Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = group.title(h),
                            color = MelodiaColors.TextPrimary,
                            fontSize = 17.sp,
                            fontWeight = FontWeight.Bold,
                            modifier = Modifier.weight(1f)
                        )
                        Text(
                            text = group.ranks.size.toString(),
                            color = MelodiaColors.TextSecondary,
                            fontSize = 12.sp
                        )
                    }
                    group.ranks.forEach { rank ->
                        QqCompactRankRow(rank = rank, onClick = { onOpenRank(rank) })
                    }
                }
            }
        }
    } else {
        val selectedIndex = groups.indexOfFirst { it.key == selectedGroupKey }.coerceAtLeast(0)
        val currentGroup = groups.getOrNull(selectedIndex) ?: return
        val columns = if (density == PlatformHomeDensity.ExpandedPortrait) 2 else 1
        Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically
            ) {
                PlatformSectionTabRow(
                    items = groups.map { it.title(h) },
                    selectedIndex = selectedIndex,
                    onSelected = { idx -> groups.getOrNull(idx)?.let { onSelectGroup(it.key) } },
                    fontSizeSp = 15f,
                    modifier = Modifier.weight(1f)
                )
                Text(
                    text = currentGroup.ranks.size.toString(),
                    color = MelodiaColors.TextSecondary,
                    fontSize = 12.sp,
                    modifier = Modifier.padding(end = HomeEdgePadding)
                )
            }
            PlatformContentSwitch(
                targetState = currentGroup,
                contentKey = { it.key },
                modifier = Modifier.fillMaxWidth()
            ) { group ->
                PlatformColumnGrid(
                    items = group.ranks,
                    columns = columns,
                    modifier = Modifier.padding(horizontal = HomeEdgePadding),
                    horizontalSpacing = 12.dp,
                    verticalSpacing = 8.dp
                ) { _, rank, itemMod ->
                    QqCompactRankRow(
                        rank = rank,
                        onClick = { onOpenRank(rank) },
                        modifier = itemMod.homeReflowBounds()
                    )
                }
            }
        }
    }
}

@Composable
private fun QqCompactRankRow(
    rank: UnifiedRank,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    Row(
        modifier = modifier
            .fillMaxWidth()
            .heightIn(min = 56.dp)
            .clip(RoundedCornerShape(8.dp))
            .clickable(onClick = onClick)
            .padding(vertical = 4.dp, horizontal = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        PlatformCoverImage(
            url = rank.coverUrl,
            contentDescription = rank.name,
            modifier = Modifier.size(48.dp),
            cornerRadius = 6.dp,
            sizeParam = "200y200"
        )
        Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(
                text = rank.name,
                color = MelodiaColors.TextPrimary,
                fontSize = 15.sp,
                fontWeight = FontWeight.SemiBold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            val firstTrack = rank.topTracks.firstOrNull()
            if (firstTrack != null) {
                Text(
                    text = buildAnnotatedString {
                        withStyle(SpanStyle(color = MelodiaColors.TextSecondary)) {
                            append("1. ")
                        }
                        append(formatRankSongText(firstTrack))
                    },
                    fontSize = 12.5.sp,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            } else {
                val firstSong = rank.topSongs.firstOrNull().orEmpty()
                if (firstSong.isNotBlank()) {
                    Text(
                        text = "1. $firstSong",
                        color = MelodiaColors.TextSecondary,
                        fontSize = 12.5.sp,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
        }
        if (rank.playCount > 0L) {
            Text(
                text = S.search.formatCompactCount(rank.playCount),
                color = MelodiaColors.TextSecondary,
                fontSize = 12.sp,
                maxLines = 1
            )
        }
    }
}

private fun trendMagnitude(trend: UnifiedRankTrend?): Float {
    if (trend == null) return 0f
    return when (trend.trend) {
        RankTrend.SURGE, RankTrend.UP -> trend.value.filter { it.isDigit() }.toFloatOrNull() ?: 0f
        else -> 0f
    }
}

@Composable
private fun formatTrendLabel(trend: UnifiedRankTrend): String {
    val h = S.home
    return when (trend.trend) {
        RankTrend.UP -> if (trend.value.isNotBlank()) "▲ ${trend.value}" else "▲"
        RankTrend.DOWN -> if (trend.value.isNotBlank()) "▼ ${trend.value}" else "▼"
        RankTrend.SAME -> h.rankTrendSame
        RankTrend.NEW -> h.rankTrendNew
        RankTrend.SURGE -> if (trend.value.isNotBlank()) "↑ ${trend.value}" else "↑"
    }
}
