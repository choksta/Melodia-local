package com.lin0721.linmusic.feature.home.ui.platform

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.LookaheadScope
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.lin0721.linmusic.LocalBottomOverlayInset
import com.lin0721.linmusic.core.i18n.S
import com.lin0721.linmusic.core.platform.PlatformMessages
import com.lin0721.linmusic.core.platform.repository.UnifiedRank
import com.lin0721.linmusic.core.source.MusicPlatform
import com.lin0721.linmusic.core.ui.components.EmptyState
import com.lin0721.linmusic.core.ui.icons.Leaderboard
import com.lin0721.linmusic.core.ui.icons.MelodiaIcons
import com.lin0721.linmusic.core.ui.icons.Play
import com.lin0721.linmusic.core.ui.interaction.pressable
import com.lin0721.linmusic.core.ui.theme.InfoCardRadius
import com.lin0721.linmusic.core.ui.theme.MelodiaColors
import com.lin0721.linmusic.core.ui.theme.MelodiaPress
import com.lin0721.linmusic.feature.home.ui.ErrorContent
import com.lin0721.linmusic.feature.home.ui.HomeEdgePadding
import com.lin0721.linmusic.feature.home.ui.HomeSectionSpacing
import com.lin0721.linmusic.feature.home.ui.LoadingIndicator
import com.lin0721.linmusic.feature.home.ui.LocalHomeLookaheadScope
import com.lin0721.linmusic.feature.home.ui.homeReflowBounds
import com.lin0721.linmusic.feature.music.ui.PlatformRankGroup
import com.lin0721.linmusic.feature.music.ui.PlatformRankUiState

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun PlatformKugouRankPage(
    uiState: PlatformRankUiState,
    listState: LazyListState,
    isRefreshing: Boolean,
    onRefresh: () -> Unit,
    onRetry: () -> Unit,
    onSelectGroup: (Int) -> Unit,
    onOpenRank: (UnifiedRank) -> Unit,
    onPlayRank: (UnifiedRank) -> Unit,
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
                                title = PlatformMessages.searchDisabledError(MusicPlatform.KUGOU)
                            )
                        }
                        PlatformRankUiState.Empty -> item(key = "empty") {
                            EmptyState(icon = MelodiaIcons.Leaderboard, title = S.home.emptyContent)
                        }
                        is PlatformRankUiState.Error -> item(key = "error") {
                            ErrorContent(message = uiState.message, onRetry = onRetry)
                        }
                        is PlatformRankUiState.Success -> {
                            item(key = "kugou_rank_groups") {
                                KugouRankGroupsSection(
                                    density = density,
                                    groups = uiState.groups,
                                    selectedGroupKey = uiState.selectedGroupKey,
                                    onSelectGroup = onSelectGroup,
                                    onOpenRank = onOpenRank,
                                    onPlayRank = onPlayRank
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun KugouRankGroupsSection(
    density: PlatformHomeDensity,
    groups: List<PlatformRankGroup>,
    selectedGroupKey: Int,
    onSelectGroup: (Int) -> Unit,
    onOpenRank: (UnifiedRank) -> Unit,
    onPlayRank: (UnifiedRank) -> Unit
) {
    val h = S.home
    val selectedIndex = groups.indexOfFirst { it.key == selectedGroupKey }.coerceAtLeast(0)
    val currentGroup = groups.getOrNull(selectedIndex) ?: return
    val columns = when (density) {
        PlatformHomeDensity.Compact -> 1
        PlatformHomeDensity.ExpandedPortrait, PlatformHomeDensity.ShortLandscape -> 2
        PlatformHomeDensity.ExpandedLandscape -> 3
    }

    Column(verticalArrangement = Arrangement.spacedBy(14.dp)) {
        PlatformSectionTabRow(
            items = groups.map { it.title(h) },
            selectedIndex = selectedIndex,
            onSelected = { idx -> groups.getOrNull(idx)?.let { onSelectGroup(it.key) } }
        )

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
                verticalSpacing = 12.dp
            ) { _, rank, itemMod ->
                KugouRankCard(
                    rank = rank,
                    onClick = { onOpenRank(rank) },
                    onPlay = { onPlayRank(rank) },
                    modifier = itemMod.homeReflowBounds()
                )
            }
        }
    }
}

@Composable
private fun KugouRankCard(
    rank: UnifiedRank,
    onClick: () -> Unit,
    onPlay: () -> Unit,
    modifier: Modifier = Modifier
) {
    val h = S.home
    Row(
        modifier = modifier
            .fillMaxWidth()
            .pressable(MelodiaPress.Card, onClick = onClick)
            .clip(RoundedCornerShape(InfoCardRadius))
            .background(MelodiaColors.Overlay.copy(alpha = 0.08f))
            .padding(12.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Box(modifier = Modifier.size(92.dp)) {
            PlatformCoverImage(
                url = rank.coverUrl,
                contentDescription = rank.name,
                modifier = Modifier.fillMaxSize(),
                cornerRadius = 10.dp,
                sizeParam = "300y300"
            )
            Box(
                modifier = Modifier
                    .align(Alignment.BottomEnd)
                    .padding(5.dp)
                    .size(28.dp)
                    .pressable(MelodiaPress.Icon, shape = CircleShape, role = Role.Button, onClick = onPlay)
                    .clip(CircleShape)
                    .background(MelodiaColors.Scrim.copy(alpha = 0.65f)),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    imageVector = MelodiaIcons.Play,
                    contentDescription = S.explore.newWorks.playDesc,
                    tint = Color.White,
                    modifier = Modifier.size(16.dp)
                )
            }
        }
        Column(
            modifier = Modifier.weight(1f),
            verticalArrangement = Arrangement.spacedBy(5.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Text(
                    text = rank.name,
                    color = MelodiaColors.TextPrimary,
                    fontSize = 16.sp,
                    fontWeight = FontWeight.Bold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f)
                )
                if (rank.playCount > 0L) {
                    Text(
                        text = h.playCountLabel(S.search.formatCompactCount(rank.playCount)),
                        color = MelodiaColors.TextSecondary,
                        fontSize = 11.5.sp,
                        maxLines = 1
                    )
                }
            }
            if (rank.topTracks.isNotEmpty()) {
                rank.topTracks.take(3).forEachIndexed { index, song ->
                    Row(
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = "${index + 1}",
                            color = MelodiaColors.AccentText,
                            fontSize = 12.5.sp,
                            fontWeight = FontWeight.Bold
                        )
                        Text(
                            text = formatRankSongText(song),
                            fontSize = 13.sp,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
            } else {
                rank.topSongs.take(3).forEachIndexed { index, songLine ->
                    Row(
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = "${index + 1}",
                            color = MelodiaColors.AccentText,
                            fontSize = 12.5.sp,
                            fontWeight = FontWeight.Bold
                        )
                        Text(
                            text = songLine,
                            color = MelodiaColors.TextSecondary,
                            fontSize = 13.sp,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
            }
        }
    }
}
