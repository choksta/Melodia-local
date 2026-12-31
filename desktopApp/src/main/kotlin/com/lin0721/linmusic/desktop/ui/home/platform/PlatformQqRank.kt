package com.lin0721.linmusic.desktop.ui.home.platform

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.hoverable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsHoveredAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.layout
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.lin0721.linmusic.core.i18n.AppI18n
import com.lin0721.linmusic.core.i18n.S
import com.lin0721.linmusic.core.platform.UnifiedTrack
import com.lin0721.linmusic.core.platform.repository.RankTrend
import com.lin0721.linmusic.core.platform.repository.UnifiedRank
import com.lin0721.linmusic.core.platform.repository.UnifiedRankTrend
import com.lin0721.linmusic.desktop.ui.components.Cover
import com.lin0721.linmusic.desktop.ui.components.HoverScrollbarBox
import com.lin0721.linmusic.desktop.ui.search.RowContextMenu
import com.lin0721.linmusic.desktop.ui.theme.DesktopColors
import com.lin0721.linmusic.feature.music.ui.PlatformFeaturedRank
import com.lin0721.linmusic.feature.music.ui.PlatformRankDetailState
import com.lin0721.linmusic.feature.music.ui.PlatformRankGroup

private val TopOneOverlap = 36.dp

@Composable
internal fun QqRankContent(
    featured: PlatformFeaturedRank,
    otherGroups: List<PlatformRankGroup>,
    listState: LazyListState,
    onSelectFeatured: (Long) -> Unit,
    onRetryFeatured: () -> Unit,
    onOpenRank: (UnifiedRank) -> Unit,
    onPlayRank: (UnifiedRank, Int) -> Unit
) {
    val activeRank = remember(featured.ranks, featured.selectedRankId) {
        featured.ranks.firstOrNull { it.rawRankId == featured.selectedRankId } ?: featured.ranks.firstOrNull()
    }
    BoxWithConstraints(Modifier.fillMaxSize()) {
        val isWide = maxWidth >= PlatformWideBreakpoint
        val groupColumns = if (isWide) otherGroups.size.coerceIn(1, 3) else 1
        HoverScrollbarBox(listState) {
            LazyColumn(
                state = listState,
                modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(
                    start = PlatformHorizontalPadding,
                    end = PlatformHorizontalPadding,
                    top = 8.dp,
                    bottom = 28.dp
                ),
                verticalArrangement = Arrangement.spacedBy(22.dp)
            ) {
                item(key = "qq_featured_tabs") {
                    LazyRow(horizontalArrangement = Arrangement.spacedBy(20.dp)) {
                        items(featured.ranks, key = { it.rawRankId }) { rank ->
                            PlatformTabHeading(
                                text = rank.name,
                                selected = rank.rawRankId == activeRank?.rawRankId,
                                onClick = { onSelectFeatured(rank.rawRankId) },
                                fontSize = 18.sp
                            )
                        }
                    }
                }

                if (activeRank != null) {
                    item(key = "qq_featured_detail") {
                        QqFeaturedRankSection(
                            rank = activeRank,
                            detail = featured.detail,
                            isWide = isWide,
                            onRetry = onRetryFeatured,
                            onOpenRank = { onOpenRank(activeRank) },
                            onPlayTrack = { idx -> onPlayRank(activeRank, idx) },
                            onPlayAll = { onPlayRank(activeRank, 0) }
                        )
                    }
                }

                if (otherGroups.isNotEmpty()) {
                    item(key = "qq_other_groups") {
                        val groupRows = remember(otherGroups, groupColumns) { otherGroups.chunked(groupColumns) }
                        Column(verticalArrangement = Arrangement.spacedBy(20.dp)) {
                            groupRows.forEach { row ->
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.spacedBy(20.dp)
                                ) {
                                    row.forEach { group ->
                                        QqOtherRankGroupColumn(
                                            group = group,
                                            onOpenRank = onOpenRank,
                                            modifier = Modifier.weight(1f)
                                        )
                                    }
                                    repeat(groupColumns - row.size) { Spacer(Modifier.weight(1f)) }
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
    rank: UnifiedRank,
    detail: PlatformRankDetailState,
    isWide: Boolean,
    onRetry: () -> Unit,
    onOpenRank: () -> Unit,
    onPlayTrack: (Int) -> Unit,
    onPlayAll: () -> Unit
) {
    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        val detailSuccess = detail as? PlatformRankDetailState.Success
        val songCount = detailSuccess?.page?.totalCount ?: 0
        // 详情下发的 updateFrequency 带榜单更新摘要（如「12首歌新上榜」），优先使用详情值
        val infoUpdateText = detailSuccess?.page?.rank?.updateFrequency?.ifBlank { null }
            ?: rank.updateFrequency
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Row(
                modifier = Modifier.weight(1f),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                if (infoUpdateText.isNotBlank()) {
                    Text(infoUpdateText, color = DesktopColors.TextGray, fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
                if (rank.playCount > 0L) {
                    Text(formatCompactPlayCount(rank.playCount), color = DesktopColors.TextGray, fontSize = 12.sp, maxLines = 1)
                }
            }
            if (songCount > 0) {
                Text(
                    text = S.home.fullRankSongCount(songCount),
                    color = DesktopColors.TextGray,
                    fontSize = 12.sp,
                    modifier = Modifier.clickable(onClick = onOpenRank).padding(horizontal = 4.dp, vertical = 2.dp)
                )
            }
            PlatformActionPillButton(text = S.home.playAll, onClick = onPlayAll)
        }

        PlatformContentSwitch(
            targetState = rank.rawRankId to detail,
            contentKey = { (rankId, state) -> rankId to state::class },
            isLoading = { (_, state) -> state is PlatformRankDetailState.Loading }
        ) { (_, detailState) ->
            when (detailState) {
                PlatformRankDetailState.Loading -> Box(
                    Modifier.fillMaxWidth().height(240.dp),
                    contentAlignment = Alignment.Center
                ) {
                    CircularProgressIndicator(color = DesktopColors.Accent)
                }
                is PlatformRankDetailState.Error -> PlatformInlineError(detailState.message, onRetry)
                is PlatformRankDetailState.Success -> {
                    val tracks = detailState.page.tracks
                    if (tracks.isEmpty()) {
                        PlatformInlineEmpty(S.home.emptyContent)
                    } else {
                        val first = tracks.first()
                        val rest = remember(tracks) { tracks.drop(1).take(8) }
                        val trends = detailState.page.trends
                        val maxSurge = remember(rest, trends) {
                            rest.mapNotNull { track -> parseTrendMagnitude(trends[track.id]) }.maxOrNull()?.coerceAtLeast(1f) ?: 1f
                        }
                        if (isWide) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(18.dp),
                                verticalAlignment = Alignment.Top
                            ) {
                                QqTopOneWideCard(
                                    track = first,
                                    trend = trends[first.id],
                                    onPlay = { onPlayTrack(0) },
                                    modifier = Modifier.width(220.dp)
                                )
                                val col1 = rest.take(4)
                                val col2 = rest.drop(4)
                                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                    col1.forEachIndexed { idx, track ->
                                        QqRankTrackRow(
                                            rankNumber = idx + 2,
                                            track = track,
                                            trend = trends[track.id],
                                            maxSurge = maxSurge,
                                            onPlay = { onPlayTrack(idx + 1) }
                                        )
                                    }
                                }
                                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                    col2.forEachIndexed { idx, track ->
                                        QqRankTrackRow(
                                            rankNumber = idx + 6,
                                            track = track,
                                            trend = trends[track.id],
                                            maxSurge = maxSurge,
                                            onPlay = { onPlayTrack(idx + 5) }
                                        )
                                    }
                                }
                            }
                        } else {
                            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                QqTopOneNarrowCard(
                                    track = first,
                                    trend = trends[first.id],
                                    onPlay = { onPlayTrack(0) },
                                    modifier = Modifier.fillMaxWidth()
                                )
                                rest.forEachIndexed { idx, track ->
                                    QqRankTrackRow(
                                        rankNumber = idx + 2,
                                        track = track,
                                        trend = trends[track.id],
                                        maxSurge = maxSurge,
                                        onPlay = { onPlayTrack(idx + 1) }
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

// 宽版第一名：封面在上，大号「1」压住封面左下角，歌名歌手在数字右侧
@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun QqTopOneWideCard(
    track: UnifiedTrack,
    trend: UnifiedRankTrend?,
    onPlay: () -> Unit,
    modifier: Modifier = Modifier
) {
    val content: @Composable () -> Unit = {
        Column(
            modifier = modifier
                .clip(RoundedCornerShape(PlatformCardRadius))
                .combinedClickable(onClick = {}, onDoubleClick = onPlay)
        ) {
            Box(Modifier.fillMaxWidth().aspectRatio(1f).clickable(onClick = onPlay)) {
                Cover(track.coverUrl, 220.dp, shape = RoundedCornerShape(PlatformCardRadius), modifier = Modifier.fillMaxSize())
            }
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .layout { measurable, constraints ->
                        // 上移的同时收掉占位，避免下方留白
                        val overlap = TopOneOverlap.roundToPx()
                        val placeable = measurable.measure(constraints)
                        layout(placeable.width, (placeable.height - overlap).coerceAtLeast(0)) { placeable.place(0, -overlap) }
                    },
                verticalAlignment = Alignment.Bottom,
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                NumericBadgeText(
                    text = "1",
                    color = DesktopColors.Accent,
                    fontSize = 120.sp,
                    fontWeight = FontWeight.Black,
                    modifier = Modifier.padding(start = 2.dp)
                )
                Column(
                    modifier = Modifier.weight(1f).padding(bottom = 18.dp),
                    verticalArrangement = Arrangement.spacedBy(3.dp)
                ) {
                    Text(
                        text = track.name,
                        color = DesktopColors.TextPrimary,
                        fontSize = 15.sp,
                        fontWeight = FontWeight.Bold,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis
                    )
                    Text(
                        text = track.artistNames,
                        color = DesktopColors.TextGray,
                        fontSize = 12.sp,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    val trendLabel = formatTrendText(trend)
                    if (trendLabel.isNotBlank()) {
                        Text(trendLabel, color = DesktopColors.AccentText, fontSize = 11.sp, fontWeight = FontWeight.SemiBold)
                    }
                }
            }
        }
    }
    RowContextMenu(
        modifier = modifier,
        menu = { dismiss -> PlatformTrackMenuItems(track, onPlay, dismiss) },
        content = content
    )
}

// 窄版第一名：左侧数字与文字，右侧封面
@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun QqTopOneNarrowCard(
    track: UnifiedTrack,
    trend: UnifiedRankTrend?,
    onPlay: () -> Unit,
    modifier: Modifier = Modifier
) {
    val content: @Composable () -> Unit = {
        Row(
            modifier = modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(PlatformCardRadius))
                .combinedClickable(onClick = {}, onDoubleClick = onPlay)
                .padding(vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                NumericBadgeText(
                    text = "1",
                    color = DesktopColors.Accent,
                    fontSize = 68.sp,
                    fontWeight = FontWeight.Black
                )
                Text(
                    text = track.name,
                    color = DesktopColors.TextPrimary,
                    fontSize = 16.sp,
                    fontWeight = FontWeight.Bold,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
                Text(
                    text = track.artistNames,
                    color = DesktopColors.TextGray,
                    fontSize = 12.sp,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                val trendLabel = formatTrendText(trend)
                if (trendLabel.isNotBlank()) {
                    Text(trendLabel, color = DesktopColors.AccentText, fontSize = 11.sp, fontWeight = FontWeight.SemiBold)
                }
            }
            Cover(
                url = track.coverUrl,
                size = 116.dp,
                shape = RoundedCornerShape(PlatformCardRadius),
                modifier = Modifier.clickable(onClick = onPlay)
            )
        }
    }
    RowContextMenu(
        modifier = modifier,
        menu = { dismiss -> PlatformTrackMenuItems(track, onPlay, dismiss) },
        content = content
    )
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun QqRankTrackRow(
    rankNumber: Int,
    track: UnifiedTrack,
    trend: UnifiedRankTrend?,
    maxSurge: Float,
    onPlay: () -> Unit
) {
    val interaction = remember { MutableInteractionSource() }
    val hovered by interaction.collectIsHoveredAsState()
    val ratio = remember(trend, maxSurge) {
        val mag = parseTrendMagnitude(trend) ?: 0f
        (mag / maxSurge).coerceIn(0f, 1f)
    }
    val rowContent: @Composable () -> Unit = {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(PlatformInnerRadius))
                .background(if (hovered) DesktopColors.Overlay.copy(alpha = 0.1f) else Color.Transparent)
                .hoverable(interaction)
                .combinedClickable(onClick = {}, onDoubleClick = onPlay)
        ) {
            if (ratio > 0f) {
                Box(Modifier.matchParentSize()) {
                    Box(
                        Modifier
                            .fillMaxHeight()
                            .fillMaxWidth(ratio)
                            .background(DesktopColors.Accent.copy(alpha = 0.16f))
                    )
                }
            }
            Row(
                modifier = Modifier.fillMaxWidth().padding(horizontal = 10.dp, vertical = 7.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                NumericBadgeText(
                    text = rankNumber.toString(),
                    color = DesktopColors.TextPrimary.copy(alpha = 0.85f),
                    fontSize = 16.sp,
                    fontWeight = FontWeight.Bold,
                    modifier = Modifier.width(20.dp)
                )
                Cover(
                    url = track.coverUrl,
                    size = 48.dp,
                    shape = RoundedCornerShape(6.dp),
                    modifier = Modifier.clickable(onClick = onPlay)
                )
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Text(
                        text = track.name,
                        color = DesktopColors.TextPrimary,
                        fontSize = 14.sp,
                        fontWeight = FontWeight.Medium,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Text(
                        text = track.artistNames,
                        color = DesktopColors.TextGray,
                        fontSize = 12.sp,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                val trendText = formatTrendText(trend)
                if (trendText.isNotBlank()) {
                    val trendColor = when (trend?.trend) {
                        RankTrend.UP, RankTrend.SURGE, RankTrend.NEW -> DesktopColors.AccentText
                        RankTrend.DOWN, RankTrend.SAME, null -> DesktopColors.TextGray
                    }
                    Text(
                        text = trendText,
                        color = trendColor,
                        fontSize = 11.sp,
                        fontWeight = FontWeight.Medium,
                        maxLines = 1
                    )
                }
            }
        }
    }
    RowContextMenu(
        menu = { dismiss -> PlatformTrackMenuItems(track, onPlay, dismiss) },
        content = rowContent
    )
}

@Composable
private fun QqOtherRankGroupColumn(
    group: PlatformRankGroup,
    onOpenRank: (UnifiedRank) -> Unit,
    modifier: Modifier = Modifier
) {
    Column(modifier = modifier, verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = group.title(S.home),
                color = DesktopColors.TextPrimary,
                fontSize = 15.sp,
                fontWeight = FontWeight.Bold
            )
            Text(
                text = "${group.ranks.size}",
                color = DesktopColors.TextGray,
                fontSize = 12.sp
            )
        }
        group.ranks.forEach { rank ->
            val interaction = remember { MutableInteractionSource() }
            val hovered by interaction.collectIsHoveredAsState()
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(PlatformInnerRadius))
                    .background(if (hovered) DesktopColors.Overlay.copy(alpha = 0.12f) else DesktopColors.CardSurface.copy(alpha = 0.65f))
                    .hoverable(interaction)
                    .clickable { onOpenRank(rank) }
                    .padding(horizontal = 8.dp, vertical = 7.dp),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Cover(rank.coverUrl, 40.dp, shape = RoundedCornerShape(6.dp))
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Text(
                        text = rank.name,
                        color = DesktopColors.TextPrimary,
                        fontSize = 13.sp,
                        fontWeight = FontWeight.Medium,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    val firstTrack = rank.topTracks.firstOrNull()
                    val fallback = rank.topSongs.firstOrNull().orEmpty()
                    if (firstTrack != null || fallback.isNotBlank()) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            NumericBadgeText(text = "1. ", color = DesktopColors.AccentText, fontSize = 11.sp, fontWeight = FontWeight.SemiBold)
                            RankSongInlineText(
                                rankSong = firstTrack,
                                fallbackText = fallback,
                                fontSize = 11.sp,
                                modifier = Modifier.weight(1f)
                            )
                        }
                    }
                }
            }
        }
    }
}

private fun formatTrendText(trend: UnifiedRankTrend?): String {
    if (trend == null) return ""
    val strings = AppI18n.current.home
    return when (trend.trend) {
        RankTrend.UP -> "▲ ${trend.value}".trim()
        RankTrend.DOWN -> "▼ ${trend.value}".trim()
        RankTrend.SAME -> strings.rankTrendSame
        RankTrend.NEW -> strings.rankTrendNew
        RankTrend.SURGE -> "↑ ${trend.value}".trim()
    }
}

private fun parseTrendMagnitude(trend: UnifiedRankTrend?): Float? {
    if (trend == null) return null
    if (trend.trend != RankTrend.SURGE && trend.trend != RankTrend.UP) return null
    return trend.value.replace("%", "").trim().toFloatOrNull()
}
