package com.lin0721.linmusic.desktop.platform.macos

import com.lin0721.linmusic.desktop.platform.WindowEffects
import com.lin0721.linmusic.desktop.platform.fallback.NoopWindowEffects
import java.awt.Window
import javax.swing.JFrame

private const val MACOS_TRAFFIC_LIGHTS_INSET = 62f
private const val MACOS_DEFAULT_START_X = 8f
private const val MACOS_DEFAULT_TITLE_BAR_HEIGHT = 64f

internal class MacOsWindowEffects : WindowEffects by NoopWindowEffects() {

    private val themeLock = Any()
    // 须强引用 JNA 回调并在异步注销完成前保持存活，防止原生侧回调崩溃
    private var themeCallback: MacOsBridgeLibrary.ThemeHandler? = null
    private var themeObserved = false
    @Volatile
    private var themeChangeListener: (() -> Unit)? = null
    @Volatile
    private var titleBarInstalled = false
    @Volatile
    private var buttonsStartXPoints = MACOS_DEFAULT_START_X
    @Volatile
    private var titleBarHeightPoints = MACOS_DEFAULT_TITLE_BAR_HEIGHT

    override fun install(window: Window) {
        val frame = window as? JFrame ?: return
        frame.rootPane.apply {
            putClientProperty("apple.awt.fullWindowContent", true)
            putClientProperty("apple.awt.transparentTitleBar", true)
            putClientProperty("apple.awt.windowTitleVisible", false)
        }
        titleBarInstalled = true
        MacOsBridge.library?.window_buttons_layout(buttonsStartXPoints.toDouble(), titleBarHeightPoints.toDouble())
    }

    override fun uninstall(window: Window) {
        if (window !is JFrame) return
        titleBarInstalled = false
        MacOsBridge.library?.window_buttons_unobserve()
    }

    override fun titleBarStartInset(): Float = MACOS_TRAFFIC_LIGHTS_INSET

    override fun updateWindowButtonsLayout(startXPoints: Float, barHeightPoints: Float) {
        if (startXPoints < 0f || barHeightPoints <= 0f) return
        buttonsStartXPoints = startXPoints
        titleBarHeightPoints = barHeightPoints
        if (titleBarInstalled) {
            MacOsBridge.library?.window_buttons_layout(startXPoints.toDouble(), barHeightPoints.toDouble())
        }
    }

    override fun observeSystemTheme(onChanged: () -> Unit): () -> Unit {
        val lib = MacOsBridge.library ?: return {}
        synchronized(themeLock) {
            themeChangeListener = onChanged
            if (!themeObserved) {
                val callback = themeCallback ?: MacOsBridgeLibrary.ThemeHandler {
                    themeChangeListener?.invoke()
                }.also { themeCallback = it }
                themeObserved = true
                lib.theme_observe(callback)
            }
        }
        return {
            synchronized(themeLock) {
                if (themeChangeListener === onChanged) {
                    themeChangeListener = null
                    if (themeObserved) {
                        themeObserved = false
                        lib.theme_unobserve()
                    }
                }
            }
        }
    }

    // 浅色模式下 AppleInterfaceStyle 不存在
    override fun systemAppsUseLightTheme(): Boolean = runCatching {
        val process = ProcessBuilder("/usr/bin/defaults", "read", "-g", "AppleInterfaceStyle")
            .redirectError(ProcessBuilder.Redirect.DISCARD)
            .start()
        val style = process.inputStream.bufferedReader().use { it.readText().trim() }
        process.waitFor()
        !style.equals("Dark", ignoreCase = true)
    }.getOrDefault(false)
}
