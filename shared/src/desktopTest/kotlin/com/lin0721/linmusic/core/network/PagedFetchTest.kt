package com.lin0721.linmusic.core.network

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.IOException

class PagedFetchTest {

    @Test
    fun `多页拉全超过1000条`() = runBlocking {
        val total = 1230
        val pageSize = 500
        val offsets = mutableListOf<Int>()

        val result = fetchAllPages(
            pageSize = pageSize,
            maxPages = 10,
            logTag = "PagedFetchTest",
            keyOf = { it }
        ) { _, offset ->
            offsets += offset
            val items = (offset until minOf(offset + pageSize, total)).toList()
            Result.success(FetchedPage(items = items, hasMore = offset + pageSize < total))
        }

        assertTrue(result.isSuccess)
        assertEquals(total, result.getOrNull()?.size)
        assertEquals(listOf(0, 500, 1000), offsets)
    }

    @Test
    fun `hasMore为null时按页大小推断是否有下一页`() = runBlocking {
        val calls = mutableListOf<Int>()

        val result = fetchAllPages(
            pageSize = 3,
            maxPages = 10,
            logTag = "PagedFetchTest",
            keyOf = { it }
        ) { pageIndex, offset ->
            calls += offset
            val items = when (pageIndex) {
                0 -> listOf(1, 2, 3)
                1 -> listOf(4, 5)
                else -> error("不应继续请求第 $pageIndex 页")
            }
            Result.success(FetchedPage(items = items, hasMore = null))
        }

        assertTrue(result.isSuccess)
        assertEquals(listOf(1, 2, 3, 4, 5), result.getOrNull())
        assertEquals(listOf(0, 3), calls)
    }

    @Test
    fun `服务端忽略offset重复返回同一页时停止不死循环`() = runBlocking {
        var callCount = 0

        val result = fetchAllPages(
            pageSize = 3,
            maxPages = 10,
            logTag = "PagedFetchTest",
            keyOf = { it }
        ) { _, _ ->
            callCount++
            Result.success(FetchedPage(items = listOf(1, 2, 3), hasMore = true))
        }

        assertTrue(result.isSuccess)
        assertEquals(listOf(1, 2, 3), result.getOrNull())
        assertEquals(2, callCount)
    }

    @Test
    fun `中途失败时保留已取到的部分数据`() = runBlocking {
        val result = fetchAllPages(
            pageSize = 2,
            maxPages = 10,
            logTag = "PagedFetchTest",
            keyOf = { it }
        ) { pageIndex, _ ->
            if (pageIndex == 0) {
                Result.success(FetchedPage(items = listOf(1, 2), hasMore = true))
            } else {
                throw IOException("第二页网络异常")
            }
        }

        assertTrue(result.isSuccess)
        assertEquals(listOf(1, 2), result.getOrNull())
    }

    @Test
    fun `禁止部分结果时中途失败返回failure`() = runBlocking {
        val result = fetchAllPages(
            pageSize = 2,
            maxPages = 10,
            logTag = "PagedFetchTest",
            allowPartial = false,
            keyOf = { it }
        ) { pageIndex, _ ->
            if (pageIndex == 0) {
                Result.success(FetchedPage(items = listOf(1, 2), hasMore = true))
            } else {
                throw IOException("第二页网络异常")
            }
        }

        assertTrue(result.isFailure)
    }

    @Test
    fun `首页失败时返回failure`() = runBlocking {
        val result = fetchAllPages<Int, Int>(
            pageSize = 10,
            maxPages = 5,
            logTag = "PagedFetchTest",
            keyOf = { it }
        ) { _, _ ->
            throw IOException("首页网络异常")
        }

        assertTrue(result.isFailure)
        assertTrue(result.exceptionOrNull() is AppError.NetworkError)
    }

    @Test
    fun `达到maxPages时截停`() = runBlocking {
        var callCount = 0

        val result = fetchAllPages(
            pageSize = 2,
            maxPages = 3,
            logTag = "PagedFetchTest",
            keyOf = { it }
        ) { _, offset ->
            callCount++
            Result.success(FetchedPage(items = listOf(offset, offset + 1), hasMore = true))
        }

        assertTrue(result.isSuccess)
        assertEquals(3, callCount)
        assertEquals(listOf(0, 1, 2, 3, 4, 5), result.getOrNull())
    }

    @Test
    fun `超过maxItems时截断并提前停止`() = runBlocking {
        var callCount = 0

        val result = fetchAllPages(
            pageSize = 4,
            maxPages = 10,
            logTag = "PagedFetchTest",
            maxItems = 5,
            keyOf = { it }
        ) { _, offset ->
            callCount++
            Result.success(FetchedPage(items = (offset until offset + 4).toList(), hasMore = true))
        }

        assertTrue(result.isSuccess)
        assertEquals(2, callCount)
        assertEquals(listOf(0, 1, 2, 3, 4), result.getOrNull())
    }

    @Test
    fun `去重保持首次顺序且offset按原始条目数累加`() = runBlocking {
        val offsets = mutableListOf<Int>()

        val result = fetchAllPages(
            pageSize = 3,
            maxPages = 10,
            logTag = "PagedFetchTest",
            keyOf = { it.first }
        ) { pageIndex, offset ->
            offsets += offset
            val items = when (pageIndex) {
                0 -> listOf(1 to "a", 2 to "b", 1 to "a-dup")
                1 -> listOf(2 to "b-dup", 3 to "c")
                else -> emptyList()
            }
            Result.success(FetchedPage(items = items, hasMore = pageIndex == 0))
        }

        assertTrue(result.isSuccess)
        assertEquals(listOf(1 to "a", 2 to "b", 3 to "c"), result.getOrNull())
        assertEquals(listOf(0, 3), offsets)
    }

    @Test
    fun `CancellationException原样透传`() = runBlocking {
        var cancelled = false
        try {
            fetchAllPages<Int, Int>(
                pageSize = 10,
                maxPages = 5,
                logTag = "PagedFetchTest",
                keyOf = { it }
            ) { _, _ ->
                throw CancellationException("取消请求")
            }
        } catch (_: CancellationException) {
            cancelled = true
        }
        assertTrue(cancelled)
    }
}
