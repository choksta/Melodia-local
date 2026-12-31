package com.lin0721.linmusic.feature.home.ui.platform

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyGridState
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.lin0721.linmusic.LocalBottomOverlayInset
import com.lin0721.linmusic.core.i18n.S
import com.lin0721.linmusic.core.platform.PlatformMessages
import com.lin0721.linmusic.core.platform.repository.UnifiedRadioStation
import com.lin0721.linmusic.core.source.MusicPlatform
import com.lin0721.linmusic.core.ui.components.EmptyState
import com.lin0721.linmusic.core.ui.icons.MelodiaIcons
import com.lin0721.linmusic.core.ui.icons.Pause
import com.lin0721.linmusic.core.ui.icons.Play
import com.lin0721.linmusic.core.ui.theme.LocalUiMotion
import com.lin0721.linmusic.core.ui.theme.MelodiaColors
import com.lin0721.linmusic.feature.home.ui.ErrorContent
import com.lin0721.linmusic.feature.home.ui.HomeEdgePadding
import com.lin0721.linmusic.feature.home.ui.LoadingIndicator
import com.lin0721.linmusic.feature.home.ui.homeReflowBounds
import com.lin0721.linmusic.feature.music.ui.PlatformRadioStatus
import com.lin0721.linmusic.feature.music.ui.PlatformRadioUiState

// 酷狗与 QQ 共用电台网格，使用惰性列表支持大量电台
@Composable
internal fun PlatformRadioGrid(
    platform: MusicPlatform,
    density: PlatformHomeDensity,
    uiState: PlatformRadioUiState,
    status: PlatformRadioStatus,
    gridState: LazyGridState,
    onSelectGroup: (Int) -> Unit,
    onTogglePlay: (UnifiedRadioStation) -> Unit,
    onRetry: () -> Unit,
    modifier: Modifier = Modifier
) {
    val h = S.home
    val motion = LocalUiMotion.current
    PlatformContentSwitch(
        targetState = uiState,
        contentKey = { it::class },
        modifier = modifier.fillMaxSize()
    ) { state ->
        when (state) {
            PlatformRadioUiState.Loading -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                LoadingIndicator()
            }
            PlatformRadioUiState.Disabled -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                EmptyState(icon = MelodiaIcons.Radio, title = PlatformMessages.searchDisabledError(platform))
            }
            PlatformRadioUiState.Empty -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                EmptyState(icon = MelodiaIcons.Radio, title = h.emptyContent)
            }
            is PlatformRadioUiState.Error -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                ErrorContent(message = state.message, onRetry = onRetry)
            }
            is PlatformRadioUiState.Success -> {
                val safeIdx = state.selectedGroupIndex.coerceIn(0, state.groups.lastIndex)
                val currentGroup = state.groups[safeIdx]
                val columns = when (density) {
                    PlatformHomeDensity.Compact -> 4
                    PlatformHomeDensity.ExpandedPortrait -> 6
                    PlatformHomeDensity.ExpandedLandscape, PlatformHomeDensity.ShortLandscape -> 8
                }
                Column(modifier = Modifier.fillMaxSize()) {
                    if (state.groups.size > 1) {
                        PlatformMiniChipRow(
                            items = state.groups.map { it.name.ifBlank { h.radioRecommendGroup } },
                            selectedIndex = safeIdx,
                            onSelected = onSelectGroup,
                            contentPadding = PaddingValues(horizontal = HomeEdgePadding, vertical = 6.dp)
                        )
                    }
                    LazyVerticalGrid(
                        columns = GridCells.Fixed(columns),
                        state = gridState,
                        modifier = Modifier.weight(1f).fillMaxWidth(),
                        contentPadding = PaddingValues(
                            start = HomeEdgePadding,
                            end = HomeEdgePadding,
                            top = 10.dp,
                            bottom = LocalBottomOverlayInset.current + 24.dp
                        ),
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                        verticalArrangement = Arrangement.spacedBy(16.dp)
                    ) {
                        items(
                            items = currentGroup.stations,
                            key = { "${it.platform.name}_${it.id}" }
                        ) { station ->
                            val isActive = status.activeStationId == station.id
                            val isLoading = status.loadingStationId == station.id
                            RadioStationCell(
                                station = station,
                                isActive = isActive,
                                isPlaying = isActive && status.isPlaying,
                                isLoading = isLoading,
                                onClick = { onTogglePlay(station) },
                                modifier = Modifier
                                    .animateItem(
                                        fadeInSpec = motion.tween(HomeContentSwitchMs),
                                        placementSpec = null,
                                        fadeOutSpec = motion.tween(HomeContentSwitchMs)
                                    )
                                    .homeReflowBounds()
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun RadioStationCell(
    station: UnifiedRadioStation,
    isActive: Boolean,
    isPlaying: Boolean,
    isLoading: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    Column(
        modifier = modifier
            .fillMaxWidth()
            .clickable(onClick = onClick),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        Box(
            modifier = Modifier
                .widthIn(max = 104.dp)
                .fillMaxWidth()
                .aspectRatio(1f)
                .clip(CircleShape)
                .background(MelodiaColors.CoverPlaceholder),
            contentAlignment = Alignment.Center
        ) {
            PlatformCoverImage(
                url = station.coverUrl,
                contentDescription = station.name,
                cornerRadius = 52.dp,
                sizeParam = "200y200",
                modifier = Modifier.fillMaxSize()
            )
            if (isLoading || isActive) {
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .background(Color.Black.copy(alpha = 0.45f)),
                    contentAlignment = Alignment.Center
                ) {
                    if (isLoading) {
                        CircularProgressIndicator(
                            color = Color.White,
                            strokeWidth = 2.dp,
                            modifier = Modifier.size(22.dp)
                        )
                    } else {
                        Icon(
                            imageVector = if (isPlaying) MelodiaIcons.Pause else MelodiaIcons.Play,
                            contentDescription = if (isPlaying) S.explore.newWorks.pauseDesc else S.explore.newWorks.playDesc,
                            tint = Color.White,
                            modifier = Modifier.size(24.dp)
                        )
                    }
                }
            }
        }
        Text(
            text = station.name,
            color = if (isActive) MelodiaColors.AccentText else MelodiaColors.TextPrimary,
            fontSize = 12.5.sp,
            fontWeight = if (isActive) FontWeight.SemiBold else FontWeight.Normal,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            textAlign = TextAlign.Center
        )
    }
}
