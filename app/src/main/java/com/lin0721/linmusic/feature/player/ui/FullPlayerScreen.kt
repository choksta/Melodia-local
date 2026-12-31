package com.lin0721.linmusic.feature.player.ui

import android.widget.Toast
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.ui.graphics.compositeOver
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.positionInRoot
import com.lin0721.linmusic.core.aiguide.AiGuideConfig
import com.lin0721.linmusic.core.aiguide.AiGuideConfigStore
import com.lin0721.linmusic.core.aiguide.AiGuideTrack
import com.lin0721.linmusic.core.aiguide.toAiGuideTrack
import com.lin0721.linmusic.core.comment.presentation.commentViewerId
import com.lin0721.linmusic.core.platform.PlatformMessages
import com.lin0721.linmusic.core.preferences.FullPlayerCardSetting
import com.lin0721.linmusic.core.preferences.PlayerCardEntry
import com.lin0721.linmusic.core.source.MusicPlatform
import com.lin0721.linmusic.core.auth.StoredAccount
import com.lin0721.linmusic.feature.player.presentation.hasDisplayableLyrics
import com.lin0721.linmusic.feature.localmusic.ui.rememberLocalLikeTarget
import kotlinx.coroutines.flow.flowOf
import com.lin0721.linmusic.core.preferences.PlayerCardEntries
import com.lin0721.linmusic.core.plugin.LocalPluginCards
import com.lin0721.linmusic.core.plugin.PlayerLayoutView
import com.lin0721.linmusic.core.plugin.PlayerLayoutArea
import com.lin0721.linmusic.core.plugin.PlayerLayoutSpec
import com.lin0721.linmusic.core.plugin.LayoutCoverColors
import com.lin0721.linmusic.core.plugin.LocalLayoutCoverColors
import com.lin0721.linmusic.core.plugin.LocalLayoutEnvironment
import com.lin0721.linmusic.core.plugin.androidPlayerLayout
import com.lin0721.linmusic.core.plugin.LocalPlayerLayouts
import com.lin0721.linmusic.core.plugin.LayoutHeader
import com.lin0721.linmusic.core.plugin.LayoutNodeType
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.AnimationVector1D
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animate
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.gestures.scrollBy
import com.lin0721.linmusic.core.comment.domain.CommentComposerState
import com.lin0721.linmusic.core.comment.domain.CommentFloorState
import com.lin0721.linmusic.core.comment.ui.CommentFloorScreen
import com.lin0721.linmusic.core.comment.ui.CommentFullScreen
import com.lin0721.linmusic.core.comment.ui.CommentsState
import com.lin0721.linmusic.core.ui.skin.CoverGroup
import com.lin0721.linmusic.core.ui.skin.isCoverBackdrop
import com.lin0721.linmusic.core.ui.theme.ImmersiveTheme
import com.lin0721.linmusic.core.ui.theme.KeepScreenOnWhile
import com.lin0721.linmusic.core.ui.theme.LightStatusBarIconsWhile
import com.lin0721.linmusic.core.ui.theme.LocalUiMotion
import com.lin0721.linmusic.core.ui.theme.MelodiaColors
import com.lin0721.linmusic.core.ui.theme.MelodiaSpacing
import com.lin0721.linmusic.core.ui.theme.ScreenSlideDurationMs
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.gestures.draggable
import androidx.compose.foundation.gestures.rememberDraggableState
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.graphicsLayer
import com.lin0721.linmusic.core.ui.back.BackDismissState
import androidx.compose.ui.graphics.lerp
import com.lin0721.linmusic.core.ui.back.MelodiaDismissBackHandler
import com.lin0721.linmusic.core.ui.back.backDismissPreview
import com.lin0721.linmusic.core.ui.back.rememberBackDismissState
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.layout
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.unit.Constraints
import kotlin.math.roundToInt
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.isSpecified
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.lin0721.linmusic.core.download.ui.DownloadQualityPickerSheet
import com.lin0721.linmusic.core.i18n.AppI18n
import com.lin0721.linmusic.core.i18n.S
import com.lin0721.linmusic.core.lanlink.PlaybackTarget
import com.lin0721.linmusic.core.lanlink.RoutingPlaybackController
import com.lin0721.linmusic.core.model.CommentItem
import com.lin0721.linmusic.core.model.Track
import com.lin0721.linmusic.core.model.composePlaybackInfoLabel
import com.lin0721.linmusic.core.model.playbackQualityLabel
import com.lin0721.linmusic.core.model.playbackSourceLabel
import com.lin0721.linmusic.core.player.NowPlaying
import com.lin0721.linmusic.core.player.PlayerManager
import com.lin0721.linmusic.core.player.normalizeFullPlayerCoverUrl
import com.lin0721.linmusic.core.player.rememberQueueItemCoverUrl
import com.lin0721.linmusic.core.platform.AlbumId
import com.lin0721.linmusic.core.platform.ArtistId
import com.lin0721.linmusic.core.ui.components.ArtistPickerEntry
import com.lin0721.linmusic.core.ui.components.CollectPromptEffect
import com.lin0721.linmusic.core.ui.components.ArtistPickerSheet
import com.lin0721.linmusic.core.ui.components.CoverPreviewBounds
import com.lin0721.linmusic.core.ui.components.LocalCoverPreview
import com.lin0721.linmusic.core.ui.components.SwipeQueueTarget
import com.lin0721.linmusic.core.ui.components.SwipeToSkipCover
import com.lin0721.linmusic.core.share.ShareCardKind
import com.lin0721.linmusic.core.share.SongShareLink
import com.lin0721.linmusic.core.ui.components.ToastManager
import com.lin0721.linmusic.core.ui.theme.playerBackdrop
import com.lin0721.linmusic.core.ui.theme.themedCoverBase
import com.lin0721.linmusic.feature.player.share.LyricShareSheet
import com.lin0721.linmusic.feature.podcast.ui.PodcastPlayerState
import com.lin0721.linmusic.core.ui.theme.FallbackBackdropPalette
import com.lin0721.linmusic.core.ui.theme.MelodiaOrientationClass
import com.lin0721.linmusic.core.ui.theme.PaletteMemoryCache
import com.lin0721.linmusic.core.ui.theme.PanelReflowFadeFromAlpha
import com.lin0721.linmusic.core.ui.theme.PanelReflowFadeSpec
import com.lin0721.linmusic.core.ui.theme.PlayerBackdropPalette
import com.lin0721.linmusic.core.ui.theme.RadiusCompact
import com.lin0721.linmusic.core.ui.theme.extractBackdropPaletteFromUrl
import com.lin0721.linmusic.core.ui.theme.melodiaNavigationBarBottomPadding
import com.lin0721.linmusic.core.ui.theme.melodiaStatusBarTopPadding
import com.lin0721.linmusic.core.ui.theme.rememberMelodiaOrientationClass
import com.lin0721.linmusic.core.ui.theme.LocalMelodiaPlayerPanelAtStart
import com.lin0721.linmusic.core.ui.theme.LocalMelodiaShortHeight
import com.lin0721.linmusic.core.player.PlaySource
import com.lin0721.linmusic.core.player.PersonalFmMode
import com.lin0721.linmusic.core.player.PlayMode
import com.lin0721.linmusic.core.player.QueueItem
import com.lin0721.linmusic.core.player.PlaybackController
import com.lin0721.linmusic.core.player.PodcastSeekPolicy
import com.lin0721.linmusic.core.player.PodcastSpeedPolicy
import com.lin0721.linmusic.core.player.QueueSourceDestination
import com.lin0721.linmusic.core.player.resolveQueueSourceDestination
import com.lin0721.linmusic.core.preferences.FullPlayerCard
import com.lin0721.linmusic.core.preferences.SettingsPreferences
import com.lin0721.linmusic.feature.settings.ui.AudioEffectSheet
import com.lin0721.linmusic.core.preferences.TabletPortraitStyle
import com.lin0721.linmusic.core.ui.theme.uiTween
import dev.chrisbanes.haze.HazeState
import dev.chrisbanes.haze.haze
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import org.koin.androidx.compose.koinViewModel
import org.koin.compose.koinInject

// 侧栏→全屏铺开到这个进度时竖排列表淡出完毕，宽屏/平板全屏排版从这里开始淡入
internal const val WideCrossfadeSplit = 0.6f

// 竖屏铺满时插件内容列占卡片宽度的比例
private const val PortraitFullscreenColumnFraction = 0.62f

@Composable
fun FullPlayerScreen(
    currentTrack: NowPlaying?,
    isPlaying: Boolean,
    currentPositionProvider: () -> Long,
    duration: Long,
    onTogglePlay: () -> Unit,
    onSeek: (Long) -> Unit,
    onClose: () -> Unit,
    isPlayerOpen: Boolean,
    onArtistClick: (Long) -> Unit,
    onAlbumClick: (Long) -> Unit,
    onKugouArtistClick: (String) -> Unit = {},
    onKugouAlbumClick: (String) -> Unit = {},
    onPlaylistClick: (Long) -> Unit = {},
    onPlaylistEntityClick: (String, Boolean) -> Unit = { _, _ -> },
    onRadioClick: (Long) -> Unit = {},
    onNavigateToProfile: (Long) -> Unit = {},
    onNavigateToPrivateChat: (Long) -> Unit = {},
    onOpenAiGuideSettings: () -> Unit = {},
    onDragClose: (Float, Float) -> Unit = { _, _ -> },
    // 手机全屏：封面按可用高度收缩，快捷操作行需让开导航栏
    fitCoverAboveNavigationBar: Boolean = false,
    // 以下为平板常驻面板用，手机全屏保持默认值
    // 封面按可用高度收缩，保证首屏完整显示到快捷操作行
    fitCoverToViewport: Boolean = false,
    // 播放内容列的最大宽度，超出部分只铺背景、内容列居中
    contentMaxWidth: Dp = Dp.Unspecified,
    onToggleSidebarFullscreen: (() -> Unit)? = null,
    isSidebarFullscreen: Boolean = false,
    // 侧栏→全屏的铺开进度（0 侧栏、1 全屏）与全屏时的卡片宽度。横屏全屏换成宽屏两栏排版，
    // 铺开过程中两套排版各按最终宽度排一次、交叉淡入淡出；竖屏全屏沿用竖排列表，按比例放宽并居中
    sidebarFullscreenProgress: (() -> Float)? = null,
    fullscreenContentWidth: Dp = Dp.Unspecified,
    isPlayerVisible: Boolean = isPlayerOpen,
    onLyricsFullScreenChange: (Boolean) -> Unit = {},
    onLyricsControlsVisibilityChange: (Boolean) -> Unit = {}
) {
    // 播放区透出皮肤背景图或动态封面视频过渡过半时按深色配色渲染，保证浅色主题下的可读性
    val outerIsDark = MelodiaColors.IsDark
    val dynamicCoverProgress = remember { Animatable(0f) }
    LaunchedEffect(currentTrack == null) {
        if (currentTrack == null) {
            dynamicCoverProgress.snapTo(0f)
        }
    }
    val playerBackdrop = isCoverBackdrop(CoverGroup.PLAYER) &&
        LocalPlayerLayouts.current.androidPlayerLayout(
            rememberMelodiaOrientationClass() == MelodiaOrientationClass.Landscape)?.canvasScript == null
    val isDynamicCoverImmersive by remember {
        derivedStateOf { dynamicCoverProgress.value >= 0.5f }
    }
    val immersiveActive = playerBackdrop || isDynamicCoverImmersive
    LightStatusBarIconsWhile(isPlayerOpen && immersiveActive && onToggleSidebarFullscreen == null)
    PlayerTintScope(
        immersiveBackdrop = playerBackdrop,
        progressProvider = { dynamicCoverProgress.value }
    ) {
        FullPlayerScreenContent(
            currentTrack = currentTrack,
            isPlaying = isPlaying,
            currentPositionProvider = currentPositionProvider,
            duration = duration,
            onTogglePlay = onTogglePlay,
            onSeek = onSeek,
            onClose = onClose,
            isPlayerOpen = isPlayerOpen,
            onArtistClick = onArtistClick,
            onAlbumClick = onAlbumClick,
            onKugouArtistClick = onKugouArtistClick,
            onKugouAlbumClick = onKugouAlbumClick,
            onPlaylistClick = onPlaylistClick,
            onPlaylistEntityClick = onPlaylistEntityClick,
            onRadioClick = onRadioClick,
            onNavigateToProfile = onNavigateToProfile,
            onNavigateToPrivateChat = onNavigateToPrivateChat,
            onOpenAiGuideSettings = onOpenAiGuideSettings,
            onDragClose = onDragClose,
            fitCoverAboveNavigationBar = fitCoverAboveNavigationBar,
            fitCoverToViewport = fitCoverToViewport,
            contentMaxWidth = contentMaxWidth,
            onToggleSidebarFullscreen = onToggleSidebarFullscreen,
            isSidebarFullscreen = isSidebarFullscreen,
            sidebarFullscreenProgress = sidebarFullscreenProgress,
            fullscreenContentWidth = fullscreenContentWidth,
            isPlayerVisible = isPlayerVisible,
            onLyricsFullScreenChange = onLyricsFullScreenChange,
            onLyricsControlsVisibilityChange = onLyricsControlsVisibilityChange,
            dynamicCoverProgress = dynamicCoverProgress,
            outerIsDark = outerIsDark
        )
    }
}

@Composable
private fun PlayerTintScope(
    immersiveBackdrop: Boolean,
    progressProvider: () -> Float,
    content: @Composable () -> Unit
) {
    // 切换沉浸配色时保留内容状态，否则动态封面播放器会被销毁重建并反复触发切换
    val currentContent by rememberUpdatedState(content)
    val movableContent = remember { movableContentOf { currentContent() } }
    if (immersiveBackdrop) {
        ImmersiveTheme(base = null, content = movableContent)
    } else {
        val progress = progressProvider().coerceIn(0f, 1f)
        if (progress > 0f) {
            ImmersiveTheme(base = null, fraction = progress, content = movableContent)
        } else {
            movableContent()
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun FullPlayerScreenContent(
    currentTrack: NowPlaying?,
    isPlaying: Boolean,
    currentPositionProvider: () -> Long,
    duration: Long,
    onTogglePlay: () -> Unit,
    onSeek: (Long) -> Unit,
    onClose: () -> Unit,
    isPlayerOpen: Boolean,
    onArtistClick: (Long) -> Unit,
    onAlbumClick: (Long) -> Unit,
    onKugouArtistClick: (String) -> Unit = {},
    onKugouAlbumClick: (String) -> Unit = {},
    onPlaylistClick: (Long) -> Unit = {},
    onPlaylistEntityClick: (String, Boolean) -> Unit = { _, _ -> },
    onRadioClick: (Long) -> Unit = {},
    onNavigateToProfile: (Long) -> Unit = {},
    onNavigateToPrivateChat: (Long) -> Unit = {},
    onOpenAiGuideSettings: () -> Unit = {},
    onDragClose: (Float, Float) -> Unit = { _, _ -> },
    // 手机全屏：封面按可用高度收缩，快捷操作行需让开导航栏
    fitCoverAboveNavigationBar: Boolean = false,
    // 以下为平板常驻面板用，手机全屏保持默认值
    // 封面按可用高度收缩，保证首屏完整显示到快捷操作行
    fitCoverToViewport: Boolean = false,
    // 播放内容列的最大宽度，超出部分只铺背景、内容列居中
    contentMaxWidth: Dp = Dp.Unspecified,
    onToggleSidebarFullscreen: (() -> Unit)? = null,
    isSidebarFullscreen: Boolean = false,
    // 侧栏→全屏的铺开进度（0 侧栏、1 全屏）与全屏时的卡片宽度。横屏全屏换成宽屏两栏排版，
    // 铺开过程中两套排版各按最终宽度排一次、交叉淡入淡出；竖屏全屏沿用竖排列表，按比例放宽并居中
    sidebarFullscreenProgress: (() -> Float)? = null,
    fullscreenContentWidth: Dp = Dp.Unspecified,
    isPlayerVisible: Boolean = isPlayerOpen,
    onLyricsFullScreenChange: (Boolean) -> Unit = {},
    onLyricsControlsVisibilityChange: (Boolean) -> Unit = {},
    dynamicCoverProgress: Animatable<Float, AnimationVector1D>,
    outerIsDark: Boolean
) {
    val motion = LocalUiMotion.current
    if (currentTrack == null) return

    val context = LocalContext.current
    val coverPreview = LocalCoverPreview.current
    val haptic = LocalHapticFeedback.current
    val coroutineScope = rememberCoroutineScope()
    val viewModel: PlayerViewModel = koinViewModel()
    val settingsPreferences: SettingsPreferences = koinInject()
    // 输出设备切换为 Android 专属能力，不在跨平台接口里
    val playerManager: PlayerManager = koinInject()
    val routingController: RoutingPlaybackController = koinInject()
    val activeTarget by routingController.activeTarget.collectAsStateWithLifecycle()
    val dlnaCastManager: com.lin0721.linmusic.core.dlna.DlnaCastManager = koinInject()
    val dlnaTarget by dlnaCastManager.target.collectAsStateWithLifecycle()
    val remoteDeviceName = (activeTarget as? PlaybackTarget.Remote)?.peer?.deviceName
        ?: (dlnaTarget as? com.lin0721.linmusic.core.dlna.DlnaCastManager.CastTarget.Dlna)?.device?.friendlyName
    val lyricPositionProvider: () -> Long = {
        // 保留采样状态的读取依赖，让暂停时的手动跳转也触发重绘；
        // 扫色进度使用当前生效控制器（本机或远端）的平滑推进时钟。
        currentPositionProvider()
        viewModel.playerManager.currentPositionNow()
    }
    val songDetailState by viewModel.songDetailState.collectAsStateWithLifecycle()
    val songDetail = songDetailState.songDetail
    // 大播放按钮专用：弱网缓冲期间也要立刻显示"暂停中"图标，不能等音频真正流出的 isPlaying；
    // 歌词区/顶栏/队列等其他地方仍按严格的 isPlaying 判断，不受影响
    val playWhenReady by viewModel.playerManager.playWhenReady.collectAsStateWithLifecycle()
    val currentLyricIndex by viewModel.currentLyricIndex.collectAsStateWithLifecycle()
    val activeLyricIndices by viewModel.activeLyricIndices.collectAsStateWithLifecycle()
    val playContext by viewModel.playerManager.playContext.collectAsStateWithLifecycle()
    val playSource by viewModel.playerManager.playSource.collectAsStateWithLifecycle()
    val personalFmMode by viewModel.personalFmMode.collectAsStateWithLifecycle()
    val personalFmModes by viewModel.personalFmModes.collectAsStateWithLifecycle()
    val canSwitchFmMode = personalFmModes.isNotEmpty()
    val isPersonalFm = playContext == PlaybackController.CONTEXT_PERSONAL_FM
    val sleepTimerRemaining by viewModel.sleepTimerRemaining.collectAsStateWithLifecycle()
    val commentsState by viewModel.commentsState.collectAsStateWithLifecycle()
    val playbackSpeed by viewModel.playerManager.playbackSpeed.collectAsStateWithLifecycle()
    val playMode by viewModel.playerManager.playMode.collectAsStateWithLifecycle()
    val playerButtonLayout by viewModel.playerButtonLayout.collectAsStateWithLifecycle()
    val queue by viewModel.playerManager.queue.collectAsStateWithLifecycle()
    val currentQueueIndex by viewModel.playerManager.currentIndex.collectAsStateWithLifecycle()
    val currentQueueItem by viewModel.playerManager.currentQueueItem.collectAsStateWithLifecycle()
    val onDislikeNotSupported: () -> Unit = {
        Toast.makeText(context, AppI18n.current.player.core.fmOnlyDislikeToast, Toast.LENGTH_SHORT).show()
    }
    val previousQueueItem by viewModel.playerManager.previousQueueItem.collectAsStateWithLifecycle()
    val nextQueueItem by viewModel.playerManager.nextQueueItem.collectAsStateWithLifecycle()
    val overlays = remember { FullPlayerOverlayState() }
    var isLyricsFullScreen by remember { mutableStateOf(false) }
    var openLyricsInAiGuide by remember { mutableStateOf(false) }
    // 模式只在打开时设定，关闭时重置会让退场动画闪回歌词
    val openFullScreenLyrics: (Boolean) -> Unit = { showAiGuide ->
        openLyricsInAiGuide = showAiGuide
        isLyricsFullScreen = true
    }
    // 仅在有歌词的歌曲间保留用户选择的卡片模式
    var cardShowAiGuide by remember { mutableStateOf(false) }
    val aiGuideConfigStore: AiGuideConfigStore = koinInject()
    val aiGuideViewModel: AiGuideViewModel = koinViewModel()
    val aiGuideConfig by aiGuideConfigStore.config.collectAsStateWithLifecycle(initialValue = AiGuideConfig())
    val currentLanguage by AppI18n.languageFlow.collectAsStateWithLifecycle(initialValue = AppI18n.currentLanguage)
    // 手机全屏歌词盖住状态栏且是有色底，浅色主题下状态栏图标切为浅色
    LightStatusBarIconsWhile(
        isPlayerOpen && isLyricsFullScreen && onToggleSidebarFullscreen == null &&
            LocalPlayerLayouts.current[PlayerLayoutArea.ANDROID_LYRICS]?.hasCustomBackdrop != true
    )

    LaunchedEffect(isLyricsFullScreen) {
        onLyricsFullScreenChange(isLyricsFullScreen)
        if (!isLyricsFullScreen) {
            onLyricsControlsVisibilityChange(true)
        }
    }
    DisposableEffect(Unit) {
        onDispose {
            onLyricsFullScreenChange(false)
            onLyricsControlsVisibilityChange(true)
        }
    }
    val sleepTimerRequests: com.lin0721.linmusic.core.player.SleepTimerRequests = koinInject()
    val pendingOpenTimer by sleepTimerRequests.pendingOpenTimer.collectAsStateWithLifecycle()
    LaunchedEffect(pendingOpenTimer, isPlayerVisible) {
        if (pendingOpenTimer && isPlayerVisible && sleepTimerRequests.consumeOpenTimer()) {
            overlays.showTimerSheet = true
        }
    }
    val composerState by viewModel.composerState.collectAsStateWithLifecycle()
    val floorState by viewModel.floorState.collectAsStateWithLifecycle()
    val commentTargetVersion by viewModel.commentTargetVersion.collectAsStateWithLifecycle()
    LaunchedEffect(floorState is CommentFloorState.Idle, overlays.showCommentFloor) {
        if (viewModel.floorState.value is CommentFloorState.Idle) {
            overlays.showCommentFloor = false
        }
    }
    val userProfile by viewModel.userProfile.collectAsStateWithLifecycle()
    val isHeartModeAvailable = userProfile != null &&
        (currentQueueItem == null || currentQueueItem?.effectivePlatform == MusicPlatform.NETEASE)
    val platformAccounts by viewModel.platformAccounts.collectAsStateWithLifecycle()
    var collectSongId by remember { mutableStateOf<Long?>(null) }
    val localLike = rememberLocalLikeTarget(currentQueueItem?.takeIf { it.radioId == 0L }?.localUri)
    val effectiveSongDetailState = if (localLike != null) {
        songDetailState.copy(isLiked = localLike.isLiked)
    } else {
        songDetailState
    }
    // 未收藏一键喜欢，已收藏打开加入歌单弹窗；本地库曲目直接走本地喜欢
    val openCollectSheet: (Long) -> Unit = { songId ->
        collectSongId = songId
        viewModel.prepareCollectDialog(songId)
    }
    val onCollectButtonClick: () -> Unit = {
        if (localLike != null) {
            localLike.toggle()
        } else {
            currentTrack.mediaId.toLongOrNull()?.let { songId ->
                if (songDetailState.isLiked) openCollectSheet(songId) else viewModel.quickLike(songId)
            }
        }
    }
    CollectPromptEffect(viewModel.collectPromptEvent, openCollectSheet)
    var artistPickerEntries by remember { mutableStateOf<List<ArtistPickerEntry>>(emptyList()) }
    // 歌手入口统一走这里：单歌手直接跳转，多歌手弹选择面板（头像优先取已加载的歌手卡片资料）
    // 平台曲目的艺人卡片与艺人专辑携带平台 id，转成规范 id 走平台页面
    val cardArtistClick: (Long) -> Unit = { id ->
        val entityId = songDetailState.artistEntityIds[id]
            ?: if (songDetailState.kugouLinks != null) ArtistId.kugou(id.toString()).canonical else null
        if (entityId != null) onKugouArtistClick(entityId) else onArtistClick(id)
    }
    val cardAlbumClick: (Long) -> Unit = { id ->
        if (songDetailState.kugouLinks != null) onKugouAlbumClick(AlbumId.kugou(id.toString()).canonical) else onAlbumClick(id)
    }
    val openSongArtist: () -> Unit = openSongArtist@{
        // 酷狗曲目歌手用规范 id 跳转，没有歌手 id 时不响应
        songDetailState.kugouLinks?.let { links ->
            when (links.artists.size) {
                0 -> Unit
                1 -> onKugouArtistClick(links.artists.first().entityId)
                else -> artistPickerEntries = links.artists.map { artist ->
                    ArtistPickerEntry(id = 0L, name = artist.name, entityId = artist.entityId)
                }
            }
            return@openSongArtist
        }
        // QQ 歌手同样只能用规范 id 跳转
        val entityArtists = songDetailState.artists.mapNotNull { card ->
            songDetailState.artistEntityIds[card.artistId]?.let { entityId ->
                ArtistPickerEntry(
                    id = 0L,
                    name = card.artistName,
                    avatarUrl = card.artistDetail?.avatar?.takeIf { it.isNotBlank() },
                    entityId = entityId
                )
            }
        }
        if (entityArtists.isNotEmpty()) {
            entityArtists.singleOrNull()?.entityId?.let(onKugouArtistClick)
                ?: run { artistPickerEntries = entityArtists }
            return@openSongArtist
        }
        val avatars = songDetailState.artists.associate { it.artistId to it.artistDetail?.avatar }
        val artists = songDetail?.ar.orEmpty()
            .filter { it.id > 0L }
            .distinctBy { it.id }
            .map { ar ->
                ArtistPickerEntry(
                    id = ar.id,
                    name = ar.name,
                    avatarUrl = avatars[ar.id]?.takeIf { it.isNotBlank() }
                        ?: ar.picUrl.ifBlank { ar.img1v1Url }.takeIf { it.isNotBlank() }
                )
            }
        when (artists.size) {
            0 -> ToastManager.showToast(AppI18n.current.player.core.artistNotFoundToast)
            1 -> onArtistClick(artists.first().id)
            else -> artistPickerEntries = artists
        }
    }
    val openSongAlbum: () -> Unit = openSongAlbum@{
        // 酷狗曲目没有专辑 id 时不响应也不提示
        songDetailState.kugouLinks?.let { links ->
            links.albumEntityId?.let(onKugouAlbumClick)
            return@openSongAlbum
        }
        songDetailState.albumEntityId?.let { entityId ->
            onKugouAlbumClick(entityId)
            return@openSongAlbum
        }
        val albumId = songDetail?.al?.id ?: 0L
        if (albumId > 0L) {
            onAlbumClick(albumId)
        } else {
            ToastManager.showToast(AppI18n.current.player.core.albumNotFoundToast)
        }
    }
    val queueSourceDestination = remember(playSource, playContext, currentQueueItem) {
        resolveQueueSourceDestination(playSource, playContext, currentQueueItem)
    }
    val openPlaylistSource: (() -> Unit)? = queueSourceDestination?.let { dest ->
        {
            when (dest) {
                is QueueSourceDestination.Playlist -> if (dest.isAlbum) onAlbumClick(dest.id) else onPlaylistClick(dest.id)
                is QueueSourceDestination.PlaylistEntity -> onPlaylistEntityClick(dest.entityId, dest.isAlbum)
                is QueueSourceDestination.Radio -> onRadioClick(dest.radioId)
            }
        }
    }
    val podcast by viewModel.podcastState.collectAsStateWithLifecycle()
    val openSpeedPicker: (() -> Unit)? = if (podcast.isPodcast) {
        { overlays.showSpeedSheet = true }
    } else {
        null
    }
    // 播客节目没有歌词、歌曲评论与歌手专辑信息，信息卡与小歌词整体不展示
    val storedCardLayout by viewModel.fullPlayerCardLayout.collectAsStateWithLifecycle()
    val cardLayout = if (podcast.isPodcast) emptyList() else storedCardLayout
    val pluginCards = LocalPluginCards.current
    val storedCardEntries by (pluginCards?.source?.entries ?: remember { flowOf(emptyList()) })
        .collectAsStateWithLifecycle(emptyList())
    val cardEntries = when {
        podcast.isPodcast -> emptyList()
        storedCardEntries.isEmpty() -> PlayerCardEntries.merge(null, emptyList())
        else -> storedCardEntries
    }
    val storedShowMiniLyric by viewModel.showMiniLyric.collectAsStateWithLifecycle()
    val showMiniLyric = storedShowMiniLyric && !podcast.isPodcast
    val fillPlayerFirstScreen by viewModel.fillPlayerFirstScreen.collectAsStateWithLifecycle()
    val lyricsCardShowTranslation by viewModel.lyricsCardShowTranslation.collectAsStateWithLifecycle()
    val dynamicCoverEnabled by viewModel.dynamicCoverEnabled.collectAsStateWithLifecycle()
    val dynamicCoverUrl by viewModel.dynamicCoverUrl.collectAsStateWithLifecycle()
    val dynamicCoverCacheKey by viewModel.dynamicCoverCacheKey.collectAsStateWithLifecycle()
    val mvBackgroundEnabled by viewModel.mvBackgroundEnabled.collectAsStateWithLifecycle()
    val mvBackgroundDisplayMode by viewModel.mvBackgroundDisplayMode.collectAsStateWithLifecycle()
    val mvUrl by viewModel.mvUrl.collectAsStateWithLifecycle()
    val mvCacheKey by viewModel.mvCacheKey.collectAsStateWithLifecycle()
    val isMvFitMode = mvBackgroundDisplayMode == SettingsPreferences.MV_DISPLAY_MODE_FIT
    val connectedDevice = rememberCurrentOutputDevice()

    LaunchedEffect(viewModel) {
        viewModel.toastEvent.collect { message ->
            ToastManager.showToast(message)
        }
    }

    val lyricsBackDismissState = rememberBackDismissState()
    val commentsBackDismissState = rememberBackDismissState()
    val commentFloorBackDismissState = rememberBackDismissState()

    BackHandler(enabled = overlays.showQueueSheet) {
        overlays.showQueueSheet = false
    }

    MelodiaDismissBackHandler(
        enabled = isLyricsFullScreen,
        state = lyricsBackDismissState
    ) {
        isLyricsFullScreen = false
    }

    BackHandler(enabled = overlays.showMoreOptionsSheet) {
        overlays.showMoreOptionsSheet = false
    }

    BackHandler(enabled = overlays.showTimerSheet) {
        overlays.showTimerSheet = false
    }

    MelodiaDismissBackHandler(
        enabled = overlays.showCommentsSheet,
        state = commentsBackDismissState
    ) {
        overlays.showCommentsSheet = false
    }

    MelodiaDismissBackHandler(
        enabled = overlays.showCommentFloor,
        state = commentFloorBackDismissState
    ) {
        overlays.showCommentFloor = false
    }

    FullPlayerSheetBackHandlers(overlays)

    val fullScreenLyricSecondaryMode by settingsPreferences.fullScreenLyricSecondaryMode.collectAsStateWithLifecycle(initialValue = "translation")
    val fullScreenLyricKeepScreenOn by settingsPreferences.fullScreenLyricKeepScreenOn.collectAsStateWithLifecycle(initialValue = false)

    val hasTranslation = remember(songDetailState.lyrics) { songDetailState.lyrics.any { it.translation != null } }
    val hasRoma = remember(songDetailState.lyrics) { songDetailState.lyrics.any { it.roma != null } }

    val handleToggleSecondaryMode: () -> Unit = {
        val nextMode = when {
            hasTranslation && hasRoma -> when (fullScreenLyricSecondaryMode) {
                "translation" -> "roma"
                "roma" -> "none"
                else -> "translation"
            }
            hasTranslation -> when (fullScreenLyricSecondaryMode) {
                "translation" -> "none"
                else -> "translation"
            }
            hasRoma -> when (fullScreenLyricSecondaryMode) {
                "roma" -> "none"
                else -> "roma"
            }
            else -> "none"
        }
        coroutineScope.launch {
            settingsPreferences.saveFullScreenLyricSecondaryMode(nextMode)
        }
    }

    // 正在组合中的平板歌词区个数（滑到卡片区后移出）；骨架淡入淡出时新旧两页会同时在场
    var visibleLyricsAreas by remember { mutableIntStateOf(0) }
    val isWideLyricsVisible = visibleLyricsAreas > 0
    val onLyricsAreaVisibleChange: (Boolean) -> Unit = remember { { visibleLyricsAreas += if (it) 1 else -1 } }

    KeepScreenOnWhile(
        shouldKeepScreenOn(
            keepScreenOnEnabled = fullScreenLyricKeepScreenOn,
            isPlayerVisible = isPlayerVisible && !overlays.showCommentsSheet && !overlays.showCommentFloor && !overlays.showShareCard,
            isLyricsScreenVisible = isLyricsFullScreen || isWideLyricsVisible,
            isPlaying = isPlaying
        )
    )

    // 全屏歌词与宽屏歌词区的逐字滚动都需要更密的进度回调
    DisposableEffect(isLyricsFullScreen || isWideLyricsVisible, isPlaying) {
        if ((isLyricsFullScreen || isWideLyricsVisible) && isPlaying) {
            viewModel.playerManager.setPositionUpdateInterval(50L)
        } else {
            viewModel.playerManager.setPositionUpdateInterval(1000L)
        }
        onDispose {
            viewModel.playerManager.setPositionUpdateInterval(1000L)
        }
    }

    // 新封面取色完成前沿用上一首的底色，避免中途闪回默认灰
    var colorPalette by remember {
        mutableStateOf(
            PaletteMemoryCache.get(currentTrack.mediaId) ?: FallbackBackdropPalette
        )
    }
    val colors = rememberFullPlayerColors(colorPalette)
    val lyricsCoverColors = LayoutCoverColors(colorPalette.base, colorPalette.textHighlight, colorPalette.palette)

    val title = currentTrack.title
    // 入口未传歌手名时，用已加载的歌曲详情兜底
    val artist = currentTrack.artist.ifBlank {
        songDetail?.ar
            ?.map { it.name.trim() }
            ?.filter { it.isNotEmpty() }
            ?.joinToString(" / ")
            .orEmpty()
    }
    val qualityDisplay = rememberPlaybackInfoDisplay(viewModel, currentTrack.mediaId, podcast.isPodcast)
    val qualityLabel = qualityDisplay?.label
    LaunchedEffect(qualityDisplay == null) {
        if (qualityDisplay == null) overlays.showQualityDetailSheet = false
    }
    val rawCoverUrl = normalizeFullPlayerCoverUrl(
        currentTrack.artworkUri.orEmpty()
    )
    val fallbackCoverUrl = currentQueueItem?.let {
        normalizeFullPlayerCoverUrl(rememberQueueItemCoverUrl(it.coverUrl, it.songId, it.localUri))
    }.orEmpty()
    val coverUrl = rawCoverUrl.ifBlank { fallbackCoverUrl }
    // 预览封面解析
    val previousCoverUrl = previousQueueItem?.let {
        normalizeFullPlayerCoverUrl(rememberQueueItemCoverUrl(it.coverUrl, it.songId, it.localUri))
    }
    val nextCoverUrl = nextQueueItem?.let {
        normalizeFullPlayerCoverUrl(rememberQueueItemCoverUrl(it.coverUrl, it.songId, it.localUri))
    }

    // 取色跟封面显示解码完全脱钩，单独发一次固定尺寸的请求；放在宿主里，竖排与宽屏两栏排版共用一份结果
    LaunchedEffect(currentTrack.mediaId, coverUrl) {
        val cached = PaletteMemoryCache.get(currentTrack.mediaId)
        if (cached != null) {
            colorPalette = cached
        } else if (coverUrl.isNotEmpty()) {
            val palette = extractBackdropPaletteFromUrl(context, coverUrl)
            colorPalette = palette
            PaletteMemoryCache.put(currentTrack.mediaId, palette)
        } else {
            colorPalette = FallbackBackdropPalette
        }
    }

    // 歌名/歌手要跟封面一起冻结：队列已经先切过去、currentTrack 还没跟上时，
    // 直接用实时值会让封面下方的文字在滑动/切歌过程中先于封面硬跳
    val swipeQueueTarget = SwipeQueueTarget(currentQueueIndex, currentQueueItem?.songId?.toString())
    var displayedTitle by remember { mutableStateOf(title) }
    var displayedArtist by remember { mutableStateOf(artist) }
    if (swipeQueueTarget.isAheadOf(currentTrack.mediaId)) {
        // 队列已经先切过去，曲目数据还没跟上，先保留原文字，等 currentTrack 落地后再刷新
    } else {
        displayedTitle = title
        displayedArtist = artist
    }
    val currentTrackWork by viewModel.currentTrackWork.collectAsStateWithLifecycle()
    val resolvedTrackWork = remember(currentTrack.mediaId, displayedTitle, displayedArtist, currentTrackWork, songDetailState.songDetail) {
        resolveTrackWorkDisplay(
            songId = currentTrack.mediaId.toLongOrNull(),
            fullTitle = displayedTitle,
            artist = displayedArtist,
            trackWork = currentTrackWork,
            songDetail = songDetailState.songDetail
        )
    }

    // 优先取当前缓存规格，打开首帧直接命中内存缓存
    val previewCoverUrl = coverUrl.ifBlank { currentTrack.artworkUri.orEmpty() }
    val onCoverLongClick: ((CoverPreviewBounds?) -> Unit)? = if (previewCoverUrl.isNotBlank()) {
        { bounds ->
            haptic.performHapticFeedback(HapticFeedbackType.LongPress)
            coverPreview.open(previewCoverUrl, displayedTitle, bounds)
        }
    } else {
        null
    }

    // 未匹配云端的本地歌曲只有负数占位 id，没有可复制的链接；播客同样不生成歌曲链接
    // 切歌瞬间 currentQueueItem 可能先于 currentTrack 更新，按 mediaId 匹配避免链接错配
    val currentTrackSongId = currentTrack.mediaId.toLongOrNull()
    val matchedQueueItem = currentQueueItem?.takeIf { it.songId.toString() == currentTrack.mediaId }
        ?: currentTrackSongId?.let { id -> queue.firstOrNull { it.songId == id } }
    val isCurrentPodcast = if (matchedQueueItem != null) {
        matchedQueueItem.radioId > 0L || (currentQueueItem?.songId == matchedQueueItem.songId && podcast.isPodcast)
    } else {
        podcast.isPodcast
    }
    val aiGuideTrack = matchedQueueItem?.toAiGuideTrack()?.takeIf { !isCurrentPodcast }
    val aiGuideAvailable = aiGuideConfig.isConfigured && aiGuideTrack != null
    val songLink = if (isCurrentPodcast) {
        null
    } else {
        matchedQueueItem?.let(SongShareLink::from)
            ?: currentTrackSongId
                ?.takeIf { it > 0 && !songDetailState.isLocalOnly }
                ?.let(SongShareLink::netease)
    }

    // 分享卡片不依赖云端 id，本地歌曲同样可用
    fun shareCurrentSong() {
        overlays.showMoreOptionsSheet = false
        overlays.showShareCard = true
    }

    val listState = rememberLazyListState()
    val hazeState = remember { HazeState() }
    val lyricsCoverage = remember { LyricsOverlayCoverage() }
    val density = LocalDensity.current
    val navigationBarBottomPadding = melodiaNavigationBarBottomPadding()
    val pluginLayouts = LocalPlayerLayouts.current
    val isLandscape = rememberMelodiaOrientationClass() == MelodiaOrientationClass.Landscape
    val pluginFullLayout = pluginLayouts.androidPlayerLayout(isLandscape)
    val pluginWideLayout = pluginLayouts[PlayerLayoutArea.ANDROID_FULL_PLAYER_WIDE]
    val pluginLyricsLayout = pluginLayouts[PlayerLayoutArea.ANDROID_LYRICS]
    // 插件关掉卡片流时首屏就是整页
    val showInfoCards = pluginFullLayout?.frame?.cards != false
    val allCardsHidden = cardLayout.none { it.visible }
    val canFillWithCards = sidebarFullscreenProgress == null && pluginFullLayout?.hostContent != false &&
        showInfoCards && !allCardsHidden
    val fillWithCards = fillPlayerFirstScreen && canFillWithCards
    // 平板侧栏里播客下接节目卡片，剩余高度不摊进控件间距
    val showPodcastCards = podcast.isPodcast && showInfoCards && sidebarFullscreenProgress != null
    val podcastContent by viewModel.podcastRadioContent.collectAsStateWithLifecycle()
    val podcastProgress by viewModel.podcastProgress.collectAsStateWithLifecycle()
    val currentSongId = currentTrack.mediaId.toLongOrNull() ?: 0L
    val fillScreenEnabled = (allCardsHidden && !showPodcastCards) || fillWithCards
    val fillTail = MelodiaSpacing.md + navigationBarBottomPadding
    // 小歌词腾出的高度均分给各区块间距
    val animatedItemGap by animateDpAsState(
        targetValue = if (showMiniLyric) 0.dp else MelodiaSpacing.sm,
        animationSpec = uiTween(durationMillis = 300, easing = FastOutSlowInEasing),
        label = "item_gap"
    )

    val scrollToLyricsCard: () -> Unit = {
        val visible = visibleInfoCards(songDetailState, commentsState, cardLayout, aiGuideAvailable = aiGuideAvailable)
        val lyricCardIndex = visible.cards.indexOf(FullPlayerCard.LYRICS)
        if (lyricCardIndex >= 0) {
            val fallbackIndex = fullPlayerInfoStartIndex(
                hasFillGap = fillScreenEnabled,
                hasItemGap = animatedItemGap > 0.dp
            ) + lyricCardIndex
            coroutineScope.launch {
                val layoutInfo = listState.layoutInfo
                val visibleItem = layoutInfo.visibleItemsInfo.find { it.key == FullPlayerCard.LYRICS.key }
                val targetIndex = visibleItem?.index ?: fallbackIndex
                val cardHeightPx = visibleItem?.size ?: with(density) { 300.dp.roundToPx() }
                val bottomReservePx = with(density) { (80.dp + navigationBarBottomPadding).roundToPx() }
                val desiredTopPx = (layoutInfo.viewportSize.height - cardHeightPx - bottomReservePx).coerceAtLeast(0)

                if (visibleItem != null) {
                    val deltaToScroll = (visibleItem.offset - desiredTopPx).toFloat()
                    if (kotlin.math.abs(deltaToScroll) > 1f) {
                        motion.scrollBy(listState, deltaToScroll)
                    }
                } else {
                    motion.scrollToItem(
                        listState,
                        index = targetIndex,
                        scrollOffset = -desiredTopPx
                    )
                }
            }
        }
    }

    val isPanelAtStart = LocalMelodiaPlayerPanelAtStart.current
    val isShortHeight = LocalMelodiaShortHeight.current
    val screenWidthDp = LocalConfiguration.current.screenWidthDp
    val fullscreenProgress: () -> Float = { sidebarFullscreenProgress?.invoke()?.coerceIn(0f, 1f) ?: 0f }
    // 面板里 LocalMelodiaWindowSizeClass 可能被内容区覆盖，这里直接按整屏宽度判断平板
    val layoutFlags = rememberFullPlayerLayoutFlags(
        isShortHeight = isShortHeight,
        screenWidthDp = screenWidthDp,
        isLandscape = isLandscape,
        hasFullPlugin = pluginFullLayout != null,
        hasWidePlugin = pluginWideLayout != null,
        sidebarFullscreenProgress = sidebarFullscreenProgress,
        fullscreenContentWidth = fullscreenContentWidth,
        isSidebarFullscreen = isSidebarFullscreen,
        fullscreenProgress = fullscreenProgress,
        motionEnabled = motion.enabled,
        isPanelAtStart = isPanelAtStart
    )
    val useShortLayout = layoutFlags.useShortLayout
    val canUseTabletLayout = layoutFlags.canUseTabletLayout
    val hasFullscreenHostSplit = layoutFlags.hasFullscreenHostSplit
    val canUseCrossfadeHost = layoutFlags.canUseCrossfadeHost
    val showColumnLayout = layoutFlags.showColumnLayout
    val showWideLayout = layoutFlags.showWideLayout
    val showTabletLayout = layoutFlags.showTabletLayout
    val composeColumnLayout = layoutFlags.composeColumnLayout
    val composeTabletLayout = layoutFlags.composeTabletLayout
    val needsPodcastContent = podcast.isPodcast && isPlayerVisible &&
        (showPodcastCards || useShortLayout || composeTabletLayout)
    LaunchedEffect(needsPodcastContent, podcast.radioId, currentSongId) {
        if (needsPodcastContent) viewModel.loadPodcastRadioContent(podcast.radioId, currentSongId)
    }
    val coverTransition = layoutFlags.coverTransition
    // 侧栏铺开途中两页同时在排版，竖屏平板页也是列表，不能共用一个滚动状态
    val tabletListState = if (hasFullscreenHostSplit && composeTabletLayout) rememberLazyListState() else listState
    val activeListState = if (showTabletLayout) tabletListState else listState
    val lyricsColumnState = remember { mutableStateOf<LazyListState?>(null) }
    val scrollMetrics = rememberFullPlayerScrollMetrics(activeListState)
    val lyricsSettled = songDetailState.areLyricsSettledFor(matchedQueueItem?.songId)
    // 只有卡片确实排在页面里才算展示，避免隐藏卡片或宽屏/平板整幅封面时在后台自动生成
    val hasLyricsCardSlot = when {
        useShortLayout -> FullPlayerCard.LYRICS in
            visibleInfoCards(songDetailState, commentsState, cardLayout, aiGuideAvailable).cards
        showTabletLayout -> false
        showColumnLayout -> pluginFullLayout?.contains(LayoutNodeType.LYRICS_CARD) == true || (
            showInfoCards && FullPlayerCard.LYRICS in
                visibleInfoCards(songDetailState, commentsState, cardLayout, aiGuideAvailable).cards
            )
        else -> pluginWideLayout?.contains(LayoutNodeType.LYRICS_CARD) == true
    }
    val isCardGuideActive = isPlayerOpen && isPlayerVisible && aiGuideAvailable && lyricsSettled && hasLyricsCardSlot &&
        (cardShowAiGuide || !hasDisplayableLyrics(songDetailState.lyrics))

    // 卡片可见性在播放页层级登记，避免 LazyColumn 滚出销毁 item 时误取消生成
    LaunchedEffect(aiGuideTrack, currentLanguage, lyricsSettled, isCardGuideActive) {
        aiGuideViewModel.syncTrack(
            track = aiGuideTrack,
            lang = currentLanguage,
            isLyricsLoading = !lyricsSettled,
            cardVisible = isCardGuideActive
        )
    }
    DisposableEffect(aiGuideViewModel) {
        onDispose {
            aiGuideViewModel.setSurfaceVisible(AiGuideSurface.CARD, false)
        }
    }
    val allowMvBackground = !isShortHeight && pluginFullLayout == null && !showWideLayout &&
        (sidebarFullscreenProgress == null || !isLandscape) && (showColumnLayout || showTabletLayout)
    var isMvReady by remember { mutableStateOf(false) }
    LaunchedEffect(allowMvBackground, mvBackgroundEnabled, mvUrl) {
        if (!allowMvBackground || !mvBackgroundEnabled || mvUrl.isNullOrBlank()) {
            isMvReady = false
        }
    }
    val hasMvBackground = allowMvBackground && mvBackgroundEnabled && isMvReady
    LaunchedEffect(hasMvBackground, motion.enabled) {
        val target = if (hasMvBackground) 1f else 0f
        val current = dynamicCoverProgress.value
        if (current == target) return@LaunchedEffect
        // 进入视频放慢，退出保持利落
        val fullDurationMs = if (target == 1f) 900f else 550f
        val durationMs = (fullDurationMs * kotlin.math.abs(target - current))
            .let { kotlin.math.round(it).toInt() }
            .coerceAtLeast(1)
        dynamicCoverProgress.animateTo(
            targetValue = target,
            animationSpec = motion.tween(durationMillis = durationMs, easing = FastOutSlowInEasing)
        )
    }
    val keepMvBackground by remember {
        derivedStateOf { dynamicCoverProgress.value > 0f }
    }
    val isStaticCoverInteractive by remember {
        derivedStateOf { dynamicCoverProgress.value < 0.05f }
    }
    // 铺开后小窗列表按全屏高度量过，照此重算会让收回的封面落位后再缩一下
    val pauseStaticLayoutMetrics = hasMvBackground || keepMvBackground || composeTabletLayout
    var mvVideoAspectRatio by remember { mutableFloatStateOf(16f / 9f) }
    var mvFitCenterYInViewport by remember { mutableFloatStateOf(-1f) }
    // 过渡期间竖排与平板两页同时排版，各记各的，按当前生效的那页取
    var tabletMvFitCenterY by remember { mutableFloatStateOf(-1f) }
    val fillGap = rememberFullPlayerFillGap(
        listState = listState,
        enabled = fillScreenEnabled,
        gapCount = FullPlayerFillGapCount,
        contentKeys = if (showMiniLyric) FullPlayerPlaybackItemKeys else FullPlayerPlaybackItemKeysWithoutMiniLyric,
        bottomReserve = fillTail,
        paused = pauseStaticLayoutMetrics
    )
    val coverFitInsetPx = rememberCoverFitInsetPx(
        listState = listState,
        // 动态封面激活与插件布局均无需缩小方形封面；过渡期间冻结内缩值避免首帧跳变
        enabled = pluginFullLayout?.hostContent != false && (fitCoverToViewport || fitCoverAboveNavigationBar),
        bottomReservePx = if (fitCoverAboveNavigationBar) with(density) { navigationBarBottomPadding.toPx() } else 0f,
        paused = pauseStaticLayoutMetrics,
        subtractFillGaps = fillScreenEnabled
    )
    val coverExtraInset = with(density) { coverFitInsetPx.toDp() }
    val realStatusBarTop = WindowInsets.statusBars.asPaddingValues().calculateTopPadding()
    val realNavBarBottom = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()

    // 手势状态同时被内联逻辑和嵌套滚动连接读写，持有 MutableState 本体便于透传
    val offsetYState = remember { mutableStateOf(0f) }
    var offsetY by offsetYState
    val isScrollGestureActiveState = remember { mutableStateOf(false) }
    var isScrollGestureActive by isScrollGestureActiveState
    val isGestureStartedAtTopState = remember { mutableStateOf(true) }
    var isGestureStartedAtTop by isGestureStartedAtTopState

    LaunchedEffect(isPlayerOpen) {
        if (isPlayerOpen) {
            offsetY = 0f
            isScrollGestureActive = false
            isGestureStartedAtTop = true
            isLyricsFullScreen = false
        }
    }

    var screenHeightPx by remember { mutableStateOf(0f) }
    val topCornerRadius by remember {
        derivedStateOf {
            if (offsetY > 0f) 24.dp else 0.dp
        }
    }
    var dragReleaseJob by remember { mutableStateOf<Job?>(null) }

    // 松手后决定关闭播放器还是回弹，从列表中途开始的手势要求更严
    fun handleDragRelease(velocity: Float = 0f) {
        dragReleaseJob?.cancel()
        dragReleaseJob = coroutineScope.launch {
            val shouldClose = if (isGestureStartedAtTop) {
                offsetY > screenHeightPx * 0.10f || velocity > 450f
            } else {
                offsetY > screenHeightPx * 0.20f
            }

            if (offsetY > 0f && shouldClose) {
                val finalOffset = offsetY
                offsetY = 0f
                onDragClose(finalOffset, velocity)
            } else {
                animate(
                    initialValue = offsetY,
                    targetValue = 0f,
                    initialVelocity = velocity,
                    animationSpec = motion.spring(
                        dampingRatio = Spring.DampingRatioNoBouncy,
                        stiffness = Spring.StiffnessMediumLow
                    )
                ) { value, _ ->
                    offsetY = value.coerceAtLeast(0f)
                }
            }
        }
    }

    val layoutParts = if (useShortLayout || canUseTabletLayout || pluginFullLayout != null || pluginWideLayout != null || pluginLyricsLayout != null) {
        FullPlayerLayoutParts(
            title = displayedTitle,
            artist = displayedArtist,
            displayTitle = resolvedTrackWork.primaryTitle,
            workName = resolvedTrackWork.workName,
            translatedName = resolvedTrackWork.translatedName,
            songState = effectiveSongDetailState,
            podcast = podcast,
            colors = colors,
            coverUrl = coverUrl,
            previousCoverUrl = previousCoverUrl,
            nextCoverUrl = nextCoverUrl,
            currentKey = currentTrack.mediaId,
            previousKey = previousQueueItem?.songId?.toString(),
            nextKey = nextQueueItem?.songId?.toString(),
            queueTarget = swipeQueueTarget,
            currentLyricIndex = currentLyricIndex,
            isPlaying = isPlaying,
            playWhenReady = playWhenReady,
            currentPositionProvider = currentPositionProvider,
            duration = duration,
            playMode = playMode,
            animateLyricsMesh = isPlaying && !isLyricsFullScreen,
            showLyricsCardTranslation = lyricsCardShowTranslation,
            connectedDevice = connectedDevice,
            remoteDeviceName = remoteDeviceName,
            qualityLabel = qualityLabel,
            onQualityClick = { overlays.showQualityDetailSheet = true },
            onToggleLike = onCollectButtonClick,
            onToggleSubscribe = viewModel::toggleSubscribe,
            onArtistClick = openSongArtist,
            onAlbumClick = openSongAlbum,
            onMiniLyricClick = if (showInfoCards) scrollToLyricsCard else ({ openFullScreenLyrics(false) }),
            onSeek = viewModel::seekToTime,
            onTogglePlay = onTogglePlay,
            onPlayNext = viewModel.playerManager::playNext,
            onPlayPrevious = viewModel.playerManager::playPrevious,
            onSwipeToPrevious = viewModel.playerManager::skipToPrevious,
            onCancelSkip = viewModel.playerManager::cancelPendingSkip,
            onToggleShuffle = viewModel.playerManager::toggleShuffle,
            onToggleRepeat = viewModel.playerManager::toggleRepeat,
            onOutputDeviceClick = { overlays.showOutputDeviceSheet = true },
            onQueueClick = { overlays.showQueueSheet = true },
            onShareClick = { shareCurrentSong() },
            onMoreClick = { overlays.showMoreOptionsSheet = true },
            onOpenFullScreenLyrics = { openFullScreenLyrics(false) },
            aiGuideAvailable = aiGuideAvailable,
            aiGuideViewModel = aiGuideViewModel,
            showAiGuideInCard = cardShowAiGuide,
            onToggleAiGuideInCard = { cardShowAiGuide = !cardShowAiGuide },
            onOpenFullScreenAiGuide = { openFullScreenLyrics(true) },
            onOpenAiGuideSettings = {
                isLyricsFullScreen = false
                onOpenAiGuideSettings()
            },
            onClose = onClose,
            onToggleSidebarFullscreen = onToggleSidebarFullscreen,
            isSidebarFullscreen = isSidebarFullscreen,
            playContext = playContext,
            podcastRadioName = podcast.radioName,
            onPlaylistClick = openPlaylistSource,
            activeLyricIndices = activeLyricIndices,
            lyricPositionProvider = lyricPositionProvider,
            lyricsHighlightColor = if (MelodiaColors.IsDark) colors.textHighlight else MelodiaColors.TextTertiary,
            lyricsCoverColors = lyricsCoverColors,
            sleepTimerActive = sleepTimerRemaining > 0L,
            onSleepTimerClick = { overlays.showTimerSheet = true },
            onCommentsClick = { overlays.showCommentsSheet = true },
            personalFmMode = personalFmMode,
            onPersonalFmModeClick = if (canSwitchFmMode) ({ overlays.showPersonalFmModeSheet = true }) else null,
            onTrashFm = viewModel::trashCurrentFmSong,
            onCoverLongClick = onCoverLongClick,
            playerButtonLayout = playerButtonLayout,
            isHeartModeAvailable = isHeartModeAvailable,
            onToggleIntelligence = viewModel.playerManager::toggleIntelligence,
            onDislikeNotSupported = onDislikeNotSupported,
            playbackSpeed = playbackSpeed,
            onSpeedClick = openSpeedPicker,
            secondaryMode = fullScreenLyricSecondaryMode,
            hasTranslation = hasTranslation,
            hasRoma = hasRoma,
            onToggleSecondaryMode = handleToggleSecondaryMode,
            onLyricsSettingsClick = { overlays.showLyricsSettingsSheet = true },
            onDisableRoaming = { viewModel.playerManager.disableRoaming() },
            onDisableIntelligence = { viewModel.playerManager.disableIntelligence() },
            onSeekBack = {
                viewModel.seekToTime(PodcastSeekPolicy.seekBackTarget(currentPositionProvider()))
            },
            onSeekForward = {
                val dur = if (duration > 0L) duration else (songDetail?.dt ?: 0L)
                viewModel.seekToTime(PodcastSeekPolicy.seekForwardTarget(currentPositionProvider(), dur))
            }
        )
    } else {
        null
    }

    val nestedScrollConnection = rememberFullPlayerNestedScrollConnection(
        listStateProvider = { lyricsColumnState.value.takeIf { showTabletLayout } ?: activeListState },
        offsetYState = offsetYState,
        isScrollGestureActiveState = isScrollGestureActiveState,
        isGestureStartedAtTopState = isGestureStartedAtTopState,
        onDragRelease = { handleDragRelease(velocity = it) }
    )

    Box(
        modifier = Modifier
            .fillMaxSize()
            .onSizeChanged { screenHeightPx = it.height.toFloat() }
            .nestedScroll(nestedScrollConnection)
            .graphicsLayer {
                translationY = offsetY
            }
            .clip(RoundedCornerShape(topStart = topCornerRadius, topEnd = topCornerRadius))
            .then(
                if (isCoverBackdrop(CoverGroup.PLAYER)) {
                    Modifier.playerBackdrop(MaterialTheme.colorScheme.background)
                } else {
                    Modifier.background(MaterialTheme.colorScheme.background)
                }
            )
    ) {
        val hasPluginBackdrop = pluginFullLayout != null &&
            (pluginFullLayout.canvasScript != null || pluginFullLayout.frame.backdrop != null)
        if (pluginFullLayout != null && hasPluginBackdrop) {
            FullPlayerPluginBackdrop(
                layout = pluginFullLayout,
                trackId = currentTrack.mediaId,
                durationMs = if (duration > 0L) duration else (songDetail?.dt ?: 0L),
                coverUrl = coverUrl,
                base = colors.base,
                colorPalette = colorPalette,
                isPlaying = isPlaying,
                isLyricsFullScreen = isLyricsFullScreen,
                positionProvider = lyricPositionProvider,
                modifier = Modifier.matchParentSize()
            )
        }
        if (!hasPluginBackdrop) {
            FullPlayerBackdropLayer(
                base = colors.base,
                outerIsDark = outerIsDark,
                canUseTabletLayout = canUseTabletLayout,
                sidebarFullscreenProgress = sidebarFullscreenProgress,
                hasFullscreenHostSplit = hasFullscreenHostSplit,
                fullscreenProgress = fullscreenProgress,
                showColumnLayout = showColumnLayout,
                scrollMetrics = scrollMetrics,
                dynamicCoverProgress = dynamicCoverProgress
            )
        }

        if (allowMvBackground && (mvBackgroundEnabled || keepMvBackground)) {
            FullPlayerMvBackdropLayer(
                mvUrl = mvUrl,
                mvCacheKey = mvCacheKey,
                currentTrackSongId = currentTrack.songId ?: 0L,
                isPlaying = isPlaying,
                isLyricsFullScreen = isLyricsFullScreen,
                isPlayerVisible = isPlayerVisible,
                isMvFitMode = isMvFitMode,
                mvVideoAspectRatio = mvVideoAspectRatio,
                mvFitCenterYInViewport = if (showTabletLayout) tabletMvFitCenterY else mvFitCenterYInViewport,
                duration = duration,
                currentPositionProvider = currentPositionProvider,
                dynamicCoverProgress = dynamicCoverProgress,
                translationYProvider = { if (showTabletLayout && isLandscape) 0f else scrollMetrics.backgroundTranslationY },
                onVideoReadyChanged = { isMvReady = it },
                onPlaybackFailed = viewModel::onMvPlaybackFailed,
                onVideoAspectRatioChanged = { mvVideoAspectRatio = it },
                modifier = Modifier.matchParentSize()
            )
        }

        // 手机横屏两栏播放页：左栏封面铺满并渐隐，右栏信息卡片列表
        if (useShortLayout && layoutParts != null) {
            FullPlayerShortHost(
                parts = layoutParts,
                viewModel = viewModel,
                commentsState = commentsState,
                cardLayout = cardLayout,
                cardEntries = cardEntries,
                allCardsHidden = allCardsHidden || !showInfoCards,
                isPlayerVisible = isPlayerVisible,
                isLyricsFullScreen = isLyricsFullScreen,
                dynamicCoverEnabled = dynamicCoverEnabled,
                dynamicCoverUrl = dynamicCoverUrl,
                dynamicCoverCacheKey = dynamicCoverCacheKey,
                onEditCardsClick = { overlays.showCardEditorSheet = true },
                onCardArtistClick = cardArtistClick,
                onCardAlbumClick = cardAlbumClick,
                onDragStart = { isGestureStartedAtTop = true },
                onDragDelta = { delta -> offsetY = (offsetY + delta).coerceAtLeast(0f) },
                onDragRelease = { velocity -> handleDragRelease(velocity = velocity) },
                hazeState = hazeState,
                lyricsCoverage = lyricsCoverage,
                lyricsBackDismissState = lyricsBackDismissState
            )
        }

        // 竖排列表：手机、侧栏。铺开时贴面板停靠侧固定不动、随进度淡出，让位给全屏排版
        if (composeColumnLayout) {
            val viewportCoordsState = remember { mutableStateOf<LayoutCoordinates?>(null) }
            TabletCrossfadeColumnSlot(
                coverTransition = coverTransition,
                hasFullscreenHostSplit = hasFullscreenHostSplit,
                showColumnLayout = showColumnLayout,
                canUseCrossfadeHost = canUseCrossfadeHost,
                fullscreenProgress = fullscreenProgress
            ) {
            val columnReflow = rememberFullscreenColumnReflow(
                canWiden = sidebarFullscreenProgress != null && !isLandscape && !hasFullscreenHostSplit && isSidebarFullscreen,
                contentMaxWidth = contentMaxWidth,
                fullscreenContentWidth = fullscreenContentWidth,
                fullscreenProgress = fullscreenProgress
            )
            BoxWithConstraints(
                modifier = Modifier
                    .fillMaxSize()
                    .graphicsLayer { alpha = columnReflow.alpha.value }
                    .onGloballyPositioned { viewportCoordsState.value = it }
            ) {
                // 列宽用左右内边距留出而不是收窄 LazyColumn 本身，否则两侧空白区不在可滚动范围内，
                // 手指落在那里既滚不动列表也触发不了下拉收起
                val columnMaxWidth = columnReflow.maxWidth
                val sideSpace = if (columnMaxWidth.isSpecified) {
                    (maxWidth - columnMaxWidth).coerceAtLeast(0.dp)
                } else {
                    0.dp
                }
                // 铺开过程中竖排列表贴住面板停靠的一侧，不随卡片变宽而平移
                val startInset = when {
                    !canUseCrossfadeHost -> sideSpace / 2
                    isPanelAtStart -> 0.dp
                    else -> sideSpace
                }
                val endInset = when {
                    !canUseCrossfadeHost -> sideSpace / 2
                    isPanelAtStart -> sideSpace
                    else -> 0.dp
                }
                var sourceBarHeightPx by remember { mutableIntStateOf(0) }
                var songInfoHeightPx by remember { mutableIntStateOf(0) }
                var miniLyricHeightPx by remember { mutableIntStateOf(0) }
                var progressHeightPx by remember { mutableIntStateOf(0) }
                var controlsHeightPx by remember { mutableIntStateOf(0) }
                var actionsHeightPx by remember { mutableIntStateOf(0) }

                val viewportHeightPx = constraints.maxHeight
                val statusBarTopPx = with(density) { melodiaStatusBarTopPadding().roundToPx() }
                val coverColumnVerticalPaddingPx = with(density) { (MelodiaSpacing.md + MelodiaSpacing.sm).roundToPx() }
                val itemGapTotalPx = if (animatedItemGap > 0.dp) {
                    with(density) { animatedItemGap.roundToPx() } * FullPlayerFillGapCount
                } else {
                    0
                }
                val bottomReservePx = with(density) { fillTail.roundToPx() }
                val sourceBarTopMarginPx = with(density) { MelodiaSpacing.md.roundToPx() }
                val playbackAreaHeightPx = songInfoHeightPx + miniLyricHeightPx + progressHeightPx + controlsHeightPx + actionsHeightPx + itemGapTotalPx
                val fitRegionTopY = statusBarTopPx + sourceBarTopMarginPx + sourceBarHeightPx
                val fitRegionBottomY = viewportHeightPx - bottomReservePx - playbackAreaHeightPx
                val computedFitCenterY = if (viewportHeightPx > 0 && sourceBarHeightPx > 0 && playbackAreaHeightPx > 0 && fitRegionBottomY > fitRegionTopY) {
                    (fitRegionTopY + fitRegionBottomY) / 2f
                } else {
                    -1f
                }
                SideEffect {
                    mvFitCenterYInViewport = computedFitCenterY
                }
                val dynamicCoverSlotHeightPxProvider: () -> Int = {
                    if (viewportHeightPx > 0 && sourceBarHeightPx > 0 && playbackAreaHeightPx > 0) {
                        (viewportHeightPx - statusBarTopPx - coverColumnVerticalPaddingPx - sourceBarHeightPx - playbackAreaHeightPx - bottomReservePx)
                            .coerceAtLeast(0)
                    } else {
                        -1
                    }
                }
                val mvTargetBoundsProvider: () -> MvTargetBounds? = {
                    if (isMvFitMode) {
                        val vpCoords = viewportCoordsState.value
                        val vpWidth = vpCoords?.size?.width?.toFloat() ?: 0f
                        val vpHeight = vpCoords?.size?.height?.toFloat() ?: 0f
                        val ratio = mvVideoAspectRatio.takeIf { it > 0f } ?: (16f / 9f)
                        if (vpWidth > 0f && vpHeight > 0f) {
                            val targetH = (vpWidth / ratio).coerceIn(1f, vpHeight)
                            val centerY = if (mvFitCenterYInViewport > 0f) mvFitCenterYInViewport else vpHeight / 2f
                            MvTargetBounds(widthPx = vpWidth, heightPx = targetH, centerYPx = centerY)
                        } else {
                            null
                        }
                    } else {
                        null
                    }
                }
                LazyColumn(
                    state = listState,
                    modifier = Modifier
                        .fillMaxSize()
                        .then(if (pluginFullLayout?.hasCustomBackdrop != true) Modifier.haze(hazeState) else Modifier)
                        // 全屏歌词完整盖住且未处于返回跟手时整页不可见，跳过绘制；开始跟手缩小时立即恢复绘制以透出底层播放页
                        .drawWithContent {
                            if (!lyricsCoverage.isCovering || lyricsBackDismissState.fraction > 0f) drawContent()
                        },
                    contentPadding = PaddingValues(
                        start = startInset,
                        end = endInset,
                        top = melodiaStatusBarTopPadding(),
                        bottom = (if (allCardsHidden || !showInfoCards) MelodiaSpacing.md else 80.dp) + melodiaNavigationBarBottomPadding()
                    )
                ) {
                    if (pluginFullLayout != null && !pluginFullLayout.hostContent && layoutParts != null) {
                        fullPlayerPluginSection(pluginFullLayout, layoutParts, isLandscape) { barModifier ->
                            FullPlayerSourceBar(
                                playContext = playContext,
                                podcastRadioName = podcast.radioName,
                                onClose = onClose,
                                onMoreClick = { overlays.showMoreOptionsSheet = true },
                                onToggleSidebarFullscreen = onToggleSidebarFullscreen,
                                isSidebarFullscreen = isSidebarFullscreen,
                                onPlaylistClick = openPlaylistSource,
                                modifier = barModifier.padding(horizontal = MelodiaSpacing.lg)
                            )
                        }
                    } else fullPlayerPlaybackSection(
                        songState = effectiveSongDetailState,
                        colors = colors,
                        coverUrl = coverUrl,
                        previousCoverUrl = previousCoverUrl,
                        nextCoverUrl = nextCoverUrl,
                        onSwipeToPrevious = viewModel.playerManager::skipToPrevious,
                        onCancelSwipe = viewModel.playerManager::cancelPendingSkip,
                        currentKey = currentTrack.mediaId,
                        previousKey = previousQueueItem?.songId?.toString(),
                        nextKey = nextQueueItem?.songId?.toString(),
                        queueTarget = swipeQueueTarget,
                        coverExtraInset = coverExtraInset,
                        onToggleSidebarFullscreen = onToggleSidebarFullscreen,
                        isSidebarFullscreen = isSidebarFullscreen,
                        title = displayedTitle,
                        artist = displayedArtist,
                        displayTitle = resolvedTrackWork.primaryTitle,
                        workName = resolvedTrackWork.workName,
                        translatedName = resolvedTrackWork.translatedName,
                        playContext = playContext,
                        podcast = podcast,
                        onToggleSubscribe = viewModel::toggleSubscribe,
                        playbackSpeed = playbackSpeed,
                        onSpeedClick = openSpeedPicker,
                        currentLyricIndex = currentLyricIndex,
                        isPlaying = isPlaying,
                        playWhenReady = playWhenReady,
                        currentPositionProvider = currentPositionProvider,
                        duration = duration,
                        playMode = playMode,
                        onClose = onClose,
                        onMoreClick = { overlays.showMoreOptionsSheet = true },
                        onToggleLike = onCollectButtonClick,
                        onArtistClick = openSongArtist,
                        onAlbumClick = openSongAlbum,
                        onPlaylistClick = openPlaylistSource,
                        onMiniLyricClick = scrollToLyricsCard,
                        onSeek = viewModel::seekToTime,
                        onTogglePlay = onTogglePlay,
                        onPlayNext = viewModel.playerManager::playNext,
                        onPlayPrevious = viewModel.playerManager::playPrevious,
                        onToggleShuffle = viewModel.playerManager::toggleShuffle,
                        onToggleRepeat = viewModel.playerManager::toggleRepeat,
                        onDisableRoaming = { viewModel.playerManager.disableRoaming() },
                        onDisableIntelligence = { viewModel.playerManager.disableIntelligence() },
                        personalFmMode = personalFmMode,
                        onPersonalFmModeClick = if (canSwitchFmMode) ({ overlays.showPersonalFmModeSheet = true }) else null,
                        onTrashFm = viewModel::trashCurrentFmSong,
                        onOutputDeviceClick = { overlays.showOutputDeviceSheet = true },
                        onQueueClick = { overlays.showQueueSheet = true },
                        onShareClick = { shareCurrentSong() },
                        connectedDevice = connectedDevice,
                        remoteDeviceName = remoteDeviceName,
                        qualityLabel = qualityLabel,
                        onQualityClick = { overlays.showQualityDetailSheet = true },
                        showMiniLyric = showMiniLyric,
                        itemGap = animatedItemGap,
                        fillGap = if (fillScreenEnabled) fillGap else null,
                        fillTail = fillTail,
                        keepFillTail = fillWithCards,
                        onCoverLongClick = onCoverLongClick,
                        playerButtonLayout = playerButtonLayout,
                        isHeartModeAvailable = isHeartModeAvailable,
                        onToggleIntelligence = viewModel.playerManager::toggleIntelligence,
                        sleepTimerActive = sleepTimerRemaining > 0L,
                        onSleepTimerClick = { overlays.showTimerSheet = true },
                        onCommentsClick = { overlays.showCommentsSheet = true },
                        onLyricsClick = { openFullScreenLyrics(false) },
                        onDislikeNotSupported = onDislikeNotSupported,
                        dynamicCoverProgressProvider = { dynamicCoverProgress.value },
                        dynamicCoverSlotHeightPxProvider = dynamicCoverSlotHeightPxProvider,
                        viewportCoordinatesProvider = { viewportCoordsState.value },
                        mvTargetBoundsProvider = mvTargetBoundsProvider,
                        staticCoverInteractive = isStaticCoverInteractive,
                        dynamicCoverEnabled = dynamicCoverEnabled && !hasMvBackground && !keepMvBackground,
                        dynamicCoverUrl = dynamicCoverUrl,
                        dynamicCoverCacheKey = dynamicCoverCacheKey,
                        isDynamicCoverPlaying = isPlaying && !isLyricsFullScreen && isPlayerVisible && !hasMvBackground && !keepMvBackground,
                        onDynamicCoverPlaybackFailed = viewModel::onDynamicCoverPlaybackFailed,
                        onSourceBarHeightChanged = { sourceBarHeightPx = it },
                        onSongInfoHeightChanged = { songInfoHeightPx = it },
                        onMiniLyricHeightChanged = { miniLyricHeightPx = it },
                        onProgressHeightChanged = { progressHeightPx = it },
                        onControlsHeightChanged = { controlsHeightPx = it },
                        onActionsHeightChanged = { actionsHeightPx = it }
                    )

                    if (showPodcastCards) {
                        fullPlayerPodcastCards(
                            content = podcastContent,
                            currentSongId = currentSongId,
                            progressMap = podcastProgress,
                            cardColor = null,
                            onSeeAll = openPlaylistSource,
                            onProgramClick = viewModel::playPodcastProgram
                        )
                    } else if (showInfoCards) fullPlayerInfoSection(
                        songState = songDetailState,
                        colors = colors,
                        commentsState = commentsState,
                        currentLyricIndex = currentLyricIndex,
                        // 全屏歌词盖住播放页时歌词卡不可见，光斑无需游走
                        animateLyricsMesh = isPlaying && !isLyricsFullScreen,
                        showLyricsCardTranslation = lyricsCardShowTranslation,
                        // 插件布局已放了歌词卡时，下方列表不再重复
                        cardLayout = if (pluginFullLayout?.contains(LayoutNodeType.LYRICS_CARD) == true) {
                            cardLayout.filter { it.card != FullPlayerCard.LYRICS }
                        } else {
                            cardLayout
                        },
                        cardEntries = cardEntries,
                        onOpenFullScreenLyrics = { openFullScreenLyrics(false) },
                        aiGuideAvailable = aiGuideAvailable,
                        aiGuideViewModel = aiGuideViewModel,
                        showAiGuideInCard = cardShowAiGuide,
                        onToggleAiGuideInCard = { cardShowAiGuide = !cardShowAiGuide },
                        onOpenFullScreenAiGuide = { openFullScreenLyrics(true) },
                        onOpenAiGuideSettings = {
                            isLyricsFullScreen = false
                            onOpenAiGuideSettings()
                        },
                        onCommentsClick = { overlays.showCommentsSheet = true },
                        onRetryComments = viewModel::retryComments,
                        onFollowArtistClick = { artistId -> viewModel.toggleArtistFollow(artistId) },
                        onArtistClick = cardArtistClick,
                        onEditCardsClick = { overlays.showCardEditorSheet = true },
                        onAlbumClick = cardAlbumClick,
                        onSelectArtist = { index -> viewModel.selectArtist(index) }
                    )
                }

                FullPlayerColumnTopBar(
                    onClose = onClose,
                    title = title,
                    artist = artist,
                    showTitle = scrollMetrics.showTitleInBar && showInfoCards,
                    isPlaying = isPlaying,
                    onTogglePlay = onTogglePlay,
                    isLiked = if (podcast.isPodcast) podcast.subscribed else effectiveSongDetailState.isLiked,
                    isPodcast = podcast.isPodcast,
                    onToggleLike = if (podcast.isPodcast) viewModel::toggleSubscribe else onCollectButtonClick,
                    backgroundColor = themedCoverBase(colors.base),
                    currentPositionProvider = currentPositionProvider,
                    duration = duration,
                    onArtistClick = openSongArtist,
                    onDragStart = { isGestureStartedAtTop = true },
                    onDragDelta = { delta -> offsetY = (offsetY + delta).coerceAtLeast(0f) },
                    onDragRelease = { velocity -> handleDragRelease(velocity = velocity) }
                )
            }
            }
        }

        // 平板整幅封面布局（横竖屏）；面板宿主铺开时贴停靠侧按全屏宽排一次并淡入
        if (composeTabletLayout && layoutParts != null) {
            FullPlayerTabletHost(
                isLandscape = isLandscape,
                parts = layoutParts,
                viewModel = viewModel,
                songDetailState = songDetailState,
                commentsState = commentsState,
                cardLayout = cardLayout,
                cardEntries = cardEntries,
                listState = tabletListState,
                scrollMetrics = scrollMetrics,
                statusBarTop = realStatusBarTop,
                navBarBottom = realNavBarBottom,
                allCardsHidden = allCardsHidden,
                showInfoCards = showInfoCards,
                allowDragToClose = sidebarFullscreenProgress == null || !isLandscape,
                hasFullscreenHostSplit = hasFullscreenHostSplit,
                isPanelAtStart = isPanelAtStart,
                fullscreenContentWidth = fullscreenContentWidth,
                fullscreenProgress = fullscreenProgress,
                coverTransition = coverTransition,
                isSemanticActive = showTabletLayout,
                isPlayerVisible = isPlayerVisible,
                isLyricsFullScreen = isLyricsFullScreen,
                dynamicCoverEnabled = dynamicCoverEnabled && !hasMvBackground && !keepMvBackground,
                dynamicCoverUrl = dynamicCoverUrl,
                dynamicCoverCacheKey = dynamicCoverCacheKey,
                mvBackgroundAlphaProvider = { dynamicCoverProgress.value },
                isStaticCoverInteractive = isStaticCoverInteractive,
                onMvFitCenterYChange = { tabletMvFitCenterY = it },
                aiGuideTrack = aiGuideTrack,
                outerIsDark = outerIsDark,
                onLyricsVisibleChange = onLyricsAreaVisibleChange,
                lyricsColumnState = lyricsColumnState,
                onEditCardsClick = { overlays.showCardEditorSheet = true },
                onCardArtistClick = cardArtistClick,
                onCardAlbumClick = cardAlbumClick,
                onDragStart = { isGestureStartedAtTop = true },
                onDragDelta = { delta -> offsetY = (offsetY + delta).coerceAtLeast(0f) },
                onDragRelease = { velocity -> handleDragRelease(velocity = velocity) },
                hazeState = hazeState,
                lyricsCoverage = lyricsCoverage,
                lyricsBackDismissState = lyricsBackDismissState,
                modifier = if (hasFullscreenHostSplit) {
                    Modifier.align(if (isPanelAtStart) Alignment.TopStart else Alignment.TopEnd)
                } else {
                    Modifier.fillMaxSize()
                }
            )
        }

        // 宽屏两栏（仅插件宽屏使用）：按全屏最终宽度排一次、贴面板停靠侧放置并淡入
        if (showWideLayout && layoutParts != null) {
            FullPlayerWideHost(
                parts = layoutParts,
                viewModel = viewModel,
                songDetailState = songDetailState,
                commentsState = commentsState,
                cardLayout = cardLayout,
                cardEntries = cardEntries,
                pluginWideLayout = pluginWideLayout,
                statusBarTop = realStatusBarTop,
                navBarBottom = realNavBarBottom,
                isLandscape = isLandscape,
                isPanelAtStart = isPanelAtStart,
                fullscreenContentWidth = fullscreenContentWidth,
                fullscreenProgress = fullscreenProgress,
                aiGuideTrack = aiGuideTrack,
                isAiGuideConfigured = aiGuideConfig.isConfigured,
                onLyricsVisibleChange = onLyricsAreaVisibleChange,
                onEditCardsClick = { overlays.showCardEditorSheet = true },
                onCardArtistClick = cardArtistClick,
                onCardAlbumClick = cardAlbumClick,
                modifier = Modifier.align(if (isPanelAtStart) Alignment.TopStart else Alignment.TopEnd)
            )
        }

        val shareSongId = currentTrack.mediaId.toLongOrNull()
            ?.takeIf { it > 0 && !songDetailState.isLocalOnly && !podcast.isPodcast }

        FullPlayerLyricsOverlay(
            visible = isLyricsFullScreen,
            coverage = lyricsCoverage,
            songState = effectiveSongDetailState,
            colors = if (pluginLyricsLayout?.frame?.canvasColors?.isNotEmpty() == true) colorPalette else colors,
            currentLyricIndex = currentLyricIndex,
            activeLyricIndices = activeLyricIndices,
            title = title,
            artist = artist,
            coverUrl = coverUrl,
            songLink = songLink,
            songId = shareSongId,
            hazeState = hazeState,
            isPlaying = isPlaying,
            currentPositionProvider = currentPositionProvider,
            lyricPositionProvider = lyricPositionProvider,
            duration = duration,
            playMode = playMode,
            onSeek = { timeMs ->
                viewModel.seekToTime(timeMs)
            },
            onClose = {
                isLyricsFullScreen = false
            },
            onControlsVisibilityChange = onLyricsControlsVisibilityChange,
            onTogglePlay = onTogglePlay,
            onPlayNext = viewModel.playerManager::playNext,
            onPlayPrevious = viewModel.playerManager::playPrevious,
            onToggleShuffle = viewModel.playerManager::toggleShuffle,
            onToggleRepeat = viewModel.playerManager::toggleRepeat,
            onMoreClick = { overlays.showMoreOptionsSheet = true },
            isPersonalFm = isPersonalFm,
            isPodcast = podcast.isPodcast,
            onTrashFm = viewModel::trashCurrentFmSong,
            onToggleLike = onCollectButtonClick,
            isHeartModeActive = playContext == PlaybackController.CONTEXT_INTELLIGENCE,
            isHeartModeAvailable = isHeartModeAvailable,
            onToggleIntelligence = viewModel.playerManager::toggleIntelligence,
            sleepTimerActive = sleepTimerRemaining > 0L,
            onSleepTimerClick = { overlays.showTimerSheet = true },
            onDislikeNotSupported = onDislikeNotSupported,
            onNavigateToPrivateChat = { uid ->
                isLyricsFullScreen = false
                onNavigateToPrivateChat(uid)
            },
            pluginContent = if (pluginLyricsLayout != null && !pluginLyricsLayout.hostContent && layoutParts != null) {
                { slots -> LyricsPagePluginContent(pluginLyricsLayout, layoutParts, isLandscape, slots) }
            } else {
                null
            },
            trackId = currentTrack.mediaId,
            aiGuideTrack = aiGuideTrack,
            isAiGuideConfigured = aiGuideConfig.isConfigured,
            initialShowAiGuide = openLyricsInAiGuide,
            aiGuideViewModel = aiGuideViewModel,
            onOpenAiGuideSettings = {
                isLyricsFullScreen = false
                onOpenAiGuideSettings()
            },
            modifier = Modifier.backDismissPreview(lyricsBackDismissState, TransformOrigin(0.5f, 1f))
        )

        if (overlays.showShareCard) {
            LyricShareSheet(
                lyrics = songDetailState.lyrics,
                currentIndex = currentLyricIndex,
                title = title,
                artist = artist,
                coverUrl = coverUrl,
                durationMs = duration,
                songLink = songLink,
                songId = shareSongId,
                initialKind = ShareCardKind.SONG,
                onDismiss = { overlays.showShareCard = false },
                onNavigateToPrivateChat = onNavigateToPrivateChat
            )
        }

        if (artistPickerEntries.isNotEmpty()) {
            ArtistPickerSheet(
                artists = artistPickerEntries,
                onArtistClick = onArtistClick,
                onDismiss = { artistPickerEntries = emptyList() },
                onArtistEntityClick = onKugouArtistClick,
                resolveAvatars = viewModel::resolveArtistAvatars
            )
        }

        FullPlayerSheetsHost(
            overlays = overlays,
            viewModel = viewModel,
            playerManager = playerManager,
            settingsPreferences = settingsPreferences,
            currentTrack = currentTrack,
            songState = effectiveSongDetailState,
            podcast = podcast,
            queue = queue,
            currentQueueIndex = currentQueueIndex,
            playMode = playMode,
            playContext = playContext,
            playSource = playSource,
            onSourceClick = openPlaylistSource,
            isPlaying = isPlaying,
            title = title,
            artist = artist,
            coverUrl = coverUrl,
            duration = duration,
            sleepTimerRemaining = sleepTimerRemaining,
            showMiniLyric = showMiniLyric,
            showFillScreenToggle = canFillWithCards && !useShortLayout && !canUseTabletLayout,
            fillPlayerFirstScreen = fillPlayerFirstScreen,
            showLyricsCardTranslation = lyricsCardShowTranslation,
            mvBackgroundEnabled = mvBackgroundEnabled,
            isCloudSong = matchedQueueItem?.cloudFileId != null,
            playbackSpeed = playbackSpeed,
            onSpeedClick = openSpeedPicker,
            personalFmMode = personalFmMode,
            personalFmModes = personalFmModes,
            qualityDisplay = qualityDisplay,
            collectSongId = collectSongId,
            onCollectSongIdChange = { collectSongId = it },
            onAlbumClick = openSongAlbum,
            onArtistClick = openSongArtist,
            onShareClick = { shareCurrentSong() }
        )

        // 音效调节：从「更多」菜单进来，不离开播放页就能调（本地定制）
        if (overlays.showAudioEffectSheet) {
            AudioEffectSheet(
                settingsPreferences = settingsPreferences,
                onDismiss = { overlays.showAudioEffectSheet = false }
            )
        }

        FullPlayerCommentOverlays(
            showCommentsSheet = overlays.showCommentsSheet,
            showCommentFloor = overlays.showCommentFloor,
            commentsState = commentsState,
            floorState = floorState,
            neteaseUserId = userProfile?.uid,
            platformAccounts = platformAccounts,
            composerState = composerState,
            commentTargetVersion = commentTargetVersion,
            commentsBackDismissState = commentsBackDismissState,
            commentFloorBackDismissState = commentFloorBackDismissState,
            viewModel = viewModel,
            onNavigateToProfile = onNavigateToProfile,
            onCloseComments = { overlays.showCommentsSheet = false },
            onOpenFloor = { comment ->
                overlays.showCommentFloor = true
                viewModel.openCommentFloor(comment)
            },
            onCloseFloor = { overlays.showCommentFloor = false }
        )

        if (overlays.showDownloadQualitySheet) {
            FullPlayerDownloadQualityHost(
                currentTrackMediaId = currentTrack.mediaId,
                songDetail = songDetail,
                podcast = podcast,
                title = title,
                artist = artist,
                coverUrl = coverUrl,
                viewModel = viewModel,
                onDismiss = { overlays.showDownloadQualitySheet = false }
            )
        }

        if (overlays.showCardEditorSheet) {
            FullPlayerCardEditorSheet(
                layout = cardEntries,
                onLayoutChange = { entries -> coroutineScope.launch { pluginCards?.source?.save(entries) } },
                onDismiss = { overlays.showCardEditorSheet = false }
            )
        }

        if (overlays.showLyricsSettingsSheet) {
            FullPlayerLyricsSettingsSheetHost(
                settingsPreferences = settingsPreferences,
                secondaryMode = fullScreenLyricSecondaryMode,
                hasTranslation = hasTranslation,
                hasRoma = hasRoma,
                keepScreenOn = fullScreenLyricKeepScreenOn,
                onDismiss = { overlays.showLyricsSettingsSheet = false }
            )
        }
    }
}

@Composable
private fun FullPlayerLyricsSettingsSheetHost(
    settingsPreferences: SettingsPreferences,
    secondaryMode: String,
    hasTranslation: Boolean,
    hasRoma: Boolean,
    keepScreenOn: Boolean,
    onDismiss: () -> Unit
) {
    val coroutineScope = rememberCoroutineScope()
    val fontSize by settingsPreferences.fullScreenLyricTextSize.collectAsStateWithLifecycle(initialValue = 22)
    val lineSpacing by settingsPreferences.fullScreenLyricLineSpacing.collectAsStateWithLifecycle(initialValue = 24)
    val secondarySpacing by settingsPreferences.fullScreenLyricSecondarySpacing.collectAsStateWithLifecycle(initialValue = 6)
    val alignment by settingsPreferences.fullScreenLyricAlignment.collectAsStateWithLifecycle(initialValue = "left")
    val playNearTop by settingsPreferences.fullScreenLyricPlayNearTop.collectAsStateWithLifecycle(initialValue = false)
    val advancedKaraokeEffect by settingsPreferences.fullScreenKaraokeAdvancedEffect.collectAsStateWithLifecycle(initialValue = true)
    val springScroll by settingsPreferences.fullScreenLyricSpringScroll.collectAsStateWithLifecycle(initialValue = false)
    val neteaseLyricsEnabled by settingsPreferences.neteaseLyricsEnabled.collectAsStateWithLifecycle(initialValue = true)
    val qqLyricsEnabled by settingsPreferences.qqLyricsEnabled.collectAsStateWithLifecycle(initialValue = true)
    val amllLyricsEnabled by settingsPreferences.amllLyricsEnabled.collectAsStateWithLifecycle(initialValue = true)

    FullScreenLyricsSettingsSheet(
        fontSize = fontSize,
        onFontSizeChange = { size -> coroutineScope.launch { settingsPreferences.saveFullScreenLyricTextSize(size) } },
        lineSpacing = lineSpacing,
        onLineSpacingChange = { spacing -> coroutineScope.launch { settingsPreferences.saveFullScreenLyricLineSpacing(spacing) } },
        secondarySpacing = secondarySpacing,
        onSecondarySpacingChange = { spacing -> coroutineScope.launch { settingsPreferences.saveFullScreenLyricSecondarySpacing(spacing) } },
        alignment = alignment,
        onAlignmentChange = { align -> coroutineScope.launch { settingsPreferences.saveFullScreenLyricAlignment(align) } },
        playNearTop = playNearTop,
        onPlayNearTopChange = { enabled -> coroutineScope.launch { settingsPreferences.saveFullScreenLyricPlayNearTop(enabled) } },
        secondaryMode = secondaryMode,
        onSecondaryModeChange = { mode -> coroutineScope.launch { settingsPreferences.saveFullScreenLyricSecondaryMode(mode) } },
        hasTranslation = hasTranslation,
        hasRoma = hasRoma,
        advancedKaraokeEffect = advancedKaraokeEffect,
        onAdvancedKaraokeEffectChange = { enabled -> coroutineScope.launch { settingsPreferences.saveFullScreenKaraokeAdvancedEffect(enabled) } },
        springScroll = springScroll,
        onSpringScrollChange = { enabled -> coroutineScope.launch { settingsPreferences.saveFullScreenLyricSpringScroll(enabled) } },
        neteaseLyricsEnabled = neteaseLyricsEnabled,
        onNeteaseLyricsEnabledChange = { enabled -> coroutineScope.launch { settingsPreferences.saveNeteaseLyricsEnabled(enabled) } },
        qqLyricsEnabled = qqLyricsEnabled,
        onQqLyricsEnabledChange = { enabled -> coroutineScope.launch { settingsPreferences.saveQqLyricsEnabled(enabled) } },
        amllLyricsEnabled = amllLyricsEnabled,
        onAmllLyricsEnabledChange = { enabled -> coroutineScope.launch { settingsPreferences.saveAmllLyricsEnabled(enabled) } },
        keepScreenOn = keepScreenOn,
        onKeepScreenOnChange = { enabled -> coroutineScope.launch { settingsPreferences.saveFullScreenLyricKeepScreenOn(enabled) } },
        onDismiss = onDismiss
    )
}

internal fun shouldKeepScreenOn(
    keepScreenOnEnabled: Boolean,
    isPlayerVisible: Boolean,
    isLyricsScreenVisible: Boolean,
    isPlaying: Boolean
): Boolean = keepScreenOnEnabled && isPlayerVisible && isLyricsScreenVisible && isPlaying

// 当前歌曲的实际音质展示快照；按 mediaId 绑定，切歌瞬间旧歌的音质不会串到新歌上
@Composable
fun rememberPlaybackQualityDisplay(
    viewModel: PlayerViewModel,
    mediaId: String,
    isPodcast: Boolean
): PlaybackQualityDisplay? {
    // 订阅语言变化，确保切换语言时来源与音质文案实时刷新
    S.player.audio
    S.settingsDetail.qualitySources
    val showPlaybackQuality by viewModel.showPlaybackQuality.collectAsStateWithLifecycle()
    val playbackQuality by viewModel.playerManager.playbackQuality.collectAsStateWithLifecycle()
    if (!showPlaybackQuality || isPodcast) return null
    val quality = playbackQuality?.takeIf { it.mediaId == mediaId } ?: return null
    val label = playbackQualityLabel(quality) ?: return null
    return PlaybackQualityDisplay(quality = quality, label = label)
}

// 全屏播放页底部信息：按「显示播放来源」「显示实际音质」两个开关拼接来源与音质，均按 mediaId 绑定
@Composable
fun rememberPlaybackInfoDisplay(
    viewModel: PlayerViewModel,
    mediaId: String,
    isPodcast: Boolean
): PlaybackQualityDisplay? {
    // 订阅语言变化，确保切换语言时来源与音质文案实时刷新
    S.player.audio
    S.settingsDetail.qualitySources
    val showPlaybackQuality by viewModel.showPlaybackQuality.collectAsStateWithLifecycle()
    val showPlaybackSource by viewModel.showPlaybackSource.collectAsStateWithLifecycle()
    val playbackQuality by viewModel.playerManager.playbackQuality.collectAsStateWithLifecycle()
    val playbackSource by viewModel.playerManager.playbackSource.collectAsStateWithLifecycle()
    if (isPodcast) return null
    val quality = playbackQuality?.takeIf { it.mediaId == mediaId }
    val source = playbackSource?.takeIf { it.mediaId == mediaId }
    val label = composePlaybackInfoLabel(
        sourceLabel = source?.let(::playbackSourceLabel),
        qualityLabel = quality?.let(::playbackQualityLabel),
        showSource = showPlaybackSource,
        showQuality = showPlaybackQuality
    ) ?: return null
    return PlaybackQualityDisplay(quality = quality, label = label, source = source)
}

// 当前歌曲的实际音质短标签；供迷你条等仅需文案的入口复用
@Composable
fun rememberPlaybackQualityLabel(viewModel: PlayerViewModel, mediaId: String, isPodcast: Boolean): String? =
    rememberPlaybackQualityDisplay(viewModel, mediaId, isPodcast)?.label

@Composable
private fun FullPlayerShortHost(
    parts: FullPlayerLayoutParts,
    viewModel: PlayerViewModel,
    commentsState: CommentsState,
    cardLayout: List<FullPlayerCardSetting>,
    cardEntries: List<PlayerCardEntry>,
    allCardsHidden: Boolean,
    isPlayerVisible: Boolean,
    isLyricsFullScreen: Boolean,
    dynamicCoverEnabled: Boolean,
    dynamicCoverUrl: String?,
    dynamicCoverCacheKey: String?,
    onEditCardsClick: () -> Unit,
    onCardArtistClick: (Long) -> Unit,
    onCardAlbumClick: (Long) -> Unit,
    onDragStart: () -> Unit,
    onDragDelta: (Float) -> Unit,
    onDragRelease: (Float) -> Unit,
    hazeState: HazeState,
    lyricsCoverage: LyricsOverlayCoverage,
    lyricsBackDismissState: BackDismissState
) {
    val isPodcast = parts.podcast.isPodcast
    val podcastContent by viewModel.podcastRadioContent.collectAsStateWithLifecycle()
    val podcastProgress by viewModel.podcastProgress.collectAsStateWithLifecycle()
    val currentSongId = parts.currentKey.toString().toLongOrNull() ?: 0L
    // 节目还没取到时沿用上一首排版，避免先闪一下居中
    val isCentered = rememberSettled(
        value = if (isPodcast) !podcastContent.hasCards(currentSongId) else allCardsHidden,
        isSettled = !isPodcast || podcastContent.hasCards(currentSongId) ||
            parts.podcast.radioId <= 0L || podcastContent.isSettled,
        initial = false
    )
    FullPlayerShortLayout(
        parts = parts,
        duration = if (parts.duration > 0L) parts.duration else (parts.songState.songDetail?.dt ?: 0L),
        allCardsHidden = isCentered,
        onDisableRoaming = { viewModel.playerManager.disableRoaming() },
        onDisableIntelligence = { viewModel.playerManager.disableIntelligence() },
        dynamicCoverEnabled = dynamicCoverEnabled,
        dynamicCoverUrl = dynamicCoverUrl,
        dynamicCoverCacheKey = dynamicCoverCacheKey,
        isDynamicCoverPlaying = parts.isPlaying && !isLyricsFullScreen && isPlayerVisible,
        onDynamicCoverPlaybackFailed = viewModel::onDynamicCoverPlaybackFailed,
        onDragStart = onDragStart,
        onDragDelta = onDragDelta,
        onDragRelease = onDragRelease,
        infoCards = {
            if (isPodcast) {
                fullPlayerPodcastCards(
                    content = podcastContent,
                    currentSongId = currentSongId,
                    progressMap = podcastProgress,
                    cardColor = null,
                    onSeeAll = parts.onPlaylistClick,
                    onProgramClick = viewModel::playPodcastProgram
                )
            } else fullPlayerInfoSection(
                songState = parts.songState,
                colors = parts.colors,
                commentsState = commentsState,
                currentLyricIndex = parts.currentLyricIndex,
                animateLyricsMesh = parts.animateLyricsMesh,
                showLyricsCardTranslation = parts.showLyricsCardTranslation,
                cardLayout = cardLayout,
                cardEntries = cardEntries,
                onOpenFullScreenLyrics = parts.onOpenFullScreenLyrics,
                aiGuideAvailable = parts.aiGuideAvailable,
                aiGuideViewModel = parts.aiGuideViewModel,
                showAiGuideInCard = parts.showAiGuideInCard,
                onToggleAiGuideInCard = parts.onToggleAiGuideInCard,
                onOpenFullScreenAiGuide = parts.onOpenFullScreenAiGuide,
                onOpenAiGuideSettings = parts.onOpenAiGuideSettings,
                onCommentsClick = parts.onCommentsClick,
                onRetryComments = viewModel::retryComments,
                onFollowArtistClick = { artistId -> viewModel.toggleArtistFollow(artistId) },
                onArtistClick = onCardArtistClick,
                onEditCardsClick = onEditCardsClick,
                onAlbumClick = onCardAlbumClick,
                onSelectArtist = { index -> viewModel.selectArtist(index) }
            )
        },
        modifier = Modifier
            .fillMaxSize()
            .haze(hazeState)
            .drawWithContent {
                if (!lyricsCoverage.isCovering || lyricsBackDismissState.fraction > 0f) drawContent()
            }
    )
}

@Composable
private fun FullPlayerTabletHost(
    isLandscape: Boolean,
    parts: FullPlayerLayoutParts,
    viewModel: PlayerViewModel,
    songDetailState: PlayerSongDetailState,
    commentsState: CommentsState,
    cardLayout: List<FullPlayerCardSetting>,
    cardEntries: List<PlayerCardEntry>,
    listState: LazyListState,
    scrollMetrics: FullPlayerScrollMetrics,
    statusBarTop: Dp,
    navBarBottom: Dp,
    allCardsHidden: Boolean,
    showInfoCards: Boolean,
    allowDragToClose: Boolean,
    hasFullscreenHostSplit: Boolean,
    isPanelAtStart: Boolean,
    fullscreenContentWidth: Dp,
    fullscreenProgress: () -> Float,
    coverTransition: PlayerCoverTransitionState? = null,
    isSemanticActive: Boolean = true,
    isPlayerVisible: Boolean,
    isLyricsFullScreen: Boolean,
    dynamicCoverEnabled: Boolean,
    dynamicCoverUrl: String?,
    dynamicCoverCacheKey: String?,
    mvBackgroundAlphaProvider: () -> Float,
    isStaticCoverInteractive: Boolean,
    onMvFitCenterYChange: (Float) -> Unit,
    aiGuideTrack: AiGuideTrack?,
    outerIsDark: Boolean,
    onLyricsVisibleChange: (Boolean) -> Unit,
    lyricsColumnState: MutableState<LazyListState?>,
    onEditCardsClick: () -> Unit,
    onCardArtistClick: (Long) -> Unit,
    onCardAlbumClick: (Long) -> Unit,
    onDragStart: () -> Unit,
    onDragDelta: (Float) -> Unit,
    onDragRelease: (Float) -> Unit,
    hazeState: HazeState,
    lyricsCoverage: LyricsOverlayCoverage,
    lyricsBackDismissState: BackDismissState,
    modifier: Modifier = Modifier
) {
    val tabletModifier = if (hasFullscreenHostSplit) {
        modifier
            .wrapContentWidth(align = if (isPanelAtStart) Alignment.Start else Alignment.End, unbounded = true)
            .width(fullscreenContentWidth)
            .onGloballyPositioned { coords ->
                coverTransition?.hostOriginInRoot = coords.positionInRoot()
            }
    } else {
        modifier.fillMaxSize()
    }
    val contentAlphaModifier = if (hasFullscreenHostSplit) {
        Modifier.graphicsLayer { alpha = tabletContentAlpha(fullscreenProgress()) }
    } else {
        Modifier
    }
    // 整块彩色底上卡片用同色相的浅一档，灰卡会显脏
    val cardColor = if (isCoverBackdrop(CoverGroup.PLAYER)) {
        null
    } else {
        MelodiaColors.TextPrimary.copy(alpha = 0.07f)
            .compositeOver(tabletPlayerBaseColor(parts.colors.base, MelodiaColors.IsDark))
    }
    val landscapeStyle by viewModel.tabletLandscapeStyle.collectAsStateWithLifecycle()
    val portraitStyle by viewModel.tabletPortraitStyle.collectAsStateWithLifecycle()
    val isPodcast = parts.podcast.isPodcast
    val podcastContent by viewModel.podcastRadioContent.collectAsStateWithLifecycle()
    val podcastProgress by viewModel.podcastProgress.collectAsStateWithLifecycle()
    val currentSongId = parts.currentKey.toString().toLongOrNull() ?: 0L
    val currentLandscapeStyle = landscapeStyle
    val currentPortraitStyle = portraitStyle
    val isLyricsAreaVisible = rememberLyricsAreaVisible(songDetailState, isPodcast)
    // 播客不走歌曲卡片的布局配置，cardLayout 恒为空
    val isCardListEmpty = allCardsHidden && !isPodcast
    val showsCards = showInfoCards && !isCardListEmpty
    val visibleCards = remember(songDetailState, commentsState, cardLayout) {
        visibleInfoCards(songDetailState, commentsState, cardLayout)
    }
    // 平板页不排歌词卡，插件卡片也算内容
    val hasAnyCard = showsCards && if (isPodcast) {
        podcastContent.hasCards(currentSongId)
    } else {
        PlayerCardEntries.ordered(cardEntries, visibleCards.cards, visibleCards.allSettled)
            .any { it.card != FullPlayerCard.LYRICS }
    }
    val areCardsSettled = if (isPodcast) {
        parts.podcast.radioId <= 0L || podcastContent.isSettled
    } else {
        visibleCards.allSettled
    }
    val isLyricsSettled = isPodcast || songDetailState.lyrics.isNotEmpty() ||
        (!songDetailState.isLyricsLoading && !songDetailState.isMiniLyricLoading)
    // 数据还没出结论时沿用上一首排版，避免先闪一下居中
    val centeredNoContent = rememberSettled(
        value = !isLyricsAreaVisible && !hasAnyCard,
        isSettled = isLyricsSettled && (hasAnyCard || !showsCards || areCardsSettled),
        initial = false
    )
    Box(
        modifier = tabletModifier
            .then(if (isCoverBackdrop(CoverGroup.PLAYER)) Modifier else Modifier.haze(hazeState))
            // 全屏歌词完整盖住且未处于返回跟手时整页不可见，跳过绘制
            .drawWithContent {
                if (!lyricsCoverage.isCovering || lyricsBackDismissState.fraction > 0f) drawContent()
            }
            // 控件之间的空白没有节点接触摸，拦下来，否则会点到底下的页面
            .pointerInput(Unit) {
                awaitEachGesture { awaitFirstDown(requireUnconsumed = false) }
            }
    ) {
        // 接力封面画在平板页面内容下面，淡入期间歌名与控件压在封面上，不被一起变淡
        if (coverTransition != null) {
            PlayerCoverHandoffOverlay(
                state = coverTransition,
                coverUrl = parts.coverUrl,
                mvBackgroundAlphaProvider = mvBackgroundAlphaProvider,
                modifier = Modifier.fillMaxSize()
            )
        }
        CompositionLocalProvider(LocalPlayerCoverTransition provides coverTransition) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .then(contentAlphaModifier)
                    .then(if (!isSemanticActive) Modifier.blockAllPointerInput() else Modifier)
            ) {
                if (currentLandscapeStyle != null && currentPortraitStyle != null) {
                    FullPlayerTabletLayout(
                        isLandscape = isLandscape,
                        landscapeStyle = currentLandscapeStyle,
                        portraitStyle = currentPortraitStyle,
                        parts = parts,
                        listState = listState,
                        statusBarTop = statusBarTop,
                        navBarBottom = navBarBottom,
                        allCardsHidden = isCardListEmpty,
                        showInfoCards = showInfoCards,
                        allowDragToClose = allowDragToClose,
                        isPlayerVisible = isPlayerVisible,
                        isLyricsFullScreen = isLyricsFullScreen,
                        dynamicCoverEnabled = dynamicCoverEnabled,
                        dynamicCoverUrl = dynamicCoverUrl,
                        dynamicCoverCacheKey = dynamicCoverCacheKey,
                        onDynamicCoverPlaybackFailed = viewModel::onDynamicCoverPlaybackFailed,
                        mvBackgroundAlphaProvider = mvBackgroundAlphaProvider,
                        isStaticCoverInteractive = isStaticCoverInteractive,
                        onMvFitCenterYChange = onMvFitCenterYChange,
                        aiGuideTrack = aiGuideTrack,
                        onLyricsVisibleChange = onLyricsVisibleChange,
                        lyricsColumnState = lyricsColumnState,
                        onDragStart = onDragStart,
                        onDragDelta = onDragDelta,
                        onDragRelease = onDragRelease,
                        centeredNoContent = centeredNoContent,
                        infoCards = {
                            if (isPodcast) {
                                fullPlayerPodcastCards(
                                    content = podcastContent,
                                    currentSongId = currentSongId,
                                    progressMap = podcastProgress,
                                    cardColor = cardColor,
                                    onSeeAll = parts.onPlaylistClick,
                                    onProgramClick = viewModel::playPodcastProgram
                                )
                            } else {
                                fullPlayerInfoGrid(
                                    songState = songDetailState,
                                    colors = parts.colors,
                                    commentsState = commentsState,
                                    cardLayout = cardLayout,
                                    cardEntries = cardEntries,
                                    onCommentsClick = parts.onCommentsClick,
                                    onRetryComments = viewModel::retryComments,
                                    onFollowArtistClick = { artistId -> viewModel.toggleArtistFollow(artistId) },
                                    onArtistClick = onCardArtistClick,
                                    onAlbumClick = onCardAlbumClick,
                                    onSelectArtist = { index -> viewModel.selectArtist(index) },
                                    onEditCardsClick = onEditCardsClick,
                                    cardColor = cardColor
                                )
                            }
                        },
                        modifier = Modifier.fillMaxSize()
                    )
                    // 竖屏歌词主场顶部歌名常驻，不再盖顶栏
                    if (!isLandscape && currentPortraitStyle != TabletPortraitStyle.LYRICS) {
                        FullPlayerTopBar(
                            onClose = parts.onClose,
                            title = parts.title,
                            artist = parts.artist,
                            showTitle = scrollMetrics.showTitleInBar && showInfoCards,
                            isPlaying = parts.isPlaying,
                            onTogglePlay = parts.onTogglePlay,
                            isLiked = if (parts.podcast.isPodcast) parts.podcast.subscribed else parts.songState.isLiked,
                            isPodcast = parts.podcast.isPodcast,
                            onToggleLike = if (parts.podcast.isPodcast) parts.onToggleSubscribe else parts.onToggleLike,
                            backgroundColor = tabletPlayerBaseColor(parts.colors.base, outerIsDark),
                            currentPositionProvider = parts.currentPositionProvider,
                            duration = parts.displayDuration,
                            onArtistClick = parts.onArtistClick,
                            statusBarTop = statusBarTop,
                            modifier = Modifier.draggable(
                                orientation = Orientation.Vertical,
                                state = rememberDraggableState(onDragDelta),
                                onDragStarted = { onDragStart() },
                                onDragStopped = { velocity -> onDragRelease(velocity) }
                            )
                        )
                    }
                }
            }
        }
    }
}

@Stable
private class FullPlayerLayoutFlags(
    val useShortLayout: Boolean,
    val canUseTabletLayout: Boolean,
    val hasFullscreenHostSplit: Boolean,
    val canUseCrossfadeHost: Boolean,
    val showColumnLayout: Boolean,
    val showWideLayout: Boolean,
    val showTabletLayout: Boolean,
    val composeColumnLayout: Boolean,
    val composeTabletLayout: Boolean,
    val coverTransition: PlayerCoverTransitionState?
)

@Composable
private fun rememberFullPlayerLayoutFlags(
    isShortHeight: Boolean,
    screenWidthDp: Int,
    isLandscape: Boolean,
    hasFullPlugin: Boolean,
    hasWidePlugin: Boolean,
    sidebarFullscreenProgress: (() -> Float)?,
    fullscreenContentWidth: Dp,
    isSidebarFullscreen: Boolean,
    fullscreenProgress: () -> Float,
    motionEnabled: Boolean,
    isPanelAtStart: Boolean
): FullPlayerLayoutFlags {
    val isTabletWidth = screenWidthDp >= 600 && !isShortHeight
    val useShortLayout = isShortHeight && !hasFullPlugin
    val hasTabletPlugin = if (isLandscape) hasFullPlugin || hasWidePlugin else hasFullPlugin
    val canUseTabletLayout = isTabletWidth && !hasTabletPlugin &&
        (sidebarFullscreenProgress == null || fullscreenContentWidth.isSpecified)
    val canUsePluginWideLayout = !useShortLayout && !canUseTabletLayout &&
        sidebarFullscreenProgress != null && isLandscape && fullscreenContentWidth.isSpecified
    val hasFullscreenHostSplit = canUseTabletLayout && sidebarFullscreenProgress != null
    val canUseCrossfadeHost = canUsePluginWideLayout || hasFullscreenHostSplit
    val showColumnLayout by remember(canUseCrossfadeHost, canUseTabletLayout, sidebarFullscreenProgress, useShortLayout) {
        derivedStateOf {
            !useShortLayout && (
                (!canUseTabletLayout && !canUsePluginWideLayout) ||
                    (canUseCrossfadeHost && fullscreenProgress() < WideCrossfadeSplit)
                )
        }
    }
    val showWideLayout by remember(canUsePluginWideLayout, useShortLayout) {
        derivedStateOf { !useShortLayout && canUsePluginWideLayout && fullscreenProgress() > WideCrossfadeSplit }
    }
    val showTabletLayout by remember(canUseTabletLayout, sidebarFullscreenProgress, useShortLayout) {
        derivedStateOf {
            !useShortLayout && canUseTabletLayout &&
                (sidebarFullscreenProgress == null || fullscreenProgress() > WideCrossfadeSplit)
        }
    }
    val composeColumnLayout by remember(hasFullscreenHostSplit, isSidebarFullscreen, showColumnLayout) {
        derivedStateOf {
            if (hasFullscreenHostSplit) fullscreenProgress() < 1f || !isSidebarFullscreen else showColumnLayout
        }
    }
    val composeTabletLayout by remember(hasFullscreenHostSplit, isSidebarFullscreen, showTabletLayout) {
        derivedStateOf {
            if (hasFullscreenHostSplit) fullscreenProgress() > 0f || isSidebarFullscreen else showTabletLayout
        }
    }
    val coverTransition = rememberTabletCoverTransition(hasFullscreenHostSplit, motionEnabled, isPanelAtStart, fullscreenProgress)
    return FullPlayerLayoutFlags(
        useShortLayout = useShortLayout,
        canUseTabletLayout = canUseTabletLayout,
        hasFullscreenHostSplit = hasFullscreenHostSplit,
        canUseCrossfadeHost = canUseCrossfadeHost,
        showColumnLayout = showColumnLayout,
        showWideLayout = showWideLayout,
        showTabletLayout = showTabletLayout,
        composeColumnLayout = composeColumnLayout,
        composeTabletLayout = composeTabletLayout,
        coverTransition = coverTransition
    )
}

private class FullscreenColumnReflow(val maxWidth: Dp, val alpha: Animatable<Float, AnimationVector1D>)

// 竖屏插件布局铺满到位后再放宽内容列
@Composable
private fun rememberFullscreenColumnReflow(
    canWiden: Boolean,
    contentMaxWidth: Dp,
    fullscreenContentWidth: Dp,
    fullscreenProgress: () -> Float
): FullscreenColumnReflow {
    val motion = LocalUiMotion.current
    val isWidened by remember(canWiden) { derivedStateOf { canWiden && fullscreenProgress() >= 1f } }
    val alpha = remember { Animatable(1f) }
    var hasSettled by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    DisposableEffect(isWidened) {
        // 不等调度，赶在本帧绘制前变淡，否则会先闪出一帧跳宽的画面
        val fadeJob = if (hasSettled && motion.enabled) {
            scope.launch(start = CoroutineStart.UNDISPATCHED) {
                alpha.snapTo(PanelReflowFadeFromAlpha)
                alpha.animateTo(1f, PanelReflowFadeSpec)
            }
        } else {
            null
        }
        hasSettled = true
        onDispose { fadeJob?.cancel() }
    }
    val maxWidth = if (isWidened && fullscreenContentWidth.isSpecified) {
        fullscreenContentWidth * PortraitFullscreenColumnFraction
    } else {
        contentMaxWidth
    }
    return FullscreenColumnReflow(maxWidth, alpha)
}

@Composable
private fun FullPlayerColumnTopBar(
    onClose: () -> Unit,
    title: String,
    artist: String,
    showTitle: Boolean,
    isPlaying: Boolean,
    onTogglePlay: () -> Unit,
    isLiked: Boolean,
    isPodcast: Boolean,
    onToggleLike: () -> Unit,
    backgroundColor: Color,
    currentPositionProvider: () -> Long,
    duration: Long,
    onArtistClick: () -> Unit,
    onDragStart: () -> Unit,
    onDragDelta: (Float) -> Unit,
    onDragRelease: (Float) -> Unit
) {
    FullPlayerTopBar(
        onClose = onClose,
        title = title,
        artist = artist,
        showTitle = showTitle,
        isPlaying = isPlaying,
        onTogglePlay = onTogglePlay,
        isLiked = isLiked,
        isPodcast = isPodcast,
        onToggleLike = onToggleLike,
        backgroundColor = backgroundColor,
        currentPositionProvider = currentPositionProvider,
        duration = duration,
        onArtistClick = onArtistClick,
        modifier = Modifier.draggable(
            orientation = Orientation.Vertical,
            state = rememberDraggableState(onDragDelta),
            onDragStarted = { onDragStart() },
            onDragStopped = { velocity -> onDragRelease(velocity) }
        )
    )
}

@Composable
private fun FullPlayerPluginBackdrop(
    layout: PlayerLayoutSpec,
    trackId: String,
    durationMs: Long,
    coverUrl: String,
    base: Color,
    colorPalette: PlayerBackdropPalette,
    isPlaying: Boolean,
    isLyricsFullScreen: Boolean,
    positionProvider: () -> Long,
    modifier: Modifier = Modifier
) {
    val coverBackdrop = layout.frame.backdrop
    if (coverBackdrop != null) {
        CoverBlurBackdrop(
            coverUrl = coverUrl,
            style = coverBackdrop,
            playing = isPlaying && !isLyricsFullScreen,
            modifier = modifier
        )
    }
    val canvasScript = layout.canvasScript ?: return
    val canvasInfo = rememberPluginCanvasInfo(
        trackId = trackId,
        durationMs = durationMs,
        coverUrl = coverUrl,
        palette = colorPalette.palette,
        isPlaying = isPlaying,
        positionProvider = positionProvider
    )
    CompositionLocalProvider(LocalPluginCanvasInfo provides canvasInfo) {
        PluginCanvasBackdrop(
            script = canvasScript,
            base = if (layout.frame.canvasColors.isEmpty()) base else colorPalette.base,
            playing = isPlaying && !isLyricsFullScreen,
            modifier = modifier,
            colors = layout.frame.canvasColors,
            extended = layout.extendedApi,
            wantsCover = layout.frame.canvasCover,
            transparent = coverBackdrop != null
        )
    }
}

@Composable
private fun FullPlayerBackdropLayer(
    base: Color,
    outerIsDark: Boolean,
    canUseTabletLayout: Boolean,
    sidebarFullscreenProgress: (() -> Float)?,
    hasFullscreenHostSplit: Boolean,
    fullscreenProgress: () -> Float,
    showColumnLayout: Boolean,
    scrollMetrics: FullPlayerScrollMetrics,
    dynamicCoverProgress: Animatable<Float, AnimationVector1D>
) {
    val hasSkinBackdrop = isCoverBackdrop(CoverGroup.PLAYER)
    // 浅色外观播视频背景时底色随画面一起变深
    val restColor = tabletPlayerBaseColor(base, outerIsDark)
    val videoColor = tabletPlayerBaseColor(base, isDark = true)
    val tabletBase = Modifier.drawBehind {
        drawRect(lerp(restColor, videoColor, dynamicCoverProgress.value.coerceIn(0f, 1f)))
    }
    if (!hasSkinBackdrop && canUseTabletLayout && sidebarFullscreenProgress == null) {
        Box(modifier = Modifier.fillMaxSize().then(tabletBase))
    } else {
        PlayerBackdrop(
            base = base,
            mode = BackdropMode.Collapsed,
            translationYProvider = { if (showColumnLayout) scrollMetrics.backgroundTranslationY else 0f },
            lightToDarkFractionProvider = if (outerIsDark || hasSkinBackdrop) null else ({ dynamicCoverProgress.value })
        )
        if (!hasSkinBackdrop && hasFullscreenHostSplit) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .graphicsLayer { alpha = fullscreenProgress() }
                    .then(tabletBase)
            )
        }
    }
}

@Composable
private fun FullPlayerWideHost(
    parts: FullPlayerLayoutParts,
    viewModel: PlayerViewModel,
    songDetailState: PlayerSongDetailState,
    commentsState: CommentsState,
    cardLayout: List<FullPlayerCardSetting>,
    cardEntries: List<PlayerCardEntry>,
    pluginWideLayout: PlayerLayoutSpec?,
    statusBarTop: Dp,
    navBarBottom: Dp,
    isLandscape: Boolean,
    isPanelAtStart: Boolean,
    fullscreenContentWidth: Dp,
    fullscreenProgress: () -> Float,
    aiGuideTrack: AiGuideTrack?,
    isAiGuideConfigured: Boolean,
    onLyricsVisibleChange: (Boolean) -> Unit,
    onEditCardsClick: () -> Unit,
    onCardArtistClick: (Long) -> Unit,
    onCardAlbumClick: (Long) -> Unit,
    modifier: Modifier = Modifier
) {
    val wideLayoutModifier = modifier
        .wrapContentWidth(align = if (isPanelAtStart) Alignment.Start else Alignment.End, unbounded = true)
        .width(fullscreenContentWidth)
        .padding(top = statusBarTop, bottom = navBarBottom)
        .graphicsLayer {
            alpha = ((fullscreenProgress() - WideCrossfadeSplit) / (1f - WideCrossfadeSplit))
                .coerceIn(0f, 1f)
        }
    val wideHeaderHidden = pluginWideLayout?.frame?.header == LayoutHeader.NONE
    val wideNeedsCollapse = wideHeaderHidden && pluginWideLayout != null &&
        (listOf(pluginWideLayout.root) + pluginWideLayout.variants.map { it.root }).any { root ->
            pluginWideLayout.hostContent || !root.reliablyShows { it.type == LayoutNodeType.COLLAPSE_BUTTON }
        }
    val isPersonalFm = parts.playContext == PlaybackController.CONTEXT_PERSONAL_FM
    FullPlayerWideLayout(
        showSourceBar = !wideHeaderHidden,
        overlay = if (wideNeedsCollapse) {
            {
                FullPlayerCollapseButtons(
                    onClose = parts.onClose,
                    onToggleSidebarFullscreen = parts.onToggleSidebarFullscreen,
                    isSidebarFullscreen = parts.isSidebarFullscreen,
                    modifier = Modifier.align(Alignment.TopStart).padding(horizontal = MelodiaSpacing.lg).padding(top = MelodiaSpacing.md)
                )
            }
        } else {
            null
        },
        lyricsStyle = rememberPluginLyricsStyle(),
        lyricsPadding = pluginWideLayout?.frame?.lyricsPadding,
        lyricsMaxWidth = pluginWideLayout?.frame?.lyricsMaxWidth,
        showCards = !(pluginWideLayout?.extendedApi == true && pluginWideLayout.frame.cards == false),
        aiGuideTrack = aiGuideTrack,
        isAiGuideConfigured = isAiGuideConfigured,
        aiGuideViewModel = parts.aiGuideViewModel ?: koinViewModel(),
        onOpenAiGuideSettings = parts.onOpenAiGuideSettings,
        sourceBar = { barModifier ->
            FullPlayerSourceBar(
                playContext = parts.playContext,
                podcastRadioName = parts.podcastRadioName,
                onClose = parts.onClose,
                onMoreClick = parts.onMoreClick,
                onToggleSidebarFullscreen = parts.onToggleSidebarFullscreen,
                isSidebarFullscreen = parts.isSidebarFullscreen,
                onFullscreenLyricsClick = parts.onOpenFullScreenLyrics,
                onPlaylistClick = parts.onPlaylistClick,
                modifier = barModifier
            )
        },
        cover = { coverModifier ->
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
                shape = RoundedCornerShape(RadiusCompact),
                elevation = 24.dp,
                modifier = coverModifier,
                onCancelPending = parts.onCancelSkip,
                queueTarget = parts.queueTarget,
                onLongClick = parts.onCoverLongClick
            )
        },
        playbackControls = {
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
                copyTitle = parts.title
            )
            ProgressSection(
                currentPositionProvider = parts.currentPositionProvider,
                duration = parts.displayDuration,
                onSeek = parts.onSeek,
                chorusStartMs = songDetailState.chorusStartMs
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
                showLyricsControls = !parts.podcast.isPodcast,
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
                onSpeedClick = parts.onSpeedClick
            )
        },
        lyrics = songDetailState.lyrics,
        isLyricsLoading = songDetailState.isLyricsLoading,
        currentLyricIndex = parts.currentLyricIndex,
        activeLyricIndices = parts.activeLyricIndices,
        highlightColor = parts.lyricsHighlightColor,
        lyricColors = rememberPluginLyricColors(parts.coverColors),
        currentPositionProvider = parts.lyricPositionProvider,
        isPlaying = parts.isPlaying,
        onLyricClick = { line -> parts.onSeek(line.timeMs) },
        onSeek = parts.onSeek,
        onLyricsVisibleChange = onLyricsVisibleChange,
        leftFraction = pluginWideLayout?.frame?.split,
        pluginLeftColumn = if (pluginWideLayout != null && !pluginWideLayout.hostContent) {
            {
                BoxWithConstraints(Modifier.fillMaxSize()) {
                    CompositionLocalProvider(
                        LocalLayoutCoverColors provides parts.coverColors,
                        LocalLayoutEnvironment provides parts.environment(pluginWideLayout.pluginId)
                    ) {
                        PlayerLayoutView(pluginWideLayout.select(maxWidth.value, isLandscape), Modifier.fillMaxSize(), parts.binding::prepare) { node, nodeModifier ->
                            parts.Component(node, nodeModifier)
                        }
                    }
                }
            }
        } else {
            null
        },
        infoCards = {
            fullPlayerInfoGrid(
                songState = songDetailState,
                colors = parts.colors,
                commentsState = commentsState,
                cardLayout = cardLayout,
                cardEntries = cardEntries,
                onCommentsClick = parts.onCommentsClick,
                onRetryComments = viewModel::retryComments,
                onFollowArtistClick = { artistId -> viewModel.toggleArtistFollow(artistId) },
                onArtistClick = onCardArtistClick,
                onAlbumClick = onCardAlbumClick,
                onSelectArtist = { index -> viewModel.selectArtist(index) },
                onEditCardsClick = onEditCardsClick
            )
        },
        modifier = wideLayoutModifier
    )
}

// 与评论弹层同理拆出，给 FullPlayerScreenContent 的方法字节码留余量
@Composable
private fun FullPlayerSheetsHost(
    overlays: FullPlayerOverlayState,
    viewModel: PlayerViewModel,
    playerManager: PlayerManager,
    settingsPreferences: SettingsPreferences,
    currentTrack: NowPlaying,
    songState: PlayerSongDetailState,
    podcast: PodcastPlayerState,
    queue: List<QueueItem>,
    currentQueueIndex: Int,
    playMode: PlayMode,
    playContext: String?,
    playSource: PlaySource?,
    onSourceClick: (() -> Unit)?,
    isPlaying: Boolean,
    title: String,
    artist: String,
    coverUrl: String,
    duration: Long,
    sleepTimerRemaining: Long,
    showMiniLyric: Boolean,
    showFillScreenToggle: Boolean,
    fillPlayerFirstScreen: Boolean,
    showLyricsCardTranslation: Boolean,
    mvBackgroundEnabled: Boolean,
    isCloudSong: Boolean,
    playbackSpeed: Float,
    onSpeedClick: (() -> Unit)?,
    personalFmMode: PersonalFmMode,
    personalFmModes: List<PersonalFmMode>,
    qualityDisplay: PlaybackQualityDisplay?,
    collectSongId: Long?,
    onCollectSongIdChange: (Long?) -> Unit,
    onAlbumClick: () -> Unit,
    onArtistClick: () -> Unit,
    onShareClick: () -> Unit
) {
    val songDetail = songState.songDetail
    val exclusiveOutput by settingsPreferences.exclusiveOutput.collectAsStateWithLifecycle(false)
    val activeQuality by viewModel.activeQuality.collectAsStateWithLifecycle()
    val qualityPlatform by viewModel.currentQualityPlatform.collectAsStateWithLifecycle()
    val defaultDownloadQuality by viewModel.defaultDownloadQuality.collectAsStateWithLifecycle()
    val askDownloadQuality by viewModel.askDownloadQuality.collectAsStateWithLifecycle()
    val collectState by viewModel.collectState.collectAsStateWithLifecycle()
    val onSelectPodcastSpeed: (Float) -> Unit = { speed ->
        viewModel.playerManager.setPlaybackSpeed(speed)
        if (exclusiveOutput && PodcastSpeedPolicy.normalize(speed) != PodcastSpeedPolicy.DEFAULT_SPEED) {
            ToastManager.showToast(AppI18n.current.player.core.usbExclusiveSpeedUnsupportedToast)
        }
    }
    val queuePodcastProgress = if (overlays.showQueueSheet) {
        viewModel.podcastProgress.collectAsStateWithLifecycle().value
    } else {
        emptyMap()
    }

    FullPlayerSheets(
        songState = songState,
        showQueueSheet = overlays.showQueueSheet,
        showMoreOptionsSheet = overlays.showMoreOptionsSheet,
        collectSongId = collectSongId,
        collectState = collectState,
        showTimerSheet = overlays.showTimerSheet,
        showOutputDeviceSheet = overlays.showOutputDeviceSheet,
        queue = queue,
        currentQueueIndex = currentQueueIndex,
        playMode = playMode,
        playContext = playContext,
        playSource = playSource,
        onSourceClick = onSourceClick,
        isPlaying = isPlaying,
        title = title,
        artist = artist,
        coverUrl = coverUrl,
        sleepTimerRemaining = sleepTimerRemaining,
        activeQuality = activeQuality,
        qualityPlatform = qualityPlatform,
        defaultDownloadQuality = defaultDownloadQuality,
        askDownloadQuality = askDownloadQuality,
        showMiniLyric = showMiniLyric,
        showFillScreenToggle = showFillScreenToggle,
        fillPlayerFirstScreen = fillPlayerFirstScreen,
        showLyricsCardTranslation = showLyricsCardTranslation,
        mvBackgroundEnabled = mvBackgroundEnabled,
        isPodcast = podcast.isPodcast,
        isCloudSong = isCloudSong,
        podcastProgress = queuePodcastProgress,
        currentPositionFlow = viewModel.playerManager.currentPosition,
        currentDurationMs = duration,
        playbackSpeed = playbackSpeed,
        showSpeedSheet = overlays.showSpeedSheet,
        onSpeedClick = onSpeedClick,
        onSpeedSelected = onSelectPodcastSpeed,
        onSpeedDismiss = { overlays.showSpeedSheet = false },
        personalFmMode = personalFmMode,
        personalFmModes = personalFmModes,
        showPersonalFmModeSheet = overlays.showPersonalFmModeSheet,
        qualityDetail = if (overlays.showQualityDetailSheet) qualityDisplay else null,
        onQualityDetailDismiss = { overlays.showQualityDetailSheet = false },
        onToggleMiniLyric = viewModel::toggleMiniLyric,
        onToggleFillPlayerFirstScreen = viewModel::toggleFillPlayerFirstScreen,
        onToggleLyricsCardTranslation = viewModel::setLyricsCardShowTranslation,
        onToggleMvBackground = viewModel::toggleMvBackground,
        onPlayAtIndex = { viewModel.playerManager.playAtIndex(it) },
        onRemoveSong = { songId ->
            // 用实时队列定位，避免高速连划时拿到的下标已经过期
            val index = viewModel.playerManager.queue.value.indexOfFirst { it.songId == songId }
            if (index < 0) {
                false
            } else {
                viewModel.playerManager.removeFromQueue(index)
                viewModel.playerManager.queue.value.none { it.songId == songId }
            }
        },
        onMoveQueueItem = { from, to -> viewModel.playerManager.moveInQueue(from, to) },
        onReverseQueue = { viewModel.playerManager.reverseQueue() },
        onToggleShuffle = viewModel.playerManager::toggleShuffle,
        onClearQueue = {
            viewModel.clearQueue()
            overlays.showQueueSheet = false
        },
        onDisableRoaming = { viewModel.playerManager.disableRoaming() },
        onDisableIntelligence = { viewModel.playerManager.disableIntelligence() },
        onDisablePersonalFm = viewModel::disablePersonalFm,
        onPersonalFmModeClick = { overlays.showPersonalFmModeSheet = true },
        onSelectPersonalFmMode = viewModel::switchPersonalFmMode,
        onPersonalFmModeDismiss = { overlays.showPersonalFmModeSheet = false },
        onQueueDismiss = { overlays.showQueueSheet = false },
        onToggleLike = viewModel::toggleLike,
        onAlbumClick = {
            overlays.showMoreOptionsSheet = false
            onAlbumClick()
        },
        onArtistClick = {
            overlays.showMoreOptionsSheet = false
            onArtistClick()
        },
        onShowTimerClick = {
            overlays.showTimerSheet = true
        },
        onQualitySelected = viewModel::updateQuality,
        onToggleIntelligence = { checked ->
            if (checked) {
                val songId = currentTrack.mediaId.toLongOrNull() ?: 0L
                viewModel.startIntelligenceMode(songId, title, artist, coverUrl)
            } else {
                viewModel.playerManager.disableIntelligence()
            }
        },
        onStartSimilarRoaming = {
            val songId = currentTrack.mediaId.toLongOrNull() ?: 0L
            viewModel.startSimilarSongsRoaming(songId, title, artist, coverUrl)
        },
        onInsertSimilarSongs = {
            val songId = currentTrack.mediaId.toLongOrNull() ?: 0L
            viewModel.insertSimilarSongs(songId)
        },
        onCollectClick = {
            val songId = currentTrack.mediaId.toLongOrNull()
            if (songId != null) {
                onCollectSongIdChange(songId)
                viewModel.prepareCollectDialog(songId)
            }
        },
        onShareClick = onShareClick,
        onDownloadClick = { overlays.showDownloadQualitySheet = true },
        onDefaultDownloadClick = {
            val songId = currentTrack.mediaId.toLongOrNull() ?: 0L
            val artistNames = if (podcast.isPodcast) {
                artist
            } else {
                songDetail?.ar?.joinToString("/") { it.name }?.takeIf { it.isNotBlank() } ?: artist
            }
            val albumName = if (podcast.isPodcast) podcast.radioName else (songDetail?.al?.name ?: "")
            val albumYear = com.lin0721.linmusic.core.download.yearFromEpochMillis(songDetail?.publishTime ?: 0)
            viewModel.downloadCurrentSong(
                songId = songId,
                songName = title,
                artistName = artistNames,
                albumName = albumName,
                coverUrl = coverUrl,
                albumYear = albumYear,
                level = defaultDownloadQuality,
                isPodcast = podcast.isPodcast,
                radioId = podcast.radioId
            )
        },
        onSaveCollection = { songId, items -> viewModel.savePlaylistCollection(songId, items, silent = true) },
        onSaveNewCollection = { name, songId -> viewModel.createPlaylistAndAddSong(name, songId) },
        onCollectDismiss = { onCollectSongIdChange(null) },
        onMoreOptionsDismiss = { overlays.showMoreOptionsSheet = false },
        onAudioEffectClick = { overlays.showAudioEffectSheet = true },
        onSetTimer = { minutes ->
            viewModel.setSleepTimer(minutes)
            overlays.showTimerSheet = false
        },
        onTimerDismiss = { overlays.showTimerSheet = false },
        onOutputDeviceSelected = { deviceId -> playerManager.setPreferredAudioDevice(deviceId) },
        onOutputDeviceDismiss = { overlays.showOutputDeviceSheet = false }
    )
}

@Composable
private fun FullPlayerCommentOverlays(
    showCommentsSheet: Boolean,
    showCommentFloor: Boolean,
    commentsState: CommentsState,
    floorState: CommentFloorState,
    neteaseUserId: Long?,
    platformAccounts: Map<MusicPlatform, StoredAccount?>,
    composerState: CommentComposerState,
    commentTargetVersion: Int,
    commentsBackDismissState: BackDismissState,
    commentFloorBackDismissState: BackDismissState,
    viewModel: PlayerViewModel,
    onNavigateToProfile: (Long) -> Unit,
    onCloseComments: () -> Unit,
    onOpenFloor: (CommentItem) -> Unit,
    onCloseFloor: () -> Unit
) {
    val commentSuccess = commentsState as? CommentsState.Success
    val commentPlatform = commentSuccess?.platform ?: MusicPlatform.NETEASE
    val currentCommentUserId = commentViewerId(commentPlatform, neteaseUserId, platformAccounts)
    val requireCommentLogin = {
        ToastManager.showToast(PlatformMessages.loginPlatformFirstHomeToast(commentPlatform))
    }
    AnimatedVisibility(
        visible = showCommentsSheet,
        enter = slideInVertically(uiTween(ScreenSlideDurationMs)) { it } + fadeIn(uiTween(ScreenSlideDurationMs)),
        exit = slideOutVertically(uiTween(ScreenSlideDurationMs)) { it } + fadeOut(uiTween(ScreenSlideDurationMs))
    ) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .backDismissPreview(commentsBackDismissState, TransformOrigin(0.5f, 1f))
        ) {
            CommentFullScreen(
                commentsState = commentsState,
                currentUserId = currentCommentUserId,
                composerState = composerState,
                targetVersion = commentTargetVersion,
                onBack = onCloseComments,
                onSortChange = viewModel::changeCommentSort,
                onLikeComment = viewModel::likeComment,
                onUserClick = { uid ->
                    onCloseComments()
                    onNavigateToProfile(uid)
                },
                onExpandFloor = onOpenFloor,
                onDeleteClick = { comment -> viewModel.deleteCommentItem(comment) },
                onSubmitComment = { content, target ->
                    if (target != null) {
                        viewModel.submitCommentReply(target.commentId, content)
                    } else {
                        viewModel.submitComment(content)
                    }
                },
                onRequireLogin = requireCommentLogin,
                onLoadMore = viewModel::loadMoreComments,
                onRetry = { viewModel.retryComments() }
            )
        }
    }

    AnimatedVisibility(
        visible = showCommentFloor,
        enter = slideInVertically(uiTween(ScreenSlideDurationMs)) { it } + fadeIn(uiTween(ScreenSlideDurationMs)),
        exit = slideOutVertically(uiTween(ScreenSlideDurationMs)) { it } + fadeOut(uiTween(ScreenSlideDurationMs))
    ) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .backDismissPreview(commentFloorBackDismissState, TransformOrigin(0.5f, 1f))
        ) {
            CommentFloorScreen(
                floorState = floorState,
                commentsState = commentSuccess,
                currentUserId = currentCommentUserId,
                composerState = composerState,
                onBack = onCloseFloor,
                onLoadMore = viewModel::loadMoreCommentFloor,
                onSubmitReply = { parentCommentId, content ->
                    viewModel.submitCommentReply(parentCommentId, content)
                },
                onRequireLogin = requireCommentLogin,
                onDeleteClick = { comment -> viewModel.deleteCommentItem(comment) },
                onLikeClick = { comment -> viewModel.likeComment(comment) },
                onRetry = { if (showCommentFloor) viewModel.retryCommentFloor() },
                onUserClick = onNavigateToProfile,
                isLikeClickable = commentSuccess?.canLike ?: true
            )
        }
    }
}

@Composable
private fun FullPlayerMvBackdropLayer(
    mvUrl: String?,
    mvCacheKey: String?,
    currentTrackSongId: Long,
    isPlaying: Boolean,
    isLyricsFullScreen: Boolean,
    isPlayerVisible: Boolean,
    isMvFitMode: Boolean,
    mvVideoAspectRatio: Float,
    mvFitCenterYInViewport: Float,
    duration: Long,
    currentPositionProvider: () -> Long,
    dynamicCoverProgress: Animatable<Float, AnimationVector1D>,
    translationYProvider: () -> Float,
    onVideoReadyChanged: (Boolean) -> Unit,
    onPlaybackFailed: (String) -> Unit,
    onVideoAspectRatioChanged: (Float) -> Unit,
    modifier: Modifier = Modifier
) {
    DynamicCoverBackground(
        videoUrl = mvUrl,
        cacheKey = mvCacheKey,
        shouldPlay = isPlaying && !isLyricsFullScreen && isPlayerVisible,
        onVideoReadyChanged = onVideoReadyChanged,
        onPlaybackFailed = onPlaybackFailed,
        alphaProvider = { dynamicCoverProgress.value },
        showScrim = !isMvFitMode,
        scaleMode = if (isMvFitMode) DynamicCoverScaleMode.FIT else DynamicCoverScaleMode.FILL,
        edgeFadeFraction = if (isMvFitMode) 0.08f else 0f,
        onVideoAspectRatioChanged = onVideoAspectRatioChanged,
        syncSource = VideoSyncSource(
            isCurrentTrack = mvCacheKeyMatchesSong(mvCacheKey, currentTrackSongId),
            songDurationMs = duration,
            songPositionProvider = currentPositionProvider
        ),
        modifier = if (isMvFitMode) {
            modifier
                .layout { measurable, constraints ->
                    val vw = constraints.maxWidth
                    val vh = constraints.maxHeight
                    val ratio = mvVideoAspectRatio.takeIf { it > 0f } ?: (16f / 9f)
                    val targetW = vw.coerceAtLeast(1)
                    val targetH = (vw / ratio).roundToInt().coerceIn(1, vh.coerceAtLeast(1))
                    val placeable = measurable.measure(Constraints.fixed(targetW, targetH))
                    val centerY = if (mvFitCenterYInViewport > 0f) mvFitCenterYInViewport else vh / 2f
                    val topY = (centerY - targetH / 2f).roundToInt().coerceIn(0, (vh - targetH).coerceAtLeast(0))
                    layout(vw, vh) {
                        placeable.placeRelative(0, topY)
                    }
                }
                .graphicsLayer { translationY = translationYProvider() }
        } else {
            modifier.graphicsLayer { translationY = translationYProvider() }
        }
    )
}

@Composable
private fun FullPlayerDownloadQualityHost(
    currentTrackMediaId: String,
    songDetail: Track?,
    podcast: PodcastPlayerState,
    title: String,
    artist: String,
    coverUrl: String,
    viewModel: PlayerViewModel,
    onDismiss: () -> Unit
) {
    DownloadQualityPickerSheet(
        songId = currentTrackMediaId.toLongOrNull(),
        maxDownloadLevel = songDetail?.privilege?.dlLevel,
        onQualitySelected = { level ->
            val songId = currentTrackMediaId.toLongOrNull() ?: 0L
            val artistNames = if (podcast.isPodcast) {
                artist
            } else {
                songDetail?.ar?.joinToString("/") { it.name }?.takeIf { it.isNotBlank() } ?: artist
            }
            val albumName = if (podcast.isPodcast) podcast.radioName else (songDetail?.al?.name ?: "")
            val albumYear = com.lin0721.linmusic.core.download.yearFromEpochMillis(songDetail?.publishTime ?: 0)
            viewModel.downloadCurrentSong(
                songId = songId,
                songName = title,
                artistName = artistNames,
                albumName = albumName,
                coverUrl = coverUrl,
                albumYear = albumYear,
                level = level,
                isPodcast = podcast.isPodcast,
                radioId = podcast.radioId
            )
            onDismiss()
        },
        onDismiss = onDismiss,
        headline = title,
        supportingText = artist
    )
}
