package com.lin0721.linmusic.desktop.player

import com.lin0721.linmusic.core.player.PlaybackController
import com.lin0721.linmusic.core.player.QueueItem
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow

// 播放 QQ 歌曲但解密组件未安装时弹窗自动下载的上下文
data class DesktopDecryptInstallPrompt(
    val index: Int,
    val startPositionMs: Long,
    val mediaId: String
)

private val NoDecryptInstallPrompt: StateFlow<DesktopDecryptInstallPrompt?> = MutableStateFlow(null)

// 桌面播放器在通用播放接口之外的能力
interface DesktopPlaybackController : PlaybackController, AudioOutputControl {

    // 0 到 100
    val volume: StateFlow<Int>

    // 静音前的音量，取消静音时恢复到它
    val lastAudibleVolume: StateFlow<Int>

    fun setVolume(percent: Int)

    // 插到"下一首"并立即从指定位置播放，保留原队列
    override fun playNextNow(item: QueueItem, startPositionMs: Long)

    // 需要提示给用户的播放事件，如播放失败、输出设备断开
    val messages: Flow<String>

    // 播放组件不可用的原因；可用时为 null
    val unavailableReason: String?

    val decryptInstallPrompt: StateFlow<DesktopDecryptInstallPrompt?>
        get() = NoDecryptInstallPrompt

    fun replayAfterDecryptInstall() = Unit

    fun dismissDecryptInstallPrompt() = Unit

    // 退出前同步保存播放状态并释放播放内核
    fun release()
}
