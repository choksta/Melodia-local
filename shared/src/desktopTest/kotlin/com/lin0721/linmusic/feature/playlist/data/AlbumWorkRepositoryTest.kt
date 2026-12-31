package com.lin0721.linmusic.feature.playlist.data

import com.lin0721.linmusic.core.cache.FakeOnlineState
import com.lin0721.linmusic.core.cache.OfflineFallback
import com.lin0721.linmusic.core.cache.testMetadataCache
import com.lin0721.linmusic.core.model.EmptyBody
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.async
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.yield
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.IOException
import java.util.concurrent.atomic.AtomicInteger

internal class FakeAlbumV3Api(
    private val handler: suspend (AlbumDetailV3Request) -> AlbumDetailV3Response
) : PlaylistApi {
    override suspend fun getAlbumDetailV3(body: AlbumDetailV3Request): AlbumDetailV3Response = handler(body)
    override suspend fun getPlaylistDetail(body: PlaylistDetailRequest): PlaylistDetailResponse = error("unused")
    override suspend fun getAlbumDetail(id: Long, body: EmptyBody): AlbumDetailResponse = error("unused")
    override suspend fun manipulatePlaylistTracks(body: PlaylistTracksManipulateRequest): PlaylistTracksManipulateResponse = error("unused")
    override suspend fun subscribePlaylist(op: String, body: PlaylistSubscribeRequest): PlaylistSubscribeResponse = error("unused")
    override suspend fun subscribeAlbum(op: String, body: AlbumSubscribeRequest): AlbumSubscribeResponse = error("unused")
    override suspend fun updatePlaylistName(body: PlaylistUpdateNameRequest): PlaylistUpdateNameResponse = error("unused")
    override suspend fun updatePlaylistDesc(body: PlaylistUpdateDescRequest): PlaylistUpdateDescResponse = error("unused")
    override suspend fun deletePlaylist(body: PlaylistDeleteRequest): PlaylistDeleteResponse = error("unused")
    override suspend fun updatePlaylistCover(body: PlaylistUpdateCoverRequest): PlaylistUpdateCoverResponse = error("unused")
}

private fun sampleResponse(workName: String, songId: String = "101") = AlbumDetailV3Response(
    code = 200,
    showreels = listOf(
        ShowreelDto(
            showreelName = "作品集: $workName",
            composerName = "作曲家: Bach",
            otherArtists = emptyList(),
            songList = listOf(ShowreelSongDto(songId = songId, songName = "1. Allegro"))
        )
    )
)

class AlbumWorkRepositoryTest {

    @Test
    fun mergeConcurrentRequestsAndDoNotCancelPeer() = runBlocking {
        val calls = AtomicInteger(0)
        val gate = CompletableDeferred<Unit>()
        val api = FakeAlbumV3Api {
            calls.incrementAndGet()
            gate.await()
            sampleResponse("Work A")
        }
        val repo = AlbumWorkRepository(api, OfflineFallback(testMetadataCache(), FakeOnlineState(true)))

        val first = async { repo.getAlbumWorks(1L) }
        val second = async { repo.getAlbumWorks(1L) }
        yield()

        first.cancel(CancellationException("cancel one caller"))
        gate.complete(Unit)

        val secondResult = second.await()
        assertEquals(1, calls.get())
        assertEquals(1, secondResult.size)
        assertEquals("Work A", secondResult[0].name)
        assertTrue(first.isCancelled)
    }

    @Test
    fun cacheEmptyResultAndDoNotCacheFailure() = runBlocking {
        val emptyCalls = AtomicInteger(0)
        val emptyApi = FakeAlbumV3Api {
            emptyCalls.incrementAndGet()
            AlbumDetailV3Response(code = 200, showreels = null)
        }
        val emptyRepo = AlbumWorkRepository(emptyApi, OfflineFallback(testMetadataCache(), FakeOnlineState(true)))
        assertTrue(emptyRepo.getAlbumWorks(10L).isEmpty())
        assertTrue(emptyRepo.getAlbumWorks(10L).isEmpty())
        assertEquals(1, emptyCalls.get())

        val failCalls = AtomicInteger(0)
        var shouldFail = true
        val failApi = FakeAlbumV3Api {
            failCalls.incrementAndGet()
            if (shouldFail) throw IOException("boom")
            sampleResponse("Recovered")
        }
        val failRepo = AlbumWorkRepository(failApi, OfflineFallback(testMetadataCache(), FakeOnlineState(true)))
        assertTrue(failRepo.getAlbumWorks(20L).isEmpty())

        shouldFail = false
        val recovered = failRepo.getAlbumWorks(20L)
        assertEquals(2, failCalls.get())
        assertEquals("Recovered", recovered[0].name)
    }

    @Test
    fun offlineReadsPersistedRawWorks() = runBlocking {
        val online = FakeOnlineState(true)
        val cache = testMetadataCache()
        val apiCalls = AtomicInteger(0)
        val api = FakeAlbumV3Api {
            apiCalls.incrementAndGet()
            sampleResponse("Cached Work")
        }

        val firstRepo = AlbumWorkRepository(api, OfflineFallback(cache, online))
        assertEquals("Cached Work", firstRepo.getAlbumWorks(30L)[0].name)
        assertEquals(1, apiCalls.get())

        online.set(false)
        val secondRepo = AlbumWorkRepository(api, OfflineFallback(cache, online))
        val offlineWorks = secondRepo.getAlbumWorks(30L)
        assertEquals(1, apiCalls.get())
        assertEquals("Cached Work", offlineWorks[0].name)
    }

    @Test
    fun memoryCacheIsBoundedTo32Entries() = runBlocking {
        val api = FakeAlbumV3Api { req -> sampleResponse("Work ${req.id}", req.id.toString()) }
        val repo = AlbumWorkRepository(api, OfflineFallback(testMetadataCache(), FakeOnlineState(true)))

        for (id in 1L..33L) {
            repo.getAlbumWorks(id)
        }
        assertNull(repo.peekWorksOfSong(1L))
        assertNotNull(repo.peekWorksOfSong(33L))
    }
}
