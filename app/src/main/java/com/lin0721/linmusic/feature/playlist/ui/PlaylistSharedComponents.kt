package com.lin0721.linmusic.feature.playlist.ui

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FloatingActionButton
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil3.compose.AsyncImage
import coil3.compose.SubcomposeAsyncImage
import coil3.request.ImageRequest
import coil3.request.crossfade
import com.lin0721.linmusic.LocalBottomOverlayInset
import com.lin0721.linmusic.core.download.yearFromEpochMillis
import com.lin0721.linmusic.core.i18n.S
import com.lin0721.linmusic.core.model.PlaylistDetail
import com.lin0721.linmusic.core.model.Track
import com.lin0721.linmusic.core.source.MusicPlatform
import com.lin0721.linmusic.core.ui.components.CoverPlaceholder
import com.lin0721.linmusic.core.ui.components.CoverPreviewBounds
import com.lin0721.linmusic.core.ui.components.LikedHeartCoverOverlay
import com.lin0721.linmusic.core.ui.components.LoadMoreError
import com.lin0721.linmusic.core.ui.components.LocalCoverPreview
import com.lin0721.linmusic.core.ui.components.PlatformBadge
import com.lin0721.linmusic.core.ui.components.platformScopedLabel
import com.lin0721.linmusic.core.ui.components.showsPlatformBadge
import com.lin0721.linmusic.core.ui.components.toCoverPreviewBounds
import com.lin0721.linmusic.core.ui.components.toSizedCoverUrl
import com.lin0721.linmusic.core.ui.icons.ChevronRight
import com.lin0721.linmusic.core.ui.icons.Locate
import com.lin0721.linmusic.core.ui.icons.MelodiaIcons
import com.lin0721.linmusic.core.ui.theme.MelodiaSpacing
import com.lin0721.linmusic.core.ui.theme.RadiusCompact
import com.lin0721.linmusic.core.ui.theme.extractBaseColorFromUrl
import com.lin0721.linmusic.core.ui.theme.themedShadow
import com.lin0721.linmusic.core.ui.theme.uiEnter
import com.lin0721.linmusic.core.ui.theme.uiExit

// 歌单封面卡片：独立取色、长按全屏预览、「我喜欢」红心叠层
@Composable
internal fun PlaylistCoverCard(
    coverUrl: String,
    title: String,
    coverSize: Dp,
    onColorCalculated: (Color) -> Unit,
    modifier: Modifier = Modifier,
    overlayLikedHeart: Boolean = false
) {
    val context = LocalContext.current
    val coverPreview = LocalCoverPreview.current
    val haptic = LocalHapticFeedback.current
    var coverBounds by remember { mutableStateOf<CoverPreviewBounds?>(null) }
    val sizeParam = if (coverSize > 280.dp) "600y600" else "400y400"
    val cachedCoverUrl = coverUrl.toSizedCoverUrl(sizeParam) ?: ""
    val coverRequest = remember(cachedCoverUrl) {
        ImageRequest.Builder(context)
            .data(cachedCoverUrl.ifBlank { null })
            .crossfade(true)
            .build()
    }
    LaunchedEffect(coverUrl) {
        if (coverUrl.isNotEmpty()) {
            onColorCalculated(extractBaseColorFromUrl(context, coverUrl))
        }
    }
    Box(
        modifier = modifier
            .size(coverSize)
            .onGloballyPositioned { coverBounds = it.toCoverPreviewBounds() }
            .themedShadow(elevation = 16.dp, shape = RoundedCornerShape(RadiusCompact), clip = false)
            .clip(RoundedCornerShape(RadiusCompact))
            .then(
                if (coverUrl.isNotBlank()) {
                    Modifier.pointerInput(cachedCoverUrl, title) {
                        detectTapGestures(
                            onLongPress = {
                                haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                                coverPreview.open(cachedCoverUrl, title, coverBounds)
                            }
                        )
                    }
                } else {
                    Modifier
                }
            )
    ) {
        SubcomposeAsyncImage(
            model = coverRequest,
            contentDescription = title,
            contentScale = ContentScale.Crop,
            loading = { CoverPlaceholder() },
            error = { CoverPlaceholder() },
            modifier = Modifier.fillMaxSize()
        )
        if (overlayLikedHeart && coverUrl.isNotBlank()) {
            // 矮平板上封面会被压到 coverSize 以下，红心按实际尺寸画
            BoxWithConstraints(modifier = Modifier.matchParentSize()) {
                LikedHeartCoverOverlay(maxWidth)
            }
        }
    }
}

// 歌单/专辑/每日推荐/听歌排行共用信息块：歌名、创建者/专辑署名、简介、数量
@Composable
internal fun PlaylistMetaBlock(
    playlist: PlaylistDetail,
    totalTrackCount: Int,
    selectedHistoryDate: String,
    isKugou: Boolean,
    platform: MusicPlatform,
    isAlbum: Boolean,
    artistEntityIds: Map<Long, String>,
    onCreatorClick: (Long) -> Unit,
    onArtistClick: (Long) -> Unit,
    onOpenDescription: () -> Unit,
    modifier: Modifier = Modifier,
    titleModifier: Modifier = Modifier,
    titleFontSize: TextUnit = 22.sp,
    // 平板字号与行距加码
    large: Boolean = false,
    // 关掉后不显示「展开」，点简介本身看全文
    showExpand: Boolean = true
) {
    val p = S.playlist
    val metaFontSize = if (large) 15.sp else 13.sp
    val bodyFontSize = if (large) 13.5.sp else 12.sp
    val common = S.common
    var hasDescOverflow by remember(playlist.description) { mutableStateOf(false) }
    val displayDateStr = rememberHistoryDateLabel(selectedHistoryDate)

    Column(modifier = modifier) {
        Text(
            text = playlist.name,
            color = MaterialTheme.colorScheme.onSurface,
            fontWeight = FontWeight.Bold,
            fontSize = titleFontSize,
            lineHeight = if (large) titleFontSize * 1.18f else TextUnit.Unspecified,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
            modifier = titleModifier
        )
        Spacer(Modifier.height(if (large) 10.dp else 6.dp))
        when (playlist.id) {
            -1L -> {
                Text(displayDateStr, color = MaterialTheme.colorScheme.onSurfaceVariant, fontSize = metaFontSize)
            }
            -2L -> {
                Text(
                    platformScopedLabel(MusicPlatform.NETEASE, p.recordStatsSubtitle),
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    fontSize = metaFontSize
                )
            }
            else -> {
                val creator = playlist.creator
                val creatorModifier = if (!isKugou && creator != null && creator.userId > 0L) {
                    Modifier.clickable { onCreatorClick(creator.userId) }
                } else {
                    Modifier
                }
                val albumByline = if (creator == null && isAlbum) {
                    albumByline(
                        typeLabel = p.typeAlbum,
                        artists = playlist.artists,
                        year = yearFromEpochMillis(playlist.albumPublishTime),
                        linkColor = MaterialTheme.colorScheme.onSurface,
                        isLinkable = { it > 0L || it in artistEntityIds },
                        onArtistClick = onArtistClick
                    )
                } else {
                    null
                }
                val showBadge = isKugou && showsPlatformBadge(platform)
                if (creator != null || albumByline != null || showBadge) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        modifier = creatorModifier
                    ) {
                        if (creator != null) {
                            AsyncImage(
                                model = if (isKugou) creator.avatarUrl.ifBlank { null } else "${creator.avatarUrl}?param=50y50",
                                contentDescription = null,
                                modifier = Modifier
                                    .size(if (large) 22.dp else 20.dp)
                                    .clip(CircleShape)
                            )
                            Text(
                                text = creator.nickname,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                fontSize = metaFontSize,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.weight(1f, fill = false)
                            )
                        } else if (albumByline != null) {
                            Text(
                                text = albumByline,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                fontSize = metaFontSize,
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.weight(1f, fill = false)
                            )
                        }
                        if (showBadge) PlatformBadge(platform)
                    }
                }
                val description = remember(playlist.description, large) {
                    // 只露两行，换行和空行并掉，免得开头的空行把正文挤没
                    if (large) playlist.description?.trim()?.replace(Regex("\\s*\\n\\s*"), " ") else playlist.description
                }
                if (!description.isNullOrBlank()) {
                    Spacer(Modifier.height(if (large) 10.dp else MelodiaSpacing.xs))
                    Text(
                        text = description,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        fontSize = bodyFontSize,
                        lineHeight = if (large) bodyFontSize * 1.45f else TextUnit.Unspecified,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                        onTextLayout = { result ->
                            if (result.hasVisualOverflow) hasDescOverflow = true
                        },
                        modifier = if (!showExpand || hasDescOverflow) {
                            Modifier.clickable(onClick = onOpenDescription)
                        } else {
                            Modifier
                        }
                    )
                    if (showExpand && hasDescOverflow) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier
                                .clickable(onClick = onOpenDescription)
                                .padding(top = 2.dp)
                        ) {
                            Text(
                                text = common.expand,
                                color = MaterialTheme.colorScheme.primary,
                                fontSize = 12.sp,
                                fontWeight = FontWeight.Medium
                            )
                            Icon(
                                imageVector = MelodiaIcons.ChevronRight,
                                contentDescription = p.expandDescriptionDesc,
                                tint = MaterialTheme.colorScheme.primary,
                                modifier = Modifier.size(14.dp)
                            )
                        }
                    }
                }
            }
        }
        Spacer(Modifier.height(if (large) MelodiaSpacing.sm else MelodiaSpacing.xs))
        val playCountFormatted = playlist.playCount.takeIf { it > 0 }?.let { p.formatCompactPlayCount(it) }
        Text(
            text = p.trackCountSummary(totalTrackCount, playCountFormatted),
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            fontSize = bodyFontSize,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
    }
}

// 右下角定位当前播放歌曲悬浮按钮
@Composable
internal fun BoxScope.PlaylistLocateFab(
    isLoadingMoreTracks: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    FloatingActionButton(
        onClick = onClick,
        containerColor = MaterialTheme.colorScheme.primary,
        shape = CircleShape,
        modifier = modifier
            .align(Alignment.BottomEnd)
            .padding(end = 16.dp, bottom = LocalBottomOverlayInset.current + 16.dp)
            .size(48.dp)
    ) {
        if (isLoadingMoreTracks) {
            CircularProgressIndicator(
                modifier = Modifier.size(20.dp),
                color = MaterialTheme.colorScheme.onPrimary,
                strokeWidth = 2.dp
            )
        } else {
            Icon(
                imageVector = MelodiaIcons.Locate,
                contentDescription = S.playlist.locatePlayingDesc,
                tint = MaterialTheme.colorScheme.onPrimary
            )
        }
    }
}

// 三种布局共用的列表主体：自建胶囊、加载/榜单切换、歌曲、分页、推荐区、搜索留白
internal fun LazyListScope.playlistBodyItems(
    playlist: PlaylistDetail,
    showOwnedActionPills: Boolean,
    searchFullyRevealed: Boolean,
    sortOption: PlaylistSortOption,
    onAddMusicClick: () -> Unit,
    onEditOrderClick: () -> Unit,
    onSortOptionReset: () -> Unit,
    onOpenSortSheet: () -> Unit,
    onEditInfoClick: () -> Unit,
    historySongsLoading: Boolean,
    historyLoadingHeight: Dp = 200.dp,
    rank: PlaylistRankState?,
    onRetryRankSwitch: () -> Unit,
    trackItems: LazyListScope.() -> Unit,
    isLoadingMoreTracks: Boolean,
    loadMoreTracksError: String?,
    onLoadMoreTracks: () -> Unit,
    recommendedSongs: List<Track>,
    currentTrackId: String?,
    isPlaying: Boolean,
    onRefreshRecommendations: () -> Unit,
    onPlayRecommendedSong: (Track) -> Unit,
    onAddRecommendSong: (Track) -> Unit,
    onAddToPlayNext: (Track) -> Unit,
    searchBarRevealState: SearchBarRevealState,
    actionPillsTopPadding: Dp = 0.dp,
    recommendShowIndex: Boolean = false
) {
    if (showOwnedActionPills) {
        item(key = "action_pills") {
            // 分栏时它是第 0 项，收到零高会被算作已滚过，再展开就停在视口上方
            Box(modifier = Modifier.heightIn(min = 1.dp)) {
                AnimatedVisibility(
                    visible = !searchFullyRevealed,
                    enter = uiEnter(fadeIn() + expandVertically(expandFrom = Alignment.Top)),
                    exit = uiExit(fadeOut() + shrinkVertically(shrinkTowards = Alignment.Top))
                ) {
                    PlaylistActionPillsRow(
                        isTracksEmpty = playlist.tracks.isEmpty(),
                        currentSortOption = sortOption,
                        onAddMusicClick = onAddMusicClick,
                        onEditOrderClick = {
                            // 拖拽排的是歌单真实顺序，进入前先把本地排序视图切回默认
                            onSortOptionReset()
                            onEditOrderClick()
                        },
                        onSortClick = onOpenSortSheet,
                        onEditInfoClick = onEditInfoClick,
                        modifier = Modifier.padding(top = actionPillsTopPadding)
                    )
                }
            }
        }
    }

    val rankSwitching = rank != null && (rank.isSwitching || rank.switchError != null)
    if (historySongsLoading) {
        item(key = "history_songs_loading") {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(historyLoadingHeight),
                contentAlignment = Alignment.Center
            ) {
                CircularProgressIndicator(color = MaterialTheme.colorScheme.primary)
            }
        }
    } else if (rank != null && rankSwitching) {
        rankSwitchItem(rank, onRetryRankSwitch)
    } else {
        trackItems()

        if (isLoadingMoreTracks) {
            item(key = "track_load_more") {
                Box(
                    modifier = Modifier.fillMaxWidth().padding(vertical = 16.dp),
                    contentAlignment = Alignment.Center
                ) {
                    CircularProgressIndicator(color = MaterialTheme.colorScheme.primary)
                }
            }
        }
        loadMoreTracksError?.let { message ->
            item(key = "track_load_more_error") { LoadMoreError(message, onLoadMoreTracks) }
        }
    }

    if (recommendedSongs.isNotEmpty() && !searchFullyRevealed) {
        playlistRecommendItems(
            recommendedSongs = recommendedSongs,
            currentTrackId = currentTrackId,
            isPlaying = isPlaying,
            onRefreshRecommendations = onRefreshRecommendations,
            onPlaySong = onPlayRecommendedSong,
            onAddRecommendSong = onAddRecommendSong,
            showIndex = recommendShowIndex,
            onSwipeToQueue = onAddToPlayNext
        )
    }

    searchRevealBottomSpacer(searchBarRevealState)
}
