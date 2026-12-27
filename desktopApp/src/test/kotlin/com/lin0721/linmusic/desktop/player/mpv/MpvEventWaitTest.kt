package com.lin0721.linmusic.desktop.player.mpv

import com.sun.jna.Memory
import com.sun.jna.Pointer
import java.lang.reflect.Proxy
import java.util.concurrent.LinkedBlockingQueue
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class MpvEventWaitTest {
    private val listener = object : MpvEngine.Listener {
        override fun onPositionChanged(positionMs: Long) = Unit
        override fun onDurationChanged(durationMs: Long) = Unit
        override fun onPauseChanged(paused: Boolean) = Unit
        override fun onFileLoaded() = Unit
        override fun onEnded(isError: Boolean) = Unit
    }

    @Test fun failedInitializationDestroysCreatedHandle() {
        val destroyed = mutableListOf<Pointer>()
        val handle = Pointer(1L)
        val mpv = Proxy.newProxyInstance(LibMpv::class.java.classLoader, arrayOf(LibMpv::class.java)) { _, method, args ->
            when (method.name) {
                "mpv_create" -> handle
                "mpv_initialize" -> -1
                "mpv_destroy" -> {
                    destroyed.add(args[0] as Pointer)
                    null
                }
                else -> if (method.returnType == Int::class.javaPrimitiveType) 0 else null
            }
        } as LibMpv
        val failure = runCatching { MpvEngine.createWith(listener, emptyMap(), mpv) }.exceptionOrNull()
        assertTrue(failure is IllegalStateException)
        assertEquals(listOf(handle), destroyed)
    }

    @Test fun releaseAfterNativeShutdownDestroysHandleExactlyOnce() {
        val threads = LinkedBlockingQueue<Thread>()
        val cleanup = LinkedBlockingQueue<String>()
        val shutdown = Memory(24).apply { setInt(MpvConst.EVENT_OFFSET_ID, MpvConst.EVENT_SHUTDOWN) }
        val mpv = Proxy.newProxyInstance(LibMpv::class.java.classLoader, arrayOf(LibMpv::class.java)) { _, method, _ ->
            when (method.name) {
                "mpv_create" -> Pointer(1L)
                "mpv_wait_event" -> {
                    threads.add(Thread.currentThread())
                    shutdown
                }
                "mpv_wakeup", "mpv_destroy", "mpv_terminate_destroy" -> {
                    cleanup.add(method.name)
                    null
                }
                else -> if (method.returnType == Int::class.javaPrimitiveType) 0 else null
            }
        } as LibMpv
        val engine = MpvEngine.createWith(listener, emptyMap(), mpv)
        try {
            val thread = checkNotNull(threads.poll(3, TimeUnit.SECONDS))
            thread.join(3000)
            assertTrue(!thread.isAlive)
        } finally {
            engine.release()
            engine.release()
        }
        assertEquals(listOf("mpv_destroy"), cleanup.toList())
    }

    @Test fun idleWaitIsInterruptibleAndBufferingKeepsItsTimeout() {
        val waits = LinkedBlockingQueue<Double>()
        val wakes = AtomicInteger()
        val terminations = AtomicInteger()
        val events = LinkedBlockingQueue<Pointer>()
        val flag = Memory(4)
        val property = Memory(24).apply {
            setInt(MpvConst.PROPERTY_OFFSET_FORMAT, MpvConst.FORMAT_FLAG)
            setPointer(MpvConst.PROPERTY_OFFSET_DATA, flag)
        }
        val changed = Memory(24).apply {
            setInt(MpvConst.EVENT_OFFSET_ID, MpvConst.EVENT_PROPERTY_CHANGE)
            setPointer(MpvConst.EVENT_OFFSET_DATA, property)
        }
        val mpv = Proxy.newProxyInstance(LibMpv::class.java.classLoader, arrayOf(LibMpv::class.java)) { _, method, args ->
            when (method.name) {
                "mpv_create" -> Pointer(1L)
                "mpv_observe_property" -> {
                    if (args[2] == "paused-for-cache") changed.setLong(MpvConst.EVENT_OFFSET_USERDATA, args[1] as Long)
                    0
                }
                "mpv_wait_event" -> {
                    waits.add(args[1] as Double)
                    events.take()
                }
                "mpv_terminate_destroy" -> {
                    terminations.incrementAndGet()
                    null
                }
                "mpv_wakeup" -> {
                    wakes.incrementAndGet()
                    events.add(Memory(24).apply { clear() })
                }
                else -> if (method.returnType == Int::class.javaPrimitiveType) 0 else null
            }
        } as LibMpv
        val engine = MpvEngine.createWith(listener, emptyMap(), mpv)
        try {
            assertTrue(waits.poll(3, TimeUnit.SECONDS) < 0)
            flag.setInt(0, 1)
            events.add(changed)
            assertEquals(0.5, waits.poll(3, TimeUnit.SECONDS), 0.0)
            flag.setInt(0, 0)
            events.add(changed)
            assertTrue(waits.poll(3, TimeUnit.SECONDS) < 0)
        } finally {
            engine.release()
        }
        engine.release()
        assertEquals(1, terminations.get())
        assertEquals(1, wakes.get())
        assertTrue(events.isEmpty())
    }
}
