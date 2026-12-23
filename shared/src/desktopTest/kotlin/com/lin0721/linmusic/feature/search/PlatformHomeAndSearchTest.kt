package com.lin0721.linmusic.feature.search

import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.emptyPreferences
import androidx.datastore.preferences.core.stringPreferencesKey
import com.lin0721.linmusic.core.auth.FakeAuthRepository
import com.lin0721.linmusic.core.auth.StoredAccount
import com.lin0721.linmusic.core.auth.SyncProfileAfterLoginUseCase
import com.lin0721.linmusic.core.auth.UserPreferences
import com.lin0721.linmusic.core.network.AppString
import com.lin0721.linmusic.core.network.ResourceProvider
import com.lin0721.linmusic.core.platform.PlatformCapabilities
import com.lin0721.linmusic.core.platform.PlatformEnablement
import com.lin0721.linmusic.core.platform.TrackId
import com.lin0721.linmusic.core.platform.UnifiedTrack
import com.lin0721.linmusic.core.platform.repository.PlatformSearchRepository
import com.lin0721.linmusic.core.platform.repository.PlatformSearchRouter
import com.lin0721.linmusic.core.platform.repository.UnifiedHotSearch
import com.lin0721.linmusic.core.platform.repository.UnifiedSearchPageResult
import com.lin0721.linmusic.core.platform.repository.UnifiedSearchResultItem
import com.lin0721.linmusic.core.platform.repository.UnifiedSearchSuggestion
import com.lin0721.linmusic.core.platform.repository.UnifiedSearchType
import com.lin0721.linmusic.core.player.PlaybackController
import com.lin0721.linmusic.core.playlistexternal.ExternalSongLikes
import com.lin0721.linmusic.core.playlistexternal.PlaylistExternalTrackStore
import com.lin0721.linmusic.core.songlike.LoadLikedSongIdsUseCase
import com.lin0721.linmusic.core.songlike.SongLikeRepository
import com.lin0721.linmusic.core.source.MusicPlatform
import com.lin0721.linmusic.core.source.SourcePreferences
import com.lin0721.linmusic.core.playlistmutation.PlaylistMutationBus
import com.lin0721.linmusic.feature.playlist.domain.FakeUserPlaylistRepository
import com.lin0721.linmusic.feature.playlist.data.PlaylistRepository
import com.lin0721.linmusic.feature.playlist.domain.CreatePlaylistAndAddSongUseCase
import com.lin0721.linmusic.feature.playlist.domain.SongCollectDelegate
import com.lin0721.linmusic.feature.search.data.SearchHistoryPreferences
import com.lin0721.linmusic.feature.search.data.SearchRepository
import com.lin0721.linmusic.feature.search.domain.HotSearch
import com.lin0721.linmusic.feature.search.domain.PlaylistCategoryPage
import com.lin0721.linmusic.feature.search.domain.PlaylistTag
import com.lin0721.linmusic.feature.search.domain.SearchPageResult
import com.lin0721.linmusic.feature.search.domain.SearchResultItem
import com.lin0721.linmusic.feature.search.domain.SearchSuggestion
import com.lin0721.linmusic.feature.search.domain.SearchType
import com.lin0721.linmusic.feature.search.ui.PlatformSearchType
import com.lin0721.linmusic.feature.search.ui.SearchResultsUiState
import com.lin0721.linmusic.feature.search.ui.SearchViewModel
import java.lang.reflect.Proxy
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Before
import org.junit.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

@OptIn(ExperimentalCoroutinesApi::class)
class PlatformHomeAndSearchTest {
    private val dispatcher = StandardTestDispatcher()

    @Before
    fun setUp() {
        Dispatchers.setMain(dispatcher)
    }

    @After
    fun tearDown() {
        Dispatchers.resetMain()
    }

    @Test
    fun `QQ 能力矩阵隐藏云盘、关注歌手新作品与播客`() {
        val qq = PlatformCapabilities.of(MusicPlatform.QQ)
        assertFalse(qq.supportsCloudDisk)
        assertFalse(qq.supportsFollowNewWorks)
        assertFalse(qq.supportsPodcast)
        assertTrue(qq.supportsDailyRecommend)
        assertTrue(qq.supportsPersonalFm)
        assertTrue(qq.supportsSearch)
    }

    @Test
    fun `搜索历史作用域兼容酷狗旧键并支持 QQ 账号隔离`() = runTest(dispatcher) {
        val store = InMemoryPrefsDataStore()
        val userPrefs = UserPreferences(store)
        val history = SearchHistoryPreferences(store, userPrefs)

        store.edit {
            it[stringPreferencesKey("search_history_kugou_kg1")] = """["旧酷狗词"]"""
        }
        val kugouAcc = StoredAccount(
            uid = 0L,
            platform = MusicPlatform.KUGOU,
            platformUid = "kg1",
            nickname = "酷狗用户"
        )
        val qqAcc = StoredAccount(
            uid = 0L,
            platform = MusicPlatform.QQ,
            platformUid = "qq9",
            nickname = "QQ用户"
        )
        userPrefs.upsertPlatformAccount(kugouAcc)
        userPrefs.setCurrentPlatform(MusicPlatform.KUGOU)
        assertEquals(listOf("旧酷狗词"), history.history.first())

        userPrefs.upsertPlatformAccount(qqAcc)
        userPrefs.setCurrentPlatform(MusicPlatform.QQ)
        assertEquals(emptyList(), history.history.first())
        history.addKeyword("稻香")
        assertEquals(listOf("稻香"), history.history.first())

        val rawPrefs = store.data.first()
        assertEquals("""["稻香"]""", rawPrefs[stringPreferencesKey("search_history_qq_qq9")])
        assertEquals("""["旧酷狗词"]""", rawPrefs[stringPreferencesKey("search_history_kugou_kg1")])

        userPrefs.setCurrentPlatform(MusicPlatform.KUGOU)
        assertEquals(listOf("旧酷狗词"), history.history.first())
    }

    @Test
    fun `QQ 开启与关闭时平台列表及选中平台回退正确`() = runTest(dispatcher) {
        val store = InMemoryPrefsDataStore()
        val userPrefs = UserPreferences(store)
        val qqEnabled = MutableStateFlow(true)
        val enablement = PlatformEnablement(
            checker = { platform -> if (platform == MusicPlatform.QQ) qqEnabled.value else true },
            observer = { platform -> if (platform == MusicPlatform.QQ) qqEnabled else flowOf(true) }
        )
        val vm = createSearchViewModel(store, userPrefs, enablement)
        advanceUntilIdle()

        assertTrue(MusicPlatform.QQ in vm.searchPlatforms.value)
        assertTrue(MusicPlatform.KUGOU in vm.searchPlatforms.value)

        vm.selectPlatform(MusicPlatform.QQ)
        advanceUntilIdle()
        assertEquals(MusicPlatform.QQ, vm.selectedPlatform.value)

        qqEnabled.value = false
        advanceUntilIdle()
        assertFalse(MusicPlatform.QQ in vm.searchPlatforms.value)
        assertEquals(MusicPlatform.NETEASE, vm.selectedPlatform.value)
    }

    @Test
    fun `QQ 与酷狗搜索类型与结果状态互不影响`() = runTest(dispatcher) {
        val store = InMemoryPrefsDataStore()
        val userPrefs = UserPreferences(store)
        val vm = createSearchViewModel(store, userPrefs, PlatformEnablement.AlwaysEnabled)
        advanceUntilIdle()

        vm.selectPlatform(MusicPlatform.KUGOU)
        vm.selectPlatformType(MusicPlatform.KUGOU, PlatformSearchType.ALBUM)
        vm.searchWithKeyword("周杰伦")
        advanceUntilIdle()

        vm.selectPlatform(MusicPlatform.QQ)
        assertEquals(PlatformSearchType.SONG, vm.selectedTypeOf(MusicPlatform.QQ).value)
        assertEquals(PlatformSearchType.ALBUM, vm.selectedTypeOf(MusicPlatform.KUGOU).value)
        advanceUntilIdle()

        val kugouAlbumState = vm.resultsByTypeOf(MusicPlatform.KUGOU).getValue(PlatformSearchType.ALBUM).value
        val qqSongState = vm.resultsByTypeOf(MusicPlatform.QQ).getValue(PlatformSearchType.SONG).value
        assertTrue(kugouAlbumState is SearchResultsUiState.Success)
        assertTrue(qqSongState is SearchResultsUiState.Success)
        val kugouItem = kugouAlbumState.items.single() as SearchResultItem.SongItem
        val qqItem = qqSongState.items.single() as SearchResultItem.SongItem
        assertEquals("kugou-ALBUM-周杰伦", kugouItem.track.name)
        assertEquals("qq-SONG-周杰伦", qqItem.track.name)
    }

    private fun createSearchViewModel(
        store: InMemoryPrefsDataStore,
        userPrefs: UserPreferences,
        enablement: PlatformEnablement
    ): SearchViewModel {
        val searchRepo = object : SearchRepository {
            override fun getDefaultSearchKeyword() = flowOf(Result.success(""))
            override fun getHotSearches() = flowOf(Result.success(emptyList<HotSearch>()))
            override fun getPlaylistTags() = flowOf(Result.success(emptyList<PlaylistTag>()))
            override fun getPlaylistsByCategory(category: String, cursor: Long, limit: Int) =
                flowOf(Result.success(PlaylistCategoryPage(emptyList(), false, 0L, 0)))
            override fun search(keyword: String, type: SearchType, offset: Int, limit: Int) =
                flowOf(Result.success(SearchPageResult(emptyList(), 0, false, 0)))
            override fun getSuggestions(keyword: String) =
                flowOf(Result.success(emptyList<SearchSuggestion>()))
        }
        val platformRepo = object : PlatformSearchRepository {
            override fun search(
                platform: MusicPlatform,
                keyword: String,
                type: UnifiedSearchType,
                offset: Int,
                limit: Int
            ): Flow<Result<UnifiedSearchPageResult>> {
                val trackId = if (platform == MusicPlatform.QQ) {
                    TrackId.qq("mid_${type.name}")
                } else {
                    TrackId.kugou("hash_${type.name}")
                }
                val item = UnifiedSearchResultItem.SongItem(
                    UnifiedTrack(id = trackId, name = "${platform.name.lowercase()}-${type.name}-$keyword")
                )
                return flowOf(
                    Result.success(
                        UnifiedSearchPageResult(
                            platform = platform,
                            items = listOf(item),
                            totalCount = 1,
                            hasMore = false,
                            rawFetchedCount = 1
                        )
                    )
                )
            }

            override fun getHotSearches(platform: MusicPlatform) =
                flowOf(Result.success(listOf(UnifiedHotSearch(platform, "${platform.name}热搜"))))

            override fun getSuggestions(platform: MusicPlatform, keyword: String) =
                flowOf(Result.success(emptyList<UnifiedSearchSuggestion>()))

            override fun getDefaultSearchKeyword(platform: MusicPlatform) = flowOf(Result.success(""))
        }
        val router = PlatformSearchRouter(
            repositories = mapOf(
                MusicPlatform.KUGOU to platformRepo,
                MusicPlatform.QQ to platformRepo
            ),
            enablement = enablement
        )
        val likeRepo = noOpProxy<SongLikeRepository>()
        val playlistRepo = noOpProxy<PlaylistRepository>()
        val player = noOpProxy<PlaybackController>()
        val resourceProvider = object : ResourceProvider() {
            override fun getString(key: AppString): String = ""
        }
        val externalStore = PlaylistExternalTrackStore(store)
        return SearchViewModel(
            repository = searchRepo,
            historyPreferences = SearchHistoryPreferences(store, userPrefs),
            playerManager = player,
            userPreferences = userPrefs,
            resourceProvider = resourceProvider,
            songCollectDelegate = SongCollectDelegate(
                userPlaylistRepository = FakeUserPlaylistRepository(),
                playlistRepository = playlistRepo,
                songLikeRepository = likeRepo,
                createPlaylistAndAddSongUseCase = CreatePlaylistAndAddSongUseCase(
                    noOpProxy(), playlistRepo, PlaylistMutationBus()
                ),
                userPreferences = userPrefs,
                resourceProvider = resourceProvider,
                externalStore = externalStore,
                externalSongLikes = ExternalSongLikes(externalStore, userPrefs) { emptyList() }
            ),
            loadLikedSongIdsUseCase = LoadLikedSongIdsUseCase(userPrefs, likeRepo),
            songLikeRepository = likeRepo,
            syncProfileAfterLoginUseCase = SyncProfileAfterLoginUseCase(userPrefs, FakeAuthRepository()),
            sourcePreferences = SourcePreferences(store),
            platformSearchRouter = router,
            platformEnablement = enablement
        )
    }

    private inline fun <reified T : Any> noOpProxy(): T {
        val stateCache = HashMap<String, MutableStateFlow<Any?>>()
        return Proxy.newProxyInstance(
            T::class.java.classLoader,
            arrayOf(T::class.java)
        ) { _, method, _ ->
            when (method.name) {
                "equals" -> false
                "hashCode" -> 0
                "toString" -> "NoOp(${T::class.java.simpleName})"
                else -> when {
                    method.returnType == MutableStateFlow::class.java ||
                        method.returnType == StateFlow::class.java ->
                        stateCache.getOrPut(method.name) {
                            MutableStateFlow(
                                when {
                                    method.name.contains("Ids") || method.name.contains("Set") -> emptySet<Any>()
                                    method.name.contains("Map") -> emptyMap<Any, Any>()
                                    else -> null
                                }
                            )
                        }
                    method.returnType == Flow::class.java -> flowOf(Unit)
                    method.returnType == Boolean::class.javaPrimitiveType -> false
                    method.returnType == Int::class.javaPrimitiveType -> 0
                    method.returnType == Long::class.javaPrimitiveType -> 0L
                    else -> null
                }
            }
        } as T
    }
}

private class InMemoryPrefsDataStore : DataStore<Preferences> {
    private val state = MutableStateFlow(emptyPreferences())
    override val data: Flow<Preferences> = state
    override suspend fun updateData(transform: suspend (t: Preferences) -> Preferences): Preferences {
        val next = transform(state.value)
        state.value = next
        return next
    }
}
