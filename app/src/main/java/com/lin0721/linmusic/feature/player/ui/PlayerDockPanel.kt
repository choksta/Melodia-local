package com.lin0721.linmusic.feature.player.ui

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.union
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.Dp
import com.lin0721.linmusic.core.player.NowPlaying
import com.lin0721.linmusic.core.ui.theme.LocalMelodiaNavigationBarConsumed
import com.lin0721.linmusic.core.ui.theme.LocalMelodiaStatusBarConsumed
import com.lin0721.linmusic.core.ui.theme.rememberMelodiaPlayerPanelWidth

// Expanded 断点下的播放器展开态：默认铺在固定宽度的常驻侧栏卡片里与内容区左右并排，
// 也可切换为铺满全屏的卡片（容器结构见 MelodiaApp.kt）。内容原样复用 FullPlayerScreen，onClose/onDragClose
// 改成收起面板回迷你播放条，不走手机端"关闭播放器+可能重新拉起"那套导航记账机制。
// 侧栏态卡片顶部已避开状态栏，底部仅在未延伸至手势条时避开导航栏
@Composable
fun PlayerDockPanel(
    currentTrack: NowPlaying?,
    isPlaying: Boolean,
    currentPositionProvider: () -> Long,
    duration: Long,
    onTogglePlay: () -> Unit,
    onSeek: (Long) -> Unit,
    onClose: () -> Unit,
    onDragClose: (Float, Float) -> Unit,
    onArtistClick: (Long) -> Unit,
    onAlbumClick: (Long) -> Unit,
    onKugouArtistClick: (String) -> Unit = {},
    onKugouAlbumClick: (String) -> Unit = {},
    onPlaylistClick: (Long) -> Unit = {},
    onPlaylistEntityClick: (String, Boolean) -> Unit = { _, _ -> },
    onRadioClick: (Long) -> Unit = {},
    onNavigateToProfile: (Long) -> Unit,
    isFullscreen: Boolean,
    onToggleFullscreen: () -> Unit,
    // 侧栏→全屏的铺开进度（0~1）与全屏卡片的最终宽度
    fullscreenProgress: () -> Float,
    fullscreenWidth: Dp,
    isPlayerVisible: Boolean = true,
    edgeToEdgeCards: Boolean = false,
    onLyricsFullScreenChange: (Boolean) -> Unit = {},
    onNavigateToPrivateChat: (Long) -> Unit = {},
    onOpenAiGuideSettings: () -> Unit = {}
) {
    if (currentTrack == null) return

    val panelWidth = rememberMelodiaPlayerPanelWidth()
    // 铺满后面板四周不再留边，状态栏与导航栏改由内容自己避让
    val isSpread by remember(isFullscreen) { derivedStateOf { isFullscreen && fullscreenProgress() >= 1f } }
    val consumedInsets = if (edgeToEdgeCards) {
        WindowInsets.statusBars
    } else {
        WindowInsets.statusBars.union(WindowInsets.navigationBars)
    }

    // 宽度由外层容器决定（侧栏宽或全屏宽）；侧栏态内容列按侧栏宽度排版，全屏排版的切换由 FullPlayerScreen 按铺开进度处理
    Box(
        modifier = Modifier
            .fillMaxSize()
            .then(if (isSpread) Modifier else Modifier.consumeWindowInsets(consumedInsets))
    ) {
        CompositionLocalProvider(
            LocalMelodiaStatusBarConsumed provides !isSpread,
            LocalMelodiaNavigationBarConsumed provides (!isSpread && !edgeToEdgeCards)
        ) {
            FullPlayerScreen(
                currentTrack = currentTrack,
                isPlaying = isPlaying,
                currentPositionProvider = currentPositionProvider,
                duration = duration,
                onTogglePlay = onTogglePlay,
                onSeek = onSeek,
                onClose = onClose,
                isPlayerOpen = true,
                isPlayerVisible = isPlayerVisible,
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
                fitCoverAboveNavigationBar = edgeToEdgeCards,
                fitCoverToViewport = true,
                contentMaxWidth = panelWidth,
                onToggleSidebarFullscreen = onToggleFullscreen,
                isSidebarFullscreen = isFullscreen,
                sidebarFullscreenProgress = fullscreenProgress,
                fullscreenContentWidth = fullscreenWidth,
                onLyricsFullScreenChange = onLyricsFullScreenChange
            )
        }
    }
}
