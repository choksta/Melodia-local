package com.lin0721.linmusic.desktop.ui.shell

import com.lin0721.linmusic.desktop.ui.listentogether.LocalListenTogetherViewModel
import com.lin0721.linmusic.desktop.ui.plugin.DesktopPluginPageUi
import com.lin0721.linmusic.core.plugin.PluginCardContext
import com.lin0721.linmusic.core.plugin.LocalPluginCards
import com.lin0721.linmusic.core.plugin.LocalPluginCommands
import com.lin0721.linmusic.core.songavailability.LocalSongAvailabilityCache
import com.lin0721.linmusic.core.songquality.LocalDownloadedQualities
import com.lin0721.linmusic.core.songquality.LocalSongQualityCache
import com.lin0721.linmusic.desktop.ui.plugin.PluginConfirmDialog
import com.lin0721.linmusic.core.plugin.LocalPlayerLayouts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.Snackbar
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import com.lin0721.linmusic.core.i18n.AppI18n
import com.lin0721.linmusic.core.i18n.S
import com.lin0721.linmusic.core.ui.font.FontRepository
import org.koin.mp.KoinPlatform
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.Modifier
import androidx.compose.ui.awt.awtEventOrNull
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.input.pointer.isSecondaryPressed
import androidx.compose.ui.input.pointer.onPointerEvent
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.WindowPlacement
import androidx.compose.ui.window.WindowScope
import androidx.compose.ui.window.WindowState
import com.lin0721.linmusic.core.auth.AccountEvents
import com.lin0721.linmusic.core.auth.AccountSwitchReason
import com.lin0721.linmusic.core.platform.BrowsablePlatforms
import com.lin0721.linmusic.core.platform.ExternalBrowsablePlatforms
import com.lin0721.linmusic.core.platform.PlatformEnablement
import com.lin0721.linmusic.core.platform.observeActiveAccounts
import com.lin0721.linmusic.core.source.MusicPlatform
import com.lin0721.linmusic.core.deeplink.ClipboardLink
import com.lin0721.linmusic.core.deeplink.LinkPreviewState
import com.lin0721.linmusic.core.deeplink.NeteaseLink
import com.lin0721.linmusic.core.deeplink.SongLinkTarget
import com.lin0721.linmusic.core.deeplink.enqueueLinkQueueItemNext
import com.lin0721.linmusic.core.deeplink.enqueueLinkTrackNext
import com.lin0721.linmusic.core.deeplink.playLinkQueueItem
import com.lin0721.linmusic.core.deeplink.playLinkTrack
import com.lin0721.linmusic.core.deeplink.toFallbackQueueItem
import com.lin0721.linmusic.core.ui.badge.DragBadgeOverlayHost
import com.lin0721.linmusic.core.ui.theme.LocalCoverColorMemory
import com.lin0721.linmusic.core.ui.theme.skinBackdropRoot
import com.lin0721.linmusic.desktop.player.AudioOutputControl
import com.lin0721.linmusic.desktop.player.RoutingDesktopPlaybackController
import com.lin0721.linmusic.desktop.player.decrypt.DesktopEncryptedAudioComponentManager
import com.lin0721.linmusic.desktop.player.decrypt.EncryptedAudioComponentState
import com.lin0721.linmusic.desktop.player.decrypt.formatEncryptedComponentSize
import com.lin0721.linmusic.desktop.ui.components.CoverPreviewOverlay
import com.lin0721.linmusic.desktop.ui.components.DesktopDialog
import com.lin0721.linmusic.desktop.ui.components.DialogButton
import com.lin0721.linmusic.desktop.ui.components.LocalWindowEffects
import com.lin0721.linmusic.desktop.ui.components.readTextFromClipboard
import com.lin0721.linmusic.desktop.ui.components.registerClipboardCopyObserver
import com.lin0721.linmusic.desktop.ui.components.uiEnter
import com.lin0721.linmusic.desktop.ui.components.uiExit
import com.lin0721.linmusic.desktop.ui.deeplink.ClipboardLinkBanner
import com.lin0721.linmusic.core.platform.PlatformMessages
import com.lin0721.linmusic.desktop.ui.login.PlatformLoginDialog
import com.lin0721.linmusic.desktop.ui.login.LoginDialog
import com.lin0721.linmusic.desktop.ui.lyricsview.CHROME_ANIM_MS
import com.lin0721.linmusic.desktop.ui.lyricsview.LyricsViewState
import com.lin0721.linmusic.desktop.ui.navigation.DesktopRoute
import com.lin0721.linmusic.desktop.ui.onboarding.OnboardingScreen
import com.lin0721.linmusic.desktop.ui.onboarding.OnboardingScreenState
import com.lin0721.linmusic.desktop.ui.onboarding.resolveOnboardingScreen
import com.lin0721.linmusic.desktop.ui.recognition.RecognitionDialog
import com.lin0721.linmusic.desktop.ui.search.SearchDropdown
import com.lin0721.linmusic.desktop.ui.share.CollectionShareCardDialog
import com.lin0721.linmusic.desktop.ui.share.ShareCardDialog
import com.lin0721.linmusic.desktop.ui.search.SearchDropdownState
import com.lin0721.linmusic.desktop.ui.theme.DesktopColors
import com.lin0721.linmusic.desktop.ui.track.CollectPromptHost
import com.lin0721.linmusic.desktop.ui.track.LocalAlwaysShowLikedBadge
import com.lin0721.linmusic.desktop.ui.track.LocalCurrentAccountPlatform
import com.lin0721.linmusic.desktop.ui.track.LocalDesktopPreferences
import com.lin0721.linmusic.desktop.ui.track.LocalShowSongTranslation
import com.lin0721.linmusic.desktop.ui.track.LocalShowSongVipBadge
import com.lin0721.linmusic.desktop.ui.update.UpdateDialog
import com.lin0721.linmusic.desktop.ui.update.openInBrowser
import com.lin0721.linmusic.feature.library.ui.LibraryUiState
import java.awt.event.WindowAdapter
import java.awt.event.WindowEvent
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.firstOrNull
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.merge
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

private val ChromeEnter = fadeIn(tween(CHROME_ANIM_MS)) + expandVertically(tween(CHROME_ANIM_MS))
private val ChromeExit = fadeOut(tween(CHROME_ANIM_MS)) + shrinkVertically(tween(CHROME_ANIM_MS))

// AWT 把鼠标侧键报告为第 4、5 键
private const val MOUSE_BUTTON_BACK = 4
private const val MOUSE_BUTTON_FORWARD = 5

@OptIn(ExperimentalComposeUiApi::class)
@Composable
fun WindowScope.MelodiaDesktopApp(
    deps: DesktopAppDependencies,
    session: DesktopShellSession,
    windowState: WindowState,
    fullscreen: FullscreenState,
    lyricsView: LyricsViewState,
    searchFocusRequests: Flow<Unit>,
    settingsRequests: Flow<String>,
    loginRequests: Flow<Unit>,
    onEnterMiniPlayer: () -> Unit,
    onClose: () -> Unit,
    useSystemTitleBar: Boolean = false
) {
    val focusManager = LocalFocusManager.current
    val controller = deps.playbackController
    // 占位播放器没有音量与输出设备能力，界面隐藏对应入口（远端控制时仍可控制远端音量）
    val localUnavailableReason = (controller as? RoutingDesktopPlaybackController)?.localUnavailableReason
        ?: controller.unavailableReason
    val audioOutput: AudioOutputControl? = controller.takeIf { localUnavailableReason == null }
    val state = session.state

    val userProfile by deps.homeViewModel.userProfile.collectAsState()
    val platformEnablement = remember(deps.settingsPreferences) { PlatformEnablement(deps.settingsPreferences) }
    val enabledPlatforms by remember(platformEnablement) {
        platformEnablement.observeEnabledPlatforms()
    }.collectAsState(initial = BrowsablePlatforms.toSet())
    val externalAccounts by remember(deps.userPreferences) {
        deps.userPreferences.observeActiveAccounts(ExternalBrowsablePlatforms)
    }.collectAsState(initial = emptyMap())
    val isKugouEnabled = MusicPlatform.KUGOU in enabledPlatforms
    val kugouAccount = externalAccounts[MusicPlatform.KUGOU]
    val loggedInPlatforms = remember(userProfile, externalAccounts) {
        buildSet {
            if (userProfile != null) add(MusicPlatform.NETEASE)
            externalAccounts.forEach { (platform, account) ->
                if (account != null) add(platform)
            }
        }
    }
    val browsePlatform by deps.homeViewModel.browsePlatform.collectAsState()
    LaunchedEffect(browsePlatform) {
        state.syncHomePlatform(browsePlatform)
    }
    val defaultPlaylistPrivate by deps.settingsPreferences.defaultPlaylistPrivate.collectAsState(initial = false)
    val hasNowPlaying by remember(controller) {
        controller.nowPlaying.map { it != null }.distinctUntilChanged()
    }.collectAsState(initial = controller.nowPlaying.value != null)
    val snackbarHostState = remember { SnackbarHostState() }
    val searchDropdown = remember { SearchDropdownState() }
    val appScope = rememberCoroutineScope()
    val onboardingCompleted by deps.userPreferences.onboardingCompleted.collectAsState(initial = null)
    val onboardingScreen = resolveOnboardingScreen(onboardingCompleted)
    var onboardingCovers by remember { mutableStateOf(emptyList<String>()) }
    LaunchedEffect(onboardingScreen) {
        if (onboardingScreen == OnboardingScreenState.SHOWN) onboardingCovers = deps.onboardingCovers.load()
    }

    // 没有曲目时歌词界面无内容可看，自动收起
    LaunchedEffect(hasNowPlaying) { if (!hasNowPlaying) lyricsView.close() }
    // 不经记录入口的界面变化（Esc 收起歌词、拖拽改排序等）并入当前步骤，后退时不会被还原回去
    LaunchedEffect(state) {
        combine(
            snapshotFlow { state.liveUi() },
            deps.libraryViewModel.selectedFilter,
            deps.libraryViewModel.sortOrder
        ) { _, _, _ -> }.collect { state.absorbUiChange() }
    }
    LaunchedEffect(state) { deps.desktopPreferences.nowPlayingPanelOpen.collect(state::syncSavedDockOpen) }
    // 监听会话过期并按剩余账户状态提示或打开登录框；账户切换/退出/过期时回到主页
    LaunchedEffect(state) {
        deps.sessionMonitor.watch {}
    }
    LaunchedEffect(deps) {
        deps.settingsPreferences.kugouClientMode.collect { mode ->
            deps.kugouConfig.updateMode(mode)
        }
    }
    LaunchedEffect(state) {
        deps.sessionMonitor.expiredNotices.collect { notice ->
            val common = AppI18n.current.common
            val nextProfile = notice.nextProfile
            if (!notice.wasActive) {
                state.showMessage(common.accountExpiredRemoved(notice.expiredProfile.nickname))
            } else if (nextProfile != null) {
                state.showMessage(common.accountExpiredSwitched(nextProfile.nickname))
            } else {
                state.showMessage(common.accountExpiredRelogin)
                state.showLogin = true
            }
        }
    }
    LaunchedEffect(state) {
        deps.sessionMonitor.platformExpiredNotices.collect { notice ->
            val platform = notice.platform
            if (platform == MusicPlatform.KUGOU || platform == MusicPlatform.QQ) {
                val nextAccount = notice.nextAccount
                if (!notice.wasActive) {
                    val expired = notice.expiredAccount
                    state.showMessage(
                        AppI18n.current.common.accountExpiredRemoved(
                            expired.nickname.ifBlank { expired.effectivePlatformUid }
                        )
                    )
                } else if (nextAccount != null) {
                    val nextName = nextAccount.nickname.ifBlank { nextAccount.effectivePlatformUid }
                    state.showMessage(PlatformMessages.sessionExpiredSwitchedToast(platform, nextName))
                } else {
                    state.showMessage(PlatformMessages.sessionExpiredReloginToast(platform))
                    state.platformLoginAddAccount = false
                    state.platformLoginDialog = platform
                }
            }
        }
    }
    LaunchedEffect(state) {
        AccountEvents.switched.collect { event ->
            if (event.reason != AccountSwitchReason.ADDED || event.previousUid != null) {
                state.goHomeAll()
            }
        }
    }
    LaunchedEffect(state) {
        deps.userPreferences.currentPlatform
            .distinctUntilChanged()
            .drop(1)
            .collect {
                when (state.backStack.current) {
                    is DesktopRoute.Profile,
                    is DesktopRoute.PlatformProfile,
                    is DesktopRoute.FollowList -> state.goHomeAll()
                    else -> Unit
                }
            }
    }
    // 播放组件加载失败时启动就提示一次，之后每次尝试播放再提示
    LaunchedEffect(Unit) { controller.unavailableReason?.let { snackbarHostState.showSnackbar(it) } }
    // 桌面歌词控制栏的设置按钮：收起全屏歌词后打开设置页并定位分区
    LaunchedEffect(state) {
        settingsRequests.collect { category ->
            lyricsView.close()
            state.settingsFocus = category
            state.navigate(DesktopRoute.Settings)
        }
    }
    // 迷你播放器里未登录点喜欢：回到主窗口后提示并打开登录框
    LaunchedEffect(state) {
        loginRequests.collect {
            state.showMessage(AppI18n.current.playlist.toastLoginRequired)
            state.showLogin = true
        }
    }
    LaunchedEffect(state) { appMessages(deps, state).collect { snackbarHostState.showSnackbar(it) } }

    val navigator = desktopNavigator(
        state = state,
        deps = deps,
        isLoggedIn = userProfile != null,
        defaultPlaylistPrivate = defaultPlaylistPrivate,
        isKugouLoggedIn = kugouAccount != null,
        isKugouEnabled = isKugouEnabled,
        enabledPlatforms = enabledPlatforms,
        loggedInPlatforms = loggedInPlatforms,
        browsePlatform = browsePlatform,
        onOpenSettings = { category ->
            lyricsView.close()
            state.settingsFocus = category
            state.navigate(DesktopRoute.Settings)
        }
    )
    val frameHost = session.frameHost
    val currentNavigator by rememberUpdatedState(navigator)
    LaunchedEffect(state) {
        KoinPlatform.getKoin().get<FontRepository>().fallbackEvents.collect { event ->
            currentNavigator.showMessage(
                AppI18n.current.common.fontFallbackToast(
                    roleLabel = "",
                    fontName = event.fontName ?: event.fontId,
                    reason = event.reason
                )
            )
        }
    }
    LaunchedEffect(frameHost, state) {
        snapshotFlow { state.backStack.liveEntryIds }
            .distinctUntilChanged()
            .collect { frameHost.reconcile() }
    }

    val windowEffects = LocalWindowEffects.current
    val isMaximized = rememberEffectiveMaximized(windowState, windowEffects)
    val isFullscreen = fullscreen.isFullscreen

    val pluginLayouts by deps.plugins.layouts.collectAsState()
    val alwaysShowLikedBadge by deps.settingsPreferences.alwaysShowLikedBadge.collectAsState(initial = true)
    val showSongVipBadge by deps.settingsPreferences.showSongVipBadge.collectAsState(initial = true)
    val showSongTranslation by deps.settingsPreferences.showSongTranslation.collectAsState(initial = true)
    val pluginCards = remember(deps) { PluginCardContext(deps.playerCards, deps.pluginPages, DesktopPluginPageUi) }
    val currentAccountPlatform by deps.userPreferences.currentPlatform.collectAsState(MusicPlatform.NETEASE)
    val windowDragArea = remember(this) { windowDragAreaOf(this) }
    CompositionLocalProvider(
        LocalWindowDragArea provides windowDragArea,
        LocalCurrentAccountPlatform provides currentAccountPlatform,
        LocalDesktopNavigator provides navigator,
        LocalPlayerLayouts provides pluginLayouts.specs,
        LocalPluginCards provides pluginCards,
        LocalPluginCommands provides deps.pluginCommands,
        LocalSongQualityCache provides deps.songQuality,
        LocalSongAvailabilityCache provides deps.songAvailability,
        LocalDownloadedQualities provides deps.downloadedQualities,
        LocalListenTogetherViewModel provides deps.listenTogether,
        LocalCoverColorMemory provides deps.coverColorMemory,
        LocalAlwaysShowLikedBadge provides alwaysShowLikedBadge,
        LocalShowSongVipBadge provides showSongVipBadge,
        LocalShowSongTranslation provides showSongTranslation,
        LocalDesktopPreferences provides deps.desktopPreferences
    ) {
        val scope = rememberCoroutineScope()
        val clipboardCheckJob = remember { JobRef() }
        fun checkClipboardOnFocus() {
            clipboardCheckJob.value?.cancel()
            clipboardCheckJob.value = scope.launch {
                if (!deps.settingsPreferences.clipboardLinkEnabled.first()) return@launch
                val text = withContext(Dispatchers.IO) { readTextFromClipboard() }
                if (text.isBlank()) return@launch
                if (deps.songLinkRequests.isRecentlyHandled(text)) return@launch
                val lastHandled = deps.settingsPreferences.lastHandledClipboardLink.first()
                if (text == lastHandled) return@launch
                val direct = NeteaseLink.target(text)
                if (direct != null) {
                    deps.settingsPreferences.setLastHandledClipboardLink(text)
                    deps.songLinkRequests.offerClipboard(ClipboardLink(direct, text))
                    return@launch
                }
                val shortLink = NeteaseLink.shortLink(text) ?: return@launch
                val resolved = NeteaseLink.resolve(shortLink) ?: return@launch
                deps.settingsPreferences.setLastHandledClipboardLink(text)
                deps.songLinkRequests.offerClipboard(ClipboardLink(resolved, text))
            }
        }
        DisposableEffect(deps) {
            registerClipboardCopyObserver { text ->
                if (NeteaseLink.containsRecognizableLink(text)) {
                    deps.songLinkRequests.markSelfHandled(text)
                    scope.launch { deps.settingsPreferences.setLastHandledClipboardLink(text) }
                }
            }
            onDispose { registerClipboardCopyObserver(null) }
        }
        DisposableEffect(window, deps) {
            val listener = object : WindowAdapter() {
                override fun windowGainedFocus(e: WindowEvent?) {
                    checkClipboardOnFocus()
                }
            }
            window.addWindowFocusListener(listener)
            onDispose { window.removeWindowFocusListener(listener) }
        }
        LaunchedEffect(deps) { checkClipboardOnFocus() }

        LaunchedEffect(deps) {
            deps.songLinkRequests.pendingTarget.filterNotNull().collect { target ->
                deps.songLinkRequests.consume()
                when (target) {
                    is SongLinkTarget.Playlist -> {
                        lyricsView.close()
                        if (target.isAlbum) navigator.openAlbum(target.id, "") else navigator.openPlaylist(target.id, "")
                    }
                    is SongLinkTarget.Artist -> {
                        lyricsView.close()
                        navigator.openArtist(target.id, "")
                    }
                    is SongLinkTarget.Song -> {
                        val track = deps.playbackRepository.getSongDetail(target.id).firstOrNull()?.getOrNull()
                        if (track == null) {
                            state.showMessage(AppI18n.current.common.songUnavailable)
                            return@collect
                        }
                        controller.playLinkTrack(track, AppI18n.current.common.linkSourceLabel)
                    }
                    is SongLinkTarget.ExternalSong -> {
                        val item = deps.linkPreviewResolver.resolve(target)?.queueItem ?: target.toFallbackQueueItem()
                        if (item == null) {
                            state.showMessage(AppI18n.current.common.unsupportedOrExpiredLink)
                            return@collect
                        }
                        controller.playLinkQueueItem(item, AppI18n.current.common.linkSourceLabel)
                    }
                    is SongLinkTarget.ExternalCollection -> {
                        lyricsView.close()
                        navigator.openExternalCollection(target)
                    }
                }
            }
        }
        LaunchedEffect(deps) { deps.pluginCommands.notices.messages.collect { currentNavigator.showMessage(it) } }
        LaunchedEffect(deps) {
            deps.pluginCommands.content.opens.collect { state.navigate(DesktopRoute.Playlist(it.id, it.title)) }
        }
        LaunchedEffect(deps) {
            deps.pluginCommands.links.opens.collect {
                if (!openInBrowser(it)) currentNavigator.showMessage(AppI18n.current.common.cannotOpenBrowser)
            }
        }
        PluginConfirmDialog(deps.pluginCommands.confirmations)
        val titleBarBounds = remember { RectRef() }
        val titleBarVisible = lyricsView.shouldShowTitleBar
        LaunchedEffect(titleBarVisible) {
            if (!titleBarVisible) state.titleBarEditMode = false
        }
        Box(
            Modifier.fillMaxSize().skinBackdropRoot(DesktopColors.WindowBackground)
                .onPointerEvent(PointerEventType.Enter) { lyricsView.pointerInWindow = true }
                .onPointerEvent(PointerEventType.Exit) { lyricsView.pointerInWindow = false }
                // 点到搜索下拉之外就收起它；鼠标侧键与浏览器一致：后退键返回，前进键前进；不消费事件，子组件照常响应
                .onPointerEvent(PointerEventType.Press, PointerEventPass.Initial) { event ->
                    if (state.coverPreview != null) return@onPointerEvent
                    val pos = event.changes.firstOrNull()?.position
                    pos?.let(searchDropdown::onWindowPress)
                    if (state.titleBarEditMode && !event.buttons.isSecondaryPressed && pos != null && !titleBarBounds.value.contains(pos)) {
                        state.titleBarEditMode = false
                    }
                    when (event.awtEventOrNull?.button) {
                        MOUSE_BUTTON_BACK -> state.navigateBack()
                        MOUSE_BUTTON_FORWARD -> state.navigateForward()
                    }
                }
                // Esc 先让输入框放弃焦点，窗口级快捷键随即恢复；同时收起剪贴板浮动条
                .onPreviewKeyEvent { event ->
                    if (event.type == KeyEventType.KeyDown && event.key == Key.Escape) {
                        if (state.titleBarEditMode) {
                            state.titleBarEditMode = false
                            return@onPreviewKeyEvent true
                        }
                        searchDropdown.close()
                        focusManager.clearFocus()
                        deps.songLinkRequests.dismissClipboard()
                    }
                    false
                }
        ) {
            if (onboardingScreen == OnboardingScreenState.SHOWN) {
                val appLanguage by deps.commonSettingsViewModel.appLanguage.collectAsState()
                val qqPlatformEnabled by deps.commonSettingsViewModel.qqPlatformEnabled.collectAsState()
                OnboardingScreen(
                    coverUrls = onboardingCovers,
                    isMaximized = isMaximized,
                    qqPlatformEnabled = qqPlatformEnabled,
                    onLoginNetease = {
                        state.loginAddAccount = false
                        state.showLogin = true
                    },
                    onLoginKugou = {
                        state.platformLoginAddAccount = false
                        state.platformLoginDialog = MusicPlatform.KUGOU
                    },
                    onLoginQq = {
                        state.platformLoginAddAccount = false
                        state.platformLoginDialog = MusicPlatform.QQ
                    },
                    onEnterLocal = {
                        appScope.launch {
                            deps.accountSwitcher.enterLocalMode()
                            deps.userPreferences.setOnboardingCompleted()
                        }
                    },
                    onMinimize = {
                        if (!windowEffects.minimize(window)) {
                            windowState.isMinimized = true
                        }
                    },
                    onToggleMaximize = {
                        if (!windowEffects.toggleMaximize(window)) {
                            windowState.placement = if (isMaximized) WindowPlacement.Floating else WindowPlacement.Maximized
                        }
                    },
                    onClose = onClose,
                    hideWindowControls = useSystemTitleBar,
                    appLanguage = appLanguage,
                    onLanguageChange = deps.commonSettingsViewModel::setAppLanguage
                )
            } else if (onboardingScreen == OnboardingScreenState.HIDDEN) {
                DragBadgeOverlayHost(Modifier.fillMaxSize()) {
                    Column(Modifier.fillMaxSize()) {
                        // 主页直接全屏、歌词页全屏或歌词沉浸态时收起自绘标题栏；歌词页切入全屏后收起歌词时恢复顶栏
                        AnimatedVisibility(
                            visible = titleBarVisible,
                            enter = uiEnter(ChromeEnter),
                            exit = uiExit(ChromeExit)
                        ) {
                            AppTitleBar(
                                state = state,
                                deps = deps,
                                windowState = windowState,
                                fullscreen = fullscreen,
                                userProfile = userProfile,
                                searchFocusRequests = searchFocusRequests,
                                dropdown = searchDropdown,
                                onTitleBarBoundsChange = { titleBarBounds.value = it },
                                onClose = onClose,
                                hideWindowControls = useSystemTitleBar
                            )
                        }
                        Workspace(state, deps, frameHost, audioOutput, hasNowPlaying = hasNowPlaying, isFullscreen, Modifier.weight(1f))
                        AnimatedVisibility(
                            visible = !lyricsView.isImmersive,
                            enter = uiEnter(ChromeEnter),
                            exit = uiExit(ChromeExit)
                        ) {
                            AppPlayerBar(state, deps, audioOutput, fullscreen, onEnterMiniPlayer)
                        }
                    }
                    DesktopSearchDropdownHost(
                        dropdown = searchDropdown,
                        state = state,
                        deps = deps,
                        isLocalMode = currentAccountPlatform == MusicPlatform.LOCAL
                    )
                }
            }
            DesktopCoverPreviewHost(state)
            Column(
                modifier = Modifier.align(Alignment.BottomCenter).padding(bottom = 96.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                DesktopClipboardLinkBanner(state, deps, lyricsView, scope)
                DesktopCollectPromptHost(state, deps, scope)
                SnackbarHost(snackbarHostState) { data ->
                    Snackbar(data, containerColor = DesktopColors.PopupSurface, contentColor = DesktopColors.TextPrimary)
                }
            }
            WindowResizeHandles(enabled = !useSystemTitleBar && !isMaximized && !isFullscreen)
        }
        // 弹窗内的歌曲菜单依赖导航器，须放在 Provider 内
        DesktopModalDialogsHost(state, deps)
    }

    DesktopUpdateDialogHost(state, deps)
    DesktopDecryptInstallDialogHost(deps, appScope)
    DesktopLoginDialogsHost(state, deps, appScope)
}

private class JobRef(var value: Job? = null)

private class RectRef(var value: Rect = Rect.Zero)

@Composable
private fun DesktopSearchDropdownHost(
    dropdown: SearchDropdownState,
    state: DesktopAppState,
    deps: DesktopAppDependencies,
    isLocalMode: Boolean
) {
    // 仅在线模式且搜索框聚焦时挂载下拉层，避免首帧触发 SearchViewModel 初始化并阻止本地模式弹出在线联想
    if (!dropdown.focused || isLocalMode) {
        SideEffect {
            dropdown.visible = false
            dropdown.pointerInPanel = false
        }
        return
    }
    SearchDropdown(dropdown, deps.searchViewModel) { keyword ->
        state.navigate(DesktopRoute.Search)
        deps.searchViewModel.searchWithKeyword(keyword)
    }
}

@Composable
private fun DesktopCoverPreviewHost(state: DesktopAppState) {
    CoverPreviewOverlay(
        request = state.coverPreview,
        onDismiss = { state.coverPreview = null },
        onMessage = state::showMessage
    )
}

@Composable
private fun DesktopClipboardLinkBanner(
    state: DesktopAppState,
    deps: DesktopAppDependencies,
    lyricsView: LyricsViewState,
    scope: CoroutineScope
) {
    val controller = deps.playbackController
    val navigator = LocalDesktopNavigator.current
    val clipboardLink by deps.songLinkRequests.pendingClipboard.collectAsState()
    var clipboardPreviewState by remember { mutableStateOf<LinkPreviewState>(LinkPreviewState.Loading) }
    LaunchedEffect(clipboardLink) {
        val current = clipboardLink ?: return@LaunchedEffect
        clipboardPreviewState = LinkPreviewState.Loading
        val preview = deps.linkPreviewResolver.resolve(current.target)
        clipboardPreviewState = if (preview != null) LinkPreviewState.Ready(preview) else LinkPreviewState.Failed
    }
    ClipboardLinkBanner(
        link = clipboardLink,
        previewState = clipboardPreviewState,
        onPrimaryAction = {
            val current = deps.songLinkRequests.takeClipboard() ?: return@ClipboardLinkBanner
            val readyPreview = (clipboardPreviewState as? LinkPreviewState.Ready)?.preview
            when (val target = current.target) {
                is SongLinkTarget.Song -> {
                    val readyTrack = readyPreview?.track
                    if (readyTrack != null) {
                        controller.playLinkTrack(readyTrack, AppI18n.current.common.linkSourceLabel)
                    } else {
                        deps.songLinkRequests.request(target)
                    }
                }
                is SongLinkTarget.ExternalSong -> {
                    val item = readyPreview?.queueItem
                        ?: if (clipboardPreviewState is LinkPreviewState.Loading) null else target.toFallbackQueueItem()
                    if (item != null) {
                        controller.playLinkQueueItem(item, AppI18n.current.common.linkSourceLabel)
                    } else {
                        deps.songLinkRequests.request(target)
                    }
                }
                is SongLinkTarget.Playlist -> {
                    lyricsView.close()
                    val title = readyPreview?.title.orEmpty()
                    if (target.isAlbum) navigator.openAlbum(target.id, title) else navigator.openPlaylist(target.id, title)
                }
                is SongLinkTarget.Artist -> {
                    lyricsView.close()
                    navigator.openArtist(target.id, readyPreview?.title.orEmpty())
                }
                is SongLinkTarget.ExternalCollection -> {
                    lyricsView.close()
                    navigator.openExternalCollection(target)
                }
            }
        },
        onEnqueueNext = {
            val current = deps.songLinkRequests.takeClipboard() ?: return@ClipboardLinkBanner
            val readyPreview = (clipboardPreviewState as? LinkPreviewState.Ready)?.preview
            when (val target = current.target) {
                is SongLinkTarget.Song -> {
                    val readyTrack = readyPreview?.track
                    if (readyTrack != null) {
                        controller.enqueueLinkTrackNext(readyTrack)
                        state.showMessage(AppI18n.current.playlist.toastAddedToPlayNext)
                    } else {
                        scope.launch {
                            val track = deps.playbackRepository.getSongDetail(target.id).firstOrNull()?.getOrNull()
                            if (track != null) {
                                controller.enqueueLinkTrackNext(track)
                                state.showMessage(AppI18n.current.playlist.toastAddedToPlayNext)
                            } else {
                                state.showMessage(AppI18n.current.common.songUnavailable)
                            }
                        }
                    }
                }
                is SongLinkTarget.ExternalSong -> {
                    val readyItem = readyPreview?.queueItem
                    if (readyItem != null) {
                        controller.enqueueLinkQueueItemNext(readyItem)
                        state.showMessage(AppI18n.current.playlist.toastAddedToPlayNext)
                    } else {
                        scope.launch {
                            val item = deps.linkPreviewResolver.resolve(target)?.queueItem ?: target.toFallbackQueueItem()
                            if (item != null) {
                                controller.enqueueLinkQueueItemNext(item)
                                state.showMessage(AppI18n.current.playlist.toastAddedToPlayNext)
                            } else {
                                state.showMessage(AppI18n.current.common.songUnavailable)
                            }
                        }
                    }
                }
                else -> Unit
            }
        },
        onDismiss = { deps.songLinkRequests.dismissClipboard() }
    )
}

@Composable
private fun DesktopCollectPromptHost(
    state: DesktopAppState,
    deps: DesktopAppDependencies,
    scope: CoroutineScope
) {
    val currentAccountPlatform = LocalCurrentAccountPlatform.current
    val libraryUiState by deps.libraryViewModel.uiState.collectAsState()
    val collectState by deps.songActions.collect.state.collectAsState()
    val collectPromptEvents = remember(deps, state) {
        merge(
            deps.playerViewModel.collectPromptEvent,
            deps.homeViewModel.collectPromptEvent,
            deps.songActions.collect.collectPromptEvent,
            state.collectPromptEvents
        )
    }
    val likedCoverUrl = (libraryUiState as? LibraryUiState.Success)
        ?.allItems
        ?.filter { it.isLikedSongs }
        ?.let { liked -> liked.firstOrNull { it.platform == currentAccountPlatform } ?: liked.firstOrNull() }
        ?.coverUrl
        .orEmpty()
    CollectPromptHost(
        promptEvents = collectPromptEvents,
        likedCoverUrl = likedCoverUrl,
        collectState = collectState,
        onPrepareCollect = { songId ->
            scope.launch {
                deps.songActions.collect.prepare(
                    songId = songId,
                    likedSongIds = deps.songActions.likes.likedSongIds.value,
                    onToast = { state.showMessage(it) }
                )
            }
        },
        onSaveCollect = { songId, items ->
            scope.launch {
                deps.songActions.collect.save(
                    songId = songId,
                    items = items,
                    likedSongIds = deps.songActions.likes.likedSongIds.value,
                    onToast = { state.showMessage(it) },
                    onLikedChanged = { deps.songActions.likes.syncLikedSongIds(it) }
                )
            }
        },
        onCreateAndAdd = { name, songId ->
            scope.launch {
                deps.songActions.collect.createAndAdd(
                    name = name,
                    songId = songId,
                    likedSongIds = deps.songActions.likes.likedSongIds.value,
                    onToast = { state.showMessage(it) }
                )
            }
        }
    )
}

@Composable
private fun DesktopModalDialogsHost(state: DesktopAppState, deps: DesktopAppDependencies) {
    if (state.showRecognition) {
        RecognitionDialog(
            recognition = deps.recognition,
            controller = deps.playbackController,
            songActions = deps.songActions,
            onDismiss = { state.showRecognition = false }
        )
    }
    state.collectionShareTarget?.let { info ->
        CollectionShareCardDialog(
            info = info,
            settingsPreferences = deps.settingsPreferences,
            songLinkRequests = deps.songLinkRequests,
            onDismiss = { state.collectionShareTarget = null }
        )
    }
    state.shareCardTarget?.let { target ->
        ShareCardDialog(
            initialKind = target.kind,
            targetSong = target.song,
            controller = deps.playbackController,
            playerViewModel = deps.playerViewModel,
            lyricsResolver = deps.lyricsResolver,
            pageViewModels = deps.pageViewModels,
            settingsPreferences = deps.settingsPreferences,
            songLinkRequests = deps.songLinkRequests,
            onDismiss = { state.shareCardTarget = null }
        )
    }
}

@Composable
private fun DesktopUpdateDialogHost(state: DesktopAppState, deps: DesktopAppDependencies) {
    val availableUpdate by deps.updateChecker.availableUpdate.collectAsState()
    val isUpdateDialogVisible by deps.updateChecker.isDialogVisible.collectAsState()
    availableUpdate?.takeIf { isUpdateDialogVisible }?.let { info ->
        UpdateDialog(
            info = info,
            onDismiss = deps.updateChecker::dismiss,
            onHide = deps.updateChecker::hideDialog,
            onIgnore = deps.updateChecker::ignoreCurrentVersion,
            onMessage = state::showMessage
        )
    }
}

@Composable
private fun DesktopDecryptInstallDialogHost(deps: DesktopAppDependencies, appScope: CoroutineScope) {
    val manager = remember {
        runCatching {
            KoinPlatform.getKoin().getOrNull<DesktopEncryptedAudioComponentManager>()
        }.getOrNull()
    } ?: return
    val prompt by deps.playbackController.decryptInstallPrompt.collectAsState()
    val currentPrompt = prompt ?: return
    val componentState by manager.state.collectAsState()
    val catalogInfo by manager.catalogInfo.collectAsState()
    var downloadJob by remember(currentPrompt) { mutableStateOf<Job?>(null) }

    LaunchedEffect(currentPrompt, manager) {
        if (manager.isPlatformSupported && catalogInfo.remoteSizeBytes == null && !catalogInfo.checking) {
            manager.refreshCatalog()
        }
    }

    val isDownloading = componentState is EncryptedAudioComponentState.Downloading
    val sizeText = catalogInfo.remoteSizeBytes?.takeIf { it > 0L }?.let(::formatEncryptedComponentSize)
    val errorText = (componentState as? EncryptedAudioComponentState.Failed)?.reason
    val startDownload: () -> Unit = {
        if (!isDownloading && manager.isPlatformSupported && downloadJob?.isActive != true) {
            downloadJob = appScope.launch {
                try {
                    if (manager.installOrUpdate()) {
                        deps.playbackController.replayAfterDecryptInstall()
                    }
                } finally {
                    downloadJob = null
                }
            }
        }
    }

    // 弹窗打开即自动触发一次下载，避免重组重复启动；不支持的平台按取消处理
    LaunchedEffect(currentPrompt) {
        if (manager.isPlatformSupported) {
            startDownload()
        } else {
            deps.playbackController.dismissDecryptInstallPrompt()
        }
    }
    if (!manager.isPlatformSupported) return

    DesktopDialog(
        title = S.common.decryptDialogTitle,
        onDismiss = {
            if (!isDownloading) {
                downloadJob?.cancel()
                downloadJob = null
                deps.playbackController.dismissDecryptInstallPrompt()
            }
        },
        actions = {
            DialogButton(
                text = S.common.cancel,
                onClick = {
                    downloadJob?.cancel()
                    downloadJob = null
                    deps.playbackController.dismissDecryptInstallPrompt()
                }
            )
            if (errorText != null) {
                DialogButton(
                    text = S.desktop.encryptedAudioRetryButton,
                    primary = true,
                    enabled = manager.isPlatformSupported,
                    onClick = startDownload
                )
            }
        }
    ) {
        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Text(
                text = S.common.decryptDialogMessage(sizeText),
                color = DesktopColors.TextGray,
                fontSize = 13.sp,
                lineHeight = 19.sp
            )
            when (val current = componentState) {
                is EncryptedAudioComponentState.Downloading -> {
                    val progress = current.progress
                    val downloaded = formatEncryptedComponentSize(current.downloadedBytes)
                    if (progress != null && current.totalBytes > 0L) {
                        LinearProgressIndicator(
                            progress = { progress },
                            modifier = Modifier.fillMaxWidth()
                        )
                        Text(
                            text = S.desktop.encryptedAudioDownloading(
                                (progress * 100).toInt(),
                                downloaded,
                                formatEncryptedComponentSize(current.totalBytes)
                            ),
                            color = DesktopColors.TextGray,
                            fontSize = 12.sp
                        )
                    } else {
                        LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
                        Text(
                            text = if (current.downloadedBytes > 0L) {
                                S.desktop.encryptedAudioDownloadingIndeterminate(downloaded)
                            } else {
                                S.common.ffmpegConnecting
                            },
                            color = DesktopColors.TextGray,
                            fontSize = 12.sp
                        )
                    }
                }
                is EncryptedAudioComponentState.Failed -> {
                    Text(
                        text = current.reason,
                        color = DesktopColors.Error,
                        fontSize = 12.sp,
                        lineHeight = 18.sp
                    )
                }
                else -> Unit
            }
        }
    }
}

@Composable
private fun DesktopLoginDialogsHost(
    state: DesktopAppState,
    deps: DesktopAppDependencies,
    appScope: CoroutineScope
) {
    if (state.showLogin) {
        LoginDialog(
            viewModel = deps.loginViewModel,
            browserLocator = deps.browserLocator,
            onLoginSuccess = { cookies ->
                deps.homeViewModel.handleLoginSuccess(cookies)
                state.showLogin = false
                state.loginAddAccount = false
                appScope.launch { deps.userPreferences.setOnboardingCompleted() }
            },
            onDismiss = {
                state.showLogin = false
                state.loginAddAccount = false
            },
            addAccount = state.loginAddAccount
        )
    }

    state.platformLoginDialog?.let { platform ->
        val loginVm = remember(platform) { deps.platformLoginViewModel(platform) }
        PlatformLoginDialog(
            platform = platform,
            viewModel = loginVm,
            onLoginSuccess = { account ->
                state.platformLoginDialog = null
                state.platformLoginAddAccount = false
                appScope.launch { deps.userPreferences.setOnboardingCompleted() }
                val name = account.nickname.ifBlank { account.effectivePlatformUid }
                state.showMessage(PlatformMessages.platformLoggedInToast(platform, name))
            },
            onDismiss = {
                state.platformLoginDialog = null
                state.platformLoginAddAccount = false
            },
            addAccount = state.platformLoginAddAccount
        )
    }
}
