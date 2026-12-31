package com.lin0721.linmusic.core.ui.components

import androidx.compose.runtime.snapshots.Snapshot
import androidx.compose.runtime.snapshots.SnapshotStateObserver
import kotlinx.coroutines.Job
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

class SwipeToSkipCoverStateTest {

    private fun stateAt(key: String, previous: String?, next: String?, index: Int): SwipeToSkipCoverState =
        SwipeToSkipCoverState().apply {
            containerWidthPx = 100f
            syncCurrentKey(key, previous, next, SwipeQueueTarget(index, key))
        }

    @Test
    fun `相邻曲目与当前同一首时不冻结`() {
        val state = stateAt("B", "A", "B", 1)

        state.syncCurrentKey("B", "A", "B", SwipeQueueTarget(1, "B"))

        assertFalse(state.isTransitioning)
    }

    @Test
    fun `按钮切歌时队列先行冻结，曲目追上后解冻并给出方向`() {
        val state = stateAt("A", "C", "B", 0)

        state.syncCurrentKey("A", "A", "C", SwipeQueueTarget(1, "B"))
        assertTrue(state.isTransitioning)

        val direction = state.syncCurrentKey("B", "A", "C", SwipeQueueTarget(1, "B"))
        assertEquals(SwipeDirection.NEXT, direction)
        assertFalse(state.isTransitioning)
    }

    @Test
    fun `拖拽切到相邻同一首歌，队列位置变化后解冻并归位`() {
        val state = stateAt("B", "A", "B", 1)
        state.beginTransition()
        // 滑出动画停在终点
        state.offsetX = -100f

        state.syncCurrentKey("B", "B", "A", SwipeQueueTarget(2, "B"))

        assertFalse(state.isTransitioning)
        assertEquals(0f, state.offsetX)
    }

    @Test
    fun `拖拽确认后队列还没移动时保持冻结`() {
        val state = stateAt("B", "A", "B", 1)
        state.beginTransition()

        val direction = state.syncCurrentKey("B", "A", "B", SwipeQueueTarget(1, "B"))

        assertNull(direction)
        assertTrue(state.isTransitioning)
    }

    @Test
    fun `收尾动画期间切歌又回到原曲后解冻并归位`() {
        val state = stateAt("B", "A", "C", 1)
        state.beginTransition()
        state.offsetX = 100f
        val settleJob = Job()
        state.trackSettleJob(settleJob)

        // 收尾动画未结束时，按钮切到 C，随后确认上一首又回到 B。
        assertNull(state.syncCurrentKey("C", "B", "D", SwipeQueueTarget(2, "C")))
        assertTrue(state.isTransitioning)
        assertEquals(100f, state.offsetX)
        assertNull(state.syncCurrentKey("B", "A", "C", SwipeQueueTarget(1, "B")))
        assertTrue(state.isTransitioning)
        assertEquals(100f, state.offsetX)

        // 最后一次输入已经到达；仅动画结束也必须使读取状态的组合失效。
        Snapshot.sendApplyNotifications()
        val observer = SnapshotStateObserver { it() }
        val observedScope = Any()
        var invalidated = false
        observer.start()
        try {
            observer.observeReads(observedScope, { invalidated = true }) {
                state.syncCurrentKey("B", "A", "C", SwipeQueueTarget(1, "B"))
            }
            assertFalse(invalidated)
            settleJob.complete()
            Snapshot.sendApplyNotifications()
            assertTrue(invalidated)
            // 模拟由上述失效触发的重组，而不是新的曲目或队列输入。
            assertNull(state.syncCurrentKey("B", "A", "C", SwipeQueueTarget(1, "B")))
        } finally {
            observer.stop()
            observer.clear()
        }
        assertFalse(state.isTransitioning)
        assertEquals(0f, state.offsetX)

        // 新确认的手势不能沿用上次观察到的移动，在队列实际变化前仍然冻结。
        state.beginTransition()
        state.offsetX = -100f
        assertNull(state.syncCurrentKey("B", "A", "C", SwipeQueueTarget(1, "B")))
        assertTrue(state.isTransitioning)
        assertEquals(-100f, state.offsetX)
    }

    private fun resolve(
        offsetX: Float,
        velocity: Float = 0f,
        dragStartX: Float = 0f,
        confirmed: SwipeDirection? = null
    ): SwipeDirection? = resolveSwipe(offsetX, dragStartX, velocity, 1000f, true, true, confirmed)

    @Test
    fun `没有在途切歌时按位移或甩动速度判定方向`() {
        assertEquals(SwipeDirection.NEXT, resolve(-400f))
        assertEquals(SwipeDirection.PREVIOUS, resolve(400f))
        assertEquals(SwipeDirection.NEXT, resolve(-50f, velocity = -2000f))
        assertEquals(SwipeDirection.PREVIOUS, resolve(50f, velocity = 2000f))
        assertNull(resolve(-200f))
    }

    @Test
    fun `切歌落地前快速滑回只撤销，不切到另一侧`() {
        assertNull(resolve(-300f, velocity = 5000f, dragStartX = -900f, confirmed = SwipeDirection.NEXT))
        assertNull(resolve(400f, velocity = 5000f, dragStartX = -300f, confirmed = SwipeDirection.NEXT))
        assertNull(resolve(300f, velocity = -5000f, dragStartX = 900f, confirmed = SwipeDirection.PREVIOUS))
        assertNull(resolve(-400f, velocity = -5000f, dragStartX = 300f, confirmed = SwipeDirection.PREVIOUS))
    }

    @Test
    fun `切歌落地前慢速滑回足够距离也撤销`() {
        assertNull(resolve(-500f, dragStartX = -900f, confirmed = SwipeDirection.NEXT))
        assertNull(resolve(500f, dragStartX = 900f, confirmed = SwipeDirection.PREVIOUS))
    }

    @Test
    fun `切歌落地前同方向再滑或只轻碰时保持原切歌`() {
        assertEquals(SwipeDirection.NEXT, resolve(-1000f, velocity = -3000f, dragStartX = -600f, confirmed = SwipeDirection.NEXT))
        assertEquals(SwipeDirection.NEXT, resolve(-880f, dragStartX = -900f, confirmed = SwipeDirection.NEXT))
        assertEquals(SwipeDirection.PREVIOUS, resolve(880f, dragStartX = 900f, confirmed = SwipeDirection.PREVIOUS))
    }

    @Test
    fun `切歌已执行后滑回，队列退回原位即解冻并归位`() {
        val state = stateAt("B", "A", "C", 1)
        state.beginTransition()
        state.confirmedSwipe = SwipeDirection.NEXT
        state.isSwipeExecuted = true
        state.markSwipeReverted()

        assertNull(state.syncCurrentKey("B", "A", "C", SwipeQueueTarget(1, "B")))

        assertNull(state.confirmedSwipe)
        assertFalse(state.isTransitioning)
        assertEquals(0f, state.offsetX)
    }

    @Test
    fun `旧收尾任务结束不会清空新任务`() {
        val state = stateAt("B", "A", "C", 1)
        val oldJob = Job()
        val newJob = Job()
        state.trackSettleJob(oldJob)
        state.trackSettleJob(newJob)

        oldJob.complete()
        assertSame(newJob, state.settleJob)
        newJob.complete()
        assertNull(state.settleJob)
    }

    @Test
    fun `切歌失败队列退回原曲后解冻`() {
        val state = stateAt("A", "C", "B", 0)
        state.syncCurrentKey("A", "A", "C", SwipeQueueTarget(1, "B"))
        assertTrue(state.isTransitioning)

        state.syncCurrentKey("A", "C", "B", SwipeQueueTarget(0, "A"))

        assertFalse(state.isTransitioning)
    }

    @Test
    fun `曲目先到队列后到时不打断滑入动画`() {
        val state = stateAt("A", "C", "B", 0)
        assertEquals(SwipeDirection.NEXT, state.syncCurrentKey("B", "C", "B", SwipeQueueTarget(0, "A")))
        state.syncCurrentKey("B", "C", "B", SwipeQueueTarget(0, "A"))
        // 滑入动画进行到一半
        state.offsetX = 60f

        state.syncCurrentKey("B", "A", "C", SwipeQueueTarget(1, "B"))

        assertFalse(state.isTransitioning)
        assertEquals(60f, state.offsetX)
    }

    @Test
    fun `未提供队列位置时不冻结`() {
        val state = SwipeToSkipCoverState()
        state.syncCurrentKey("A", "B", "A")

        state.syncCurrentKey("A", "B", "A")

        assertFalse(state.isTransitioning)
    }
}
