package com.lin0721.linmusic.core.platform.repository

import com.lin0721.linmusic.core.auth.StoredAccount
import com.lin0721.linmusic.core.auth.UserPreferences
import com.lin0721.linmusic.core.cache.FakeOnlineState
import com.lin0721.linmusic.core.cache.testMetadataCache
import com.lin0721.linmusic.core.kugou.KugouClientMode
import com.lin0721.linmusic.core.kugou.KugouConfig
import com.lin0721.linmusic.core.kugou.KugouDeviceStore
import com.lin0721.linmusic.core.kugou.KugouGatewayClient
import com.lin0721.linmusic.core.kugou.KugouPlaylistService
import com.lin0721.linmusic.core.librarystore.PlaylistContentKey
import com.lin0721.linmusic.core.librarystore.PlaylistContentStore
import com.lin0721.linmusic.core.model.PlaylistDetail
import com.lin0721.linmusic.core.model.Track
import com.lin0721.linmusic.core.network.AppError
import com.lin0721.linmusic.core.platform.PlaylistId
import com.lin0721.linmusic.core.platform.TrackId
import com.lin0721.linmusic.core.platform.UnifiedPlaylist
import com.lin0721.linmusic.core.platform.UnifiedTrack
import com.lin0721.linmusic.core.playlistexternal.PlaylistExternalTrackStore
import com.lin0721.linmusic.core.qq.QqCgiClient
import com.lin0721.linmusic.core.qq.QqConfig
import com.lin0721.linmusic.core.qq.QqPlaylistDetailDto
import com.lin0721.linmusic.core.qq.QqPlaylistService
import com.lin0721.linmusic.core.qq.QqPlaylistSongInput
import com.lin0721.linmusic.core.qq.QqUserPlaylistSummaryDto
import com.lin0721.linmusic.core.source.MusicPlatform
import com.lin0721.linmusic.feature.playlist.data.PlaylistRepository
import com.lin0721.linmusic.feature.podcast.ui.InMemoryPreferencesStore
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.withTimeout
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.int
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.long
import okhttp3.OkHttpClient
import okhttp3.mockwebserver.Dispatcher
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import okhttp3.mockwebserver.RecordedRequest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.nio.file.Files
import java.security.KeyPairGenerator
import java.util.Base64
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger

class PlatformPlaylistPagingTest {

    private lateinit var server: MockWebServer
    private lateinit var prefsStore: InMemoryPreferencesStore
    private lateinit var prefs: UserPreferences
    private lateinit var qqCgiClient: QqCgiClient
    private val json = Json { ignoreUnknownKeys = true }
    private val clockMs = 1_700_000_000_000L

    @Before
    fun setUp() {
        server = MockWebServer()
        server.start()
        val baseUrl = server.url("/").toString().trimEnd('/')
        prefsStore = InMemoryPreferencesStore()
        prefs = UserPreferences(prefsStore, nowMs = { clockMs })
        qqCgiClient = QqCgiClient(
            config = QqConfig(
                cgiUrl = "$baseUrl/cgi-bin/musicu.fcg",
                urlRewriter = { baseUrl + "/" + it.substringAfter("://").substringAfter("/", "") }
            ),
            userPreferences = prefs,
            okHttpClient = OkHttpClient.Builder()
                .connectTimeout(5, TimeUnit.SECONDS)
                .readTimeout(5, TimeUnit.SECONDS)
                .build()
        )
    }

    @After
    fun tearDown() {
        server.shutdown()
    }

    private class FakeQqPlaylistService(
        cgiClient: QqCgiClient,
        userPrefs: UserPreferences,
        private val onDetail: (songlistId: Long, dirId: Int, offset: Int, limit: Int) -> Result<QqPlaylistDetailDto>
    ) : QqPlaylistService(
        cgiClient = cgiClient,
        userPreferences = userPrefs
    ) {
        var created: List<QqUserPlaylistSummaryDto> = emptyList()
        var reorderCalls: Int = 0

        override suspend fun getCreatedPlaylists(uin: Long?): Result<List<QqUserPlaylistSummaryDto>> =
            Result.success(created)

        override suspend fun getPlaylistDetail(
            songlistId: Long,
            dirId: Int,
            offset: Int,
            limit: Int,
            encHostUin: String?
        ): Result<QqPlaylistDetailDto> = onDetail(songlistId, dirId, offset, limit)

        override suspend fun reorderSongs(
            dirId: Int,
            songs: List<QqPlaylistSongInput>,
            tid: Long
        ): Result<Unit> {
            reorderCalls++
            return Result.success(Unit)
        }
    }

    private fun qqTrack(idx: Int) = UnifiedTrack(
        id = TrackId.qq("MID_$idx"),
        name = "QQ-$idx",
        qqSongId = 1000L + idx
    )

    @Test
    fun `QQ 按 rawCount 推进游标且全无效页继续翻页不死循环`() = runTest {
        val requestedOffsets = mutableListOf<Int>()
        val service = FakeQqPlaylistService(qqCgiClient, prefs) { _, _, offset, limit ->
            requestedOffsets += offset
            when (offset) {
                0 -> Result.success(
                    QqPlaylistDetailDto(
                        tid = 123L,
                        name = "测试",
                        totalCount = 250,
                        hasMore = true,
                        tracks = (0 until 95).map(::qqTrack),
                        rawCount = 100
                    )
                )
                100 -> Result.success(
                    QqPlaylistDetailDto(
                        tid = 123L,
                        name = "测试",
                        totalCount = 250,
                        hasMore = true,
                        tracks = emptyList(),
                        rawCount = 100
                    )
                )
                200 -> Result.success(
                    QqPlaylistDetailDto(
                        tid = 123L,
                        name = "测试",
                        totalCount = 250,
                        hasMore = false,
                        tracks = (200 until 250).map(::qqTrack),
                        rawCount = 50
                    )
                )
                else -> error("unexpected offset $offset (limit=$limit)")
            }
        }
        val repo = QqPlatformPlaylistRepository(service)
        val pid = PlaylistId.of(MusicPlatform.QQ, "123")

        val detail = repo.getPlaylistDetail(pid).first().getOrThrow()
        assertEquals(95, detail.tracks.size)
        assertEquals(250, detail.trackCount)
        assertEquals("offset:100", detail.nextPageCursor)
        assertTrue(detail.pagingInitialized)

        val page2 = repo.loadTrackPage(pid, detail.nextPageCursor!!).first().getOrThrow()
        assertTrue(page2.tracks.isEmpty())
        assertEquals("offset:200", page2.nextPageCursor)

        val page3 = repo.loadTrackPage(pid, page2.nextPageCursor!!).first().getOrThrow()
        assertEquals(50, page3.tracks.size)
        assertNull(page3.nextPageCursor)

        requestedOffsets.clear()
        val all = repo.loadAllTracks(detail).first().getOrThrow()
        assertEquals(145, all.size)
        assertEquals(listOf(0, 100, 200), requestedOffsets)
    }

    @Test
    fun `QQ 超过 30 页可取全且中途失败整体失败`() = runTest {
        val total = 3500
        val service = FakeQqPlaylistService(qqCgiClient, prefs) { _, _, offset, limit ->
            val end = minOf(offset + limit, total)
            val tracks = (offset until end).map(::qqTrack)
            Result.success(
                QqPlaylistDetailDto(
                    tid = 456L,
                    name = "大歌单",
                    totalCount = total,
                    hasMore = end < total,
                    tracks = tracks,
                    rawCount = tracks.size
                )
            )
        }
        val repo = QqPlatformPlaylistRepository(service)
        val dummyDetail = UnifiedPlaylist(id = PlaylistId.of(MusicPlatform.QQ, "456"))

        val all = repo.loadAllTracks(dummyDetail).first().getOrThrow()
        assertEquals(total, all.size)

        val failingService = FakeQqPlaylistService(qqCgiClient, prefs) { _, _, offset, limit ->
            if (offset == 500) {
                Result.failure(AppError.NetworkError)
            } else {
                val end = minOf(offset + limit, total)
                val tracks = (offset until end).map(::qqTrack)
                Result.success(
                    QqPlaylistDetailDto(
                        tid = 456L,
                        name = "大歌单",
                        totalCount = total,
                        hasMore = end < total,
                        tracks = tracks,
                        rawCount = tracks.size
                    )
                )
            }
        }
        val failed = QqPlatformPlaylistRepository(failingService).loadAllTracks(dummyDetail).first()
        assertTrue(failed.exceptionOrNull() is AppError.NetworkError)
    }

    @Test
    fun `QQ 曲目数量不足时拒绝提交排序`() = runTest {
        val service = FakeQqPlaylistService(qqCgiClient, prefs) { _, _, offset, _ ->
            Result.success(
                QqPlaylistDetailDto(
                    tid = 789L,
                    dirId = 10,
                    name = "排序歌单",
                    totalCount = 200,
                    hasMore = offset < 100,
                    tracks = (offset until offset + 100).map(::qqTrack),
                    rawCount = 100
                )
            )
        }.apply {
            created = listOf(QqUserPlaylistSummaryDto(tid = 789L, dirId = 10, name = "排序歌单", trackCount = 200))
        }
        val repo = QqPlatformPlaylistRepository(service)
        val res = repo.sortPlaylistTracks(
            PlaylistId.of(MusicPlatform.QQ, "789"),
            (0 until 100).map(::qqTrack)
        ).first()
        assertTrue(res.isFailure)
        assertEquals(0, service.reorderCalls)
    }

    @Test
    fun `collectTracksByCursor 遇到重复游标时不会死循环`() = runTest {
        var calls = 0
        val res = collectTracksByCursor(
            initialCursor = "p:1",
            maxPages = 10,
            logTag = "test"
        ) {
            calls++
            Result.success(PlaylistTrackPage(tracks = listOf(qqTrack(calls)), totalCount = 999, nextPageCursor = "p:1"))
        }.getOrThrow()

        assertEquals(1, calls)
        assertEquals(1, res.size)
    }

    @Test
    fun `旧缓存缺少分页字段时反序列化兼容且标记未初始化`() {
        val legacyJson = """{"id":"qq:123","name":"旧歌单","trackCount":500}"""
        val decoded = json.decodeFromString(UnifiedPlaylist.serializer(), legacyJson)
        assertNull(decoded.nextPageCursor)
        assertFalse(decoded.pagingInitialized)
    }

    @Test
    fun `PlaylistContentStore 追加平台分页去重、刷新重置并丢弃旧请求结果`() = runBlocking {
        val dir = Files.createTempDirectory("melodia-platform-paging-test").toFile()
        val storeScope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
        try {
            val pid = PlaylistId.of(MusicPlatform.QQ, "999")
            val round = AtomicInteger(0)
            val qqRepo = object : PlatformPlaylistRepository {
                override fun getPlaylistDetail(playlistId: PlaylistId): Flow<Result<UnifiedPlaylist>> {
                    val n = round.incrementAndGet()
                    val tracks = if (n == 1) (0 until 2).map(::qqTrack) else listOf(qqTrack(10))
                    return flowOf(
                        Result.success(
                            UnifiedPlaylist(
                                id = playlistId,
                                name = "QQ歌单",
                                tracks = tracks,
                                trackCount = if (n == 1) 5 else 1,
                                trackIds = tracks.map { it.id },
                                nextPageCursor = if (n == 1) "offset:2" else null,
                                pagingInitialized = true
                            )
                        )
                    )
                }
                override fun loadMoreTracks(trackIds: List<TrackId>) = flowOf(Result.success(emptyList<UnifiedTrack>()))
                override fun loadAllTracks(detail: UnifiedPlaylist) = flowOf(Result.success(detail.tracks))
                override fun createPlaylist(platform: MusicPlatform, name: String, isPrivate: Boolean) =
                    flowOf(Result.failure<UnifiedPlaylist>(UnsupportedOperationException()))
                override fun subscribePlaylist(playlistId: PlaylistId, subscribe: Boolean) = flowOf(Result.success(Unit))
                override fun addTracksToPlaylist(playlistId: PlaylistId, tracks: List<UnifiedTrack>) = flowOf(Result.success(Unit))
                override fun removeTracksFromPlaylist(playlistId: PlaylistId, tracks: List<UnifiedTrack>) = flowOf(Result.success(Unit))
                override fun renamePlaylist(playlistId: PlaylistId, name: String) = flowOf(Result.success(Unit))
                override fun updateDescription(playlistId: PlaylistId, description: String) = flowOf(Result.success(Unit))
                override fun deletePlaylist(playlistId: PlaylistId) = flowOf(Result.success(Unit))
                override fun updatePlaylistCover(playlistId: PlaylistId, imageBytes: ByteArray) =
                    flowOf(Result.failure<String>(UnsupportedOperationException()))
                override fun sortPlaylistTracks(playlistId: PlaylistId, orderedTracks: List<UnifiedTrack>, listVer: Long) =
                    flowOf(Result.success(Unit))
            }
            val router = PlatformPlaylistRouter(
                repositories = mapOf(MusicPlatform.QQ to qqRepo),
                externalStore = PlaylistExternalTrackStore(InMemoryPreferencesStore())
            )
            val stubNetease = object : PlaylistRepository {
                override fun getPlaylistDetail(id: Long) = flowOf(Result.failure<PlaylistDetail>(UnsupportedOperationException()))
                override fun loadMoreTracks(trackIds: List<Long>) = flowOf(Result.success(emptyList<Track>()))
                override fun loadAllTracks(detail: PlaylistDetail) = flowOf(Result.success(detail.tracks))
                override fun getAlbumDetail(id: Long) = flowOf(Result.failure<PlaylistDetail>(UnsupportedOperationException()))
                override fun subscribePlaylist(playlistId: Long, subscribe: Boolean) = flowOf(Result.success(Unit))
                override fun subscribeAlbum(albumId: Long, subscribe: Boolean) = flowOf(Result.success(Unit))
                override fun manipulatePlaylistTracks(op: String, playlistId: Long, trackIds: List<Long>) = flowOf(Result.success(Unit))
                override fun renamePlaylist(playlistId: Long, name: String) = flowOf(Result.success(Unit))
                override fun updateDescription(playlistId: Long, desc: String) = flowOf(Result.success(Unit))
                override fun deletePlaylist(playlistId: Long) = flowOf(Result.success(Unit))
                override fun updatePlaylistCover(playlistId: Long, coverImgId: Long) = flowOf(Result.success(""))
            }
            val store = PlaylistContentStore(
                playlistRepository = stubNetease,
                platformPlaylistRouter = router,
                metadataCache = testMetadataCache(dir) { 1L },
                onlineState = FakeOnlineState(true),
                diskWriteDebounceMs = 0L,
                scope = storeScope
            )
            val key = PlaylistContentKey.Playlist(pid)
            val flow = store.observe(key)
            withTimeout(3_000L) {
                while (flow.value.data == null) delay(10)
            }
            val gen1 = store.contentGenerationOf(key)
            assertEquals(listOf(TrackId.qq("MID_0"), TrackId.qq("MID_1")), flow.value.data!!.unifiedTracks.map { it.id })
            assertEquals("offset:2", flow.value.data!!.unifiedPlaylist!!.nextPageCursor)

            val applied = store.appendLoadedPlatformTracks(
                playlistId = pid,
                expectedCursor = "offset:2",
                loadedTracks = listOf(qqTrack(1), qqTrack(2), qqTrack(3)),
                totalCount = 5,
                nextPageCursor = "offset:4",
                expectedGeneration = gen1
            )
            assertTrue(applied)
            assertEquals(4, flow.value.data!!.unifiedTracks.size)
            assertEquals("offset:4", flow.value.data!!.unifiedPlaylist!!.nextPageCursor)

            store.refresh(key, force = true).getOrThrow()
            assertEquals(listOf(TrackId.qq("MID_10")), flow.value.data!!.unifiedTracks.map { it.id })
            assertNull(flow.value.data!!.unifiedPlaylist!!.nextPageCursor)

            val staleApplied = store.appendLoadedPlatformTracks(
                playlistId = pid,
                expectedCursor = "offset:2",
                loadedTracks = listOf(qqTrack(99)),
                totalCount = 5,
                nextPageCursor = "offset:4",
                expectedGeneration = gen1
            )
            assertFalse(staleApplied)
            assertEquals(listOf(TrackId.qq("MID_10")), flow.value.data!!.unifiedTracks.map { it.id })
        } finally {
            storeScope.cancel()
            dir.deleteRecursively()
        }
    }

    @Test
    fun `酷狗收藏歌单沿用首页接口、超过 30 页可取全且数量不足拒绝排序`() = runTest {
        val keyPair = KeyPairGenerator.getInstance("RSA").apply { initialize(1024) }.generateKeyPair()
        val publicKeyPem = "-----BEGIN PUBLIC KEY-----\n" +
            Base64.getEncoder().encodeToString(keyPair.public.encoded) +
            "\n-----END PUBLIC KEY-----"
        val baseUrl = server.url("/").toString().trimEnd('/')
        val config = KugouConfig(
            initialMode = KugouClientMode.LITE,
            gatewayBaseUrl = baseUrl,
            baseUrlRewriter = { baseUrl },
            overridePublicKeyPem = publicKeyPem
        )
        prefs.upsertPlatformAccount(
            StoredAccount(
                uid = 889900L,
                nickname = "酷狗分页测试",
                platform = MusicPlatform.KUGOU,
                platformUid = "889900",
                credentials = mapOf("userid" to "889900", "token" to "kg_tok")
            ),
            activate = true
        )
        val deviceStore = KugouDeviceStore(prefsStore)
        deviceStore.getOrCreateDeviceIdentity()
        deviceStore.updateDfid("dfid_paging_test")
        val gateway = KugouGatewayClient(config, deviceStore, prefs, nowMs = { clockMs })

        val requestedPaths = CopyOnWriteArrayList<String>()
        val failPage = AtomicInteger(-1)
        val totalPublicSongs = 3200
        server.dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse {
                val path = request.requestUrl?.encodedPath.orEmpty()
                requestedPaths += path
                val body = when (path) {
                    "/v7/get_all_list" -> """
                        {"status":1,"data":{"total_ver":1,"info":[
                          {"listid":1001,"name":"收藏公开","type":1,"count":$totalPublicSongs,"list_create_gid":"GID_PUB","global_collection_id":"GID_PUB"},
                          {"listid":1002,"name":"收藏退回云","type":1,"count":500,"list_create_gid":"GID_EMPTY","global_collection_id":"GID_EMPTY"},
                          {"listid":1003,"name":"自建云歌单","type":0,"count":400,"list_ver":7}
                        ]}}
                    """.trimIndent()
                    "/v3/get_list_info" -> {
                        val reqStr = request.body.readUtf8()
                        val gid = if (reqStr.contains("GID_EMPTY")) "GID_EMPTY" else "GID_PUB"
                        val cnt = if (gid == "GID_EMPTY") 0 else totalPublicSongs
                        """{"status":1,"data":[{"global_collection_id":"$gid","listid":1001,"name":"公开","count":$cnt,"list_ver":3}]}"""
                    }
                    "/pubsongs/v2/get_other_list_file_nofilt" -> {
                        val url = request.requestUrl!!
                        val gid = url.queryParameter("global_collection_id").orEmpty()
                        val beginIdx = url.queryParameter("begin_idx")?.toIntOrNull() ?: 0
                        val pageSize = url.queryParameter("pagesize")?.toIntOrNull() ?: 100
                        val page = beginIdx / pageSize + 1
                        if (gid == "GID_EMPTY") {
                            """{"status":1,"data":{"count":0,"songs":[]}}"""
                        } else if (failPage.get() == page) {
                            """{"status":0,"errcode":500,"errmsg":"boom"}"""
                        } else {
                            val end = minOf(beginIdx + pageSize, totalPublicSongs)
                            val songs = (beginIdx until end).joinToString(",") { i ->
                                """{"hash":"PUB_$i","name":"P-$i","timelen":1000}"""
                            }
                            """{"status":1,"data":{"count":$totalPublicSongs,"list_ver":3,"songs":[$songs]}}"""
                        }
                    }
                    "/v4/get_list_all_file_v3" -> {
                        val reqObj = json.parseToJsonElement(request.body.readUtf8()).jsonObject
                        val listId = reqObj["listid"]!!.jsonPrimitive.long
                        val page = reqObj["page"]!!.jsonPrimitive.int
                        val pageSize = reqObj["pagesize"]!!.jsonPrimitive.int
                        val total = if (listId == 1002L) 500 else 400
                        val start = (page - 1) * pageSize
                        val end = minOf(start + pageSize, total)
                        val songs = (start until end).joinToString(",") { i ->
                            """{"hash":"CLD_${listId}_$i","name":"C-$i","fileid":${10000 + i},"timelen":1000}"""
                        }
                        """{"status":1,"data":{"count":$total,"list_ver":7,"info":[$songs]}}"""
                    }
                    else -> """{"status":1,"data":{}}"""
                }
                return MockResponse().setResponseCode(200).setBody(body)
            }
        }

        val service = KugouPlaylistService(config, gateway, prefs)
        val repo = KugouPlatformPlaylistRepository(service)

        val pubPid = PlaylistId.of(MusicPlatform.KUGOU, "list:1001")
        val pubDetail = repo.getPlaylistDetail(pubPid).first().getOrThrow()
        assertTrue(pubDetail.nextPageCursor!!.startsWith("public:GID_PUB:2"))
        requestedPaths.clear()
        val pubPage2 = repo.loadTrackPage(pubPid, pubDetail.nextPageCursor).first().getOrThrow()
        assertEquals(100, pubPage2.tracks.size)
        assertEquals(listOf("/pubsongs/v2/get_other_list_file_nofilt"), requestedPaths.toList())

        val pubAll = repo.loadAllTracks(pubDetail).first().getOrThrow()
        assertEquals(totalPublicSongs, pubAll.size)

        failPage.set(5)
        val pubFailed = repo.loadAllTracks(pubDetail).first()
        assertTrue(pubFailed.isFailure)
        failPage.set(-1)

        val fbPid = PlaylistId.of(MusicPlatform.KUGOU, "list:1002")
        val fbDetail = repo.getPlaylistDetail(fbPid).first().getOrThrow()
        assertTrue(fbDetail.nextPageCursor!!.startsWith("cloud:1002:"))
        requestedPaths.clear()
        val fbPage2 = repo.loadTrackPage(fbPid, fbDetail.nextPageCursor).first().getOrThrow()
        assertEquals(200, fbPage2.tracks.size)
        assertEquals(listOf("/v4/get_list_all_file_v3"), requestedPaths.toList())

        val sortRes = repo.sortPlaylistTracks(
            PlaylistId.of(MusicPlatform.KUGOU, "list:1003"),
            (0 until 100).map { i ->
                UnifiedTrack(id = TrackId.kugou("CLD_1003_$i"), name = "C-$i")
            }
        ).first()
        assertTrue(sortRes.isFailure)
        assertNotNull(sortRes.exceptionOrNull()?.message)
    }
}
