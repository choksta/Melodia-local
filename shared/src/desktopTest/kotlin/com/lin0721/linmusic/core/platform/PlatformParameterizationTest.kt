package com.lin0721.linmusic.core.platform

import com.lin0721.linmusic.core.auth.AccountSwitcher
import com.lin0721.linmusic.core.auth.FakeAuthRepository
import com.lin0721.linmusic.core.auth.PlatformAuthProvider
import com.lin0721.linmusic.core.auth.PlatformAuthResult
import com.lin0721.linmusic.core.auth.PlatformLoginViewModel
import com.lin0721.linmusic.core.auth.PlatformQrKey
import com.lin0721.linmusic.core.auth.PlatformQrPollResult
import com.lin0721.linmusic.core.auth.PlatformQrState
import com.lin0721.linmusic.core.auth.PlatformSessionRegistry
import com.lin0721.linmusic.core.auth.PlatformUserDetail
import com.lin0721.linmusic.core.auth.QrLoginMethod
import com.lin0721.linmusic.core.auth.StoredAccount
import com.lin0721.linmusic.core.auth.UserPreferences
import com.lin0721.linmusic.core.source.MusicPlatform
import com.lin0721.linmusic.feature.home.ui.HomeFeedData
import com.lin0721.linmusic.feature.home.ui.PlatformHomeState
import com.lin0721.linmusic.feature.podcast.ui.InMemoryPreferencesStore
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.take
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class PlatformParameterizationTest {

    private val testDispatcher = StandardTestDispatcher()

    @Before
    fun setUp() {
        Dispatchers.setMain(testDispatcher)
    }

    @After
    fun tearDown() {
        Dispatchers.resetMain()
    }

    @Test
    fun platformEnablementObserveDeduplicatesAndKeepsNeteaseEnabled() = runTest(testDispatcher) {
        val kugouEvents = MutableSharedFlow<Boolean>(replay = 0)
        val enablement = PlatformEnablement(
            checker = { true },
            observer = { platform ->
                if (platform == MusicPlatform.KUGOU) kugouEvents else kotlinx.coroutines.flow.flowOf(true)
            }
        )

        assertTrue(enablement.observe(MusicPlatform.NETEASE).first())
        assertTrue(enablement.isEnabled(MusicPlatform.NETEASE))

        val collected = mutableListOf<Boolean>()
        val job = launch {
            enablement.observe(MusicPlatform.KUGOU).take(3).toList(collected)
        }
        runCurrent()
        kugouEvents.emit(true)
        kugouEvents.emit(true)
        kugouEvents.emit(false)
        kugouEvents.emit(false)
        kugouEvents.emit(true)
        runCurrent()
        job.join()

        assertEquals(listOf(true, false, true), collected)
    }

    @Test
    fun platformEnablementPrimaryConstructorWorksAsFallbackObserver() = runTest(testDispatcher) {
        val enablement = PlatformEnablement { it == MusicPlatform.KUGOU }
        assertTrue(enablement.isEnabled(MusicPlatform.NETEASE))
        assertTrue(enablement.observe(MusicPlatform.KUGOU).first())
        assertFalse(enablement.observe(MusicPlatform.QQ).first())
    }

    @Test
    fun browsablePlatformsContainNeteaseKugouAndQqInOrder() {
        assertEquals(listOf(MusicPlatform.NETEASE, MusicPlatform.KUGOU, MusicPlatform.QQ), BrowsablePlatforms)
        assertTrue(MusicPlatform.QQ in BrowsablePlatforms)
    }

    @Test
    fun platformCapabilitiesFollowNewWorksMatchesPlatforms() {
        assertTrue(PlatformCapabilities.of(MusicPlatform.KUGOU).supportsFollowNewWorks)
        assertFalse(PlatformCapabilities.of(MusicPlatform.QQ).supportsFollowNewWorks)
        assertFalse(PlatformCapabilities.of(MusicPlatform.NETEASE).supportsFollowNewWorks)
    }

    @Test
    fun platformSpecialIdsKeepBackwardCompatibleFormats() {
        assertEquals("kugou_daily", PlatformSpecialIds.dailyRecommendId(MusicPlatform.KUGOU))
        assertEquals("qq_daily", PlatformSpecialIds.dailyRecommendId(MusicPlatform.QQ))
        assertEquals(MusicPlatform.KUGOU, PlatformSpecialIds.dailyRecommendPlatformOf("kugou_daily"))
        assertEquals(MusicPlatform.QQ, PlatformSpecialIds.dailyRecommendPlatformOf("qq_daily"))

        assertEquals("kugou_rank:", PlatformSpecialIds.rankEntityPrefix(MusicPlatform.KUGOU))
        assertEquals("qq_rank:", PlatformSpecialIds.rankEntityPrefix(MusicPlatform.QQ))
        assertEquals("kugou_rank:8888:0:TOP500", PlatformSpecialIds.rankEntityId(MusicPlatform.KUGOU, "8888:0:TOP500"))
        assertEquals("qq_rank:26:0:热歌榜", PlatformSpecialIds.rankEntityId(MusicPlatform.QQ, "26:0:热歌榜"))

        assertEquals(
            MusicPlatform.KUGOU to "8888:0:TOP500",
            PlatformSpecialIds.parseRankEntityId("kugou_rank:8888:0:TOP500")
        )
        assertEquals(
            MusicPlatform.QQ to "26:0:热歌榜",
            PlatformSpecialIds.parseRankEntityId("qq_rank:26:0:热歌榜")
        )
        assertNull(PlatformSpecialIds.parseRankEntityId("kugou_rank:"))
        assertNull(PlatformSpecialIds.parseRankEntityId("qq_rank:"))
        assertNull(PlatformSpecialIds.parseRankEntityId("other:123"))

        assertEquals("kugou_recent", PlatformSpecialIds.recentPlaylistId(MusicPlatform.KUGOU))
        assertNull(PlatformSpecialIds.recentPlaylistId(MusicPlatform.QQ))
        assertEquals(MusicPlatform.KUGOU, PlatformSpecialIds.recentPlaylistPlatformOf("kugou_recent"))
        assertNull(PlatformSpecialIds.recentPlaylistPlatformOf("qq_recent"))

        assertEquals("QQ 音乐排行榜", PlatformMessages.toplistsShelfTitle(MusicPlatform.QQ))
        assertEquals("酷狗排行榜", PlatformMessages.toplistsShelfTitle(MusicPlatform.KUGOU))
        assertEquals("QQ 音乐发现", PlatformMessages.discoverSourceName(MusicPlatform.QQ))
        assertEquals("酷狗发现", PlatformMessages.discoverSourceName(MusicPlatform.KUGOU))
        assertEquals("QQ 音乐每日精选推荐", PlatformMessages.dailyDescription(MusicPlatform.QQ))
        assertEquals("酷狗每日精选推荐", PlatformMessages.dailyDescription(MusicPlatform.KUGOU))
        assertEquals("QQ 音乐排行榜", PlatformMessages.rankDefaultName(MusicPlatform.QQ))
        assertEquals("酷狗排行榜", PlatformMessages.rankDefaultName(MusicPlatform.KUGOU))
    }

    @Test
    fun rankEntityIdHelpersSupportBothKugouAndQq() {
        val kugouRank = com.lin0721.linmusic.core.platform.repository.UnifiedRank(
            platform = MusicPlatform.KUGOU,
            id = "8888",
            rawRankId = 8888L,
            rankCid = 10L,
            name = "TOP500",
            coverUrl = ""
        )
        val qqRank = com.lin0721.linmusic.core.platform.repository.UnifiedRank(
            platform = MusicPlatform.QQ,
            id = "26",
            rawRankId = 26L,
            rankCid = 0L,
            name = "热歌榜",
            coverUrl = ""
        )
        val kugouEntityId = com.lin0721.linmusic.feature.playlist.ui.platformRankEntityId(kugouRank)
        val qqEntityId = com.lin0721.linmusic.feature.playlist.ui.platformRankEntityId(qqRank)
        assertTrue(kugouEntityId.startsWith("kugou_rank:"))
        assertTrue(qqEntityId.startsWith("qq_rank:"))
        assertEquals("TOP500", com.lin0721.linmusic.feature.playlist.ui.parsePlatformRankEntityId(kugouEntityId)?.name)
        assertEquals("热歌榜", com.lin0721.linmusic.feature.playlist.ui.parsePlatformRankEntityId(qqEntityId)?.name)
        assertEquals(
            "QQ 音乐排行榜",
            com.lin0721.linmusic.feature.playlist.ui.parsePlatformRankEntityId("qq_rank:26:0:")?.name
        )
        assertEquals(
            "酷狗排行榜",
            com.lin0721.linmusic.feature.playlist.ui.parsePlatformRankEntityId("kugou_rank:8888:0:")?.name
        )
    }

    @Test
    fun usesPlatformRepositoryIncludesKugouAndQqAndExcludesNetease() {
        assertTrue(MusicPlatform.KUGOU.usesPlatformRepository)
        assertTrue(MusicPlatform.QQ.usesPlatformRepository)
        assertFalse(MusicPlatform.NETEASE.usesPlatformRepository)
        assertFalse(MusicPlatform.LOCAL.usesPlatformRepository)
    }

    @Test
    fun resolveCurrentPlatformAvatarUrlHandlesQqEnablement() {
        assertNull(
            com.lin0721.linmusic.core.auth.resolveCurrentPlatformAvatarUrl(
                currentPlatform = MusicPlatform.QQ,
                neteaseAvatarUrl = "https://ne/a.jpg",
                kugouAvatarUrl = "https://kg/a.jpg",
                isKugouEnabled = true,
                qqAvatarUrl = "https://qq/a.jpg",
                isQqEnabled = false
            )
        )
        assertEquals(
            "https://qq/a.jpg",
            com.lin0721.linmusic.core.auth.resolveCurrentPlatformAvatarUrl(
                currentPlatform = MusicPlatform.QQ,
                neteaseAvatarUrl = "https://ne/a.jpg",
                kugouAvatarUrl = "https://kg/a.jpg",
                isKugouEnabled = true,
                qqAvatarUrl = "https://qq/a.jpg",
                isQqEnabled = true
            )
        )
    }

    @Test
    fun resolveAndObserveEffectivePlatformFallBackToNetease() = runTest(testDispatcher) {
        var kugouEnabled = true
        var qqEnabled = false
        val kugouFlow = kotlinx.coroutines.flow.MutableStateFlow(true)
        val qqFlow = kotlinx.coroutines.flow.MutableStateFlow(false)
        val enablement = PlatformEnablement(
            checker = { platform ->
                when (platform) {
                    MusicPlatform.KUGOU -> kugouEnabled
                    MusicPlatform.QQ -> qqEnabled
                    else -> true
                }
            },
            observer = { platform ->
                when (platform) {
                    MusicPlatform.KUGOU -> kugouFlow
                    MusicPlatform.QQ -> qqFlow
                    else -> kotlinx.coroutines.flow.flowOf(true)
                }
            }
        )

        assertEquals(MusicPlatform.NETEASE, enablement.resolveEffectivePlatform(MusicPlatform.NETEASE))
        assertEquals(MusicPlatform.LOCAL, enablement.resolveEffectivePlatform(MusicPlatform.LOCAL))
        assertEquals(MusicPlatform.KUGOU, enablement.resolveEffectivePlatform(MusicPlatform.KUGOU))
        // QQ 关闭时回退网易云，开启后保留 QQ
        assertEquals(MusicPlatform.NETEASE, enablement.resolveEffectivePlatform(MusicPlatform.QQ))
        qqEnabled = true
        assertEquals(MusicPlatform.QQ, enablement.resolveEffectivePlatform(MusicPlatform.QQ))

        kugouEnabled = false
        assertEquals(MusicPlatform.NETEASE, enablement.resolveEffectivePlatform(MusicPlatform.KUGOU))

        val selected = kotlinx.coroutines.flow.MutableStateFlow(MusicPlatform.KUGOU)
        val emitted = mutableListOf<MusicPlatform>()
        val job = launch {
            enablement.observeEffectivePlatform(selected).take(4).toList(emitted)
        }
        runCurrent()
        kugouFlow.value = false
        runCurrent()
        kugouFlow.value = true
        runCurrent()
        selected.value = MusicPlatform.QQ
        runCurrent()
        job.join()

        assertEquals(
            listOf(
                MusicPlatform.KUGOU,
                MusicPlatform.NETEASE,
                MusicPlatform.KUGOU,
                MusicPlatform.NETEASE
            ),
            emitted
        )
    }

    @Test
    fun homeFeedDataKeepsPlatformStatesIsolated() {
        val kugouTrack = UnifiedTrack(
            id = TrackId.kugou("abc"),
            name = "酷狗曲目"
        )
        val qqTrack = UnifiedTrack(
            id = TrackId.qq("xyz"),
            name = "QQ曲目"
        )
        val kugouState = PlatformHomeState(
            platform = MusicPlatform.KUGOU,
            accountKey = "kugou:1",
            discoverTracks = listOf(kugouTrack)
        )
        val qqState = PlatformHomeState(
            platform = MusicPlatform.QQ,
            accountKey = "qq:2",
            discoverTracks = listOf(qqTrack)
        )
        val data = HomeFeedData(
            browsePlatform = MusicPlatform.KUGOU,
            platformStates = mapOf(
                MusicPlatform.KUGOU to kugouState,
                MusicPlatform.QQ to qqState
            )
        )

        assertEquals(listOf("酷狗曲目"), data.platformState()?.discoverTracks?.map { it.name })
        assertEquals(listOf("酷狗曲目"), data.platformState(MusicPlatform.KUGOU)?.discoverTracks?.map { it.name })
        assertEquals(listOf("QQ曲目"), data.platformState(MusicPlatform.QQ)?.discoverTracks?.map { it.name })
        assertNull(data.platformState(MusicPlatform.NETEASE))
    }

    @Test
    fun platformLoginViewModelStoresQqAccountUnderQqAndForwardsQrMethod() = runTest(testDispatcher) {
        val prefs = UserPreferences(InMemoryPreferencesStore())
        val repo = FakeAuthRepository(prefs)
        val qqProvider = FakeQqAuthProvider()
        val switcher = AccountSwitcher(
            userPreferences = prefs,
            authRepository = repo,
            platformSessionRegistry = PlatformSessionRegistry(listOf(qqProvider))
        )
        val vm = PlatformLoginViewModel(
            authProvider = qqProvider,
            userPreferences = prefs,
            accountSwitcher = switcher,
            platform = MusicPlatform.QQ,
            pollIntervalMs = 500L,
            qrDispatcher = testDispatcher
        )

        vm.startQrLogin(method = QrLoginMethod.WECHAT)
        runCurrent()
        assertEquals(QrLoginMethod.WECHAT, qqProvider.lastMethod)
        assertTrue(vm.qrState.value is PlatformQrState.WaitingScan)

        advanceTimeBy(500L)
        runCurrent()

        assertTrue(vm.qrState.value is PlatformQrState.Success)
        val savedQq = prefs.activeAccountOf(MusicPlatform.QQ).first()
        val savedKugou = prefs.activeAccountOf(MusicPlatform.KUGOU).first()
        assertEquals(AccountId.qq("20250101"), savedQq?.accountId)
        assertEquals(MusicPlatform.QQ, savedQq?.platform)
        assertNull(savedKugou)
        vm.reset()
    }

    private class FakeQqAuthProvider : PlatformAuthProvider {
        override val platform: MusicPlatform = MusicPlatform.QQ
        var lastMethod: QrLoginMethod? = null

        override suspend fun createQrLogin(method: QrLoginMethod): Result<PlatformQrKey> {
            lastMethod = method
            return Result.success(
                PlatformQrKey(
                    platform = MusicPlatform.QQ,
                    key = "qq_qr_key",
                    qrUrl = "https://example.com/qq-qr"
                )
            )
        }

        override suspend fun pollQrLogin(key: String): Result<PlatformQrPollResult> =
            Result.success(
                PlatformQrPollResult.Authorized(
                    PlatformAuthResult(
                        StoredAccount(
                            uid = 20250101L,
                            nickname = "QQ测试用户",
                            platform = MusicPlatform.QQ,
                            platformUid = "20250101",
                            credentials = mapOf("qqmusic_key" to "test_key")
                        )
                    )
                )
            )

        override suspend fun refreshSession(account: StoredAccount): Result<PlatformAuthResult> =
            Result.failure(UnsupportedOperationException())

        override suspend fun fetchUserDetail(account: StoredAccount): Result<PlatformUserDetail> =
            Result.failure(UnsupportedOperationException())
    }
}
