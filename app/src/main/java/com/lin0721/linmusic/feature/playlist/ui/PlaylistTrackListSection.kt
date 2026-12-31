package com.lin0721.linmusic.feature.playlist.ui

import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.lin0721.linmusic.core.i18n.S
import com.lin0721.linmusic.core.model.Track
import com.lin0721.linmusic.core.platform.repository.RankTrend
import com.lin0721.linmusic.core.source.MusicPlatform
import com.lin0721.linmusic.core.ui.components.CollectToggleButton
import com.lin0721.linmusic.core.ui.components.LocalShowSongTranslation
import com.lin0721.linmusic.core.ui.components.MelodiaIconButton
import com.lin0721.linmusic.core.ui.components.SongRow
import com.lin0721.linmusic.core.ui.components.SongRowData
import com.lin0721.linmusic.core.ui.components.TrackSelectionUi
import com.lin0721.linmusic.core.ui.icons.ChevronUp
import com.lin0721.linmusic.core.ui.icons.MelodiaIcons
import com.lin0721.linmusic.core.ui.icons.MoreVert
import com.lin0721.linmusic.core.ui.theme.MelodiaSpacing
import com.lin0721.linmusic.core.ui.theme.uiSpec
import com.lin0721.linmusic.core.ui.theme.uiTween
import com.lin0721.linmusic.feature.home.ui.platform.PlatformHomeDensity
import com.lin0721.linmusic.feature.home.ui.platform.rememberPlatformHomeDensity
import com.lin0721.linmusic.feature.playlist.domain.AlbumWork
import com.lin0721.linmusic.feature.playlist.domain.AlbumWorkListItem
import com.lin0721.linmusic.feature.playlist.domain.formatWorkPerformers
import com.lin0721.linmusic.feature.playlist.presentation.formatTotalDuration

// 切歌单排序方式时的行位移动画：与 Library 筛选胶囊的增删动效同一套规格
private val trackPlacementSpec = spring<IntOffset>(
    dampingRatio = Spring.DampingRatioLowBouncy,
    stiffness = Spring.StiffnessMediumLow
)
private val trackFadeInSpec = spring<Float>(stiffness = Spring.StiffnessMedium)
private val trackFadeOutSpec = spring<Float>(stiffness = Spring.StiffnessMedium)

// ────────────────────────────────────────────────
// 歌曲列表：调用方需要按搜索关键字过滤好再传进来
// ────────────────────────────────────────────────
fun LazyListScope.playlistTrackItems(
    tracks: List<Track>,
    currentTrackId: String?,
    isPlaying: Boolean,
    likedSongIds: Set<Long> = emptySet(),
    isLoggedIn: Boolean = false,
    onPlaySong: (Track) -> Unit,
    onLikeClick: (Long) -> Unit = {},
    onQuickLike: (Long) -> Unit = {},
    showLikedBadge: Boolean = true,
    onOpenCollectSheet: (Long) -> Unit = {},
    onToggleLike: (Long, Boolean) -> Unit = { _, _ -> },
    onMoreClick: (Track) -> Unit,
    trackPlayCounts: Map<Long, Int> = emptyMap(),
    unplayableIds: Set<Long> = emptySet(),
    selectionUi: TrackSelectionUi = TrackSelectionUi(),
    // 混排进歌单的外部平台歌曲，歌名后显示来源角标
    externalPlatforms: Map<Long, MusicPlatform> = emptyMap(),
    showIndex: Boolean = false,
    showCover: Boolean = true,
    rank: PlaylistRankState? = null,
    animateItems: Boolean = false,
    onSwipeToQueue: ((Track) -> Unit)? = null
) {
    val activeTrackId = currentTrackId?.toLongOrNull()
    // 筛选后名次可能大于列表长度
    val maxIndex = maxOf(tracks.size, rank?.positions?.values?.maxOrNull() ?: 0)
    // 涨幅带百分号，位数多时把序号列撑宽，免得贴到封面
    val surgeDigits = rank?.trends?.values?.filter { it.trend == RankTrend.SURGE }?.maxOfOrNull { it.value.length + 1 } ?: 0
    val indexDigits = maxOf(maxIndex.toString().length, surgeDigits)
    // 序号与歌手页保持一致：显示的是歌曲在当前列表里的位置（搜索过滤后同样生效）
    itemsIndexed(tracks, key = { _, track -> track.id }, contentType = { _, _ -> "track" }) { index, track ->
        val selecting = selectionUi.active
        val platform = externalPlatforms[track.id]
        val rowData = remember(track, platform) {
            track.toSongRowData(platform = platform, titleOverride = null)
        }
        // 仅切排序时挂载 animateItem，避免搜索清空与跨屏定位并发时动画层重叠
        val rowModifier = if (animateItems) {
            Modifier.animateItem(uiSpec(trackFadeInSpec), uiSpec(trackPlacementSpec), uiSpec(trackFadeOutSpec))
        } else {
            Modifier
        }
        Box(modifier = rowModifier) {
            // 筛选或搜索后仍显示榜上的名次
            val rankPosition = rank?.let { it.positions[track.id] ?: (index + 1) }
            SongRow(
                data = rowData,
                isActive = activeTrackId == track.id,
                isPlaying = isPlaying,
                index = rankPosition ?: if (showIndex) index + 1 else null,
                indexDigits = indexDigits,
                indexSubLabel = rank?.trends?.get(track.id)?.shortLabel(S),
                highlightTopIndex = rank != null,
                showCover = showCover,
                // 多选态下不可播放的歌曲也能勾选
                enabled = selecting || track.id !in unplayableIds,
                copyable = !selecting,
                selectionChecked = if (selecting) track.id in selectionUi.selectedIds else null,
                onClick = { if (selecting) selectionUi.onToggle(track.id) else onPlaySong(track) },
                onSwipeToQueue = onSwipeToQueue?.let { cb -> { cb(track) } },
                trailingSlot = {
                    if (!selecting) {
                        rank?.daysOnRank?.get(track.id)?.takeIf { it > 0 }?.let { days ->
                            val wide = rememberPlatformHomeDensity() == PlatformHomeDensity.ExpandedLandscape
                            Text(
                                text = if (wide) S.playlist.rankDaysOnChart(days) else S.playlist.rankDaysShort(days),
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                fontSize = 12.sp,
                                modifier = Modifier.padding(end = MelodiaSpacing.xs)
                            )
                        }
                        PlaylistTrackTrailingSlot(
                            track = track,
                            likedSongIds = likedSongIds,
                            isLoggedIn = isLoggedIn,
                            showLikedBadge = showLikedBadge,
                            trackPlayCounts = trackPlayCounts,
                            onLikeClick = onLikeClick,
                            onQuickLike = onQuickLike,
                            onOpenCollectSheet = onOpenCollectSheet,
                            onMoreClick = onMoreClick,
                            selectionUi = selectionUi
                        )
                    }
                }
            )
        }
    }
}

// 古典专辑按作品分组渲染；未分组时调用方仍走 playlistTrackItems 保持零开销
fun LazyListScope.playlistAlbumWorkItems(
    items: List<AlbumWorkListItem>,
    totalTrackCount: Int,
    collapsedKeys: Set<String>,
    currentTrackId: String?,
    isPlaying: Boolean,
    likedSongIds: Set<Long> = emptySet(),
    isLoggedIn: Boolean = false,
    onPlaySong: (Track) -> Unit,
    onToggleWork: (String) -> Unit,
    onPlayWork: (AlbumWork) -> Unit,
    onAddWorkToPlayNext: (AlbumWork) -> Unit,
    onLikeClick: (Long) -> Unit = {},
    onQuickLike: (Long) -> Unit = {},
    showLikedBadge: Boolean = true,
    onOpenCollectSheet: (Long) -> Unit = {},
    onMoreClick: (Track) -> Unit,
    trackPlayCounts: Map<Long, Int> = emptyMap(),
    unplayableIds: Set<Long> = emptySet(),
    selectionUi: TrackSelectionUi = TrackSelectionUi(),
    externalPlatforms: Map<Long, MusicPlatform> = emptyMap(),
    showIndex: Boolean = false,
    showCover: Boolean = true,
    animateItems: Boolean = false,
    onSwipeToQueue: ((Track) -> Unit)? = null
) {
    val activeTrackId = currentTrackId?.toLongOrNull()
    val indexDigits = totalTrackCount.coerceAtLeast(1).toString().length
    items(
        items = items,
        key = { item ->
            when (item) {
                is AlbumWorkListItem.Header -> item.key
                is AlbumWorkListItem.MovementRow -> item.track.id
            }
        },
        contentType = { item ->
            when (item) {
                is AlbumWorkListItem.Header -> "work_header"
                is AlbumWorkListItem.MovementRow -> "track"
            }
        }
    ) { item ->
        val itemModifier = if (animateItems) {
            Modifier.animateItem(uiSpec(trackFadeInSpec), uiSpec(trackPlacementSpec), uiSpec(trackFadeOutSpec))
        } else {
            Modifier
        }
        when (item) {
            is AlbumWorkListItem.Header -> {
                Box(modifier = itemModifier) {
                    AlbumWorkHeaderRow(
                        workIndex = item.workIndex,
                        work = item.work,
                        workTranslation = item.workTranslation,
                        movementCount = item.movementCount,
                        totalDurationMs = item.totalDurationMs,
                        isCollapsed = item.key in collapsedKeys,
                        selecting = selectionUi.active,
                        onToggle = { onToggleWork(item.key) },
                        onPlayWork = { onPlayWork(item.work) },
                        onAddWorkToPlayNext = { onAddWorkToPlayNext(item.work) }
                    )
                }
            }
            is AlbumWorkListItem.MovementRow -> {
                val track = item.track
                val selecting = selectionUi.active
                val platform = externalPlatforms[track.id]
                val isInWork = item.workIndex != null
                val showTranslation = LocalShowSongTranslation.current
                val rowData = remember(track, platform, item.movementName, item.movementTranslation, item.showArtist, isInWork, showTranslation) {
                    val base = track.toSongRowData(platform = platform, titleOverride = item.movementName)
                    if (isInWork) {
                        // 译名与歌手共用第二行，复制时仍只取歌手
                        base.copy(
                            artist = listOfNotNull(
                                item.movementTranslation?.takeIf { showTranslation },
                                base.artist.takeIf { item.showArtist && it.isNotBlank() }
                            ).joinToString(" · "),
                            copyArtist = base.artist,
                            translatedName = null
                        )
                    } else {
                        base
                    }
                }
                val containerModifier = if (item.startsPlainSection) {
                    itemModifier.padding(top = MelodiaSpacing.md)
                } else {
                    itemModifier
                }
                Box(modifier = containerModifier) {
                    SongRow(
                        data = rowData,
                        isActive = activeTrackId == track.id,
                        isPlaying = isPlaying,
                        index = if (!isInWork && showIndex) item.trackIndex + 1 else null,
                        indexDigits = indexDigits,
                        showCover = showCover && !isInWork,
                        enabled = selecting || track.id !in unplayableIds,
                        copyable = !selecting,
                        selectionChecked = if (selecting) track.id in selectionUi.selectedIds else null,
                        onClick = { if (selecting) selectionUi.onToggle(track.id) else onPlaySong(track) },
                        onSwipeToQueue = onSwipeToQueue?.let { cb -> { cb(track) } },
                        trailingSlot = {
                            if (!selecting) {
                                PlaylistTrackTrailingSlot(
                                    track = track,
                                    likedSongIds = likedSongIds,
                                    isLoggedIn = isLoggedIn,
                                    showLikedBadge = showLikedBadge,
                                    trackPlayCounts = trackPlayCounts,
                                    onLikeClick = onLikeClick,
                                    onQuickLike = onQuickLike,
                                    onOpenCollectSheet = onOpenCollectSheet,
                                    onMoreClick = onMoreClick,
                                    selectionUi = selectionUi
                                )
                            }
                        }
                    )
                }
            }
        }
    }
}

private fun Track.toSongRowData(
    platform: MusicPlatform?,
    titleOverride: String?
): SongRowData = SongRowData(
    id = id,
    title = titleOverride?.takeIf { it.isNotBlank() } ?: name,
    copyTitle = name,
    artist = ar.joinToString(" • ") { it.name },
    coverUrl = al.picUrl,
    isVip = fee == 1,
    platform = platform,
    qualitySongId = id.takeIf { platform == null && id > 0L },
    maxBrLevel = privilege?.maxBrLevel,
    privilegeSt = privilege?.st,
    translatedName = translatedName
)

@Composable
private fun PlaylistTrackTrailingSlot(
    track: Track,
    likedSongIds: Set<Long>,
    isLoggedIn: Boolean,
    showLikedBadge: Boolean,
    trackPlayCounts: Map<Long, Int>,
    onLikeClick: (Long) -> Unit,
    onQuickLike: (Long) -> Unit,
    onOpenCollectSheet: (Long) -> Unit,
    onMoreClick: (Track) -> Unit,
    selectionUi: TrackSelectionUi
) {
    val p = S.playlist
    val playCount = trackPlayCounts[track.id]
    if (playCount != null) {
        Text(
            text = p.playTimesCount(playCount),
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            fontSize = 12.sp,
            modifier = Modifier.padding(end = MelodiaSpacing.xs)
        )
    } else if (isLoggedIn && showLikedBadge) {
        val isLiked = track.id in likedSongIds
        CollectToggleButton(
            collected = isLiked,
            onClick = {
                if (isLiked) {
                    onOpenCollectSheet(track.id)
                    onLikeClick(track.id)
                } else {
                    onQuickLike(track.id)
                }
            },
            modifier = Modifier.size(32.dp)
        )
    }
    MelodiaIconButton(
        onClick = { onMoreClick(track) },
        onLongClick = { selectionUi.onEnter(track.id) },
        modifier = Modifier.size(32.dp).padding(end = MelodiaSpacing.xs)
    ) {
        Icon(
            imageVector = MelodiaIcons.MoreVert,
            contentDescription = p.moreActionsDesc,
            tint = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.size(20.dp)
        )
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun AlbumWorkHeaderRow(
    workIndex: Int,
    work: AlbumWork,
    workTranslation: String?,
    movementCount: Int,
    totalDurationMs: Long,
    isCollapsed: Boolean,
    selecting: Boolean,
    onToggle: () -> Unit,
    onPlayWork: () -> Unit,
    onAddWorkToPlayNext: () -> Unit
) {
    val p = S.playlist
    val common = S.common
    val showTranslation = LocalShowSongTranslation.current
    var menuExpanded by remember { mutableStateOf(false) }
    val chevronRotation by animateFloatAsState(
        targetValue = if (isCollapsed) 180f else 0f,
        animationSpec = uiTween(200),
        label = "work_chevron_rotation"
    )
    val heading = work.heading
    val composer = work.composer?.takeIf { work.hasWorkName && it.isNotBlank() }
    val visibleWorkTranslation = workTranslation?.takeIf { showTranslation && it.isNotBlank() }
    val metaText = remember(work, movementCount, totalDurationMs, p) {
        buildList {
            val performers = formatWorkPerformers(work.performers, p::workRoleLabel)
            if (performers.isNotEmpty()) add(performers)
            // 单曲的作曲家分组不重复歌曲行已有的时长
            if (!work.hasWorkName && movementCount == 1) return@buildList
            if (movementCount > 0) {
                add(if (work.hasWorkName) p.workMovementCount(movementCount) else p.songCountShort(movementCount))
            }
            if (totalDurationMs > 0L) add(formatTotalDuration(totalDurationMs, p))
        }.joinToString(" · ")
    }

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .combinedClickable(
                onClick = onToggle,
                onLongClickLabel = p.moreActionsDesc,
                onLongClick = if (selecting) null else ({ menuExpanded = true })
            )
            .padding(
                start = MelodiaSpacing.md,
                end = MelodiaSpacing.sm,
                top = if (workIndex > 0) MelodiaSpacing.lg else MelodiaSpacing.sm,
                bottom = MelodiaSpacing.xs
            ),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(MelodiaSpacing.xs)
    ) {
        Column(modifier = Modifier.weight(1f)) {
            DropdownMenu(
                expanded = menuExpanded,
                onDismissRequest = { menuExpanded = false }
            ) {
                DropdownMenuItem(
                    text = { Text(p.playWorkDesc, fontSize = 14.sp) },
                    onClick = {
                        menuExpanded = false
                        onPlayWork()
                    }
                )
                DropdownMenuItem(
                    text = { Text(p.playNext, fontSize = 14.sp) },
                    onClick = {
                        menuExpanded = false
                        onAddWorkToPlayNext()
                    }
                )
            }
            if (composer != null) {
                Text(
                    text = composer,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    fontSize = 12.sp,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Spacer(Modifier.height(MelodiaSpacing.xxs))
            }
            if (heading != null) {
                Text(
                    text = heading,
                    color = MaterialTheme.colorScheme.onSurface,
                    fontSize = 17.sp,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
            }
            if (visibleWorkTranslation != null) {
                Spacer(Modifier.height(MelodiaSpacing.xxs))
                Text(
                    text = visibleWorkTranslation,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    fontSize = 13.sp,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
            if (metaText.isNotEmpty()) {
                Spacer(Modifier.height(MelodiaSpacing.xxs))
                Text(
                    text = metaText,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    fontSize = 12.sp,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
        MelodiaIconButton(
            onClick = onToggle,
            modifier = Modifier.size(32.dp)
        ) {
            Icon(
                imageVector = MelodiaIcons.ChevronUp,
                contentDescription = if (isCollapsed) common.expand else common.collapse,
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier
                    .size(20.dp)
                    .graphicsLayer { rotationZ = chevronRotation }
            )
        }
    }
}
