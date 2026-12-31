package com.lin0721.linmusic.feature.home.ui

import com.lin0721.linmusic.core.auth.StoredAccount
import com.lin0721.linmusic.core.auth.UserPreferences
import com.lin0721.linmusic.core.kugou.KugouClientMode
import com.lin0721.linmusic.core.kugou.KugouConfig
import com.lin0721.linmusic.core.kugou.KugouDeviceStore
import com.lin0721.linmusic.core.kugou.KugouDiscoverService
import com.lin0721.linmusic.core.kugou.KugouGatewayClient
import com.lin0721.linmusic.core.lanlink.LanLinkJson
import com.lin0721.linmusic.core.lanlink.LanLinkMessage
import com.lin0721.linmusic.core.lanlink.RemoteCommandAction
import com.lin0721.linmusic.core.platform.KugouTrackMeta
import com.lin0721.linmusic.core.platform.TrackId
import com.lin0721.linmusic.core.platform.UnifiedTrack
import com.lin0721.linmusic.core.platform.repository.KugouPlatformDiscoverRepository
import com.lin0721.linmusic.core.platform.repository.PersonalFmFeedback
import com.lin0721.linmusic.core.platform.repository.PlatformDiscoverRepository
import com.lin0721.linmusic.core.platform.repository.UnifiedDailySong
import com.lin0721.linmusic.core.platform.repository.UnifiedDiscoverFeed
import com.lin0721.linmusic.core.platform.repository.UnifiedDiscoverPlaylistPage
import com.lin0721.linmusic.core.platform.repository.UnifiedRank
import com.lin0721.linmusic.core.platform.repository.UnifiedRankTracksPage
import com.lin0721.linmusic.core.player.PersonalFmController
import com.lin0721.linmusic.core.player.PersonalFmMode
import com.lin0721.linmusic.core.player.PlaybackController
import com.lin0721.linmusic.core.player.PlaybackPreferences
import com.lin0721.linmusic.core.player.PlaybackQueue
import com.lin0721.linmusic.core.player.PlaybackStateStore
import com.lin0721.linmusic.core.player.QueueItem
import com.lin0721.linmusic.core.player.data.PlaybackRepository
import com.lin0721.linmusic.core.preferences.SettingsPreferences
import com.lin0721.linmusic.core.source.MusicPlatform
import com.lin0721.linmusic.feature.podcast.ui.FakePlaybackController
import com.lin0721.linmusic.feature.podcast.ui.InMemoryPreferencesStore
import com.lin0721.linmusic.feature.podcast.ui.testResourceProvider
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import okhttp3.OkHttpClient
import okhttp3.mockwebserver.Dispatcher
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import okhttp3.mockwebserver.RecordedRequest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.lang.reflect.Proxy
import java.security.KeyPairGenerator
import java.util.Base64
import java.util.concurrent.TimeUnit

@OptIn(ExperimentalCoroutinesApi::class)
class KugouPersonalFmSharedTest {

    private val json = Json { ignoreUnknownKeys = true }

    @Before
    fun setUp() {
        Dispatchers.setMain(StandardTestDispatcher())
    }

    @After
    fun tearDown() {
        Dispatchers.resetMain()
    }

    private fun kugouTrack(hash: String, mixSongId: Long = 100L) = UnifiedTrack(
        id = TrackId.kugou(hash),
        name = "歌_$hash",
        kugouMeta = KugouTrackMeta(hash = hash, mixSongId = mixSongId)
    )

    private fun stubPlaybackRepo(): PlaybackRepository = Proxy.newProxyInstance(
        PlaybackRepository::class.java.classLoader,
        arrayOf(PlaybackRepository::class.java)
    ) { _, method, _ ->
        when (method.returnType) {
            Flow::class.java -> flowOf(Result.success(emptyList<Any>()))
            else -> null
        }
    } as PlaybackRepository

    private class FakeFmDiscoverRepo : PlatformDiscoverRepository {
        val fmCalls = mutableListOf<PersonalFmMode>()
        val reportCalls = mutableListOf<Triple<PersonalFmMode, PersonalFmFeedback, Int>>()
        var fmLoader: suspend (PersonalFmMode) -> Result<List<UnifiedTrack>> = { Result.success(emptyList()) }
        var reportLoader: suspend (PersonalFmMode, PersonalFmFeedback, Int) -> Result<List<UnifiedTrack>> =
            { _, _, _ -> Result.success(emptyList()) }

        override fun getDailyRecommendSongs(platform: MusicPlatform) = flowOf(Result.success(emptyList<UnifiedDailySong>()))
        override fun getPersonalFmSongs(platform: MusicPlatform, mode: PersonalFmMode): Flow<Result<List<UnifiedTrack>>> = flow {
            fmCalls += mode
            emit(fmLoader(mode))
        }
        override fun trashFmSong(platform: MusicPlatform, track: UnifiedTrack, playedSeconds: Long) = flowOf(Result.success(Unit))
        override fun reportPersonalFmPlay(
            platform: MusicPlatform,
            mode: PersonalFmMode,
            feedback: PersonalFmFeedback,
            remainCount: Int
        ): Flow<Result<List<UnifiedTrack>>> = flow {
            reportCalls += Triple(mode, feedback, remainCount)
            emit(reportLoader(mode, feedback, remainCount))
        }
        override fun getRecommendedPlaylists(platform: MusicPlatform, page: Int, pageSize: Int) =
            flowOf(Result.success(UnifiedDiscoverPlaylistPage(emptyList())))
        override fun getRankList(platform: MusicPlatform) = flowOf(Result.success(emptyList<UnifiedRank>()))
        override fun getRankTracks(rank: UnifiedRank, page: Int, pageSize: Int, query: com.lin0721.linmusic.core.platform.repository.UnifiedRankQuery) =
            flowOf(Result.success(UnifiedRankTracksPage(rank, emptyList())))
        override fun getDiscoverFeed(platform: MusicPlatform, refresh: Boolean) =
            flowOf(Result.success(UnifiedDiscoverFeed(platform)))
    }

    @Test
    fun `模式按平台区分且偏好互不覆盖`() = runTest {
        assertEquals(6, PersonalFmMode.modesOf(MusicPlatform.NETEASE).size)
        assertEquals(listOf(PersonalFmMode.KUGOU_NORMAL, PersonalFmMode.KUGOU_SMALL, PersonalFmMode.KUGOU_CLIMAX), PersonalFmMode.modesOf(MusicPlatform.KUGOU))
        assertTrue(PersonalFmMode.modesOf(MusicPlatform.QQ).isEmpty())
        assertEquals(PersonalFmMode.KUGOU_NORMAL, PersonalFmMode.defaultOf(MusicPlatform.KUGOU))
        assertEquals(PersonalFmMode.DEFAULT, PersonalFmMode.defaultOf(MusicPlatform.NETEASE))

        val store = InMemoryPreferencesStore()
        val settings = SettingsPreferences(store)
        settings.savePersonalFmMode(PersonalFmMode.FOCUS)
        settings.savePersonalFmMode(PersonalFmMode.KUGOU_SMALL)

        assertEquals(PersonalFmMode.FOCUS, settings.personalFmModeOf(MusicPlatform.NETEASE).first())
        assertEquals(PersonalFmMode.KUGOU_SMALL, settings.personalFmModeOf(MusicPlatform.KUGOU).first())
    }

    @Test
    fun `酷狗模式映射与上报参数及剩余数大于 4 返回空列表`() = runTest {
        val server = MockWebServer()
        server.start()
        try {
            val baseUrl = server.url("/").toString().trimEnd('/')
            val keyPair = KeyPairGenerator.getInstance("RSA").apply { initialize(1024) }.generateKeyPair()
            val pem = "-----BEGIN PUBLIC KEY-----\n" +
                Base64.getEncoder().encodeToString(keyPair.public.encoded) +
                "\n-----END PUBLIC KEY-----"
            val store = InMemoryPreferencesStore()
            val prefs = UserPreferences(store, nowMs = { 1_700_000_000_000L })
            val config = KugouConfig(
                initialMode = KugouClientMode.LITE,
                gatewayBaseUrl = baseUrl,
                baseUrlRewriter = { baseUrl },
                overridePublicKeyPem = pem
            )
            val service = KugouDiscoverService(
                config = config,
                deviceStore = KugouDeviceStore(store),
                gatewayClient = KugouGatewayClient(
                    config = config,
                    deviceStore = KugouDeviceStore(store),
                    userPreferences = prefs,
                    nowMs = { 1_700_000_000_000L },
                    okHttpClient = OkHttpClient.Builder().connectTimeout(5, TimeUnit.SECONDS).build()
                ),
                userPreferences = prefs,
                nowMs = { 1_700_000_000_000L }
            )
            val bodies = mutableListOf<String>()
            server.dispatcher = object : Dispatcher() {
                override fun dispatch(request: RecordedRequest): MockResponse {
                    synchronized(bodies) { bodies += request.body.readUtf8() }
                    return MockResponse().setBody("""{"status":1,"error_code":0,"data":{"song_list":[]}}""")
                }
            }
            val repo = KugouPlatformDiscoverRepository(service)
            repo.getPersonalFmSongs(MusicPlatform.KUGOU, PersonalFmMode.KUGOU_SMALL).first().getOrThrow()
            val reportRes = repo.reportPersonalFmPlay(
                platform = MusicPlatform.KUGOU,
                mode = PersonalFmMode.KUGOU_SMALL,
                feedback = PersonalFmFeedback(kugouTrack("HASH_A", 999L), playedSeconds = 42L, finished = true),
                remainCount = 5
            ).first()
            assertTrue(reportRes.isSuccess)
            assertTrue(reportRes.getOrThrow().isEmpty())

            repo.markFmSongLiked(MusicPlatform.KUGOU, kugouTrack("HASH_A", 999L), liked = true, playedSeconds = 12L).first().getOrThrow()
            repo.markFmSongLiked(MusicPlatform.KUGOU, kugouTrack("HASH_A", 999L), liked = false, playedSeconds = 15L).first().getOrThrow()
            assertEquals(4, bodies.size)
            val sent = bodies.map { json.parseToJsonElement(it).jsonObject }
            fun field(index: Int, key: String) = sent[index].getValue(key).jsonPrimitive.content
            assertEquals("small", field(0, "mode"))
            assertEquals(
                listOf("play", "small", "5", "1", "hash_a", "999", "42"),
                listOf("action", "mode", "remain_songcnt", "is_overplay", "hash", "songid", "playtime").map { field(1, it) }
            )
            assertEquals("click_red", field(2, "action"))
            assertEquals("cancel_red", field(3, "action"))
        } finally {
            server.shutdown()
        }
    }

    @Test
    fun `PersonalFmController 酷狗上报只报一次、失败退回续歌、不喜欢不上报`() = runTest {
        val store = InMemoryPreferencesStore()
        val settings = SettingsPreferences(store)
        val queue = PlaybackQueue()
        val discover = FakeFmDiscoverRepo().apply {
            reportLoader = { _, _, _ -> Result.failure(IllegalStateException("network")) }
            fmLoader = { Result.success(listOf(kugouTrack("H_NEW"))) }
        }
        val fmScope = CoroutineScope(Dispatchers.Unconfined)
        val fm = PersonalFmController(
            scope = fmScope,
            repository = stubPlaybackRepo(),
            settingsPreferences = settings,
            queue = queue,
            stateStore = PlaybackStateStore(fmScope, PlaybackPreferences(store)),
            discoverRepository = discover
        )
        fm.setPlatform(MusicPlatform.KUGOU)
        fm.prepare()
        val items = listOf(
            QueueItem.fromUnified(kugouTrack("H_1", 1L)),
            QueueItem.fromUnified(kugouTrack("H_2", 2L)),
            QueueItem.fromUnified(kugouTrack("H_3", 3L))
        )
        queue.setPlayContext(PlaybackController.CONTEXT_PERSONAL_FM)
        queue.replaceAll(items, 0)

        fm.prefetchOnPlay(-1L)
        fm.onProgressTick(-1L, remainingMs = 5_000L, positionMs = 120_000L)
        // 切到第 2 首，应上报 H_1（且失败后退回常规续歌）
        queue.setCurrentIndex(1)
        fm.prefetchOnPlay(-1L)
        advanceUntilIdle()
        assertEquals(1, discover.reportCalls.size)
        assertEquals("h_1", discover.reportCalls.single().second.track.id.rawId)
        assertEquals(120L, discover.reportCalls.single().second.playedSeconds)
        assertTrue(discover.reportCalls.single().second.finished)
        assertTrue(discover.fmCalls.isNotEmpty())

        // 同一首 H_1 再切走不重复上报
        queue.setCurrentIndex(0)
        fm.prefetchOnPlay(-1L)
        advanceUntilIdle()
        queue.setCurrentIndex(2)
        fm.prefetchOnPlay(-1L)
        advanceUntilIdle()
        assertEquals(1, discover.reportCalls.count { it.second.track.id.rawId == "h_1" })

        // 不喜欢移除 H_3 后不再上报
        fm.trashCurrent(playedSeconds = 5L, onPlayIndex = {})
        fm.prefetchOnPlay(-1L)
        advanceUntilIdle()
        assertTrue(discover.reportCalls.none { it.second.track.id.rawId == "h_3" })
    }

    @Test
    fun `上报只返回重复歌曲时按余量续歌，其他平台的模式只存偏好`() = runTest {
        val store = InMemoryPreferencesStore()
        val settings = SettingsPreferences(store)
        val queue = PlaybackQueue()
        val discover = FakeFmDiscoverRepo().apply {
            reportLoader = { _, _, _ -> Result.success(listOf(kugouTrack("H_1"))) }
            fmLoader = { Result.success(listOf(kugouTrack("H_NEW"))) }
        }
        val fmScope = CoroutineScope(Dispatchers.Unconfined)
        val fm = PersonalFmController(
            scope = fmScope,
            repository = stubPlaybackRepo(),
            settingsPreferences = settings,
            queue = queue,
            stateStore = PlaybackStateStore(fmScope, PlaybackPreferences(store)),
            discoverRepository = discover
        )
        fm.setPlatform(MusicPlatform.KUGOU)
        fm.prepare()
        queue.setPlayContext(PlaybackController.CONTEXT_PERSONAL_FM)
        queue.replaceAll(listOf("H_1", "H_2").map { QueueItem.fromUnified(kugouTrack(it)) }, 0)

        fm.prefetchOnPlay(-1L)
        advanceUntilIdle()
        queue.setCurrentIndex(1)
        discover.fmCalls.clear()
        fm.prefetchOnPlay(-1L)
        advanceUntilIdle()
        assertEquals(1, discover.reportCalls.size)
        assertEquals(1, queue.items.value.count { it.effectiveTrackId.rawId == "h_new" })

        val before = queue.items.value
        fm.switchMode(PersonalFmMode.FOCUS)
        advanceUntilIdle()
        assertEquals(before, queue.items.value)
        assertEquals(PersonalFmMode.KUGOU_NORMAL, fm.currentMode.value)
        assertEquals(PersonalFmMode.FOCUS, settings.personalFmModeOf(MusicPlatform.NETEASE).first())
    }

    @Test
    fun `恢复上次的酷狗 FM 队列后仍按酷狗和所存模式续歌`() = runTest {
        val store = InMemoryPreferencesStore()
        val settings = SettingsPreferences(store)
        settings.savePersonalFmMode(PersonalFmMode.KUGOU_CLIMAX)
        val queue = PlaybackQueue()
        val discover = FakeFmDiscoverRepo().apply {
            fmLoader = { Result.success(listOf(kugouTrack("H_NEW"))) }
        }
        val fmScope = CoroutineScope(Dispatchers.Unconfined)
        val fm = PersonalFmController(
            scope = fmScope,
            repository = stubPlaybackRepo(),
            settingsPreferences = settings,
            queue = queue,
            stateStore = PlaybackStateStore(fmScope, PlaybackPreferences(store)),
            discoverRepository = discover
        )
        queue.restore(
            listOf(QueueItem.fromUnified(kugouTrack("H_1"))),
            0,
            PlaybackController.CONTEXT_PERSONAL_FM,
            null
        )
        fm.onQueueRestored()
        assertEquals(MusicPlatform.KUGOU, fm.currentPlatform.value)
        assertEquals(PersonalFmMode.KUGOU_CLIMAX, fm.currentMode.value)

        fm.prefetchOnPlay(-1L)
        advanceUntilIdle()
        assertEquals(listOf("h_1", "h_new"), queue.items.value.map { it.effectiveTrackId.rawId })
    }

    @Test
    fun `连续跳歌不取消上一首的上报，切平台立刻用该平台存的模式`() = runTest {
        val store = InMemoryPreferencesStore()
        val settings = SettingsPreferences(store)
        settings.savePersonalFmMode(PersonalFmMode.KUGOU_CLIMAX)
        settings.savePersonalFmMode(PersonalFmMode.EXPLORE)
        val queue = PlaybackQueue()
        val gate = CompletableDeferred<Unit>()
        val finishedReports = mutableListOf<String>()
        val discover = FakeFmDiscoverRepo().apply {
            reportLoader = { _, feedback, _ ->
                gate.await()
                finishedReports += feedback.track.id.rawId
                Result.success(emptyList())
            }
        }
        val fmScope = CoroutineScope(Dispatchers.Unconfined)
        val fm = PersonalFmController(
            scope = fmScope,
            repository = stubPlaybackRepo(),
            settingsPreferences = settings,
            queue = queue,
            stateStore = PlaybackStateStore(fmScope, PlaybackPreferences(store)),
            discoverRepository = discover
        )
        fm.setPlatform(MusicPlatform.KUGOU)
        assertEquals(PersonalFmMode.KUGOU_CLIMAX, fm.currentMode.value)

        fm.prepare()
        queue.setPlayContext(PlaybackController.CONTEXT_PERSONAL_FM)
        queue.replaceAll(listOf("H_1", "H_2", "H_3").map { QueueItem.fromUnified(kugouTrack(it)) }, 0)
        repeat(3) { index ->
            queue.setCurrentIndex(index)
            fm.prefetchOnPlay(-1L)
        }
        gate.complete(Unit)
        advanceUntilIdle()
        assertEquals(listOf("h_1", "h_2"), finishedReports)

        fm.switchPlatform(MusicPlatform.NETEASE)
        assertEquals(PersonalFmMode.EXPLORE, fm.currentMode.value)
    }

    @Test
    fun `高潮时间解析校验有效范围且兼容旧 QueueItem JSON`() {
        val valid = buildJsonObject {
            put("hash", "ABC123")
            put("songname", "测试歌")
            put("climax_start_time", 30_000L)
            put("climax_end_time", 60_000L)
        }
        val parsedValid = KugouDiscoverService.parseDiscoverTrackItem(valid)!!
        assertEquals(30_000L, parsedValid.climaxStartMs)
        assertEquals(60_000L, parsedValid.climaxEndMs)

        val invalid = buildJsonObject {
            put("hash", "ABC456")
            put("songname", "无效高潮")
            put("climax_start_time", 60_000L)
            put("climax_end_time", 30_000L)
        }
        val parsedInvalid = KugouDiscoverService.parseDiscoverTrackItem(invalid)!!
        assertNull(parsedInvalid.climaxStartMs)
        assertNull(parsedInvalid.climaxEndMs)

        val oldJson = """{"songId":0,"title":"旧歌","artist":"歌手","coverUrl":"","kugouMeta":{"hash":"oldhash"}}"""
        val decoded = json.decodeFromString<QueueItem>(oldJson)
        assertNull(decoded.kugouMeta?.climaxStartMs)
        assertNull(decoded.kugouMeta?.climaxEndMs)
    }

    @Test
    fun `设备互联酷狗模式不写入枚举值且兼容旧消息`() {
        val kugouCmd: LanLinkMessage = LanLinkMessage.RemoteCommand(
            action = RemoteCommandAction.SWITCH_FM_MODE,
            personalFmMode = null,
            fmModeKey = PersonalFmMode.KUGOU_SMALL.key
        )
        val encoded = LanLinkJson.encodeToString(kugouCmd)
        assertFalse(encoded.contains("KUGOU_SMALL"))
        assertTrue(encoded.contains("\"fmModeKey\":\"small\""))

        val legacyJson = """{"type":"remote_command","action":"SWITCH_FM_MODE","personalFmMode":"FOCUS"}"""
        val legacy = LanLinkJson.decodeFromString<LanLinkMessage>(legacyJson) as LanLinkMessage.RemoteCommand
        assertEquals(PersonalFmMode.FOCUS, legacy.personalFmMode)
        assertNull(legacy.fmModeKey)
        assertNull(PersonalFmMode.findByKey("unknown_mode_xyz"))
    }

    @Test
    fun `PlatformPersonalFmViewModel 预取复用、换号作废与未登录提示`() = runTest {
        val store = InMemoryPreferencesStore()
        val prefs = UserPreferences(store)
        val settings = SettingsPreferences(store)
        val player = FakePlaybackController()
        val discover = FakeFmDiscoverRepo().apply {
            fmLoader = { Result.success(listOf(kugouTrack("FM_1"), kugouTrack("FM_2"), kugouTrack("FM_3"))) }
        }
        val vm = PlatformPersonalFmViewModel(
            discoverRepository = discover,
            playbackController = player,
            userPreferences = prefs,
            settingsPreferences = settings,
            resourceProvider = testResourceProvider,
            platform = MusicPlatform.KUGOU
        )
        val toasts = mutableListOf<String>()
        val toastJob = launch { vm.toastEvent.collect { toasts += it } }

        // 未登录不预取，点播放仅提示
        vm.loadIfNeeded()
        advanceUntilIdle()
        assertTrue(discover.fmCalls.isEmpty())
        vm.playOrToggle()
        advanceUntilIdle()
        assertTrue(toasts.isNotEmpty())

        // 登录后预取一次，点播放直接复用不再请求
        prefs.upsertPlatformAccount(
            StoredAccount(1L, "酷狗1", platform = MusicPlatform.KUGOU, platformUid = "1", credentials = mapOf("token" to "t1", "userid" to "1")),
            activate = true
        )
        advanceUntilIdle()
        assertEquals(1, discover.fmCalls.size)
        assertEquals(3, vm.uiState.value.songs.size)

        vm.playOrToggle()
        advanceUntilIdle()
        assertEquals(1, discover.fmCalls.size)

        // 切换模式保存偏好并重取预览
        vm.selectMode(PersonalFmMode.KUGOU_SMALL)
        advanceUntilIdle()
        assertEquals(PersonalFmMode.KUGOU_SMALL, settings.personalFmModeOf(MusicPlatform.KUGOU).first())
        assertEquals(2, discover.fmCalls.size)
        assertEquals(PersonalFmMode.KUGOU_SMALL, discover.fmCalls.last())

        // 切换账号作废并重取
        prefs.upsertPlatformAccount(
            StoredAccount(2L, "酷狗2", platform = MusicPlatform.KUGOU, platformUid = "2", credentials = mapOf("token" to "t2", "userid" to "2")),
            activate = true
        )
        advanceUntilIdle()
        assertEquals(3, discover.fmCalls.size)

        toastJob.cancel()
    }

    @Test
    fun `预取途中开始播放 FM，退出后重新补预览`() = runTest {
        val store = InMemoryPreferencesStore()
        val prefs = UserPreferences(store)
        prefs.upsertPlatformAccount(
            StoredAccount(1L, "酷狗1", platform = MusicPlatform.KUGOU, platformUid = "1", credentials = mapOf("token" to "t1", "userid" to "1")),
            activate = true
        )
        val player = FakePlaybackController()
        val firstLoad = CompletableDeferred<Unit>()
        val discover = FakeFmDiscoverRepo().apply {
            fmLoader = {
                firstLoad.await()
                Result.success(listOf(kugouTrack("FM_1")))
            }
        }
        val vm = PlatformPersonalFmViewModel(
            discoverRepository = discover,
            playbackController = player,
            userPreferences = prefs,
            settingsPreferences = SettingsPreferences(store),
            resourceProvider = testResourceProvider,
            platform = MusicPlatform.KUGOU
        )
        advanceUntilIdle()
        vm.loadIfNeeded()
        advanceUntilIdle()

        player.mutableQueueItem.value = QueueItem.fromUnified(kugouTrack("PLAYING"))
        player.mutablePlayContext.value = PlaybackController.CONTEXT_PERSONAL_FM
        advanceUntilIdle()
        firstLoad.complete(Unit)
        advanceUntilIdle()
        assertTrue(vm.uiState.value.isActive)

        player.mutablePlayContext.value = null
        advanceUntilIdle()
        assertEquals(1, vm.uiState.value.songs.size)
    }

    @Test
    fun `切模式期间保留旧预览，新歌到达后替换，失败则清空`() = runTest {
        val store = InMemoryPreferencesStore()
        val prefs = UserPreferences(store)
        prefs.upsertPlatformAccount(
            StoredAccount(1L, "酷狗1", platform = MusicPlatform.KUGOU, platformUid = "1", credentials = mapOf("token" to "t1", "userid" to "1")),
            activate = true
        )
        val smallLoad = CompletableDeferred<Unit>()
        val discover = FakeFmDiscoverRepo().apply {
            fmLoader = { mode ->
                when (mode) {
                    PersonalFmMode.KUGOU_SMALL -> {
                        smallLoad.await()
                        Result.success(listOf(kugouTrack("SMALL")))
                    }
                    PersonalFmMode.KUGOU_CLIMAX -> Result.failure(IllegalStateException("失败"))
                    else -> Result.success(listOf(kugouTrack("NORMAL")))
                }
            }
        }
        val player = FakePlaybackController()
        val vm = PlatformPersonalFmViewModel(
            discoverRepository = discover,
            playbackController = player,
            userPreferences = prefs,
            settingsPreferences = SettingsPreferences(store),
            resourceProvider = testResourceProvider,
            platform = MusicPlatform.KUGOU
        )
        fun songNames() = vm.uiState.value.songs.map { it.title }

        advanceUntilIdle()
        vm.loadIfNeeded()
        advanceUntilIdle()
        assertEquals(listOf("歌_NORMAL"), songNames())
        assertFalse(vm.uiState.value.isSwitchingMode)

        vm.selectMode(PersonalFmMode.KUGOU_SMALL)
        advanceUntilIdle()
        assertEquals(PersonalFmMode.KUGOU_SMALL, vm.uiState.value.selectedMode)
        assertEquals(listOf("歌_NORMAL"), songNames())
        assertTrue(vm.uiState.value.isSwitchingMode)

        smallLoad.complete(Unit)
        advanceUntilIdle()
        assertEquals(listOf("歌_SMALL"), songNames())
        assertFalse(vm.uiState.value.isSwitchingMode)

        vm.selectMode(PersonalFmMode.KUGOU_CLIMAX)
        advanceUntilIdle()
        assertTrue(songNames().isEmpty())
        assertFalse(vm.uiState.value.isSwitchingMode)
    }

    @Test
    fun `起播途中切模式按新模式取歌`() = runTest {
        val store = InMemoryPreferencesStore()
        val prefs = UserPreferences(store)
        prefs.upsertPlatformAccount(
            StoredAccount(1L, "酷狗1", platform = MusicPlatform.KUGOU, platformUid = "1", credentials = mapOf("token" to "t1", "userid" to "1")),
            activate = true
        )
        val normalLoad = CompletableDeferred<Unit>()
        val discover = FakeFmDiscoverRepo().apply {
            fmLoader = { mode ->
                if (mode == PersonalFmMode.KUGOU_NORMAL) normalLoad.await()
                Result.success(listOf(kugouTrack(mode.name)))
            }
        }
        val started = mutableListOf<String>()
        val player = object : PlaybackController by FakePlaybackController() {
            override fun startPersonalFm(items: List<QueueItem>, platform: MusicPlatform) {
                started += items.map { it.title }
            }
        }
        val vm = PlatformPersonalFmViewModel(
            discoverRepository = discover,
            playbackController = player,
            userPreferences = prefs,
            settingsPreferences = SettingsPreferences(store),
            resourceProvider = testResourceProvider,
            platform = MusicPlatform.KUGOU
        )
        advanceUntilIdle()
        vm.playOrToggle()
        advanceUntilIdle()
        assertTrue(vm.uiState.value.isStarting)

        vm.selectMode(PersonalFmMode.KUGOU_SMALL)
        advanceUntilIdle()
        normalLoad.complete(Unit)
        advanceUntilIdle()
        assertEquals(listOf("歌_KUGOU_SMALL"), started)
        assertFalse(vm.uiState.value.isStarting)
    }
}
