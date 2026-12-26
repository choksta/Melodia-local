package com.lin0721.linmusic.feature.recent.data

import com.lin0721.linmusic.core.auth.StoredAccount
import com.lin0721.linmusic.core.auth.UserPreferences
import com.lin0721.linmusic.core.cache.FakeOnlineState
import com.lin0721.linmusic.core.cache.OfflineFallback
import com.lin0721.linmusic.core.cache.testMetadataCache
import com.lin0721.linmusic.core.contentfilter.ContentFilter
import com.lin0721.linmusic.core.model.Artist
import com.lin0721.linmusic.core.network.NetworkStateProvider
import com.lin0721.linmusic.core.player.LocalRecentPlaylist
import com.lin0721.linmusic.core.player.PlaySource
import com.lin0721.linmusic.core.player.PlaybackPreferences
import com.lin0721.linmusic.core.player.data.PlaybackApi
import com.lin0721.linmusic.core.player.data.PlaybackRepositoryImpl
import com.lin0721.linmusic.core.preferences.SettingsPreferences
import com.lin0721.linmusic.core.source.MusicPlatform
import com.lin0721.linmusic.feature.cloud.data.CloudApi
import com.lin0721.linmusic.feature.playlist.domain.FakeUserPlaylistRepository
import com.lin0721.linmusic.feature.podcast.ui.InMemoryPreferencesStore
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.Json
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.io.File
import java.io.IOException
import java.lang.reflect.Proxy
import java.nio.file.Files

class RecentAlbumRecordTest {

    private lateinit var dir: File
    private val playbackPrefs = PlaybackPreferences(InMemoryPreferencesStore())
    private val userPrefs = UserPreferences(InMemoryPreferencesStore())

    @Before
    fun setUp() {
        dir = Files.createTempDirectory("melodia-recent-album-test").toFile()
    }

    @After
    fun tearDown() {
        dir.deleteRecursively()
    }

    private class FakeRecentApi(private val albums: RecentAlbumResponse) : RecentApi {
        override suspend fun getRecentSongs(body: RecentRecordRequest) = RecentSongResponse(code = 200)
        override suspend fun getRecentPlaylists(body: RecentRecordRequest) =
            RecentPlaylistResponse(code = 200, data = RecentPlaylistData())
        override suspend fun getRecentAlbums(body: RecentRecordRequest) = albums
    }

    private fun repository(albums: RecentAlbumResponse) = RecentRepositoryImpl(
        FakeRecentApi(albums),
        playbackPrefs,
        OfflineFallback(testMetadataCache(dir) { 1L }, FakeOnlineState(true)),
        userPrefs
    )

    private fun albumItem(id: Long, playTime: Long) =
        RecentAlbumItem(playTime, RecentAlbumInfo(id, "专辑$id", "", Artist(id = 1L, name = "歌手$id")))

    private suspend fun recordLocal(id: Long, kind: PlaySource.Kind, playTime: Long) =
        playbackPrefs.recordRecentPlaylist(LocalRecentPlaylist(id, "本地$id", playTime = playTime, kind = kind))

    @Test
    fun `专辑合并本地与服务端记录并补全歌手`() = runBlocking {
        recordLocal(1L, PlaySource.Kind.ALBUM, 3000L)
        recordLocal(1L, PlaySource.Kind.PLAYLIST, 4000L)
        val repo = repository(
            RecentAlbumResponse(200, RecentAlbumData(listOf(albumItem(2L, 2000L), albumItem(1L, 1000L))))
        )

        val albums = repo.getRecentAlbums().first().getOrThrow()
        assertEquals(listOf(1L to 3000L, 2L to 2000L), albums.map { it.id to it.playTime })
        assertEquals("歌手1", albums.first().artistName)

        val playlists = repo.getRecentPlaylists().first().getOrThrow()
        assertEquals(listOf(1L to 4000L), playlists.map { it.id to it.playTime })
    }

    @Test
    fun `服务端失败时仍返回本地专辑`() = runBlocking {
        val repo = repository(RecentAlbumResponse(code = 500))
        assertTrue(repo.getRecentAlbums().first().isFailure)

        recordLocal(1L, PlaySource.Kind.ALBUM, 3000L)
        assertEquals(listOf(1L), repo.getRecentAlbums().first().getOrThrow().map { it.id })
    }

    @Test
    fun `播放网易专辑写入本地记录且连续切歌不重复写入`() = runBlocking {
        val repo = playbackRepository()
        val album = PlaySource(PlaySource.Kind.ALBUM, 7L, "专辑", "cover")

        repo.reportStartPlay(1L, album).first()
        val recorded = playbackPrefs.recentPlaylists.first()
        assertEquals(listOf(7L to PlaySource.Kind.ALBUM), recorded.map { it.id to it.kind })

        repo.reportStartPlay(2L, album).first()
        assertEquals(recorded, playbackPrefs.recentPlaylists.first())

        repo.reportStartPlay(3L, album.copy(id = 0L)).first()
        assertEquals(recorded, playbackPrefs.recentPlaylists.first())
    }

    @Test
    fun `切换账号后只显示当前账号与无归属的记录`() = runBlocking {
        recordLocal(9L, PlaySource.Kind.ALBUM, 1L)
        val player = playbackRepository()
        val repo = repository(RecentAlbumResponse(200, RecentAlbumData()))
        val shared = PlaySource(PlaySource.Kind.ALBUM, 7L, "共同专辑")
        val playlist = PlaySource(PlaySource.Kind.PLAYLIST, 8L, "账号一歌单")

        activate(1L)
        player.reportStartPlay(1L, playlist).first()
        player.reportStartPlay(1L, shared).first()
        assertEquals(listOf(8L), repo.getRecentPlaylists().first().getOrThrow().map { it.id })

        activate(2L)
        assertTrue(repo.getRecentPlaylists().first().getOrThrow().isEmpty())
        assertEquals(listOf(9L), repo.getRecentAlbums().first().getOrThrow().map { it.id })

        player.reportStartPlay(1L, shared).first()
        assertEquals(listOf(7L, 9L), repo.getRecentAlbums().first().getOrThrow().map { it.id })
    }

    private suspend fun activate(uid: Long) = userPrefs.upsertPlatformAccount(
        StoredAccount(uid = uid, nickname = "U$uid", platform = MusicPlatform.NETEASE),
        activate = true
    )

    private fun playbackRepository() = PlaybackRepositoryImpl(
        apiService = failingApi<PlaybackApi>(),
        cloudApi = failingApi<CloudApi>(),
        settingsPreferences = SettingsPreferences(InMemoryPreferencesStore()),
        userPreferences = userPrefs,
        userPlaylistRepository = FakeUserPlaylistRepository(),
        playbackPreferences = playbackPrefs,
        contentFilter = ContentFilter(userPrefs),
        networkStateProvider = NetworkStateProvider { true },
        json = Json { ignoreUnknownKeys = true }
    )

    private inline fun <reified T> failingApi(): T = Proxy.newProxyInstance(
        T::class.java.classLoader, arrayOf(T::class.java)
    ) { _, _, _ -> throw IOException("网络不可用") } as T
}
