package com.lin0721.linmusic.core.qq

import com.lin0721.linmusic.core.auth.StoredAccount
import com.lin0721.linmusic.core.auth.UserPreferences
import com.lin0721.linmusic.core.network.AppError
import com.lin0721.linmusic.core.platform.AccountId
import com.lin0721.linmusic.core.platform.PlaylistId
import com.lin0721.linmusic.core.platform.TrackId
import com.lin0721.linmusic.core.platform.UnifiedTrack
import com.lin0721.linmusic.core.platform.repository.QqPlatformLibraryRepository
import com.lin0721.linmusic.core.platform.repository.QqPlatformPlaylistRepository
import com.lin0721.linmusic.core.songlike.LikeSongListRequest
import com.lin0721.linmusic.core.songlike.LikeSongListResponse
import com.lin0721.linmusic.core.songlike.LikeSongRequest
import com.lin0721.linmusic.core.songlike.LikeSongResponse
import com.lin0721.linmusic.core.songlike.SongLikeApi
import com.lin0721.linmusic.core.songlike.SongLikeRepositoryImpl
import com.lin0721.linmusic.core.source.MusicPlatform
import com.lin0721.linmusic.feature.podcast.ui.InMemoryPreferencesStore
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.boolean
import kotlinx.serialization.json.int
import kotlinx.serialization.json.jsonArray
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
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

class QqLibraryAndPlaylistTest {

    private lateinit var server: MockWebServer
    private lateinit var store: InMemoryPreferencesStore
    private lateinit var userPreferences: UserPreferences
    private lateinit var cgiClient: QqCgiClient
    private lateinit var playlistService: QqPlaylistService
    private lateinit var likeService: QqLikeService
    private lateinit var libraryRepo: QqPlatformLibraryRepository
    private lateinit var playlistRepo: QqPlatformPlaylistRepository
    private val json = Json { ignoreUnknownKeys = true }

    @Before
    fun setUp() {
        server = MockWebServer()
        server.start()
        val baseUrl = server.url("/").toString().trimEnd('/')
        val config = QqConfig(
            cgiUrl = "$baseUrl/cgi-bin/musicu.fcg",
            urlRewriter = { baseUrl + "/" + it.substringAfter("://").substringAfter("/", "") }
        )
        store = InMemoryPreferencesStore()
        userPreferences = UserPreferences(store, nowMs = { 1_700_000_000_000L })
        cgiClient = QqCgiClient(
            config = config,
            userPreferences = userPreferences,
            okHttpClient = OkHttpClient.Builder()
                .connectTimeout(5, TimeUnit.SECONDS)
                .readTimeout(5, TimeUnit.SECONDS)
                .build()
        )
        playlistService = QqPlaylistService(cgiClient, userPreferences)
        likeService = QqLikeService(playlistService, userPreferences)
        libraryRepo = QqPlatformLibraryRepository(playlistService)
        playlistRepo = QqPlatformPlaylistRepository(playlistService)
    }

    @After
    fun tearDown() {
        server.shutdown()
    }

    private suspend fun loginQqAccount() {
        userPreferences.upsertPlatformAccount(
            StoredAccount(
                uid = 10001L,
                platform = MusicPlatform.QQ,
                platformUid = "10001",
                nickname = "QQ测试账号",
                cookies = "",
                credentials = mapOf(
                    "musicid" to "10001",
                    "str_musicid" to "10001",
                    "musickey" to "TEST_KEY_VALUE",
                    "encryptUin" to "ENCRYPT_UIN_10001"
                )
            ),
            activate = true
        )
    }

    private fun cgiResponse(dataJson: String): MockResponse =
        MockResponse()
            .setResponseCode(200)
            .setHeader("Content-Type", "application/json")
            .setBody("""{"code":0,"req_0":{"code":0,"data":$dataJson}}""")

    private fun enqueueCgiData(dataJson: String) {
        server.enqueue(cgiResponse(dataJson))
    }

    private fun takeCgiRequest(): JsonObject =
        json.parseToJsonElement(server.takeRequest().body.readUtf8()).jsonObject["req_0"]!!.jsonObject

    @Test
    fun `曲库列表聚合自建与收藏歌单并支持关注歌手与收藏专辑`() = runTest {
        loginQqAccount()
        enqueueCgiData(
            """
            {
              "total": 3,
              "bFinish": true,
              "v_playlist": [
                {"tid": 9001, "dirId": 201, "dirName": "我喜欢", "picUrl": "https://img/like.jpg", "songNum": 12, "dirShow": 1, "play_cnt": 100, "uin": "10001", "nick": "Tester", "updateTime": 1700000000, "invalid": false},
                {"tid": 9002, "dirId": 5, "dirName": "自建歌单", "picUrl": "https://img/c.jpg", "songNum": 3, "dirShow": 2, "play_cnt": 20, "uin": "10001", "nick": "Tester", "updateTime": 1700000010, "invalid": false},
                {"tid": 9003, "dirId": 6, "dirName": "无效歌单", "invalid": true}
              ]
            }
            """.trimIndent()
        )
        enqueueCgiData(
            """
            {
              "total": 1,
              "hasmore": 0,
              "v_list": [
                {"tid": 8001, "dirId": 9, "name": "收藏歌单", "logo": "https://img/fav.jpg", "songnum": 25, "uin": "20002", "nickname": "Author", "orderTime": 1700000020}
              ]
            }
            """.trimIndent()
        )
        enqueueCgiData(
            """
            {
              "Total": 1,
              "HasMore": false,
              "List": [
                {"MID": "0025NhlN2yWrP4", "Name": "周杰伦", "AvatarUrl": "https://img/jay.jpg"}
              ]
            }
            """.trimIndent()
        )
        enqueueCgiData(
            """
            {
              "total": 1,
              "hasmore": 0,
              "v_list": [
                {"id": 100, "mid": "000MkMni19ClKG", "name": "叶惠美", "pmid": "000MkMni19ClKG", "songnum": 11, "ordertime": 1700000030, "v_singer": [{"mid": "0025NhlN2yWrP4", "name": "周杰伦"}]}
              ]
            }
            """.trimIndent()
        )

        val playlists = libraryRepo.getUserPlaylists(AccountId.qq("10001")).first().getOrThrow()
        assertEquals(3, playlists.size)
        assertTrue(playlists[0].isLikedPlaylist)
        assertEquals(201L, playlists[0].listId)
        assertEquals("https://img/like.jpg", playlists[0].coverUrl)
        assertEquals(12, playlists[0].trackCount)
        assertFalse(playlists[0].isPrivate)
        assertEquals("9002", playlists[1].id.rawId)
        assertEquals("自建歌单", playlists[1].name)
        assertTrue(playlists[1].isPrivate)
        assertTrue(playlists[2].isCollected)
        assertEquals("8001", playlists[2].id.rawId)
        assertEquals("收藏歌单", playlists[2].name)
        assertEquals("https://img/fav.jpg", playlists[2].coverUrl)

        val reqCreated = json.parseToJsonElement(server.takeRequest().body.readUtf8()).jsonObject["req_0"]!!.jsonObject
        assertEquals("music.musicasset.PlaylistBaseRead", reqCreated["module"]!!.jsonPrimitive.content)
        assertEquals("GetPlaylistByUin", reqCreated["method"]!!.jsonPrimitive.content)

        val reqFavPl = json.parseToJsonElement(server.takeRequest().body.readUtf8()).jsonObject["req_0"]!!.jsonObject
        assertEquals("music.musicasset.PlaylistFavRead", reqFavPl["module"]!!.jsonPrimitive.content)
        assertEquals("CgiGetPlaylistFavInfo", reqFavPl["method"]!!.jsonPrimitive.content)
        assertEquals("ENCRYPT_UIN_10001", reqFavPl["param"]!!.jsonObject["uin"]!!.jsonPrimitive.content)

        val singers = libraryRepo.getFavoriteArtists(MusicPlatform.QQ).first().getOrThrow()
        assertEquals(1, singers.size)
        assertEquals("0025NhlN2yWrP4", singers[0].id?.rawId)
        assertEquals("周杰伦", singers[0].name)

        val reqSinger = json.parseToJsonElement(server.takeRequest().body.readUtf8()).jsonObject["req_0"]!!.jsonObject
        assertEquals("music.concern.RelationList", reqSinger["module"]!!.jsonPrimitive.content)
        assertEquals("GetFollowSingerList", reqSinger["method"]!!.jsonPrimitive.content)

        val albums = libraryRepo.getCollectedAlbums(MusicPlatform.QQ).first().getOrThrow()
        assertEquals(1, albums.size)
        assertEquals("000MkMni19ClKG", albums[0].id.rawId)
        assertEquals(11, albums[0].size)

        val reqAlbum = json.parseToJsonElement(server.takeRequest().body.readUtf8()).jsonObject["req_0"]!!.jsonObject
        assertEquals("music.musicasset.AlbumFavRead", reqAlbum["module"]!!.jsonPrimitive.content)
        assertEquals("CgiGetAlbumFavInfo", reqAlbum["method"]!!.jsonPrimitive.content)
        assertEquals("ENCRYPT_UIN_10001", reqAlbum["param"]!!.jsonObject["euin"]!!.jsonPrimitive.content)
    }

    @Test
    fun `歌单详情建删改排序与收藏均发送正确 CGI 参数`() = runTest {
        loginQqAccount()
        // 1. 歌单详情
        enqueueCgiData(
            """
            {
              "dirinfo": {"id": 9002, "dirid": 5, "title": "我的歌单", "picurl": "https://img/p.jpg", "songnum": 2, "creator": {"musicid": 10001, "nick": "Tester"}},
              "total_song_num": 2,
              "hasmore": 0,
              "songlist": [
                {"id": 111, "mid": "mid_1", "name": "歌1", "type": 1, "interval": 200, "singer": [{"mid": "s1", "name": "歌手1"}]},
                {"id": 222, "mid": "mid_2", "name": "歌2", "type": 5, "interval": 180, "singer": [{"mid": "s2", "name": "歌手2"}]}
              ]
            }
            """.trimIndent()
        )
        // 2. 建歌单
        enqueueCgiData("""{"retCode":0,"result":{"tid":9010,"dirId":8,"dirName":"\uFFFD\uFFFD"}}""")
        // 3. 删歌单
        enqueueCgiData("""{"retCode":0}""")
        // 4. 加歌
        enqueueCgiData("""{"retCode":0}""")
        // 5. 删歌（先查详情拿 songType，再调用 DelSonglist）
        enqueueCgiData(
            """
            {
              "dirinfo": {"id": 9002, "dirid": 5, "title": "我的歌单"},
              "total_song_num": 2,
              "hasmore": 0,
              "songlist": [
                {"id": 111, "mid": "mid_1", "name": "歌1", "type": 1},
                {"id": 222, "mid": "mid_2", "name": "歌2", "type": 5}
              ]
            }
            """.trimIndent()
        )
        enqueueCgiData("""{"retCode":0}""")
        // 6. 排序（先查详情拿 songType，再调用 SeqSonglist）
        enqueueCgiData(
            """
            {
              "dirinfo": {"id": 9002, "dirid": 5, "title": "我的歌单"},
              "total_song_num": 2,
              "hasmore": 0,
              "songlist": [
                {"id": 111, "mid": "mid_1", "name": "歌1", "type": 1},
                {"id": 222, "mid": "mid_2", "name": "歌2", "type": 5}
              ]
            }
            """.trimIndent()
        )
        enqueueCgiData("""{"retCode":0}""")
        // 7. 收藏歌单
        enqueueCgiData("""{"result":0,"v_failedPlaylistId":[]}""")

        val detail = playlistRepo.getPlaylistDetail(PlaylistId.of(MusicPlatform.QQ, "9002")).first().getOrThrow()
        assertEquals("我的歌单", detail.name)
        assertEquals(2, detail.tracks.size)

        val created = playlistRepo.createPlaylist(MusicPlatform.QQ, "新歌单", isPrivate = true).first().getOrThrow()
        assertEquals("9010", created.id.rawId)
        assertEquals("新歌单", created.name)

        playlistRepo.deletePlaylist(PlaylistId.of(MusicPlatform.QQ, "dir:8")).first().getOrThrow()

        val track1 = UnifiedTrack(id = TrackId.qq("mid_1"), name = "歌1", qqSongId = 111L)
        val track2 = UnifiedTrack(id = TrackId.qq("mid_2"), name = "歌2", qqSongId = 222L)
        playlistRepo.addTracksToPlaylist(PlaylistId.of(MusicPlatform.QQ, "dir:5"), listOf(track1)).first().getOrThrow()
        playlistRepo.removeTracksFromPlaylist(PlaylistId.of(MusicPlatform.QQ, "dir:5"), listOf(track1)).first().getOrThrow()
        playlistRepo.sortPlaylistTracks(PlaylistId.of(MusicPlatform.QQ, "dir:5"), listOf(track2, track1)).first().getOrThrow()
        playlistRepo.subscribePlaylist(PlaylistId.of(MusicPlatform.QQ, "8001"), subscribe = true).first().getOrThrow()

        val requests = (0 until server.requestCount).map {
            val recorded = server.takeRequest()
            val body = recorded.body.readUtf8()
            val req0 = json.parseToJsonElement(body).jsonObject["req_0"]!!.jsonObject
            if (req0["method"]!!.jsonPrimitive.content in setOf("AddSonglist", "DelSonglist")) {
                assertEquals("/cgi-bin/musics.fcg", recorded.requestUrl!!.encodedPath)
                assertEquals(QqSigner.zzcSign(body), recorded.requestUrl!!.queryParameter("sign"))
            } else {
                assertEquals("/cgi-bin/musicu.fcg", recorded.requestUrl!!.encodedPath)
            }
            req0
        }
        assertEquals("CgiGetDiss", requests[0]["method"]!!.jsonPrimitive.content)
        assertEquals(1, requests[0]["param"]!!.jsonObject["orderlist"]!!.jsonPrimitive.int)
        assertEquals("AddPlaylist", requests[1]["method"]!!.jsonPrimitive.content)
        assertEquals(2, requests[1]["param"]!!.jsonObject["dirShow"]!!.jsonPrimitive.int)
        assertEquals("DelPlaylist", requests[2]["method"]!!.jsonPrimitive.content)
        assertEquals(8, requests[2]["param"]!!.jsonObject["dirId"]!!.jsonPrimitive.int)

        val addReq = requests[3]
        assertEquals("music.musicasset.PlaylistDetailWrite", addReq["module"]!!.jsonPrimitive.content)
        assertEquals("AddSonglist", addReq["method"]!!.jsonPrimitive.content)
        assertTrue(addReq["param"]!!.jsonObject["bFmtUtf8"]!!.jsonPrimitive.boolean)
        assertEquals(111L, addReq["param"]!!.jsonObject["v_songInfo"]!!.jsonArray[0].jsonObject["songId"]!!.jsonPrimitive.long)

        val delReq = requests[5]
        assertEquals("DelSonglist", delReq["method"]!!.jsonPrimitive.content)
        // type=1 按 to_songlist_write_type 归一化为 0
        assertEquals(0, delReq["param"]!!.jsonObject["v_songInfo"]!!.jsonArray[0].jsonObject["songType"]!!.jsonPrimitive.int)

        val seqReq = requests[7]
        assertEquals("SeqSonglist", seqReq["method"]!!.jsonPrimitive.content)
        val pairs = seqReq["param"]!!.jsonObject["v_songPair"]!!.jsonArray
        assertEquals(222L, pairs[0].jsonObject["songId"]!!.jsonPrimitive.long)
        assertEquals(5, pairs[0].jsonObject["songType"]!!.jsonPrimitive.int)
        assertEquals(111L, pairs[1].jsonObject["songId"]!!.jsonPrimitive.long)
        assertEquals(0, pairs[1].jsonObject["songType"]!!.jsonPrimitive.int)

        val favReq = requests[8]
        assertEquals("music.musicasset.PlaylistFavWrite", favReq["module"]!!.jsonPrimitive.content)
        assertEquals("FavPlaylist", favReq["method"]!!.jsonPrimitive.content)
        assertEquals(8001L, favReq["param"]!!.jsonObject["v_playlistId"]!!.jsonArray[0].jsonPrimitive.long)
    }

    @Test
    fun `红心同步操作 dirid=201 并在未登录时直接返回 Unauthorized`() = runTest {
        // 未登录直接拦截，不发网络请求
        val unauthCreated = playlistService.getCreatedPlaylists()
        assertTrue(unauthCreated.exceptionOrNull() is AppError.Unauthorized)
        val unauthLike = likeService.likeTrack(songMid = "mid_1", songId = 111L)
        assertTrue(unauthLike.exceptionOrNull() is AppError.Unauthorized)
        val unauthUnlike = likeService.unlikeTrack(songMid = "mid_1", songId = 111L)
        assertTrue(unauthUnlike.exceptionOrNull() is AppError.Unauthorized)
        assertEquals(0, server.requestCount)

        loginQqAccount()
        // 自动同步次数取决于调度时序，按方法分发响应而非按顺序排队
        val received = CopyOnWriteArrayList<JsonObject>()
        server.dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse {
                val req = json.parseToJsonElement(request.body.readUtf8()).jsonObject["req_0"]!!.jsonObject
                received += req
                return when (req["method"]!!.jsonPrimitive.content) {
                    "CgiGetDiss" -> cgiResponse(
                        """
                        {
                          "dirinfo": {"id": 9001, "dirid": 201, "title": "我喜欢"},
                          "total_song_num": 1,
                          "hasmore": 0,
                          "songlist": [
                            {"id": 111, "mid": "mid_1", "name": "歌1", "type": 5}
                          ]
                        }
                        """.trimIndent()
                    )
                    else -> cgiResponse("""{"retCode":0}""")
                }
            }
        }

        val repoScope = CoroutineScope(SupervisorJob() + Dispatchers.Unconfined)
        try {
            val songLikeRepo = SongLikeRepositoryImpl(
                apiService = FakeSongLikeApi(),
                scope = repoScope,
                userPreferences = userPreferences,
                qqLikeService = likeService,
                isQqEnabled = { true }
            )
            userPreferences.setCurrentPlatform(MusicPlatform.QQ)
            val autoSynced = songLikeRepo.likedTrackIds.first { TrackId.qq("mid_1") in it }
            assertTrue(TrackId.qq("mid_1") in autoSynced)

            val synced = songLikeRepo.syncQqLikedTracks().first().getOrThrow()
            assertEquals(setOf(TrackId.qq("mid_1")), synced)
            assertEquals(9001L, likeService.likedPlaylistTid().getOrThrow())

            val newTrack = UnifiedTrack(id = TrackId.qq("mid_2"), name = "歌2", qqSongId = 222L)
            songLikeRepo.likeTrack(newTrack.id, like = true, track = newTrack).first().getOrThrow()
            assertTrue(TrackId.qq("mid_2") in songLikeRepo.likedTrackIds.value)

            val likedTrack = UnifiedTrack(id = TrackId.qq("mid_1"), name = "歌1", qqSongId = 111L)
            songLikeRepo.likeTrack(likedTrack.id, like = false, track = likedTrack).first().getOrThrow()
            assertFalse(TrackId.qq("mid_1") in songLikeRepo.likedTrackIds.value)

            received.filter { it["method"]!!.jsonPrimitive.content == "CgiGetDiss" }.forEach {
                assertEquals(201, it["param"]!!.jsonObject["dirid"]!!.jsonPrimitive.int)
            }
            val likeReq = received.single { it["method"]!!.jsonPrimitive.content == "AddSonglist" }
            assertEquals(201, likeReq["param"]!!.jsonObject["dirId"]!!.jsonPrimitive.int)

            val unlikeReq = received.single { it["method"]!!.jsonPrimitive.content == "DelSonglist" }
            assertEquals(201, unlikeReq["param"]!!.jsonObject["dirId"]!!.jsonPrimitive.int)
            // 调用方未传 songType 时沿用缓存中的真实类型
            assertEquals(5, unlikeReq["param"]!!.jsonObject["v_songInfo"]!!.jsonArray[0].jsonObject["songType"]!!.jsonPrimitive.int)
        } finally {
            repoScope.cancel()
        }
    }

    private fun deniedResponse(): MockResponse =
        MockResponse()
            .setResponseCode(200)
            .setHeader("Content-Type", "application/json")
            .setBody("""{"code":0,"req_0":{"code":80105,"data":{}}}""")

    private fun renewingService(renewals: MutableList<StoredAccount>) = QqPlaylistService(
        cgiClient = cgiClient,
        userPreferences = userPreferences,
        renewSession = { account ->
            renewals += account
            account.copy(credentials = account.credentials + ("musickey" to "RENEWED_KEY"))
        }
    )

    @Test
    fun `增删歌曲使用安卓标识，无写权限时续期后重试一次`() = runTest {
        loginQqAccount()
        val renewals = mutableListOf<StoredAccount>()
        server.enqueue(deniedResponse())
        enqueueCgiData("""{"retCode":0}""")

        renewingService(renewals).addSongs(QQ_LIKED_DIRID, listOf(QqPlaylistSongInput(111L))).getOrThrow()

        assertEquals(1, renewals.size)
        val first = server.takeRequest()
        val retry = server.takeRequest()
        assertEquals(QqConfig.ANDROID_USER_AGENT, first.getHeader("User-Agent"))
        val comm = json.parseToJsonElement(first.body.readUtf8()).jsonObject["comm"]!!.jsonObject
        assertEquals(QqConfig.ANDROID_CT, comm["ct"]!!.jsonPrimitive.int)
        assertFalse("RENEWED_KEY" in first.getHeader("Cookie")!!)
        assertTrue("qm_keyst=RENEWED_KEY" in retry.getHeader("Cookie")!!)
    }

    @Test
    fun `续期后仍无写权限时报错且不再重复续期`() = runTest {
        loginQqAccount()
        val renewals = mutableListOf<StoredAccount>()
        val service = QqPlaylistService(
            cgiClient = cgiClient,
            userPreferences = userPreferences,
            renewSession = { account ->
                renewals += account
                userPreferences.updateAccount(account) {
                    it.copy(credentials = it.credentials + ("musickey" to "RENEWED_KEY"))
                }
            }
        )
        val songs = listOf(QqPlaylistSongInput(111L))
        repeat(3) { server.enqueue(deniedResponse()) }

        assertEquals(AppError.PlaylistWriteDenied, service.addSongs(QQ_LIKED_DIRID, songs).exceptionOrNull())
        assertEquals(AppError.PlaylistWriteDenied, service.removeSongs(QQ_LIKED_DIRID, songs).exceptionOrNull())

        assertEquals(1, renewals.size)
        assertEquals(3, server.requestCount)
    }

    @Test
    fun `微信登录凭据仍用网页标识写入且不触发续期`() = runTest {
        loginQqAccount()
        val account = userPreferences.activeAccountOf(MusicPlatform.QQ).first()!!
        userPreferences.updateAccount(account) { it.copy(credentials = it.credentials + ("loginType" to "1")) }
        val renewals = mutableListOf<StoredAccount>()
        server.enqueue(deniedResponse())

        val result = renewingService(renewals).addSongs(QQ_LIKED_DIRID, listOf(QqPlaylistSongInput(111L)))

        assertEquals(AppError.PlaylistWriteDenied, result.exceptionOrNull())
        assertTrue(renewals.isEmpty())
        val comm = json.parseToJsonElement(server.takeRequest().body.readUtf8()).jsonObject["comm"]!!.jsonObject
        assertEquals(QqConfig.WEB_CT, comm["ct"]!!.jsonPrimitive.int)
    }

    @Test
    fun `同步途中的红心操作不被旧快照覆盖`() = runTest {
        loginQqAccount()
        val fetchStarted = CountDownLatch(1)
        val releaseFetch = CountDownLatch(1)
        server.dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse {
                val req = json.parseToJsonElement(request.body.readUtf8()).jsonObject["req_0"]!!.jsonObject
                if (req["method"]!!.jsonPrimitive.content != "CgiGetDiss") return cgiResponse("""{"retCode":0}""")
                fetchStarted.countDown()
                releaseFetch.await(5, TimeUnit.SECONDS)
                return cgiResponse(
                    """{"dirinfo":{"id":9001,"dirid":201,"title":"我喜欢"},"total_song_num":2,"hasmore":0,"songlist":[{"id":111,"mid":"mid_1","name":"歌1"},{"id":333,"mid":"mid_3","name":"歌3"}]}"""
                )
            }
        }
        val repoScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
        try {
            // 不触发自动同步，只保留手动发起的一次
            val songLikeRepo = SongLikeRepositoryImpl(
                apiService = FakeSongLikeApi(),
                scope = CoroutineScope(Job().apply { cancel() }),
                userPreferences = userPreferences,
                qqLikeService = likeService,
                isQqEnabled = { true }
            )
            userPreferences.setCurrentPlatform(MusicPlatform.QQ)
            val sync = repoScope.async { songLikeRepo.syncQqLikedTracks().first() }
            assertTrue(fetchStarted.await(5, TimeUnit.SECONDS))

            val added = UnifiedTrack(id = TrackId.qq("mid_2"), name = "歌2", qqSongId = 222L)
            val removed = UnifiedTrack(id = TrackId.qq("mid_1"), name = "歌1", qqSongId = 111L)
            songLikeRepo.likeTrack(added.id, like = true, track = added).first().getOrThrow()
            songLikeRepo.likeTrack(removed.id, like = false, track = removed).first().getOrThrow()
            releaseFetch.countDown()
            sync.await().getOrThrow()

            assertEquals(setOf(TrackId.qq("mid_2"), TrackId.qq("mid_3")), songLikeRepo.likedTrackIds.value)
        } finally {
            releaseFetch.countDown()
            repoScope.cancel()
        }
    }

    @Test
    fun `歌单详情按 dir_show 为 2 识别隐私歌单`() = runTest {
        loginQqAccount()
        enqueueCgiData("""{"dirinfo":{"id":9002,"dirid":5,"dir_show":2},"songlist":[]}""")
        enqueueCgiData("""{"dirinfo":{"id":9003,"dirid":6,"dir_show":1},"songlist":[]}""")

        assertTrue(playlistService.getPlaylistDetail(songlistId = 9002).getOrThrow().isPrivate)
        assertFalse(playlistService.getPlaylistDetail(songlistId = 9003).getOrThrow().isPrivate)
    }

    // 按调用顺序挂起红心请求，由用例决定各自的完成时机与结果
    private inner class ControlledLikeService : QqLikeService(playlistService, userPreferences) {
        val pending = mutableListOf<CompletableDeferred<Result<Unit>>>()

        override suspend fun likeTrack(songMid: String, songId: Long, songType: Int): Result<Unit> = await()
        override suspend fun unlikeTrack(songMid: String, songId: Long, songType: Int): Result<Unit> = await()

        private suspend fun await(): Result<Unit> = CompletableDeferred<Result<Unit>>().also(pending::add).await()
    }

    private suspend fun TestScope.likeRepository(service: QqLikeService): SongLikeRepositoryImpl {
        loginQqAccount()
        userPreferences.setCurrentPlatform(MusicPlatform.QQ)
        return SongLikeRepositoryImpl(
            apiService = FakeSongLikeApi(),
            scope = CoroutineScope(Job().apply { cancel() }),
            userPreferences = userPreferences,
            qqLikeService = service
        )
    }

    private fun TestScope.startLike(repository: SongLikeRepositoryImpl, mid: String, like: Boolean) {
        launch(UnconfinedTestDispatcher(testScheduler)) {
            repository.likeTrack(TrackId.qq(mid), like).collect { }
        }
    }

    private val failure = Result.failure<Unit>(AppError.NetworkError())

    @Test
    fun `红心失败只撤销自己那一次，不影响其他歌曲`() = runTest {
        val service = ControlledLikeService()
        val repository = likeRepository(service)
        startLike(repository, "mid_a", true)
        startLike(repository, "mid_b", true)
        awaitPending(service, 2)

        service.pending[1].complete(Result.success(Unit))
        service.pending[0].complete(failure)
        advanceUntilIdle()

        assertEquals(setOf(TrackId.qq("mid_b")), repository.likedTrackIds.value)
    }

    @Test
    fun `同一首歌较早请求失败不覆盖较新的操作`() = runTest {
        val service = ControlledLikeService()
        val repository = likeRepository(service)
        startLike(repository, "mid_a", true)
        startLike(repository, "mid_a", false)
        startLike(repository, "mid_a", true)
        awaitPending(service, 3)

        service.pending[2].complete(Result.success(Unit))
        service.pending[0].complete(failure)
        service.pending[1].complete(failure)
        advanceUntilIdle()

        assertEquals(setOf(TrackId.qq("mid_a")), repository.likedTrackIds.value)
    }

    @Test
    fun `同一首歌的请求依次失败后回到最初状态`() = runTest {
        for (order in listOf(listOf(0, 1), listOf(1, 0))) {
            val service = ControlledLikeService()
            val repository = likeRepository(service)
            startLike(repository, "mid_a", true)
            startLike(repository, "mid_a", false)
            awaitPending(service, 2)

            order.forEach { service.pending[it].complete(failure) }
            advanceUntilIdle()

            assertEquals(emptySet<TrackId>(), repository.likedTrackIds.value)
        }
    }

    // 账号与平台偏好读取不在测试调度器上，需等请求真正发出
    private fun TestScope.awaitPending(service: ControlledLikeService, count: Int) {
        advanceUntilIdle()
        assertEquals(count, service.pending.size)
    }

    @Test
    fun `删除第二页曲目时翻页取得真实 songType`() = runTest {
        loginQqAccount()
        val firstPage = (1..100).joinToString(",") { """{"id": $it, "mid": "mid_$it", "name": "歌$it", "type": 0}""" }
        enqueueCgiData("""{"dirinfo":{"id":9002,"dirid":5},"total_song_num":101,"hasmore":1,"songlist":[$firstPage]}""")
        enqueueCgiData(
            """{"dirinfo":{"id":9002,"dirid":5},"total_song_num":101,"hasmore":0,"songlist":[{"id":101,"mid":"mid_101","name":"歌101","type":5}]}"""
        )
        enqueueCgiData("""{"retCode":0}""")

        val track = UnifiedTrack(id = TrackId.qq("mid_101"), name = "歌101")
        playlistRepo.removeTracksFromPlaylist(PlaylistId.of(MusicPlatform.QQ, "dir:5"), listOf(track)).first().getOrThrow()

        val requests = List(3) {
            json.parseToJsonElement(server.takeRequest().body.readUtf8()).jsonObject["req_0"]!!.jsonObject
        }
        assertEquals("ENCRYPT_UIN_10001", requests[0]["param"]!!.jsonObject["enc_host_uin"]!!.jsonPrimitive.content)
        assertEquals(100, requests[1]["param"]!!.jsonObject["song_begin"]!!.jsonPrimitive.int)
        val removed = requests[2]["param"]!!.jsonObject["v_songInfo"]!!.jsonArray.single().jsonObject
        assertEquals(101L, removed["songId"]!!.jsonPrimitive.long)
        assertEquals(5, removed["songType"]!!.jsonPrimitive.int)
    }

    @Test
    fun `曲目不完整时拒绝排序`() = runTest {
        loginQqAccount()
        enqueueCgiData(
            """{"dirinfo":{"id":9002,"dirid":5},"total_song_num":2,"hasmore":0,"songlist":[{"id":111,"mid":"mid_1","name":"歌1"},{"id":222,"mid":"mid_2","name":"歌2"}]}"""
        )

        val track = UnifiedTrack(id = TrackId.qq("mid_1"), name = "歌1", qqSongId = 111L)
        val result = playlistRepo.sortPlaylistTracks(PlaylistId.of(MusicPlatform.QQ, "dir:5"), listOf(track)).first()

        assertTrue(result.isFailure)
        assertEquals(1, server.requestCount)
    }

    @Test
    fun `歌单元数据拉取失败时不发送删歌请求`() = runTest {
        loginQqAccount()
        server.enqueue(MockResponse().setResponseCode(500))

        val track = UnifiedTrack(id = TrackId.qq("mid_1"), name = "歌1", qqSongId = 111L)
        val result = playlistRepo.removeTracksFromPlaylist(PlaylistId.of(MusicPlatform.QQ, "dir:5"), listOf(track)).first()

        assertTrue(result.isFailure)
        assertEquals(1, server.requestCount)
    }

    @Test
    fun `改名与改简介保留歌单其余资料`() = runTest {
        loginQqAccount()
        val playlistId = PlaylistId.of(MusicPlatform.QQ, "dir:7")
        val current = """{"dirinfo":{"dirid":7,"title":"旧名","desc":"旧简介","picurl":"https://img.test/1.jpg","picurl2":"https://img.test/2.jpg","dir_show":2,"tag":[{"id":11},{"id":22}]}}"""

        enqueueCgiData(current)
        enqueueCgiData("""{"retCode":0}""")
        assertTrue(playlistRepo.renamePlaylist(playlistId, " 新名 ").first().isSuccess)
        val read = takeCgiRequest()
        assertEquals("uniform_get_Dissinfo", read["method"]!!.jsonPrimitive.content)
        val rename = takeCgiRequest()
        assertEquals("music.musicasset.PlaylistBaseWrite", rename["module"]!!.jsonPrimitive.content)
        assertEquals("EditPlaylist", rename["method"]!!.jsonPrimitive.content)
        assertEquals(
            json.parseToJsonElement(
                """{"dirId":7,"mask":95,"dirNewName":"新名","dirNewDesc":"旧简介","dirNewPicUrl":"https://img.test/1.jpg","dirNewPicUrl2":"https://img.test/2.jpg","dirNewtaglist":"11,22","dirShow":2}"""
            ),
            rename["param"]
        )

        enqueueCgiData(current)
        enqueueCgiData("""{"retCode":0}""")
        assertTrue(playlistRepo.updateDescription(playlistId, "").first().isSuccess)
        takeCgiRequest()
        val describe = takeCgiRequest()["param"]!!.jsonObject
        assertEquals("旧名", describe["dirNewName"]!!.jsonPrimitive.content)
        assertEquals("", describe["dirNewDesc"]!!.jsonPrimitive.content)
    }

    @Test
    fun `读不到歌单原有资料时不发送编辑请求`() = runTest {
        loginQqAccount()
        enqueueCgiData("{}")
        assertTrue(playlistRepo.renamePlaylist(PlaylistId.of(MusicPlatform.QQ, "dir:7"), "新名").first().isFailure)
        assertEquals(1, server.requestCount)

        assertTrue(playlistRepo.renamePlaylist(PlaylistId.of(MusicPlatform.QQ, "dir:201"), "新名").first().isFailure)
        assertTrue(playlistRepo.renamePlaylist(PlaylistId.of(MusicPlatform.QQ, "dir:7"), " ").first().isFailure)
        assertEquals(1, server.requestCount)
    }

    @Test
    fun `平台关闭时曲库与歌单仓储均直接返回关闭错误`() = runTest {
        val disabledLibrary = QqPlatformLibraryRepository(playlistService, isEnabled = { false })
        val disabledPlaylist = QqPlatformPlaylistRepository(playlistService, isEnabled = { false })

        val libErr = disabledLibrary.getUserPlaylists(AccountId.qq("10001")).first().exceptionOrNull()
        assertTrue(libErr is IllegalStateException)
        assertEquals("QQ 音乐平台已关闭", libErr?.message)

        val artistErr = disabledLibrary.getFavoriteArtists(MusicPlatform.QQ).first().exceptionOrNull()
        assertEquals("QQ 音乐平台已关闭", artistErr?.message)

        val albumErr = disabledLibrary.getCollectedAlbums(MusicPlatform.QQ).first().exceptionOrNull()
        assertEquals("QQ 音乐平台已关闭", albumErr?.message)

        val plErr = disabledPlaylist.getPlaylistDetail(PlaylistId.of(MusicPlatform.QQ, "9002")).first().exceptionOrNull()
        assertTrue(plErr is IllegalStateException)
        assertEquals("QQ 音乐平台已关闭", plErr?.message)

        val createErr = disabledPlaylist.createPlaylist(MusicPlatform.QQ, "test").first().exceptionOrNull()
        assertEquals("QQ 音乐平台已关闭", createErr?.message)

        assertEquals(0, server.requestCount)
    }

    private class FakeSongLikeApi : SongLikeApi {
        override suspend fun getLikedSongIds(body: LikeSongListRequest): LikeSongListResponse =
            LikeSongListResponse(code = 200, ids = emptyList())

        override suspend fun likeSong(body: LikeSongRequest): LikeSongResponse =
            LikeSongResponse(code = 200)
    }
}
