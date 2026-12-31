package com.lin0721.linmusic.feature.playlist.ui

import androidx.compose.animation.animateColorAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.lin0721.linmusic.core.i18n.S
import com.lin0721.linmusic.core.model.PlaylistDetail
import com.lin0721.linmusic.core.platform.repository.RankFilter
import com.lin0721.linmusic.core.platform.repository.UnifiedRankPeriod
import com.lin0721.linmusic.core.ui.components.ErrorState
import com.lin0721.linmusic.core.ui.components.MelodiaIconButton
import com.lin0721.linmusic.core.ui.components.UnderlineTabRow
import com.lin0721.linmusic.core.ui.icons.ChevronDown
import com.lin0721.linmusic.core.ui.icons.MelodiaIcons
import com.lin0721.linmusic.core.ui.icons.MoreVert
import com.lin0721.linmusic.core.ui.icons.Shuffle
import com.lin0721.linmusic.core.ui.theme.MelodiaColors
import com.lin0721.linmusic.core.ui.theme.MelodiaSpacing
import com.lin0721.linmusic.core.ui.theme.extractBaseColorFromUrl
import com.lin0721.linmusic.core.ui.theme.headerCoverBase
import com.lin0721.linmusic.core.ui.theme.smoothVerticalGradient
import com.lin0721.linmusic.core.ui.theme.uiTween

// 往期菜单最多露出 7 行
private val PeriodMenuMaxHeight = 48.dp * 7

// 榜单头部：大字标题，不放封面，底色仍取自封面
@Composable
internal fun PlaylistRankHeader(
    playlist: PlaylistDetail,
    rank: PlaylistRankState,
    statusBarHeight: Dp,
    dominantColor: Color,
    onColorCalculated: (Color) -> Unit,
    isShuffleActive: Boolean,
    onShuffleToggle: () -> Unit,
    onMoreClick: () -> Unit,
    onSelectPeriod: (UnifiedRankPeriod) -> Unit,
    onSelectFilter: (RankFilter) -> Unit,
    onPlayButtonPositioned: (LayoutCoordinates) -> Unit
) {
    val context = LocalContext.current
    LaunchedEffect(playlist.coverImgUrl) {
        if (playlist.coverImgUrl.isNotEmpty()) onColorCalculated(extractBaseColorFromUrl(context, playlist.coverImgUrl))
    }
    val animatedDominant by animateColorAsState(
        targetValue = dominantColor,
        animationSpec = uiTween(800),
        label = "rank_header_color"
    )
    val summary = remember(playlist.description, rank.updateNote) { rankIntroSummary(playlist.description, rank.updateNote) }

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .background(
                Brush.smoothVerticalGradient(
                    from = headerCoverBase(animatedDominant, 0.35f) ?: MelodiaColors.PageFill,
                    to = MelodiaColors.PageFill
                )
            )
            .padding(top = statusBarHeight + 72.dp)
    ) {
        Text(
            text = playlist.name,
            color = MaterialTheme.colorScheme.onSurface,
            fontSize = 34.sp,
            lineHeight = 40.sp,
            fontWeight = FontWeight.Black,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.padding(horizontal = MelodiaSpacing.md)
        )
        if (summary.isNotBlank()) {
            Text(
                text = summary,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                fontSize = 13.sp,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.padding(start = MelodiaSpacing.md, end = MelodiaSpacing.md, top = 6.dp)
            )
        }
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(start = MelodiaSpacing.sm, end = MelodiaSpacing.md, top = 10.dp),
            horizontalArrangement = Arrangement.spacedBy(MelodiaSpacing.xs),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Box(modifier = Modifier.weight(1f)) {
                RankPeriodPicker(rank = rank, onSelect = onSelectPeriod)
            }
            MelodiaIconButton(onClick = onMoreClick) {
                Icon(
                    imageVector = MelodiaIcons.MoreVert,
                    contentDescription = S.playlist.moreDesc,
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.size(24.dp)
                )
            }
            MelodiaIconButton(onClick = onShuffleToggle, modifier = Modifier.size(48.dp)) {
                Icon(
                    imageVector = MelodiaIcons.Shuffle,
                    contentDescription = S.playlist.shufflePlay,
                    tint = if (isShuffleActive) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.size(28.dp)
                )
            }
            // 占位并上报位置，看得见的播放键是顶层的 PlaylistDockedPlayButton
            Spacer(modifier = Modifier.size(56.dp).onGloballyPositioned(onPlayButtonPositioned))
        }
        if (rank.filters.size > 1) {
            UnderlineTabRow(
                items = rank.filters.map { it.label(S) },
                selectedIndex = rank.filters.indexOf(rank.selectedFilter),
                onSelected = { onSelectFilter(rank.filters[it]) },
                counts = rank.filters.map { rank.filterCounts[it] ?: 0 }
            )
        }
        Spacer(modifier = Modifier.height(MelodiaSpacing.sm))
    }
}

@Composable
internal fun RankPeriodPicker(rank: PlaylistRankState, onSelect: (UnifiedRankPeriod) -> Unit) {
    val selected = rank.selectedPeriod ?: rank.periods.firstOrNull() ?: return
    val label = selected.summary(S)
    if (label.isEmpty()) return
    var expanded by remember { mutableStateOf(false) }
    val hasMenu = rank.periods.isNotEmpty()
    Box {
        Row(
            modifier = Modifier
                .clip(RoundedCornerShape(8.dp))
                .clickable(enabled = hasMenu) { expanded = true }
                .heightIn(min = 40.dp)
                .padding(horizontal = MelodiaSpacing.sm),
            horizontalArrangement = Arrangement.spacedBy(MelodiaSpacing.xs),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = label,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                fontSize = 13.sp,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f, fill = false)
            )
            if (hasMenu) {
                Icon(
                    imageVector = MelodiaIcons.ChevronDown,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.size(16.dp)
                )
            }
        }
        DropdownMenu(
            expanded = expanded,
            onDismissRequest = { expanded = false },
            modifier = Modifier.heightIn(max = PeriodMenuMaxHeight)
        ) {
            rank.periods.forEach { period ->
                DropdownMenuItem(
                    text = {
                        Text(
                            text = period.menuDateLabel(S),
                            color = MelodiaColors.TextPrimary,
                            fontWeight = if (period.id == selected.id) FontWeight.Bold else FontWeight.Normal
                        )
                    },
                    trailingIcon = {
                        Text(text = period.issueLabel(S), color = MelodiaColors.TextSecondary, fontSize = 12.sp)
                    },
                    onClick = {
                        expanded = false
                        onSelect(period)
                    }
                )
            }
        }
    }
}

// 切换往期或筛选时占住歌曲区，头部不动
internal fun LazyListScope.rankSwitchItem(rank: PlaylistRankState, onRetry: () -> Unit) {
    item(key = "rank_switch") {
        Box(modifier = Modifier.fillMaxWidth().height(260.dp), contentAlignment = Alignment.Center) {
            val error = rank.switchError
            if (error == null) {
                CircularProgressIndicator(color = MaterialTheme.colorScheme.primary)
            } else {
                ErrorState(message = error, onRetry = onRetry)
            }
        }
    }
}
