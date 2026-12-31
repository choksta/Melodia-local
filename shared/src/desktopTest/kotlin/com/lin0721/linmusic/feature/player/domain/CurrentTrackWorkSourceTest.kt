package com.lin0721.linmusic.feature.player.domain

import com.lin0721.linmusic.core.cache.FakeOnlineState
import com.lin0721.linmusic.core.cache.OfflineFallback
import com.lin0721.linmusic.core.cache.testMetadataCache
import com.lin0721.linmusic.core.model.Album
import com.lin0721.linmusic.core.model.EmptyBody
import com.lin0721.linmusic.core.model.Track
import com.lin0721.linmusic.core.player.NowPlaying
import com.lin0721.linmusic.core.player.PersonalFmMode
import com.lin0721.linmusic.core.player.PlayMode
import com.lin0721.linmusic.core.player.PlaySource
import com.lin0721.linmusic.core.player.PlaybackController
import com.lin0721.linmusic.core.player.QueueItem
import com.lin0721.linmusic.core.source.ExternalTrack
import com.lin0721.linmusic.core.source.MusicPlatform
import com.lin0721.linmusic.feature.player.data.PlayerRepository
import com.lin0721.linmusic.feature.player.domain.SongWikiData
import com.lin0721.linmusic.feature.playlist.data.AlbumDetailResponse
import com.lin0721.linmusic.feature.playlist.data.AlbumDetailV3Request
import com.lin0721.linmusic.feature.playlist.data.AlbumDetailV3Response
import com.lin0721.linmusic.feature.playlist.data.AlbumSubscribeRequest
import com.lin0721.linmusic.feature.playlist.data.AlbumSubscribeResponse
import com.lin0721.linmusic.feature.playlist.data.AlbumWorkRepository
import com.lin0721.linmusic.feature.playlist.data.PlaylistApi
import com.lin0721.linmusic.feature.playlist.data.PlaylistDeleteRequest
import com.lin0721.linmusic.feature.playlist.data.PlaylistDeleteResponse
import com.lin0721.linmusic.feature.playlist.data.PlaylistDetailRequest
import com.lin0721.linmusic.feature.playlist.data.PlaylistDetailResponse
import com.lin0721.linmusic.feature.playlist.data.PlaylistSubscribeRequest
import com.lin0721.linmusic.feature.playlist.data.PlaylistSubscribeResponse
import com.lin0721.linmusic.feature.playlist.data.PlaylistTracksManipulateRequest
import com.lin0721.linmusic.feature.playlist.data.PlaylistTracksManipulateResponse
import com.lin0721.linmusic.feature.playlist.data.PlaylistUpdateCoverRequest
import com.lin0721.linmusic.feature.playlist.data.PlaylistUpdateCoverResponse
import com.lin0721.linmusic.feature.playlist.data.PlaylistUpdateDescRequest
import com.lin0721.linmusic.feature.playlist.data.PlaylistUpdateDescResponse
import com.lin0721.linmusic.feature.playlist.data.PlaylistUpdateNameRequest
import com.lin0721.linmusic.feature.playlist.data.PlaylistUpdateNameResponse
import com.lin0721.linmusic.feature.playlist.data.ShowreelDto
import com.lin0721.linmusic.feature.playlist.data.ShowreelSongDto
import com.lin0721.linmusic.feature.playlist.domain.TrackWorkInfo
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.emptyFlow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestCoroutineScheduler
import kotlinx.coroutines.test.advanceUntilIdle
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import java.util.concurrent.atomic.AtomicInteger

@OptIn(ExperimentalCoroutinesApi::class)
class CurrentTrackWorkSourceTest {

    private val scheduler = TestCoroutineScheduler()
    private val scope = CoroutineScope(StandardTestDispatcher(scheduler) + SupervisorJob())
    private val controller = FakeController()
    private val detailCalls = AtomicInteger(0)

    @After
    fun tearDown() {
        scope.cancel()
    }

    @Test
    fun skipsRequestsWhenSongCannotBelongToWork() {
        val albumCalls = AtomicInteger(0)
        val current = collectCurrent(
            tracks = listOf(track(1L, 100L), track(2L, 0L), track(3L, 200L)),
            repo = workRepo {
                albumCalls.incrementAndGet()
                AlbumDetailV3Response(code = 200)
            }
        )

        controller.play(QueueItem(1L, "Pop Song", "Artist", ""))
        scheduler.advanceUntilIdle()
        controller.play(QueueItem(-5L, "QQ: Track", "Artist", "", external = ExternalTrack(id = "qq5", name = "QQ: Track", artists = "Artist", platform = MusicPlatform.QQ)))
        scheduler.advanceUntilIdle()
        controller.play(QueueItem(4L, "Podcast: Episode", "Host", "", radioId = 9L))
        scheduler.advanceUntilIdle()
        assertEquals(0, detailCalls.get())

        controller.play(QueueItem(2L, "No Album: Part", "Artist", ""))
        scheduler.advanceUntilIdle()
        assertEquals(1, detailCalls.get())
        assertEquals(0, albumCalls.get())
        assertNull(current.value)

        controller.play(QueueItem(3L, "Sonata: Allegro", "Artist", ""))
        awaitReal { albumCalls.get().takeIf { it == 1 } }
    }

    @Test
    fun usesCachedAlbumWithoutRequestingSongDetail() {
        val repo = workRepo { workResponse("First Work", "1", "I. Allegro") }
        val current = collectCurrent(tracks = emptyList(), repo = repo)
        scope.launch { repo.getAlbumWorks(10L) }
        awaitReal { repo.peekWorksOfSong(1L) }

        controller.play(QueueItem(1L, "No Separator", "Artist", ""))
        assertEquals("First Work", awaitReal { current.value }.workName)
        assertEquals(0, detailCalls.get())
    }

    @Test
    fun rapidTrackSwitchNeverLeaksPreviousWork() {
        val gates = mapOf(
            10L to CompletableDeferred<AlbumDetailV3Response>(),
            20L to CompletableDeferred<AlbumDetailV3Response>()
        )
        val repo = workRepo { gates.getValue(it.id).await() }
        val current = collectCurrent(listOf(track(1L, 10L), track(2L, 20L)), repo)

        controller.play(QueueItem(1L, "First: I. Allegro", "Artist", ""))
        scheduler.runCurrent()
        controller.play(QueueItem(2L, "Second: II. Largo", "Artist", ""))
        scheduler.runCurrent()

        gates.getValue(10L).complete(workResponse("First Work", "1", "I. Allegro"))
        awaitReal { repo.peekWorksOfSong(1L) }
        assertNull(current.value)

        gates.getValue(20L).complete(workResponse("Second Work", "2", "II. Largo"))
        val work = awaitReal { current.value }
        assertEquals(2L, work.songId)
        assertEquals("Second Work", work.workName)
        assertEquals("II. Largo", work.movementName)
    }

    @Test
    fun showsNamedWorkOnlyInMostlyComposerGroupedAlbum() {
        val repo = workRepo {
            AlbumDetailV3Response(
                code = 200,
                showreels = listOf(
                    ShowreelDto(showreelName = "作品集: Only One", songList = listOf(ShowreelSongDto("1", "M1"))),
                    ShowreelDto(showreelName = "作曲家: X", songList = listOf(ShowreelSongDto("2", "T2"), ShowreelSongDto("3", "T3")))
                )
            )
        }
        val current = collectCurrent(listOf(track(1L, 10L)), repo)
        scope.launch { repo.getAlbumWorks(10L) }
        awaitReal { repo.peekWorksOfSong(1L) }

        controller.play(QueueItem(2L, "T2", "Artist", ""))
        scheduler.advanceUntilIdle()
        assertNull(current.value)

        controller.play(QueueItem(1L, "Only One: M1", "Artist", ""))
        assertEquals("Only One", awaitReal { current.value }.workName)
    }

    private fun collectCurrent(tracks: List<Track>, repo: AlbumWorkRepository): StateFlow<TrackWorkInfo?> {
        val current = CurrentTrackWorkSource(controller, fakePlayerRepo(tracks.associateBy { it.id }), repo, scope).current
        scope.launch { current.collect {} }
        scheduler.runCurrent()
        return current
    }

    private fun track(id: Long, albumId: Long) = Track(id = id, name = "Track $id", al = Album(id = albumId, name = ""))

    private fun workRepo(handler: suspend (AlbumDetailV3Request) -> AlbumDetailV3Response) = AlbumWorkRepository(
        playlistApi = stubV3Api(handler),
        offline = OfflineFallback(testMetadataCache(), FakeOnlineState(true)),
        scope = scope
    )

    private fun workResponse(name: String, songId: String, movement: String) = AlbumDetailV3Response(
        code = 200,
        showreels = listOf(
            ShowreelDto(showreelName = "作品集: $name", songList = listOf(ShowreelSongDto(songId, movement)))
        )
    )

    // 缓存读写跑在真实 IO 线程，虚拟时间推进后仍需等待其回流
    private fun <T : Any> awaitReal(value: () -> T?): T {
        repeat(300) {
            scheduler.advanceUntilIdle()
            value()?.let { return it }
            Thread.sleep(10)
        }
        error("等待超时")
    }

    private fun fakePlayerRepo(tracks: Map<Long, Track>) = object : PlayerRepository {
        override fun getSongDetail(songId: Long): Flow<Result<Track>> {
            detailCalls.incrementAndGet()
            return tracks[songId]?.let { flowOf(Result.success(it)) } ?: emptyFlow()
        }
        override fun getSongDetails(songIds: List<Long>): Flow<Result<List<Track>>> = emptyFlow()
        override fun getSongWiki(songId: Long): Flow<Result<SongWikiData>> = emptyFlow()
        override fun getChorusStartTime(songId: Long): Flow<Result<Long?>> = flowOf(Result.success(null))
        override fun getDynamicCover(songId: Long): Flow<Result<String?>> = flowOf(Result.success(null))
        override fun getMvUrl(songId: Long, resolution: Int): Flow<Result<String?>> = flowOf(Result.success(null))
    }

    private fun stubV3Api(handler: suspend (AlbumDetailV3Request) -> AlbumDetailV3Response) = object : PlaylistApi {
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

    private class FakeController : PlaybackController {
        private val _nowPlaying = MutableStateFlow<NowPlaying?>(null)
        private val _queue = MutableStateFlow<List<QueueItem>>(emptyList())
        private val _currentItem = MutableStateFlow<QueueItem?>(null)

        override val isPlaying: StateFlow<Boolean> = MutableStateFlow(false)
        override val playWhenReady: StateFlow<Boolean> = MutableStateFlow(false)
        override val nowPlaying: StateFlow<NowPlaying?> = _nowPlaying
        override val currentPosition: StateFlow<Long> = MutableStateFlow(0L)
        override val duration: StateFlow<Long> = MutableStateFlow(0L)
        override val sleepTimerRemaining: StateFlow<Long> = MutableStateFlow(0L)
        override val playContext: StateFlow<String?> = MutableStateFlow(null)
        override val playSource: StateFlow<PlaySource?> = MutableStateFlow(null)
        override val currentIndex: StateFlow<Int> = MutableStateFlow(0)
        override val playMode: StateFlow<PlayMode> = MutableStateFlow(PlayMode.LIST_LOOP)
        override val queue: StateFlow<List<QueueItem>> = _queue
        override val currentQueueItem: StateFlow<QueueItem?> = _currentItem
        override val previousQueueItem: StateFlow<QueueItem?> = MutableStateFlow(null)
        override val nextQueueItem: StateFlow<QueueItem?> = MutableStateFlow(null)

        fun play(item: QueueItem) {
            _queue.value = listOf(item)
            _currentItem.value = item
            _nowPlaying.value = NowPlaying(item.songId.toString(), item.title, item.artist, item.coverUrl)
        }

        override suspend fun initController() = Unit
        override fun playQueue(items: List<QueueItem>, startIndex: Int, playContext: String?, source: PlaySource?, startPositionMs: Long) = Unit
        override fun playAudio(songId: Long, url: String, title: String, artist: String, coverUrl: String, startPosition: Long, playContext: String?) = Unit
        override fun addToPlayNext(items: List<QueueItem>) = Unit
        override fun appendToQueue(items: List<QueueItem>) = Unit
        override fun extendQueue(source: PlaySource, items: List<QueueItem>) = Unit
        override fun playNext() = Unit
        override fun playPrevious() = Unit
        override fun skipToPrevious() = Unit
        override fun playAtIndex(index: Int) = Unit
        override fun removeFromQueue(index: Int) = Unit
        override fun moveInQueue(from: Int, to: Int) = Unit
        override fun clearQueue() = Unit
        override fun stopAndClearQueue() = Unit
        override fun toggleShuffle() = Unit
        override fun toggleRepeat() = Unit
        override fun rotatePlayMode() = Unit
        override fun pause() = Unit
        override fun resume() = Unit
        override fun togglePlayPause() = Unit
        override fun seekTo(positionMs: Long) = Unit
        override fun reloadCurrentTrack() = Unit
        override fun setSleepTimer(minutes: Int) = Unit
        override fun setPositionUpdateInterval(intervalMs: Long) = Unit
        override fun cancelPendingSkip(): Boolean = false
        override fun disableRoaming() = Unit
        override fun disableIntelligence() = Unit
        override fun startPersonalFm(items: List<QueueItem>) = Unit
        override fun disablePersonalFm() = Unit
        override fun trashCurrentFmSong() = Unit
        override fun switchPersonalFmMode(mode: PersonalFmMode) = Unit
    }
}
