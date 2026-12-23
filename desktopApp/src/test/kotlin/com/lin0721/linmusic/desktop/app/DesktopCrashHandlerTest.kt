package com.lin0721.linmusic.desktop.app

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.concurrent.TimeUnit

class DesktopCrashHandlerTest {

    private val failure = RuntimeException("炸了")

    @Test
    fun logsEnvironmentAndThreadNameThenDelegates() {
        var message = ""
        var logged: Throwable? = null
        var flushed = false
        var delegated: Pair<Thread, Throwable>? = null
        var exited = false
        val thread = Thread({}, "worker-7")
        val handler = DesktopCrashHandler(
            describeEnvironment = { "App Version : 9.9.9" },
            log = { m, t -> message = m; logged = t },
            flush = { flushed = true },
            previous = { t, e -> delegated = t to e },
            mainThread = Thread.currentThread(),
            exit = { exited = true }
        )

        handler.uncaughtException(thread, failure)

        assertTrue(message.contains("FATAL CRASH"))
        assertTrue(message.contains("App Version : 9.9.9"))
        assertTrue(message.contains("worker-7"))
        assertSame(failure, logged)
        assertTrue(flushed)
        assertEquals(thread to failure, delegated)
        assertFalse("后台线程崩溃不应退出", exited)
    }

    @Test
    fun delegatesEvenWhenLoggingThrows() {
        var delegated = false
        val handler = DesktopCrashHandler(
            describeEnvironment = { "" },
            log = { _, _ -> error("日志写入失败") },
            flush = {},
            previous = { _, _ -> delegated = true },
            mainThread = Thread({}),
            exit = {}
        )

        handler.uncaughtException(Thread.currentThread(), failure)

        assertTrue("记录失败不能妨碍原处理器", delegated)
    }

    @Test
    fun worksWithoutPreviousHandler() {
        var logged = false
        val handler = DesktopCrashHandler(
            describeEnvironment = { "" },
            log = { _, _ -> logged = true },
            flush = {},
            previous = null,
            mainThread = Thread({}),
            exit = {}
        )

        handler.uncaughtException(Thread.currentThread(), failure)

        assertTrue(logged)
    }

    @Test
    fun exitsAfterDelegatingWhenMainThreadCrashes() {
        val steps = mutableListOf<String>()
        val handler = DesktopCrashHandler(
            describeEnvironment = { "" },
            log = { _, _ -> steps += "log" },
            flush = {},
            previous = { _, _ -> steps += "previous"; error("原处理器失败") },
            mainThread = Thread.currentThread(),
            exit = { steps += "exit" }
        )

        runCatching { handler.uncaughtException(Thread.currentThread(), failure) }

        assertEquals(listOf("log", "previous", "exit"), steps)
    }

    @Test
    fun processEndsWhenMainThreadCrashesWithBackgroundThreadAlive() {
        val process = ProcessBuilder(
            "${System.getProperty("java.home")}/bin/java",
            "-cp", System.getProperty("java.class.path"),
            CrashingApp::class.java.name
        ).redirectErrorStream(true).redirectOutput(ProcessBuilder.Redirect.DISCARD).start()
        try {
            assertTrue("主线程崩溃后进程仍未退出", process.waitFor(20, TimeUnit.SECONDS))
            assertEquals(1, process.exitValue())
        } finally {
            process.destroyForcibly()
        }
    }

    object CrashingApp {
        @JvmStatic
        fun main(args: Array<String>) {
            DesktopCrashHandler.install()
            Thread { Thread.sleep(60_000L) }.start()
            error("主线程崩溃")
        }
    }

    @Test
    fun environmentSummaryContainsVersionOsAndJava() {
        val summary = DesktopCrashHandler.environmentSummary()
        assertTrue(summary.contains("App Version"))
        assertTrue(summary.contains("OS"))
        assertTrue(summary.contains("Java"))
    }
}
