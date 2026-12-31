package com.lin0721.linmusic.core.player

import com.lin0721.linmusic.core.lanlink.LanLinkJson
import com.lin0721.linmusic.core.lanlink.LanLinkMessage
import com.lin0721.linmusic.core.lanlink.RemoteCommandAction
import com.lin0721.linmusic.core.platform.KugouTrackMeta
import com.lin0721.linmusic.core.platform.TrackId
import com.lin0721.linmusic.core.platform.UnifiedTrack
import com.lin0721.linmusic.core.platform.repository.PersonalFmFeedback
import com.lin0721.linmusic.core.platform.repository.PlatformDiscoverRepository
import com.lin0721.linmusic.core.platform.repository.UnifiedDailySong
import com.lin0721.linmusic.core.platform.repository.UnifiedDiscoverFeed
import com.lin0721.linmusic.core.platform.repository.UnifiedDiscoverPlaylistPage
import com.lin0721.linmusic.core.platform.repository.UnifiedRank
import com.lin0721.linmusic.core.platform.repository.UnifiedRankTracksPage
import com.lin0721.linmusic.core.player.data.PlaybackRepository
import com.lin0721.linmusic.core.preferences.SettingsPreferences
import com.lin0721.linmusic.core.source.MusicPlatform
import com.lin0721.linmusic.feature.podcast.ui.InMemoryPreferencesStore
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.encodeToString
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.lang.reflect.Proxy

@OptIn(ExperimentalCoroutinesApi::class)
class ClimaxSegmentTest {

    private fun kugouItem(
        hash: String = "HASH1",
        startMs: Long? = 30_000L,
        endMs: Long? = 60_000L,
        durationMs: Long = 200_000L
    ) = QueueItem(
        songId = 0L,
        title = "测试歌",
        artist = "歌手",
        coverUrl = "",
        durationMs = durationMs,
        trackId = TrackId.kugou(hash),
        kugouMeta = KugouTrackMeta(hash = hash, climaxStartMs = startMs, climaxEndMs = endMs)
    )

    @Test
    fun `ClimaxSegmentPolicy resolve 覆盖全部分支`() {
        val ctx = PlaybackController.CONTEXT_PERSONAL_FM
        val valid = kugouItem()

        assertNull(ClimaxSegmentPolicy.resolve(null, ctx, PersonalFmMode.KUGOU_CLIMAX))
        assertNull(ClimaxSegmentPolicy.resolve(valid, "other_ctx", PersonalFmMode.KUGOU_CLIMAX))
        assertNull(ClimaxSegmentPolicy.resolve(valid, ctx, PersonalFmMode.KUGOU_NORMAL))
        assertNull(ClimaxSegmentPolicy.resolve(valid, ctx, PersonalFmMode.KUGOU_SMALL))

        // 非酷狗曲目
        val neteaseItem = QueueItem(songId = 123L, title = "网易歌", artist = "歌手", coverUrl = "")
        assertNull(ClimaxSegmentPolicy.resolve(neteaseItem, ctx, PersonalFmMode.KUGOU_CLIMAX))

        // 缺少或无效区间
        assertNull(ClimaxSegmentPolicy.resolve(kugouItem(startMs = null), ctx, PersonalFmMode.KUGOU_CLIMAX))
        assertNull(ClimaxSegmentPolicy.resolve(kugouItem(endMs = 30_000L), ctx, PersonalFmMode.KUGOU_CLIMAX))
        assertNull(ClimaxSegmentPolicy.resolve(kugouItem(startMs = 30_000L, endMs = 34_999L), ctx, PersonalFmMode.KUGOU_CLIMAX))
        assertNull(ClimaxSegmentPolicy.resolve(kugouItem(startMs = 30_000L, endMs = 201_000L, durationMs = 200_000L), ctx, PersonalFmMode.KUGOU_CLIMAX))

        val seg = ClimaxSegmentPolicy.resolve(valid, ctx, PersonalFmMode.KUGOU_CLIMAX)
        assertNotNull(seg)
        assertEquals(30_000L, seg!!.startMs)
        assertEquals(60_000L, seg.endMs)
    }

    @Test
    fun `时长校验、淡化上限与进度换算`() {
        val seg = ClimaxSegment(60_000L, 80_000L)
        assertEquals(20_000L, seg.lengthMs)
        // 问题 6：20 秒片段结尾在 80 秒时，按片段长度算上限应为 10 秒而不是 12 秒
        assertEquals(10_000L, CrossfadePolicy.autoFadeMs(12_000, seg.lengthMs))
        assertEquals(12_000L, CrossfadePolicy.autoFadeMs(12_000, seg.endMs))

        assertTrue(ClimaxSegmentPolicy.isDurationMatched(200_000L, 202_000L))
        assertFalse(ClimaxSegmentPolicy.isDurationMatched(200_000L, 202_001L))
        assertTrue(ClimaxSegmentPolicy.isDurationMatched(0L, 123_000L))

        val (rem, played) = ClimaxSegmentPolicy.fmProgressFor(seg, 72_000L, 200_000L)
        assertEquals(8_000L, rem)
        assertEquals(12_000L, played)
    }

    private val ctx = PlaybackController.CONTEXT_PERSONAL_FM
    private val mode = PersonalFmMode.KUGOU_CLIMAX
    private val item1 = kugouItem("HASH1", startMs = 20_000L, endMs = 45_000L, durationMs = 200_000L)
    private val item2 = kugouItem("HASH2", startMs = 50_000L, endMs = 90_000L, durationMs = 240_000L)
    private val key1 = item1.effectiveTrackId.canonical
    private val key2 = item2.effectiveTrackId.canonical
    private val segment1 = ClimaxSegment(20_000L, 45_000L)
    private val segment2 = ClimaxSegment(50_000L, 90_000L)

    @Test
    fun `片段只对已装载的歌生效，开始切歌即清掉`() {
        val tracker = ClimaxSegmentTracker()
        assertEquals(20_000L, ClimaxSegmentPolicy.startPositionFor(item1, ctx, mode))
        assertEquals(0L, ClimaxSegmentPolicy.startPositionFor(item1, ctx, PersonalFmMode.KUGOU_NORMAL))

        assertEquals(segment1, tracker.onLoaded(item1, ctx, mode, startMs = 20_000L))
        assertEquals(segment1, tracker.segmentFor(key1))
        assertNull(tracker.segmentFor(key2))
        assertNull(tracker.segmentFor(null))

        tracker.onLoading()
        assertNull(tracker.segmentFor(key1))
    }

    @Test
    fun `淡化接管换成下一首的片段，换源和试听不用片段`() {
        val tracker = ClimaxSegmentTracker()
        tracker.onLoaded(item1, ctx, mode, startMs = 20_000L)
        assertEquals(segment2, tracker.onLoaded(item2, ctx, mode, startMs = 50_000L))
        assertNull(tracker.segmentFor(key1))
        assertNull(tracker.onLoaded(item1, ctx, mode, startMs = 0L, allowed = false))
        assertNull(tracker.segmentFor(key2))
    }

    @Test
    fun `起点不在片段内时放整首`() {
        val tracker = ClimaxSegmentTracker()
        assertEquals(segment1, tracker.onLoaded(item1, ctx, mode, startMs = 35_000L))
        listOf(0L, 10_000L, 45_000L).forEach { assertNull(tracker.onLoaded(item1, ctx, mode, startMs = it)) }
    }

    @Test
    fun `时长对不上时取消片段，换音质后仍放整首`() {
        val tracker = ClimaxSegmentTracker()
        tracker.onLoaded(item1, ctx, mode, startMs = 20_000L)
        assertTrue(tracker.checkDuration(key2, 999_000L))
        assertTrue(tracker.checkDuration(null, 999_000L))
        assertTrue(tracker.checkDuration(key1, 0L))
        assertEquals(segment1, tracker.segmentFor(key1))

        assertFalse(tracker.checkDuration(key1, 205_000L))
        assertNull(tracker.segmentFor(key1))
        tracker.onLoading()
        assertNull(tracker.onLoaded(item1, ctx, mode, startMs = 32_000L))
    }

    @Test
    fun `拖动后放整首，换音质保持，重播或换歌才恢复`() {
        val tracker = ClimaxSegmentTracker()
        assertFalse(tracker.cancel())
        tracker.onLoaded(item1, ctx, mode, startMs = 20_000L)
        assertTrue(tracker.cancel())
        assertFalse(tracker.cancel())
        assertNull(tracker.segmentFor(key1))

        tracker.onLoading()
        assertNull(tracker.onLoaded(item1, ctx, mode, startMs = 32_000L))
        assertEquals(segment1, tracker.onLoaded(item1, ctx, mode, startMs = 20_000L))

        tracker.cancel()
        tracker.onLoading()
        assertEquals(segment2, tracker.onLoaded(item2, ctx, mode, startMs = 50_000L))
        assertEquals(segment1, tracker.onLoaded(item1, ctx, mode, startMs = 32_000L))
    }

    @Test
    fun `没拖动过换音质保留片段，撤销切歌恢复旧歌片段`() {
        val tracker = ClimaxSegmentTracker()
        tracker.onLoaded(item1, ctx, mode, startMs = 20_000L)
        tracker.onLoading()
        assertEquals(segment1, tracker.onLoaded(item1, ctx, mode, startMs = 32_000L))

        val snapshot = tracker.snapshot()
        tracker.onLoading()
        tracker.restore(snapshot)
        assertEquals(segment1, tracker.segmentFor(key1))
    }

    @Test
    fun `KUGOU_CLIMAX 枚举、偏好与设备互联兼容`() = runTest {
        val kgModes = PersonalFmMode.modesOf(MusicPlatform.KUGOU)
        assertEquals(listOf(PersonalFmMode.KUGOU_NORMAL, PersonalFmMode.KUGOU_SMALL, PersonalFmMode.KUGOU_CLIMAX), kgModes)
        assertEquals("peak", PersonalFmMode.KUGOU_CLIMAX.key)

        val settings = SettingsPreferences(InMemoryPreferencesStore())
        settings.savePersonalFmMode(PersonalFmMode.KUGOU_CLIMAX)
        val cmd: LanLinkMessage = LanLinkMessage.RemoteCommand(
            action = RemoteCommandAction.SWITCH_FM_MODE,
            personalFmMode = null,
            fmModeKey = PersonalFmMode.KUGOU_CLIMAX.key
        )
        val encoded = LanLinkJson.encodeToString(cmd)
        assertFalse(encoded.contains("KUGOU_CLIMAX"))
        assertTrue(encoded.contains("\"fmModeKey\":\"peak\""))
        assertEquals(PersonalFmMode.KUGOU_CLIMAX, PersonalFmMode.findByKey("peak"))
    }

    @Test
    fun `PersonalFmController 按片段换算值上报已播时长与播完标记`() = runTest {
        val reportCalls = mutableListOf<PersonalFmFeedback>()
        val discover = object : PlatformDiscoverRepository {
            override fun getDailyRecommendSongs(platform: MusicPlatform) = flowOf(Result.success(emptyList<UnifiedDailySong>()))
            override fun getPersonalFmSongs(platform: MusicPlatform, mode: PersonalFmMode) = flowOf(Result.success(emptyList<UnifiedTrack>()))
            override fun trashFmSong(platform: MusicPlatform, track: UnifiedTrack, playedSeconds: Long) = flowOf(Result.success(Unit))
            override fun reportPersonalFmPlay(
                platform: MusicPlatform,
                mode: PersonalFmMode,
                feedback: PersonalFmFeedback,
                remainCount: Int
            ): Flow<Result<List<UnifiedTrack>>> = flow {
                reportCalls += feedback
                emit(Result.success(emptyList()))
            }
            override fun getRecommendedPlaylists(platform: MusicPlatform, page: Int, pageSize: Int) =
                flowOf(Result.success(UnifiedDiscoverPlaylistPage(emptyList())))
            override fun getRankList(platform: MusicPlatform) = flowOf(Result.success(emptyList<UnifiedRank>()))
            override fun getRankTracks(rank: UnifiedRank, page: Int, pageSize: Int, query: com.lin0721.linmusic.core.platform.repository.UnifiedRankQuery) =
                flowOf(Result.success(UnifiedRankTracksPage(rank, emptyList())))
            override fun getDiscoverFeed(platform: MusicPlatform, refresh: Boolean) =
                flowOf(Result.success(UnifiedDiscoverFeed(platform)))
        }
        val playbackRepo = Proxy.newProxyInstance(
            PlaybackRepository::class.java.classLoader,
            arrayOf(PlaybackRepository::class.java)
        ) { _, method, _ ->
            if (method.returnType == Flow::class.java) flowOf(Result.success(emptyList<Any>())) else null
        } as PlaybackRepository
        val store = InMemoryPreferencesStore()
        val settings = SettingsPreferences(store)
        val queue = PlaybackQueue()
        val scope = CoroutineScope(Dispatchers.Unconfined)
        val fm = PersonalFmController(
            scope = scope,
            repository = playbackRepo,
            settingsPreferences = settings,
            queue = queue,
            stateStore = PlaybackStateStore(scope, PlaybackPreferences(store)),
            discoverRepository = discover
        )
        fm.setPlatform(MusicPlatform.KUGOU)
        fm.switchMode(PersonalFmMode.KUGOU_CLIMAX)
        fm.prepare()
        val item1 = kugouItem("CLIMAX_1", startMs = 30_000L, endMs = 60_000L)
        val item2 = kugouItem("CLIMAX_2", startMs = 40_000L, endMs = 70_000L)
        queue.setPlayContext(PlaybackController.CONTEXT_PERSONAL_FM)
        queue.replaceAll(listOf(item1, item2), 0)

        fm.prefetchOnPlay(-1L)
        val seg = ClimaxSegment(30_000L, 60_000L)
        val (rem, played) = ClimaxSegmentPolicy.fmProgressFor(seg, 55_000L, 200_000L)
        fm.onProgressTick(-1L, remainingMs = rem, positionMs = played)
        queue.setCurrentIndex(1)
        fm.prefetchOnPlay(-1L)

        assertEquals(1, reportCalls.size)
        assertEquals(25L, reportCalls.single().playedSeconds)
        assertTrue(reportCalls.single().finished)
    }
}
