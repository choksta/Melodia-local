package com.lin0721.linmusic.core.platform.repository

import com.lin0721.linmusic.core.network.AppError
import com.lin0721.linmusic.core.platform.TrackId
import com.lin0721.linmusic.core.platform.UnifiedTrack
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.delay
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

private const val PAGE_SIZE = 50

class AlbumTrackPagingTest {

    private fun page(pageIndex: Int, total: Int, dropped: Set<Int> = emptySet()): AlbumTrackPage {
        val start = pageIndex * PAGE_SIZE
        val tracks = (start until minOf(start + PAGE_SIZE, total))
            .filterNot { it in dropped }
            .map { UnifiedTrack(id = TrackId.qq("S$it"), name = "第 $it 集") }
        return AlbumTrackPage(tracks, total)
    }

    @Test
    fun `超过 1000 首的专辑按序取全且不多发请求`() = runTest {
        val requested = mutableListOf<Int>()
        val result = fetchAllAlbumTracks("test", PAGE_SIZE) { index ->
            requested += index
            Result.success(page(index, total = 1272))
        }.getOrThrow()

        assertEquals((0 until 1272).map { TrackId.qq("S$it") }, result.tracks.map { it.id })
        assertEquals(1272, result.totalCount)
        assertEquals((0..25).toList(), requested.sorted())
    }

    @Test
    fun `总数为整页倍数时不请求空页`() = runTest {
        var requests = 0
        val result = fetchAllAlbumTracks("test", PAGE_SIZE) { index ->
            requests++
            Result.success(page(index, total = 100))
        }.getOrThrow()

        assertEquals(100, result.tracks.size)
        assertEquals(2, requests)
    }

    @Test
    fun `页内有无效曲目被丢弃时继续翻页`() = runTest {
        val result = fetchAllAlbumTracks("test", PAGE_SIZE) { index ->
            Result.success(page(index, total = 120, dropped = setOf(3, 60)))
        }.getOrThrow()

        assertEquals(118, result.tracks.size)
        assertEquals(TrackId.qq("S119"), result.tracks.last().id)
        assertEquals(120, result.totalCount)
    }

    @Test
    fun `中途某页失败时整体失败`() = runTest {
        val result = fetchAllAlbumTracks("test", PAGE_SIZE) { index ->
            if (index == 2) Result.failure(AppError.NetworkError) else Result.success(page(index, total = 1272))
        }

        assertTrue(result.exceptionOrNull() is AppError.NetworkError)
    }

    @Test
    fun `并发数受限且后页先返回时仍保持顺序`() = runTest {
        var active = 0
        var peak = 0
        val result = fetchAllAlbumTracks("test", PAGE_SIZE) { index ->
            active++
            peak = maxOf(peak, active)
            delay(1_000L - index * 10L)
            active--
            Result.success(page(index, total = 1272))
        }.getOrThrow()

        assertEquals((0 until 1272).map { TrackId.qq("S$it") }, result.tracks.map { it.id })
        assertEquals(4, peak)
    }

    @Test
    fun `某页失败时取消其余进行中的请求`() = runTest {
        val requested = mutableListOf<Int>()
        val result = fetchAllAlbumTracks("test", PAGE_SIZE) { index ->
            requested += index
            when (index) {
                0 -> Result.success(page(index, total = 1272))
                2 -> Result.failure(AppError.NetworkError)
                else -> awaitCancellation()
            }
        }

        assertTrue(result.exceptionOrNull() is AppError.NetworkError)
        assertTrue(requested.size <= 5)
    }
}
