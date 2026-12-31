package com.lin0721.linmusic.feature.player.ui

import androidx.compose.animation.core.animateFloatAsState
import com.lin0721.linmusic.core.ui.components.verticalEdgeFade
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.gestures.draggable
import androidx.compose.foundation.gestures.rememberDraggableState
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.unit.Velocity
import androidx.compose.ui.unit.dp
import coil3.compose.AsyncImage
import com.lin0721.linmusic.core.player.PlaybackController
import com.lin0721.linmusic.core.ui.components.CoverPreviewBounds
import com.lin0721.linmusic.core.ui.components.toCoverPreviewBounds
import com.lin0721.linmusic.core.ui.theme.ImmersiveTheme
import com.lin0721.linmusic.core.ui.theme.LocalUiMotion
import com.lin0721.linmusic.core.ui.theme.MelodiaColors
import com.lin0721.linmusic.core.ui.theme.MelodiaShortSideInsets
import com.lin0721.linmusic.core.ui.theme.MelodiaSpacing
import com.lin0721.linmusic.core.ui.theme.melodiaNavigationBarBottomPadding
import com.lin0721.linmusic.core.ui.theme.melodiaStatusBarTopPadding

// 对齐示意图 418 / 852
private const val ShortLeftPaneFraction = 418f / 852f
// 右栏卡片自带 8dp 上边距，补上这段后更多键的图形上缘与首张卡片上缘齐平
private val TopButtonsInset = 1.5.dp
private val CenteredLeftPaneMaxWidth = 440.dp
private val CenteredCoverMaxWidth = 460.dp

// 封面往下渐隐，透出与右栏相同的整页底色；顶部稍收一点给状态栏与按钮留对比
private val CoverVerticalMask = Brush.verticalGradient(
    0f to Color.Black.copy(alpha = 0.76f),
    0.20f to Color.Black.copy(alpha = 0.94f),
    0.30f to Color.Black.copy(alpha = 0.74f),
    0.42f to Color.Black.copy(alpha = 0.42f),
    0.56f to Color.Black.copy(alpha = 0.14f),
    0.72f to Color.Transparent
)

// 播客封面大多带字，到节目名的位置前就基本隐去，避免字叠字
private val PodcastCoverVerticalMask = Brush.verticalGradient(
    0f to Color.Black.copy(alpha = 0.76f),
    0.18f to Color.Black.copy(alpha = 0.94f),
    0.26f to Color.Black.copy(alpha = 0.62f),
    0.34f to Color.Black.copy(alpha = 0.22f),
    0.42f to Color.Black.copy(alpha = 0.06f),
    0.52f to Color.Transparent
)

// 手机横屏播放页：左栏封面顶满左上并向下/向右渐隐，右栏放信息卡片或播客节目卡片；没有卡片时居中显示
@OptIn(ExperimentalFoundationApi::class)
@Composable
fun FullPlayerShortLayout(
    parts: FullPlayerLayoutParts,
    duration: Long,
    allCardsHidden: Boolean,
    onDisableRoaming: () -> Unit,
    onDisableIntelligence: () -> Unit,
    dynamicCoverEnabled: Boolean,
    dynamicCoverUrl: String?,
    dynamicCoverCacheKey: String?,
    isDynamicCoverPlaying: Boolean,
    onDynamicCoverPlaybackFailed: (String) -> Unit,
    onDragStart: () -> Unit,
    onDragDelta: (Float) -> Unit,
    onDragRelease: (Float) -> Unit,
    infoCards: LazyListScope.() -> Unit,
    modifier: Modifier = Modifier
) {
    val isDark = MelodiaColors.IsDark
    val scrimColor = remember(parts.colors.base, isDark) { coverScrim(parts.colors.base, isDark) }
    val onCoverLongClick = parts.onCoverLongClick
    val isPersonalFm = parts.playContext == PlaybackController.CONTEXT_PERSONAL_FM
    val statusBarTop = melodiaStatusBarTopPadding()
    val navBarBottom = melodiaNavigationBarBottomPadding()
    val sideStartInsets = MelodiaShortSideInsets.only(WindowInsetsSides.Start)
    val sideEndInsets = MelodiaShortSideInsets.only(WindowInsetsSides.End)
    val motion = LocalUiMotion.current

    var isDynamicCoverReady by remember { mutableStateOf(false) }
    LaunchedEffect(dynamicCoverEnabled, dynamicCoverUrl) {
        if (!dynamicCoverEnabled || dynamicCoverUrl.isNullOrBlank()) {
            isDynamicCoverReady = false
        }
    }
    val showDynamicCover = dynamicCoverEnabled && !dynamicCoverUrl.isNullOrBlank() && isDynamicCoverReady
    val dynamicCoverAlpha by animateFloatAsState(
        targetValue = if (showDynamicCover) 1f else 0f,
        animationSpec = motion.tween(durationMillis = if (showDynamicCover) 380 else 260),
        label = "short_dynamic_cover_alpha"
    )

    // 右栏滑到顶后继续下拉不再冒泡给播放器触发收起
    val blockDragToClose = remember {
        object : NestedScrollConnection {
            override fun onPostScroll(consumed: Offset, available: Offset, source: NestedScrollSource): Offset = available
            override suspend fun onPostFling(consumed: Velocity, available: Velocity): Velocity = available
        }
    }

    val leftDragModifier = Modifier.draggable(
        orientation = Orientation.Vertical,
        state = rememberDraggableState(onDragDelta),
        onDragStarted = { onDragStart() },
        onDragStopped = { velocity -> onDragRelease(velocity) }
    )

    var coverBounds by remember { mutableStateOf<CoverPreviewBounds?>(null) }

    BoxWithConstraints(modifier = modifier.fillMaxSize()) {
        val leftPaneWidth = if (allCardsHidden) maxWidth else maxWidth * ShortLeftPaneFraction

        val coverMaskBrush = remember(allCardsHidden) {
            if (allCardsHidden) {
                Brush.horizontalGradient(
                    0f to Color.Transparent,
                    0.18f to Color.Black,
                    0.82f to Color.Black,
                    1f to Color.Transparent
                )
            } else {
                Brush.horizontalGradient(
                    0f to Color.Black,
                    0.74f to Color.Black,
                    1f to Color.Transparent
                )
            }
        }

        // 封面 + 渐隐遮罩层
        Box(
            modifier = Modifier
                .then(
                    if (allCardsHidden) {
                        Modifier
                            .align(Alignment.TopCenter)
                            .widthIn(max = CenteredCoverMaxWidth)
                            .fillMaxWidth()
                    } else {
                        Modifier
                            .align(Alignment.TopStart)
                            .width(leftPaneWidth)
                    }
                )
                .fillMaxHeight()
                .coverFadeMask(
                    verticalMask = { if (parts.podcast.isPodcast) PodcastCoverVerticalMask else CoverVerticalMask },
                    horizontalMask = coverMaskBrush,
                    scrimColor = scrimColor
                )
        ) {
            AsyncImage(
                model = parts.coverUrl,
                contentDescription = null,
                contentScale = ContentScale.Crop,
                modifier = Modifier
                    .fillMaxSize()
                    .onGloballyPositioned { coverBounds = it.toCoverPreviewBounds() }
            )
            if (dynamicCoverEnabled || dynamicCoverAlpha > 0f) {
                DynamicCoverBackground(
                    videoUrl = if (dynamicCoverEnabled) dynamicCoverUrl else null,
                    cacheKey = if (dynamicCoverEnabled) dynamicCoverCacheKey else null,
                    shouldPlay = isDynamicCoverPlaying,
                    onVideoReadyChanged = { isDynamicCoverReady = it },
                    onPlaybackFailed = onDynamicCoverPlaybackFailed,
                    alphaProvider = { dynamicCoverAlpha },
                    showScrim = false,
                    modifier = Modifier.fillMaxSize()
                )
            }
        }

        // 前景内容：左右分栏（全部卡片隐藏时左栏居中铺开）
        Row(modifier = Modifier.fillMaxSize()) {
            Box(
                modifier = Modifier
                    .then(
                        if (allCardsHidden) {
                            Modifier.fillMaxWidth()
                        } else {
                            Modifier.width(leftPaneWidth)
                        }
                    )
                    .fillMaxHeight()
                    .then(leftDragModifier)
                    .then(
                        if (onCoverLongClick != null) {
                            Modifier.combinedClickable(
                                interactionSource = remember { MutableInteractionSource() },
                                indication = null,
                                onClick = {},
                                onLongClick = { onCoverLongClick(coverBounds) }
                            )
                        } else {
                            Modifier
                        }
                    ),
                contentAlignment = if (allCardsHidden) Alignment.Center else Alignment.TopStart
            ) {
                // 深色下按整页底色调亮主色与次要文字，浅色沿用页面配色
                ImmersiveTheme(backgrounds = listOf(parts.colors.base), fraction = if (isDark) 1f else 0f) {
                    Column(
                        modifier = Modifier
                            .then(
                                if (allCardsHidden) {
                                    Modifier
                                        .widthIn(max = CenteredLeftPaneMaxWidth)
                                        .fillMaxWidth()
                                        .windowInsetsPadding(sideStartInsets)
                                        .windowInsetsPadding(sideEndInsets)
                                } else {
                                    Modifier
                                        .fillMaxWidth()
                                        .windowInsetsPadding(sideStartInsets)
                                }
                            )
                            .fillMaxHeight()
                            .padding(
                                top = maxOf(statusBarTop, MelodiaSpacing.sm),
                                bottom = maxOf(navBarBottom, MelodiaSpacing.xs)
                            ),
                        verticalArrangement = Arrangement.SpaceBetween
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(top = TopButtonsInset)
                                .padding(horizontal = MelodiaSpacing.lg),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            FullPlayerCollapseButtons(
                                onClose = parts.onClose,
                                onToggleSidebarFullscreen = null,
                                isSidebarFullscreen = false
                            )
                            FullPlayerMoreButton(onMoreClick = parts.onMoreClick)
                        }

                        Column(modifier = Modifier.fillMaxWidth()) {
                            SongInfo(
                                title = parts.displayTitle,
                                artist = parts.artist,
                                isLiked = parts.songState.isLiked,
                                onToggleLike = parts.onToggleLike,
                                onArtistClick = parts.onArtistClick,
                                onAlbumClick = parts.onAlbumClick,
                                podcast = parts.podcast,
                                onToggleSubscribe = parts.onToggleSubscribe,
                                isPersonalFm = isPersonalFm,
                                personalFmMode = parts.personalFmMode,
                                onPersonalFmModeClick = parts.onPersonalFmModeClick,
                                workName = parts.workName,
                                translatedName = parts.translatedName,
                                copyTitle = parts.title,
                                topPadding = MelodiaSpacing.xs
                            )
                            ProgressSection(
                                currentPositionProvider = parts.currentPositionProvider,
                                duration = duration,
                                onSeek = parts.onSeek,
                                chorusStartMs = parts.songState.chorusStartMs
                            )
                            PlaybackControls(
                                isPlaying = parts.playWhenReady,
                                onTogglePlay = parts.onTogglePlay,
                                onPlayNext = parts.onPlayNext,
                                onPlayPrevious = parts.onPlayPrevious,
                                onToggleShuffle = parts.onToggleShuffle,
                                onToggleRepeat = parts.onToggleRepeat,
                                playMode = parts.playMode,
                                isRoaming = parts.playContext == "similar_roaming",
                                onDisableRoaming = onDisableRoaming,
                                isIntelligence = parts.playContext == "intelligence",
                                onDisableIntelligence = onDisableIntelligence,
                                isPersonalFm = isPersonalFm,
                                onTrashFm = parts.onTrashFm,
                                showModeButtons = !parts.podcast.isPodcast,
                                playerButtonLayout = parts.playerButtonLayout,
                                isLiked = parts.songState.isLiked,
                                onToggleLike = parts.onToggleLike,
                                isHeartModeAvailable = parts.isHeartModeAvailable,
                                onToggleIntelligence = parts.onToggleIntelligence,
                                onSeekBack = parts.onSeekBack,
                                onSeekForward = parts.onSeekForward,
                                sleepTimerActive = parts.sleepTimerActive,
                                onSleepTimerClick = parts.onSleepTimerClick,
                                onDislikeNotSupported = parts.onDislikeNotSupported,
                                // 有播放意图但还没真正出声 = 正在缓冲（本地定制）
                                isBuffering = parts.playWhenReady && !parts.isPlaying
                            )
                            ActionButtons(
                                onOutputDeviceClick = parts.onOutputDeviceClick,
                                onQueueClick = parts.onQueueClick,
                                onShareClick = parts.onShareClick,
                                connectedDevice = parts.connectedDevice,
                                remoteDeviceName = parts.remoteDeviceName,
                                qualityLabel = parts.qualityLabel,
                                onQualityClick = parts.onQualityClick,
                                playerButtonLayout = parts.playerButtonLayout,
                                onMoreClick = parts.onMoreClick,
                                onSleepTimerClick = parts.onSleepTimerClick,
                                sleepTimerActive = parts.sleepTimerActive,
                                onCommentsClick = parts.onCommentsClick,
                                onLyricsClick = parts.onOpenFullScreenLyrics,
                                isPodcast = parts.podcast.isPodcast,
                                playbackSpeed = parts.playbackSpeed,
                                onSpeedClick = parts.onSpeedClick,
                                bottomPadding = MelodiaSpacing.sm
                            )
                        }
                    }
                }
            }

            if (!allCardsHidden) {
                val cardsListState = rememberLazyListState()
                KeepCardsAtTop(cardsListState, parts.currentKey)
                LazyColumn(
                    state = cardsListState,
                    contentPadding = PaddingValues(
                        top = maxOf(statusBarTop, MelodiaSpacing.sm),
                        bottom = navBarBottom + MelodiaSpacing.lg
                    ),
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxHeight()
                        .windowInsetsPadding(sideEndInsets)
                        .nestedScroll(blockDragToClose)
                        .verticalEdgeFade(top = maxOf(statusBarTop, MelodiaSpacing.sm), bottom = 0.dp)
                ) {
                    infoCards()
                }
            }
        }
    }
}
