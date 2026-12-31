package com.lin0721.linmusic.feature.player.ui

import androidx.compose.animation.AnimatedVisibility
import com.lin0721.linmusic.core.ui.components.verticalEdgeFade
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.gestures.draggable
import androidx.compose.foundation.gestures.rememberDraggableState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.MutableState
import androidx.compose.runtime.NonRestartableComposable
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.RectangleShape
import androidx.compose.ui.graphics.compositeOver
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.layout
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.Velocity
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.lerp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.util.lerp
import com.lin0721.linmusic.core.aiguide.AiGuideTrack
import com.lin0721.linmusic.core.i18n.S
import com.lin0721.linmusic.core.player.PlaybackController
import com.lin0721.linmusic.core.player.playSourceText
import com.lin0721.linmusic.core.ui.components.MelodiaIconButton
import com.lin0721.linmusic.core.ui.components.SwipeToSkipCover
import com.lin0721.linmusic.core.ui.icons.ChevronUp
import com.lin0721.linmusic.core.ui.icons.Fullscreen
import com.lin0721.linmusic.core.ui.icons.MelodiaIcons
import com.lin0721.linmusic.core.ui.icons.Sparkle
import com.lin0721.linmusic.core.ui.interaction.pressable
import com.lin0721.linmusic.core.ui.theme.LocalUiMotion
import com.lin0721.linmusic.core.ui.theme.MelodiaColors
import com.lin0721.linmusic.core.ui.theme.MelodiaPress
import com.lin0721.linmusic.core.ui.theme.MelodiaSpacing
import com.lin0721.linmusic.core.ui.theme.PillRadius
import com.lin0721.linmusic.core.ui.theme.uiEnter
import com.lin0721.linmusic.core.ui.theme.uiExit
import com.lin0721.linmusic.feature.player.presentation.hasDisplayableLyrics
import kotlin.math.roundToInt
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.launch

internal const val TABLET_LYRICS_KEY = "tablet_lyrics"
internal const val TABLET_BOTTOM_SPACER_KEY = "tablet_bottom_spacer"
internal const val LYRICS_AREA_MS = 360
// 封面取的歌词色在同色底上对比不稳，未唱的字直接用半透明文字色
internal const val UNSUNG_LYRIC_ALPHA = 0.72f

// 工具行图标自带的点按留白，其余控件缩进同样的量，图形左右边对齐
internal val ActionIconInset = 8.dp
// 皮肤背景图上没有封面底色可用，按钮区压一层浅黑
internal val SkinBackdropScrim = Color.Black.copy(alpha = 0.55f)

// 平板各样式共用的环境参数与宿主回调
@Stable
internal class TabletPlayerEnv(
    val statusBarTop: Dp,
    val navBarBottom: Dp,
    val allCardsHidden: Boolean,
    val showInfoCards: Boolean,
    val allowDragToClose: Boolean,
    val isPlayerVisible: Boolean,
    val isLyricsFullScreen: Boolean,
    val dynamicCoverEnabled: Boolean,
    val dynamicCoverUrl: String?,
    val dynamicCoverCacheKey: String?,
    val onDynamicCoverPlaybackFailed: (String) -> Unit,
    val mvBackgroundAlphaProvider: () -> Float,
    val isStaticCoverInteractive: Boolean,
    val onMvFitCenterYChange: (Float) -> Unit,
    val aiGuideTrack: AiGuideTrack?,
    val onLyricsVisibleChange: (Boolean) -> Unit,
    // 歌词栏自带滚动，下拉关闭要看它是否到顶
    val lyricsColumnState: MutableState<LazyListState?>,
    val onDragStart: () -> Unit,
    val onDragDelta: (Float) -> Unit,
    val onDragRelease: (Float) -> Unit
)

@Composable
internal fun TabletSongInfo(
    parts: FullPlayerLayoutParts,
    titleFontSize: TextUnit,
    artistFontSize: TextUnit,
    likeIconSize: Dp,
    modifier: Modifier = Modifier,
    horizontalPadding: Dp = ActionIconInset,
    header: (@Composable () -> Unit)? = null,
    likeNextToTitle: Boolean = false,
    likeGap: Dp = 20.dp
) {
    val isPersonalFm = parts.playContext == PlaybackController.CONTEXT_PERSONAL_FM
    Box(modifier = modifier) {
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
            topPadding = 0.dp,
            horizontalPadding = horizontalPadding,
            titleFontSize = titleFontSize,
            artistFontSize = artistFontSize,
            likeIconSize = likeIconSize,
            collectedTint = MelodiaColors.TextPrimary,
            header = header,
            likeNextToTitle = likeNextToTitle,
            likeGap = likeGap
        )
    }
}

@Composable
internal fun TabletProgress(
    parts: FullPlayerLayoutParts,
    modifier: Modifier = Modifier,
    horizontalPadding: Dp = ActionIconInset,
    timeBesideTrack: Boolean = false
) {
    Box(modifier = modifier) {
        ProgressSection(
            currentPositionProvider = parts.currentPositionProvider,
            duration = parts.displayDuration,
            onSeek = parts.onSeek,
            chorusStartMs = parts.songState.chorusStartMs,
            horizontalPadding = horizontalPadding,
            trackColor = MelodiaColors.TextPrimary.copy(alpha = 0.2f),
            timeBesideTrack = timeBesideTrack
        )
    }
}

@Composable
internal fun TabletControls(
    parts: FullPlayerLayoutParts,
    playButtonSize: Dp,
    modifier: Modifier = Modifier,
    horizontalPadding: Dp = ActionIconInset
) {
    val isPersonalFm = parts.playContext == PlaybackController.CONTEXT_PERSONAL_FM
    Box(modifier = modifier) {
        PlaybackControls(
            isPlaying = parts.playWhenReady,
            onTogglePlay = parts.onTogglePlay,
            onPlayNext = parts.onPlayNext,
            onPlayPrevious = parts.onPlayPrevious,
            onToggleShuffle = parts.onToggleShuffle,
            onToggleRepeat = parts.onToggleRepeat,
            playMode = parts.playMode,
            isRoaming = parts.playContext == "similar_roaming",
            onDisableRoaming = parts.onDisableRoaming,
            isIntelligence = parts.playContext == "intelligence",
            onDisableIntelligence = parts.onDisableIntelligence,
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
            isBuffering = parts.playWhenReady && !parts.isPlaying,
            playButtonSize = playButtonSize,
            horizontalPadding = horizontalPadding,
            accentTint = MelodiaColors.TextPrimary
        )
    }
}

@Composable
internal fun TabletActions(
    parts: FullPlayerLayoutParts,
    showLyricsControls: Boolean,
    modifier: Modifier = Modifier,
    horizontalPadding: Dp = 0.dp,
    packToEnd: Boolean = false
) {
    Box(modifier = modifier) {
        ActionButtons(
            onOutputDeviceClick = parts.onOutputDeviceClick,
            onQueueClick = parts.onQueueClick,
            onShareClick = parts.onShareClick,
            connectedDevice = parts.connectedDevice,
            remoteDeviceName = parts.remoteDeviceName,
            qualityLabel = parts.qualityLabel,
            onQualityClick = parts.onQualityClick,
            showLyricsControls = showLyricsControls,
            secondaryMode = parts.secondaryMode,
            hasTranslation = parts.hasTranslation,
            hasRoma = parts.hasRoma,
            onToggleSecondaryMode = parts.onToggleSecondaryMode,
            onLyricsSettingsClick = parts.onLyricsSettingsClick,
            playerButtonLayout = parts.playerButtonLayout,
            onMoreClick = parts.onMoreClick,
            onSleepTimerClick = parts.onSleepTimerClick,
            sleepTimerActive = parts.sleepTimerActive,
            onCommentsClick = parts.onCommentsClick,
            onLyricsClick = parts.onOpenFullScreenLyrics,
            isPodcast = parts.podcast.isPodcast,
            playbackSpeed = parts.playbackSpeed,
            onSpeedClick = parts.onSpeedClick,
            bottomPadding = 0.dp,
            horizontalPadding = horizontalPadding,
            accentTint = MelodiaColors.TextPrimary,
            packToEnd = packToEnd
        )
    }
}

@Composable
internal fun TabletTopEndButtons(
    showLyricsArea: Boolean,
    aiGuideAvailable: Boolean,
    aiGuideActive: Boolean,
    onAiGuideClick: () -> Unit,
    onOpenFullScreenLyrics: () -> Unit,
    onMoreClick: () -> Unit,
    modifier: Modifier = Modifier,
    iconSize: Dp = 23.dp,
    aiGuideInactiveAlpha: Float = 0.7f
) {
    Row(
        modifier = modifier,
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(MelodiaSpacing.xs)
    ) {
        if (aiGuideAvailable) {
            MelodiaIconButton(
                onClick = onAiGuideClick,
                modifier = Modifier.size(36.dp)
            ) {
                Icon(
                    imageVector = MelodiaIcons.Sparkle,
                    contentDescription = S.player.aiGuide.buttonTitle,
                    tint = if (aiGuideActive) MelodiaColors.TextPrimary else MelodiaColors.TextPrimary.copy(alpha = aiGuideInactiveAlpha),
                    modifier = Modifier.size(iconSize)
                )
            }
        }
        if (showLyricsArea) {
            MelodiaIconButton(
                onClick = onOpenFullScreenLyrics,
                modifier = Modifier.size(36.dp)
            ) {
                Icon(
                    imageVector = MelodiaIcons.Fullscreen,
                    contentDescription = S.player.core.fullscreenLyricsDesc,
                    tint = MelodiaColors.TextPrimary.copy(alpha = 0.88f),
                    modifier = Modifier.size(iconSize)
                )
            }
        }
        FullPlayerMoreButton(onMoreClick = onMoreClick)
    }
}

@Composable
internal fun TabletSourceText(
    playContext: String?,
    podcastRadioName: String,
    onClick: (() -> Unit)?,
    modifier: Modifier = Modifier
) {
    val (sourceText, detailText) = playSourceText(playContext, podcastRadioName)
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = modifier
            .then(
                if (onClick != null) {
                    Modifier
                        .clip(RoundedCornerShape(8.dp))
                        .clickable(onClick = onClick)
                        .padding(vertical = 2.dp)
                } else {
                    Modifier
                }
            )
    ) {
        Text(
            text = sourceText,
            color = MelodiaColors.TextPrimary.copy(alpha = 0.56f),
            fontSize = 14.sp,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
        if (!detailText.isNullOrBlank()) {
            Spacer(modifier = Modifier.width(8.dp))
            Text(
                text = detailText,
                color = MelodiaColors.TextPrimary.copy(alpha = 0.85f),
                fontSize = 14.sp,
                fontWeight = FontWeight.SemiBold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f, fill = false)
            )
        }
    }
}

// 横屏顶部右上角最多三个 36dp 按钮加上间距与外边距的占位宽度
internal val TopEndButtonsReserveWidth = 128.dp

// 封面顶部按钮区域的过渡层；浅色外观下封面越深提得越亮，深色图标才看得清
private fun topScrimBrush(color: Color, coverBase: Color, isDark: Boolean): Brush {
    val lightness = coverLightness(coverBase)
    val strength = if (isDark) 0.82f else lerp(0.8f, 0.5f, lightness)
    return Brush.verticalGradient(*smoothFadeStops(0.12f, 1f, color.copy(alpha = color.alpha * strength)))
}

// 切歌封面与动态封面的公用内容；圆角只由外层容器裁一次
@Composable
private fun TabletCoverContent(
    parts: FullPlayerLayoutParts,
    env: TabletPlayerEnv,
    modifier: Modifier = Modifier
) {
    val motion = LocalUiMotion.current
    var isDynamicCoverReady by remember { mutableStateOf(false) }
    LaunchedEffect(env.dynamicCoverEnabled, env.dynamicCoverUrl) {
        if (!env.dynamicCoverEnabled || env.dynamicCoverUrl.isNullOrBlank()) {
            isDynamicCoverReady = false
        }
    }
    val showDynamicCover = env.dynamicCoverEnabled && !env.dynamicCoverUrl.isNullOrBlank() && isDynamicCoverReady
    val dynamicCoverAlpha by animateFloatAsState(
        targetValue = if (showDynamicCover) 1f else 0f,
        animationSpec = motion.tween(durationMillis = if (showDynamicCover) 380 else 260),
        label = "tablet_dynamic_cover_alpha"
    )

    Box(modifier = modifier) {
        SwipeToSkipCover(
            coverUrl = parts.coverUrl,
            previousCoverUrl = parts.previousCoverUrl,
            nextCoverUrl = parts.nextCoverUrl,
            onConfirmPrevious = parts.onSwipeToPrevious,
            onConfirmNext = parts.onPlayNext,
            currentKey = parts.currentKey,
            previousKey = parts.previousKey,
            nextKey = parts.nextKey,
            contentScale = ContentScale.Crop,
            shape = RectangleShape,
            elevation = 0.dp,
            modifier = Modifier.fillMaxSize(),
            onCancelPending = parts.onCancelSkip,
            queueTarget = parts.queueTarget,
            onLongClick = if (env.isStaticCoverInteractive) parts.onCoverLongClick else null
        )
        if (env.dynamicCoverEnabled || dynamicCoverAlpha > 0f) {
            DynamicCoverBackground(
                videoUrl = if (env.dynamicCoverEnabled) env.dynamicCoverUrl else null,
                cacheKey = if (env.dynamicCoverEnabled) env.dynamicCoverCacheKey else null,
                shouldPlay = parts.isPlaying && !env.isLyricsFullScreen && env.isPlayerVisible,
                onVideoReadyChanged = { isDynamicCoverReady = it },
                onPlaybackFailed = env.onDynamicCoverPlaybackFailed,
                alphaProvider = { dynamicCoverAlpha },
                showScrim = false,
                modifier = Modifier.fillMaxSize()
            )
        }
    }
}

@Composable
internal fun TabletCoverLayer(
    parts: FullPlayerLayoutParts,
    env: TabletPlayerEnv,
    verticalMask: () -> Brush,
    horizontalMask: Brush?,
    topScrimColor: Color,
    topScrimIsDark: Boolean,
    modifier: Modifier = Modifier
) {
    val coverBase = parts.colors.base
    val scrimBrush = remember(topScrimColor, coverBase, topScrimIsDark) {
        topScrimBrush(topScrimColor, coverBase, topScrimIsDark)
    }
    val coverTransition = LocalPlayerCoverTransition.current
    val latestVerticalMask by rememberUpdatedState(verticalMask)
    val coverOwner = rememberCoverOwner(coverTransition)

    Box(modifier = modifier) {
        TabletCoverContent(
            parts = parts,
            env = env,
            modifier = Modifier
                .fillMaxSize()
                .onGloballyPositioned { coords ->
                    coverTransition?.reportFullscreenCover(
                        FullscreenCoverLook(
                            owner = coverOwner,
                            bounds = coords.unclippedBoundsInRoot(),
                            verticalMask = { latestVerticalMask() },
                            horizontalMask = horizontalMask
                        )
                    )
                }
                .graphicsLayer {
                    val handoffHide = coverTransition?.isHandoffActive == true
                    alpha = if (handoffHide) 0f else (1f - env.mvBackgroundAlphaProvider()).coerceIn(0f, 1f)
                }
                .coverFadeMask(
                    verticalMask = verticalMask,
                    horizontalMask = horizontalMask
                )
        )
        Box(
            modifier = Modifier
                .align(Alignment.TopStart)
                .fillMaxWidth()
                .height(190.dp)
                .graphicsLayer(compositingStrategy = CompositingStrategy.Offscreen)
                .drawWithContent {
                    drawRect(brush = scrimBrush)
                    if (horizontalMask != null) {
                        drawRect(brush = horizontalMask, blendMode = BlendMode.DstIn)
                    }
                }
        )
    }
}

@Composable
private fun rememberCoverOwner(coverTransition: PlayerCoverTransitionState?): Any {
    val owner = remember { Any() }
    DisposableEffect(coverTransition) {
        onDispose { coverTransition?.clearFullscreenCover(owner) }
    }
    return owner
}

// 无渐隐、无顶层遮罩的圆角小封面，供唱片封套与歌词主场复用
@Composable
internal fun TabletRoundedCover(
    parts: FullPlayerLayoutParts,
    env: TabletPlayerEnv,
    modifier: Modifier = Modifier,
    cornerRadius: Dp = 10.dp
) {
    val coverTransition = LocalPlayerCoverTransition.current
    val coverOwner = rememberCoverOwner(coverTransition)
    TabletCoverContent(
        parts = parts,
        env = env,
        modifier = modifier
            .onGloballyPositioned { coords ->
                coverTransition?.reportFullscreenCover(
                    FullscreenCoverLook(coverOwner, coords.unclippedBoundsInRoot(), cornerRadius)
                )
            }
            .clip(RoundedCornerShape(cornerRadius))
            .graphicsLayer {
                val handoffHide = coverTransition?.isHandoffActive == true
                alpha = if (handoffHide) 0f else (1f - env.mvBackgroundAlphaProvider()).coerceIn(0f, 1f)
            }
    )
}

// 横屏三种样式共用的歌词字号、显示开关与 AI 导听状态
@Stable
internal class TabletLandscapeLyricsState(
    val fontSize: Int,
    val showLyricsArea: Boolean,
    private val isAiGuideAvailable: Boolean,
    private val aiGuideState: MutableState<Boolean>
) {
    // 导听不可用时按钮也不在，不收起就没有入口切回歌词
    val showAiGuide: Boolean get() = isAiGuideAvailable && aiGuideState.value

    // 没有歌词区时没有原位可换，改到全屏里看导听
    fun toggleAiGuide(openFullScreen: () -> Unit) {
        if (showLyricsArea) aiGuideState.value = !aiGuideState.value else openFullScreen()
    }
}

@Composable
internal fun rememberTabletLandscapeLyricsState(
    parts: FullPlayerLayoutParts,
    defaultFontSize: Float
): TabletLandscapeLyricsState {
    val lyricsSettings = rememberLyricsDisplaySettings()
    val fontSize = remember(lyricsSettings.fontSize, defaultFontSize) {
        calculateTabletLyricFontSize(lyricsSettings.fontSize.toFloat(), defaultFontSize).toInt()
    }
    val showLyricsArea = rememberLyricsAreaVisible(parts.songState, parts.podcast.isPodcast)
    val aiGuideState = remember { mutableStateOf(false) }
    LaunchedEffect(showLyricsArea, parts.currentKey) {
        if (!showLyricsArea) aiGuideState.value = false
    }
    return remember(fontSize, showLyricsArea, parts.aiGuideAvailable, aiGuideState) {
        TabletLandscapeLyricsState(
            fontSize = fontSize,
            showLyricsArea = showLyricsArea,
            isAiGuideAvailable = parts.aiGuideAvailable,
            aiGuideState = aiGuideState
        )
    }
}

// 卡片栏停在顶部时留在顶部，切歌后回到顶部；须随列表内容一起重组，不能被跳过
@Composable
@NonRestartableComposable
internal fun KeepCardsAtTop(listState: LazyListState, trackKey: Any) {
    val motion = LocalUiMotion.current
    // 各张卡片先后到达并插在前面，不钉住会跟着旧卡片往下滚
    SideEffect {
        val isAtTop = listState.firstVisibleItemIndex == 0 && listState.firstVisibleItemScrollOffset == 0
        if (isAtTop && !listState.isScrollInProgress) listState.requestScrollToItem(0)
    }
    // 切歌时旧卡片先被撤走，列表会停在半截位置
    val latestTrackKey by rememberUpdatedState(trackKey)
    LaunchedEffect(listState) {
        // 单独起协程，滚动被手指打断时不会连带停掉监听
        snapshotFlow { latestTrackKey }.drop(1).collect { launch { motion.scrollToItem(listState, 0) } }
    }
}

// 歌词与信息卡片共用的滚动栏：含 AI 导听、停在顶部、「回到歌词」与可选的边缘淡出
@Composable
internal fun TabletLyricsCardsColumn(
    parts: FullPlayerLayoutParts,
    env: TabletPlayerEnv,
    baseColor: Color,
    showLyricsArea: Boolean,
    showInfoCards: Boolean,
    showAiGuide: Boolean,
    fontSizeOverride: Int,
    infoCards: LazyListScope.() -> Unit,
    modifier: Modifier = Modifier,
    columnState: LazyListState = rememberLazyListState(),
    bottomFadeHeight: Dp = 0.dp,
    bottomSpacer: Dp = env.navBarBottom
) {
    val motion = LocalUiMotion.current
    val scope = rememberCoroutineScope()
    val showBackToLyrics by remember(showLyricsArea) {
        derivedStateOf {
            val lyricsHeight = columnState.layoutInfo.visibleItemsInfo.firstOrNull { it.index == 0 }?.size ?: 0
            showLyricsArea &&
                (columnState.firstVisibleItemIndex > 0 || columnState.firstVisibleItemScrollOffset > lyricsHeight / 2)
        }
    }
    val isScrolled by remember { derivedStateOf { columnState.canScrollBackward } }
    KeepCardsAtTop(columnState, parts.currentKey)
    DisposableEffect(columnState) {
        env.lyricsColumnState.value = columnState
        // 骨架淡入淡出时新页先上报、旧页后离开，只清自己那份
        onDispose { if (env.lyricsColumnState.value === columnState) env.lyricsColumnState.value = null }
    }
    val scrollGuard = remember(env.allowDragToClose) {
        if (env.allowDragToClose) {
            null
        } else {
            object : NestedScrollConnection {
                override fun onPostScroll(consumed: Offset, available: Offset, source: NestedScrollSource): Offset = available
                override suspend fun onPostFling(consumed: Velocity, available: Velocity): Velocity = available
            }
        }
    }

    val coverTransition = LocalPlayerCoverTransition.current
    val lyricsHandoffModifier = if (coverTransition != null) {
        Modifier.graphicsLayer {
            val p = coverTransition.progress().coerceIn(0f, 1f)
            if (p < 1f && coverTransition.isHandoffActive) {
                val t = tabletLyricsAlpha(p)
                alpha = t
                val slidePx = 36.dp.toPx() * (1f - t)
                translationX = if (coverTransition.isPanelAtStart) -slidePx else slidePx
            }
        }
    } else {
        Modifier
    }

    Box(
        modifier = modifier
            .then(lyricsHandoffModifier)
            .then(if (scrollGuard != null) Modifier.nestedScroll(scrollGuard) else Modifier)
    ) {
        LazyColumn(
            state = columnState,
            modifier = Modifier
                .fillMaxSize()
                .verticalEdgeFade(top = if (isScrolled) 28.dp else 0.dp, bottom = bottomFadeHeight)
        ) {
            if (showLyricsArea || showAiGuide) {
                item(key = TABLET_LYRICS_KEY) {
                    DisposableEffect(Unit) {
                        env.onLyricsVisibleChange(true)
                        onDispose { env.onLyricsVisibleChange(false) }
                    }
                    FullPlayerLyricsPane(
                        lyrics = parts.songState.lyrics,
                        isLyricsLoading = !hasDisplayableLyrics(parts.songState.lyrics),
                        currentLyricIndex = parts.currentLyricIndex,
                        activeLyricIndices = parts.activeLyricIndices,
                        highlightColor = MelodiaColors.TextPrimary.copy(alpha = UNSUNG_LYRIC_ALPHA),
                        lyricColors = rememberPluginLyricColors(parts.coverColors),
                        currentPositionProvider = parts.lyricPositionProvider,
                        isPlaying = parts.isPlaying,
                        onLyricClick = { line -> parts.onSeek(line.timeMs) },
                        onSeek = parts.onSeek,
                        fontSizeOverride = fontSizeOverride,
                        loadingColor = MelodiaColors.TextSecondary,
                        showAiGuide = showAiGuide,
                        aiGuideTrack = env.aiGuideTrack,
                        aiGuideViewModel = parts.aiGuideViewModel,
                        onOpenAiGuideSettings = parts.onOpenAiGuideSettings,
                        modifier = Modifier
                            .animateItem(
                                fadeInSpec = motion.tween(LYRICS_AREA_MS),
                                placementSpec = null,
                                fadeOutSpec = motion.tween(LYRICS_AREA_MS / 2)
                            )
                            .fillParentMaxHeight()
                            .padding(bottom = bottomSpacer)
                    )
                }
            }
            if (showInfoCards) {
                infoCards()
                item(key = TABLET_BOTTOM_SPACER_KEY) {
                    Spacer(modifier = Modifier.height(MelodiaSpacing.lg + bottomSpacer))
                }
            }
        }

        AnimatedVisibility(
            visible = showBackToLyrics && !showAiGuide,
            enter = uiEnter(fadeIn()),
            exit = uiExit(fadeOut()),
            modifier = Modifier
                .align(Alignment.TopCenter)
                .padding(top = MelodiaSpacing.sm)
        ) {
            Surface(
                // 浮在卡片上，用不透明色避免和底下内容叠在一起
                color = MelodiaColors.TextPrimary.copy(alpha = 0.18f).compositeOver(baseColor),
                shape = RoundedCornerShape(PillRadius),
                modifier = Modifier.pressable(MelodiaPress.Pill) {
                    scope.launch { motion.scrollToItem(columnState, 0) }
                }
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = MelodiaSpacing.md, vertical = 6.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Icon(
                        imageVector = MelodiaIcons.ChevronUp,
                        contentDescription = null,
                        tint = MelodiaColors.TextPrimary,
                        modifier = Modifier.size(18.dp)
                    )
                    Spacer(modifier = Modifier.width(MelodiaSpacing.xs))
                    Text(
                        text = S.player.lyrics.backToLyrics,
                        color = MelodiaColors.TextPrimary,
                        fontSize = 13.sp,
                        fontWeight = FontWeight.Medium
                    )
                }
            }
        }
    }
}

@Composable
internal fun rememberTabletDragModifier(env: TabletPlayerEnv): Modifier =
    if (env.allowDragToClose) {
        Modifier.draggable(
            orientation = Orientation.Vertical,
            state = rememberDraggableState(env.onDragDelta),
            onDragStarted = { env.onDragStart() },
            onDragStopped = { velocity -> env.onDragRelease(velocity) }
        )
    } else {
        Modifier
    }

// 读歌词期间沿用上一首的排版，读完再换，否则连续播纯音乐时歌词区会冒出来又收起
@Composable
internal fun rememberLyricsAreaVisible(songState: PlayerSongDetailState, isPodcast: Boolean): Boolean {
    // 首个来源没有歌词时别的来源可能还有，全部返回才算真没有
    val isLoading = songState.isLyricsLoading || songState.isMiniLyricLoading
    return rememberSettled(
        value = !isPodcast && hasDisplayableLyrics(songState.lyrics),
        isSettled = isPodcast || songState.lyrics.isNotEmpty() || !isLoading,
        initial = !isPodcast
    )
}

@Composable
internal fun rememberSettled(value: Boolean, isSettled: Boolean, initial: Boolean = value): Boolean {
    val held = remember { mutableStateOf(initial) }
    if (isSettled) held.value = value
    return held.value
}

// 内容按完整高度排版，只露出进度对应的比例
internal fun Modifier.revealHeight(progress: () -> Float): Modifier = clipToBounds()
    .layout { measurable, constraints ->
        val placeable = measurable.measure(constraints)
        val height = (placeable.height * progress()).roundToInt()
        layout(placeable.width, height) { placeable.place(0, 0) }
    }
    .graphicsLayer { alpha = progress() }

internal fun Modifier.heightBetween(start: Dp, stop: Dp, progress: () -> Float): Modifier = layout { measurable, constraints ->
    val height = lerp(start, stop, progress()).roundToPx()
    val placeable = measurable.measure(constraints.copy(minHeight = height, maxHeight = height))
    layout(placeable.width, height) { placeable.place(0, 0) }
}
