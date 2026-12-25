package com.lin0721.linmusic.core.qq

import kotlinx.coroutines.flow.first
import com.lin0721.linmusic.core.player.PlaybackTrackMeta
import com.lin0721.linmusic.core.player.PlaybackPreferences
import com.lin0721.linmusic.core.player.PlaySource
import com.lin0721.linmusic.core.platform.PlatformEnablement
import com.lin0721.linmusic.core.platform.AlbumId
import com.lin0721.linmusic.core.platform.ArtistId
import com.lin0721.linmusic.core.auth.StoredAccount
import com.lin0721.linmusic.core.auth.UserPreferences
import com.lin0721.linmusic.core.network.AppError
import com.lin0721.linmusic.core.platform.TrackId
import com.lin0721.linmusic.core.platform.UnifiedAudioQuality
import com.lin0721.linmusic.core.player.PlatformPlaybackRouter
import com.lin0721.linmusic.core.source.MusicPlatform
import com.lin0721.linmusic.feature.podcast.ui.InMemoryPreferencesStore
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.int
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import okhttp3.OkHttpClient
import okhttp3.mockwebserver.Dispatcher
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import okhttp3.mockwebserver.RecordedRequest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.util.concurrent.TimeUnit

class QqPlaybackServiceTest {

    private lateinit var server: MockWebServer
    private lateinit var store: InMemoryPreferencesStore
    private lateinit var userPreferences: UserPreferences
    private lateinit var config: QqConfig
    private lateinit var cgiClient: QqCgiClient
    private lateinit var playbackService: QqPlaybackService
    private lateinit var playbackProvider: QqPlaybackProvider
    private lateinit var router: PlatformPlaybackRouter
    private val json = Json { ignoreUnknownKeys = true }

    @Before
    fun setUp() = runTest {
        server = MockWebServer()
        server.start()
        val baseUrl = server.url("/").toString().trimEnd('/')
        config = QqConfig(
            cgiUrl = "$baseUrl/cgi-bin/musicu.fcg",
            urlRewriter = { baseUrl + "/" + it.substringAfter("://").substringAfter("/", "") }
        )
        store = InMemoryPreferencesStore()
        userPreferences = UserPreferences(store, nowMs = { 1_700_000_000_000L })
        cgiClient = QqCgiClient(
            config = config,
            userPreferences = userPreferences,
            okHttpClient = OkHttpClient.Builder()
                .connectTimeout(5, TimeUnit.SECONDS)
                .readTimeout(5, TimeUnit.SECONDS)
                .build()
        )
        playbackService = QqPlaybackService(
            cgiClient = cgiClient,
            userPreferences = userPreferences,
            guidProvider = { "1234567890" }
        )
        playbackProvider = QqPlaybackProvider(playbackService = playbackService)
        router = PlatformPlaybackRouter(listOf(playbackProvider))
    }

    @After
    fun tearDown() {
        server.shutdown()
    }

    private suspend fun loginQqAccount() {
        userPreferences.upsertPlatformAccount(
            StoredAccount(
                uid = 10001L,
                platform = MusicPlatform.QQ,
                platformUid = "10001",
                nickname = "QQ测试账号",
                cookies = "",
                credentials = mapOf(
                    "musicid" to "10001",
                    "str_musicid" to "10001",
                    "musickey" to "TEST_KEY_VALUE"
                )
            ),
            activate = true
        )
    }

    @Test
    fun `vkey 请求使用桌面端 ct=19 cv=2201 且正确降级并拼接 sip`() = runTest {
        loginQqAccount()
        var vkeyRequestBody = ""

        server.dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse {
                val body = request.body.readUtf8()
                val req0 = json.parseToJsonElement(body).jsonObject["req_0"]!!.jsonObject
                return when (req0["method"]!!.jsonPrimitive.content) {
                    "get_song_detail_yqq" -> MockResponse().setBody(
                        """
                        {
                          "code": 0,
                          "req_0": {
                            "code": 0,
                            "data": {
                              "track_info": {
                                "id": 123,
                                "mid": "SONG_MID_1",
                                "title": "测试歌曲",
                                "interval": 210,
                                "file": {
                                  "media_mid": "MEDIA_MID_1",
                                  "size_flac": 25000000,
                                  "size_320mp3": 8400000,
                                  "size_128mp3": 3360000
                                }
                              }
                            }
                          }
                        }
                        """.trimIndent()
                    )
                    "UrlGetVkey" -> {
                        vkeyRequestBody = body
                        MockResponse().setBody(
                            """
                            {
                              "code": 0,
                              "req_0": {
                                "code": 0,
                                "data": {
                                  "sip": ["https://dl.stream.qqmusic.qq.com/"],
                                  "midurlinfo": [
                                    {"filename": "AI00MEDIA_MID_1.flac", "purl": ""},
                                    {"filename": "F000MEDIA_MID_1.flac", "purl": "F000MEDIA_MID_1.flac?vkey=V1"}
                                  ]
                                }
                              }
                            }
                            """.trimIndent()
                        )
                    }
                    else -> MockResponse().setResponseCode(404)
                }
            }
        }

        val info = router.resolvePlayback(TrackId.qq("SONG_MID_1"), UnifiedAudioQuality.MASTER).getOrThrow()
        assertEquals("https://dl.stream.qqmusic.qq.com/F000MEDIA_MID_1.flac?vkey=V1", info.url)
        assertEquals("lossless", info.level)

        val vkeyJson = json.parseToJsonElement(vkeyRequestBody).jsonObject
        val comm = vkeyJson["comm"]!!.jsonObject
        assertEquals(QqConfig.DESKTOP_CT, comm["ct"]!!.jsonPrimitive.int)
        assertEquals(QqConfig.DESKTOP_CV, comm["cv"]!!.jsonPrimitive.int)
        val param = vkeyJson["req_0"]!!.jsonObject["param"]!!.jsonObject
        assertEquals("10001", param["uin"]!!.jsonPrimitive.content)
        assertEquals("1234567890", param["guid"]!!.jsonPrimitive.content)
        assertEquals(0, param["ctx"]!!.jsonPrimitive.int)
        val filenames = param["filename"]!!.jsonArray.map { it.jsonPrimitive.content }
        assertEquals(
            listOf(
                "AI00MEDIA_MID_1.flac",
                "RS01MEDIA_MID_1.flac",
                "F000MEDIA_MID_1.flac",
                "M800MEDIA_MID_1.mp3",
                "O800MEDIA_MID_1.ogg",
                "M500MEDIA_MID_1.mp3",
                "C400MEDIA_MID_1.m4a"
            ),
            filenames
        )
    }

    @Test
    fun `会员账号对缺失文件也下发链接时按详情尺寸跳过不存在的档位`() = runTest {
        loginQqAccount()
        var requestedFilenames = emptyList<String>()

        server.dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse {
                val body = request.body.readUtf8()
                val req0 = json.parseToJsonElement(body).jsonObject["req_0"]!!.jsonObject
                return when (req0["method"]!!.jsonPrimitive.content) {
                    "get_song_detail_yqq" -> MockResponse().setBody(
                        """
                        {
                          "code": 0,
                          "req_0": {
                            "code": 0,
                            "data": {
                              "track_info": {
                                "mid": "SONG_NO_HIRES",
                                "file": {
                                  "media_mid": "MEDIA_NO_HIRES",
                                  "size_hires": 0,
                                  "size_flac": 0,
                                  "size_320mp3": "10792943",
                                  "size_128mp3": 4317292,
                                  "size_96aac": 3283546,
                                  "size_new": [1, 2]
                                }
                              }
                            }
                          }
                        }
                        """.trimIndent()
                    )
                    "UrlGetVkey" -> {
                        requestedFilenames = req0["param"]!!.jsonObject["filename"]!!.jsonArray
                            .map { it.jsonPrimitive.content }
                        MockResponse().setBody(
                            """
                            {
                              "code": 0,
                              "req_0": {
                                "code": 0,
                                "data": {
                                  "sip": ["https://isure.stream.qqmusic.qq.com/"],
                                  "midurlinfo": [
                                    {"filename": "RS01MEDIA_NO_HIRES.flac", "purl": "RS01MEDIA_NO_HIRES.flac?vkey=R", "result": 0},
                                    {"filename": "F000MEDIA_NO_HIRES.flac", "purl": "F000MEDIA_NO_HIRES.flac?vkey=F", "result": 0},
                                    {"filename": "M800MEDIA_NO_HIRES.mp3", "purl": "M800MEDIA_NO_HIRES.mp3?vkey=M", "result": 0}
                                  ]
                                }
                              }
                            }
                            """.trimIndent()
                        )
                    }
                    else -> MockResponse().setResponseCode(404)
                }
            }
        }

        val result = playbackService.getSongUrl("SONG_NO_HIRES", UnifiedAudioQuality.HIRES).getOrThrow()

        assertEquals(QqFileType.MP3_320, result.fileType)
        assertEquals("https://isure.stream.qqmusic.qq.com/M800MEDIA_NO_HIRES.mp3?vkey=M", result.url)
        assertEquals(
            listOf(
                "M800MEDIA_NO_HIRES.mp3",
                "O800MEDIA_NO_HIRES.ogg",
                "M500MEDIA_NO_HIRES.mp3",
                "C400MEDIA_NO_HIRES.m4a"
            ),
            requestedFilenames
        )
    }

    @Test
    fun `极高音质 M800 无权限时降级至 O800 且 sip 为空使用缺省域名`() = runTest {
        loginQqAccount()
        server.enqueue(
            MockResponse().setBody(
                """
                {
                  "code": 0,
                  "req_0": {
                    "code": 0,
                    "data": {
                      "sip": [],
                      "midurlinfo": [
                        {"filename": "M800MEDIA_EX.mp3", "purl": ""},
                        {"filename": "O800MEDIA_EX.ogg", "purl": "O800MEDIA_EX.ogg?vkey=V_OGG"}
                      ]
                    }
                  }
                }
                """.trimIndent()
            )
        )

        val result = playbackService.getSongUrl(
            songMid = "SONG_EX",
            quality = UnifiedAudioQuality.EXHIGH,
            mediaMid = "MEDIA_EX"
        ).getOrThrow()

        assertEquals(QqFileType.OGG_320, result.fileType)
        assertEquals("${QqConfig.DEFAULT_STREAM_DOMAIN}O800MEDIA_EX.ogg?vkey=V_OGG", result.url)
    }

    @Test
    fun `服务端跳过无权限档位时按文件名匹配而非下标`() = runTest {
        loginQqAccount()
        server.enqueue(
            MockResponse().setBody(
                """
                {
                  "code": 0,
                  "req_0": {
                    "code": 0,
                    "data": {
                      "sip": [],
                      "midurlinfo": [
                        {"filename": "O800MEDIA_SKIP.ogg", "purl": "O800MEDIA_SKIP.ogg?vkey=V_OGG"}
                      ]
                    }
                  }
                }
                """.trimIndent()
            )
        )

        val result = playbackService.getSongUrl(
            songMid = "SONG_SKIP",
            quality = UnifiedAudioQuality.EXHIGH,
            mediaMid = "MEDIA_SKIP"
        ).getOrThrow()

        assertEquals(QqFileType.OGG_320, result.fileType)
    }

    @Test
    fun `标准音质 M500 无权限时降级至 C400`() = runTest {
        loginQqAccount()
        server.enqueue(
            MockResponse().setBody(
                """
                {
                  "code": 0,
                  "req_0": {
                    "code": 0,
                    "data": {
                      "sip": ["https://cdn.example.com"],
                      "midurlinfo": [
                        {"filename": "M500MID_STD.mp3", "purl": ""},
                        {"filename": "C400MID_STD.m4a", "purl": "/C400MID_STD.m4a?vkey=V_AAC"}
                      ]
                    }
                  }
                }
                """.trimIndent()
            )
        )

        val result = playbackService.getSongUrl(
            songMid = "SONG_STD",
            quality = UnifiedAudioQuality.STANDARD,
            mediaMid = "MID_STD"
        ).getOrThrow()

        assertEquals(QqFileType.AAC_96, result.fileType)
        assertEquals("https://cdn.example.com/C400MID_STD.m4a?vkey=V_AAC", result.url)
    }

    @Test
    fun `全部档位 purl 为空时返回失败以回退插件源`() = runTest {
        loginQqAccount()
        server.enqueue(
            MockResponse().setBody(
                """
                {
                  "code": 0,
                  "req_0": {
                    "code": 0,
                    "data": {
                      "sip": [],
                      "midurlinfo": [
                        {"filename": "F000MID_VIP.flac", "purl": "", "result": 22},
                        {"filename": "M800MID_VIP.mp3", "purl": "", "result": 22},
                        {"filename": "O800MID_VIP.ogg", "purl": "", "result": 22},
                        {"filename": "M500MID_VIP.mp3", "purl": "", "result": 22},
                        {"filename": "C400MID_VIP.m4a", "purl": "", "result": 22}
                      ]
                    }
                  }
                }
                """.trimIndent()
            )
        )

        val result = playbackService.getSongUrl(
            songMid = "SONG_VIP",
            quality = UnifiedAudioQuality.LOSSLESS,
            mediaMid = "MID_VIP"
        )
        assertTrue(result.isFailure)
        assertTrue(result.exceptionOrNull() is AppError.BizError)
    }

    @Test
    fun `未登录路径直接返回 Unauthorized 且不发网络请求`() = runTest {
        val result = router.resolvePlayback(TrackId.qq("SONG_NO_LOGIN"), UnifiedAudioQuality.EXHIGH)
        assertTrue(result.isFailure)
        assertEquals(AppError.Unauthorized, result.exceptionOrNull())
        assertEquals(0, server.requestCount)
    }

    @Test
    fun `歌曲详情解析各档文件尺寸计算可用音质且缺失 mediaMid 时兜底`() = runTest {
        server.enqueue(
            MockResponse().setBody(
                """
                {
                  "code": 0,
                  "req_0": {
                    "code": 0,
                    "data": {
                      "track_info": {
                        "id": 999,
                        "mid": "TRACK_MID_ONLY",
                        "title": "无 media_mid 曲目",
                        "singer": [{"name": "歌手A"}],
                        "album": {"title": "专辑A"},
                        "interval": 185,
                        "file": {
                          "size_hires": 55000000,
                          "size_flac": 30000000,
                          "size_320mp3": 7400000,
                          "size_128mp3": 2960000
                        }
                      }
                    }
                  }
                }
                """.trimIndent()
            )
        )
        server.enqueue(
            MockResponse().setBody(
                """
                {
                  "code": 0,
                  "req_0": {
                    "code": 0,
                    "data": {
                      "track_info": {
                        "id": 1000,
                        "mid": "TRACK_STD_ONLY",
                        "file": {
                          "size_128mp3": 2000000
                        }
                      }
                    }
                  }
                }
                """.trimIndent()
            )
        )

        val detail = playbackService.getSongDetail("INPUT_MID").getOrThrow()
        assertEquals("TRACK_MID_ONLY", detail.mediaMid)
        assertEquals(UnifiedAudioQuality.HIRES, detail.highestQuality)
        assertEquals(185_000L, detail.durationMs)
        assertEquals(listOf("歌手A"), detail.singers)
        assertEquals("专辑A", detail.albumName)

        val levels = router.getQualityLevels(listOf(TrackId.qq("TRACK_STD_ONLY"))).getOrThrow()
        assertEquals(UnifiedAudioQuality.STANDARD, levels[TrackId.qq("TRACK_STD_ONLY")])
    }

    @Test
    fun `getSongDetail 失败时 getSongUrl 兜底使用 songMid 作为 mediaMid`() = runTest {
        loginQqAccount()
        server.enqueue(MockResponse().setResponseCode(500))
        server.enqueue(
            MockResponse().setBody(
                """
                {
                  "code": 0,
                  "req_0": {
                    "code": 0,
                    "data": {
                      "sip": [],
                      "midurlinfo": [
                        {"filename": "M500FALLBACK_MID.mp3", "purl": "M500FALLBACK_MID.mp3?vkey=OK"}
                      ]
                    }
                  }
                }
                """.trimIndent()
            )
        )

        val result = playbackService.getSongUrl("FALLBACK_MID", UnifiedAudioQuality.STANDARD).getOrThrow()
        assertEquals("FALLBACK_MID", result.mediaMid)
        assertEquals("${QqConfig.DEFAULT_STREAM_DOMAIN}M500FALLBACK_MID.mp3?vkey=OK", result.url)
    }

    @Test
    fun `isEnabled 为 false 时跳过播放与音质请求`() = runTest {
        loginQqAccount()
        val disabledProvider = QqPlaybackProvider(
            playbackService = playbackService,
            isEnabled = { false }
        )
        val disabledRouter = PlatformPlaybackRouter(listOf(disabledProvider))

        assertTrue(disabledRouter.resolvePlayback(TrackId.qq("ANY")).isFailure)
        assertTrue(disabledRouter.getQualityLevels(listOf(TrackId.qq("ANY"))).getOrThrow().isEmpty())
        assertEquals(0, server.requestCount)
    }

    @Test
    fun `UnifiedAudioQuality fromCode 支持 QQ 音质码映射`() {
        assertEquals(UnifiedAudioQuality.MASTER, UnifiedAudioQuality.fromCode("AI00", MusicPlatform.QQ))
        assertEquals(UnifiedAudioQuality.HIRES, UnifiedAudioQuality.fromCode("RS01", MusicPlatform.QQ))
        assertEquals(UnifiedAudioQuality.LOSSLESS, UnifiedAudioQuality.fromCode("F000", MusicPlatform.QQ))
        assertEquals(UnifiedAudioQuality.EXHIGH, UnifiedAudioQuality.fromCode("M800", MusicPlatform.QQ))
        assertEquals(UnifiedAudioQuality.EXHIGH, UnifiedAudioQuality.fromCode("O800", MusicPlatform.QQ))
        assertEquals(UnifiedAudioQuality.STANDARD, UnifiedAudioQuality.fromCode("M500", MusicPlatform.QQ))
        assertEquals(UnifiedAudioQuality.STANDARD, UnifiedAudioQuality.fromCode("C400", MusicPlatform.QQ))
    }

    @Test
    fun `歌曲详情带出歌手与专辑 MID`() {
        val detail = QqPlaybackService.parseSongDetail(
            "SONG_MID",
            json.parseToJsonElement("""{"mid":"SONG_MID","singer":[{"mid":"SINGER_MID","name":"歌手"}],"album":{"id":1,"mid":"ALBUM_MID","name":"专辑"}}""").jsonObject
        )
        assertEquals(AlbumId.of(MusicPlatform.QQ, "ALBUM_MID"), detail.albumId)
        assertEquals(listOf(ArtistId.of(MusicPlatform.QQ, "SINGER_MID")), detail.artists.map { it.id })
        assertEquals(listOf("歌手"), detail.singers)
    }

    @Test
    fun `起播来源按平台记录且去重键互不影响`() = runTest {
        val preferences = PlaybackPreferences(InMemoryPreferencesStore())
        val recentRouter = PlatformPlaybackRouter(emptyList(), playbackPreferences = preferences)
        fun meta(platform: MusicPlatform, name: String) = PlaybackTrackMeta(
            playSource = PlaySource(PlaySource.Kind.PLAYLIST, 0L, name, platform = platform, rawId = "100")
        )

        recentRouter.reportPlayStart(TrackId.qq("A"), meta(MusicPlatform.QQ, "QQ 歌单"))
        recentRouter.reportPlayStart(TrackId.kugou("B"), meta(MusicPlatform.KUGOU, "酷狗歌单"))
        recentRouter.reportPlayStart(TrackId.qq("C"), meta(MusicPlatform.QQ, "QQ 歌单改名"))

        assertEquals(
            listOf(MusicPlatform.KUGOU to "酷狗歌单", MusicPlatform.QQ to "QQ 歌单"),
            preferences.recentPlaylists.first().map { it.platform to it.name }
        )
    }

    @Test
    fun `QQ 开关关闭时不记录起播来源`() = runTest {
        val preferences = PlaybackPreferences(InMemoryPreferencesStore())
        val recentRouter = PlatformPlaybackRouter(
            emptyList(),
            playbackPreferences = preferences,
            enablement = PlatformEnablement { false }
        )

        recentRouter.reportPlayStart(
            TrackId.qq("A"),
            PlaybackTrackMeta(
                playSource = PlaySource(PlaySource.Kind.ALBUM, 0L, "专辑", platform = MusicPlatform.QQ, rawId = "100")
            )
        )

        assertTrue(preferences.recentPlaylists.first().isEmpty())
    }
}
