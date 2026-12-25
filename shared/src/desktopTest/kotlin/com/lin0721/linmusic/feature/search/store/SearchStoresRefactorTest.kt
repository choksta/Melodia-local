package com.lin0721.linmusic.feature.search.store

import com.lin0721.linmusic.core.auth.FakeAuthRepository
import com.lin0721.linmusic.core.auth.SyncProfileAfterLoginUseCase
import com.lin0721.linmusic.core.auth.UserPreferences
import com.lin0721.linmusic.core.localmusic.data.LocalSearchCatalog
import com.lin0721.linmusic.core.localmusic.data.LocalSearchSongItem
import com.lin0721.linmusic.core.model.Album
import com.lin0721.linmusic.core.model.Artist
import com.lin0721.linmusic.core.model.Track
import com.lin0721.linmusic.core.platform.TrackId
import com.lin0721.linmusic.core.platform.UnifiedTrack
import com.lin0721.linmusic.core.platform.repository.PlatformSearchRepository
import com.lin0721.linmusic.core.platform.repository.PlatformSearchRouter
import com.lin0721.linmusic.core.platform.repository.UnifiedHotSearch
import com.lin0721.linmusic.core.platform.repository.UnifiedSearchPageResult
import com.lin0721.linmusic.core.platform.repository.UnifiedSearchResultItem
import com.lin0721.linmusic.core.platform.repository.UnifiedSearchSuggestion
import com.lin0721.linmusic.core.platform.repository.UnifiedSearchType
import com.lin0721.linmusic.core.playlistexternal.ExternalSongLikes
import com.lin0721.linmusic.core.playlistexternal.PlaylistExternalTrackStore
import com.lin0721.linmusic.core.playlistmutation.PlaylistMutationBus
import com.lin0721.linmusic.core.preferences.SettingsPreferences
import com.lin0721.linmusic.core.songlike.LoadLikedSongIdsUseCase
import com.lin0721.linmusic.core.source.ExternalTrack
import com.lin0721.linmusic.core.source.MusicPlatform
import com.lin0721.linmusic.core.source.PlatformSearchProvider
import com.lin0721.linmusic.core.source.SourcePreferences
import com.lin0721.linmusic.feature.playlist.domain.CreatePlaylistAndAddSongUseCase
import com.lin0721.linmusic.feature.playlist.domain.FakeCreateRepository
import com.lin0721.linmusic.feature.playlist.domain.FakePlaylistRepository
import com.lin0721.linmusic.feature.playlist.domain.FakeSongLikeRepository
import com.lin0721.linmusic.feature.playlist.domain.FakeUserPlaylistRepository
import com.lin0721.linmusic.feature.playlist.domain.SongCollectDelegate
import com.lin0721.linmusic.feature.podcast.ui.FakePlaybackController
import com.lin0721.linmusic.feature.podcast.ui.InMemoryPreferencesStore
import com.lin0721.linmusic.feature.podcast.ui.testResourceProvider
import com.lin0721.linmusic.feature.search.data.SearchHistoryPreferences
import com.lin0721.linmusic.feature.search.data.SearchRepository
import com.lin0721.linmusic.feature.search.domain.HotSearch
import com.lin0721.linmusic.feature.search.domain.PlaylistCategoryPage
import com.lin0721.linmusic.feature.search.domain.PlaylistTag
import com.lin0721.linmusic.feature.search.domain.SearchPageResult
import com.lin0721.linmusic.feature.search.domain.SearchResultItem
import com.lin0721.linmusic.feature.search.domain.SearchSuggestion
import com.lin0721.linmusic.feature.search.domain.SearchType
import com.lin0721.linmusic.feature.search.ui.DiscoveryUiState
import com.lin0721.linmusic.feature.search.ui.ExternalSearchUiState
import com.lin0721.linmusic.feature.search.ui.PlatformSearchType
import com.lin0721.linmusic.feature.search.ui.SearchResultsUiState
import com.lin0721.linmusic.feature.search.ui.SearchViewModel
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestCoroutineScheduler
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class SearchStoresRefactorTest {

    private val scheduler = TestCoroutineScheduler()

    @Before
    fun setUp() {
        Dispatchers.setMain(StandardTestDispatcher(scheduler))
    }

    @After
    fun tearDown() {
        Dispatchers.resetMain()
    }

    private fun createViewModel(
        repository: SearchRepository = ControllableSearchRepository(),
        searchProviders: List<PlatformSearchProvider> = emptyList(),
        platformSearchRouter: PlatformSearchRouter? = null,
        sourcePreferences: SourcePreferences? = null,
        settingsPreferences: SettingsPreferences? = null
    ): SearchViewModel {
        val store = InMemoryPreferencesStore()
        val userPreferences = UserPreferences(store)
        val likes = FakeSongLikeRepository()
        val playlistRepository = FakePlaylistRepository()
        val externalStore = PlaylistExternalTrackStore(store)
        return SearchViewModel(
            repository = repository,
            historyPreferences = SearchHistoryPreferences(store),
            playerManager = FakePlaybackController(),
            userPreferences = userPreferences,
            resourceProvider = testResourceProvider,
            songCollectDelegate = SongCollectDelegate(
                userPlaylistRepository = FakeUserPlaylistRepository(),
                playlistRepository = playlistRepository,
                songLikeRepository = likes,
                createPlaylistAndAddSongUseCase = CreatePlaylistAndAddSongUseCase(
                    FakeCreateRepository(), playlistRepository, PlaylistMutationBus()
                ),
                userPreferences = userPreferences,
                resourceProvider = testResourceProvider,
                externalStore = externalStore,
                externalSongLikes = ExternalSongLikes(externalStore, userPreferences) { emptyList() }
            ),
            loadLikedSongIdsUseCase = LoadLikedSongIdsUseCase(userPreferences, likes),
            songLikeRepository = likes,
            syncProfileAfterLoginUseCase = SyncProfileAfterLoginUseCase(userPreferences, FakeAuthRepository()),
            searchProviders = searchProviders,
            settingsPreferences = settingsPreferences ?: SettingsPreferences(store),
            sourcePreferences = sourcePreferences,
            platformSearchRouter = platformSearchRouter,
            localSearchDispatcher = StandardTestDispatcher(scheduler)
        )
    }

    @Test
    fun `切换分类 Tab 时原 Tab 加载不被取消且双方均正常完成`() = runTest(scheduler) {
        val songGate = CompletableDeferred<Result<SearchPageResult>>()
        val albumGate = CompletableDeferred<Result<SearchPageResult>>()
        val repo = ControllableSearchRepository(
            searchResponder = { _, type, _, _ ->
                when (type) {
                    SearchType.SONG -> songGate.await()
                    SearchType.ALBUM -> albumGate.await()
                    else -> Result.success(SearchPageResult(emptyList(), 0, false, 0))
                }
            }
        )
        val vm = createViewModel(repository = repo)
        advanceUntilIdle()

        vm.searchWithKeyword("晴天")
        runCurrent()
        assertTrue(vm.resultsByType.getValue(SearchType.SONG).value is SearchResultsUiState.Loading)

        vm.selectType(SearchType.ALBUM)
        runCurrent()
        assertTrue(vm.resultsByType.getValue(SearchType.SONG).value is SearchResultsUiState.Loading)
        assertTrue(vm.resultsByType.getValue(SearchType.ALBUM).value is SearchResultsUiState.Loading)

        songGate.complete(
            Result.success(
                SearchPageResult(
                    items = listOf(SearchResultItem.SongItem(Track(id = 1L, name = "晴天"))),
                    totalCount = 1,
                    hasMore = false,
                    rawFetchedCount = 1
                )
            )
        )
        albumGate.complete(
            Result.success(
                SearchPageResult(
                    items = listOf(SearchResultItem.AlbumItem(Album(id = 10L, name = "叶惠美"))),
                    totalCount = 1,
                    hasMore = false,
                    rawFetchedCount = 1
                )
            )
        )
        advanceUntilIdle()

        val songState = vm.resultsByType.getValue(SearchType.SONG).value as SearchResultsUiState.Success
        val albumState = vm.resultsByType.getValue(SearchType.ALBUM).value as SearchResultsUiState.Success
        assertEquals(1L, songState.items.single().id)
        assertEquals(10L, albumState.items.single().id)
    }

    @Test
    fun `新搜索取消旧任务时旧状态被正确复位且 searchSessionId 自增`() = runTest(scheduler) {
        val gateA = CompletableDeferred<Result<SearchPageResult>>()
        val gateB = CompletableDeferred<Result<SearchPageResult>>()
        val gateBPage2 = CompletableDeferred<Result<SearchPageResult>>()
        var cancelledCount = 0
        val repo = ControllableSearchRepository(
            searchResponder = { keyword, _, offset, _ ->
                try {
                    when {
                        keyword == "词A" -> gateA.await()
                        keyword == "词B" && offset == 0 -> gateB.await()
                        keyword == "词B" && offset > 0 -> gateBPage2.await()
                        else -> Result.success(SearchPageResult(emptyList(), 0, false, 0))
                    }
                } catch (e: CancellationException) {
                    cancelledCount++
                    throw e
                }
            }
        )
        val vm = createViewModel(repository = repo)
        advanceUntilIdle()

        assertEquals(0L, vm.searchSessionId.value)
        vm.searchWithKeyword("   ")
        assertEquals(0L, vm.searchSessionId.value)

        vm.searchWithKeyword("词A")
        runCurrent()
        assertEquals(1L, vm.searchSessionId.value)
        assertTrue(vm.resultsByType.getValue(SearchType.SONG).value is SearchResultsUiState.Loading)

        vm.searchWithKeyword(" 词B ")
        runCurrent()
        assertEquals(2L, vm.searchSessionId.value)
        assertEquals("词B", vm.committedQuery.value)
        assertEquals(1, cancelledCount)
        assertTrue(vm.resultsByType.getValue(SearchType.SONG).value is SearchResultsUiState.Loading)

        gateB.complete(
            Result.success(
                SearchPageResult(
                    items = listOf(SearchResultItem.SongItem(Track(id = 2L, name = "词B结果"))),
                    totalCount = 10,
                    hasMore = true,
                    rawFetchedCount = 30
                )
            )
        )
        advanceUntilIdle()
        val successB = vm.resultsByType.getValue(SearchType.SONG).value as SearchResultsUiState.Success
        assertEquals(2L, successB.items.single().id)

        // 加载更多挂起期间取消搜索，不应残留 isLoadingMore=true
        vm.loadMore()
        runCurrent()
        assertTrue((vm.resultsByType.getValue(SearchType.SONG).value as SearchResultsUiState.Success).isLoadingMore)

        vm.cancelSearch()
        advanceUntilIdle()
        assertTrue(vm.resultsByType.getValue(SearchType.SONG).value is SearchResultsUiState.Idle)
        assertEquals(2, cancelledCount)
    }

    @Test
    fun `SearchResultsStore 单个加载中任务被外部取消时复位状态而不卡死`() = runTest(scheduler) {
        val gatePage1 = CompletableDeferred<Result<SearchPageResult>>()
        val gatePage2 = CompletableDeferred<Result<SearchPageResult>>()
        val repo = ControllableSearchRepository(
            searchResponder = { _, _, offset, _ ->
                if (offset == 0) gatePage1.await() else gatePage2.await()
            }
        )
        val storeScope = CoroutineScope(StandardTestDispatcher(scheduler) + SupervisorJob())
        try {
            val store = SearchResultsStore(
                scope = storeScope,
                repository = repo,
                resourceProvider = testResourceProvider,
                searchProviders = emptyList(),
                songQualityCache = null,
                platformSearchRouter = null,
                enabledPlatforms = MutableStateFlow(setOf(MusicPlatform.NETEASE, MusicPlatform.KUGOU))
            )

            store.submitSearch("晴天", MusicPlatform.NETEASE)
            runCurrent()
            gatePage1.complete(
                Result.success(
                    SearchPageResult(
                        items = listOf(SearchResultItem.SongItem(Track(id = 1L, name = "晴天"))),
                        totalCount = 60,
                        hasMore = true,
                        rawFetchedCount = 30
                    )
                )
            )
            advanceUntilIdle()

            store.loadMore(MusicPlatform.NETEASE)
            runCurrent()
            assertTrue((store.resultsByType.getValue(SearchType.SONG).value as SearchResultsUiState.Success).isLoadingMore)

            // 由异常触发 CancellationException，验证复位 isLoadingMore = false 且重新抛出取消
            gatePage2.completeExceptionally(CancellationException("cancelled"))
            advanceUntilIdle()
            val afterCancel = store.resultsByType.getValue(SearchType.SONG).value as SearchResultsUiState.Success
            assertFalse(afterCancel.isLoadingMore)
            assertEquals(1, afterCancel.items.size)
        } finally {
            storeScope.cancel()
        }
    }

    @Test
    fun `搜索结果 LRU 缓存命中且 retrySearch 强制刷新绕过缓存`() = runTest(scheduler) {
        val callLog = mutableListOf<Pair<String, Int>>()
        var version = 1
        val repo = ControllableSearchRepository(
            searchResponder = { keyword, _, offset, _ ->
                callLog += keyword to offset
                if (offset == 0) {
                    Result.success(
                        SearchPageResult(
                            items = listOf(SearchResultItem.SongItem(Track(id = version.toLong(), name = "$keyword-v$version"))),
                            totalCount = 60,
                            hasMore = true,
                            rawFetchedCount = 30
                        )
                    )
                } else {
                    Result.success(
                        SearchPageResult(
                            items = listOf(SearchResultItem.SongItem(Track(id = 99L, name = "$keyword-p2"))),
                            totalCount = 60,
                            hasMore = false,
                            rawFetchedCount = 1
                        )
                    )
                }
            }
        )
        val vm = createViewModel(repository = repo)
        advanceUntilIdle()

        vm.searchWithKeyword("晴天")
        advanceUntilIdle()
        assertEquals(listOf("晴天" to 0), callLog)

        vm.searchWithKeyword("稻香")
        advanceUntilIdle()
        assertEquals(listOf("晴天" to 0, "稻香" to 0), callLog)

        // 回到“晴天”命中缓存，不重复请求；再翻页应带上缓存游标 offset=30
        version = 2
        vm.searchWithKeyword(" 晴天 ")
        advanceUntilIdle()
        assertEquals(2, callLog.size)
        val cachedState = vm.resultsByType.getValue(SearchType.SONG).value as SearchResultsUiState.Success
        assertEquals("晴天-v1", (cachedState.items.single() as SearchResultItem.SongItem).track.name)

        vm.loadMore()
        advanceUntilIdle()
        assertEquals(listOf("晴天" to 0, "稻香" to 0, "晴天" to 30), callLog)

        // retrySearch 绕过缓存强制刷新
        vm.retrySearch()
        advanceUntilIdle()
        assertEquals(listOf("晴天" to 0, "稻香" to 0, "晴天" to 30, "晴天" to 0), callLog)
        val refreshed = vm.resultsByType.getValue(SearchType.SONG).value as SearchResultsUiState.Success
        assertEquals("晴天-v2", (refreshed.items.single() as SearchResultItem.SongItem).track.name)
    }

    @Test
    fun `外部搜索去重相关性排序、loadMore 失败保留列表弹 toast 且 CancellationException 不写 Error`() = runTest(scheduler) {
        val store = InMemoryPreferencesStore()
        val sourcePrefs = SourcePreferences(store).apply { saveSearchAggregationEnabled(true) }
        val page1Tracks = buildList {
            add(ExternalTrack(id = "a1", name = "其他歌曲", artists = "歌手X", platform = MusicPlatform.QQ))
            add(ExternalTrack(id = "a2", name = "晴天 (Live)", artists = "周杰伦", platform = MusicPlatform.QQ))
            add(ExternalTrack(id = "a3", name = "晴天", artists = "周杰伦", platform = MusicPlatform.QQ))
            add(ExternalTrack(id = "a4", name = " 晴天 ", artists = " 周杰伦 ", platform = MusicPlatform.QQ)) // 同源同歌名歌手去重
            add(ExternalTrack(id = "a3", name = "晴天", artists = "周杰伦", platform = MusicPlatform.QQ)) // 同 id 去重
            repeat(25) { idx ->
                add(ExternalTrack(id = "pad_$idx", name = "背景曲$idx", artists = "歌手$idx", platform = MusicPlatform.QQ))
            }
        }
        var mode = "page1"
        val cancelGate = CompletableDeferred<List<ExternalTrack>>()
        var searchCalls = 0
        val qqProvider = object : PlatformSearchProvider {
            override val platform = MusicPlatform.QQ
            override suspend fun search(keyword: String, offset: Int, limit: Int): List<ExternalTrack> {
                searchCalls++
                return when (mode) {
                    "page1" -> page1Tracks
                    "failMore" -> throw IllegalStateException("分页网络超时")
                    "cancelMore" -> cancelGate.await()
                    "retry" -> listOf(ExternalTrack(id = "r1", name = "晴天", artists = "周杰伦", platform = MusicPlatform.QQ))
                    else -> emptyList()
                }
            }
        }
        val vm = createViewModel(searchProviders = listOf(qqProvider), sourcePreferences = sourcePrefs)
        val toasts = mutableListOf<String>()
        val toastJob = launch(UnconfinedTestDispatcher(scheduler)) { vm.toastEvent.collect { toasts += it } }
        advanceUntilIdle()

        vm.selectPlatform(MusicPlatform.QQ)
        vm.searchWithKeyword("晴天")
        advanceUntilIdle()

        val firstSuccess = vm.externalResults.getValue(MusicPlatform.QQ).value as ExternalSearchUiState.Success
        assertEquals(28, firstSuccess.tracks.size)
        assertEquals(listOf("a3", "a2", "a1"), firstSuccess.tracks.take(3).map { it.id })
        assertTrue(firstSuccess.hasMore)

        // loadMore 失败保留已有列表并记录 loadMoreError，不弹 toast
        mode = "failMore"
        vm.loadMoreExternal(MusicPlatform.QQ)
        advanceUntilIdle()
        val afterFailMore = vm.externalResults.getValue(MusicPlatform.QQ).value as ExternalSearchUiState.Success
        assertEquals(28, afterFailMore.tracks.size)
        assertTrue(afterFailMore.hasMore)
        assertFalse(afterFailMore.isLoadingMore)
        assertEquals("分页网络超时", afterFailMore.loadMoreError)
        assertTrue(toasts.isEmpty())

        // CancellationException 不应写成 Error，且复位 isLoadingMore = false
        mode = "cancelMore"
        vm.loadMoreExternal(MusicPlatform.QQ)
        runCurrent()
        assertTrue((vm.externalResults.getValue(MusicPlatform.QQ).value as ExternalSearchUiState.Success).isLoadingMore)
        cancelGate.completeExceptionally(CancellationException("cancelled"))
        advanceUntilIdle()
        val afterCancel = vm.externalResults.getValue(MusicPlatform.QQ).value as ExternalSearchUiState.Success
        assertFalse(afterCancel.isLoadingMore)
        assertEquals(28, afterCancel.tracks.size)

        // retryExternal 仅使用 committedQuery 并绕过缓存
        mode = "retry"
        val prevCalls = searchCalls
        vm.updateDraft("草稿词不应被使用")
        vm.retryExternal(MusicPlatform.QQ)
        advanceUntilIdle()
        assertEquals(prevCalls + 1, searchCalls)
        val retried = vm.externalResults.getValue(MusicPlatform.QQ).value as ExternalSearchUiState.Success
        assertEquals(listOf("r1"), retried.tracks.map { it.id })
        toastJob.cancel()
    }

    @Test
    fun `发现页推荐词命中但热搜与歌单分类均失败时进入可重试 Error 态并保留 defaultKeyword`() = runTest(scheduler) {
        var failBody = true
        val repo = ControllableSearchRepository(
            defaultKeywordProvider = { Result.success("每日推荐词") },
            hotSearchProvider = {
                if (failBody) Result.failure(IllegalStateException("热搜失败"))
                else Result.success(listOf(HotSearch(keyword = "周杰伦", score = 100)))
            },
            tagsProvider = {
                if (failBody) Result.failure(IllegalStateException("标签失败"))
                else Result.success(listOf(PlaylistTag("华语")))
            }
        )
        val vm = createViewModel(repository = repo)
        advanceUntilIdle()

        val errorState = vm.discoveryState.value as DiscoveryUiState.Error
        assertEquals("每日推荐词", errorState.defaultKeyword)
        assertEquals("热搜失败", errorState.message)

        failBody = false
        vm.retryDiscovery()
        advanceUntilIdle()

        val successState = vm.discoveryState.value as DiscoveryUiState.Success
        assertEquals("每日推荐词", successState.defaultKeyword)
        assertEquals(listOf("周杰伦"), successState.hotSearches.map { it.keyword })
    }

    @Test
    fun `LocalSearchStore 异步防抖、空查询清空及目录更新后自动重搜`() = runTest(scheduler) {
        val storeScope = CoroutineScope(StandardTestDispatcher(scheduler) + SupervisorJob())
        try {
            val localStore = LocalSearchStore(
                scope = storeScope,
                dispatcher = StandardTestDispatcher(scheduler)
            )
            val catalog1 = LocalSearchCatalog(
                songs = listOf(LocalSearchSongItem(id = "/1.mp3", title = "晴天", artist = "周杰伦", album = "叶惠美")),
                albums = emptyList(),
                artists = emptyList()
            )
            val catalog2 = LocalSearchCatalog(
                songs = listOf(
                    LocalSearchSongItem(id = "/1.mp3", title = "晴天", artist = "周杰伦", album = "叶惠美"),
                    LocalSearchSongItem(id = "/2.mp3", title = "稻香", artist = "周杰伦", album = "魔杰座")
                ),
                albums = emptyList(),
                artists = emptyList()
            )

            localStore.updateCatalog(catalog1)
            advanceUntilIdle()

            localStore.updateQuery("晴")
            assertTrue(localStore.state.value.isSearching)
            advanceTimeBy(60)
            runCurrent()
            assertTrue(localStore.state.value.result.isEmpty)

            advanceTimeBy(61)
            advanceUntilIdle()
            assertFalse(localStore.state.value.isSearching)
            assertEquals(listOf("/1.mp3"), localStore.state.value.result.songs.map { it.id })

            // 空查询立即同步清空结果
            localStore.updateQuery("   ")
            assertFalse(localStore.state.value.isSearching)
            assertTrue(localStore.state.value.result.isEmpty)

            // 先输入新库才有结果的关键词，目录更新后自动重搜
            localStore.updateQuery("稻香")
            advanceUntilIdle()
            assertTrue(localStore.state.value.result.isEmpty)

            localStore.updateCatalog(catalog2)
            advanceUntilIdle()
            assertEquals(listOf("/2.mp3"), localStore.state.value.result.songs.map { it.id })
        } finally {
            storeScope.cancel()
        }
    }

    @Test
    fun `SearchInputStore 联想 LRU 缓存、TTL 过期及外部平台选中不篡改 platform`() = runTest(scheduler) {
        var currentMs = 1_000L
        var suggestCalls = 0
        val repo = ControllableSearchRepository(
            suggestionsProvider = { query ->
                suggestCalls++
                listOf(SearchSuggestion.Keyword("$query-联想"))
            }
        )
        val inputScope = CoroutineScope(StandardTestDispatcher(scheduler) + SupervisorJob())
        try {
            val inputStore = SearchInputStore(
                scope = inputScope,
                repository = repo,
                linkPreviewResolver = null,
                songQualityCache = null,
                platformSearchRouter = null,
                platformAlbumRepository = null,
                enabledPlatforms = MutableStateFlow(setOf(MusicPlatform.NETEASE, MusicPlatform.KUGOU)),
                onUnifiedTracksDiscovered = {},
                nowMs = { currentMs }
            )

            inputStore.updateQuery("周", MusicPlatform.QQ)
            advanceTimeBy(301)
            advanceUntilIdle()

            assertEquals(1, suggestCalls)
            assertEquals(MusicPlatform.QQ, inputStore.inputState.value.platform)
            assertEquals(listOf("周-联想"), inputStore.inputState.value.currentSuggestions.map { it.text })

            // 切换其他词再回到“周”，TTL 内命中缓存且不改平台
            inputStore.updateQuery("林", MusicPlatform.QQ)
            advanceTimeBy(301)
            advanceUntilIdle()
            assertEquals(2, suggestCalls)

            inputStore.updateQuery("周", MusicPlatform.QQ)
            runCurrent()
            assertEquals(2, suggestCalls)
            assertEquals(MusicPlatform.QQ, inputStore.inputState.value.platform)
            assertEquals(listOf("周-联想"), inputStore.inputState.value.currentSuggestions.map { it.text })

            // 超过 TTL (120_000ms) 后重新请求
            currentMs += 120_001L
            inputStore.updateQuery("周", MusicPlatform.QQ)
            advanceTimeBy(301)
            advanceUntilIdle()
            assertEquals(3, suggestCalls)
        } finally {
            inputScope.cancel()
        }
    }

    @Test
    fun `酷狗分页使用显式页码递进且 unifiedTracks 限制 500 条并在新搜索清空`() = runTest(scheduler) {
        val capturedOffsets = mutableListOf<Int>()
        val kugouRepo = object : PlatformSearchRepository {
            override fun search(
                platform: MusicPlatform,
                keyword: String,
                type: UnifiedSearchType,
                offset: Int,
                limit: Int
            ): Flow<Result<UnifiedSearchPageResult>> {
                capturedOffsets += offset
                val count = if (keyword == "海量") 520 else if (offset == 0) 25 else 5
                val items = (1..count).map { idx ->
                    val hash = "H_${keyword}_${offset}_$idx"
                    UnifiedSearchResultItem.SongItem(
                        UnifiedTrack(id = TrackId.kugou(hash), name = "Song-$idx")
                    )
                }
                return flowOf(
                    Result.success(
                        UnifiedSearchPageResult(
                            platform = MusicPlatform.KUGOU,
                            items = items,
                            totalCount = 100,
                            hasMore = offset == 0 && keyword != "海量",
                            rawFetchedCount = count
                        )
                    )
                )
            }

            override fun getHotSearches(platform: MusicPlatform) = flowOf(Result.success(emptyList<UnifiedHotSearch>()))
            override fun getSuggestions(platform: MusicPlatform, keyword: String) =
                flowOf(Result.success(emptyList<UnifiedSearchSuggestion>()))
            override fun getDefaultSearchKeyword(platform: MusicPlatform) = flowOf(Result.success(""))
        }
        val router = PlatformSearchRouter(mapOf(MusicPlatform.NETEASE to kugouRepo, MusicPlatform.KUGOU to kugouRepo))
        val vm = createViewModel(platformSearchRouter = router)
        advanceUntilIdle()

        vm.selectPlatform(MusicPlatform.KUGOU)
        vm.searchWithKeyword("晴天")
        advanceUntilIdle()
        vm.loadMorePlatform(MusicPlatform.KUGOU)
        advanceUntilIdle()

        // 第 1 页返回 25 < 30，第 2 页仍应使用 offset = 30，而不是 25
        assertEquals(listOf(0, 30), capturedOffsets)

        // unifiedTracks 最多保留 500 条
        vm.searchWithKeyword("海量")
        advanceUntilIdle()
        assertEquals(500, vm.unifiedTracks.value.size)

        // 新搜索切回网易云应清空旧 unifiedTracks
        vm.selectPlatform(MusicPlatform.NETEASE)
        vm.searchWithKeyword("新搜索")
        advanceUntilIdle()
        assertTrue(vm.unifiedTracks.value.isEmpty())
    }
}

private class ControllableSearchRepository(
    private val defaultKeywordProvider: () -> Result<String> = { Result.success("") },
    private val hotSearchProvider: () -> Result<List<HotSearch>> = { Result.success(emptyList()) },
    private val tagsProvider: () -> Result<List<PlaylistTag>> = { Result.success(emptyList()) },
    private val suggestionsProvider: (String) -> List<SearchSuggestion> = { emptyList() },
    private val searchResponder: suspend (String, SearchType, Int, Int) -> Result<SearchPageResult> = { _, _, _, _ ->
        Result.success(SearchPageResult(emptyList(), 0, false, 0))
    }
) : SearchRepository {
    override fun getDefaultSearchKeyword(): Flow<Result<String>> = flowOf(defaultKeywordProvider())
    override fun getHotSearches(): Flow<Result<List<HotSearch>>> = flowOf(hotSearchProvider())
    override fun getPlaylistTags(): Flow<Result<List<PlaylistTag>>> = flowOf(tagsProvider())
    override fun getSuggestions(keyword: String): Flow<Result<List<SearchSuggestion>>> =
        flowOf(Result.success(suggestionsProvider(keyword)))
    override fun getPlaylistsByCategory(category: String, cursor: Long, limit: Int): Flow<Result<PlaylistCategoryPage>> =
        flowOf(Result.failure(UnsupportedOperationException()))
    override fun search(keyword: String, type: SearchType, offset: Int, limit: Int): Flow<Result<SearchPageResult>> = flow {
        emit(searchResponder(keyword, type, offset, limit))
    }
}
