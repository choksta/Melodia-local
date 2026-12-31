package com.lin0721.linmusic.feature.music.ui

import com.lin0721.linmusic.core.auth.UserPreferences
import com.lin0721.linmusic.core.kugou.KugouClientMode
import com.lin0721.linmusic.core.kugou.KugouConfig
import com.lin0721.linmusic.core.kugou.KugouDeviceStore
import com.lin0721.linmusic.core.kugou.KugouDiscoverService
import com.lin0721.linmusic.core.kugou.KugouGatewayClient
import com.lin0721.linmusic.core.platform.ArtistId
import com.lin0721.linmusic.core.platform.TrackId
import com.lin0721.linmusic.core.platform.UnifiedArtist
import com.lin0721.linmusic.core.platform.UnifiedTrack
import com.lin0721.linmusic.core.platform.repository.KugouPlatformDiscoverRepository
import com.lin0721.linmusic.core.platform.repository.PlatformDiscoverRepository
import com.lin0721.linmusic.core.platform.repository.QqPlatformDiscoverRepository
import com.lin0721.linmusic.core.platform.repository.UnifiedArtistFilterOption
import com.lin0721.linmusic.core.platform.repository.UnifiedArtistFilters
import com.lin0721.linmusic.core.platform.repository.UnifiedArtistQuery
import com.lin0721.linmusic.core.platform.repository.UnifiedArtistsPage
import com.lin0721.linmusic.core.platform.repository.UnifiedDailySong
import com.lin0721.linmusic.core.platform.repository.UnifiedDiscoverFeed
import com.lin0721.linmusic.core.platform.repository.UnifiedDiscoverPlaylistPage
import com.lin0721.linmusic.core.platform.repository.UnifiedPlaylistTag
import com.lin0721.linmusic.core.platform.repository.UnifiedRadioGroup
import com.lin0721.linmusic.core.platform.repository.UnifiedRadioStation
import com.lin0721.linmusic.core.platform.repository.UnifiedRadioTracks
import com.lin0721.linmusic.core.platform.repository.UnifiedRank
import com.lin0721.linmusic.core.platform.repository.UnifiedRankTracksPage
import com.lin0721.linmusic.core.platform.repository.UnifiedScene
import com.lin0721.linmusic.core.platform.repository.UnifiedSceneTag
import com.lin0721.linmusic.core.player.PersonalFmMode
import com.lin0721.linmusic.core.player.PlatformRadioController
import com.lin0721.linmusic.core.player.PlaySource
import com.lin0721.linmusic.core.player.PlaybackPreferences
import com.lin0721.linmusic.core.player.PlaybackQueue
import com.lin0721.linmusic.core.player.PlaybackStateStore
import com.lin0721.linmusic.core.player.QueueItem
import com.lin0721.linmusic.core.player.playSourceText
import com.lin0721.linmusic.core.player.queueContextLabel
import com.lin0721.linmusic.core.player.resolveQueueSourceDestination
import com.lin0721.linmusic.core.preferences.SettingsPreferences
import com.lin0721.linmusic.core.qq.QqCgiClient
import com.lin0721.linmusic.core.qq.QqConfig
import com.lin0721.linmusic.core.qq.QqDiscoverService
import com.lin0721.linmusic.core.source.MusicPlatform
import com.lin0721.linmusic.feature.podcast.ui.FakePlaybackController
import com.lin0721.linmusic.feature.podcast.ui.InMemoryPreferencesStore
import com.lin0721.linmusic.feature.podcast.ui.testResourceProvider
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.int
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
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
import java.security.KeyPairGenerator
import java.util.Base64
import java.util.concurrent.TimeUnit

@OptIn(ExperimentalCoroutinesApi::class)
class SceneRadioArtistLibraryTest {

    private lateinit var server: MockWebServer
    private lateinit var store: InMemoryPreferencesStore
    private lateinit var prefs: UserPreferences
    private lateinit var kugouService: KugouDiscoverService
    private lateinit var qqService: QqDiscoverService
    private val json = Json { ignoreUnknownKeys = true }

    @Before
    fun setUp() {
        Dispatchers.setMain(UnconfinedTestDispatcher())
        server = MockWebServer()
        server.start()
        val baseUrl = server.url("/").toString().trimEnd('/')
        store = InMemoryPreferencesStore()
        prefs = UserPreferences(store, nowMs = { 1_700_000_000_000L })
        val okHttp = OkHttpClient.Builder().connectTimeout(5, TimeUnit.SECONDS).build()

        val keyPair = KeyPairGenerator.getInstance("RSA").apply { initialize(1024) }.generateKeyPair()
        val pem = "-----BEGIN PUBLIC KEY-----\n" +
            Base64.getEncoder().encodeToString(keyPair.public.encoded) +
            "\n-----END PUBLIC KEY-----"
        val kgConfig = KugouConfig(
            initialMode = KugouClientMode.LITE,
            gatewayBaseUrl = baseUrl,
            baseUrlRewriter = { baseUrl },
            overridePublicKeyPem = pem
        )
        kugouService = KugouDiscoverService(
            config = kgConfig,
            deviceStore = KugouDeviceStore(store),
            gatewayClient = KugouGatewayClient(kgConfig, KugouDeviceStore(store), prefs, { 1_700_000_000_000L }, okHttp),
            userPreferences = prefs,
            nowMs = { 1_700_000_000_000L }
        )
        val qqConfig = QqConfig(
            cgiUrl = "$baseUrl/cgi-bin/musicu.fcg",
            urlRewriter = { baseUrl + "/" + it.substringAfter("://").substringAfter("/", "") }
        )
        qqService = QqDiscoverService(QqCgiClient(qqConfig, prefs, okHttp), prefs)
    }

    @After
    fun tearDown() {
        server.shutdown()
        Dispatchers.resetMain()
    }

    private fun testTrack(platform: MusicPlatform, id: String, name: String = "歌$id") = UnifiedTrack(
        id = TrackId.of(platform, id),
        name = name,
        artists = listOf(UnifiedArtist(name = "歌手"))
    )

    private class FakeDiscoverRepo : PlatformDiscoverRepository {
        var scenesLoader: suspend () -> Result<List<UnifiedScene>> = { Result.success(emptyList()) }
        var sceneTracksLoader: suspend (UnifiedScene, Long, Int) -> Result<List<UnifiedTrack>> = { _, _, _ -> Result.success(emptyList()) }
        var radioGroupsLoader: suspend () -> Result<List<UnifiedRadioGroup>> = { Result.success(emptyList()) }
        var radioTracksLoader: suspend (UnifiedRadioStation, Int) -> Result<UnifiedRadioTracks> = { _, _ -> Result.success(UnifiedRadioTracks()) }
        var artistLibraryLoader: suspend (UnifiedArtistQuery, Int) -> Result<UnifiedArtistsPage> = { _, p -> Result.success(UnifiedArtistsPage(page = p)) }

        override fun getDailyRecommendSongs(platform: MusicPlatform) = flowOf(Result.success(emptyList<UnifiedDailySong>()))
        override fun getPersonalFmSongs(platform: MusicPlatform, mode: PersonalFmMode) = flowOf(Result.success(emptyList<UnifiedTrack>()))
        override fun trashFmSong(platform: MusicPlatform, track: UnifiedTrack, playedSeconds: Long) = flowOf(Result.success(Unit))
        override fun getRecommendedPlaylists(platform: MusicPlatform, page: Int, pageSize: Int) =
            flowOf(Result.success(UnifiedDiscoverPlaylistPage(emptyList())))
        override fun getRankList(platform: MusicPlatform) = flowOf(Result.success(emptyList<UnifiedRank>()))
        override fun getRankTracks(rank: UnifiedRank, page: Int, pageSize: Int, query: com.lin0721.linmusic.core.platform.repository.UnifiedRankQuery) =
            flowOf(Result.success(UnifiedRankTracksPage(rank, emptyList())))
        override fun getDiscoverFeed(platform: MusicPlatform, refresh: Boolean) =
            flowOf(Result.success(UnifiedDiscoverFeed(platform)))

        override fun getScenes(platform: MusicPlatform) = flow { emit(scenesLoader()) }
        override fun getSceneTracks(scene: UnifiedScene, tagId: Long, page: Int) = flow { emit(sceneTracksLoader(scene, tagId, page)) }
        override fun getRadioGroups(platform: MusicPlatform) = flow { emit(radioGroupsLoader()) }
        override fun getRadioTracks(station: UnifiedRadioStation, offset: Int) = flow { emit(radioTracksLoader(station, offset)) }
        override fun getArtistLibrary(platform: MusicPlatform, query: UnifiedArtistQuery, page: Int) =
            flow { emit(artistLibraryLoader(query, page)) }
    }

    @Test
    fun `酷狗场景列表、场景取歌参数与电台 offset 续取解析`() = runTest {
        val sceneListJson = """
            {"status":1,"errcode":0,"data":{"list":[
              {"scene_id":1,"title":"助眠专区","label":"催眠/纯音/雨声","color":"#256688",
               "pic":"http://mobileservice.bssdl.kugou.com/s1.jpg","bg_pic":"http://mobileservice.bssdl.kugou.com/s1_bg.jpg","extra":{"song_count":1133},
               "music_tag":{"module_id":595,"module_extra":[{"tag_id":42907,"quku_tag_id":94301,"tag_name":"快速入睡","pic":"http://img/t1.jpg"}]}},
              {"scene_id":2,"title":"没有标签的场景"}
            ]}}
        """.trimIndent()
        val sceneTracksJson = """
            {"status":1,"errcode":0,"data":{"list":[
              {"hash":"AAA111","songname":"雨声","author_name":"白噪音","timelength":280000,"cover":"http://img/{size}/c1.jpg"}
            ]}}
        """.trimIndent()
        val radioRcmdJson = """
            {"status":1,"error_code":0,"data":[
              {"fmid":"1048","fmtype":2,"fmname":"短视频热门歌","imgurl":"http://img/{size}/fm.jpg","description":"热歌"}
            ]}
        """.trimIndent()
        val radioTracksJson = """
            {"status":1,"error_code":0,"data":[{"offset":20,"fmtype":2,"songs":[
              {"hash":"BBB222","name":"莫文蔚 - 阴天","time":242337,"trans_param":{"union_cover":"http://img/{size}/r1.jpg"}}
            ]}]}
        """.trimIndent()

        val recorded = mutableListOf<RecordedRequest>()
        server.dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse {
                synchronized(recorded) { recorded += request }
                return when (request.requestUrl!!.encodedPath) {
                    "/scene/v1/scene/list" -> MockResponse().setBody(sceneListJson)
                    "/scene/v1/scene/audio_list" -> MockResponse().setBody(sceneTracksJson)
                    "/v1/rcmd_list" -> MockResponse().setBody(radioRcmdJson)
                    "/v1/class_fm_song" -> MockResponse().setResponseCode(500)
                    "/v1/app_song_list_offset" -> MockResponse().setBody(radioTracksJson)
                    else -> MockResponse().setResponseCode(404)
                }
            }
        }

        val repo = KugouPlatformDiscoverRepository(kugouService)
        val scenes = repo.getScenes(MusicPlatform.KUGOU).first().getOrThrow()
        assertEquals(1, scenes.size)
        assertEquals(0xFF256688L, scenes[0].color)
        assertEquals(42907L, scenes[0].tags.single().id)
        assertEquals("https://mobileservicebssdl.kugou.com/s1_bg.jpg", scenes[0].coverUrl)

        val tracks = repo.getSceneTracks(scenes[0], 42907L, page = 2).first().getOrThrow()
        assertEquals(1, tracks.size)
        val audioReq = recorded.first { it.requestUrl!!.encodedPath == "/scene/v1/scene/audio_list" }
        assertEquals("42907", audioReq.requestUrl!!.queryParameter("tag"))
        assertEquals("2", audioReq.requestUrl!!.queryParameter("page"))
        assertEquals("30", audioReq.requestUrl!!.queryParameter("page_size"))

        // 分类电台失败时推荐电台仍正常返回
        val groups = repo.getRadioGroups(MusicPlatform.KUGOU).first().getOrThrow()
        assertEquals(1, groups.size)
        assertEquals("", groups[0].name)
        assertEquals("1048", groups[0].stations.single().id)

        val stationPage = repo.getRadioTracks(groups[0].stations.single(), offset = -1).first().getOrThrow()
        assertEquals(20, stationPage.nextOffset)
        assertEquals("阴天", stationPage.tracks.single().name)
        assertEquals("莫文蔚", stationPage.tracks.single().artists.single().name)
        assertEquals(242337L, stationPage.tracks.single().durationMs)
    }

    @Test
    fun `QQ 电台过滤 99 与空组，首选为空走备用，歌手库解析分页与筛选`() = runTest {
        val radioListResp = """
            {"code":0,"req_0":{"code":0,"data":{"radio_list":[
              {"title":"热门","list":[
                {"id":99,"title":"猜你喜欢","pic_url":"http://y.gtimg.cn/99.png","listenNum":100},
                {"id":101,"title":"随心听","pic_url":"http://y.gtimg.cn/101.jpg","listenNum":48791}
              ]},
              {"title":"最近","list":[]}
            ]}}}
        """.trimIndent()
        val emptyPrimary = """{"code":0,"req_0":{"code":0,"data":{"tracks":[]}}}"""
        val fallbackTracks = """
            {"code":0,"req_0":{"code":0,"data":{"tracks":[
              {"id":1,"mid":"001abc","name":"备用歌","interval":200,"singer":[{"id":1,"mid":"00s1","name":"歌手"}]}
            ]}}}
        """.trimIndent()
        val artistResp = """
            {"code":0,"req_0":{"code":0,"data":{
              "total":100,
              "singerlist":[{"singer_mid":"0025NhlN2yWrP4","singer_name":"周杰伦","singer_pic":"http://y.gtimg.cn/jay.webp"}],
              "tags":{"area":[{"id":-100,"name":"全部"}],"sex":[{"id":0,"name":"男"}],"genre":[{"id":1,"name":"流行"}],"index":[{"id":1,"name":"A"}]}
            }}}
        """.trimIndent()

        var artistSin = -1
        var primarySongIdsEmpty = false
        server.dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse {
                val reqObj = json.parseToJsonElement(request.body.readUtf8()).jsonObject["req_0"]!!.jsonObject
                val module = reqObj["module"]!!.jsonPrimitive.content
                val method = reqObj["method"]!!.jsonPrimitive.content
                val param = reqObj["param"]!!.jsonObject
                return when {
                    method == "GetRadiolist" -> MockResponse().setBody(radioListResp)
                    module == "music.radioProxy.MbTrackRadioSvr" -> {
                        primarySongIdsEmpty = param["song_ids"]!!.jsonArray.isEmpty()
                        MockResponse().setBody(emptyPrimary)
                    }
                    module == "mb_track_radio_svr" -> MockResponse().setBody(fallbackTracks)
                    method == "get_singer_list" -> {
                        artistSin = param["sin"]!!.jsonPrimitive.int
                        MockResponse().setBody(artistResp)
                    }
                    else -> MockResponse().setResponseCode(404)
                }
            }
        }

        val repo = QqPlatformDiscoverRepository(qqService)
        val groups = repo.getRadioGroups(MusicPlatform.QQ).first().getOrThrow()
        assertEquals(1, groups.size)
        assertEquals("101", groups[0].stations.single().id)
        assertTrue(groups[0].stations.single().coverUrl.startsWith("https://"))

        val stationTracks = repo.getRadioTracks(groups[0].stations.single()).first().getOrThrow()
        assertTrue(primarySongIdsEmpty)
        assertEquals("备用歌", stationTracks.tracks.single().name)

        val artistsPage = repo.getArtistLibrary(MusicPlatform.QQ, UnifiedArtistQuery(area = 200), page = 2).first().getOrThrow()
        assertEquals(80, artistSin)
        assertTrue(artistsPage.hasMore)
        assertTrue(artistsPage.artists.single().avatarUrl.startsWith("https://"))
    }

    @Test
    fun `PlatformRadioController 上下文编解码、去重、重取上限与平台关闭`() = runTest {
        val station = UnifiedRadioStation(MusicPlatform.KUGOU, "1048", type = 2, name = "热门:电台")
        val ctx = PlatformRadioController.contextOf(station)
        assertEquals("platform_radio:kugou:1048:2:热门:电台", ctx)
        val parsed = PlatformRadioController.parse(ctx)
        assertEquals(MusicPlatform.KUGOU, parsed?.platform)
        assertEquals("1048", parsed?.id)
        assertEquals(2, parsed?.type)
        assertEquals("热门:电台", parsed?.name)
        assertEquals("热门:电台", playSourceText(ctx, "").second)
        assertEquals("热门:电台", queueContextLabel(ctx))
        assertEquals("歌单A", queueContextLabel("歌单A"))
        assertTrue(PlatformRadioController.isPlaying(ctx, station.copy(name = "改名")))
        assertFalse(PlatformRadioController.isPlaying(ctx, station.copy(type = 3)))
        assertNull(PlatformRadioController.parse("platform_radio:netease:1:0"))
        assertNull(PlatformRadioController.parse("platform_radio:bad"))
        assertNull(resolveQueueSourceDestination(PlaySource(PlaySource.Kind.STATION, 0L, "电台"), ctx, null))

        // 全重复最多重取 2 次（共 3 次调用）
        val settings = SettingsPreferences(store)
        val queue = PlaybackQueue()
        val fmScope = CoroutineScope(Dispatchers.Unconfined)
        var calls = 0
        val repo = FakeDiscoverRepo().apply {
            radioTracksLoader = { _, _ ->
                calls++
                Result.success(UnifiedRadioTracks(listOf(testTrack(MusicPlatform.KUGOU, "DUP"))))
            }
        }
        val controller = PlatformRadioController(fmScope, repo, settings, queue, PlaybackStateStore(fmScope, PlaybackPreferences(store)))
        queue.setPlayContext(ctx)
        queue.replaceAll(listOf(QueueItem.fromUnified(testTrack(MusicPlatform.KUGOU, "DUP"))), 0)
        controller.prefetchOnPlay()
        assertEquals(3, calls)

        // 酷狗沿用返回的 offset，首批重复后接着取下一批
        val offsets = mutableListOf<Int>()
        repo.radioTracksLoader = { _, offset ->
            offsets += offset
            val id = if (offset < 0) "DUP" else "NEW$offset"
            Result.success(UnifiedRadioTracks(listOf(testTrack(MusicPlatform.KUGOU, id)), nextOffset = offset + 21))
        }
        controller.prefetchOnPlay()
        assertEquals(listOf(-1, 20), offsets)
        assertEquals(2, queue.size)

        // 平台关闭时不请求
        calls = 0
        settings.saveKugouPlatformEnabled(false)
        controller.prefetchOnPlay()
        assertEquals(0, calls)
    }

    @Test
    fun `四个 ViewModel 状态流、去重标签、翻页与切换竞态`() = runTest {
        val scene1 = UnifiedScene(MusicPlatform.KUGOU, 1L, 595L, "助眠专区", tags = listOf(UnifiedSceneTag(10L, "快速入睡")))
        val fakeRepo = FakeDiscoverRepo().apply {
            scenesLoader = { Result.success(listOf(scene1)) }
            sceneTracksLoader = { _, _, p ->
                if (p == 1) Result.success(listOf(testTrack(MusicPlatform.KUGOU, "s1"))) else Result.success(emptyList())
            }
            radioGroupsLoader = {
                Result.success(listOf(UnifiedRadioGroup("热门", listOf(UnifiedRadioStation(MusicPlatform.QQ, "101", name = "随心听")))))
            }
        }
        val player = FakePlaybackController()

        // 场景列表：仅移除已下发专区（id=1 睡前）对应的标签
        val sceneVm = PlatformSceneViewModel(fakeRepo, prefs, testResourceProvider, MusicPlatform.KUGOU)
        sceneVm.loadIfNeeded()
        val remaining = sceneVm.remainingTags(
            listOf(UnifiedPlaylistTag(1, "睡前"), UnifiedPlaylistTag(2, "车载"))
        )
        assertEquals(listOf("车载"), remaining.map { it.name })

        // 场景详情：第 1 页不满 30 仍 hasMore=true，第 2 页空页才 hasMore=false
        val detailVm = PlatformSceneDetailViewModel(scene1, fakeRepo, player, testResourceProvider)
        detailVm.loadIfNeeded()
        assertTrue(detailVm.uiState.value.currentTab.hasMore)
        detailVm.playAll()
        assertEquals("助眠专区 · 快速入睡", player.queueCalls.last().playContext)
        detailVm.loadMore()
        assertFalse(detailVm.uiState.value.currentTab.hasMore)

        // 电台：空电台提示
        val radioVm = PlatformRadioViewModel(fakeRepo, player, prefs, testResourceProvider, MusicPlatform.QQ)
        val toasts = mutableListOf<String>()
        val toastJob = launch(UnconfinedTestDispatcher(testScheduler)) { radioVm.toastEvent.collect { toasts += it } }
        radioVm.loadIfNeeded()
        radioVm.togglePlay(UnifiedRadioStation(MusicPlatform.QQ, "101", name = "随心听"))
        assertTrue(toasts.isNotEmpty())
        toastJob.cancel()

        // 歌手库：筛选保留且快速切换只保留最后一次
        val d1 = CompletableDeferred<Result<UnifiedArtistsPage>>()
        val d2 = CompletableDeferred<Result<UnifiedArtistsPage>>()
        val filters = UnifiedArtistFilters(areas = listOf(UnifiedArtistFilterOption(200, "内地")))
        var reqCount = 0
        fakeRepo.artistLibraryLoader = { _, _ ->
            reqCount++
            when (reqCount) {
                1 -> Result.success(UnifiedArtistsPage(listOf(UnifiedArtist(ArtistId.of(MusicPlatform.QQ, "a0"), "初始")), filters, 10, 1, false))
                2 -> d1.await()
                else -> d2.await()
            }
        }
        val artistVm = PlatformArtistLibraryViewModel(fakeRepo, prefs, testResourceProvider, MusicPlatform.QQ)
        artistVm.loadIfNeeded()
        artistVm.updateQuery { it.copy(area = 200) }
        artistVm.updateQuery { it.copy(gender = 0) }
        d2.complete(Result.success(UnifiedArtistsPage(listOf(UnifiedArtist(ArtistId.of(MusicPlatform.QQ, "a2"), "最终")), filters, 1, 1, false)))
        d1.complete(Result.success(UnifiedArtistsPage(listOf(UnifiedArtist(ArtistId.of(MusicPlatform.QQ, "a1"), "过期")), filters, 1, 1, false)))
        val finalArtists = artistVm.uiState.value as PlatformArtistLibraryUiState.Success
        assertEquals(listOf("最终"), finalArtists.artists.map { it.name })
        assertNotNull(finalArtists.filters.areas.firstOrNull())
    }

    @Test
    fun `场景翻页途中刷新或关闭平台后仍能继续加载`() = runTest {
        val scene = UnifiedScene(MusicPlatform.KUGOU, 1L, 595L, "助眠专区", tags = listOf(UnifiedSceneTag(10L, "快速入睡")))
        val enabled = MutableStateFlow(true)
        var gate = CompletableDeferred<Unit>()
        var blockedPage = 2
        val repo = FakeDiscoverRepo().apply {
            sceneTracksLoader = { _, _, page ->
                if (page == blockedPage) gate.await()
                Result.success(listOf(testTrack(MusicPlatform.KUGOU, "s$page")))
            }
        }
        val vm = PlatformSceneDetailViewModel(
            scene, repo, FakePlaybackController(), testResourceProvider, platformEnabledFlow = enabled
        )
        vm.loadIfNeeded()
        vm.loadMore()
        assertTrue(vm.uiState.value.currentTab.isLoadingMore)
        vm.refresh()
        assertFalse(vm.uiState.value.currentTab.isLoadingMore)
        gate.complete(Unit)
        vm.loadMore()
        assertEquals(listOf("s1", "s2"), vm.uiState.value.currentTab.tracks.map { it.id.rawId })

        gate = CompletableDeferred()
        blockedPage = 1
        val reopened = PlatformSceneDetailViewModel(
            scene, repo, FakePlaybackController(), testResourceProvider, platformEnabledFlow = enabled
        )
        reopened.loadIfNeeded()
        assertTrue(reopened.uiState.value.currentTab.isLoading)
        enabled.value = false
        assertTrue(reopened.uiState.value.disabled)
        gate.complete(Unit)
        enabled.value = true
        assertEquals(listOf("s1"), reopened.uiState.value.currentTab.tracks.map { it.id.rawId })
        assertFalse(reopened.uiState.value.currentTab.isLoading)
    }

    @Test
    fun `场景下一页全是重复歌曲时停止翻页`() = runTest {
        val scene = UnifiedScene(MusicPlatform.KUGOU, 1L, 595L, "助眠专区", tags = listOf(UnifiedSceneTag(10L, "快速入睡")))
        val repo = FakeDiscoverRepo().apply {
            sceneTracksLoader = { _, _, _ -> Result.success(listOf(testTrack(MusicPlatform.KUGOU, "s1"))) }
        }
        val vm = PlatformSceneDetailViewModel(scene, repo, FakePlaybackController(), testResourceProvider)
        vm.loadIfNeeded()
        assertTrue(vm.uiState.value.currentTab.hasMore)
        vm.loadMore()
        assertEquals(1, vm.uiState.value.currentTab.tracks.size)
        assertFalse(vm.uiState.value.currentTab.hasMore)
    }

    @Test
    fun `场景播放键在当前标签正播放时暂停，否则从头放`() = runTest {
        val scene = UnifiedScene(
            MusicPlatform.KUGOU, 1L, 595L, "助眠专区",
            tags = listOf(UnifiedSceneTag(10L, "快速入睡"), UnifiedSceneTag(11L, "雨声"))
        )
        val repo = FakeDiscoverRepo().apply {
            sceneTracksLoader = { _, _, _ -> Result.success(listOf(testTrack(MusicPlatform.KUGOU, "s1"))) }
        }
        val player = FakePlaybackController()
        val vm = PlatformSceneDetailViewModel(scene, repo, player, testResourceProvider)
        val states = mutableListOf<Boolean>()
        backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) { vm.isPlaying.collect { states += it } }
        assertEquals("助眠", scene.displayName)

        vm.loadIfNeeded()
        vm.togglePlay()
        assertEquals(1, player.queueCalls.size)
        player.mutablePlayContext.value = player.queueCalls.last().playContext
        player.playWhenReady.value = true
        assertTrue(states.last())
        vm.togglePlay()
        assertEquals(1, player.queueCalls.size)

        vm.selectTag(11L)
        assertFalse(states.last())
        vm.togglePlay()
        assertEquals("助眠专区 · 雨声", player.queueCalls.last().playContext)
    }
}
