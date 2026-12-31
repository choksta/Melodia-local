package com.lin0721.linmusic.desktop.ui.playlist

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.clickable
import androidx.compose.foundation.hoverable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsHoveredAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.PointerIcon
import androidx.compose.ui.input.pointer.pointerHoverIcon
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.lin0721.linmusic.core.i18n.S
import com.lin0721.linmusic.core.ui.icons.ChevronDown
import com.lin0721.linmusic.core.ui.icons.MelodiaIcons
import com.lin0721.linmusic.core.ui.icons.MoreHoriz
import com.lin0721.linmusic.core.ui.icons.Play
import com.lin0721.linmusic.core.ui.icons.Queue
import com.lin0721.linmusic.desktop.ui.components.DesktopMenu
import com.lin0721.linmusic.desktop.ui.components.DesktopTooltip
import com.lin0721.linmusic.desktop.ui.components.HoverReveal
import com.lin0721.linmusic.desktop.ui.components.MenuItem
import com.lin0721.linmusic.desktop.ui.components.uiTween
import com.lin0721.linmusic.desktop.ui.shell.LocalDesktopNavigator
import com.lin0721.linmusic.desktop.ui.theme.DesktopColors
import com.lin0721.linmusic.desktop.ui.track.LocalShowSongTranslation
import com.lin0721.linmusic.desktop.ui.track.artistLinks
import com.lin0721.linmusic.feature.playlist.domain.AlbumWorkListItem
import com.lin0721.linmusic.feature.playlist.domain.findAlbumWorkItemIndex
import com.lin0721.linmusic.feature.playlist.domain.resolveCreditArtists
import com.lin0721.linmusic.feature.playlist.presentation.formatTotalDuration

internal const val WORK_ANIM_MS = 220

internal fun albumWorkLazyIndex(
    items: List<AlbumWorkListItem>,
    songId: Long,
    leadingItems: Int
): Int? {
    val index = findAlbumWorkItemIndex(items, songId)
    return if (index >= 0) leadingItems + index else null
}

@Composable
internal fun AlbumWorkHeader(
    item: AlbumWorkListItem.Header,
    collapsed: Boolean,
    selectionActive: Boolean,
    onToggleCollapse: () -> Unit,
    onPlayWork: () -> Unit,
    onPlayWorkNext: () -> Unit,
    modifier: Modifier = Modifier
) {
    val work = item.work
    val hoverSource = remember { MutableInteractionSource() }
    val hovered by hoverSource.collectIsHoveredAsState()
    var menuOpen by remember { mutableStateOf(false) }

    val showTranslation = LocalShowSongTranslation.current
    val playlistStrings = S.playlist
    val composer = work.composer?.takeIf { work.hasWorkName && it.isNotBlank() }
    val title = work.heading.orEmpty()
    val workTranslation = item.workTranslation?.takeIf { showTranslation && it.isNotBlank() }
    val countText = remember(work, item.movementCount, item.totalDurationMs, playlistStrings) {
        buildList {
            // 单曲的作曲家分组不重复歌曲行已有的时长
            if (!work.hasWorkName && item.movementCount == 1) return@buildList
            add(
                if (work.hasWorkName) playlistStrings.workMovementCount(item.movementCount)
                else playlistStrings.songCountShort(item.movementCount)
            )
            if (item.totalDurationMs > 0L) add(formatTotalDuration(item.totalDurationMs, playlistStrings))
        }.joinToString(" · ")
    }
    val navigator = LocalDesktopNavigator.current
    val metaText = buildAnnotatedString {
        work.performers.forEachIndexed { i, credit ->
            if (i > 0) append(" · ")
            append("${playlistStrings.workRoleLabel(credit.role)} ")
            append(artistLinks(resolveCreditArtists(credit, item.artists), onClick = { id, name -> navigator.openArtist(id, name) }))
        }
        if (countText.isNotEmpty()) {
            if (work.performers.isNotEmpty()) append(" · ")
            append(countText)
        }
    }
    val expandDesc = if (collapsed) S.common.expand else S.common.collapse
    val arrowRotation by animateFloatAsState(
        targetValue = if (collapsed) -90f else 0f,
        animationSpec = uiTween(WORK_ANIM_MS),
        label = "workArrowRotation"
    )

    Row(
        modifier.fillMaxWidth()
            .padding(top = if (item.workIndex == 0) 8.dp else 24.dp, bottom = 6.dp)
            .hoverable(hoverSource)
            .clip(RoundedCornerShape(6.dp))
            .clickable(onClick = onToggleCollapse)
            .pointerHoverIcon(PointerIcon.Hand)
            .padding(start = 12.dp, end = 4.dp, top = 6.dp, bottom = 6.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(Modifier.weight(1f)) {
            if (composer != null) {
                Text(
                    composer,
                    color = DesktopColors.TextGray,
                    fontSize = 12.sp,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
            Text(
                title,
                color = DesktopColors.TextPrimary,
                fontSize = 18.sp,
                fontWeight = FontWeight.SemiBold,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.padding(top = if (composer != null) 2.dp else 0.dp)
            )
            if (workTranslation != null) {
                Text(
                    workTranslation,
                    color = DesktopColors.TextGray,
                    fontSize = 13.sp,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.padding(top = 2.dp)
                )
            }
            if (metaText.isNotEmpty()) {
                Text(
                    metaText,
                    color = DesktopColors.TextGray,
                    fontSize = 12.sp,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.padding(top = 4.dp)
                )
            }
        }
        Row(
            horizontalArrangement = Arrangement.spacedBy(2.dp),
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier.padding(start = 8.dp)
        ) {
            if (!selectionActive) {
                val actionsRevealed = hovered || menuOpen
                HoverReveal(revealed = actionsRevealed, reserveSpace = true) {
                    DesktopTooltip(S.playlist.playWorkDesc) {
                        IconButton(
                            onClick = onPlayWork,
                            enabled = actionsRevealed,
                            modifier = Modifier.size(32.dp)
                        ) {
                            Icon(
                                MelodiaIcons.Play,
                                S.playlist.playWorkDesc,
                                tint = DesktopColors.TextPrimary,
                                modifier = Modifier.size(18.dp)
                            )
                        }
                    }
                }
                HoverReveal(revealed = actionsRevealed, reserveSpace = true) {
                    Box {
                        DesktopTooltip(S.playlist.moreActionsDesc) {
                            IconButton(
                                onClick = { menuOpen = true },
                                enabled = actionsRevealed,
                                modifier = Modifier.size(32.dp)
                            ) {
                                Icon(
                                    MelodiaIcons.MoreHoriz,
                                    S.playlist.moreActionsDesc,
                                    tint = DesktopColors.TextGray,
                                    modifier = Modifier.size(18.dp)
                                )
                            }
                        }
                        DesktopMenu(expanded = menuOpen, onDismiss = { menuOpen = false }) {
                            MenuItem(S.playlist.playNext, icon = MelodiaIcons.Queue, onClick = {
                                menuOpen = false
                                onPlayWorkNext()
                            })
                        }
                    }
                }
            }
            DesktopTooltip(expandDesc) {
                IconButton(onClick = onToggleCollapse, modifier = Modifier.size(32.dp)) {
                    Icon(
                        MelodiaIcons.ChevronDown,
                        expandDesc,
                        tint = DesktopColors.TextGray,
                        modifier = Modifier.size(18.dp).graphicsLayer { rotationZ = arrowRotation }
                    )
                }
            }
        }
    }
}
