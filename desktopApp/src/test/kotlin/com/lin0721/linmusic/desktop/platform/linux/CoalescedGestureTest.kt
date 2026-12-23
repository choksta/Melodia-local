package com.lin0721.linmusic.desktop.platform.linux

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger

class CoalescedGestureTest {

    @Test
    fun `连续更新合并执行且结束时清理一次`() {
        val executor = Executors.newSingleThreadExecutor()
        try {
            val gate = CountDownLatch(1)
            val started = CountDownLatch(1)
            val steps = AtomicInteger()
            val cleaned = CountDownLatch(1)
            val gesture = CoalescedGesture(
                executor,
                step = {
                    steps.incrementAndGet()
                    started.countDown()
                    gate.await(2, TimeUnit.SECONDS)
                    true
                },
                cleanup = { cleaned.countDown() }
            )

            assertTrue(gesture.update())
            assertTrue(started.await(2, TimeUnit.SECONDS))
            repeat(50) { assertTrue(gesture.update()) }
            gate.countDown()
            gesture.finish()

            assertTrue(cleaned.await(2, TimeUnit.SECONDS))
            assertTrue("执行次数应远小于更新次数：${steps.get()}", steps.get() in 1..3)
        } finally {
            executor.shutdownNow()
        }
    }

    @Test
    fun `执行失败后更新返回false`() {
        val executor = Executors.newSingleThreadExecutor()
        try {
            val failed = CountDownLatch(1)
            val gesture = CoalescedGesture(
                executor,
                step = {
                    failed.countDown()
                    false
                },
                cleanup = {}
            )

            assertTrue(gesture.update())
            assertTrue(failed.await(2, TimeUnit.SECONDS))
            var rejected = false
            repeat(100) {
                if (!rejected) {
                    rejected = !gesture.update()
                    if (!rejected) Thread.sleep(10)
                }
            }
            assertTrue(rejected)
            assertFalse(gesture.update())
        } finally {
            executor.shutdownNow()
        }
    }

    @Test
    fun `重复结束只清理一次`() {
        val executor = Executors.newSingleThreadExecutor()
        try {
            val cleanups = AtomicInteger()
            val gesture = CoalescedGesture(executor, step = { true }, cleanup = { cleanups.incrementAndGet() })

            gesture.finish()
            gesture.finish()
            executor.shutdown()

            assertTrue(executor.awaitTermination(2, TimeUnit.SECONDS))
            assertEquals(1, cleanups.get())
        } finally {
            executor.shutdownNow()
        }
    }
}
