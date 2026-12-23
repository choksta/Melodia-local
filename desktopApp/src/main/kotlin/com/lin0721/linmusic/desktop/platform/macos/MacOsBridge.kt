package com.lin0721.linmusic.desktop.platform.macos

import com.lin0721.linmusic.core.log.AppLogger
import com.sun.jna.Callback
import com.sun.jna.Library
import com.sun.jna.Native
import java.io.File

private const val TAG = "MacOsBridge"
private const val BRIDGE_LIB_NAME = "libmelodia_macos.dylib"

// 与 native-src/macos/MacOsBridge.m 中枚举保持一致
internal object MacOsMediaCommand {
    const val PLAY = 1
    const val PAUSE = 2
    const val TOGGLE = 3
    const val NEXT = 4
    const val PREVIOUS = 5
    const val SEEK = 6
}

// 签名对照 native-src/macos/MacOsBridge.m
@Suppress("FunctionName")
internal interface MacOsBridgeLibrary : Library {
    fun interface CommandHandler : Callback {
        fun invoke(command: Int, value: Long)
    }

    fun interface ThemeHandler : Callback {
        fun invoke()
    }

    fun media_update(
        handler: CommandHandler,
        title: String,
        artist: String,
        artwork: String,
        position: Long,
        duration: Long,
        playing: Int
    )

    fun media_clear()

    fun theme_observe(handler: ThemeHandler)

    fun theme_unobserve()

    fun window_buttons_layout(startX: Double, barHeight: Double)

    fun window_buttons_unobserve()
}

// 共享原生桥接库实例，由媒体会话与窗口效果共同复用，加载失败时安全降级为 null
internal object MacOsBridge {
    val library: MacOsBridgeLibrary? by lazy {
        val dir = System.getProperty("compose.application.resources.dir") ?: return@lazy null
        val file = File(dir, BRIDGE_LIB_NAME)
        if (!file.isFile) return@lazy null
        try {
            Native.load(
                file.absolutePath,
                MacOsBridgeLibrary::class.java,
                mapOf(Library.OPTION_STRING_ENCODING to "UTF-8")
            )
        } catch (e: LinkageError) {
            AppLogger.w(TAG, "macOS 原生桥接库加载失败", e)
            null
        }
    }
}
