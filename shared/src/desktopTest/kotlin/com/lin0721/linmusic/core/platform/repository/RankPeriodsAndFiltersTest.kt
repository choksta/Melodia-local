package com.lin0721.linmusic.core.platform.repository

import com.lin0721.linmusic.core.auth.UserPreferences
import com.lin0721.linmusic.core.kugou.KugouConfig
import com.lin0721.linmusic.core.kugou.KugouDeviceStore
import com.lin0721.linmusic.core.kugou.KugouDiscoverService
import com.lin0721.linmusic.core.kugou.KugouGatewayClient
import com.lin0721.linmusic.core.platform.UnifiedAudioQuality
import com.lin0721.linmusic.core.qq.QqCgiClient
import com.lin0721.linmusic.core.qq.QqConfig
import com.lin0721.linmusic.core.qq.QqDiscoverService
import com.lin0721.linmusic.core.source.MusicPlatform
import com.lin0721.linmusic.feature.podcast.ui.InMemoryPreferencesStore
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

class RankPeriodsAndFiltersTest {

    private val json = Json { ignoreUnknownKeys = true }
    private lateinit var server: MockWebServer

    @Before
    fun setUp() {
        server = MockWebServer()
        server.start()
    }

    @After
    fun tearDown() {
        server.shutdown()
    }

    private fun newKugouDiscoverService(): KugouDiscoverService {
        val baseUrl = server.url("/").toString().trimEnd('/')
        val store = InMemoryPreferencesStore()
        val config = KugouConfig(gatewayBaseUrl = baseUrl, baseUrlRewriter = { baseUrl })
        val deviceStore = KugouDeviceStore(store)
        val prefs = UserPreferences(store)
        return KugouDiscoverService(config, deviceStore, KugouGatewayClient(config, deviceStore, prefs), prefs)
    }

    private fun newQqDiscoverService(): QqDiscoverService {
        val baseUrl = server.url("/").toString().trimEnd('/')
        val prefs = UserPreferences(InMemoryPreferencesStore())
        val config = QqConfig(
            cgiUrl = "$baseUrl/cgi-bin/musicu.fcg",
            urlRewriter = { baseUrl + "/" + it.substringAfter("://").substringAfter("/", "") }
        )
        return QqDiscoverService(QqCgiClient(config, prefs), prefs)
    }

    @Test
    fun `酷狗往期解析支持有无期号并提取 YYYY-MM-DD 日期`() {
        val sample = json.parseToJsonElement(
            """
            {
              "info": [
                {
                  "year": 2026,
                  "vols": [
                    {"volid": 244719, "volname": "361期", "voltime": "2026-12-27 08:30:00"},
                    {"volid": 242906, "volname": "更新", "voltime": "2026-12-26 08:30:00"}
                  ]
                }
              ]
            }
            """.trimIndent()
        ).jsonObject
        val periods = newKugouDiscoverService().parseRankPeriods(sample)
        assertEquals(2, periods.size)
        assertEquals(UnifiedRankPeriod(id = "244719", date = "2026-12-27", issue = 361), periods[0])
        assertEquals(UnifiedRankPeriod(id = "242906", date = "2026-12-26", issue = 0), periods[1])
    }

    @Test
    fun `酷狗榜单歌曲解析名次与升降，且整页上期都是0时不标trend`() = runTest {
        val risingBody = """
            {
              "status": 1,
              "error_code": 0,
              "data": {
                "total": 2,
                "songlist": [
                  {"hash": "h1", "songname": "A", "author_name": "S1", "business": {"original_index": 1, "last_original_index": 0, "rank_count": 1}},
                  {"hash": "h2", "songname": "B", "author_name": "S2", "business": {"original_index": 2, "last_original_index": 0, "rank_count": 3}}
                ]
              }
            }
        """.trimIndent()
        val topBody = """
            {
              "status": 1,
              "error_code": 0,
              "data": {
                "total": 3,
                "songlist": [
                  {"hash": "a1", "songname": "A", "author_name": "S1", "business": {"original_index": 1, "last_original_index": 3, "rank_count": 6}},
                  {"hash": "a2", "songname": "B", "author_name": "S2", "business": {"original_index": 2, "last_original_index": 1, "rank_count": 2}},
                  {"audio_info": {"hash_128": "a3", "hash_flac": "a3f", "duration_128": 237000}, "songname": "C", "author_name": "S3", "business": {"original_index": 3, "last_original_index": 0, "rank_count": 1}}
                ]
              }
            }
        """.trimIndent()
        val infoBody = """{"status":1,"error_code":0,"data":{"rankname":"榜单","intro":"说明","extra":{"resp":{"all_total":3,"recent_year_total":2,"new_total":1,"rank_tag":[{"desc":"有1首上新"}]}}}}"""
        var audioBody = risingBody
        server.dispatcher = object : okhttp3.mockwebserver.Dispatcher() {
            override fun dispatch(request: okhttp3.mockwebserver.RecordedRequest): MockResponse {
                val body = if (request.path?.contains("/ocean/v6/rank/info") == true) infoBody else audioBody
                return MockResponse().setBody(body).setHeader("Content-Type", "application/json")
            }
        }
        val repoRising = KugouPlatformDiscoverRepository(newKugouDiscoverService())
        val rank = UnifiedRank(MusicPlatform.KUGOU, "kugou:rank:6666", rawRankId = 6666L, name = "飙升榜", coverUrl = "", intro = "已有简介")
        val risingPage = repoRising.getRankTracks(rank, page = 1, pageSize = 30).first().getOrThrow()
        assertTrue(risingPage.trends.isEmpty())
        assertEquals(1, risingPage.positions[risingPage.tracks[0].id])
        assertEquals(3, risingPage.daysOnRank[risingPage.tracks[1].id])
        assertEquals("有1首上新", risingPage.updateNote)
        assertEquals(3, risingPage.filterCounts[RankFilter.ALL])

        audioBody = topBody
        val repoTop = KugouPlatformDiscoverRepository(newKugouDiscoverService())
        val topPage = repoTop.getRankTracks(rank.copy(rawRankId = 8888L), page = 1, pageSize = 30).first().getOrThrow()
        assertEquals(UnifiedRankTrend(RankTrend.UP, "2"), topPage.trends[topPage.tracks[0].id])
        assertEquals(UnifiedRankTrend(RankTrend.DOWN, "1"), topPage.trends[topPage.tracks[1].id])
        assertEquals(UnifiedRankTrend(RankTrend.NEW), topPage.trends[topPage.tracks[2].id])
        assertEquals(237000L, topPage.tracks[2].durationMs)
        assertEquals(UnifiedAudioQuality.LOSSLESS, topPage.tracks[2].maxQuality)
    }

    @Test
    fun `QQ 周期号推算支持日榜与跨年 ISO 周榜，回退最新一期判失败`() = runTest {
        server.enqueue(
            MockResponse().setHeader("Content-Type", "application/json").setBody(
                """
                {
                  "code": 0,
                  "req_0": {
                    "code": 0,
                    "data": {
                      "data": {
                        "topId": 62,
                        "period": "2026-12-27",
                        "totalNum": 1,
                        "intro": "line1<br>line2<br/><br>line3",
                        "song": []
                      },
                      "songInfoList": []
                    }
                  }
                }
                """.trimIndent()
            )
        )
        val qq = newQqDiscoverService()
        val daily = qq.buildQqRankPeriods("2026-12-27")
        assertEquals(30, daily.size)
        assertEquals("2026-12-27", daily.first().id)
        assertEquals("2026-11-28", daily.last().id)

        val weekly = qq.buildQqRankPeriods("2026_01")
        assertEquals(20, weekly.size)
        assertEquals("2026_01", weekly[0].id)
        assertEquals("2025_52", weekly[1].id)
        assertEquals(52, weekly[1].week)

        assertTrue(qq.buildQqRankPeriods("").isEmpty())
        assertNull(qq.parseQqRankPeriod("bad"))

        val rank = UnifiedRank(MusicPlatform.QQ, "qq:rank:62", rawRankId = 62L, name = "飙升榜", coverUrl = "")
        val fallbackErr = qq.getRankTracks(rank, page = 1, pageSize = 10, query = UnifiedRankQuery(periodId = "2026-12-20"))
        assertTrue(fallbackErr.isFailure)
        assertEquals("这一期没有数据", fallbackErr.exceptionOrNull()?.message)

        // QQ 周榜 1 到 9 周：请求补零 2026_05，服务端返回不补零 2026_5，不应误判为回退
        server.enqueue(
            MockResponse().setHeader("Content-Type", "application/json").setBody(
                """
                {
                  "code": 0,
                  "req_0": {
                    "code": 0,
                    "data": {
                      "data": {
                        "topId": 26,
                        "period": "2026_5",
                        "totalNum": 0,
                        "song": []
                      },
                      "songInfoList": []
                    }
                  }
                }
                """.trimIndent()
            )
        )
        val week5 = qq.getRankTracks(rank.copy(rawRankId = 26L), page = 1, pageSize = 10, query = UnifiedRankQuery(periodId = "2026_05"))
        assertEquals(null, week5.exceptionOrNull())
        assertEquals("2026_05", week5.getOrThrow().period?.id)

        // 不存在的期号（如 2025_53）服务端回退成 2026_52，判为失败
        server.enqueue(
            MockResponse().setHeader("Content-Type", "application/json").setBody(
                """
                {
                  "code": 0,
                  "req_0": {
                    "code": 0,
                    "data": {
                      "data": {
                        "topId": 26,
                        "period": "2026_52",
                        "totalNum": 0,
                        "song": []
                      },
                      "songInfoList": []
                    }
                  }
                }
                """.trimIndent()
            )
        )
        val missingWeek = qq.getRankTracks(rank.copy(rawRankId = 26L), page = 1, pageSize = 10, query = UnifiedRankQuery(periodId = "2025_53"))
        assertTrue(missingWeek.isFailure)
        assertEquals("这一期没有数据", missingWeek.exceptionOrNull()?.message)
    }

    @Test
    fun `酷狗 rank info 解析筛选数量与上新说明`() {
        val sample = json.parseToJsonElement(
            """
            {
              "rankname": "TOP500",
              "intro": "行1\r\n行2",
              "album_img_9": "http://imge.kugou.com/{size}/a.jpg",
              "extra": {
                "resp": {
                  "all_total": 500,
                  "recent_year_total": 176,
                  "new_total": 13,
                  "rank_tag": [{"desc": "有13首上新"}]
                }
              }
            }
            """.trimIndent()
        ).jsonObject
        val info = newKugouDiscoverService().parseRankInfo(8888L, sample)
        assertEquals("TOP500", info.name)
        assertEquals("行1\n行2", info.intro)
        assertEquals("有13首上新", info.updateNote)
        assertEquals(500, info.allTotal)
        assertEquals(176, info.recentYearTotal)
        assertEquals(13, info.newTotal)
    }

    @Test
    fun `cleanRankIntro 清理 br 与空行`() {
        val cleaned = cleanRankIntro("第一行<br>第二行<br/> \r\n\r\n 第三行 ")
        assertEquals("第一行\n第二行\n第三行", cleaned)
    }
}
