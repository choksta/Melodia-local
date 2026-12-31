package com.lin0721.linmusic.feature.music.ui

import com.lin0721.linmusic.core.auth.StoredAccount
import com.lin0721.linmusic.core.auth.UserPreferences
import com.lin0721.linmusic.core.i18n.EnHomeStrings
import com.lin0721.linmusic.core.i18n.ZhCnHomeStrings
import com.lin0721.linmusic.core.platform.AlbumId
import com.lin0721.linmusic.core.platform.TrackId
import com.lin0721.linmusic.core.platform.UnifiedAlbum
import com.lin0721.linmusic.core.platform.UnifiedArtist
import com.lin0721.linmusic.core.platform.UnifiedTrack
import com.lin0721.linmusic.core.platform.repository.MusicRegion
import com.lin0721.linmusic.core.platform.repository.PlatformAlbumRepository
import com.lin0721.linmusic.core.platform.repository.PlatformDiscoverRepository
import com.lin0721.linmusic.core.platform.repository.UnifiedAlbumDetail
import com.lin0721.linmusic.core.platform.repository.UnifiedDailySong
import com.lin0721.linmusic.core.platform.repository.UnifiedDiscoverFeed
import com.lin0721.linmusic.core.platform.repository.UnifiedDiscoverPlaylistPage
import com.lin0721.linmusic.core.platform.repository.UnifiedNewAlbumsPage
import com.lin0721.linmusic.core.platform.repository.UnifiedNewSong
import com.lin0721.linmusic.core.platform.repository.UnifiedNewSongsPage
import com.lin0721.linmusic.core.platform.repository.UnifiedRank
import com.lin0721.linmusic.core.platform.repository.UnifiedRankTracksPage
import com.lin0721.linmusic.core.platform.repository.UnifiedStyleRecommend
import com.lin0721.linmusic.core.platform.repository.UnifiedStyleTag
import com.lin0721.linmusic.core.platform.repository.UnifiedStyleTagGroup
import com.lin0721.linmusic.core.player.PersonalFmMode
import com.lin0721.linmusic.core.source.MusicPlatform
import com.lin0721.linmusic.feature.podcast.ui.FakePlaybackController
import com.lin0721.linmusic.feature.podcast.ui.InMemoryPreferencesStore
import com.lin0721.linmusic.feature.podcast.ui.testResourceProvider
import java.time.LocalDate
import java.time.ZoneOffset
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class PlatformHomeViewModelsTest {

    @Before
    fun setUp() {
        Dispatchers.setMain(UnconfinedTestDispatcher())
    }

    @After
    fun tearDown() {
        Dispatchers.resetMain()
    }

    private fun testTrack(platform: MusicPlatform, id: String, name: String = "歌$id") = UnifiedTrack(
        id = TrackId.of(platform, id),
        name = name,
        artists = listOf(UnifiedArtist(name = "歌手"))
    )

    private fun testAlbum(platform: MusicPlatform, id: String, day: LocalDate) = UnifiedAlbum(
        id = AlbumId.of(platform, id),
        name = "专辑$id",
        artists = listOf(UnifiedArtist(name = "歌手")),
        publishTimeMs = day.atStartOfDay().toInstant(ZoneOffset.ofHours(8)).toEpochMilli()
    )

    private fun testRank(platform: MusicPlatform, id: Long, groupId: Int, groupName: String = "") = UnifiedRank(
        platform = platform,
        id = id.toString(),
        rawRankId = id,
        name = "榜$id",
        coverUrl = "",
        groupId = groupId,
        groupName = groupName
    )

    private class FakeDiscoverRepo : PlatformDiscoverRepository {
        var rankListLoader: suspend () -> Result<List<UnifiedRank>> = { Result.success(emptyList()) }
        var rankDetailLoader: suspend (UnifiedRank) -> Result<UnifiedRankTracksPage> =
            { Result.success(UnifiedRankTracksPage(rank = it, tracks = emptyList())) }
        var styleLoader: suspend (String) -> Result<UnifiedStyleRecommend> =
            { Result.success(UnifiedStyleRecommend()) }
        var newSongsLoader: suspend (MusicRegion, Int) -> Result<UnifiedNewSongsPage> =
            { _, p -> Result.success(UnifiedNewSongsPage(page = p)) }
        var newAlbumsLoader: suspend (MusicRegion?, Int) -> Result<UnifiedNewAlbumsPage> =
            { _, p -> Result.success(UnifiedNewAlbumsPage(page = p)) }

        var rankListCalls = 0
        val rankDetailCalls = mutableListOf<Long>()
        val styleCalls = mutableListOf<String>()
        val newSongCalls = mutableListOf<Pair<MusicRegion, Int>>()
        val newAlbumCalls = mutableListOf<Pair<MusicRegion?, Int>>()

        override fun getDailyRecommendSongs(platform: MusicPlatform): Flow<Result<List<UnifiedDailySong>>> =
            flowOf(Result.success(emptyList()))

        override fun getPersonalFmSongs(platform: MusicPlatform, mode: PersonalFmMode): Flow<Result<List<UnifiedTrack>>> =
            flowOf(Result.success(emptyList()))

        override fun trashFmSong(platform: MusicPlatform, track: UnifiedTrack, playedSeconds: Long): Flow<Result<Unit>> =
            flowOf(Result.success(Unit))

        override fun getRecommendedPlaylists(
            platform: MusicPlatform,
            page: Int,
            pageSize: Int
        ): Flow<Result<UnifiedDiscoverPlaylistPage>> = flowOf(Result.success(UnifiedDiscoverPlaylistPage(emptyList())))

        override fun getRankList(platform: MusicPlatform): Flow<Result<List<UnifiedRank>>> = flow {
            rankListCalls++
            emit(rankListLoader())
        }

        override fun getRankTracks(rank: UnifiedRank, page: Int, pageSize: Int, query: com.lin0721.linmusic.core.platform.repository.UnifiedRankQuery): Flow<Result<UnifiedRankTracksPage>> = flow {
            rankDetailCalls += rank.rawRankId
            emit(rankDetailLoader(rank))
        }

        override fun getDiscoverFeed(platform: MusicPlatform, refresh: Boolean): Flow<Result<UnifiedDiscoverFeed>> =
            flowOf(Result.success(UnifiedDiscoverFeed(platform)))

        override fun getStyleRecommend(platform: MusicPlatform, tagId: String): Flow<Result<UnifiedStyleRecommend>> = flow {
            styleCalls += tagId
            emit(styleLoader(tagId))
        }

        override fun getNewSongs(platform: MusicPlatform, region: MusicRegion, page: Int): Flow<Result<UnifiedNewSongsPage>> = flow {
            newSongCalls += region to page
            emit(newSongsLoader(region, page))
        }

        override fun getNewAlbums(platform: MusicPlatform, region: MusicRegion?, page: Int): Flow<Result<UnifiedNewAlbumsPage>> = flow {
            newAlbumCalls += region to page
            emit(newAlbumsLoader(region, page))
        }
    }

    private class FakeAlbumRepo : PlatformAlbumRepository {
        override fun getAlbumDetail(albumId: AlbumId): Flow<Result<UnifiedAlbumDetail>> = flowOf(
            Result.success(
                UnifiedAlbumDetail(
                    id = albumId,
                    name = "专辑",
                    tracks = listOf(testTrackStatic(albumId.platform, "t1"))
                )
            )
        )

        override fun getAlbumSongs(albumId: AlbumId, offset: Int, limit: Int): Flow<Result<List<UnifiedTrack>>> =
            flowOf(Result.success(listOf(testTrackStatic(albumId.platform, "t1"))))

        override fun subscribeAlbum(albumId: AlbumId, subscribe: Boolean): Flow<Result<Unit>> =
            flowOf(Result.success(Unit))
    }

    @Test
    fun `PlatformRankViewModel 懒加载与酷狗固定分组顺序`() = runTest {
        val repo = FakeDiscoverRepo().apply {
            rankListLoader = {
                Result.success(
                    listOf(
                        testRank(MusicPlatform.KUGOU, 4, 4),
                        testRank(MusicPlatform.KUGOU, 2, 2),
                        testRank(MusicPlatform.KUGOU, 5, 5),
                        testRank(MusicPlatform.KUGOU, 99, 0),
                        testRank(MusicPlatform.KUGOU, 3, 3)
                    )
                )
            }
        }
        val vm = PlatformRankViewModel(
            discoverRepository = repo,
            playbackController = FakePlaybackController(),
            userPreferences = UserPreferences(InMemoryPreferencesStore()),
            resourceProvider = testResourceProvider,
            platform = MusicPlatform.KUGOU
        )
        assertEquals(0, repo.rankListCalls)
        vm.loadIfNeeded()
        vm.loadIfNeeded()
        assertEquals(1, repo.rankListCalls)

        val state = vm.uiState.value as PlatformRankUiState.Success
        assertNull(state.featured)
        assertEquals(listOf(1, 5, 2, 3, 4), state.groups.map { it.key })
        assertEquals(99L, state.groups.first().ranks.first().rawRankId)
        assertEquals("热门", state.groups.first().title(ZhCnHomeStrings))
        assertEquals("Hot", state.groups.first().title(EnHomeStrings))
    }

    @Test
    fun `PlatformRankViewModel QQ 巅峰榜快速切换只保留最后一次且支持失败重试与关闭`() = runTest {
        val deferred1 = CompletableDeferred<Result<UnifiedRankTracksPage>>()
        val deferred2 = CompletableDeferred<Result<UnifiedRankTracksPage>>()
        val rank62 = testRank(MusicPlatform.QQ, 62, 0, "巅峰榜")
        val rank26 = testRank(MusicPlatform.QQ, 26, 0, "巅峰榜")
        val rank27 = testRank(MusicPlatform.QQ, 27, 0, "巅峰榜")
        val enabled = MutableStateFlow(true)
        val repo = FakeDiscoverRepo().apply {
            rankListLoader = {
                Result.success(listOf(rank62, rank26, rank27, testRank(MusicPlatform.QQ, 10, 1, "地区榜")))
            }
            rankDetailLoader = { rank ->
                when (rank.rawRankId) {
                    62L -> deferred1.await()
                    26L -> deferred2.await()
                    27L -> Result.failure(IllegalStateException("详情失败"))
                    else -> Result.success(UnifiedRankTracksPage(rank, emptyList()))
                }
            }
        }
        val vm = PlatformRankViewModel(
            discoverRepository = repo,
            playbackController = FakePlaybackController(),
            userPreferences = UserPreferences(InMemoryPreferencesStore()),
            resourceProvider = testResourceProvider,
            platform = MusicPlatform.QQ,
            platformEnabledFlow = enabled
        )
        vm.loadIfNeeded()
        vm.selectFeatured(26L)
        deferred2.complete(Result.success(UnifiedRankTracksPage(rank26, listOf(testTrack(MusicPlatform.QQ, "m26")))))
        deferred1.complete(Result.success(UnifiedRankTracksPage(rank62, listOf(testTrack(MusicPlatform.QQ, "m62")))))

        val afterSwitch = vm.uiState.value as PlatformRankUiState.Success
        assertEquals(26L, afterSwitch.featured?.selectedRankId)
        val detailSuccess = afterSwitch.featured?.detail as PlatformRankDetailState.Success
        assertEquals("m26", detailSuccess.page.tracks.first().id.rawId)
        assertEquals(listOf(1), afterSwitch.groups.map { it.key })

        // 切换到失败的榜单再重试
        vm.selectFeatured(27L)
        val failedState = vm.uiState.value as PlatformRankUiState.Success
        assertTrue(failedState.featured?.detail is PlatformRankDetailState.Error)
        repo.rankDetailLoader = { Result.success(UnifiedRankTracksPage(it, listOf(testTrack(MusicPlatform.QQ, "m27")))) }
        vm.retryFeatured()
        val retriedState = vm.uiState.value as PlatformRankUiState.Success
        assertEquals("m27", (retriedState.featured?.detail as PlatformRankDetailState.Success).page.tracks.first().id.rawId)

        enabled.value = false
        assertTrue(vm.uiState.value is PlatformRankUiState.Disabled)
    }

    @Test
    fun `PlatformRankViewModel 下拉刷新保留内容与选中榜单，失败只提示`() = runTest {
        val ranks = listOf(testRank(MusicPlatform.QQ, 62, 0, "巅峰榜"), testRank(MusicPlatform.QQ, 26, 0, "巅峰榜"), testRank(MusicPlatform.QQ, 10, 1, "地区榜"))
        var version = 1
        val pending = CompletableDeferred<Unit>()
        val repo = FakeDiscoverRepo().apply {
            rankListLoader = { Result.success(ranks) }
            rankDetailLoader = { rank ->
                Result.success(UnifiedRankTracksPage(rank, listOf(testTrack(MusicPlatform.QQ, "${rank.rawRankId}v$version"))))
            }
        }
        val vm = PlatformRankViewModel(
            discoverRepository = repo,
            playbackController = FakePlaybackController(),
            userPreferences = UserPreferences(InMemoryPreferencesStore()),
            resourceProvider = testResourceProvider,
            platform = MusicPlatform.QQ
        )
        vm.loadIfNeeded()
        vm.selectFeatured(26L)

        version = 2
        repo.rankListLoader = { pending.await(); Result.success(ranks) }
        vm.refresh()
        assertTrue(vm.isRefreshing.value)
        assertTrue(vm.uiState.value is PlatformRankUiState.Success)
        pending.complete(Unit)
        assertFalse(vm.isRefreshing.value)
        val refreshed = (vm.uiState.value as PlatformRankUiState.Success).featured!!
        assertEquals(26L, refreshed.selectedRankId)
        assertEquals("26v2", (refreshed.detail as PlatformRankDetailState.Success).page.tracks.first().id.rawId)

        repo.rankListLoader = { Result.failure(IllegalStateException("断网")) }
        val messages = mutableListOf<String>()
        val collecting = launch(Dispatchers.Main) { vm.toastEvent.collect { messages += it } }
        vm.refresh()
        collecting.cancel()
        assertEquals(1, messages.size)
        assertFalse(vm.isRefreshing.value)
        assertTrue(vm.uiState.value is PlatformRankUiState.Success)
    }

    @Test
    fun `PlatformNewReleaseViewModel 下拉刷新只替换成功的一块并保留地区`() = runTest {
        val today = LocalDate.of(2026, 12, 27)
        var version = 1
        val repo = FakeDiscoverRepo().apply {
            newSongsLoader = { region, _ ->
                Result.success(UnifiedNewSongsPage(listOf(UnifiedNewSong(testTrack(MusicPlatform.QQ, "${region.name}v$version")))))
            }
            newAlbumsLoader = { _, _ -> Result.success(UnifiedNewAlbumsPage(listOf(testAlbum(MusicPlatform.QQ, "a$version", today)))) }
        }
        val vm = PlatformNewReleaseViewModel(
            discoverRepository = repo,
            albumRepository = FakeAlbumRepo(),
            playbackController = FakePlaybackController(),
            userPreferences = UserPreferences(InMemoryPreferencesStore()),
            resourceProvider = testResourceProvider,
            platform = MusicPlatform.QQ
        )
        vm.loadIfNeeded()
        vm.selectSongRegion(MusicRegion.JAPAN)

        version = 2
        repo.newAlbumsLoader = { _, _ -> Result.failure(IllegalStateException("新碟失败")) }
        vm.refresh()
        val state = vm.uiState.value as PlatformNewReleaseUiState.Success
        assertEquals(MusicRegion.JAPAN, state.selectedSongRegion)
        assertEquals("JAPANv2", (state.songs as PlatformNewSongsSectionState.Success).songs.first().track.id.rawId)
        assertEquals("a1", (state.albums as PlatformNewAlbumsSectionState.Success).albums.first().id?.rawId)
        assertFalse(vm.isRefreshing.value)

        // 其他地区的旧缓存作废，切过去重新请求
        vm.selectSongRegion(MusicRegion.LATEST)
        assertEquals("LATESTv2", ((vm.uiState.value as PlatformNewReleaseUiState.Success).songs as PlatformNewSongsSectionState.Success).songs.first().track.id.rawId)
    }

    @Test
    fun `PlatformNewReleaseViewModel 局部失败独立且酷狗翻页去重`() = runTest {
        val repo = FakeDiscoverRepo().apply {
            newSongsLoader = { _, page ->
                if (page == 1) {
                    Result.success(
                        UnifiedNewSongsPage(
                            songs = listOf(UnifiedNewSong(testTrack(MusicPlatform.KUGOU, "h1"))),
                            page = 1,
                            hasMore = true
                        )
                    )
                } else {
                    Result.success(
                        UnifiedNewSongsPage(
                            songs = listOf(
                                UnifiedNewSong(testTrack(MusicPlatform.KUGOU, "h1")),
                                UnifiedNewSong(testTrack(MusicPlatform.KUGOU, "h2"))
                            ),
                            page = 2,
                            hasMore = false
                        )
                    )
                }
            }
            newAlbumsLoader = { _, _ -> Result.failure(IllegalStateException("新碟失败")) }
        }
        val vm = PlatformNewReleaseViewModel(
            discoverRepository = repo,
            albumRepository = FakeAlbumRepo(),
            playbackController = FakePlaybackController(),
            userPreferences = UserPreferences(InMemoryPreferencesStore()),
            resourceProvider = testResourceProvider,
            platform = MusicPlatform.KUGOU
        )
        vm.loadIfNeeded()
        val initial = vm.uiState.value as PlatformNewReleaseUiState.Success
        assertTrue(initial.albums is PlatformNewAlbumsSectionState.Error)
        assertTrue(initial.songs is PlatformNewSongsSectionState.Success)

        vm.loadMoreSongs()
        val afterMore = vm.uiState.value as PlatformNewReleaseUiState.Success
        val songs = afterMore.songs as PlatformNewSongsSectionState.Success
        assertEquals(listOf("h1", "h2"), songs.songs.map { it.track.id.rawId })
        assertFalse(songs.hasMore)
    }

    @Test
    fun `PlatformNewReleaseViewModel QQ 新碟按日分组最多保留 5 天且缓存地区`() = runTest {
        val today = LocalDate.of(2026, 12, 27)
        val albums = (0L..6L).map { offset ->
            testAlbum(MusicPlatform.QQ, "a$offset", today.minusDays(offset))
        }
        val repo = FakeDiscoverRepo().apply {
            newSongsLoader = { region, _ ->
                Result.success(UnifiedNewSongsPage(listOf(UnifiedNewSong(testTrack(MusicPlatform.QQ, region.name)))))
            }
            newAlbumsLoader = { _, _ ->
                Result.success(UnifiedNewAlbumsPage(albums = albums, page = 1, hasMore = false))
            }
        }
        val vm = PlatformNewReleaseViewModel(
            discoverRepository = repo,
            albumRepository = FakeAlbumRepo(),
            playbackController = FakePlaybackController(),
            userPreferences = UserPreferences(InMemoryPreferencesStore()),
            resourceProvider = testResourceProvider,
            platform = MusicPlatform.QQ
        )
        vm.loadIfNeeded()
        val state = vm.uiState.value as PlatformNewReleaseUiState.Success
        val albumSec = state.albums as PlatformNewAlbumsSectionState.Success
        assertEquals(5, albumSec.days.size)
        assertEquals("2026-12-27", albumSec.days.first().date)
        assertEquals("2026-12-23", albumSec.days.last().date)

        // 切换地区再切回，已有数据不重复请求
        vm.selectAlbumRegion(MusicRegion.MAINLAND)
        vm.selectAlbumRegion(null)
        assertEquals(1, repo.newAlbumCalls.count { it.first == null })
    }

    @Test
    fun `PlatformNewReleaseViewModel QQ 地区为空或失败时仍可切回`() = runTest {
        val today = LocalDate.of(2026, 12, 27)
        val pending = CompletableDeferred<Result<UnifiedNewSongsPage>>()
        val repo = FakeDiscoverRepo().apply {
            newSongsLoader = { region, _ ->
                when (region) {
                    MusicRegion.JAPAN -> pending.await()
                    MusicRegion.KOREA -> Result.success(UnifiedNewSongsPage())
                    else -> Result.success(UnifiedNewSongsPage(listOf(UnifiedNewSong(testTrack(MusicPlatform.QQ, region.name)))))
                }
            }
            newAlbumsLoader = { region, _ ->
                if (region == MusicRegion.WESTERN) {
                    Result.failure(IllegalStateException("欧美失败"))
                } else {
                    Result.success(UnifiedNewAlbumsPage(albums = listOf(testAlbum(MusicPlatform.QQ, "a", today))))
                }
            }
        }
        val vm = PlatformNewReleaseViewModel(
            discoverRepository = repo,
            albumRepository = FakeAlbumRepo(),
            playbackController = FakePlaybackController(),
            userPreferences = UserPreferences(InMemoryPreferencesStore()),
            resourceProvider = testResourceProvider,
            platform = MusicPlatform.QQ
        )
        vm.loadIfNeeded()

        vm.selectSongRegion(MusicRegion.JAPAN)
        vm.selectAlbumRegion(MusicRegion.WESTERN)
        val switching = vm.uiState.value as PlatformNewReleaseUiState.Success
        assertTrue(switching.songs is PlatformNewSongsSectionState.Loading)
        assertTrue(switching.albums is PlatformNewAlbumsSectionState.Error)
        assertEquals(MusicRegion.JAPAN, switching.selectedSongRegion)
        assertEquals(6, switching.songRegions.size)
        assertEquals(MusicRegion.WESTERN, switching.selectedAlbumRegion)
        assertEquals(5, switching.albumRegions.size)

        vm.selectSongRegion(MusicRegion.KOREA)
        pending.complete(Result.success(UnifiedNewSongsPage(listOf(UnifiedNewSong(testTrack(MusicPlatform.QQ, "late"))))))
        val empty = vm.uiState.value as PlatformNewReleaseUiState.Success
        assertTrue(empty.songs is PlatformNewSongsSectionState.Empty)
        assertEquals(MusicRegion.KOREA, empty.selectedSongRegion)

        vm.selectSongRegion(MusicRegion.LATEST)
        vm.selectSongRegion(MusicRegion.KOREA)
        assertTrue((vm.uiState.value as PlatformNewReleaseUiState.Success).songs is PlatformNewSongsSectionState.Empty)
        assertEquals(1, repo.newSongCalls.count { it.first == MusicRegion.KOREA })
    }

    @Test
    fun `PlatformNewReleaseViewModel 首屏两块都失败时整页报错并可重试`() = runTest {
        val repo = FakeDiscoverRepo().apply {
            newSongsLoader = { _, _ -> Result.failure(IllegalStateException("新歌失败")) }
            newAlbumsLoader = { _, _ -> Result.failure(IllegalStateException("新碟失败")) }
        }
        val vm = PlatformNewReleaseViewModel(
            discoverRepository = repo,
            albumRepository = FakeAlbumRepo(),
            playbackController = FakePlaybackController(),
            userPreferences = UserPreferences(InMemoryPreferencesStore()),
            resourceProvider = testResourceProvider,
            platform = MusicPlatform.KUGOU
        )
        vm.loadIfNeeded()
        assertTrue(vm.uiState.value is PlatformNewReleaseUiState.Error)

        repo.newSongsLoader = { _, _ ->
            Result.success(UnifiedNewSongsPage(listOf(UnifiedNewSong(testTrack(MusicPlatform.KUGOU, "h1")))))
        }
        vm.load()
        assertTrue(vm.uiState.value is PlatformNewReleaseUiState.Success)
    }

    @Test
    fun `PlatformStyleRecommendViewModel 标签失败不报错，同日缓存且跨日清空`() = runTest {
        var today = LocalDate.of(2026, 12, 27)
        val enabled = MutableStateFlow(true)
        val repo = FakeDiscoverRepo().apply {
            styleLoader = { tagId ->
                if (tagId.isEmpty()) {
                    Result.failure(IllegalStateException("标签失败"))
                } else {
                    Result.success(
                        UnifiedStyleRecommend(
                            title = tagId,
                            tagId = tagId,
                            tracks = listOf(testTrack(MusicPlatform.KUGOU, tagId)),
                            tagGroups = listOf(UnifiedStyleTagGroup("风格", listOf(UnifiedStyleTag("S14", "华语流行"))))
                        )
                    )
                }
            }
        }
        val vm = PlatformStyleRecommendViewModel(
            discoverRepository = repo,
            playbackController = FakePlaybackController(),
            userPreferences = UserPreferences(InMemoryPreferencesStore()),
            resourceProvider = testResourceProvider,
            platform = MusicPlatform.KUGOU,
            platformEnabledFlow = enabled,
            todayProvider = { today }
        )
        vm.loadIfNeeded()
        val afterFail = vm.uiState.value as PlatformStyleRecommendUiState.Success
        assertTrue(afterFail.tags.isEmpty())
        assertTrue(afterFail.songsState is PlatformStyleSongsState.Idle)
        vm.loadIfNeeded()
        assertEquals(2, repo.styleCalls.count { it.isEmpty() })

        vm.select("S14")
        vm.select(null)
        vm.select("S14")
        assertEquals(1, repo.styleCalls.count { it == "S14" })

        today = today.plusDays(1)
        vm.select("S14")
        assertEquals(2, repo.styleCalls.count { it == "S14" })

        enabled.value = false
        assertTrue(vm.uiState.value is PlatformStyleRecommendUiState.Disabled)
    }

    @Test
    fun `PlatformStyleRecommendViewModel 切换账号后回到今天为你并重取歌曲`() = runTest {
        val prefs = UserPreferences(InMemoryPreferencesStore())
        fun account(uid: Long) = StoredAccount(uid, "账号$uid", platform = MusicPlatform.KUGOU, platformUid = "$uid")
        prefs.upsertPlatformAccount(account(1L), activate = true)
        val repo = FakeDiscoverRepo().apply {
            styleLoader = { tagId ->
                Result.success(
                    UnifiedStyleRecommend(
                        title = tagId,
                        tagId = tagId.ifEmpty { "S14" },
                        tracks = listOf(testTrack(MusicPlatform.KUGOU, "t$tagId")),
                        tagGroups = listOf(UnifiedStyleTagGroup("风格", listOf(UnifiedStyleTag("S14", "华语流行"), UnifiedStyleTag("S2", "国风"))))
                    )
                )
            }
        }
        val vm = PlatformStyleRecommendViewModel(
            discoverRepository = repo,
            playbackController = FakePlaybackController(),
            userPreferences = prefs,
            resourceProvider = testResourceProvider,
            platform = MusicPlatform.KUGOU
        )
        vm.loadIfNeeded()
        vm.select("S14")
        assertEquals(0, repo.styleCalls.count { it == "S14" })
        vm.select("S2")

        prefs.upsertPlatformAccount(account(2L), activate = true)
        val switched = vm.uiState.value as PlatformStyleRecommendUiState.Success
        assertNull(switched.selectedTagId)
        assertTrue(switched.songsState is PlatformStyleSongsState.Idle)
        vm.select("S2")
        assertEquals(2, repo.styleCalls.count { it == "S2" })
    }

    companion object {
        private fun testTrackStatic(platform: MusicPlatform, id: String) = UnifiedTrack(
            id = TrackId.of(platform, id),
            name = "歌$id",
            artists = listOf(UnifiedArtist(name = "歌手"))
        )
    }
}
