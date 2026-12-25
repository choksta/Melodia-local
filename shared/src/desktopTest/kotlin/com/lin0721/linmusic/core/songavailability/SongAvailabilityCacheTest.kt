package com.lin0721.linmusic.core.songavailability

import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.emptyFlow
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class SongAvailabilityCacheTest {

    private class FakeFetcher(var privileges: Map<Long, Int>) {
        val calls = mutableListOf<List<Long>>()
        var failNext = false
        var responseDelayMs = 0L

        suspend fun fetch(ids: List<Long>): Map<Long, Int> {
            calls += ids
            if (failNext) {
                failNext = false
                error("网络错误")
            }
            val response = ids.mapNotNull { id -> privileges[id]?.let { id to it } }.toMap()
            delay(responseDelayMs)
            return response
        }
    }

    private fun TestScope.cache(
        fetcher: FakeFetcher,
        online: StateFlow<Boolean> = MutableStateFlow(true),
        accountChanges: Flow<Any?> = emptyFlow()
    ) = SongAvailabilityCache(
        fetcher = fetcher::fetch,
        scope = backgroundScope,
        batchDelayMs = 450L,
        online = online,
        accountChanges = accountChanges
    ).also { runCurrent() }

    @Test
    fun resolveHandlesKnownStDownloadedAndUnknown() {
        assertTrue(resolveSongUnavailable(knownSt = -1, cachedUnavailable = false, downloaded = false))
        assertTrue(resolveSongUnavailable(knownSt = -200, cachedUnavailable = null, downloaded = false))
        assertFalse(resolveSongUnavailable(knownSt = 0, cachedUnavailable = true, downloaded = false))
        assertFalse(resolveSongUnavailable(knownSt = 1, cachedUnavailable = null, downloaded = false))
        assertFalse(resolveSongUnavailable(knownSt = -1, cachedUnavailable = true, downloaded = true))
        assertFalse(resolveSongUnavailable(knownSt = null, cachedUnavailable = true, downloaded = true))
        assertTrue(resolveSongUnavailable(knownSt = null, cachedUnavailable = true, downloaded = false))
        assertFalse(resolveSongUnavailable(knownSt = null, cachedUnavailable = false, downloaded = false))
        assertFalse(resolveSongUnavailable(knownSt = null, cachedUnavailable = null, downloaded = false))

    }

    @Test
    fun requestsInOneWindowAreMergedAndDeduplicated() = runTest {
        val fetcher = FakeFetcher(mapOf(1L to -1, 2L to 0))
        val cache = cache(fetcher)

        cache.request(1L)
        cache.request(2L)
        cache.request(1L)
        cache.request(3L)
        advanceTimeBy(451L)
        runCurrent()

        assertEquals(listOf(listOf(1L, 2L, 3L)), fetcher.calls)
        assertEquals(mapOf(1L to true, 2L to false), cache.unavailable.value)

        // 已查过的不再请求
        cache.request(1L)
        cache.request(3L)
        advanceTimeBy(451L)
        runCurrent()
        assertEquals(1, fetcher.calls.size)
    }

    @Test
    fun failedBatchCanBeRequestedAgain() = runTest {
        val fetcher = FakeFetcher(mapOf(1L to -200)).apply { failNext = true }
        val cache = cache(fetcher)

        cache.request(1L)
        advanceTimeBy(451L)
        runCurrent()
        assertTrue(cache.unavailable.value.isEmpty())

        cache.request(1L)
        advanceTimeBy(451L)
        runCurrent()
        assertEquals(2, fetcher.calls.size)
        assertEquals(true, cache.unavailable.value[1L])
    }

    @Test
    fun offlineSkipsNetworkRequest() = runTest {
        val online = MutableStateFlow(false)
        val fetcher = FakeFetcher(mapOf(5L to -1))
        val cache = cache(fetcher, online = online)

        cache.request(5L)
        advanceTimeBy(451L)
        runCurrent()
        assertTrue(fetcher.calls.isEmpty())
        assertTrue(cache.unavailable.value.isEmpty())

        online.value = true
        runCurrent()
        assertEquals(1, cache.generation.value)
        cache.request(5L)
        advanceTimeBy(451L)
        runCurrent()
        assertEquals(listOf(listOf(5L)), fetcher.calls)
        assertEquals(true, cache.unavailable.value[5L])
    }

    @Test
    fun accountChangeClearsCachedStatus() = runTest {
        val account = MutableStateFlow<String?>(null)
        val fetcher = FakeFetcher(mapOf(1L to -1))
        val cache = cache(fetcher, accountChanges = account)
        cache.request(1L)
        advanceTimeBy(451L)
        runCurrent()
        assertEquals(true, cache.unavailable.value[1L])

        fetcher.privileges = mapOf(1L to 0)
        account.value = "u1"
        runCurrent()
        assertTrue(cache.unavailable.value.isEmpty())
        assertEquals(1, cache.generation.value)

        cache.request(1L)
        advanceTimeBy(451L)
        runCurrent()
        assertEquals(false, cache.unavailable.value[1L])
    }

    @Test
    fun inFlightResultOfPreviousAccountIsDiscarded() = runTest {
        val account = MutableStateFlow<String?>("u1")
        val fetcher = FakeFetcher(mapOf(1L to -1)).apply { responseDelayMs = 200L }
        val cache = cache(fetcher, accountChanges = account)
        val oldEpoch = cache.accountEpoch
        cache.request(1L)
        advanceTimeBy(451L)
        runCurrent()
        assertEquals(1, fetcher.calls.size)

        fetcher.privileges = mapOf(1L to 0)
        account.value = "u2"
        runCurrent()
        cache.request(1L)
        advanceTimeBy(201L)
        runCurrent()
        cache.seed(mapOf(1L to -1), oldEpoch)
        assertTrue(cache.unavailable.value.isEmpty())

        advanceTimeBy(700L)
        runCurrent()
        assertEquals(2, fetcher.calls.size)
        assertEquals(false, cache.unavailable.value[1L])
    }

    @Test
    fun seedPreventsSubsequentNetworkRequest() = runTest {
        val fetcher = FakeFetcher(mapOf(10L to 0, 11L to -1))
        val cache = cache(fetcher)

        cache.request(10L)
        cache.request(11L)
        // 合并窗口内写入已知结果，发请求前应被过滤
        cache.seed(mapOf(10L to -1), cache.accountEpoch)
        advanceTimeBy(451L)
        runCurrent()

        assertEquals(listOf(listOf(11L)), fetcher.calls)
        assertEquals(true, cache.unavailable.value[10L])
        assertEquals(true, cache.unavailable.value[11L])

        cache.request(10L)
        advanceTimeBy(451L)
        runCurrent()
        assertEquals(1, fetcher.calls.size)
    }

    @Test
    fun largeBatchIsSplitByServerLimit() = runTest {
        val fetcher = FakeFetcher(emptyMap())
        val cache = cache(fetcher)

        (1L..1500L).forEach(cache::request)
        advanceTimeBy(451L)
        runCurrent()

        assertEquals(listOf(1000, 500), fetcher.calls.map { it.size })
    }
}
