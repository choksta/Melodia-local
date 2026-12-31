package com.lin0721.linmusic.desktop.ui.playlist

import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.input.pointer.PointerIcon
import androidx.compose.ui.input.pointer.pointerHoverIcon
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.DpOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.lin0721.linmusic.core.i18n.AppI18n
import com.lin0721.linmusic.core.i18n.S
import com.lin0721.linmusic.core.platform.repository.RankFilter
import com.lin0721.linmusic.core.platform.repository.UnifiedRankPeriod
import com.lin0721.linmusic.core.ui.icons.ChevronDown
import com.lin0721.linmusic.core.ui.icons.MelodiaIcons
import com.lin0721.linmusic.desktop.ui.components.DesktopMenu
import com.lin0721.linmusic.desktop.ui.components.HoverScrollbarBox
import com.lin0721.linmusic.desktop.ui.components.SimpleMenuItem
import com.lin0721.linmusic.desktop.ui.components.TabBar
import com.lin0721.linmusic.desktop.ui.theme.DesktopColors
import com.lin0721.linmusic.desktop.ui.theme.numericTextStyle
import com.lin0721.linmusic.feature.playlist.ui.PlaylistRankState
import com.lin0721.linmusic.feature.playlist.ui.issueLabel
import com.lin0721.linmusic.feature.playlist.ui.label
import com.lin0721.linmusic.feature.playlist.ui.menuDateLabel
import com.lin0721.linmusic.feature.playlist.ui.rankIntroSummary
import com.lin0721.linmusic.feature.playlist.ui.summary

private val PeriodMenuWidth = 208.dp
private val PeriodMenuMaxHeight = 238.dp

@Composable
internal fun PlaylistRankHero(name: String, description: String?, updateNote: String) {
    val summary = remember(description, updateNote) { rankIntroSummary(description, updateNote) }
    Column(
        Modifier.fillMaxWidth().padding(start = 24.dp, end = 24.dp, top = 56.dp, bottom = 4.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        Text(
            name,
            color = DesktopColors.TextPrimary,
            fontSize = 48.sp,
            lineHeight = 54.sp,
            fontWeight = FontWeight.Black,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
        if (summary.isNotBlank()) {
            Text(
                summary,
                color = DesktopColors.TextPrimary.copy(alpha = 0.72f),
                fontSize = 13.sp,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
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
            Modifier.clip(RoundedCornerShape(6.dp))
                .then(
                    if (hasMenu) Modifier.pointerHoverIcon(PointerIcon.Hand).clickable { expanded = true } else Modifier
                )
                .padding(horizontal = 8.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            Text(label, color = DesktopColors.TextGray, fontSize = 13.sp, maxLines = 1, softWrap = false)
            if (hasMenu) {
                Icon(MelodiaIcons.ChevronDown, null, tint = DesktopColors.TextGray, modifier = Modifier.size(16.dp))
            }
        }
        DesktopMenu(
            expanded = expanded,
            onDismiss = { expanded = false },
            offset = DpOffset(0.dp, 4.dp),
            width = PeriodMenuWidth
        ) {
            val scrollState = rememberScrollState()
            HoverScrollbarBox(scrollState, Modifier.heightIn(max = PeriodMenuMaxHeight)) {
                Column(Modifier.verticalScroll(scrollState)) {
                    rank.periods.forEach { period ->
                        val issue = period.issueLabel(S)
                        SimpleMenuItem(
                            text = period.menuDateLabel(S),
                            selected = period.id == selected.id,
                            onClick = {
                                expanded = false
                                onSelect(period)
                            },
                            trailing = {
                                Text(issue, color = DesktopColors.TextGray, style = numericTextStyle(), fontSize = 12.sp)
                            }
                        )
                    }
                }
            }
        }
    }
}

@Composable
internal fun RankFilterBar(rank: PlaylistRankState, onSelect: (RankFilter) -> Unit, modifier: Modifier = Modifier) {
    if (rank.filters.size < 2) return
    TabBar(
        tabs = rank.filters,
        selected = rank.selectedFilter,
        label = { filter ->
            val name = filter.label(AppI18n.current)
            rank.filterCounts[filter]?.takeIf { it > 0 }?.let { "$name $it" } ?: name
        },
        onSelect = onSelect,
        modifier = modifier.horizontalScroll(rememberScrollState()),
        small = true
    )
}

// 切换往期或筛选时占住歌曲区，头部不动
internal fun LazyListScope.rankSwitchItem(rank: PlaylistRankState, onRetry: () -> Unit) {
    item(key = "rank_switch") {
        Box(Modifier.fillMaxWidth().height(260.dp), contentAlignment = Alignment.Center) {
            val error = rank.switchError
            if (error == null) {
                CircularProgressIndicator(color = DesktopColors.Accent)
            } else {
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Text(error, color = DesktopColors.TextGray, fontSize = 14.sp)
                    TextButton(onClick = onRetry) { Text(S.common.retry, color = DesktopColors.TextPrimary) }
                }
            }
        }
    }
}
