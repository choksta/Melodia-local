package com.lin0721.linmusic.feature.home.ui.platform

import androidx.compose.animation.animateColorAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.onPlaced
import androidx.compose.ui.layout.positionInParent
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.lin0721.linmusic.core.i18n.S
import com.lin0721.linmusic.core.platform.UnifiedPlaylist
import com.lin0721.linmusic.core.platform.repository.MusicRegion
import com.lin0721.linmusic.core.platform.repository.UnifiedRankSong
import com.lin0721.linmusic.core.ui.components.AntiFlickerCoverImage
import com.lin0721.linmusic.core.ui.components.LoadMoreError
import com.lin0721.linmusic.core.ui.icons.MelodiaIcons
import com.lin0721.linmusic.core.ui.icons.Pause
import com.lin0721.linmusic.core.ui.icons.Play
import com.lin0721.linmusic.core.ui.interaction.pressable
import com.lin0721.linmusic.core.ui.theme.LocalMelodiaOrientationClass
import com.lin0721.linmusic.core.ui.theme.LocalMelodiaShortHeight
import com.lin0721.linmusic.core.ui.theme.LocalMelodiaWindowSizeClass
import com.lin0721.linmusic.core.ui.theme.LocalUiMotion
import com.lin0721.linmusic.core.ui.theme.MelodiaColors
import com.lin0721.linmusic.core.ui.theme.MelodiaOrientationClass
import com.lin0721.linmusic.core.ui.theme.MelodiaPress
import com.lin0721.linmusic.core.ui.theme.MelodiaWindowSizeClass
import com.lin0721.linmusic.core.ui.theme.RadiusCompact
import com.lin0721.linmusic.core.ui.theme.TabColorDurationMs
import com.lin0721.linmusic.core.ui.theme.uiTween
import com.lin0721.linmusic.feature.home.ui.HomeCardGap
import com.lin0721.linmusic.feature.home.ui.HomeEdgePadding
import com.lin0721.linmusic.feature.home.ui.HomeSectionTitle
import com.lin0721.linmusic.feature.home.ui.rememberHomeCardWidth
import com.lin0721.linmusic.feature.home.ui.withCoverParam
import kotlinx.coroutines.flow.distinctUntilChanged

// 四档排版密度，按内容区窗口断点、方向与矮屏判定
internal enum class PlatformHomeDensity {
    Compact,
    ExpandedPortrait,
    ExpandedLandscape,
    ShortLandscape
}

@Composable
internal fun rememberPlatformHomeDensity(): PlatformHomeDensity {
    val isShortHeight = LocalMelodiaShortHeight.current
    val windowSizeClass = LocalMelodiaWindowSizeClass.current
    val orientationClass = LocalMelodiaOrientationClass.current
    return when {
        isShortHeight -> PlatformHomeDensity.ShortLandscape
        windowSizeClass == MelodiaWindowSizeClass.Expanded && orientationClass == MelodiaOrientationClass.Landscape ->
            PlatformHomeDensity.ExpandedLandscape
        windowSizeClass == MelodiaWindowSizeClass.Expanded -> PlatformHomeDensity.ExpandedPortrait
        else -> PlatformHomeDensity.Compact
    }
}

// 按列分行的公共网格，避免 FlowRow + weight 在部分设备上少排一列
@Composable
internal fun <T> PlatformColumnGrid(
    items: List<T>,
    columns: Int,
    modifier: Modifier = Modifier,
    horizontalSpacing: Dp = 12.dp,
    verticalSpacing: Dp = 12.dp,
    itemContent: @Composable (index: Int, item: T, modifier: Modifier) -> Unit
) {
    val safeColumns = columns.coerceAtLeast(1)
    val rows = remember(items, safeColumns) { items.chunked(safeColumns) }
    Column(
        modifier = modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(verticalSpacing)
    ) {
        rows.forEachIndexed { rowIndex, rowItems ->
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(horizontalSpacing),
                verticalAlignment = Alignment.Top
            ) {
                rowItems.forEachIndexed { colIndex, item ->
                    itemContent(rowIndex * safeColumns + colIndex, item, Modifier.weight(1f))
                }
                repeat(safeColumns - rowItems.size) {
                    Spacer(modifier = Modifier.weight(1f))
                }
            }
        }
    }
}

@Composable
internal fun PlatformCirclePlayButton(
    isPlaying: Boolean = false,
    contentDescription: String,
    onClick: () -> Unit,
    size: Dp = 44.dp,
    iconSize: Dp = 22.dp,
    modifier: Modifier = Modifier
) {
    Box(
        modifier = modifier
            .size(size)
            .pressable(MelodiaPress.Icon, shape = CircleShape, role = Role.Button, onClick = onClick)
            .clip(CircleShape)
            .background(MelodiaColors.Accent),
        contentAlignment = Alignment.Center
    ) {
        Icon(
            imageVector = if (isPlaying) MelodiaIcons.Pause else MelodiaIcons.Play,
            contentDescription = contentDescription,
            tint = MelodiaColors.OnAccent,
            modifier = Modifier.size(iconSize)
        )
    }
}

// 横向文字标签切换（榜单分组、新歌/关注、QQ 主榜等）
@Composable
internal fun PlatformSectionTabRow(
    items: List<String>,
    selectedIndex: Int,
    onSelected: (Int) -> Unit,
    modifier: Modifier = Modifier,
    contentPadding: PaddingValues = PaddingValues(horizontal = HomeEdgePadding),
    fontSizeSp: Float = 17f
) {
    if (items.isEmpty()) return
    val isCompact = LocalMelodiaWindowSizeClass.current == MelodiaWindowSizeClass.Compact
    val motion = LocalUiMotion.current
    val listState = rememberLazyListState()
    LaunchedEffect(selectedIndex) {
        if (selectedIndex in items.indices) {
            motion.scrollToItem(listState, selectedIndex)
        }
    }
    LazyRow(
        state = listState,
        modifier = modifier.fillMaxWidth(),
        contentPadding = contentPadding,
        horizontalArrangement = Arrangement.spacedBy(if (isCompact) 18.dp else 22.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        itemsIndexed(items, key = { index, label -> "${index}_$label" }) { index, label ->
            val selected = index == selectedIndex
            val textColor by animateColorAsState(
                targetValue = if (selected) MelodiaColors.TextPrimary else MelodiaColors.TextSecondary,
                animationSpec = uiTween(TabColorDurationMs),
                label = "section_tab_color"
            )
            Box(
                modifier = Modifier
                    .heightIn(min = if (isCompact) 40.dp else 36.dp)
                    .clickable(role = Role.Tab) { onSelected(index) },
                contentAlignment = Alignment.Center
            ) {
                Text(
                    text = label,
                    color = textColor,
                    fontSize = fontSizeSp.sp,
                    fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
                    maxLines = 1
                )
            }
        }
    }
}

// 小胶囊筛选行（地区、电台分组等）
@Composable
internal fun PlatformMiniChipRow(
    items: List<String>,
    selectedIndex: Int,
    onSelected: (Int) -> Unit,
    modifier: Modifier = Modifier,
    contentPadding: PaddingValues = PaddingValues(0.dp)
) {
    if (items.isEmpty()) return
    val isCompact = LocalMelodiaWindowSizeClass.current == MelodiaWindowSizeClass.Compact
    val motion = LocalUiMotion.current
    val scrollState = rememberScrollState()
    val chipCenters = remember(items) { mutableStateMapOf<Int, Int>() }
    val selectedCenter = chipCenters[selectedIndex]
    // 只滚这一行；bringIntoView 会连外层列表一起滚
    LaunchedEffect(selectedCenter) {
        if (selectedCenter != null) {
            val delta = (selectedCenter - scrollState.viewportSize / 2 - scrollState.value).toFloat()
            motion.scrollBy(scrollState, delta)
        }
    }
    Row(
        modifier = modifier
            .fillMaxWidth()
            .horizontalScroll(scrollState)
            .padding(contentPadding),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        items.forEachIndexed { index, label ->
            val selected = index == selectedIndex
            val bgColor by animateColorAsState(
                targetValue = if (selected) MelodiaColors.Accent else MelodiaColors.Overlay.copy(alpha = 0.12f),
                animationSpec = uiTween(TabColorDurationMs),
                label = "mini_chip_bg"
            )
            val textColor by animateColorAsState(
                targetValue = if (selected) MelodiaColors.OnAccent else MelodiaColors.TextPrimary.copy(alpha = 0.88f),
                animationSpec = uiTween(TabColorDurationMs),
                label = "mini_chip_text"
            )
            Box(
                modifier = Modifier
                    .onPlaced { chipCenters[index] = it.positionInParent().x.toInt() + it.size.width / 2 }
                    .heightIn(min = if (isCompact) 40.dp else 32.dp)
                    .clickable(role = Role.Tab) { onSelected(index) },
                contentAlignment = Alignment.Center
            ) {
                Box(
                    modifier = Modifier
                        .height(30.dp)
                        .clip(RoundedCornerShape(15.dp))
                        .background(bgColor)
                        .padding(horizontal = 13.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        text = label,
                        color = textColor,
                        fontSize = 12.5.sp,
                        fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
                        maxLines = 1
                    )
                }
            }
        }
    }
}

// 推荐歌单横排，沿用首页货架卡片宽度与翻页触发
@Composable
internal fun PlatformRecommendPlaylistRow(
    playlists: List<UnifiedPlaylist>,
    hasMore: Boolean,
    isLoadingMore: Boolean,
    loadMoreError: String?,
    onPlaylistClick: (UnifiedPlaylist) -> Unit,
    onLoadMore: () -> Unit,
    modifier: Modifier = Modifier
) {
    if (playlists.isEmpty()) return
    val listState = rememberLazyListState()
    val h = S.home

    LaunchedEffect(listState, hasMore, isLoadingMore, loadMoreError, playlists.size) {
        if (!hasMore || isLoadingMore || loadMoreError != null) return@LaunchedEffect
        snapshotFlow {
            val info = listState.layoutInfo
            val lastVisible = info.visibleItemsInfo.lastOrNull()?.index ?: -1
            info.totalItemsCount > 0 && lastVisible >= info.totalItemsCount - 2
        }
            .distinctUntilChanged()
            .collect { nearEnd -> if (nearEnd) onLoadMore() }
    }

    BoxWithConstraints(modifier = modifier.fillMaxWidth()) {
        val cardWidth = rememberHomeCardWidth(maxWidth)
        Column(modifier = Modifier.fillMaxWidth()) {
            HomeSectionTitle(
                text = h.shelfRecommendPlaylists,
                modifier = Modifier.padding(horizontal = HomeEdgePadding)
            )
            LazyRow(
                state = listState,
                modifier = Modifier.fillMaxWidth(),
                contentPadding = PaddingValues(horizontal = HomeEdgePadding),
                horizontalArrangement = Arrangement.spacedBy(HomeCardGap)
            ) {
                itemsIndexed(
                    items = playlists,
                    key = { index, item -> "${item.id.canonical}_$index" }
                ) { _, playlist ->
                    PlatformPlaylistCard(
                        playlist = playlist,
                        onClick = { onPlaylistClick(playlist) },
                        modifier = Modifier.width(cardWidth)
                    )
                }
                if (isLoadingMore) {
                    item(key = "playlist_loading_more") {
                        Box(
                            modifier = Modifier
                                .width(56.dp)
                                .height(cardWidth),
                            contentAlignment = Alignment.Center
                        ) {
                            CircularProgressIndicator(
                                color = MelodiaColors.Accent,
                                strokeWidth = 2.dp,
                                modifier = Modifier.size(20.dp)
                            )
                        }
                    }
                } else if (loadMoreError != null) {
                    item(key = "playlist_load_more_error") {
                        Box(Modifier.size(cardWidth), contentAlignment = Alignment.Center) {
                            LoadMoreError(message = loadMoreError, onRetry = onLoadMore)
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun PlatformPlaylistCard(
    playlist: UnifiedPlaylist,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    Column(
        modifier = modifier.pressable(MelodiaPress.Card, onClick = onClick)
    ) {
        PlatformCoverImage(
            url = playlist.coverUrl,
            contentDescription = playlist.name,
            modifier = Modifier.fillMaxWidth().aspectRatio(1f),
            cornerRadius = RadiusCompact,
            sizeParam = "400y400"
        )
        Text(
            text = playlist.name,
            color = MelodiaColors.TextPrimary,
            fontSize = 13.5.sp,
            fontWeight = FontWeight.Medium,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.padding(top = 6.dp)
        )
        if (playlist.playCount > 0L) {
            Text(
                text = S.home.playCountLabel(S.search.formatCompactCount(playlist.playCount)),
                color = MelodiaColors.TextSecondary,
                fontSize = 12.sp,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.padding(top = 1.dp)
            )
        }
    }
}

// 方形封面图，直接复用 AntiFlickerCoverImage
@Composable
internal fun PlatformCoverImage(
    url: String,
    contentDescription: String?,
    modifier: Modifier = Modifier,
    cornerRadius: Dp = 8.dp,
    sizeParam: String = "300y300",
    alignment: Alignment = Alignment.Center
) {
    AntiFlickerCoverImage(
        url = url.withCoverParam(sizeParam),
        contentScale = ContentScale.Crop,
        alignment = alignment,
        modifier = modifier
            .clip(RoundedCornerShape(cornerRadius))
            .background(MelodiaColors.CoverPlaceholder)
    )
}

// 榜单前三首富文本：歌名主色、歌手次要色
@Composable
internal fun formatRankSongText(song: UnifiedRankSong) = buildAnnotatedString {
    withStyle(SpanStyle(color = MelodiaColors.TextPrimary)) {
        append(song.name)
    }
    if (song.artist.isNotBlank()) {
        withStyle(SpanStyle(color = MelodiaColors.TextSecondary)) {
            append(" ")
            append(song.artist)
        }
    }
}

@Composable
internal fun MusicRegion.label(): String {
    val h = S.home
    return when (this) {
        MusicRegion.LATEST -> h.filterLatest
        MusicRegion.MAINLAND -> h.regionMainland
        MusicRegion.HK_TW -> h.regionHkTw
        MusicRegion.WESTERN -> h.regionWestern
        MusicRegion.JAPAN -> h.regionJapan
        MusicRegion.KOREA -> h.regionKorea
    }
}

// 将 yyyy-MM-dd 格式化为 MM/dd
internal fun formatShortMonthDay(rawDate: String): String {
    val parts = rawDate.trim().split("-")
    return if (parts.size >= 3) "${parts[1]}/${parts[2]}" else rawDate.trim()
}

// 列表末尾的「展开全部」「完整榜单」
@Composable
internal fun PlatformMoreRow(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    contentAlignment: Alignment = Alignment.Center
) {
    Box(
        modifier = modifier
            .fillMaxWidth()
            .heightIn(min = 40.dp)
            .clickable(onClick = onClick),
        contentAlignment = contentAlignment
    ) {
        PlatformContentSwitch(
            targetState = text,
            contentKey = { it },
            contentAlignment = contentAlignment
        ) { label ->
            Text(
                text = label,
                color = MelodiaColors.TextSecondary,
                fontSize = 13.sp,
                fontWeight = FontWeight.Medium,
                maxLines = 1
            )
        }
    }
}
