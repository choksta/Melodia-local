package com.lin0721.linmusic.desktop.player.mpv

import com.sun.jna.Pointer
import java.io.File
import java.lang.reflect.Proxy
import java.util.concurrent.ConcurrentHashMap
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Test

private const val ERROR_OPTION_NOT_FOUND = -5

class MpvDiskCacheTest {

    private val cacheDir = File("audio-cache").absoluteFile

    private val listener = object : MpvEngine.Listener {
        override fun onPositionChanged(positionMs: Long) = Unit
        override fun onDurationChanged(durationMs: Long) = Unit
        override fun onPauseChanged(paused: Boolean) = Unit
        override fun onFileLoaded() = Unit
        override fun onEnded(isError: Boolean) = Unit
    }

    // 返回引擎初始化时被 mpv 接受的选项
    private fun acceptedOptions(diskCacheDir: File?, unknownOptions: Set<String>): Map<String, String> {
        val accepted = ConcurrentHashMap<String, String>()
        val mpv = Proxy.newProxyInstance(LibMpv::class.java.classLoader, arrayOf(LibMpv::class.java)) { _, method, args ->
            when (method.name) {
                "mpv_create" -> Pointer(1L)
                "mpv_set_option_string" -> {
                    val name = args[1] as String
                    if (name in unknownOptions) {
                        ERROR_OPTION_NOT_FOUND
                    } else {
                        accepted[name] = args[2] as String
                        0
                    }
                }
                "mpv_wait_event" -> {
                    Thread.sleep(5)
                    null
                }
                else -> if (method.returnType == Int::class.javaPrimitiveType) 0 else null
            }
        } as LibMpv
        MpvEngine.createWith(listener, emptyMap(), mpv, diskCacheDir).release()
        return accepted
    }

    @Test
    fun currentMpvUsesNewDirectoryOption() {
        val options = acceptedOptions(cacheDir, unknownOptions = setOf("cache-dir"))

        assertEquals(cacheDir.path, options["demuxer-cache-dir"])
        assertEquals("yes", options["cache-on-disk"])
        assertEquals("900", options["cache-secs"])
    }

    @Test
    fun olderMpvFallsBackToOldDirectoryOption() {
        val options = acceptedOptions(cacheDir, unknownOptions = setOf("demuxer-cache-dir"))

        assertEquals(cacheDir.path, options["cache-dir"])
        assertEquals("yes", options["cache-on-disk"])
    }

    @Test
    fun cacheStaysInMemoryWithoutUsableDirectory() {
        val unsupported = acceptedOptions(cacheDir, unknownOptions = setOf("demuxer-cache-dir", "cache-dir"))
        assertFalse("cache-on-disk" in unsupported)

        val notRequested = acceptedOptions(null, unknownOptions = emptySet())
        assertNull(notRequested["cache-on-disk"])
        assertNull(notRequested["cache-secs"])
    }
}
