package com.lin0721.linmusic.feature.playlist.ui

import androidx.compose.foundation.layout.offset
import com.lin0721.linmusic.core.ui.components.ShortSplitIconBleed
import com.lin0721.linmusic.core.source.MusicPlatform
import com.lin0721.linmusic.core.plugin.isPluginCollectionId
import com.lin0721.linmusic.core.ui.components.PlayPauseIcon
import androidx.compose.animation.animateColorAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.LinkAnnotation
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextLinkStyles
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.withLink
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.lin0721.linmusic.core.i18n.S
import com.lin0721.linmusic.core.ui.components.MelodiaIconButton
import com.lin0721.linmusic.core.ui.theme.MelodiaColors
import com.lin0721.linmusic.core.ui.theme.MelodiaSpacing
import com.lin0721.linmusic.core.ui.theme.headerCoverBase
import com.lin0721.linmusic.core.ui.theme.smoothVerticalGradient
import com.lin0721.linmusic.core.model.Artist
import com.lin0721.linmusic.core.model.PlaylistDetail
import com.lin0721.linmusic.core.ui.theme.uiTween
import com.lin0721.linmusic.core.ui.icons.MelodiaIcons
import com.lin0721.linmusic.core.ui.icons.CheckCircleFilled
import com.lin0721.linmusic.core.ui.icons.Shuffle
import com.lin0721.linmusic.core.ui.icons.AddCircle
import com.lin0721.linmusic.core.ui.icons.Download
import com.lin0721.linmusic.core.ui.icons.MoreVert
import com.lin0721.linmusic.core.ui.icons.Share
import com.lin0721.linmusic.core.ui.icons.Comment

// ────────────────────────────────────────────────────────────────────────────
// 全出血 Hero（LazyColumn Item 1）
// 封面区包含 overlayHeight 的内边距，使封面在透明 overlay 下方自然显示
// ────────────────────────────────────────────────────────────────────────────
@Composable
fun PlaylistHeaderItem(
    playlist: PlaylistDetail,
    totalTrackCount: Int,
    coverSize: Dp,
    progressProvider: () -> Float,
    statusBarHeight: Dp,
    dominantColor: Color,
    onColorCalculated: (Color) -> Unit,
    onPlayAll: () -> Unit,
    onShuffleToggle: () -> Unit,
    isShuffleActive: Boolean,
    isCurrentlyPlayingThis: Boolean,
    isSubscribed: Boolean,
    onSubscribeClick: () -> Unit,
    onCommentsClick: () -> Unit,
    onMoreClick: () -> Unit,
    // "我喜欢的音乐"是系统歌单，收藏/更多这两项对它没有意义，改成分享+下载
    isLikedSongsPlaylistView: Boolean = false,
    // 自建歌单不能收藏自己，隐藏收藏按钮；分享/下载对自建、订阅他人的歌单都通用
    isOwnedPlaylist: Boolean = false,
    onShareClick: () -> Unit = {},
    onDownloadClick: () -> Unit = {},
    onHistoryClick: () -> Unit = {},
    selectedHistoryDate: String = "今天",
    onCreatorClick: (Long) -> Unit = {},
    // 播放按钮在根坐标系下的实时位置（用于顶层叠加的按钮跟手滑动、到位后锁停）
    onPlayButtonPositioned: (LayoutCoordinates) -> Unit = {},
    canSubscribe: Boolean = !isLikedSongsPlaylistView && !isOwnedPlaylist && !isPluginCollectionId(playlist.id),
    canComment: Boolean = !isPluginCollectionId(playlist.id),
    canShare: Boolean = !isPluginCollectionId(playlist.id),
    isKugou: Boolean = false,
    overlayLikedHeart: Boolean = false,
    platform: MusicPlatform = if (isKugou) MusicPlatform.KUGOU else MusicPlatform.NETEASE,
    isAlbum: Boolean = false,
    artistEntityIds: Map<Long, String> = emptyMap(),
    onArtistClick: (Long) -> Unit = {}
) {
    var showDescriptionSheet by remember { mutableStateOf(false) }

    // 只有标题随折叠渐隐（40%-80%），跟顶栏小标题的淡入
    // 区间（60%-100%）有重叠形成交错过渡；创建者/简介/歌曲数/操作按钮不做特殊处理，
    // 当作普通内容随手指滚动划走即可
    val animatedDominant by animateColorAsState(
        targetValue = dominantColor,
        animationSpec = uiTween(800),
        label = "playlist_header_color"
    )
    val gradientTop = headerCoverBase(animatedDominant, 0.35f) ?: MelodiaColors.PageFill
    val bgDark = MelodiaColors.PageFill
    Column(
        modifier = Modifier
            .fillMaxWidth()
            // 封面主色余弦平滑过渡到背景色，消除暗阶断层
            .background(Brush.smoothVerticalGradient(from = gradientTop, to = bgDark))
    ) {
        // 封面：与操作区的返回键水平对齐
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .padding(top = statusBarHeight + MelodiaSpacing.md, bottom = MelodiaSpacing.md),
            contentAlignment = Alignment.Center
        ) {
            PlaylistCoverCard(
                coverUrl = playlist.coverImgUrl,
                title = playlist.name,
                coverSize = coverSize,
                onColorCalculated = onColorCalculated,
                overlayLikedHeart = overlayLikedHeart,
                modifier = Modifier.graphicsLayer {
                    alpha = 1f - (progressProvider() / 0.65f).coerceIn(0f, 1f)
                }
            )
        }

        // 歌单信息与操作行：普通内容，随列表正常滚动划走，不做特殊处理
        PlaylistMetaBlock(
            playlist = playlist,
            totalTrackCount = totalTrackCount,
            selectedHistoryDate = selectedHistoryDate,
            isKugou = isKugou,
            platform = platform,
            isAlbum = isAlbum,
            artistEntityIds = artistEntityIds,
            onCreatorClick = onCreatorClick,
            onArtistClick = onArtistClick,
            onOpenDescription = { showDescriptionSheet = true },
            titleModifier = Modifier.graphicsLayer {
                alpha = 1f - ((progressProvider() - 0.4f) / 0.4f).coerceIn(0f, 1f)
            },
            modifier = Modifier.padding(horizontal = MelodiaSpacing.md)
        )

        if (playlist.id != -1L && playlist.id != -2L) {
            PlaylistHeaderActionsRow(
                isSubscribed = isSubscribed,
                onSubscribeClick = onSubscribeClick,
                onCommentsClick = onCommentsClick,
                onShareClick = onShareClick,
                onDownloadClick = onDownloadClick,
                onMoreClick = onMoreClick,
                onShuffleToggle = onShuffleToggle,
                isShuffleActive = isShuffleActive,
                isCurrentlyPlayingThis = isCurrentlyPlayingThis,
                onPlayAll = onPlayAll,
                canSubscribe = canSubscribe,
                canComment = canComment,
                canShare = canShare,
                isLikedSongsPlaylistView = isLikedSongsPlaylistView,
                isOwnedPlaylist = isOwnedPlaylist,
                showPlayButton = false,
                onPlayButtonPositioned = onPlayButtonPositioned,
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(start = MelodiaSpacing.sm, end = MelodiaSpacing.md)
                    .padding(vertical = 14.dp)
            )
        }
    }

    if (showDescriptionSheet) {
        PlaylistDescriptionSheet(
            playlist = playlist,
            overlayLikedHeart = overlayLikedHeart,
            onDismiss = { showDescriptionSheet = false }
        )
    }
}

@Composable
internal fun rememberHistoryDateLabel(selectedHistoryDate: String): String {
    val p = S.playlist
    return remember(selectedHistoryDate, p) {
        val parts = selectedHistoryDate.split("-").map { it.toIntOrNull() }
        val (y, m, d) = if (parts.size == 3) parts else listOf(null, null, null)
        when {
            selectedHistoryDate == "今天" -> {
                val cal = java.util.Calendar.getInstance()
                p.historyFullDate(
                    cal.get(java.util.Calendar.YEAR),
                    cal.get(java.util.Calendar.MONTH) + 1,
                    cal.get(java.util.Calendar.DAY_OF_MONTH)
                )
            }
            y != null && m != null && d != null -> p.historyFullDate(y, m, d)
            else -> selectedHistoryDate
        }
    }
}

// compact 用于矮屏分栏，间距和随机键收小一档
@Composable
internal fun PlaylistHeaderActionsRow(
    isSubscribed: Boolean,
    onSubscribeClick: () -> Unit,
    onCommentsClick: () -> Unit,
    onShareClick: () -> Unit,
    onDownloadClick: () -> Unit,
    onMoreClick: () -> Unit,
    onShuffleToggle: () -> Unit,
    isShuffleActive: Boolean,
    isCurrentlyPlayingThis: Boolean,
    onPlayAll: () -> Unit,
    canSubscribe: Boolean,
    canComment: Boolean,
    canShare: Boolean,
    isLikedSongsPlaylistView: Boolean,
    isOwnedPlaylist: Boolean,
    modifier: Modifier = Modifier,
    compact: Boolean = false,
    // 为 false 时播放键透明，只占位并上报位置，可见的那个是 PlaylistDockedPlayButton
    showPlayButton: Boolean = true,
    onPlayButtonPositioned: (LayoutCoordinates) -> Unit = {}
) {
    val p = S.playlist
    val common = S.common
    val iconGap = if (compact) 2.dp else MelodiaSpacing.sm
    Row(
        modifier = modifier,
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Row(
            modifier = if (compact) Modifier.offset(x = -ShortSplitIconBleed) else Modifier,
            horizontalArrangement = Arrangement.spacedBy(iconGap),
            verticalAlignment = Alignment.CenterVertically
        ) {
            if (canSubscribe) {
                MelodiaIconButton(onClick = onSubscribeClick) {
                    Icon(
                        imageVector = if (isSubscribed) MelodiaIcons.CheckCircleFilled else MelodiaIcons.AddCircle,
                        contentDescription = if (isSubscribed) p.unsubscribeDesc else p.subscribeDesc,
                        tint = if (isSubscribed) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.size(24.dp)
                    )
                }
            }
            if (canComment) {
                MelodiaIconButton(onClick = onCommentsClick) {
                    Icon(
                        imageVector = MelodiaIcons.Comment,
                        contentDescription = p.commentsDesc,
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.size(24.dp)
                    )
                }
            }
            if (canShare) {
                MelodiaIconButton(onClick = onShareClick) {
                    Icon(
                        imageVector = MelodiaIcons.Share,
                        contentDescription = p.shareDesc,
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.size(24.dp)
                    )
                }
            }
            // 订阅他人的歌单不在顶部放下载入口，收进"更多"里；系统歌单和自建歌单顶部保留
            if (isLikedSongsPlaylistView || isOwnedPlaylist) {
                MelodiaIconButton(onClick = onDownloadClick) {
                    Icon(
                        imageVector = MelodiaIcons.Download,
                        contentDescription = common.download,
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.size(24.dp)
                    )
                }
            }
            // "更多"固定放最右侧
            if (!isLikedSongsPlaylistView) {
                MelodiaIconButton(onClick = onMoreClick) {
                    Icon(
                        imageVector = MelodiaIcons.MoreVert,
                        contentDescription = p.moreDesc,
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.size(24.dp)
                    )
                }
            }
        }
        Row(
            horizontalArrangement = Arrangement.spacedBy(iconGap),
            verticalAlignment = Alignment.CenterVertically
        ) {
            MelodiaIconButton(
                onClick = onShuffleToggle,
                modifier = Modifier.size(if (compact) 44.dp else 48.dp)
            ) {
                Icon(
                    MelodiaIcons.Shuffle,
                    p.shufflePlay,
                    tint = if (isShuffleActive) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.size(if (compact) 24.dp else 28.dp)
                )
            }
            FloatingActionButton(
                onClick = onPlayAll,
                containerColor = MaterialTheme.colorScheme.primary,
                shape = CircleShape,
                modifier = Modifier
                    .size(if (compact && showPlayButton) 50.dp else 56.dp)
                    .onGloballyPositioned(onPlayButtonPositioned)
                    .alpha(if (showPlayButton) 1f else 0f)
            ) {
                PlayPauseIcon(
                    isPlaying = isCurrentlyPlayingThis,
                    tint = MaterialTheme.colorScheme.onPrimary,
                    size = if (compact) 26.dp else 32.dp,
                    contentDescription = if (isCurrentlyPlayingThis) p.pauseDesc else p.playDesc
                )
            }
        }
    }
}

// 专辑署名行「专辑 · 歌手 · 年份」，歌手可分别点击；歌手与年份都缺失时返回 null
internal fun albumByline(
    typeLabel: String,
    artists: List<Artist>,
    year: Int,
    linkColor: Color,
    isLinkable: (Long) -> Boolean,
    onArtistClick: (Long) -> Unit
): AnnotatedString? {
    val namedArtists = artists.filter { it.name.isNotBlank() }
    if (namedArtists.isEmpty() && year <= 0) return null
    val linkStyles = TextLinkStyles(style = SpanStyle(color = linkColor))
    return buildAnnotatedString {
        append(typeLabel)
        namedArtists.forEachIndexed { index, artist ->
            append(if (index == 0) " · " else " / ")
            if (isLinkable(artist.id)) {
                withLink(LinkAnnotation.Clickable("artist_${artist.id}", linkStyles) { onArtistClick(artist.id) }) {
                    append(artist.name)
                }
            } else {
                append(artist.name)
            }
        }
        if (year > 0) append(" · $year")
    }
}
