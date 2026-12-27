package com.lin0721.linmusic.desktop.app

import com.lin0721.linmusic.core.AppEnvironment
import com.lin0721.linmusic.core.i18n.AppI18n
import com.lin0721.linmusic.core.log.AppLogger
import java.awt.Font
import java.awt.GraphicsEnvironment
import java.io.File
import javax.swing.JOptionPane
import javax.swing.SwingUtilities
import javax.swing.UIManager
import javax.swing.plaf.FontUIResource

private const val TAG = "RenderBackend"
private const val RENDER_API_PROPERTY = "skiko.renderApi"
private const val RENDER_API_ENV = "SKIKO_RENDER_API"
private const val MACOS_LIVE_RESIZE_PROPERTY = "skiko.rendering.macos.metalSynchronousLiveResize"
private const val WINDOWS_LIVE_RESIZE_PROPERTY = "skiko.rendering.windows.direct3DSynchronousLiveResize"
private const val GPU_CACHE_PROPERTY = "skiko.gpu.resourceCacheLimit"
private const val GPU_CACHE_MIN_MB = 64L
private const val GPU_CACHE_MAX_MB = 256L
private const val GPU_CACHE_BASE_PIXELS = 1920L * 1080
private const val SESSION_MARKER = "render_session.marker"
// gradle run 被 IDE 直接结束时不会走退出流程，与安装版分开记录
private const val DEBUG_SESSION_MARKER = "render_session_debug.marker"
private const val MARKER_SEPARATOR = "|"
private const val DIRECT3D_API = "DIRECT3D"
private const val OPENGL_API = "OPENGL"
// 旧版标记记录的是设置值，AUTO 在 Windows 上即 Direct3D、在 Linux 上即 OpenGL
private const val AUTO_API = "AUTO"

// 渲染后端；AUTO 交给 Skiko 按平台选择，其余取值即 skiko.renderApi
enum class RenderBackend(val skikoApi: String?) {
    AUTO(null),
    DIRECT3D(DIRECT3D_API),
    OPENGL(OPENGL_API),
    SOFTWARE("SOFTWARE");

    companion object {
        fun fromName(name: String?): RenderBackend = entries.firstOrNull { it.name == name } ?: AUTO
    }
}

// 按平台返回可用后端；非 Windows 平台隐藏 DirectX
fun availableRenderBackends(osName: String = System.getProperty("os.name").orEmpty()): List<RenderBackend> =
    if (osName.startsWith("Windows", ignoreCase = true)) {
        RenderBackend.entries
    } else {
        RenderBackend.entries.filter { it != RenderBackend.DIRECT3D }
    }

// 须在创建任何窗口前调用；环境变量优先级高于系统属性，留作显卡异常打不开设置页时的兜底
fun applyRenderBackend(backend: RenderBackend) {
    applySynchronousLiveResize()
    applyGpuCacheLimit()
    val override = System.getenv(RENDER_API_ENV)
    if (!override.isNullOrBlank()) {
        AppLogger.i(TAG, "环境变量 $RENDER_API_ENV=$override 生效，忽略设置项 ${backend.name}")
        return
    }
    backend.skikoApi?.let { System.setProperty(RENDER_API_PROPERTY, it) }
    AppLogger.i(TAG, "渲染方式设置=${backend.name}")
}

// 仅在未通过 -D 显式指定时开启窗口同步缩放
internal fun applySynchronousLiveResize(
    osName: String = System.getProperty("os.name").orEmpty(),
    getProperty: (String) -> String? = System::getProperty,
    setProperty: (String, String) -> Unit = { key, value -> System.setProperty(key, value) }
) {
    val property = when {
        osName.startsWith("Mac", ignoreCase = true) -> MACOS_LIVE_RESIZE_PROPERTY
        osName.startsWith("Windows", ignoreCase = true) -> WINDOWS_LIVE_RESIZE_PROPERTY
        else -> return
    }
    if (getProperty(property) == null) {
        setProperty(property, "true")
    }
}

// 实测 NVIDIA 驱动占用的进程内存随显卡里缓存的封面增长，不限制时可多出近 200MB；
// 上限按最大屏幕的像素数放宽，4K 屏固定 64MB 会反复上传封面，滚动帧率减半
internal fun applyGpuCacheLimit(
    osName: String = System.getProperty("os.name").orEmpty(),
    screenPixels: () -> Long? = ::largestScreenPixels,
    getProperty: (String) -> String? = System::getProperty,
    setProperty: (String, String) -> Unit = { key, value -> System.setProperty(key, value) }
) {
    if (!osName.startsWith("Linux", ignoreCase = true) || getProperty(GPU_CACHE_PROPERTY) != null) return
    val pixels = screenPixels()?.takeIf { it > 0 } ?: return
    val limitMb = (GPU_CACHE_MIN_MB * pixels / GPU_CACHE_BASE_PIXELS).coerceIn(GPU_CACHE_MIN_MB, GPU_CACHE_MAX_MB)
    setProperty(GPU_CACHE_PROPERTY, "${limitMb}M")
}

private fun largestScreenPixels(): Long? = runCatching {
    GraphicsEnvironment.getLocalGraphicsEnvironment().screenDevices.maxOfOrNull { device ->
        val config = device.defaultConfiguration
        val scale = config.defaultTransform
        (config.bounds.width * scale.scaleX * config.bounds.height * scale.scaleY).toLong()
    }
}.onFailure { AppLogger.w(TAG, "读取屏幕尺寸失败，不限制显卡资源缓存", it) }.getOrNull()

// Direct3D 绘制路径重建交换链时不检查 D3D12 的创建结果（skiko makeDirectXSurface 直接解引用
// 失败后仍为空的 COM 接口），窗口缩放或显示器变化时可能整进程崩在 native 代码里，JVM 捕获不到，
// 日志都来不及落盘。崩过一次就再进不去设置页，所以用上次会话遗留的标记判断是否异常退出。
// 标记记录实际生效的后端，只有上次确实跑在 Direct3D 上才询问是否改用 OpenGL。
// 标记由关闭钩子删除：native 崩溃不会执行钩子，其余有序退出都会清掉标记。
internal class RenderSession(
    private val marker: File,
    private val envOverride: String?,
    private val isWindows: Boolean,
    private val isLinux: Boolean = false
) {

    fun begin(
        requested: RenderBackend,
        confirmFallback: () -> Boolean,
        persist: (RenderBackend) -> Unit
    ): RenderBackend {
        val previous = readPrevious()
        var chosen = requested
        if (previous != null) {
            AppLogger.w(TAG, "上次启动（渲染方式=$previous）未正常退出")
            val fallbackTarget = fallbackTargetFor(previous, effectiveApi(requested))
            // 环境变量强制指定时改设置也无效
            if (envOverride.isNullOrBlank() && fallbackTarget != null) {
                val accepted = runCatching(confirmFallback)
                    .onFailure { AppLogger.w(TAG, "询问是否改用 ${fallbackTarget.name} 失败", it) }
                    .getOrDefault(false)
                if (accepted) {
                    AppLogger.w(TAG, "$previous 异常退出后用户选择改用 ${fallbackTarget.name} 渲染")
                    runCatching { persist(fallbackTarget) }
                        .onFailure { AppLogger.w(TAG, "保存降级后的渲染方式失败", it) }
                    chosen = fallbackTarget
                } else {
                    AppLogger.i(TAG, "用户选择继续使用 ${requested.name}")
                }
            }
        }
        marker.parentFile?.mkdirs()
        // 先写标记再创建窗口：若本次在首帧就崩掉，标记会留到下次启动
        runCatching { marker.writeText("${effectiveApi(chosen)}$MARKER_SEPARATOR${System.currentTimeMillis()}") }
            .onFailure { AppLogger.w(TAG, "写入渲染会话标记失败，异常退出将无法检测", it) }
        return chosen
    }

    fun end() {
        runCatching { marker.delete() }
    }

    internal fun effectiveApi(backend: RenderBackend): String =
        envOverride?.trim()?.takeIf { it.isNotEmpty() }?.uppercase()
            ?: backend.skikoApi
            ?: when {
                isWindows -> DIRECT3D_API
                isLinux -> OPENGL_API
                else -> AUTO_API
            }

    private fun fallbackTargetFor(previous: String, currentApi: String): RenderBackend? = when {
        previous == DIRECT3D_API && currentApi == DIRECT3D_API -> RenderBackend.OPENGL
        isLinux && previous == OPENGL_API && currentApi == OPENGL_API -> RenderBackend.SOFTWARE
        else -> null
    }

    private fun readPrevious(): String? {
        val raw = runCatching {
            marker.takeIf { it.isFile }?.readText()?.substringBefore(MARKER_SEPARATOR)?.trim()
        }.getOrNull()?.takeIf { it.isNotEmpty() } ?: return null
        return when {
            raw == AUTO_API && isWindows -> DIRECT3D_API
            raw == AUTO_API && isLinux -> OPENGL_API
            else -> raw
        }
    }
}

object RenderSessionGuard {
    private val session by lazy {
        val name = if (AppEnvironment.isDebug) DEBUG_SESSION_MARKER else SESSION_MARKER
        val osName = System.getProperty("os.name").orEmpty()
        RenderSession(
            marker = File(DesktopPaths.dataDir, name),
            envOverride = System.getenv(RENDER_API_ENV),
            isWindows = osName.startsWith("Windows", ignoreCase = true),
            isLinux = osName.startsWith("Linux", ignoreCase = true)
        )
    }

    fun begin(
        requested: RenderBackend,
        confirmFallback: () -> Boolean,
        persist: (RenderBackend) -> Unit
    ): RenderBackend {
        val chosen = session.begin(requested, confirmFallback, persist)
        runCatching { Runtime.getRuntime().addShutdownHook(Thread(::end, "render-session-end")) }
            .onFailure { AppLogger.w(TAG, "注册渲染会话关闭钩子失败", it) }
        return chosen
    }

    fun end() {
        session.end()
    }

    fun effectiveApi(backend: RenderBackend): String = session.effectiveApi(backend)
}

// 首帧前就可能崩，不能等 Compose 窗口，用 Swing 对话框询问
fun confirmOpenGlFallback(): Boolean = confirmRenderFallback(
    optionText = { it.desktop.renderFallbackOptionOpenGl },
    messageText = { it.desktop.renderFallbackDialogMessage }
)

fun confirmSoftwareFallback(): Boolean = confirmRenderFallback(
    optionText = { it.desktop.renderFallbackOptionSoftware },
    messageText = { it.desktop.renderFallbackOpenGlDialogMessage }
)

private fun confirmRenderFallback(
    optionText: (com.lin0721.linmusic.core.i18n.MelodiaStrings) -> String,
    messageText: (com.lin0721.linmusic.core.i18n.MelodiaStrings) -> String
): Boolean {
    if (GraphicsEnvironment.isHeadless()) return false
    var accepted = false
    SwingUtilities.invokeAndWait {
        runCatching { UIManager.setLookAndFeel(UIManager.getSystemLookAndFeelClassName()) }
        val strings = AppI18n.current
        val options = arrayOf(
            optionText(strings),
            strings.desktop.renderFallbackOptionContinue
        )
        applyDialogFont(messageText(strings) + options.joinToString(""))
        val choice = JOptionPane.showOptionDialog(
            null,
            messageText(strings),
            strings.common.appName,
            JOptionPane.YES_NO_OPTION,
            JOptionPane.WARNING_MESSAGE,
            null,
            options,
            options[0]
        )
        accepted = choice == 0
    }
    return accepted
}

// Linux 下 Swing 逻辑字体常缺中文字形，换成能完整显示文案的字体
private fun applyDialogFont(sample: String) {
    val base = UIManager.getFont("OptionPane.messageFont") ?: UIManager.getFont("Label.font") ?: return
    if (base.canDisplayUpTo(sample) == -1) return
    val family = GraphicsEnvironment.getLocalGraphicsEnvironment().availableFontFamilyNames
        .sortedBy { name ->
            when {
                "Mono" in name -> 2
                "Sans" in name -> 0
                else -> 1
            }
        }
        .firstOrNull { Font(it, base.style, base.size).canDisplayUpTo(sample) == -1 }
        ?: return
    val font = FontUIResource(family, base.style, base.size)
    listOf("OptionPane.messageFont", "OptionPane.buttonFont", "Label.font", "Button.font").forEach { UIManager.put(it, font) }
}
