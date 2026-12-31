package com.lin0721.linmusic.feature.music.ui

import com.lin0721.linmusic.core.auth.UserPreferences
import com.lin0721.linmusic.core.kugou.KugouClientMode
import com.lin0721.linmusic.core.kugou.KugouConfig
import com.lin0721.linmusic.core.kugou.KugouDeviceStore
import com.lin0721.linmusic.core.kugou.KugouDiscoverService
import com.lin0721.linmusic.core.kugou.KugouGatewayClient
import com.lin0721.linmusic.core.platform.repository.KugouPlatformDiscoverRepository
import com.lin0721.linmusic.core.platform.repository.MusicRegion
import com.lin0721.linmusic.core.platform.repository.QqPlatformDiscoverRepository
import com.lin0721.linmusic.core.platform.repository.QqPlatformDiscoverRepository.Companion.toQqNewAlbumArea
import com.lin0721.linmusic.core.platform.repository.QqPlatformDiscoverRepository.Companion.toQqNewSongType
import com.lin0721.linmusic.core.platform.repository.RankTrend
import com.lin0721.linmusic.core.platform.repository.UnifiedRank
import com.lin0721.linmusic.core.qq.QqCgiClient
import com.lin0721.linmusic.core.qq.QqConfig
import com.lin0721.linmusic.core.qq.QqDiscoverService
import com.lin0721.linmusic.core.source.MusicPlatform
import com.lin0721.linmusic.feature.podcast.ui.InMemoryPreferencesStore
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.Json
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

class HomeRedesignParsingTest {

    private lateinit var server: MockWebServer
    private lateinit var userPreferences: UserPreferences
    private lateinit var qqDiscoverService: QqDiscoverService
    private lateinit var kugouDiscoverService: KugouDiscoverService
    private val json = Json { ignoreUnknownKeys = true }

    @Before
    fun setUp() {
        server = MockWebServer()
        server.start()
        val baseUrl = server.url("/").toString().trimEnd('/')
        val store = InMemoryPreferencesStore()
        userPreferences = UserPreferences(store, nowMs = { 1_700_000_000_000L })
        val okHttp = OkHttpClient.Builder()
            .connectTimeout(5, TimeUnit.SECONDS)
            .readTimeout(5, TimeUnit.SECONDS)
            .build()

        val qqConfig = QqConfig(
            cgiUrl = "$baseUrl/cgi-bin/musicu.fcg",
            urlRewriter = { baseUrl + "/" + it.substringAfter("://").substringAfter("/", "") }
        )
        qqDiscoverService = QqDiscoverService(QqCgiClient(qqConfig, userPreferences, okHttp), userPreferences)

        val keyPair = KeyPairGenerator.getInstance("RSA").apply { initialize(1024) }.generateKeyPair()
        val publicKeyPem = "-----BEGIN PUBLIC KEY-----\n" +
            Base64.getEncoder().encodeToString(keyPair.public.encoded) +
            "\n-----END PUBLIC KEY-----"
        val kugouConfig = KugouConfig(
            initialMode = KugouClientMode.LITE,
            gatewayBaseUrl = baseUrl,
            baseUrlRewriter = { baseUrl },
            overridePublicKeyPem = publicKeyPem
        )
        val deviceStore = KugouDeviceStore(store)
        val gatewayClient = KugouGatewayClient(
            config = kugouConfig,
            deviceStore = deviceStore,
            userPreferences = userPreferences,
            nowMs = { 1_700_000_000_000L },
            okHttpClient = okHttp
        )
        kugouDiscoverService = KugouDiscoverService(
            config = kugouConfig,
            deviceStore = deviceStore,
            gatewayClient = gatewayClient,
            userPreferences = userPreferences,
            nowMs = { 1_700_000_000_000L }
        )
    }

    @After
    fun tearDown() {
        server.shutdown()
    }

    private fun loadFixture(path: String): String {
        val stream = requireNotNull(javaClass.classLoader?.getResourceAsStream(path)) {
            "缺少测试样例: $path"
        }
        return stream.bufferedReader(Charsets.UTF_8).use { it.readText() }
    }

    @Test
    fun `酷狗每日推荐解析 reason 与 subReason 且忽略 rec_copy_write`() = runTest {
        server.enqueue(MockResponse().setBody(loadFixture("kugou/everyday_recommend.json")))
        val repo = KugouPlatformDiscoverRepository(kugouDiscoverService)
        val songs = repo.getDailyRecommendSongs(MusicPlatform.KUGOU).first().getOrThrow()

        assertEquals(4, songs.size)
        // 四种组合：双有、仅 rank_label、仅 rec_sub_copy_write、双无
        assertTrue(songs.any { !it.reason.isNullOrBlank() && !it.subReason.isNullOrBlank() })
        assertTrue(songs.any { !it.reason.isNullOrBlank() && it.subReason == null })
        assertTrue(songs.any { it.reason == null && it.subReason == null })
        assertTrue(songs.none { it.reason == "人气歌曲推荐" || it.subReason == "人气歌曲推荐" })

        val full = songs.first { !it.reason.isNullOrBlank() && !it.subReason.isNullOrBlank() }
        val artist = full.track.artistNames
        assertEquals("$artist · ${full.reason} · ${full.subReason}", full.subtitle(withSubReason = true))
        assertEquals("$artist · ${full.reason}", full.subtitle(withSubReason = false))
        val plain = songs.first { it.reason == null && it.subReason == null }
        assertEquals(plain.track.artistNames, plain.subtitle(withSubReason = true))
    }

    @Test
    fun `酷狗风格推荐解析 tag_info 并还原 HTML 转义`() = runTest {
        server.enqueue(MockResponse().setBody(loadFixture("kugou/style_recommend_tags.json")))
        val repo = KugouPlatformDiscoverRepository(kugouDiscoverService)
        val rec = repo.getStyleRecommend(MusicPlatform.KUGOU, tagId = "S14").first().getOrThrow()

        val recorded = server.takeRequest()
        assertEquals("S14", recorded.requestUrl?.queryParameter("tagids"))
        assertEquals("S14", rec.tagId)
        assertTrue(rec.tagGroups.isNotEmpty())
        val allTags = rec.tagGroups.flatMap { it.tags }
        assertTrue(allTags.any { it.name == "跑步&骑行" })
        assertFalse(allTags.any { it.name.contains("&amp;") })
    }

    @Test
    fun `酷狗榜单透传 groupId 与 playCount，新歌与新碟保留日期`() = runTest {
        val rankRoot = json.parseToJsonElement(loadFixture("kugou/rank_groups.json")).jsonObject
        val ranks = KugouDiscoverService.parseRankList(rankRoot)
        assertTrue(ranks.isNotEmpty())
        assertTrue(ranks.any { it.classify == 1 && it.playTimes > 0L })
        val topTrack = ranks.first { it.topTracks.isNotEmpty() }.topTracks.first()
        assertTrue(topTrack.name.isNotBlank() && topTrack.artist.isNotBlank())
        assertFalse(topTrack.name.contains(" - "))

        val albumsRoot = json.parseToJsonElement(loadFixture("kugou/newalbum_dates.json")).jsonObject
        val albums = KugouDiscoverService.parseNewAlbums(albumsRoot)
        assertTrue(albums.isNotEmpty())
        assertTrue(albums.all { it.publishTime.isNotBlank() })

        server.enqueue(MockResponse().setBody(loadFixture("kugou/newsong_dates.json")))
        val repo = KugouPlatformDiscoverRepository(kugouDiscoverService)
        val page = repo.getNewSongs(MusicPlatform.KUGOU, page = 1).first().getOrThrow()
        assertEquals(4, page.songs.size)
        assertTrue(page.songs.all { it.publishDate.matches(Regex("\\d{4}-\\d{2}-\\d{2}")) })
        assertFalse(page.hasMore)
    }

    @Test
    fun `QQ 榜单保留分组与播放量，详情解析五种升降趋势并忽略未知类型`() = runTest {
        server.enqueue(MockResponse().setBody(wrapQqCgiResponse(loadFixture("qq/ranks.json"))))
        val repo = QqPlatformDiscoverRepository(qqDiscoverService)
        val ranks = repo.getRankList(MusicPlatform.QQ).first().getOrThrow()

        assertTrue(ranks.isNotEmpty())
        assertTrue(ranks.any { it.groupId == 0 && it.groupName == "巅峰榜" && it.playCount > 0L })
        assertTrue(ranks.any { it.groupId == 1 && it.groupName == "地区榜" })
        assertTrue(ranks.none { it.rawRankId == 201L })
        assertTrue(ranks.first().topTracks.all { it.name.isNotBlank() && it.artist.isNotBlank() })

        val targetRank = UnifiedRank(
            platform = MusicPlatform.QQ,
            id = "62",
            rawRankId = 62L,
            name = "飙升榜",
            coverUrl = "",
            groupId = 0,
            groupName = "巅峰榜",
            playCount = 123456L
        )
        server.enqueue(MockResponse().setBody(wrapQqCgiResponse(loadFixture("qq/rank62.json"))))
        val detail = repo.getRankTracks(targetRank, page = 1, pageSize = 20).first().getOrThrow()

        assertEquals(0, detail.rank.groupId)
        assertEquals("巅峰榜", detail.rank.groupName)
        assertEquals(123456L, detail.rank.playCount)
        val trendTypes = detail.trends.values.map { it.trend }.toSet()
        assertEquals(setOf(RankTrend.UP, RankTrend.DOWN, RankTrend.SAME, RankTrend.NEW, RankTrend.SURGE), trendTypes)
        assertEquals(5, detail.trends.size)
        val surge = detail.trends.values.first { it.trend == RankTrend.SURGE }
        assertTrue(surge.value.endsWith("%"))
    }

    @Test
    fun `QQ 新歌解析发布日期与标签，地区编码与新碟区分`() = runTest {
        assertEquals(5, MusicRegion.LATEST.toQqNewSongType())
        assertEquals(1, MusicRegion.MAINLAND.toQqNewSongType())
        assertEquals(6, MusicRegion.HK_TW.toQqNewSongType())
        assertEquals(2, MusicRegion.WESTERN.toQqNewSongType())
        assertEquals(3, MusicRegion.JAPAN.toQqNewSongType())
        assertEquals(4, MusicRegion.KOREA.toQqNewSongType())

        assertEquals(1, MusicRegion.MAINLAND.toQqNewAlbumArea())
        assertEquals(2, MusicRegion.HK_TW.toQqNewAlbumArea())
        assertEquals(3, MusicRegion.WESTERN.toQqNewAlbumArea())
        assertEquals(4, MusicRegion.KOREA.toQqNewAlbumArea())
        assertEquals(5, MusicRegion.JAPAN.toQqNewAlbumArea())

        server.enqueue(MockResponse().setBody(wrapQqCgiResponse(loadFixture("qq/newsong5.json"))))
        val repo = QqPlatformDiscoverRepository(qqDiscoverService)
        val page = repo.getNewSongs(MusicPlatform.QQ, region = MusicRegion.LATEST).first().getOrThrow()

        assertFalse(page.hasMore)
        assertTrue(page.songs.isNotEmpty())
        assertTrue(page.songs.any { it.tag.isNotBlank() })
        assertTrue(page.songs.all { it.publishDate.isNotBlank() })
    }

    @Test
    fun `QQ 新碟 region 为 null 时并发合并五区，单个失败不影响整体`() = runTest {
        val sampleAlbumBody = wrapQqCgiResponse(loadFixture("qq/newalbum1.json"))
        server.dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse {
                val body = request.body.readUtf8()
                val reqObj = json.parseToJsonElement(body).jsonObject["req_0"]?.jsonObject
                val area = reqObj?.get("param")?.jsonObject?.get("area")?.jsonPrimitive?.content?.toIntOrNull()
                if (area == 3) {
                    return MockResponse().setResponseCode(500).setBody("error")
                }
                return MockResponse().setBody(sampleAlbumBody)
            }
        }
        val repo = QqPlatformDiscoverRepository(qqDiscoverService)
        val result = repo.getNewAlbums(MusicPlatform.QQ, region = null, page = 1).first()
        assertTrue(result.isSuccess)
        val page = result.getOrThrow()
        assertNotNull(page.albums.firstOrNull())
        assertTrue(page.albums.all { it.publishTimeMs > 0L })
        assertEquals(page.albums.size, page.albums.distinctBy { it.id?.canonical }.size)
    }

    @Test
    fun `QQ 新碟 region 为 null 且五个地区全部失败时返回失败`() = runTest {
        server.dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse =
                MockResponse().setResponseCode(500).setBody("error")
        }
        val repo = QqPlatformDiscoverRepository(qqDiscoverService)
        val result = repo.getNewAlbums(MusicPlatform.QQ, region = null, page = 1).first()
        assertTrue(result.isFailure)
        assertNull(result.getOrNull())
    }

    @Test
    fun `酷狗首屏 getDiscoverFeed 只请求每日推荐和推荐歌单`() = runTest {
        val paths = mutableListOf<String>()
        server.dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse {
                val path = request.requestUrl!!.encodedPath
                synchronized(paths) { paths += path }
                return when (path) {
                    "/everyday_song_recommend" -> MockResponse().setBody(loadFixture("kugou/everyday_recommend.json"))
                    "/v2/special_recommend" -> MockResponse().setBody(loadFixture("kugou/top_playlist.json"))
                    else -> MockResponse().setResponseCode(500).setBody("unexpected: $path")
                }
            }
        }
        val repo = KugouPlatformDiscoverRepository(kugouDiscoverService)
        val feed = repo.getDiscoverFeed(MusicPlatform.KUGOU).first().getOrThrow()

        assertEquals(setOf("/everyday_song_recommend", "/v2/special_recommend"), paths.toSet())
        assertEquals(2, paths.size)
        assertTrue(feed.dailySongs.isNotEmpty())
        assertTrue(feed.recommendPlaylists.isNotEmpty())
        assertTrue(feed.toplists.isEmpty())
    }

    @Test
    fun `QQ 首屏 getDiscoverFeed 推荐歌单为空时才补请求 getHomeFeed`() = runTest {
        val methods = mutableListOf<String>()
        var playlistListJson = """[{"Playlist":{"basic":{"tid":123,"title":"推荐歌单"}}}]"""
        server.dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse {
                val reqObj = json.parseToJsonElement(request.body.readUtf8()).jsonObject["req_0"]?.jsonObject
                val method = reqObj?.get("method")?.jsonPrimitive?.content.orEmpty()
                synchronized(methods) { methods += method }
                return when (method) {
                    "GetRecommendFeed" -> MockResponse().setBody(
                        """{"code":0,"req_0":{"code":0,"data":{"HasMore":false,"FromLimit":1,"List":$playlistListJson}}}"""
                    )
                    "get_recommend_feed" -> MockResponse().setBody(
                        """{"code":0,"req_0":{"code":0,"data":{"v_shelf":[{"id":1,"title_content":"兜底","v_niche":[{"v_card":[{"type":500,"id":"456","title":"兜底歌单"}]}]}]}}}"""
                    )
                    else -> MockResponse().setResponseCode(500).setBody("unexpected: $method")
                }
            }
        }
        val repo = QqPlatformDiscoverRepository(qqDiscoverService)

        // 非空时不补请求 get_recommend_feed
        val nonEmpty = repo.getDiscoverFeed(MusicPlatform.QQ).first().getOrThrow()
        assertEquals(listOf("GetRecommendFeed"), methods)
        assertEquals(listOf("推荐歌单"), nonEmpty.recommendPlaylists.map { it.name })

        // 为空时才补请求 get_recommend_feed
        methods.clear()
        playlistListJson = "[]"
        val emptyFallback = repo.getDiscoverFeed(MusicPlatform.QQ).first().getOrThrow()
        assertEquals(listOf("GetRecommendFeed", "get_recommend_feed"), methods)
        assertEquals(listOf("兜底歌单"), emptyFallback.recommendPlaylists.map { it.name })
    }

    private fun wrapQqCgiResponse(rawDataWrapper: String): String =
        """{"code":0,"req_0":$rawDataWrapper}"""
}
