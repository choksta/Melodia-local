package com.lin0721.linmusic.desktop.ui.home.platform

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.hoverable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsHoveredAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyGridState
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.lin0721.linmusic.core.i18n.S
import com.lin0721.linmusic.core.platform.PlatformMessages
import com.lin0721.linmusic.core.platform.repository.UnifiedRadioStation
import com.lin0721.linmusic.core.source.MusicPlatform
import com.lin0721.linmusic.core.ui.icons.MelodiaIcons
import com.lin0721.linmusic.core.ui.icons.Pause
import com.lin0721.linmusic.core.ui.icons.Play
import com.lin0721.linmusic.desktop.ui.components.Cover
import com.lin0721.linmusic.desktop.ui.components.HoverScrollbarBox
import com.lin0721.linmusic.desktop.ui.home.HomeTabError
import com.lin0721.linmusic.desktop.ui.home.HomeTabLoading
import com.lin0721.linmusic.desktop.ui.theme.DesktopColors
import com.lin0721.linmusic.feature.music.ui.PlatformRadioStatus
import com.lin0721.linmusic.feature.music.ui.PlatformRadioUiState

// 酷狗与 QQ 共用的电台网格
@Composable
internal fun PlatformRadioGrid(
    platform: MusicPlatform,
    uiState: PlatformRadioUiState,
    status: PlatformRadioStatus,
    gridState: LazyGridState,
    onSelectGroup: (Int) -> Unit,
    onTogglePlay: (UnifiedRadioStation) -> Unit,
    onRetry: () -> Unit,
    modifier: Modifier = Modifier
) {
    when (uiState) {
        PlatformRadioUiState.Loading -> HomeTabLoading(modifier)
        PlatformRadioUiState.Disabled -> Box(modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
            Text(PlatformMessages.searchDisabledError(platform), color = DesktopColors.TextGray)
        }
        PlatformRadioUiState.Empty -> Box(modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
            Text(S.home.emptyContent, color = DesktopColors.TextGray)
        }
        is PlatformRadioUiState.Error -> HomeTabError(uiState.message, onRetry, modifier)
        is PlatformRadioUiState.Success -> {
            val activeGroup = uiState.groups.getOrNull(uiState.selectedGroupIndex) ?: uiState.groups.first()
            Column(modifier.fillMaxSize()) {
                if (uiState.groups.size > 1) {
                    LazyRow(
                        modifier = Modifier.fillMaxWidth().padding(top = 4.dp, bottom = 6.dp),
                        contentPadding = PaddingValues(horizontal = PlatformHorizontalPadding),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        itemsIndexed(uiState.groups, key = { idx, g -> "${idx}_${g.name}" }) { idx, group ->
                            PlatformFilterChip(
                                text = group.name.ifBlank { S.home.radioRecommendGroup },
                                selected = idx == uiState.selectedGroupIndex,
                                onClick = { onSelectGroup(idx) }
                            )
                        }
                    }
                }
                BoxWithConstraints(Modifier.weight(1f).fillMaxWidth()) {
                    val columns = when {
                        maxWidth >= 960.dp -> 9
                        maxWidth >= 820.dp -> 8
                        maxWidth >= 680.dp -> 7
                        else -> 6
                    }
                    HoverScrollbarBox(gridState) {
                        LazyVerticalGrid(
                            state = gridState,
                            columns = GridCells.Fixed(columns),
                            modifier = Modifier.fillMaxSize(),
                            contentPadding = PaddingValues(
                                start = PlatformHorizontalPadding,
                                end = PlatformHorizontalPadding,
                                top = 10.dp,
                                bottom = 28.dp
                            ),
                            horizontalArrangement = Arrangement.spacedBy(16.dp),
                            verticalArrangement = Arrangement.spacedBy(18.dp)
                        ) {
                            items(activeGroup.stations, key = { "${it.platform}_${it.id}" }) { station ->
                                RadioStationTile(
                                    station = station,
                                    isActive = status.activeStationId == station.id,
                                    isPlaying = status.activeStationId == station.id && status.isPlaying,
                                    isLoading = status.loadingStationId == station.id,
                                    onClick = { onTogglePlay(station) }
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
private fun RadioStationTile(
    station: UnifiedRadioStation,
    isActive: Boolean,
    isPlaying: Boolean,
    isLoading: Boolean,
    onClick: () -> Unit
) {
    val interaction = remember { MutableInteractionSource() }
    val hovered by interaction.collectIsHoveredAsState()
    val showOverlay = isLoading || isActive || hovered

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(PlatformInnerRadius))
            .hoverable(interaction)
            .clickable(onClick = onClick),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .aspectRatio(1f)
                .clip(CircleShape),
            contentAlignment = Alignment.Center
        ) {
            Cover(
                url = station.coverUrl,
                size = 104.dp,
                shape = CircleShape,
                modifier = Modifier.fillMaxSize()
            )
            if (showOverlay) {
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .background(DesktopColors.Scrim.copy(alpha = if (isActive || isLoading) 0.45f else 0.3f)),
                    contentAlignment = Alignment.Center
                ) {
                    if (isLoading) {
                        CircularProgressIndicator(
                            color = Color.White,
                            strokeWidth = 2.dp,
                            modifier = Modifier.size(24.dp)
                        )
                    } else {
                        Icon(
                            imageVector = if (isPlaying) MelodiaIcons.Pause else MelodiaIcons.Play,
                            contentDescription = if (isPlaying) S.playlist.pauseDesc else S.playlist.playDesc,
                            tint = Color.White,
                            modifier = Modifier.size(28.dp)
                        )
                    }
                }
            }
        }
        Text(
            text = station.name,
            color = if (isActive) DesktopColors.AccentText else DesktopColors.TextPrimary,
            fontSize = 12.sp,
            fontWeight = if (isActive) FontWeight.SemiBold else FontWeight.Normal,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            textAlign = TextAlign.Center,
            modifier = Modifier.fillMaxWidth()
        )
    }
}
