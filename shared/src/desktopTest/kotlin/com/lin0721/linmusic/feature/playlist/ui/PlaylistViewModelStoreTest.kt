package com.lin0721.linmusic.feature.playlist.ui

import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.lifecycle.ViewModelStore
import androidx.lifecycle.viewModelScope
import com.lin0721.linmusic.core.auth.FakeAuthRepository
import com.lin0721.linmusic.core.auth.StoredAccount
import com.lin0721.linmusic.core.auth.SyncProfileAfterLoginUseCase
import com.lin0721.linmusic.core.auth.UserPreferences
import com.lin0721.linmusic.core.cache.FakeOnlineState
import com.lin0721.linmusic.core.cache.OfflineFallback
import com.lin0721.linmusic.core.cache.testMetadataCache
import com.lin0721.linmusic.core.comment.data.CommentRepository
import com.lin0721.linmusic.core.comment.data.CommentSortType
import com.lin0721.linmusic.core.comment.data.CommentsResponse
import com.lin0721.linmusic.core.comment.data.CommentsV2Data
import com.lin0721.linmusic.core.comment.data.FloorCommentsData
import com.lin0721.linmusic.core.download.recognition.DownloadRecognizer
import com.lin0721.linmusic.core.download.recognition.LocalAudioIndexStore
import com.lin0721.linmusic.core.librarystore.LibraryStoreCoordinator
import com.lin0721.linmusic.core.librarystore.PlaylistContentKey
import com.lin0721.linmusic.core.librarystore.PlaylistContentStore
import com.lin0721.linmusic.core.model.Album
import com.lin0721.linmusic.core.model.Artist
import com.lin0721.linmusic.core.model.PlaylistCreator
import com.lin0721.linmusic.core.model.PlaylistDetail
import com.lin0721.linmusic.core.model.PlaylistTrackId
import com.lin0721.linmusic.core.model.Track
import com.lin0721.linmusic.core.network.OnlineStateProvider
import com.lin0721.linmusic.core.offline.CachedAudioIndex
import com.lin0721.linmusic.core.offline.OfflinePlayability
import com.lin0721.linmusic.core.platform.PlaylistId
import com.lin0721.linmusic.core.platform.TrackId
import com.lin0721.linmusic.core.platform.UnifiedPlaylist
import com.lin0721.linmusic.core.platform.UnifiedTrack
import com.lin0721.linmusic.core.platform.repository.PlatformPlaylistRepository
import com.lin0721.linmusic.core.platform.repository.PlatformPlaylistRouter
import com.lin0721.linmusic.core.platform.repository.PlaylistTrackPage
import com.lin0721.linmusic.core.player.PersonalFmMode
import com.lin0721.linmusic.core.player.PlaySource
import com.lin0721.linmusic.core.player.data.PlaybackRepository
import com.lin0721.linmusic.core.player.data.SongPlaybackInfo
import com.lin0721.linmusic.core.player.domain.LyricLine
import com.lin0721.linmusic.core.playlistexternal.ExternalSongLikes
import com.lin0721.linmusic.core.playlistexternal.PlaylistExternalTrackStore
import com.lin0721.linmusic.core.playlistmutation.PlaylistMutationBus
import com.lin0721.linmusic.core.plugin.ExtensionRegistry
import com.lin0721.linmusic.core.plugin.PluginContent
import com.lin0721.linmusic.core.preferences.PreferencesStores
import com.lin0721.linmusic.core.songlike.LikeSongListRequest
import com.lin0721.linmusic.core.songlike.LikeSongListResponse
import com.lin0721.linmusic.core.songlike.LikeSongRequest
import com.lin0721.linmusic.core.songlike.LikeSongResponse
import com.lin0721.linmusic.core.songlike.LoadLikedSongIdsUseCase
import com.lin0721.linmusic.core.songlike.SongLikeApi
import com.lin0721.linmusic.core.songlike.SongLikeRepositoryImpl
import com.lin0721.linmusic.core.source.MusicPlatform
import com.lin0721.linmusic.feature.home.data.DailySong
import com.lin0721.linmusic.feature.home.data.HomeRepository
import com.lin0721.linmusic.feature.home.data.PersonalizedData
import com.lin0721.linmusic.feature.home.domain.HomeBlockPage
import com.lin0721.linmusic.feature.home.domain.ToplistInfo
import com.lin0721.linmusic.feature.library.data.AlbumSubItem
import com.lin0721.linmusic.feature.library.data.LibraryRepository
import com.lin0721.linmusic.feature.library.data.UserRecordTrack
import com.lin0721.linmusic.feature.library.data.UserSubcountResponse
import com.lin0721.linmusic.feature.playlist.data.AlbumDetailV3Response
import com.lin0721.linmusic.feature.playlist.data.AlbumWorkRepository
import com.lin0721.linmusic.feature.playlist.data.FakeAlbumV3Api
import com.lin0721.linmusic.feature.playlist.data.PlaylistRepository
import com.lin0721.linmusic.feature.playlist.data.ShowreelDto
import com.lin0721.linmusic.feature.playlist.data.ShowreelSongDto
import com.lin0721.linmusic.feature.playlist.domain.CreatePlaylistAndAddSongUseCase
import com.lin0721.linmusic.feature.playlist.domain.FakeCreateRepository
import com.lin0721.linmusic.feature.playlist.domain.FakeSongDownloader
import com.lin0721.linmusic.feature.playlist.domain.FakeUserPlaylistRepository
import com.lin0721.linmusic.feature.playlist.domain.SongCollectDelegate
import com.lin0721.linmusic.feature.playlist.domain.TrackBatchActionsDelegate
import com.lin0721.linmusic.feature.playlist.domain.UpdatePlaylistCoverUseCase
import com.lin0721.linmusic.feature.podcast.ui.FakePlaybackController
import com.lin0721.linmusic.feature.podcast.ui.InMemoryPreferencesStore
import com.lin0721.linmusic.feature.podcast.ui.testResourceProvider
import com.lin0721.linmusic.feature.search.data.SearchRepository
import com.lin0721.linmusic.feature.search.domain.HotSearch
import com.lin0721.linmusic.feature.search.domain.PlaylistTag
import com.lin0721.linmusic.feature.search.domain.SearchPageResult
import com.lin0721.linmusic.feature.search.domain.SearchSuggestion
import com.lin0721.linmusic.feature.search.domain.SearchType
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.onEach
import kotlinx.coroutines.job
import kotlinx.coroutines.joinAll
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.setMain
import kotlinx.coroutines.withTimeout
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.io.File
import java.lang.reflect.Proxy
import java.nio.file.Files

@OptIn(ExperimentalCoroutinesApi::class)
class PlaylistViewModelStoreTest {

    private lateinit var dir: File
    private lateinit var storeScope: CoroutineScope
    private val testDispatcher = UnconfinedTestDispatcher()
    private val vmStores = mutableListOf<ViewModelStore>()
    private var nowMs = 1_000_000L

    @Before
    fun setUp() {
        Dispatchers.setMain(testDispatcher)
        dir = Files.createTempDirectory("melodia-playlist-vm-store-test").toFile()
        storeScope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    }

    @After
    fun tearDown() {
        val vmJobs = vmStores.mapNotNull { it["vm"]?.viewModelScope?.coroutineContext?.job }
        vmStores.forEach { it.clear() }
        // 等后台任务全部结束再重置，否则残留任务的异常会算到后面的测试上
        runBlocking { vmJobs.joinAll() }
        vmStores.clear()
        storeScope.cancel()
        dir.deleteRecursively()
        Dispatchers.resetMain()
    }

    private fun track(id: Long, name: String = "Song $id") = Track(
        id = id,
        name = name,
        ar = listOf(Artist(id = 10L, name = "Singer")),
        al = Album(id = 20L, name = "Album", picUrl = "https://example.com/$id.jpg")
    )

    private suspend fun <T> waitUntil(timeoutMs: Long = 3_000L, condition: () -> T?): T =
        withTimeout(timeoutMs) {
            while (true) {
                condition()?.let { return@withTimeout it }
                delay(10)
            }
            @Suppress("UNREACHABLE_CODE")
            error("unreachable")
        }

    private class FakeStorePlaylistRepo : PlaylistRepository {
        var playlistDetailHandler: suspend (Long) -> Result<PlaylistDetail> = { id ->
            Result.success(PlaylistDetail(id = id, name = "Playlist $id"))
        }
        var albumDetailHandler: suspend (Long) -> Result<PlaylistDetail> = { id ->
            Result.success(PlaylistDetail(id = id, name = "Album $id"))
        }
        var loadMoreHandler: suspend (List<Long>) -> Result<List<Track>> = { ids ->
            Result.success(emptyList())
        }
        var manipulateHandler: suspend (String, Long, List<Long>) -> Result<Unit> = { _, _, _ ->
            Result.success(Unit)
        }
        var playlistFetchCount = 0

        override fun getPlaylistDetail(id: Long): Flow<Result<PlaylistDetail>> = flow {
            playlistFetchCount++
            emit(playlistDetailHandler(id))
        }

        override fun loadMoreTracks(trackIds: List<Long>): Flow<Result<List<Track>>> = flow {
            emit(loadMoreHandler(trackIds))
        }

        override fun loadAllTracks(detail: PlaylistDetail): Flow<Result<List<Track>>> =
            flowOf(Result.success(detail.tracks))

        override fun getAlbumDetail(id: Long): Flow<Result<PlaylistDetail>> = flow {
            emit(albumDetailHandler(id))
        }

        override fun subscribePlaylist(playlistId: Long, subscribe: Boolean): Flow<Result<Unit>> =
            flowOf(Result.success(Unit))

        override fun subscribeAlbum(albumId: Long, subscribe: Boolean): Flow<Result<Unit>> =
            flowOf(Result.success(Unit))

        override fun manipulatePlaylistTracks(op: String, playlistId: Long, trackIds: List<Long>): Flow<Result<Unit>> = flow {
            emit(manipulateHandler(op, playlistId, trackIds))
        }

        override fun renamePlaylist(playlistId: Long, name: String): Flow<Result<Unit>> = flowOf(Result.success(Unit))
        override fun updateDescription(playlistId: Long, desc: String): Flow<Result<Unit>> = flowOf(Result.success(Unit))
        override fun deletePlaylist(playlistId: Long): Flow<Result<Unit>> = flowOf(Result.success(Unit))
        override fun updatePlaylistCover(playlistId: Long, coverImgId: Long): Flow<Result<String>> = flowOf(Result.success(""))
    }

    private class FakeSongLikeApiImpl : SongLikeApi {
        var shouldSucceed = true
        override suspend fun likeSong(body: LikeSongRequest): LikeSongResponse =
            LikeSongResponse(code = if (shouldSucceed) 200 else 500)

        override suspend fun getLikedSongIds(body: LikeSongListRequest): LikeSongListResponse =
            LikeSongListResponse(code = 200, ids = emptyList())
    }

    private class Harness(
        val dir: File,
        val storeScope: CoroutineScope,
        val nowMsProvider: () -> Long,
        val vmStores: MutableList<ViewModelStore>,
        val prefs: UserPreferences = UserPreferences(InMemoryPreferencesStore()),
        qqRepo: PlatformPlaylistRepository? = null,
        externalStoreOverride: PlaylistExternalTrackStore? = null
    ) {
        val externalStore = externalStoreOverride
            ?: PlaylistExternalTrackStore(PreferencesStores.get(File(dir, "ext.preferences_pb")))
        val platformRouter = qqRepo?.let { PlatformPlaylistRouter(mapOf(MusicPlatform.QQ to it), externalStore = externalStore) }
        val playlistRepo = FakeStorePlaylistRepo()
        val coordinator = LibraryStoreCoordinator(prefs, storeScope)
        val contentStore = PlaylistContentStore(
            playlistRepository = playlistRepo,
            platformPlaylistRouter = platformRouter,
            userPreferences = prefs,
            metadataCache = testMetadataCache(dir) { 1L },
            onlineState = FakeOnlineState(true),
            ttlMs = 60_000L,
            diskWriteDebounceMs = 0L,
            nowMs = nowMsProvider,
            scope = storeScope,
            coordinator = coordinator
        )
        val songLikeApi = FakeSongLikeApiImpl()
        val likeRepo = SongLikeRepositoryImpl(
            apiService = songLikeApi,
            externalLikes = ExternalSongLikes(externalStore, prefs) { emptyList() },
            scope = storeScope,
            userPreferences = prefs,
            playlistContentStoreProvider = { contentStore }
        )
        val createAndAdd = CreatePlaylistAndAddSongUseCase(
            createRepository = FakeCreateRepository(),
            playlistRepository = playlistRepo,
            playlistMutationBus = PlaylistMutationBus(),
            playlistContentStore = contentStore
        )
        val player = FakePlaybackController()
        val batchActions = TrackBatchActionsDelegate(
            playlistRepository = playlistRepo,
            playerManager = player,
            songDownloadManager = FakeSongDownloader(),
            songLikeRepository = likeRepo,
            createPlaylistAndAddSongUseCase = createAndAdd,
            userPlaylistRepository = FakeUserPlaylistRepository(),
            userPreferences = prefs,
            resourceProvider = testResourceProvider,
            externalStore = externalStore,
            playlistContentStore = contentStore
        )
        val collectDelegate = SongCollectDelegate(
            userPlaylistRepository = FakeUserPlaylistRepository(),
            playlistRepository = playlistRepo,
            songLikeRepository = likeRepo,
            createPlaylistAndAddSongUseCase = createAndAdd,
            userPreferences = prefs,
            resourceProvider = testResourceProvider,
            externalStore = externalStore,
            externalSongLikes = ExternalSongLikes(externalStore, prefs) { emptyList() },
            playlistContentStore = contentStore
        )
        var collectedAlbums: List<Long> = emptyList()

        fun createVm(albumWorkRepository: AlbumWorkRepository? = null): PlaylistViewModel {
            val vm = PlaylistViewModel(
                songCollectDelegate = collectDelegate,
                syncProfileAfterLoginUseCase = SyncProfileAfterLoginUseCase(prefs, FakeAuthRepository()),
                loadLikedSongIdsUseCase = LoadLikedSongIdsUseCase(prefs, likeRepo),
                homeRepository = StubHome(),
                libraryRepository = object : StubLibrary() {
                    override fun getCollectedAlbums(limit: Int): Flow<Result<List<AlbumSubItem>>> =
                        flowOf(Result.success(collectedAlbums.map { AlbumSubItem(id = it, name = "A$it") }))
                },
                commentRepository = StubComment(),
                playlistRepository = playlistRepo,
                songLikeRepository = likeRepo,
                playbackRepository = StubPlayback(),
                createPlaylistAndAddSongUseCase = createAndAdd,
                updatePlaylistCoverUseCase = UpdatePlaylistCoverUseCase(StubCloudUpload(), com.lin0721.linmusic.feature.cloud.upload.NosUploadClient(), playlistRepo),
                playerManager = player,
                userPreferences = prefs,
                resourceProvider = testResourceProvider,
                playlistMutationBus = PlaylistMutationBus(),
                searchRepository = StubSearch(),
                songDownloadManager = FakeSongDownloader(),
                offlinePlayability = OfflinePlayability(
                    onlineState = object : OnlineStateProvider {
                        override val online: StateFlow<Boolean> = MutableStateFlow(true)
                    },
                    index = CachedAudioIndex { emptySet() }
                ),
                trackBatchActions = batchActions,
                externalStore = externalStore,
                pluginContent = PluginContent(ExtensionRegistry()),
                downloadRecognizer = DownloadRecognizer(
                    indexStore = LocalAudioIndexStore(File(dir, "idx.json")),
                    records = { emptyList() },
                    addRecords = {},
                    isAlive = { false }
                ),
                platformPlaylistRouter = platformRouter,
                playlistContentStore = contentStore,
                albumWorkRepository = albumWorkRepository
            )
            vmStores.add(ViewModelStore().also { it.put("vm", vm) })
            return vm
        }
    }

    private fun newHarness(
        prefs: UserPreferences = UserPreferences(InMemoryPreferencesStore()),
        qqRepo: PlatformPlaylistRepository? = null,
        externalStore: PlaylistExternalTrackStore? = null
    ) = Harness(dir, storeScope, { nowMs }, vmStores, prefs, qqRepo, externalStore)

    private fun qqTrack(idx: Int) = UnifiedTrack(id = TrackId.qq("MID_$idx"), name = "QQ $idx", durationMs = 1_000L)

    // 共 5 首，每页 2 首
    private class PagedQqRepo(
        private val trackOf: (Int) -> UnifiedTrack,
        private val onPage: suspend (String) -> Unit = {}
    ) : PlatformPlaylistRepository by unsupportedPlatformRepo() {
        var failNext = false
        val requestedCursors = mutableListOf<String>()

        override fun getPlaylistDetail(playlistId: PlaylistId): Flow<Result<UnifiedPlaylist>> {
            val tracks = (0 until 2).map(trackOf)
            return flowOf(
                Result.success(
                    UnifiedPlaylist(
                        id = playlistId,
                        name = "QQ歌单",
                        tracks = tracks,
                        trackCount = 5,
                        trackIds = tracks.map { it.id },
                        nextPageCursor = "2",
                        pagingInitialized = true
                    )
                )
            )
        }

        override fun loadTrackPage(playlistId: PlaylistId, cursor: String): Flow<Result<PlaylistTrackPage>> = flow {
            requestedCursors += cursor
            onPage(cursor)
            if (failNext) {
                failNext = false
                emit(Result.failure(IllegalStateException("网络异常")))
                return@flow
            }
            val start = cursor.toInt()
            val end = minOf(start + 2, 5)
            emit(Result.success(PlaylistTrackPage((start until end).map(trackOf), 5, end.toString().takeIf { end < 5 })))
        }
    }

    private fun workRepository(handler: suspend (Long) -> AlbumDetailV3Response) = AlbumWorkRepository(
        FakeAlbumV3Api { handler(it.id) },
        OfflineFallback(testMetadataCache(dir) { 1L }, FakeOnlineState(true)),
        storeScope
    )

    private fun showreel(name: String, vararg ids: Long) = ShowreelDto(
        showreelName = "作品集: $name",
        songList = ids.map { ShowreelSongDto(it.toString(), "$it. Allegro") }
    )

    @Test
    fun `播放作品时队列只含该作品`() = runBlocking {
        val harness = newHarness()
        harness.playlistRepo.albumDetailHandler = { id ->
            Result.success(PlaylistDetail(id = id, name = "Album $id", tracks = (1L..4L).map { track(it) }))
        }
        val vm = harness.createVm(workRepository {
            AlbumDetailV3Response(200, listOf(showreel("A", 1L, 2L), showreel("B", 3L, 4L)))
        })
        vm.loadPlaylist(50L, isAlbum = true)
        val works = waitUntil { vm.albumWorks.value.takeIf { it.size == 2 } }

        vm.playWork(works[1])
        val call = harness.player.queueCalls.single()
        assertEquals(0, call.startIndex)
        assertEquals(listOf(3L, 4L), call.items.map { it.songId })
        assertEquals(listOf("Song 3", "Song 4"), call.items.map { it.title })
    }

    @Test
    fun `分组请求失败后重新加载会重试，切换专辑清空分组`() = runBlocking {
        val harness = newHarness()
        harness.playlistRepo.albumDetailHandler = { id ->
            Result.success(PlaylistDetail(id = id, name = "Album $id", tracks = listOf(track(1L))))
        }
        var calls = 0
        val vm = harness.createVm(workRepository { id ->
            calls++
            when {
                id != 50L -> AlbumDetailV3Response(200)
                calls == 1 -> AlbumDetailV3Response(500)
                else -> AlbumDetailV3Response(200, listOf(showreel("A", 1L)))
            }
        })
        vm.loadPlaylist(50L, isAlbum = true)
        waitUntil { calls.takeIf { it == 1 } }
        waitUntil {
            vm.loadPlaylist(50L, isAlbum = true)
            vm.albumWorks.value.takeIf { it.isNotEmpty() }
        }

        vm.loadPlaylist(51L, isAlbum = true)
        waitUntil { (vm.uiState.value as? PlaylistUiState.Success)?.takeIf { it.playlist.id == 51L } }
        assertTrue(vm.albumWorks.value.isEmpty())
    }

    @Test
    fun `平台歌单滑动加载失败保留已加载曲目，重试从同一页继续`() = runBlocking {
        val repo = PagedQqRepo(::qqTrack)
        val vm = newHarness(qqRepo = repo).createVm()
        vm.loadEntity("qq:999", isAlbum = false)
        val first = waitUntil { vm.uiState.value as? PlaylistUiState.Success }
        assertTrue(first.hasMoreTracks)
        assertEquals(5, first.totalTrackCount)

        repo.failNext = true
        vm.loadMoreTracks()
        val failed = waitUntil { (vm.uiState.value as? PlaylistUiState.Success)?.takeIf { it.loadMoreTracksError != null } }
        assertEquals(2, failed.playlist.tracks.size)
        assertFalse(failed.isLoadingMoreTracks)

        vm.loadMoreTracks()
        waitUntil { (vm.uiState.value as? PlaylistUiState.Success)?.takeIf { it.playlist.tracks.size == 4 && !it.isLoadingMoreTracks } }
        vm.loadMoreTracks()
        val done = waitUntil { (vm.uiState.value as? PlaylistUiState.Success)?.takeIf { it.playlist.tracks.size == 5 } }
        assertFalse(done.hasMoreTracks)
        assertEquals(listOf("2", "2", "4"), repo.requestedCursors)
    }

    @Test
    fun `平台歌单补全后回调能取到全部曲目映射，失败则不回调`() = runBlocking {
        val repo = PagedQqRepo(::qqTrack)
        val vm = newHarness(qqRepo = repo).createVm()
        vm.loadEntity("qq:999", isAlbum = false)
        waitUntil { vm.uiState.value as? PlaylistUiState.Success }

        var readyCount = 0
        var mapped: List<TrackId?> = emptyList()
        repo.failNext = true
        vm.ensureAllTracksLoaded { readyCount++ }
        waitUntil { (vm.uiState.value as? PlaylistUiState.Success)?.takeIf { repo.requestedCursors.size == 1 && !it.isLoadingMoreTracks } }
        assertEquals(0, readyCount)

        vm.ensureAllTracksLoaded { all ->
            mapped = all.map { vm.unifiedTracks.value[it.id]?.id }
            readyCount++
        }
        waitUntil { readyCount.takeIf { it == 1 } }
        assertEquals((0 until 5).map { TrackId.qq("MID_$it") }, mapped)
    }

    @Test
    fun `平台歌单加载分页期间被刷新，旧结果作废且仍可继续加载`() = runBlocking {
        val gate = CompletableDeferred<Unit>()
        val repo = PagedQqRepo(::qqTrack) { if (!gate.isCompleted) gate.await() }
        val h = newHarness(qqRepo = repo, externalStore = PlaylistExternalTrackStore(slowPreferencesStore()))
        val vm = h.createVm()
        vm.loadEntity("qq:999", isAlbum = false)
        waitUntil { vm.uiState.value as? PlaylistUiState.Success }

        vm.loadMoreTracks()
        waitUntil { repo.requestedCursors.size.takeIf { it == 1 } }
        h.contentStore.refresh(PlaylistContentKey.Playlist(PlaylistId.of(MusicPlatform.QQ, "999")), force = true).getOrThrow()
        gate.complete(Unit)
        delay(300)
        val afterRefresh = vm.uiState.value as PlaylistUiState.Success
        assertFalse(afterRefresh.isLoadingMoreTracks)
        assertEquals(2, afterRefresh.playlist.tracks.size)

        vm.loadMoreTracks()
        waitUntil { (vm.uiState.value as? PlaylistUiState.Success)?.takeIf { it.playlist.tracks.size == 4 } }
        Unit
    }

    @Test
    fun `网易云歌单加载分页期间被刷新，加载状态不被旧快照写回`() = runBlocking {
        val h = newHarness(prefs = UserPreferences(slowPreferencesStore()))
        h.playlistRepo.playlistDetailHandler = { id ->
            Result.success(
                PlaylistDetail(
                    id = id,
                    name = "歌单$id",
                    tracks = listOf(track(1L), track(2L)),
                    trackIds = listOf(PlaylistTrackId(1L), PlaylistTrackId(2L), PlaylistTrackId(3L)),
                    trackCount = 3
                )
            )
        }
        val gate = CompletableDeferred<Unit>()
        var requested = false
        h.playlistRepo.loadMoreHandler = { ids ->
            requested = true
            gate.await()
            Result.success(ids.map { track(it) })
        }
        val vm = h.createVm()
        vm.loadPlaylist(10L)
        waitUntil { vm.uiState.value as? PlaylistUiState.Success }

        vm.loadMoreTracks()
        waitUntil { requested.takeIf { it } }
        h.contentStore.refresh(PlaylistContentKey.Playlist(PlaylistId.netease(10L)), force = true).getOrThrow()
        gate.complete(Unit)
        delay(400)
        val settled = vm.uiState.value as PlaylistUiState.Success
        assertFalse(settled.isLoadingMoreTracks)
        assertEquals(listOf(1L, 2L, 3L), settled.playlist.tracks.map { it.id })
    }

    @Test
    fun `普通歌单加载与分页、专辑模式`() = runBlocking {
        val h = newHarness()
        h.playlistRepo.playlistDetailHandler = { id ->
            Result.success(
                PlaylistDetail(
                    id = id,
                    name = "歌单$id",
                    tracks = listOf(track(1L), track(2L)),
                    trackIds = listOf(PlaylistTrackId(1L), PlaylistTrackId(2L), PlaylistTrackId(3L)),
                    trackCount = 3
                )
            )
        }
        h.playlistRepo.loadMoreHandler = { ids ->
            Result.success(ids.map { track(it) })
        }
        h.collectedAlbums = listOf(77L)
        h.playlistRepo.albumDetailHandler = { id ->
            Result.success(PlaylistDetail(id = id, name = "专辑$id", tracks = listOf(track(10L))))
        }

        val vm = h.createVm()
        vm.loadPlaylist(10L)
        val loaded = waitUntil { (vm.uiState.value as? PlaylistUiState.Success)?.takeIf { it.playlist.tracks.size == 2 } }
        assertEquals(listOf(3L), loaded.pendingTrackIds)

        vm.loadMoreTracks()
        val paged = waitUntil { (vm.uiState.value as? PlaylistUiState.Success)?.takeIf { it.playlist.tracks.size == 3 } }
        assertTrue(paged.pendingTrackIds.isEmpty())

        // 专辑模式
        vm.loadPlaylist(77L, isAlbum = true)
        val albumState = waitUntil {
            (vm.uiState.value as? PlaylistUiState.Success)?.takeIf { it.playlist.id == 77L && it.isSubscribed }
        }
        assertEquals("专辑77", albumState.playlist.name)
    }

    @Test
    fun `再次进入不出现Loading，增量合并保持引用且不清空选择模式`() = runBlocking {
        val h = newHarness()
        val t1 = track(1L, "Keep1")
        val t2 = track(2L, "Keep2")
        var round = 0
        val refreshGate = CompletableDeferred<Unit>()
        h.playlistRepo.playlistDetailHandler = { id ->
            round++
            if (round == 1) {
                Result.success(
                    PlaylistDetail(
                        id = id,
                        name = "P",
                        tracks = listOf(t1, t2),
                        trackIds = listOf(PlaylistTrackId(1L), PlaylistTrackId(2L)),
                        trackCount = 2
                    )
                )
            } else {
                refreshGate.await()
                Result.success(
                    PlaylistDetail(
                        id = id,
                        name = "P",
                        tracks = listOf(track(1L, "New1"), track(2L, "New2"), track(3L, "Added3")),
                        trackIds = listOf(PlaylistTrackId(1L), PlaylistTrackId(2L), PlaylistTrackId(3L)),
                        trackCount = 3
                    )
                )
            }
        }

        val vm1 = h.createVm()
        vm1.loadPlaylist(20L)
        waitUntil { vm1.uiState.value as? PlaylistUiState.Success }

        // 再次进入同一歌单（新 VM 实例，TTL 未过）：直接命中缓存，不经过 Loading
        val vm2 = h.createVm()
        val observedStates = mutableListOf<PlaylistUiState>()
        val collectJob = launch { vm2.uiState.collect { observedStates += it } }
        vm2.loadPlaylist(20L)
        waitUntil { vm2.uiState.value as? PlaylistUiState.Success }
        assertFalse(observedStates.any { it is PlaylistUiState.Loading })

        // 进入选择模式并选中 t1
        vm2.enterSelection(1L)
        assertTrue(vm2.selection.value.active)
        assertEquals(setOf(1L), vm2.selection.value.selectedIds)

        // 超过 TTL 后触发后台刷新
        nowMs += 120_000L
        h.contentStore.observe(PlaylistContentKey.Playlist(PlaylistId.netease(20L)))
        refreshGate.complete(Unit)

        val refreshed = waitUntil {
            (vm2.uiState.value as? PlaylistUiState.Success)?.takeIf { it.playlist.tracks.size == 3 }
        }
        // 未变曲目保持同一对象引用
        assertSame(t1, refreshed.playlist.tracks[0])
        assertSame(t2, refreshed.playlist.tracks[1])
        // 选择模式不被清空
        assertTrue(vm2.selection.value.active)
        assertEquals(setOf(1L), vm2.selection.value.selectedIds)
        collectJob.cancel()
    }

    @Test
    fun `从别处加歌后已打开页面立即更新，删除乐观更新与失败回滚`() = runBlocking {
        val h = newHarness()
        h.playlistRepo.playlistDetailHandler = { id ->
            Result.success(
                PlaylistDetail(
                    id = id,
                    name = "P",
                    tracks = listOf(track(1L), track(2L)),
                    trackIds = listOf(PlaylistTrackId(1L), PlaylistTrackId(2L)),
                    trackCount = 2
                )
            )
        }

        val vm = h.createVm()
        vm.loadPlaylist(30L)
        waitUntil { vm.uiState.value as? PlaylistUiState.Success }

        // 从别处（TrackBatchActionsDelegate）向该歌单加歌
        val added = h.batchActions.addToPlaylist(30L, listOf(track(3L))) {}
        assertTrue(added)
        val afterAdd = waitUntil {
            (vm.uiState.value as? PlaylistUiState.Success)?.takeIf { it.playlist.tracks.size == 3 }
        }
        assertEquals(listOf(3L, 1L, 2L), afterAdd.playlist.tracks.map { it.id })

        // 删除乐观更新 + 失败回滚 + toast
        val deleteGate = CompletableDeferred<Result<Unit>>()
        h.playlistRepo.manipulateHandler = { _, _, _ -> deleteGate.await() }
        val toasts = mutableListOf<String>()
        val toastJob = launch(start = kotlinx.coroutines.CoroutineStart.UNDISPATCHED) { vm.toastEvent.collect { toasts += it } }

        vm.removeTrackFromPlaylist(30L, 2L)
        // 乐观立即消失
        val optimistic = waitUntil {
            (vm.uiState.value as? PlaylistUiState.Success)?.takeIf { it.playlist.tracks.size == 2 }
        }
        assertEquals(listOf(3L, 1L), optimistic.playlist.tracks.map { it.id })

        // 远端失败后回滚
        deleteGate.complete(Result.failure(IllegalStateException("删除失败")))
        val rolledBack = waitUntil {
            (vm.uiState.value as? PlaylistUiState.Success)?.takeIf { it.playlist.tracks.size == 3 }
        }
        assertEquals(listOf(3L, 1L, 2L), rolledBack.playlist.tracks.map { it.id })
        waitUntil { toasts.firstOrNull() }
        toastJob.cancel()
    }

    @Test
    fun `我喜欢的音乐取消红心后歌曲立即消失`() = runBlocking {
        // 先写入激活账号再构造 Harness，避免 LibraryStoreCoordinator 异步收到账号切换后清空刚加载的歌单缓存
        val prefs = UserPreferences(InMemoryPreferencesStore())
        prefs.upsertPlatformAccount(
            StoredAccount(uid = 500L, nickname = "Tester", platform = MusicPlatform.NETEASE),
            activate = true
        )
        val h = newHarness(prefs)
        h.playlistRepo.playlistDetailHandler = { id ->
            Result.success(
                PlaylistDetail(
                    id = id,
                    name = "Tester喜欢的音乐",
                    creator = PlaylistCreator(userId = 500L, nickname = "Tester"),
                    tracks = listOf(track(101L), track(102L)),
                    trackIds = listOf(PlaylistTrackId(101L), PlaylistTrackId(102L)),
                    trackCount = 2
                )
            )
        }

        val vm = h.createVm()
        vm.loadPlaylist(999L)
        waitUntil { (vm.uiState.value as? PlaylistUiState.Success)?.takeIf { it.playlist.tracks.size == 2 } }

        val fetchCountBefore = h.playlistRepo.playlistFetchCount
        vm.toggleLikeSong(101L, isLike = false)

        val afterUnlike = waitUntil {
            (vm.uiState.value as? PlaylistUiState.Success)?.takeIf { it.playlist.tracks.size == 1 }
        }
        assertEquals(listOf(102L), afterUnlike.playlist.tracks.map { it.id })
        // 不整单重拉
        assertEquals(fetchCountBefore, h.playlistRepo.playlistFetchCount)
    }

    private open class StubHome : HomeRepository {
        override fun getHomeBlockPage(refresh: Boolean, cursor: String) = flowOf(Result.failure<HomeBlockPage>(UnsupportedOperationException()))
        override fun getPersonalizedPlaylists() = flowOf(Result.success(PersonalizedData()))
        override fun getToplistDetail() = flowOf(Result.success(emptyList<ToplistInfo>()))
        override fun getDailyRecommendSongs() = flowOf(Result.success(emptyList<DailySong>()))
        override fun dislikeDailySong(songId: Long) = flowOf(Result.success(Unit))
        override fun getHistoryRecommendDates() = flowOf(Result.success(emptyList<String>()))
        override fun getHistoryRecommendDetail(date: String) = flowOf(Result.success(emptyList<DailySong>()))
        override fun getDailySongCategoryConfigs() = flowOf(Result.success(emptyList<com.lin0721.linmusic.feature.home.domain.DailySongCategory>()))
        override fun getCategoryDailySongs() = flowOf(Result.success(com.lin0721.linmusic.feature.home.domain.CategoryDailySongs(null, emptyList())))
        override fun saveDailySongCategoryTags(categoryId: Long, tagIds: List<Long>) = flowOf(Result.success(Unit))
        override fun resolveRadarPlaylist(current: com.lin0721.linmusic.feature.home.data.PersonalizedPlaylist?) =
            flowOf(Result.success(current))
    }

    private open class StubLibrary : LibraryRepository {
        override fun getUserRecord(uid: Long, type: Int) = flowOf(Result.success(emptyList<UserRecordTrack>()))
        override fun getCollectedAlbums(limit: Int) = flowOf(Result.success(emptyList<AlbumSubItem>()))
        override fun getUserSubcount() = flowOf(Result.success(UserSubcountResponse()))
    }

    private class StubComment : CommentRepository {
        override fun getComments(songId: Long, limit: Int, offset: Int) = flowOf(Result.success(CommentsResponse()))
        override fun getComments(threadId: String, limit: Int, offset: Int) = flowOf(Result.success(CommentsResponse()))
        override fun likeComment(threadId: String, commentId: Long, like: Boolean) = flowOf(Result.success(Unit))
        override fun getCommentsV2(threadId: String, pageNo: Int, pageSize: Int, cursor: String, sortType: CommentSortType) =
            flowOf(Result.success(CommentsV2Data(comments = emptyList(), totalCount = 0, hasMore = false, cursor = "")))
        override fun getFloorComments(threadId: String, parentCommentId: Long, time: Long, limit: Int) =
            flowOf(Result.success(FloorCommentsData(comments = emptyList(), hasMore = false, totalCount = 0)))
        override fun addComment(threadId: String, content: String) = flowOf(Result.success<com.lin0721.linmusic.core.model.CommentItem?>(null))
        override fun replyComment(threadId: String, commentId: Long, content: String) = flowOf(Result.success<com.lin0721.linmusic.core.model.CommentItem?>(null))
        override fun deleteComment(threadId: String, commentId: Long) = flowOf(Result.success(Unit))
    }

    private class StubPlayback : PlaybackRepository {
        override val playlistRecorded: SharedFlow<Long> = MutableSharedFlow()
        override fun getSongUrl(songId: Long) = flowOf(Result.success(""))
        override fun getSongPlaybackInfo(songId: Long) = flowOf(Result.failure<SongPlaybackInfo>(UnsupportedOperationException()))
        override fun getLyrics(songId: Long) = flowOf(Result.success(emptyList<LyricLine>()))
        override fun getRawLyrics(songId: Long) = flowOf(Result.success(""))
        override fun getSongDetail(songId: Long) = flowOf(Result.failure<Track>(UnsupportedOperationException()))
        override fun getSimilarSongs(songId: Long) = flowOf(Result.success(emptyList<Track>()))
        override fun getIntelligenceSongs(songId: Long, playlistId: Long) = flowOf(Result.success(emptyList<Track>()))
        override fun getPersonalFmSongs(mode: PersonalFmMode) = flowOf(Result.success(emptyList<Track>()))
        override fun trashFmSong(songId: Long, playedSeconds: Long) = flowOf(Result.success(Unit))
        override fun reportStartPlay(songId: Long, source: PlaySource?) = flowOf(Result.success(Unit))
        override fun reportPlayEnd(songId: Long, playedSeconds: Long, source: PlaySource?) = flowOf(Result.success(Unit))
    }

    private class StubSearch : SearchRepository {
        override fun getDefaultSearchKeyword() = flowOf(Result.success(""))
        override fun search(keyword: String, type: SearchType, offset: Int, limit: Int) =
            flowOf(Result.success(SearchPageResult(emptyList(), 0, false, 0)))
        override fun getHotSearches() = flowOf(Result.success(emptyList<HotSearch>()))
        override fun getPlaylistTags() = flowOf(Result.success(emptyList<PlaylistTag>()))
        override fun getSuggestions(keyword: String) = flowOf(Result.success(emptyList<SearchSuggestion>()))
    }

    private class StubCloudUpload : com.lin0721.linmusic.feature.cloud.data.CloudUploadApi {
        override suspend fun checkUpload(body: com.lin0721.linmusic.feature.cloud.data.CloudUploadCheckRequest) =
            com.lin0721.linmusic.feature.cloud.data.CloudUploadCheckResponse(code = 200)
        override suspend fun allocNosToken(body: com.lin0721.linmusic.feature.cloud.data.NosTokenRequest) =
            com.lin0721.linmusic.feature.cloud.data.NosTokenResponse(code = 200)
        override suspend fun registerCloudInfo(body: com.lin0721.linmusic.feature.cloud.data.CloudInfoRequest) =
            com.lin0721.linmusic.feature.cloud.data.CloudInfoResponse(code = 200)
        override suspend fun publishCloud(body: com.lin0721.linmusic.feature.cloud.data.CloudPublishRequest) =
            com.lin0721.linmusic.feature.cloud.data.CloudActionResponse(code = 200)
    }
}

// 拖慢快照处理，使其在加载状态复位之后才写回
private fun slowPreferencesStore(): DataStore<Preferences> {
    val base = InMemoryPreferencesStore()
    return object : DataStore<Preferences> by base {
        override val data: Flow<Preferences> = base.data.onEach { delay(50) }.flowOn(Dispatchers.Default)
    }
}

private fun unsupportedPlatformRepo(): PlatformPlaylistRepository =
    Proxy.newProxyInstance(
        PlatformPlaylistRepository::class.java.classLoader,
        arrayOf(PlatformPlaylistRepository::class.java)
    ) { _, method, _ -> throw UnsupportedOperationException(method.name) } as PlatformPlaylistRepository
