package com.lin0721.linmusic.core.qq

import com.lin0721.linmusic.core.auth.StoredAccount
import com.lin0721.linmusic.core.auth.UserPreferences
import com.lin0721.linmusic.core.deeplink.LinkPreviewResolver
import com.lin0721.linmusic.core.deeplink.SongLinkTarget
import com.lin0721.linmusic.core.network.AppError
import com.lin0721.linmusic.core.network.ResourceProvider
import com.lin0721.linmusic.core.platform.AlbumId
import com.lin0721.linmusic.core.platform.ArtistId
import com.lin0721.linmusic.core.platform.PlatformEnablement
import com.lin0721.linmusic.core.platform.PlaylistId
import com.lin0721.linmusic.core.platform.TrackId
import com.lin0721.linmusic.core.platform.UnifiedAudioQuality
import com.lin0721.linmusic.core.platform.repository.PlatformAlbumRouter
import com.lin0721.linmusic.core.platform.repository.PlatformArtistRouter
import com.lin0721.linmusic.core.platform.repository.PlatformSearchRouter
import com.lin0721.linmusic.core.platform.repository.QqPlatformAlbumRepository
import com.lin0721.linmusic.core.platform.repository.QqPlatformArtistRepository
import com.lin0721.linmusic.core.platform.repository.QqPlatformSearchRepository
import com.lin0721.linmusic.core.platform.repository.UnifiedSearchResultItem
import com.lin0721.linmusic.core.platform.repository.UnifiedSearchSuggestion
import com.lin0721.linmusic.core.platform.repository.UnifiedSearchType
import com.lin0721.linmusic.core.player.data.PlaybackRepository
import com.lin0721.linmusic.core.source.ExternalTrack
import com.lin0721.linmusic.core.source.MusicPlatform
import com.lin0721.linmusic.core.source.PlatformSearchProvider
import com.lin0721.linmusic.feature.artist.data.ArtistRepository
import com.lin0721.linmusic.feature.playlist.data.PlaylistRepository
import com.lin0721.linmusic.feature.podcast.ui.InMemoryPreferencesStore
import com.lin0721.linmusic.feature.search.data.SearchRepository
import com.lin0721.linmusic.feature.search.store.SearchResultsStore
import com.lin0721.linmusic.feature.search.ui.ExternalSearchUiState
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.int
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.long
import okhttp3.OkHttpClient
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.lang.reflect.Proxy
import java.util.concurrent.TimeUnit

class QqCatalogTest {

    private lateinit var server: MockWebServer
    private lateinit var store: InMemoryPreferencesStore
    private lateinit var userPreferences: UserPreferences
    private lateinit var cgiClient: QqCgiClient
    private lateinit var searchService: QqSearchService
    private lateinit var artistService: QqArtistService
    private lateinit var albumService: QqAlbumService
    private val json = Json { ignoreUnknownKeys = true }

    @Before
    fun setUp() = runTest {
        server = MockWebServer()
        server.start()
        val baseUrl = server.url("/").toString().trimEnd('/')
        val config = QqConfig(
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
        searchService = QqSearchService(cgiClient, searchIdProvider = { "999999" })
        artistService = QqArtistService(cgiClient, userPreferences)
        albumService = QqAlbumService(cgiClient, userPreferences)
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
    fun `QqTrackMapper 正常转换歌曲歌手专辑歌单并防御缺字段与类型异常`() {
        val songJson = json.parseToJsonElement(
            """
            {
              "id": 97773,
              "mid": "0039MnYb0qxYhV",
              "title": "晴天",
              "singer": [{"id": 4558, "mid": "0025NhlN2yWrP4", "name": "周杰伦"}],
              "album": {"id": 8220, "mid": "000MkMni19ClKG", "name": "叶惠美", "time_public": "2003-07-31"},
              "interval": 269,
              "file": {
                "media_mid": "0039MnYb0qxYhV",
                "size_flac": 29000000,
                "size_320mp3": 10760000
              },
              "pay": {"pay_play": 1}
            }
            """.trimIndent()
        ).jsonObject

        val track = QqTrackMapper.toUnifiedTrack(songJson)!!
        assertEquals(TrackId.qq("0039MnYb0qxYhV"), track.id)
        assertEquals("qq:0039MnYb0qxYhV", track.id.canonical)
        assertEquals("晴天", track.name)
        assertEquals("周杰伦", track.artistNames)
        assertEquals(ArtistId.of(MusicPlatform.QQ, "0025NhlN2yWrP4"), track.artists.first().id)
        assertEquals(AlbumId.of(MusicPlatform.QQ, "000MkMni19ClKG"), track.album?.id)
        assertEquals("https://y.gtimg.cn/music/photo_new/T002R300x300M000000MkMni19ClKG.jpg", track.coverUrl)
        assertEquals(269_000L, track.durationMs)
        assertEquals(UnifiedAudioQuality.LOSSLESS, track.maxQuality)
        assertEquals(1, track.fee)
        assertEquals(97773L, track.qqSongId)

        // 缺少 mid/name 返回 null
        assertNull(QqTrackMapper.toUnifiedTrack(json.parseToJsonElement("""{"name":"缺MID"}""").jsonObject))
        assertNull(QqTrackMapper.toUnifiedTrack(json.parseToJsonElement("""{"mid":"ONLY_MID"}""").jsonObject))

        // 类型异常：singer 为字符串、album 为数组、interval 为非法字符串、file 为 null
        val malformed = json.parseToJsonElement(
            """
            {
              "mid": "BAD_MID",
              "name": "异常曲目",
              "singer": "not-an-array",
              "album": [],
              "interval": "abc",
              "file": null,
              "pay": 123
            }
            """.trimIndent()
        ).jsonObject
        val safeTrack = QqTrackMapper.toUnifiedTrack(malformed)!!
        assertEquals(TrackId.qq("BAD_MID"), safeTrack.id)
        assertTrue(safeTrack.artists.isEmpty())
        assertNull(safeTrack.album)
        assertEquals(0L, safeTrack.durationMs)
        assertNull(safeTrack.maxQuality)

        val playlist = QqTrackMapper.toUnifiedPlaylist(
            json.parseToJsonElement(
                """
                {
                  "dissid": "123456",
                  "dissname": "夜听精选",
                  "imgurl": "https://img.example.com/p.jpg",
                  "listennum": 9999,
                  "song_count": 20,
                  "nickname": "小Q"
                }
                """.trimIndent()
            ).jsonObject
        )!!
        assertEquals(PlaylistId.of(MusicPlatform.QQ, "123456"), playlist.id)
        assertEquals("夜听精选", playlist.name)
        assertEquals(9999L, playlist.playCount)
        assertEquals(20, playlist.trackCount)
        assertEquals("小Q", playlist.creator?.nickname)
    }

    @Test
    fun `QQ 歌曲按播放开关和付费标记判断能否播放`() {
        fun playable(fields: String): Boolean = QqTrackMapper.toUnifiedTrack(
            json.parseToJsonElement("""{"mid": "M1", "name": "歌曲"$fields}""").jsonObject
        )!!.playable

        // 取自真实接口的字段组合
        assertTrue(playable(""", "status": 31, "action": {"switch": 81683}, "pay": {"pay_play": 0}"""))
        assertTrue(playable(""", "status": 0, "action": {"switch": 16897793}, "pay": {"pay_play": 1}"""))
        assertFalse(playable(""", "status": 0, "action": {"switch": 134283265}, "pay": {"pay_play": 0}"""))
        assertFalse(playable(""", "status": 0, "action": {"switch": 1}"""))

        // 开关缺失或类型异常时不置灰
        assertTrue(playable(""))
        assertTrue(playable(""", "action": {}"""))
        assertTrue(playable(""", "action": {"switch": "abc"}, "pay": 123"""))
    }

    @Test
    fun `QqSearchService 支持单曲歌手专辑歌单四类搜索及分页`() = runTest {
        server.enqueue(
            MockResponse().setBody(
                """
                {
                  "code": 0,
                  "req_0": {
                    "code": 0,
                    "data": {
                      "meta": {"nextpage": 2, "sum": 50, "perpage": 20},
                      "body": {
                        "item_song": [
                          {
                            "id": 1,
                            "mid": "S1",
                            "title": "曲目一",
                            "singer": [{"mid": "A1", "name": "歌手一"}],
                            "album": {"mid": "AL1", "name": "专辑一"},
                            "interval": 200
                          }
                        ]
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
                      "meta": {"nextpage": -1, "sum": 1},
                      "body": {
                        "singer": [
                          {"singerID": 10, "singerMid": "A10", "singerName": "周杰伦", "songNum": 500, "albumNum": 30}
                        ]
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
                      "meta": {"nextpage": -1, "sum": 1},
                      "body": {
                        "item_album": [
                          {"albumID": 20, "albumMid": "AL20", "albumName": "范特西", "singer": "<em>周杰伦</em>", "singer_list": [{"id": 4558, "mid": "", "name": "周杰伦"}], "publishDate": "2001-09-14"}
                        ]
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
                      "meta": {"nextpage": -1, "sum": 1},
                      "body": {
                        "item_songlist": [
                          {"dissid": 30, "dissname": "<em>周杰伦</em>合集", "song_count": 50, "listennum": 12000}
                        ]
                      }
                    }
                  }
                }
                """.trimIndent()
            )
        )

        val repo = QqPlatformSearchRepository(searchService)

        val songPage = repo.search(MusicPlatform.QQ, "周杰伦", UnifiedSearchType.SONG, offset = 20, limit = 20)
            .first().getOrThrow()
        assertTrue(songPage.hasMore)
        assertEquals(50, songPage.totalCount)
        assertEquals(TrackId.qq("S1"), (songPage.items.first() as UnifiedSearchResultItem.SongItem).track.id)

        val req1 = json.parseToJsonElement(server.takeRequest().body.readUtf8()).jsonObject["req_0"]!!.jsonObject
        assertEquals("music.search.SearchCgiService", req1["module"]!!.jsonPrimitive.content)
        assertEquals("DoSearchForQQMusicMobile", req1["method"]!!.jsonPrimitive.content)
        assertEquals(0, req1["param"]!!.jsonObject["search_type"]!!.jsonPrimitive.int)
        assertEquals(2, req1["param"]!!.jsonObject["page_num"]!!.jsonPrimitive.int)

        val singerPage = repo.search(MusicPlatform.QQ, "周杰伦", UnifiedSearchType.ARTIST).first().getOrThrow()
        assertFalse(singerPage.hasMore)
        val singerItem = singerPage.items.first() as UnifiedSearchResultItem.ArtistItem
        assertEquals("周杰伦", singerItem.artist.name)
        assertEquals(500, singerItem.songCount)
        assertEquals(30, singerItem.albumCount)

        val albumPage = repo.search(MusicPlatform.QQ, "范特西", UnifiedSearchType.ALBUM).first().getOrThrow()
        val albumItem = albumPage.items.first() as UnifiedSearchResultItem.AlbumItem
        assertEquals("范特西", albumItem.album.name)
        assertEquals("周杰伦", albumItem.album.artists.first().name)
        assertEquals(null, albumItem.album.artists.first().id)

        val playlistPage = repo.search(MusicPlatform.QQ, "合集", UnifiedSearchType.PLAYLIST).first().getOrThrow()
        val playlistItem = playlistPage.items.first() as UnifiedSearchResultItem.PlaylistItem
        assertEquals(PlaylistId.of(MusicPlatform.QQ, "30"), playlistItem.playlist.id)
        assertEquals("周杰伦合集", playlistItem.playlist.name)
    }

    @Test
    fun `歌词搜索把字面换行符还原为换行`() = runTest {
        server.enqueue(
            MockResponse().setBody(
                """{"code":0,"req_0":{"code":0,"data":{"body":{"item_song":[{"mid":"m1","name":"晴天","content":"第一句\\n第二句"}]}}}}"""
            )
        )

        val page = searchService.search("第一句", QqSearchType.LYRIC).getOrThrow()

        assertEquals("第一句\n第二句", page.lyrics.single().lyricSnippet)
    }

    @Test
    fun `QqSearchService 支持联想与热搜`() = runTest {
        server.enqueue(
            MockResponse().setBody(
                """
                {
                  "code": 0,
                  "req_0": {
                    "code": 0,
                    "data": {
                      "items": [
                        {"hint": "七里香", "hint_hilight": "<em>七里香</em>", "type": 0}
                      ]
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
                      "vec_hotkey": [
                        {"query": "稻香", "title": "稻香", "score": "100", "description": "飙升"}
                      ]
                    }
                  }
                }
                """.trimIndent()
            )
        )

        val repo = QqPlatformSearchRepository(searchService)
        val suggestions = repo.getSuggestions(MusicPlatform.QQ, "七").first().getOrThrow()
        assertEquals(1, suggestions.size)
        assertEquals("七里香", (suggestions.first() as UnifiedSearchSuggestion.Keyword).text)

        val hot = repo.getHotSearches(MusicPlatform.QQ).first().getOrThrow()
        assertEquals(1, hot.size)
        assertEquals("稻香", hot.first().keyword)
        assertEquals(100, hot.first().score)
    }

    @Test
    fun `QqArtistService 支持详情歌曲专辑与相似歌手`() = runTest {
        server.enqueue(
            MockResponse().setBody(
                """
                {
                  "code": 0,
                  "req_0": {
                    "code": 0,
                    "data": {
                      "singer_list": [
                        {
                          "basic_info": {"singer_id": 4558, "singer_mid": "0025NhlN2yWrP4", "name": "周杰伦"},
                          "ex_info": {"desc": "华语流行歌手", "foreign_name": "Jay Chou"},
                          "pic": {"pic": "https://img.example.com/a.jpg", "big_black": "https://img.example.com/bg.jpg"}
                        }
                      ]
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
                      "totalNum": 2,
                      "songList": [
                        {"songInfo": {"mid": "S1", "title": "歌1", "interval": 180}}
                      ]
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
                      "total": 1,
                      "albumList": [
                        {"albumID": 100, "albumMid": "AL100", "albumName": "七里香"}
                      ]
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
                      "singerlist": [
                        {"singerId": 1, "singerMid": "SIM1", "singerName": "林俊杰"}
                      ]
                    }
                  }
                }
                """.trimIndent()
            )
        )

        val repo = QqPlatformArtistRepository(artistService)
        val artistId = ArtistId.of(MusicPlatform.QQ, "0025NhlN2yWrP4")

        val detail = repo.getArtistDetail(artistId).first().getOrThrow()
        assertEquals("周杰伦", detail.name)
        assertEquals("华语流行歌手", detail.briefDesc)
        assertEquals(listOf("Jay Chou"), detail.alias)

        val songsPage = repo.getArtistAllSongs(artistId, offset = 0, limit = 1).first().getOrThrow()
        assertEquals(1, songsPage.songs.size)
        assertTrue(songsPage.hasMore)

        val albumsPage = repo.getArtistAlbums(artistId, offset = 0, limit = 10).first().getOrThrow()
        assertEquals("七里香", albumsPage.albums.first().name)
        assertFalse(albumsPage.hasMore)

        val similar = repo.getSimilarArtists(artistId).first().getOrThrow()
        assertEquals("林俊杰", similar.first().name)
    }

    @Test
    fun `QqArtistService 关注与状态查询参数正确`() = runTest {
        loginQqAccount()
        server.enqueue(cgiResponse("""{"code":0}"""))
        server.enqueue(cgiResponse("""{"code":0}"""))
        server.enqueue(cgiResponse("""{"map_singer_status":{"SINGER_MID":1}}"""))
        server.enqueue(cgiResponse("""{"map_singer_status":{}}"""))

        assertTrue(artistService.setArtistFollowed("SINGER_MID", true).isSuccess)
        assertTrue(artistService.setArtistFollowed("SINGER_MID", false).isSuccess)
        assertEquals(true, artistService.isArtistFollowed("SINGER_MID").getOrThrow())
        assertEquals(false, artistService.isArtistFollowed("SINGER_MID").getOrThrow())

        listOf(0, 1).forEach { opertype ->
            val body = json.parseToJsonElement(server.takeRequest().body.readUtf8()).jsonObject
            val comm = body["comm"]!!.jsonObject
            assertEquals(20, comm["ct"]!!.jsonPrimitive.int)
            assertEquals(2276, comm["cv"]!!.jsonPrimitive.int)
            assertEquals("wk_v17", comm["platform"]!!.jsonPrimitive.content)
            assertEquals(1, comm["needNewCode"]!!.jsonPrimitive.int)
            val req = body["req_0"]!!.jsonObject
            assertEquals("Concern.ConcernSystemServer", req["module"]!!.jsonPrimitive.content)
            assertEquals("cgi_concern_user_v2", req["method"]!!.jsonPrimitive.content)
            val param = req["param"]!!.jsonObject
            assertEquals(opertype, param["opertype"]!!.jsonPrimitive.int)
            assertEquals(0, param["source"]!!.jsonPrimitive.int)
            assertEquals(1, param["encrypt_singerid"]!!.jsonPrimitive.int)
            val user = param["userinfo"]!!.jsonObject
            assertEquals(1, user["usertype"]!!.jsonPrimitive.int)
            assertEquals("SINGER_MID", user["userid"]!!.jsonPrimitive.content)
        }
        val statusReq = json.parseToJsonElement(server.takeRequest().body.readUtf8()).jsonObject["req_0"]!!.jsonObject
        assertEquals("cgi_qry_concern_status", statusReq["method"]!!.jsonPrimitive.content)
        val statusParam = statusReq["param"]!!.jsonObject
        assertEquals(5, statusParam["opertype"]!!.jsonPrimitive.int)
        assertEquals(1, statusParam["encrypt_singerid"]!!.jsonPrimitive.int)
        val user = statusParam["vec_userinfo"]!!.jsonArray.single().jsonObject
        assertEquals(1, user["usertype"]!!.jsonPrimitive.int)
        assertEquals("SINGER_MID", user["userid"]!!.jsonPrimitive.content)
    }

    @Test
    fun `QqArtistService 业务 code 非 0 或缺失判为失败且不重发`() = runTest {
        loginQqAccount()
        server.enqueue(cgiResponse("""{"code":10}"""))
        server.enqueue(cgiResponse("{}"))

        assertTrue(artistService.setArtistFollowed("SINGER_MID", true).exceptionOrNull() is AppError.BizError)
        assertTrue(artistService.setArtistFollowed("SINGER_MID", true).exceptionOrNull() is AppError.BizError)
        assertEquals(2, server.requestCount)
    }

    @Test
    fun `QqArtistService 未登录时关注与状态查询均不发请求`() = runTest {
        assertEquals(false, artistService.isArtistFollowed("SINGER_MID").getOrThrow())
        assertEquals(AppError.Unauthorized, artistService.setArtistFollowed("SINGER_MID", true).exceptionOrNull())
        assertEquals(0, server.requestCount)
    }

    private fun cgiResponse(data: String): MockResponse =
        MockResponse().setBody("""{"code":0,"req_0":{"code":0,"data":$data}}""")

    @Test
    fun `QqAlbumService 详情与歌曲参数区分大小写且未登录收藏返回 Unauthorized`() = runTest {
        server.enqueue(
            MockResponse().setBody(
                """
                {
                  "code": 0,
                  "req_0": {
                    "code": 0,
                    "data": {
                      "basicInfo": {
                        "albumID": 8220,
                        "albumMid": "000MkMni19ClKG",
                        "albumName": "叶惠美",
                        "publishDate": "2003-07-31",
                        "desc": "经典专辑",
                        "language": "国语"
                      },
                      "singer": {
                        "singerList": [{"mid": "0025NhlN2yWrP4", "name": "周杰伦"}]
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
                      "albumMid": "000MkMni19ClKG",
                      "totalNum": 1,
                      "songList": [
                        {"songInfo": {"mid": "S_QT", "title": "晴天", "interval": 269}}
                      ]
                    }
                  }
                }
                """.trimIndent()
            )
        )

        val repo = QqPlatformAlbumRepository(albumService)
        val albumId = AlbumId.of(MusicPlatform.QQ, "000MkMni19ClKG")

        val detail = repo.getAlbumDetail(albumId).first().getOrThrow()
        assertEquals("叶惠美", detail.name)
        assertEquals(1, detail.tracks.size)
        assertEquals(TrackId.qq("S_QT"), detail.tracks.first().id)

        val detailReq = json.parseToJsonElement(server.takeRequest().body.readUtf8()).jsonObject["req_0"]!!.jsonObject
        assertEquals("000MkMni19ClKG", detailReq["param"]!!.jsonObject["albumMId"]!!.jsonPrimitive.content)

        val songReq = json.parseToJsonElement(server.takeRequest().body.readUtf8()).jsonObject["req_0"]!!.jsonObject
        assertEquals("000MkMni19ClKG", songReq["param"]!!.jsonObject["albumMid"]!!.jsonPrimitive.content)
        assertEquals(2, songReq["param"]!!.jsonObject["order"]!!.jsonPrimitive.int)

        // 未登录收藏直接返回 Unauthorized
        val unauth = repo.subscribeAlbum(albumId, true).first()
        assertEquals(AppError.Unauthorized, unauth.exceptionOrNull())
        assertEquals(0, server.requestCount - 2)

        // 已登录收藏传数字 v_albumId
        loginQqAccount()
        server.enqueue(
            MockResponse().setBody(
                """
                {
                  "code": 0,
                  "req_0": {
                    "code": 0,
                    "data": {"result": 0, "v_failedAlbumId": []}
                  }
                }
                """.trimIndent()
            )
        )
        assertTrue(repo.subscribeAlbum(AlbumId.of(MusicPlatform.QQ, "8220"), true).first().isSuccess)
        val favReq = json.parseToJsonElement(server.takeRequest().body.readUtf8()).jsonObject["req_0"]!!.jsonObject
        assertEquals("music.musicasset.AlbumFavWrite", favReq["module"]!!.jsonPrimitive.content)
        assertEquals("FavAlbum", favReq["method"]!!.jsonPrimitive.content)
        assertEquals(8220L, favReq["param"]!!.jsonObject["v_albumId"]!!.jsonArray.first().jsonPrimitive.long)
    }

    @Test
    fun `路由注册表在 QQ 关闭时返回平台已关闭错误`() = runTest {
        val disabled = PlatformEnablement { platform -> platform != MusicPlatform.QQ }
        val searchRouter = PlatformSearchRouter(
            repositories = mapOf(MusicPlatform.QQ to QqPlatformSearchRepository(searchService)),
            enablement = disabled
        )
        val artistRouter = PlatformArtistRouter(
            repositories = mapOf(MusicPlatform.QQ to QqPlatformArtistRepository(artistService)),
            enablement = disabled
        )
        val albumRouter = PlatformAlbumRouter(
            repositories = mapOf(MusicPlatform.QQ to QqPlatformAlbumRepository(albumService)),
            enablement = disabled
        )

        val searchErr = searchRouter.search(MusicPlatform.QQ, "test", UnifiedSearchType.SONG).first().exceptionOrNull()
        val artistErr = artistRouter.getArtistDetail(ArtistId.of(MusicPlatform.QQ, "A1")).first().exceptionOrNull()
        val albumErr = albumRouter.getAlbumDetail(AlbumId.of(MusicPlatform.QQ, "AL1")).first().exceptionOrNull()

        assertTrue(searchErr is IllegalStateException)
        assertTrue(artistErr is IllegalStateException)
        assertTrue(albumErr is IllegalStateException)
        assertEquals(0, server.requestCount)
    }

    @Test
    fun `LinkPreviewResolver 经 QqCgiClient 复用 QqTrackMapper 解析 QQ 单曲`() = runTest {
        server.enqueue(
            MockResponse().setBody(
                """
                {
                  "code": 0,
                  "req_0": {
                    "code": 0,
                    "data": {
                      "track_info": {
                        "id": 97773,
                        "mid": "0039MnYb0qxYhV",
                        "title": "晴天",
                        "singer": [{"mid": "0025NhlN2yWrP4", "name": "周杰伦"}],
                        "album": {"mid": "000MkMni19ClKG", "name": "叶惠美"},
                        "interval": 269
                      }
                    }
                  }
                }
                """.trimIndent()
            )
        )

        val resolver = LinkPreviewResolver(
            playbackRepository = unsupportedProxy(),
            playlistRepository = unsupportedProxy(),
            artistRepository = unsupportedProxy(),
            kugouPlaybackService = null,
            qqCgiClient = cgiClient
        )
        val preview = resolver.resolve(SongLinkTarget.ExternalSong(MusicPlatform.QQ, "0039MnYb0qxYhV"))!!
        assertEquals("晴天", preview.title)
        assertEquals("周杰伦 · 叶惠美", preview.subtitle)
        assertEquals(TrackId.qq("0039MnYb0qxYhV"), preview.queueItem?.effectiveTrackId)
        assertEquals(97773L, preview.queueItem?.external?.qqSongId)
    }

    @Test
    fun `SearchResultsStore QQ Tab 少于整页返回时翻页仍推进到第2页`() = runTest {
        server.enqueue(
            MockResponse().setBody(
                """
                {
                  "code": 0,
                  "req_0": {
                    "code": 0,
                    "data": {
                      "meta": {"nextpage": 2, "sum": 50},
                      "body": {
                        "item_song": [
                          {"id": 1, "mid": "S1", "title": "第一页曲目", "singer": [{"mid": "A1", "name": "歌手"}], "interval": 200}
                        ]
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
                      "meta": {"nextpage": -1, "sum": 50},
                      "body": {
                        "item_song": [
                          {"id": 2, "mid": "S2", "title": "第二页曲目", "singer": [{"mid": "A1", "name": "歌手"}], "interval": 210}
                        ]
                      }
                    }
                  }
                }
                """.trimIndent()
            )
        )

        val searchRouter = PlatformSearchRouter(
            repositories = mapOf(MusicPlatform.QQ to QqPlatformSearchRepository(searchService))
        )
        val store = SearchResultsStore(
            scope = this,
            repository = unsupportedProxy<SearchRepository>(),
            resourceProvider = ResourceProvider(),
            searchProviders = emptyList(),
            songQualityCache = null,
            platformSearchRouter = searchRouter,
            enabledPlatforms = MutableStateFlow(setOf(MusicPlatform.NETEASE))
        )

        store.searchExternal("周杰伦", MusicPlatform.QQ, isLoadMore = false)
        val firstState = store.externalResults.getValue(MusicPlatform.QQ)
            .first { it is ExternalSearchUiState.Success && !it.isLoadingMore } as ExternalSearchUiState.Success
        assertEquals(1, firstState.tracks.size)
        assertTrue(firstState.hasMore)

        store.searchExternal("周杰伦", MusicPlatform.QQ, isLoadMore = true)
        val secondState = store.externalResults.getValue(MusicPlatform.QQ)
            .first { it is ExternalSearchUiState.Success && !it.isLoadingMore && it.tracks.size == 2 } as ExternalSearchUiState.Success
        assertEquals(2, secondState.tracks.size)
        assertFalse(secondState.hasMore)

        val req1 = json.parseToJsonElement(server.takeRequest().body.readUtf8()).jsonObject["req_0"]!!.jsonObject
        val req2 = json.parseToJsonElement(server.takeRequest().body.readUtf8()).jsonObject["req_0"]!!.jsonObject
        assertEquals(1, req1["param"]!!.jsonObject["page_num"]!!.jsonPrimitive.int)
        assertEquals(2, req2["param"]!!.jsonObject["page_num"]!!.jsonPrimitive.int)
    }

    @Test
    fun `SearchResultsStore QQ 平台关闭时回退到旧外部搜索提供方`() = runTest {
        val disabledRouter = PlatformSearchRouter(
            repositories = mapOf(MusicPlatform.QQ to QqPlatformSearchRepository(searchService)),
            enablement = PlatformEnablement { platform -> platform != MusicPlatform.QQ }
        )
        val fallbackProvider = object : PlatformSearchProvider {
            override val platform: MusicPlatform = MusicPlatform.QQ
            override suspend fun search(keyword: String, offset: Int, limit: Int): List<ExternalTrack> = listOf(
                ExternalTrack(
                    id = "FALLBACK_MID",
                    name = "回退曲目",
                    artists = "回退歌手",
                    platform = MusicPlatform.QQ
                )
            )
        }
        val store = SearchResultsStore(
            scope = this,
            repository = unsupportedProxy<SearchRepository>(),
            resourceProvider = ResourceProvider(),
            searchProviders = listOf(fallbackProvider),
            songQualityCache = null,
            platformSearchRouter = disabledRouter,
            enabledPlatforms = MutableStateFlow(setOf(MusicPlatform.NETEASE))
        )

        store.searchExternal("回退", MusicPlatform.QQ, isLoadMore = false)
        val state = store.externalResults.getValue(MusicPlatform.QQ)
            .first { it is ExternalSearchUiState.Success } as ExternalSearchUiState.Success
        assertEquals("FALLBACK_MID", state.tracks.first().id)
        assertEquals(0, server.requestCount)
    }

    private inline fun <reified T> unsupportedProxy(): T =
        Proxy.newProxyInstance(
            T::class.java.classLoader,
            arrayOf(T::class.java)
        ) { _, method, _ ->
            throw UnsupportedOperationException("Unexpected call: ${method.name}")
        } as T
}
