package com.lin0721.linmusic.feature.podcast.domain

import com.lin0721.linmusic.core.player.PlaybackController
import com.lin0721.linmusic.feature.podcast.ui.FakePlaybackController
import com.lin0721.linmusic.feature.podcast.ui.testProgram
import com.lin0721.linmusic.feature.podcast.ui.testProgress
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class PodcastPlaybackTest {

    @Test
    fun `默认不反转队列并保持原顺序与续播进度`() {
        val controller = FakePlaybackController()
        val programs = listOf(testProgram(1), testProgram(2), testProgram(3))
        val progress = mapOf(20L to testProgress(20L, positionMs = 45_000L))

        controller.playPodcastPrograms(programs, index = 1, progress = progress)

        val call = controller.queueCalls.single()
        assertEquals(listOf(10L, 20L, 30L), call.items.map { it.songId })
        assertEquals(1, call.startIndex)
        assertEquals(PlaybackController.CONTEXT_PODCAST, call.playContext)
        assertEquals(45_000L, call.startPositionMs)
    }

    @Test
    fun `开启队列反转时按逆序入队并正确映射起播下标与续播进度`() {
        val controller = FakePlaybackController()
        val programs = listOf(testProgram(4), testProgram(3), testProgram(2), testProgram(1))
        val progress = mapOf(20L to testProgress(20L, positionMs = 72_000L))

        controller.playPodcastPrograms(programs, index = 2, progress = progress, reverseQueue = true)

        val call = controller.queueCalls.single()
        assertEquals(listOf(10L, 20L, 30L, 40L), call.items.map { it.songId })
        assertEquals(1, call.startIndex)
        assertEquals(20L, call.items[call.startIndex].songId)
        assertEquals(72_000L, call.startPositionMs)
    }

    @Test
    fun `反转队列在边界与越界下标下安全裁剪并映射`() {
        val controller = FakePlaybackController()
        val programs = listOf(testProgram(3), testProgram(2), testProgram(1))

        controller.playPodcastPrograms(emptyList(), index = 0, progress = emptyMap(), reverseQueue = true)
        assertTrue(controller.queueCalls.isEmpty())

        controller.playPodcastPrograms(listOf(testProgram(9)), index = 0, progress = emptyMap(), reverseQueue = true)
        assertEquals(0, controller.queueCalls.last().startIndex)
        assertEquals(listOf(90L), controller.queueCalls.last().items.map { it.songId })

        controller.playPodcastPrograms(programs, index = -5, progress = emptyMap(), reverseQueue = true)
        assertEquals(2, controller.queueCalls.last().startIndex)
        assertEquals(30L, controller.queueCalls.last().items[2].songId)

        controller.playPodcastPrograms(programs, index = 99, progress = emptyMap(), reverseQueue = true)
        assertEquals(0, controller.queueCalls.last().startIndex)
        assertEquals(10L, controller.queueCalls.last().items[0].songId)
    }

    @Test
    fun `selectRelatedPrograms空列表与非正上限返回空`() {
        val programs = listOf(testProgram(1), testProgram(2))
        assertTrue(selectRelatedPrograms(emptyList(), currentSongId = 10L, limit = 6).isEmpty())
        assertTrue(selectRelatedPrograms(programs, currentSongId = 10L, limit = 0).isEmpty())
    }

    @Test
    fun `selectRelatedPrograms当前在中间时前取两期其余往后补`() {
        val programs = (10L downTo 1L).map { testProgram(it) }
        // index = 4 (id=6, songId=60) -> 前两期 8,7，后四期 5,4,3,2
        val result = selectRelatedPrograms(programs, currentSongId = 60L, limit = 6)
        assertEquals(listOf(80L, 70L, 50L, 40L, 30L, 20L), result.map { it.songId })
    }

    @Test
    fun `selectRelatedPrograms当前在头尾时向另一侧补足`() {
        val programs = (10L downTo 1L).map { testProgram(it) }
        val atHead = selectRelatedPrograms(programs, currentSongId = 100L, limit = 6)
        assertEquals(listOf(90L, 80L, 70L, 60L, 50L, 40L), atHead.map { it.songId })

        val atTail = selectRelatedPrograms(programs, currentSongId = 10L, limit = 6)
        assertEquals(listOf(70L, 60L, 50L, 40L, 30L, 20L), atTail.map { it.songId })
    }

    @Test
    fun `selectRelatedPrograms不在列表时取最新的几期`() {
        val programs = (10L downTo 1L).map { testProgram(it) }
        val result = selectRelatedPrograms(programs, currentSongId = 999L, limit = 4)
        assertEquals(listOf(100L, 90L, 80L, 70L), result.map { it.songId })
    }

    @Test
    fun `selectRelatedPrograms数量不足与重复songId去重`() {
        val few = listOf(testProgram(3), testProgram(2), testProgram(1))
        assertEquals(listOf(30L, 10L), selectRelatedPrograms(few, currentSongId = 20L, limit = 6).map { it.songId })

        val dup = listOf(
            testProgram(3, songId = 30L),
            testProgram(2, songId = 20L),
            testProgram(99, songId = 20L),
            testProgram(1, songId = 10L)
        )
        assertEquals(listOf(30L, 10L), selectRelatedPrograms(dup, currentSongId = 20L, limit = 6).map { it.songId })
    }
}
