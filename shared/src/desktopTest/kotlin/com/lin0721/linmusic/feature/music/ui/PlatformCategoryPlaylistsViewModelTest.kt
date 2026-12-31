package com.lin0721.linmusic.feature.music.ui

import com.lin0721.linmusic.core.auth.StoredAccount
import com.lin0721.linmusic.core.auth.UserPreferences
import com.lin0721.linmusic.core.platform.PlaylistId
import com.lin0721.linmusic.core.platform.UnifiedPlaylist
import com.lin0721.linmusic.core.platform.UnifiedTrack
import com.lin0721.linmusic.core.player.PersonalFmMode
import com.lin0721.linmusic.core.platform.repository.PlatformDiscoverRepository
import com.lin0721.linmusic.core.platform.repository.PlaylistCategorySort
import com.lin0721.linmusic.core.platform.repository.UnifiedCategoryPlaylistsPage
import com.lin0721.linmusic.core.platform.repository.UnifiedDailySong
import com.lin0721.linmusic.core.platform.repository.UnifiedDiscoverFeed
import com.lin0721.linmusic.core.platform.repository.UnifiedDiscoverPlaylistPage
import com.lin0721.linmusic.core.platform.repository.UnifiedPlaylistTag
import com.lin0721.linmusic.core.platform.repository.UnifiedRank
import com.lin0721.linmusic.core.platform.repository.UnifiedRankQuery
import com.lin0721.linmusic.core.platform.repository.UnifiedRankTracksPage
import com.lin0721.linmusic.core.player.PlaySource
import com.lin0721.linmusic.core.player.PlaybackController
import com.lin0721.linmusic.core.preferences.SettingsPreferences
import com.lin0721.linmusic.core.source.MusicPlatform
import com.lin0721.linmusic.feature.playlist.domain.PlaylistQueueLoader
import com.lin0721.linmusic.feature.playlist.data.PlaylistRepository
import com.lin0721.linmusic.core.model.PlaylistDetail
import com.lin0721.linmusic.core.model.Track
import com.lin0721.linmusic.feature.podcast.ui.FakePlaybackController
import com.lin0721.linmusic.feature.podcast.ui.InMemoryPreferencesStore
import com.lin0721.linmusic.feature.podcast.ui.testResourceProvider
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.advanceUntilIdle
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
import java.lang.reflect.Proxy

@OptIn(ExperimentalCoroutinesApi::class)
class PlatformCategoryPlaylistsViewModelTest {

    private val testDispatcher = StandardTestDispatcher()

    @Before
    fun setUp() {
        Dispatchers.setMain(testDispatcher)
    }

    @After
    fun tearDown() {
        Dispatchers.resetMain()
    }

    private fun playlist(platform: MusicPlatform, id: String, name: String) = UnifiedPlaylist(
        id = PlaylistId.of(platform, id),
        name = name,
        coverUrl = "https://example.com/$id.jpg"
    )

    private fun createRepo(
        sorts: List<PlaylistCategorySort>,
        onFetch: suspend (UnifiedPlaylistTag, PlaylistCategorySort, String?) -> Result<UnifiedCategoryPlaylistsPage>
    ): PlatformDiscoverRepository = object : PlatformDiscoverRepository {
        override fun categorySorts(platform: MusicPlatform, category: UnifiedPlaylistTag) = sorts
        override fun getCategoryPlaylists(
            platform: MusicPlatform,
            category: UnifiedPlaylistTag,
            sort: PlaylistCategorySort,
            cursor: String?
        ): Flow<Result<UnifiedCategoryPlaylistsPage>> = flow {
            emit(onFetch(category, sort, cursor))
        }
        override fun getDailyRecommendSongs(platform: MusicPlatform) = flowOf(Result.success(emptyList<UnifiedDailySong>()))
        override fun getPersonalFmSongs(platform: MusicPlatform, mode: PersonalFmMode) = flowOf(Result.success(emptyList<UnifiedTrack>()))
        override fun trashFmSong(platform: MusicPlatform, track: UnifiedTrack, playedSeconds: Long) = flowOf(Result.success(Unit))
        override fun getRecommendedPlaylists(platform: MusicPlatform, page: Int, pageSize: Int) =
            flowOf(Result.success(UnifiedDiscoverPlaylistPage(emptyList())))
        override fun getRankList(platform: MusicPlatform) = flowOf(Result.success(emptyList<UnifiedRank>()))
        override fun getRankTracks(rank: UnifiedRank, page: Int, pageSize: Int, query: UnifiedRankQuery) =
            flowOf(Result.success(UnifiedRankTracksPage(rank, emptyList())))
        override fun getDiscoverFeed(platform: MusicPlatform, refresh: Boolean) =
            flowOf(Result.success(UnifiedDiscoverFeed(platform)))
    }

    private fun playlistRepository(
        detail: () -> Result<PlaylistDetail> = { Result.failure(IllegalStateException("未提供歌单")) }
    ): PlaylistRepository = Proxy.newProxyInstance(
        PlaylistRepository::class.java.classLoader,
        arrayOf(PlaylistRepository::class.java)
    ) { _, method, _ ->
        if (method.name == "getPlaylistDetail") flowOf(detail()) else null
    } as PlaylistRepository

    private fun createVm(
        repo: PlatformDiscoverRepository,
        prefs: UserPreferences,
        platform: MusicPlatform,
        controller: PlaybackController = FakePlaybackController(),
        playlistRepo: PlaylistRepository = playlistRepository(),
        settings: SettingsPreferences? = null
    ) = PlatformCategoryPlaylistsViewModel(
        discoverRepository = repo,
        userPreferences = prefs,
        resourceProvider = testResourceProvider,
        playbackController = controller,
        playlistQueueLoader = PlaylistQueueLoader(playlistRepo),
        platform = platform,
        settingsPreferences = settings
    )

    @Test
    fun `酷狗分类第一张放大且不在网格中，切排序保留上一张、切回命中缓存、加载更多去重`() = runTest {
        val store = InMemoryPreferencesStore()
        val prefs = UserPreferences(store)
        val settings = SettingsPreferences(store)
        val calls = mutableListOf<Pair<PlaylistCategorySort, String?>>()
        val slowHotGate = CompletableDeferred<Unit>()
        val repo = createRepo(
            listOf(PlaylistCategorySort.RECOMMENDED, PlaylistCategorySort.HOT, PlaylistCategorySort.NEWEST)
        ) { _, sort, cursor ->
            calls += sort to cursor
            when (sort) {
                PlaylistCategorySort.RECOMMENDED -> if (cursor == null) {
                    Result.success(
                        UnifiedCategoryPlaylistsPage(
                            playlists = listOf(
                                playlist(MusicPlatform.KUGOU, "1", "推荐首张"),
                                playlist(MusicPlatform.KUGOU, "2", "推荐2")
                            ),
                            nextCursor = "2"
                        )
                    )
                } else {
                    Result.success(
                        UnifiedCategoryPlaylistsPage(
                            playlists = listOf(
                                playlist(MusicPlatform.KUGOU, "1", "重复首张"),
                                playlist(MusicPlatform.KUGOU, "2", "重复2"),
                                playlist(MusicPlatform.KUGOU, "3", "推荐3")
                            ),
                            nextCursor = null
                        )
                    )
                }
                PlaylistCategorySort.HOT -> {
                    slowHotGate.await()
                    Result.success(UnifiedCategoryPlaylistsPage(listOf(playlist(MusicPlatform.KUGOU, "h1", "最热首张"))))
                }
                else -> Result.success(
                    UnifiedCategoryPlaylistsPage(
                        listOf(playlist(MusicPlatform.KUGOU, "n1", "最新首张"), playlist(MusicPlatform.KUGOU, "n2", "最新2"))
                    )
                )
            }
        }
        val vm = createVm(repo, prefs, MusicPlatform.KUGOU, settings = settings)
        val tag = UnifiedPlaylistTag(10, "流行")
        vm.load(tag)
        advanceUntilIdle()

        val s1 = vm.uiState.value
        assertEquals("推荐首张", s1.featured?.name)
        assertEquals(listOf("推荐2"), (s1.list as CategoryPlaylistsListState.Success).playlists.map { it.name })

        vm.loadMore()
        advanceUntilIdle()
        val s2 = vm.uiState.value
        assertEquals(listOf("推荐2", "推荐3"), (s2.list as CategoryPlaylistsListState.Success).playlists.map { it.name })
        assertFalse(s2.list.hasMore)

        // 快速连切：最热慢、最新快，只留最新结果
        vm.selectSort(PlaylistCategorySort.HOT)
        runCurrent()
        assertEquals("推荐首张", vm.uiState.value.featured?.name)
        vm.selectSort(PlaylistCategorySort.NEWEST)
        slowHotGate.complete(Unit)
        advanceUntilIdle()
        assertEquals(PlaylistCategorySort.NEWEST, vm.uiState.value.selectedSort)
        assertEquals("最新首张", vm.uiState.value.featured?.name)

        // 切回推荐命中缓存，不再请求
        val callCountBefore = calls.size
        vm.selectSort(PlaylistCategorySort.RECOMMENDED)
        advanceUntilIdle()
        assertEquals(callCountBefore, calls.size)
        assertEquals("推荐首张", vm.uiState.value.featured?.name)
    }

    @Test
    fun `下一页全是重复歌单时停止翻页`() = runTest {
        val page = UnifiedCategoryPlaylistsPage(
            playlists = listOf(playlist(MusicPlatform.KUGOU, "1", "首张"), playlist(MusicPlatform.KUGOU, "2", "第二张")),
            nextCursor = "2"
        )
        val repo = createRepo(listOf(PlaylistCategorySort.RECOMMENDED)) { _, _, _ -> Result.success(page) }
        val vm = createVm(repo, UserPreferences(InMemoryPreferencesStore()), MusicPlatform.KUGOU)
        vm.load(UnifiedPlaylistTag(1084, "精选"))
        advanceUntilIdle()
        assertTrue((vm.uiState.value.list as CategoryPlaylistsListState.Success).hasMore)

        vm.loadMore()
        advanceUntilIdle()
        val list = vm.uiState.value.list as CategoryPlaylistsListState.Success
        assertEquals(listOf("第二张"), list.playlists.map { it.name })
        assertFalse(list.hasMore)
    }

    @Test
    fun `网易云分类无精品时不放入 sorts`() = runTest {
        val store = InMemoryPreferencesStore()
        val repo = createRepo(listOf(PlaylistCategorySort.HOT, PlaylistCategorySort.FEATURED)) { _, sort, _ ->
            if (sort == PlaylistCategorySort.HOT) {
                Result.success(UnifiedCategoryPlaylistsPage(listOf(playlist(MusicPlatform.NETEASE, "101", "清晨热门"))))
            } else {
                Result.success(UnifiedCategoryPlaylistsPage(emptyList()))
            }
        }
        val vm = createVm(repo, UserPreferences(store), MusicPlatform.NETEASE)
        vm.load(UnifiedPlaylistTag(0, "清晨"))
        advanceUntilIdle()
        assertEquals(listOf(PlaylistCategorySort.HOT), vm.uiState.value.sorts)
        assertEquals("清晨热门", vm.uiState.value.featured?.name)
    }

    @Test
    fun `预取没完成就点进空的精品时退回热门`() = runTest {
        val repo = createRepo(listOf(PlaylistCategorySort.HOT, PlaylistCategorySort.FEATURED)) { _, sort, _ ->
            delay(100)
            Result.success(
                UnifiedCategoryPlaylistsPage(
                    if (sort == PlaylistCategorySort.HOT) listOf(playlist(MusicPlatform.NETEASE, "101", "清晨热门")) else emptyList()
                )
            )
        }
        val vm = createVm(repo, UserPreferences(InMemoryPreferencesStore()), MusicPlatform.NETEASE)
        vm.load(UnifiedPlaylistTag(0, "清晨"))
        runCurrent()
        vm.selectSort(PlaylistCategorySort.FEATURED)
        advanceUntilIdle()
        val state = vm.uiState.value
        assertEquals(listOf(PlaylistCategorySort.HOT), state.sorts)
        assertEquals(PlaylistCategorySort.HOT, state.selectedSort)
        assertEquals("清晨热门", state.featured?.name)
        assertTrue(state.list is CategoryPlaylistsListState.Success)
    }

    @Test
    fun `首屏和重试都不等精品，全部失败后重试能找回精品页签`() = runTest {
        val featuredGate = CompletableDeferred<Unit>()
        var hotFails = true
        var featuredFails = false
        val repo = createRepo(listOf(PlaylistCategorySort.HOT, PlaylistCategorySort.FEATURED)) { _, sort, _ ->
            when {
                (if (sort == PlaylistCategorySort.HOT) hotFails else featuredFails) ->
                    Result.failure(IllegalStateException("网络错误"))
                sort == PlaylistCategorySort.HOT ->
                    Result.success(UnifiedCategoryPlaylistsPage(listOf(playlist(MusicPlatform.NETEASE, "1", "热门首张"))))
                else -> {
                    featuredGate.await()
                    Result.success(UnifiedCategoryPlaylistsPage(listOf(playlist(MusicPlatform.NETEASE, "2", "精品首张"))))
                }
            }
        }
        val vm = createVm(repo, UserPreferences(InMemoryPreferencesStore()), MusicPlatform.NETEASE)
        vm.load(UnifiedPlaylistTag(0, "华语"))
        advanceUntilIdle()
        assertTrue(vm.uiState.value.list is CategoryPlaylistsListState.Error)

        // 精品还在等，重试照样重新请求
        featuredFails = true
        vm.retry()
        advanceUntilIdle()
        assertTrue(vm.uiState.value.list is CategoryPlaylistsListState.Error)
        assertEquals(listOf(PlaylistCategorySort.HOT), vm.uiState.value.sorts)

        hotFails = false
        featuredFails = false
        vm.retry()
        runCurrent()
        assertEquals("热门首张", vm.uiState.value.featured?.name)
        featuredGate.complete(Unit)
        advanceUntilIdle()
        assertEquals(listOf(PlaylistCategorySort.HOT, PlaylistCategorySort.FEATURED), vm.uiState.value.sorts)
        vm.selectSort(PlaylistCategorySort.FEATURED)
        assertEquals("精品首张", vm.uiState.value.featured?.name)
    }

    @Test
    fun `第一张歌单支持播放、随机与暂停，失败弹 toast`() = runTest {
        val controller = FakePlaybackController()
        var failLoad = false
        val playlistRepo = playlistRepository {
            if (failLoad) {
                Result.failure(IllegalStateException("歌单失败"))
            } else {
                Result.success(
                    PlaylistDetail(
                        id = 101L,
                        name = "精选歌单",
                        coverImgUrl = "",
                        description = "",
                        playCount = 0L,
                        tracks = listOf(Track(1L, "歌1"), Track(2L, "歌2"))
                    )
                )
            }
        }
        val repo = createRepo(listOf(PlaylistCategorySort.HOT)) { _, _, _ ->
            Result.success(UnifiedCategoryPlaylistsPage(listOf(playlist(MusicPlatform.NETEASE, "101", "精选歌单"))))
        }
        val vm = createVm(
            repo, UserPreferences(InMemoryPreferencesStore()), MusicPlatform.NETEASE, controller, playlistRepo
        )
        val toasts = mutableListOf<String>()
        backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) { vm.toastEvent.collect { toasts += it } }
        backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) { vm.isFeaturedPlaying.collect {} }
        vm.load(UnifiedPlaylistTag(0, "华语"))
        advanceUntilIdle()

        vm.toggleFeatured()
        advanceUntilIdle()
        val call = controller.queueCalls.single()
        assertEquals(listOf(1L, 2L), call.items.map { it.songId })
        assertEquals(PlaySource.Kind.PLAYLIST, call.source?.kind)
        assertEquals("精选歌单", call.source?.name)
        assertFalse(vm.isFeaturedPlaying.value)

        // 已是当前播放来源时只切换播放和暂停
        controller.playSource.value = call.source
        controller.playWhenReady.value = true
        advanceUntilIdle()
        assertTrue(vm.isFeaturedPlaying.value)
        vm.toggleFeatured()
        assertEquals(1, controller.togglePlayPauseCalls)
        assertEquals(1, controller.queueCalls.size)

        vm.playFeatured(shuffle = true)
        advanceUntilIdle()
        assertEquals(setOf(1L, 2L), controller.queueCalls.last().items.map { it.songId }.toSet())

        failLoad = true
        vm.playFeatured(shuffle = true)
        advanceUntilIdle()
        assertEquals(2, controller.queueCalls.size)
        assertEquals(listOf("歌单失败"), toasts)
        assertFalse(vm.uiState.value.isFeaturedLoading)
    }

    @Test
    fun `换账号清空缓存并重新加载`() = runTest {
        val store = InMemoryPreferencesStore()
        val prefs = UserPreferences(store)
        val a1 = StoredAccount(1L, "A", platform = MusicPlatform.KUGOU, platformUid = "1")
        val a2 = StoredAccount(2L, "B", platform = MusicPlatform.KUGOU, platformUid = "2")
        prefs.upsertPlatformAccount(a1, activate = true)
        prefs.upsertPlatformAccount(a2, activate = false)

        var fetchCount = 0
        val repo = createRepo(listOf(PlaylistCategorySort.RECOMMENDED)) { _, _, _ ->
            fetchCount++
            Result.success(UnifiedCategoryPlaylistsPage(listOf(playlist(MusicPlatform.KUGOU, "$fetchCount", "歌单$fetchCount"))))
        }
        val vm = createVm(repo, prefs, MusicPlatform.KUGOU)
        vm.load(UnifiedPlaylistTag(10, "流行"))
        advanceUntilIdle()
        assertEquals("歌单1", vm.uiState.value.featured?.name)

        prefs.switchPlatformAccount(a2.accountId)
        advanceUntilIdle()
        assertEquals(2, fetchCount)
        assertEquals("歌单2", vm.uiState.value.featured?.name)
    }

    @Test
    fun `禁用态置 disabled，恢复后重新加载`() = runTest {
        val store = InMemoryPreferencesStore()
        val settings = SettingsPreferences(store)
        settings.saveKugouPlatformEnabled(true)
        val repo = createRepo(listOf(PlaylistCategorySort.RECOMMENDED)) { _, _, _ ->
            Result.success(UnifiedCategoryPlaylistsPage(listOf(playlist(MusicPlatform.KUGOU, "1", "歌单1"))))
        }
        val vm = createVm(repo, UserPreferences(store), MusicPlatform.KUGOU, settings = settings)
        vm.load(UnifiedPlaylistTag(10, "流行"))
        advanceUntilIdle()
        assertFalse(vm.uiState.value.disabled)
        assertNull(vm.uiState.value.category?.children?.firstOrNull())

        settings.saveKugouPlatformEnabled(false)
        advanceUntilIdle()
        assertTrue(vm.uiState.value.disabled)
    }
}
