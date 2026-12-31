package com.lin0721.linmusic.feature.profile.ui

import com.lin0721.linmusic.core.auth.PlatformAuthProvider
import com.lin0721.linmusic.core.auth.PlatformAuthResult
import com.lin0721.linmusic.core.auth.PlatformQrKey
import com.lin0721.linmusic.core.auth.PlatformQrPollResult
import com.lin0721.linmusic.core.auth.PlatformUserDetail
import com.lin0721.linmusic.core.auth.QrLoginMethod
import com.lin0721.linmusic.core.auth.StoredAccount
import com.lin0721.linmusic.core.auth.UserPreferences
import com.lin0721.linmusic.core.kugou.KugouConfig
import com.lin0721.linmusic.core.kugou.KugouDeviceStore
import com.lin0721.linmusic.core.kugou.KugouGatewayClient
import com.lin0721.linmusic.core.kugou.KugouPlaybackService
import com.lin0721.linmusic.core.platform.AccountId
import com.lin0721.linmusic.core.platform.AlbumId
import com.lin0721.linmusic.core.platform.ArtistId
import com.lin0721.linmusic.core.platform.PlaylistId
import com.lin0721.linmusic.core.platform.TrackId
import com.lin0721.linmusic.core.platform.UnifiedArtist
import com.lin0721.linmusic.core.platform.UnifiedTrack
import com.lin0721.linmusic.core.platform.repository.PlatformLibraryRepository
import com.lin0721.linmusic.core.platform.repository.UnifiedCollectedAlbum
import com.lin0721.linmusic.core.platform.repository.UnifiedUserPlaylist
import com.lin0721.linmusic.core.platform.repository.UnifiedUserRecordTrack
import com.lin0721.linmusic.core.platform.repository.UnifiedUserSubcount
import com.lin0721.linmusic.core.player.PlaybackController
import com.lin0721.linmusic.core.source.MusicPlatform
import java.lang.reflect.Proxy
import com.lin0721.linmusic.feature.podcast.ui.InMemoryPreferencesStore
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class PlatformProfileViewModelTest {

    private val testDispatcher = StandardTestDispatcher()
    private val json = Json { ignoreUnknownKeys = true }

    @Before
    fun setUp() {
        Dispatchers.setMain(testDispatcher)
    }

    @After
    fun tearDown() {
        Dispatchers.resetMain()
    }

    private fun kugouAccount(uid: String, nickname: String = "酷狗用户$uid"): StoredAccount = StoredAccount(
        uid = uid.toLongOrNull() ?: 0L,
        nickname = nickname,
        avatarUrl = "https://imge.kugou.com/$uid.jpg",
        platform = MusicPlatform.KUGOU,
        platformUid = uid,
        vipLabel = "酷狗 VIP"
    )

    private fun qqAccount(uid: String, nickname: String = "QQ用户$uid"): StoredAccount = StoredAccount(
        uid = uid.toLongOrNull() ?: 0L,
        nickname = nickname,
        avatarUrl = "https://y.gtimg.cn/$uid.jpg",
        platform = MusicPlatform.QQ,
        platformUid = uid,
        vipLabel = "绿钻"
    )

    private fun samplePlaylist(id: String, name: String, collected: Boolean = false): UnifiedUserPlaylist =
        UnifiedUserPlaylist(
            id = PlaylistId.kugou(id),
            name = name,
            coverUrl = "https://imge.kugou.com/pl_$id.jpg",
            trackCount = 12,
            isCollected = collected
        )

    private fun sampleRecord(hash: String, name: String, count: Int): UnifiedUserRecordTrack =
        UnifiedUserRecordTrack(
            track = UnifiedTrack(id = TrackId.kugou(hash), name = name, artistNames = "歌手"),
            playCount = count
        )

    private fun dummyPlaybackController(): PlaybackController =
        Proxy.newProxyInstance(
            PlaybackController::class.java.classLoader,
            arrayOf(PlaybackController::class.java)
        ) { _, _, _ -> null } as PlaybackController

    @Test
    fun kugouTabsLazyLoadAndListenRankTwoPeriodCache() = runTest {
        val prefs = UserPreferences(InMemoryPreferencesStore())
        val account = kugouAccount("1001", "旧昵称")
        prefs.upsertPlatformAccount(account, activate = true)

        var playlistCalls = 0
        var artistCalls = 0
        val recordCalls = mutableListOf<Boolean>()
        val authProvider = FakeProfileAuthProvider(MusicPlatform.KUGOU) {
            Result.success(
                PlatformUserDetail(
                    accountId = account.accountId,
                    nickname = "新昵称",
                    avatarUrl = "https://imge.kugou.com/new.jpg",
                    vipLabel = "酷狗 VIP",
                    isVip = true,
                    extra = mapOf("signature" to "你好酷狗")
                )
            )
        }
        val libraryRepo = FakeProfileLibraryRepository(
            onGetUserPlaylists = {
                playlistCalls++
                flowOf(Result.success(listOf(samplePlaylist("p1", "自建"), samplePlaylist("p2", "收藏", collected = true))))
            },
            onGetArtists = {
                artistCalls++
                flowOf(Result.success(listOf(UnifiedArtist(id = ArtistId.kugou("a1"), name = "周杰伦"))))
            },
            onGetListenRank = { weekly ->
                recordCalls += weekly
                val list = if (weekly) listOf(sampleRecord("h1", "周榜歌", 8)) else listOf(sampleRecord("h2", "总榜歌", 99))
                flowOf(Result.success(list))
            },
            onGetSubcount = {
                flowOf(Result.success(UnifiedUserSubcount(artistCount = 1, createdPlaylistCount = 1, subPlaylistCount = 1)))
            }
        )

        val vm = PlatformProfileViewModel(prefs, authProvider, libraryRepo, dummyPlaybackController())
        advanceUntilIdle()

        val initial = vm.uiState.value as PlatformProfileUiState.Success
        assertEquals(listOf(PlatformProfileTab.RECORD, PlatformProfileTab.PLAYLIST, PlatformProfileTab.ARTIST), initial.tabs)
        assertEquals(PlatformProfileTab.RECORD, initial.selectedTab)
        assertEquals("新昵称", initial.userInfo.nickname)
        assertEquals("你好酷狗", initial.userInfo.signature)
        assertEquals(0, playlistCalls)
        assertEquals(0, artistCalls)
        assertEquals(listOf(true), recordCalls)
        assertEquals("周榜歌", initial.recordWeeklyTab.items?.single()?.track?.name)

        // 切全部时间再切回最近一周，各自缓存不重复请求
        vm.selectRecordPeriod(false)
        advanceUntilIdle()
        assertEquals(listOf(true, false), recordCalls)
        assertEquals("总榜歌", (vm.uiState.value as PlatformProfileUiState.Success).activeRecordTab.items?.single()?.track?.name)

        vm.selectRecordPeriod(true)
        advanceUntilIdle()
        assertEquals(listOf(true, false), recordCalls)
        assertEquals("周榜歌", (vm.uiState.value as PlatformProfileUiState.Success).activeRecordTab.items?.single()?.track?.name)

        // 切到歌单页签才加载歌单，且区分自建/收藏
        vm.selectTab(PlatformProfileTab.PLAYLIST)
        advanceUntilIdle()
        val withPlaylists = vm.uiState.value as PlatformProfileUiState.Success
        assertEquals(1, playlistCalls)
        assertEquals(listOf("自建"), withPlaylists.createdPlaylists.map { it.name })
        assertEquals(listOf("收藏"), withPlaylists.collectedPlaylists.map { it.name })
        assertNotNull(withPlaylists.subcount)
    }

    @Test
    fun qqTabsAndSingleTabFailureRetryDoesNotAffectOthers() = runTest {
        val prefs = UserPreferences(InMemoryPreferencesStore())
        val account = qqAccount("2001")
        prefs.upsertPlatformAccount(account, activate = true)

        var shouldFailAlbum = true
        val authProvider = FakeProfileAuthProvider(MusicPlatform.QQ) {
            Result.success(PlatformUserDetail(accountId = account.accountId, nickname = "QQ用户2001"))
        }
        val libraryRepo = FakeProfileLibraryRepository(
            onGetUserPlaylists = { flowOf(Result.success(listOf(samplePlaylist("qp1", "QQ歌单")))) },
            onGetAlbums = {
                if (shouldFailAlbum) {
                    flowOf(Result.failure(IllegalStateException("专辑加载失败")))
                } else {
                    flowOf(Result.success(listOf(UnifiedCollectedAlbum(id = AlbumId(MusicPlatform.QQ, "alb1"), name = "范特西"))))
                }
            }
        )

        val vm = PlatformProfileViewModel(prefs, authProvider, libraryRepo, dummyPlaybackController())
        advanceUntilIdle()

        val initial = vm.uiState.value as PlatformProfileUiState.Success
        assertEquals(listOf(PlatformProfileTab.PLAYLIST, PlatformProfileTab.ALBUM, PlatformProfileTab.ARTIST), initial.tabs)
        assertEquals(1, initial.playlistTab.items?.size)

        vm.selectTab(PlatformProfileTab.ALBUM)
        advanceUntilIdle()
        val failed = vm.uiState.value as PlatformProfileUiState.Success
        assertEquals("专辑加载失败", failed.albumTab.error)
        assertEquals(1, failed.playlistTab.items?.size)

        shouldFailAlbum = false
        vm.retryTab(PlatformProfileTab.ALBUM)
        advanceUntilIdle()
        val recovered = vm.uiState.value as PlatformProfileUiState.Success
        assertEquals("范特西", recovered.albumTab.items?.single()?.name)
        assertEquals(null, recovered.albumTab.error)
    }

    @Test
    fun switchingAccountDiscardsStaleResponses() = runTest {
        val prefs = UserPreferences(InMemoryPreferencesStore())
        val accountA = kugouAccount("3001", "账号A")
        val accountB = kugouAccount("3002", "账号B")
        prefs.upsertPlatformAccount(accountA, activate = true)
        prefs.upsertPlatformAccount(accountB, activate = false)

        val gate = CompletableDeferred<Unit>()
        val authProvider = FakeProfileAuthProvider(MusicPlatform.KUGOU) { account ->
            if (account.effectivePlatformUid == "3001") gate.await()
            Result.success(PlatformUserDetail(accountId = account.accountId, nickname = account.nickname))
        }
        val libraryRepo = FakeProfileLibraryRepository(
            onGetListenRank = {
                flow {
                    if (!gate.isCompleted) {
                        gate.await()
                        emit(Result.success(listOf(sampleRecord("old", "旧歌", 1))))
                    } else {
                        emit(Result.success(listOf(sampleRecord("new", "新歌", 5))))
                    }
                }
            }
        )

        val vm = PlatformProfileViewModel(prefs, authProvider, libraryRepo, dummyPlaybackController())
        runCurrent()
        assertTrue(vm.uiState.value is PlatformProfileUiState.Success)

        prefs.switchPlatformAccount(accountB.accountId)
        gate.complete(Unit)
        advanceUntilIdle()

        val state = vm.uiState.value as PlatformProfileUiState.Success
        assertEquals(accountB.accountId, state.userInfo.accountId)
        assertEquals("账号B", state.userInfo.nickname)
        assertFalse(state.recordWeeklyTab.isLoading)
    }

    @Test
    fun noAccountEmitsNoAccountState() = runTest {
        val prefs = UserPreferences(InMemoryPreferencesStore())
        val vm = PlatformProfileViewModel(
            prefs,
            FakeProfileAuthProvider(MusicPlatform.KUGOU) { Result.failure(AssertionError("unused")) },
            FakeProfileLibraryRepository(),
            dummyPlaybackController()
        )
        advanceUntilIdle()
        assertTrue(vm.uiState.value is PlatformProfileUiState.NoAccount)
    }

    @Test
    fun kugouListenRankParserHandlesFallbackFieldsAndMissingArray() {
        val store = InMemoryPreferencesStore()
        val config = KugouConfig()
        val deviceStore = KugouDeviceStore(store)
        val prefs = UserPreferences(store)
        val service = KugouPlaybackService(
            config = config,
            deviceStore = deviceStore,
            gatewayClient = KugouGatewayClient(config, deviceStore, prefs),
            userPreferences = prefs
        )
        val okData = json.parseToJsonElement(
            """
            {
              "lists": [
                {"hash": "ABC", "songname": "歌1", "author_name": "歌手1", "listen_count": 12, "duration": 200},
                {"hash": "DEF", "name": "歌2", "singername": "歌手2", "count": 5, "timelength": 180000},
                {"hash": "GHI", "name": "周深 - 大鱼 - Live", "listen_count": 3}
              ]
            }
            """.trimIndent()
        ).jsonObject
        val okRes = service.parseListenRank(okData).getOrThrow()
        assertEquals(3, okRes.size)
        assertEquals("大鱼 - Live" to "周深", okRes[2].songName to okRes[2].singerName)
        assertEquals(12, okRes[0].playCount)
        assertEquals(200_000L, okRes[0].durationMs)
        assertEquals(5, okRes[1].playCount)
        assertEquals(180_000L, okRes[1].durationMs)

        val badData = json.parseToJsonElement("""{"foo": "bar"}""").jsonObject
        assertTrue(service.parseListenRank(badData).isFailure)
    }

    private class FakeProfileAuthProvider(
        override val platform: MusicPlatform,
        private val onFetchDetail: suspend (StoredAccount) -> Result<PlatformUserDetail>
    ) : PlatformAuthProvider {
        override suspend fun createQrLogin(method: QrLoginMethod): Result<PlatformQrKey> = error("unused")
        override suspend fun pollQrLogin(key: String): Result<PlatformQrPollResult> = error("unused")
        override suspend fun sendPhoneCaptcha(mobile: String): Result<Unit> = error("unused")
        override suspend fun loginByPhone(mobile: String, code: String, userid: String?): Result<PlatformAuthResult> = error("unused")
        override suspend fun refreshSession(account: StoredAccount): Result<PlatformAuthResult> = error("unused")
        override suspend fun fetchUserDetail(account: StoredAccount): Result<PlatformUserDetail> = onFetchDetail(account)
    }

    private class FakeProfileLibraryRepository(
        private val onGetUserPlaylists: (AccountId) -> Flow<Result<List<UnifiedUserPlaylist>>> = { flowOf(Result.success(emptyList())) },
        private val onGetAlbums: () -> Flow<Result<List<UnifiedCollectedAlbum>>> = { flowOf(Result.success(emptyList())) },
        private val onGetArtists: () -> Flow<Result<List<UnifiedArtist>>> = { flowOf(Result.success(emptyList())) },
        private val onGetListenRank: (Boolean) -> Flow<Result<List<UnifiedUserRecordTrack>>> = { flowOf(Result.success(emptyList())) },
        private val onGetSubcount: () -> Flow<Result<UnifiedUserSubcount>> = { flowOf(Result.success(UnifiedUserSubcount())) }
    ) : PlatformLibraryRepository {
        override fun getUserPlaylists(accountId: AccountId, limit: Int) = onGetUserPlaylists(accountId)
        override fun getFavoriteArtists(platform: MusicPlatform) = onGetArtists()
        override fun getCollectedAlbums(platform: MusicPlatform, limit: Int) = onGetAlbums()
        override fun getUserRecord(accountId: AccountId, type: Int) = flowOf(Result.success(emptyList<UnifiedUserRecordTrack>()))
        override fun getListenRank(platform: MusicPlatform, weekly: Boolean) = onGetListenRank(weekly)
        override fun getUserSubcount(platform: MusicPlatform) = onGetSubcount()
        override fun updatePlaylistOrder(platform: MusicPlatform, playlistIds: List<PlaylistId>) = flowOf(Result.success(Unit))
        override fun setPlaylistTop(playlistId: PlaylistId, top: Boolean) = flowOf(Result.success(Unit))
    }
}
