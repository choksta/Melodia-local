package com.lin0721.linmusic.desktop.platform

import com.lin0721.linmusic.core.player.PlaybackController
import com.lin0721.linmusic.feature.player.ui.PlayerViewModel
import com.lin0721.linmusic.feature.recognition.engine.AudioCapture
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.StateFlow
import java.awt.Point
import java.awt.Window
import java.io.File

internal val isMacOs: Boolean = System.getProperty("os.name").orEmpty().startsWith("Mac", ignoreCase = true)

// 系统媒体控制（系统播放卡片与媒体键）
interface MediaSessionService {

    val available: StateFlow<Boolean>

    // 无全局热键设置页的平台（如 macOS）由此声明需要单独展示“媒体键”开关
    val requiresStandaloneMediaKeyToggle: Boolean get() = false

    // 成功接管后返回 true，此时媒体键由系统卡片分发，无需再注册全局媒体键
    fun start(): Boolean

    fun setEnabled(value: Boolean)

    // 同步播放状态并响应系统卡片按钮，随调用方协程取消而结束
    suspend fun bind(controller: PlaybackController, playerViewModel: PlayerViewModel)

    fun shutdown()
}

// 任务栏预览小窗：有曲目时显示封面，并嵌入上一首/播放暂停/下一首按钮
interface TaskbarThumbnailService {

    // 须在窗口可显示之后调用；失败时后续调用均无效果
    fun attach(window: Window)

    // 同步播放状态并响应缩略图按钮，随调用方协程取消而结束
    suspend fun bind(controller: PlaybackController)

    fun detach()
}

interface GlobalHotkeyService {

    val isSupported: Boolean

    // 由系统弹窗统一管理绑定（如 Wayland Portal），设置页据此隐藏应用内录制
    val usesSystemConfiguration: Boolean get() = false

    // 在主线程回调
    var onAction: ((HotkeyAction) -> Unit)?

    // 注册失败（多为被其他程序占用）的自定义快捷键
    val failed: StateFlow<Set<HotkeyAction>>

    fun start()

    fun stop()

    fun apply(custom: Map<HotkeyAction, HotkeyCombo?>, mediaKeys: Boolean)

    // 录制新组合期间暂停，避免按键被已注册的热键拦截
    fun pause()

    fun resume()

    fun openSystemConfiguration() = Unit
}

// isEnabled 与 setEnabled 为阻塞调用，需在 IO 线程执行
interface AutoStartService {

    // 当前无法切换的原因；可切换时为 null
    val unavailableReason: String?

    fun isEnabled(): Boolean

    fun setEnabled(enabled: Boolean): Boolean
}

enum class WindowEdge { Left, Right, Top, Bottom, TopLeft, TopRight, BottomLeft, BottomRight }

// 无边框全屏前保存的物理矩形与最大化现场，退出时原样恢复
data class BorderlessFullscreenRestore(
    val x: Int,
    val y: Int,
    val width: Int,
    val height: Int,
    val wasMaximized: Boolean,
    val normalLeft: Int,
    val normalTop: Int,
    val normalRight: Int,
    val normalBottom: Int,
    val fullscreenX: Int = 0,
    val fullscreenY: Int = 0,
    val fullscreenWidth: Int = 0,
    val fullscreenHeight: Int = 0
)

// 无边框主窗口的系统外观，桌面歌词窗口的鼠标穿透，以及无边框窗口的拖动与缩放
interface WindowEffects {

    // 系统窗口控件连同其后间距所占的逻辑点宽度，不含左侧边距；0 表示无系统控件
    fun titleBarStartInset(): Float = 0f

    // 按标题栏左边距与高度（逻辑点）摆放系统窗口控件
    fun updateWindowButtonsLayout(startXPoints: Float, barHeightPoints: Float) = Unit

    // 让无边框窗口也有系统的最小化、还原动画
    fun install(window: Window)

    fun uninstall(window: Window)

    // 最大化时取消圆角与边框；borderRgb 为 0xRRGGBB
    fun applyFrame(window: Window, maximized: Boolean, borderRgb: Int)

    // 系统开启“窗口边框显示强调色”时返回 0xRRGGBB，否则为 null；阻塞调用
    fun systemBorderAccent(): Int?

    // 系统应用是否使用浅色主题，读取失败按深色；阻塞调用
    fun systemAppsUseLightTheme(): Boolean

    // 系统切换深浅色时回调，可能在任意线程；返回注销函数
    fun observeSystemTheme(onChanged: () -> Unit): () -> Unit

    val supportsClickThrough: Boolean

    fun setClickThrough(window: Window, enabled: Boolean)

    val supportsBorderlessFullscreen: Boolean

    // 铺满当前所在显示器；不支持或窗口尚未创建时返回 null
    fun enterBorderlessFullscreen(window: Window): BorderlessFullscreenRestore?

    fun exitBorderlessFullscreen(window: Window, restore: BorderlessFullscreenRestore)

    // 状态同步后重申全屏矩形，防止 AWT 异步还原尺寸覆盖原生位置
    fun reapplyBorderlessFullscreen(window: Window, restore: BorderlessFullscreenRestore) {
        enterBorderlessFullscreen(window)
    }

    // 交给系统的移动/缩放循环，跨缩放比例不同的显示器时由系统换算坐标；须在左键按住时调用，未接管返回 false
    fun beginSystemMove(window: Window): Boolean

    fun beginSystemResize(window: Window, edge: WindowEdge): Boolean

    // 接管交互式拖动/缩放（如 Hyprland 下不走 WM 接管循环时按指针位置更新）；不支持返回 null
    fun beginInteractiveMove(window: Window): NativeWindowGesture? = null

    fun beginInteractiveResize(window: Window, edge: WindowEdge): NativeWindowGesture? = null

    // 最小化、恢复置前与最大化切换；返回 true 表示已由平台接管，调用方无需再改 windowState
    fun minimize(window: Window): Boolean = false

    fun restoreWindow(window: Window): Boolean = false

    fun toggleMaximize(window: Window): Boolean = false

    fun setMaximized(window: Window, maximized: Boolean): Boolean = false

    // 原生侧缓存的真实窗口状态；不支持原生状态跟踪时返回 null
    fun isWindowMaximized(window: Window): Boolean? = null

    fun isWindowMinimized(window: Window): Boolean? = null

    // 窗口原生状态变化时回调；返回注销函数
    fun observeWindowState(window: Window, onChanged: () -> Unit): () -> Unit = {}

    // 光标的物理像素坐标，跨屏连续；不支持时为 null
    fun cursorPhysicalPosition(): Point?
}

// 交互式拖动或缩放会话，由指针手势循环驱动并在结束时清理
interface NativeWindowGesture {
    fun update(): Boolean
    fun finish() = Unit
}

// 网页登录需要一个支持远程调试协议的 Chromium 内核浏览器
fun interface BrowserLocator {
    fun findChromiumBrowser(): File?
}

// 单声道回环音频采样块
class LoopbackBlock(val samples: FloatArray, val sampleRate: Int)

// 显示器缩放补偿服务，修正 XWayland 混合缩放等场景下 AWT 报告的缩放比例失真
interface DisplayScaleService {

    fun compensationFor(window: Window): Float = 1f

    // 监听显示器配置变化，可能在任意线程回调；返回注销函数
    fun observe(onChanged: () -> Unit): () -> Unit = {}
}

// 系统音频回环采集，供识曲与频谱共用
interface LoopbackCaptureService {
    val isSupported: Boolean

    // 供识曲使用的默认输出设备采集，已降采样至目标采样率
    fun createRecognitionCapture(): AudioCapture

    // 供频谱使用的播放进程回环采样流
    fun playbackBlocks(): Flow<LoopbackBlock>
}
