package com.lin0721.linmusic.core.player.domain

import org.junit.Assert.assertEquals
import org.junit.Assert.assertSame
import org.junit.Test

class LyricProgressTrackerTest {
    @Test fun nextLineDoesNotFlashOffWhenSamplesStraddleBoundary() {
        // 同时覆盖普通 LRC 与逐字歌词，边界位置不应影响结果。
        for (boundary in listOf(4000L, 40_000L)) {
            for (timed in listOf(false, true)) {
                val lines = listOf(
                    LyricLine(boundary - 2000, 2000, "previous"),
                    LyricLine(boundary, 2000, "next", words =
                        if (timed) listOf(WordInfo("next", 0, 2000)) else emptyList())
                )
                val tracker = LyricProgressTracker()
                tracker.update(lines, boundary - 50)
                for (offset in listOf(1L, -2L, 0L, -1L, 50L)) {
                    val state = tracker.update(lines, boundary + offset)
                    assertEquals("boundary=$boundary timed=$timed offset=$offset", setOf(1), state.displayIndices)
                    assertEquals(1, state.primaryIndex)
                }
            }
        }
    }

    @Test fun smallExplicitBackwardSeekStillReactivatesPreviousLine() {
        val lines = listOf(LyricLine(1000, 1000, "one"), LyricLine(2000, 1000, "two"))
        val tracker = LyricProgressTracker()
        tracker.update(lines, 2010)
        assertEquals(setOf(0), tracker.update(lines, 1990, isSeek = true).displayIndices)
        assertEquals(setOf(1), tracker.update(lines, 2050).displayIndices)
    }

    @Test fun externalSeekAndResetDiscardPreviousPosition() {
        val lines = listOf(LyricLine(1000, 1000, "one"), LyricLine(2000, 1000, "two"))
        val tracker = LyricProgressTracker()
        tracker.update(lines, 2500)
        assertEquals(setOf(0), tracker.update(lines, 1500).displayIndices)
        tracker.update(lines, 2500)
        tracker.reset()
        assertEquals(setOf(0), tracker.update(lines, 1990).displayIndices)
    }

    @Test fun overlappingLinesAndGapsKeepTimelineBehavior() {
        val lines = listOf(LyricLine(1000, 2000, "one"), LyricLine(2000, 2000, "two"))
        val tracker = LyricProgressTracker()
        tracker.update(lines, 1990)
        assertEquals(setOf(0, 1), tracker.update(lines, 2010).displayIndices)
        assertEquals(setOf(0, 1), tracker.update(lines, 1999).displayIndices)
        assertEquals(setOf(0, 1), tracker.update(lines, 3010).displayIndices)
        assertEquals(emptySet<Int>(), tracker.update(lines, 4010).displayIndices)
        assertEquals(emptySet<Int>(), tracker.update(lines, 3999).displayIndices)
    }

    @Test fun samplesWithinOneLineReuseStateButKeepTrackingDiscontinuities() {
        val lines = listOf(LyricLine(0, 1000, "one"), LyricLine(500, 5000, "two"))
        val tracker = LyricProgressTracker()
        val overlap = tracker.update(lines, 500)
        assertSame(overlap, tracker.update(lines, 999))
        val held = tracker.update(lines, 1000)
        assertEquals(setOf(0, 1), held.displayIndices)
        for (time in 1100L..4000L step 100L) assertSame(held, tracker.update(lines, time))
        assertEquals(setOf(1), tracker.update(lines, 4001, isSeek = true).displayIndices)
    }

    @Test fun cachedProgressMatchesTimelineAcrossBackgroundLinesGapsAndUntimedLines() {
        val lines = listOf(
            LyricLine(100, 200, "one", backgroundLine = LyricLine(50, 400, "back")),
            LyricLine(500, text = "two"),
            LyricLine(900, 100, "three", backgroundLine = LyricLine(1100, 50, "late")),
            LyricLine(1500, text = "last")
        )
        var expected = LyricPlaybackState()
        val tracker = LyricProgressTracker()
        for (time in 0L..1700L step 10L) {
            expected = LyricTimeline.advance(lines, time, expected)
            assertEquals("position=$time", expected, tracker.update(lines, time))
        }
    }

    @Test fun newListAndResetInvalidateCachedInterval() {
        val tracker = LyricProgressTracker()
        val first = listOf(LyricLine(0, 5000, "one"))
        val second = listOf(LyricLine(2000, 3000, "two"))
        tracker.update(first, 500)
        assertEquals(emptySet<Int>(), tracker.update(second, 600).hotIndices)
        tracker.update(second, 2200)
        tracker.reset()
        assertEquals(setOf(0), tracker.update(second, 2300).hotIndices)
    }
}
