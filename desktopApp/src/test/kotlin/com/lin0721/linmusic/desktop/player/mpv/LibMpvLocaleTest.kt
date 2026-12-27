package com.lin0721.linmusic.desktop.player.mpv

import java.awt.Desktop
import org.junit.Assert.assertEquals
import org.junit.Assume.assumeNoException
import org.junit.Assume.assumeTrue
import org.junit.Test

class LibMpvLocaleTest {

    private val listener = object : MpvEngine.Listener {
        override fun onPositionChanged(positionMs: Long) = Unit
        override fun onDurationChanged(durationMs: Long) = Unit
        override fun onPauseChanged(paused: Boolean) = Unit
        override fun onFileLoaded() = Unit
        override fun onEnded(isError: Boolean) = Unit
    }

    // 仅在系统语言非 C 且有图形环境时才能覆盖到 locale 被重置的情况
    @Test
    fun engineKeepsWorkingAfterDesktopInitialized() {
        assumeTrue(System.getProperty("os.name").orEmpty().startsWith("Linux", ignoreCase = true))
        val mpv = try {
            LibMpv.load()
        } catch (e: UnsatisfiedLinkError) {
            assumeNoException("缺少 libmpv.so.2", e)
            return
        }

        Desktop.isDesktopSupported()

        val engine = MpvEngine.createWith(listener, mapOf("ao" to "null"), mpv)
        try {
            engine.setVolume(63.011)
            assertEquals(63.011, engine.volume() ?: -1.0, 0.001)
        } finally {
            engine.release()
        }
    }
}
