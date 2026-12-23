package com.lin0721.linmusic.core.aiguide

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

private const val FRAME_NANOS = 16_000_000L

class AiGuideRevealTest {
    private var now = 0L

    private fun AiGuideRevealPacer.run(seconds: Float): AiGuideRevealFrame {
        repeat((seconds * 1e9f / FRAME_NANOS).toInt()) {
            now += FRAME_NANOS
            advance(now)
        }
        return frame
    }

    private fun streaming(pacer: AiGuideRevealPacer, text: String) =
        pacer.submit(text, completed = false, animate = true)

    @Test
    fun revealsAtSteadySpeed() {
        val pacer = AiGuideRevealPacer()
        streaming(pacer, "")
        streaming(pacer, "字".repeat(50))
        val first = pacer.run(0.5f).visible
        val second = pacer.run(0.5f).visible - first
        assertTrue(first in 12..20, "first=$first")
        assertTrue(second in 12..20, "second=$second")
    }

    @Test
    fun speedsUpWithLargeBacklog() {
        val pacer = AiGuideRevealPacer()
        streaming(pacer, "")
        streaming(pacer, "字".repeat(600))
        assertTrue(pacer.run(1f).visible > 150)
    }

    @Test
    fun finishesWithinDeadlineAfterCompletion() {
        val pacer = AiGuideRevealPacer()
        streaming(pacer, "")
        val text = "字".repeat(1500)
        streaming(pacer, text)
        pacer.run(0.1f)
        assertFalse(pacer.submit(text, completed = true, animate = true).settled)
        val frame = pacer.run(1.6f)
        assertEquals(text.length, frame.visible)
        assertTrue(frame.settled)
    }

    @Test
    fun existingTextIsNotReplayed() {
        val pacer = AiGuideRevealPacer()
        val frame = streaming(pacer, "已经收到的内容")
        assertEquals(7, frame.visible)
        assertTrue(frame.settled)
        assertTrue(pacer.live)
        assertEquals(7, streaming(pacer, "已经收到的内容和后续").visible)
    }

    @Test
    fun replacedTextRestartsFromBeginning() {
        val pacer = AiGuideRevealPacer()
        pacer.submit("上一版全文", completed = true, animate = true)
        assertFalse(pacer.live)
        assertEquals(0, streaming(pacer, "").visible)
        assertEquals(1, pacer.documentId)
        assertTrue(pacer.live)
        assertEquals(0, streaming(pacer, "新的内容").visible)
    }

    @Test
    fun shorterTextNeverExceedsLength() {
        val pacer = AiGuideRevealPacer()
        streaming(pacer, "一二三四五六")
        assertTrue(streaming(pacer, "一二").visible <= 2)
        assertEquals(2, pacer.run(1f).visible)
    }

    @Test
    fun cachedAndReducedMotionShowEverything() {
        val cached = AiGuideRevealPacer()
        streaming(cached, "")
        assertEquals(4, cached.submit("缓存全文", completed = true, animate = false, fromCache = true).visible)
        assertFalse(cached.live)

        val reduced = AiGuideRevealPacer()
        reduced.submit("", completed = false, animate = false)
        assertEquals(4, reduced.submit("直接显示", completed = false, animate = false).visible)
    }

    @Test
    fun neverSplitsGraphemes() {
        val pacer = AiGuideRevealPacer()
        val text = "a😀é😀b"
        val boundaries = setOf(0, 1, 3, 5, 7, 8)
        streaming(pacer, "")
        streaming(pacer, text)
        repeat(100) {
            now += FRAME_NANOS
            val frame = pacer.advance(now)
            assertTrue(frame.visible in boundaries, "visible=${frame.visible}")
        }
        assertEquals(text.length, pacer.frame.visible)
    }

    @Test
    fun newestCharactersFadeIn() {
        val pacer = AiGuideRevealPacer()
        streaming(pacer, "")
        streaming(pacer, "字".repeat(40))
        val frame = pacer.run(0.6f)
        assertTrue(frame.solid < frame.visible)
        val alphas = frame.fades.map { it.alpha }
        assertEquals(alphas.sortedDescending(), alphas)
        assertEquals(AiGuideSlice.Full, frame.slice(0, frame.solid))
        assertEquals(AiGuideSlice.Hidden, frame.slice(frame.visible, 5))
        assertTrue(frame.slice(frame.solid, 20) is AiGuideSlice.Partial)
    }

    @Test
    fun unfinishedHeadingMarkerStaysHidden() {
        listOf("#", "##", "## ").forEach { marker ->
            val document = aiGuideDocument("## 作曲家\n贝多芬\n$marker", completed = false)
            assertEquals("作曲家贝多芬", document.plain)
        }
        val heading = aiGuideDocument("## 创", completed = false).segments.single()
        assertTrue(heading.isTitle)
        assertEquals("#", aiGuideDocument("#", completed = true).plain)
        assertEquals("a", aiGuideDocument("a\uD83D", completed = false).plain)
    }

    @Test
    fun displayTextOnlyAppendsWhileStreaming() {
        val full = "## 作曲家\n贝多芬 Ludwig van\n\n生于波恩 😀\n## 创作背景\n内容"
        var previous = ""
        for (length in 0..full.length) {
            val plain = aiGuideDocument(full.substring(0, length), completed = false).plain
            assertTrue(plain.startsWith(previous), "length=$length")
            previous = plain
        }
    }

    @Test
    fun followerStopsOnScrollBackAndResumesAtLatest() {
        val follower = AiGuideFollower(snapPending = false)
        fun step(value: Int) = follower.step(value, 1000, 500, 40, busy = false, deltaSec = 0.016f, snap = false)
        assertTrue(step(400) > 0f)
        follower.onScrolled(410)
        assertEquals(0f, step(300))
        assertFalse(follower.following)
        step(380)
        assertFalse(follower.following)
        assertTrue(step(470) > 0f)
        assertTrue(follower.following)
        assertEquals(0f, step(600))
    }

    @Test
    fun followerSnapsOnceForExistingText() {
        val follower = AiGuideFollower(snapPending = true)
        assertEquals(500f, follower.step(0, 1000, 500, 40, busy = false, deltaSec = 0f, snap = false))
    }
}
