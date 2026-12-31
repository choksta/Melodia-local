package com.lin0721.linmusic.feature.player.ui

import androidx.activity.compose.BackHandler
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue

// 播放页各弹窗、浮层的显示状态
@Stable
internal class FullPlayerOverlayState {
    var showQueueSheet by mutableStateOf(false)
    var showPersonalFmModeSheet by mutableStateOf(false)
    var showMoreOptionsSheet by mutableStateOf(false)
    // 音效调节弹层（本地定制）：从「更多」菜单进入
    var showAudioEffectSheet by mutableStateOf(false)
    var showShareCard by mutableStateOf(false)
    var showTimerSheet by mutableStateOf(false)
    var showCommentsSheet by mutableStateOf(false)
    var showCommentFloor by mutableStateOf(false)
    var showOutputDeviceSheet by mutableStateOf(false)
    var showDownloadQualitySheet by mutableStateOf(false)
    var showSpeedSheet by mutableStateOf(false)
    var showCardEditorSheet by mutableStateOf(false)
    var showLyricsSettingsSheet by mutableStateOf(false)
    var showQualityDetailSheet by mutableStateOf(false)
}

@Composable
internal fun FullPlayerSheetBackHandlers(overlays: FullPlayerOverlayState) {
    BackHandler(enabled = overlays.showOutputDeviceSheet) { overlays.showOutputDeviceSheet = false }
    BackHandler(enabled = overlays.showCardEditorSheet) { overlays.showCardEditorSheet = false }
    BackHandler(enabled = overlays.showDownloadQualitySheet) { overlays.showDownloadQualitySheet = false }
    BackHandler(enabled = overlays.showSpeedSheet) { overlays.showSpeedSheet = false }
    BackHandler(enabled = overlays.showPersonalFmModeSheet) { overlays.showPersonalFmModeSheet = false }
    BackHandler(enabled = overlays.showLyricsSettingsSheet) { overlays.showLyricsSettingsSheet = false }
    BackHandler(enabled = overlays.showQualityDetailSheet) { overlays.showQualityDetailSheet = false }
}
