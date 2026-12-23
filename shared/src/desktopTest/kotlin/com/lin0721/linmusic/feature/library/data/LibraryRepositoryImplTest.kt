package com.lin0721.linmusic.feature.library.data

import com.lin0721.linmusic.core.auth.UserPreferences
import com.lin0721.linmusic.core.cache.testOfflineFallback
import com.lin0721.linmusic.core.contentfilter.ContentFilter
import com.lin0721.linmusic.core.model.EmptyBody
import com.lin0721.linmusic.feature.podcast.ui.InMemoryPreferencesStore
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

private class FakeLibraryApi(
    private val albumSublist: (AlbumSublistRequest) -> AlbumSublistResponse
) : LibraryApi {
    override suspend fun getUserRecord(body: UserRecordRequest) = UserRecordResponse(code = 200)
    override suspend fun getAlbumSublist(body: AlbumSublistRequest) = albumSublist(body)
    override suspend fun getUserSubcount(body: EmptyBody) = UserSubcountResponse(code = 200)
}

class LibraryRepositoryImplTest {

    @Test
    fun `getCollectedAlbums 超过1000条时分页取全`() = runBlocking {
        val total = 1150
        val requests = mutableListOf<AlbumSublistRequest>()
        val api = FakeLibraryApi { req ->
            requests += req
            val end = minOf(req.offset + req.limit, total)
            val items = (req.offset until end).map { AlbumSubItem(id = it.toLong() + 1, name = "专辑$it") }
            AlbumSublistResponse(code = 200, data = items, hasMore = end < total)
        }

        val repo = LibraryRepositoryImpl(
            api,
            ContentFilter(UserPreferences(InMemoryPreferencesStore())),
            testOfflineFallback()
        )
        val result = repo.getCollectedAlbums().first()

        assertTrue(result.isSuccess)
        assertEquals(total, result.getOrNull()?.size)
        assertEquals(listOf(0, 500, 1000), requests.map { it.offset })
        assertTrue(requests.all { it.limit == ALBUM_SUBLIST_PAGE_SIZE })
    }
}
