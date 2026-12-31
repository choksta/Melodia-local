package com.lin0721.linmusic.desktop.ui.home.platform

import androidx.compose.animation.animateColorAsState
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
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.input.pointer.isSecondaryPressed
import androidx.compose.ui.input.pointer.onPointerEvent
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.DpOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.lin0721.linmusic.core.i18n.S
import com.lin0721.linmusic.core.platform.repository.UnifiedRank
import com.lin0721.linmusic.core.ui.icons.MelodiaIcons
import com.lin0721.linmusic.core.ui.icons.Play
import com.lin0721.linmusic.desktop.ui.components.Cover
import com.lin0721.linmusic.desktop.ui.components.DesktopMenu
import com.lin0721.linmusic.desktop.ui.components.HoverReveal
import com.lin0721.linmusic.desktop.ui.components.HoverScrollbarBox
import com.lin0721.linmusic.desktop.ui.components.LocalUiMotion
import com.lin0721.linmusic.desktop.ui.components.MenuItem
import com.lin0721.linmusic.desktop.ui.components.uiTween
import com.lin0721.linmusic.desktop.ui.theme.DesktopColors
import com.lin0721.linmusic.feature.music.ui.PlatformRankGroup

// 再窄三列时榜单名会被播放量挤没
private val RankThreeColumnMinWidth = 1000.dp

@Composable
internal fun KugouRankContent(
    groups: List<PlatformRankGroup>,
    selectedGroupKey: Int,
    listState: LazyListState,
    onSelectGroup: (Int) -> Unit,
    onOpenRank: (UnifiedRank) -> Unit,
    onPlayRank: (UnifiedRank, Int) -> Unit
) {
    val selectedGroup = remember(groups, selectedGroupKey) {
        groups.firstOrNull { it.key == selectedGroupKey } ?: groups.firstOrNull()
    }
    val ranks = selectedGroup?.ranks.orEmpty()
    val motion = LocalUiMotion.current
    val fadeSpec = motion.tween<Float>(CONTENT_SWITCH_MS)
    BoxWithConstraints(Modifier.fillMaxSize()) {
        val isWide = maxWidth >= PlatformWideBreakpoint
        val columns = if (maxWidth >= RankThreeColumnMinWidth) 3 else 2
        val rows = remember(ranks, columns) { ranks.chunked(columns) }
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
                verticalArrangement = Arrangement.spacedBy(14.dp)
            ) {
                if (groups.isNotEmpty()) {
                    item(key = "kugou_rank_groups") {
                        LazyRow(horizontalArrangement = Arrangement.spacedBy(22.dp)) {
                            items(groups, key = { it.key }) { group ->
                                PlatformTabHeading(
                                    text = group.title(S.home),
                                    selected = group.key == selectedGroup?.key,
                                    onClick = { onSelectGroup(group.key) },
                                    fontSize = 18.sp
                                )
                            }
                        }
                    }
                }
                items(
                    items = rows,
                    key = { row -> "${selectedGroup?.key}_${row.joinToString("_") { it.id }}" }
                ) { row ->
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .animateItem(fadeInSpec = fadeSpec, placementSpec = null, fadeOutSpec = fadeSpec),
                        horizontalArrangement = Arrangement.spacedBy(14.dp)
                    ) {
                        row.forEach { rank ->
                            KugouRankCard(
                                rank = rank,
                                isWide = isWide,
                                onOpen = { onOpenRank(rank) },
                                onPlay = { onPlayRank(rank, 0) },
                                modifier = Modifier.weight(1f)
                            )
                        }
                        repeat(columns - row.size) { Spacer(Modifier.weight(1f)) }
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalComposeUiApi::class)
@Composable
private fun KugouRankCard(
    rank: UnifiedRank,
    isWide: Boolean,
    onOpen: () -> Unit,
    onPlay: () -> Unit,
    modifier: Modifier = Modifier
) {
    val interaction = remember { MutableInteractionSource() }
    val hovered by interaction.collectIsHoveredAsState()
    val bg by animateColorAsState(
        targetValue = if (hovered) DesktopColors.Overlay.copy(alpha = 0.14f) else DesktopColors.CardSurface.copy(alpha = 0.85f),
        animationSpec = uiTween(140),
        label = "kugouRankCardBg"
    )
    val density = LocalDensity.current
    var cardHeightPx by remember { mutableIntStateOf(0) }
    var menuOffset by remember { mutableStateOf<DpOffset?>(null) }

    Box(modifier) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(PlatformCardRadius))
                .background(bg)
                .hoverable(interaction)
                .onSizeChanged { cardHeightPx = it.height }
                .onPointerEvent(PointerEventType.Press) { event ->
                    if (event.buttons.isSecondaryPressed) {
                        val pos = event.changes.firstOrNull()?.position ?: return@onPointerEvent
                        menuOffset = with(density) { DpOffset(pos.x.toDp(), (pos.y - cardHeightPx).toDp()) }
                    }
                }
                .clickable(onClick = onOpen)
                .padding(10.dp),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Box {
                Cover(rank.coverUrl, 86.dp, shape = RoundedCornerShape(8.dp))
                HoverReveal(
                    revealed = hovered,
                    modifier = Modifier.align(Alignment.BottomEnd).padding(6.dp)
                ) {
                    PlatformAccentPlayButton(
                        size = 32.dp,
                        description = S.desktop.homePlayTitleDesc(rank.name),
                        onClick = onPlay
                    )
                }
            }
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                if (isWide) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = rank.name,
                            color = DesktopColors.TextPrimary,
                            fontSize = 14.sp,
                            fontWeight = FontWeight.Bold,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f)
                        )
                        if (rank.playCount > 0L) {
                            Text(
                                text = formatCompactPlayCount(rank.playCount),
                                color = DesktopColors.TextGray,
                                fontSize = 11.sp,
                                maxLines = 1,
                                modifier = Modifier.padding(start = 6.dp)
                            )
                        }
                    }
                } else {
                    Text(
                        text = rank.name,
                        color = DesktopColors.TextPrimary,
                        fontSize = 14.sp,
                        fontWeight = FontWeight.Bold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    if (rank.playCount > 0L) {
                        Text(
                            text = formatCompactPlayCount(rank.playCount),
                            color = DesktopColors.TextGray,
                            fontSize = 11.sp,
                            maxLines = 1
                        )
                    }
                }
                val itemCount = maxOf(rank.topTracks.size, rank.topSongs.size).coerceAtMost(3)
                for (idx in 0 until itemCount) {
                    Row(
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        NumericBadgeText(
                            text = "${idx + 1}",
                            color = DesktopColors.AccentText,
                            fontSize = 11.sp,
                            fontWeight = FontWeight.SemiBold
                        )
                        RankSongInlineText(
                            rankSong = rank.topTracks.getOrNull(idx),
                            fallbackText = rank.topSongs.getOrNull(idx).orEmpty(),
                            fontSize = 12.sp,
                            modifier = Modifier.weight(1f)
                        )
                    }
                }
            }
        }
        menuOffset?.let { offset ->
            DesktopMenu(expanded = true, offset = offset, onDismiss = { menuOffset = null }) {
                MenuItem(S.home.playNow, icon = MelodiaIcons.Play, onClick = {
                    menuOffset = null
                    onPlay()
                })
            }
        }
    }
}
