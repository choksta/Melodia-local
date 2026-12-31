package com.lin0721.linmusic.core.qq

import com.lin0721.linmusic.core.auth.StoredAccount
import com.lin0721.linmusic.core.auth.UserPreferences
import com.lin0721.linmusic.core.comment.data.CommentSortType
import com.lin0721.linmusic.core.network.AppError
import com.lin0721.linmusic.core.platform.AlbumId
import com.lin0721.linmusic.core.platform.PlatformCapabilities
import com.lin0721.linmusic.core.platform.PlaylistId
import com.lin0721.linmusic.core.platform.TrackId
import com.lin0721.linmusic.core.platform.repository.CommentTarget
import com.lin0721.linmusic.core.platform.repository.PlaylistCategorySort
import com.lin0721.linmusic.core.platform.repository.QqPlatformCommentRepository
import com.lin0721.linmusic.core.platform.repository.QqPlatformDiscoverRepository
import com.lin0721.linmusic.core.platform.repository.UnifiedPlaylistTag
import com.lin0721.linmusic.core.source.MusicPlatform
import com.lin0721.linmusic.feature.podcast.ui.InMemoryPreferencesStore
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.int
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
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.time.ZoneId
import java.util.concurrent.TimeUnit

class QqDiscoverAndCommentTest {

    private lateinit var server: MockWebServer
    private lateinit var store: InMemoryPreferencesStore
    private lateinit var userPreferences: UserPreferences
    private lateinit var cgiClient: QqCgiClient
    private lateinit var discoverService: QqDiscoverService
    private lateinit var commentService: QqCommentService
    private val json = Json { ignoreUnknownKeys = true }

    @Before
    fun setUp() {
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
        discoverService = QqDiscoverService(cgiClient, userPreferences)
        commentService = QqCommentService(cgiClient, userPreferences)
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
    fun `日推未登录直接返回 Unauthorized 且不发起网络请求`() = runTest {
        val repo = QqPlatformDiscoverRepository(discoverService)
        val result = repo.getDailyRecommendSongs(MusicPlatform.QQ).first()
        assertTrue(result.exceptionOrNull() is AppError.Unauthorized)
        assertEquals(0, server.requestCount)
    }

    @Test
    fun `日推已登录携带 dirid 202 并转换歌曲`() = runTest {
        loginQqAccount()
        server.enqueue(
            MockResponse().setBody(
                """
                {
                  "code": 0,
                  "req_0": {
                    "code": 0,
                    "data": {
                      "songlist": [
                        {
                          "id": 97773,
                          "mid": "0039MnYb0qxYhV",
                          "name": "晴天",
                          "interval": 269,
                          "singer": [{"id": 4558, "mid": "0025NhlN2yWrP4", "name": "周杰伦"}],
                          "album": {"id": 8220, "mid": "000MkMni19ClKG", "name": "叶惠美"}
                        }
                      ]
                    }
                  }
                }
                """.trimIndent()
            )
        )
        val repo = QqPlatformDiscoverRepository(discoverService)
        val daily = repo.getDailyRecommendSongs(MusicPlatform.QQ).first().getOrThrow()

        assertEquals(1, daily.size)
        assertEquals(TrackId.qq("0039MnYb0qxYhV"), daily[0].track.id)
        assertEquals("晴天", daily[0].track.name)
        assertEquals("周杰伦", daily[0].track.artistNames)

        val reqJson = json.parseToJsonElement(server.takeRequest().body.readUtf8()).jsonObject
        val req0 = reqJson["req_0"]!!.jsonObject
        assertEquals("music.srfDissInfo.aiDissInfo", req0["module"]!!.jsonPrimitive.content)
        assertEquals("uniform_get_Dissinfo", req0["method"]!!.jsonPrimitive.content)
        assertEquals(202, req0["param"]!!.jsonObject["dirid"]!!.jsonPrimitive.int)
    }

    @Test
    fun `私人电台请求并解析曲目列表`() = runTest {
        server.enqueue(
            MockResponse().setBody(
                """
                {
                  "code": 0,
                  "req_0": {
                    "code": 0,
                    "data": {
                      "tracks": [
                        {
                          "id": 1001,
                          "mid": "00RADIO1",
                          "title": "电台曲目",
                          "interval": 210,
                          "singer": [{"mid": "00S1", "name": "歌手甲"}],
                          "album": {"mid": "00A1", "name": "专辑甲"}
                        }
                      ]
                    }
                  }
                }
                """.trimIndent()
            )
        )
        val repo = QqPlatformDiscoverRepository(discoverService)
        val tracks = repo.getPersonalFmSongs(MusicPlatform.QQ).first().getOrThrow()

        assertEquals(1, tracks.size)
        assertEquals("00RADIO1", tracks[0].id.rawId)
        assertEquals("电台曲目", tracks[0].name)

        val req0 = json.parseToJsonElement(server.takeRequest().body.readUtf8()).jsonObject["req_0"]!!.jsonObject
        assertEquals("music.radioProxy.MbTrackRadioSvr", req0["module"]!!.jsonPrimitive.content)
        assertEquals("get_radio_track", req0["method"]!!.jsonPrimitive.content)
    }

    @Test
    fun `推荐歌单解析嵌套封面与分页标记`() = runTest {
        server.enqueue(
            MockResponse().setBody(
                """
                {
                  "code": 0,
                  "req_0": {
                    "code": 0,
                    "data": {
                      "HasMore": true,
                      "FromLimit": 20,
                      "List": [
                        {
                          "Playlist": {
                            "basic": {
                              "tid": 789123,
                              "title": "华语精选",
                              "cover": {"default_url": "https://example.com/pl.jpg"},
                              "song_cnt": 50,
                              "play_cnt": 123456,
                              "creator": {"nick": "歌单达人", "encrypt_uin": "owvK"}
                            }
                          }
                        }
                      ]
                    }
                  }
                }
                """.trimIndent()
            )
        )
        val repo = QqPlatformDiscoverRepository(discoverService)
        val page = repo.getRecommendedPlaylists(MusicPlatform.QQ, page = 2, pageSize = 10).first().getOrThrow()

        assertTrue(page.hasMore)
        assertEquals(1, page.playlists.size)
        assertEquals(PlaylistId.of(MusicPlatform.QQ, "789123"), page.playlists[0].id)
        assertEquals("华语精选", page.playlists[0].name)
        assertEquals("https://example.com/pl.jpg", page.playlists[0].coverUrl)
        assertEquals("歌单达人", page.playlists[0].creator?.nickname)
        assertEquals(50, page.playlists[0].trackCount)

        val req0 = json.parseToJsonElement(server.takeRequest().body.readUtf8()).jsonObject["req_0"]!!.jsonObject
        assertEquals("music.playlist.PlaylistSquare", req0["module"]!!.jsonPrimitive.content)
        assertEquals("GetRecommendFeed", req0["method"]!!.jsonPrimitive.content)
        assertEquals(10, req0["param"]!!.jsonObject["From"]!!.jsonPrimitive.int)
        assertEquals(10, req0["param"]!!.jsonObject["Size"]!!.jsonPrimitive.int)
    }

    @Test
    fun `新歌与新碟及首页卡片正确请求并解析`() = runTest {
        server.enqueue(
            MockResponse().setBody(
                """
                {
                  "code": 0,
                  "req_0": {
                    "code": 0,
                    "data": {
                      "songlist": [
                        {"id": 11, "mid": "00NEWSONG", "name": "新歌一", "interval": 180, "singer": [{"name": "歌手"}]}
                      ]
                    }
                  }
                }
                """.trimIndent()
            )
        )
        val newSongs = discoverService.getNewSongs(type = 5).getOrThrow()
        assertEquals(1, newSongs.size)
        assertEquals("00NEWSONG", newSongs[0].id.rawId)
        val songReq0 = json.parseToJsonElement(server.takeRequest().body.readUtf8()).jsonObject["req_0"]!!.jsonObject
        assertEquals("newsong.NewSongServer", songReq0["module"]!!.jsonPrimitive.content)
        assertEquals("get_new_song_info", songReq0["method"]!!.jsonPrimitive.content)

        server.enqueue(
            MockResponse().setBody(
                """
                {
                  "code": 0,
                  "req_0": {
                    "code": 0,
                    "data": {
                      "total": 42,
                      "albums": [
                        {"id": 22, "mid": "00NEWALBUM", "name": "新专辑", "release_time": "2026-12-01", "singers": [{"name": "专辑歌手"}]}
                      ]
                    }
                  }
                }
                """.trimIndent()
            )
        )
        val newAlbums = discoverService.getNewAlbums(area = 1, page = 1, num = 20).getOrThrow()
        assertEquals(42, newAlbums.total)
        assertEquals(1, newAlbums.albums.size)
        assertEquals(AlbumId.of(MusicPlatform.QQ, "00NEWALBUM"), newAlbums.albums[0].id)
        val albumReq0 = json.parseToJsonElement(server.takeRequest().body.readUtf8()).jsonObject["req_0"]!!.jsonObject
        assertEquals("newalbum.NewAlbumServer", albumReq0["module"]!!.jsonPrimitive.content)
        assertEquals("get_new_album_info", albumReq0["method"]!!.jsonPrimitive.content)

        server.enqueue(
            MockResponse().setBody(
                """
                {
                  "code": 0,
                  "req_0": {
                    "code": 0,
                    "data": {
                      "v_shelf": [
                        {
                          "id": 1,
                          "title_content": "",
                          "title_template": "猜你喜欢",
                          "v_niche": [
                            {
                              "id": 10,
                              "v_card": [
                                {
                                  "type": 500,
                                  "jumptype": 10014,
                                  "id": "90012345",
                                  "subid": "",
                                  "title": "精选推荐歌单",
                                  "subtitle": "副标题",
                                  "cover": "http://y.gtimg.cn/pl.jpg",
                                  "cnt": 65432
                                },
                                {
                                  "type": 500,
                                  "id": "90012345",
                                  "title": "重复歌单应去重"
                                },
                                {
                                  "type": 300,
                                  "jumptype": 10012,
                                  "id": "video_1",
                                  "title": "视频应忽略"
                                },
                                {
                                  "type": -1,
                                  "id": "https://y.qq.com/web",
                                  "title": "网页应忽略"
                                },
                                {
                                  "type": 999,
                                  "id": "unknown_1",
                                  "title": "未知类型应忽略"
                                }
                              ]
                            }
                          ]
                        }
                      ]
                    }
                  }
                }
                """.trimIndent()
            )
        )
        val homeFeed = discoverService.getHomeFeed().getOrThrow()
        assertEquals(1, homeFeed.shelves.size)
        assertEquals("猜你喜欢", homeFeed.shelves[0].title)
        assertEquals(1, homeFeed.playlists.size)
        assertEquals(PlaylistId.of(MusicPlatform.QQ, "90012345"), homeFeed.playlists[0].id)
        assertEquals("精选推荐歌单", homeFeed.playlists[0].name)
        assertEquals("https://y.gtimg.cn/pl.jpg", homeFeed.playlists[0].coverUrl)
        assertEquals(65432L, homeFeed.playlists[0].playCount)
        val feedReq0 = json.parseToJsonElement(server.takeRequest().body.readUtf8()).jsonObject["req_0"]!!.jsonObject
        assertEquals("music.recommend.RecommendFeed", feedReq0["module"]!!.jsonPrimitive.content)
        assertEquals("get_recommend_feed", feedReq0["method"]!!.jsonPrimitive.content)
    }

    @Test
    fun `排行榜列表过滤 MV 榜并转换换行与 https 封面`() = runTest {
        server.enqueue(
            MockResponse().setBody(
                """
                {
                  "code": 0,
                  "req_0": {
                    "code": 0,
                    "data": {
                      "group": [
                        {
                          "groupId": 0,
                          "groupName": "巅峰榜",
                          "toplist": [
                            {
                              "topId": 26,
                              "title": "热歌榜",
                              "intro": "第一行<br>第二行<BR/>第三行",
                              "period": "2026_12",
                              "updateTime": "2026-12-23",
                              "updateTips": "每日更新",
                              "totalNum": 300,
                              "headPicUrl": "http://y.gtimg.cn/head.jpg",
                              "frontPicUrl": "http://y.gtimg.cn/front.jpg",
                              "musichallPicUrl": "http://y.gtimg.cn/mh.jpg",
                              "song": [
                                {"rank": 1, "title": "晴天", "singerName": "周杰伦", "cover": "http://y.gtimg.cn/s1.jpg"},
                                {"rank": 2, "title": "无名歌", "singerName": ""}
                              ]
                            },
                            {
                              "topId": 201,
                              "title": "MV榜",
                              "frontPicUrl": "http://y.gtimg.cn/mv.jpg"
                            }
                          ]
                        },
                        {
                          "groupId": 1,
                          "groupName": "重复分组",
                          "toplist": [{"topId": 26, "title": "热歌榜"}]
                        }
                      ]
                    }
                  }
                }
                """.trimIndent()
            )
        )
        val repo = QqPlatformDiscoverRepository(discoverService)
        val ranks = repo.getRankList(MusicPlatform.QQ).first().getOrThrow()

        assertEquals(1, ranks.size)
        val rank = ranks[0]
        assertEquals(MusicPlatform.QQ, rank.platform)
        assertEquals("26", rank.id)
        assertEquals(26L, rank.rawRankId)
        assertEquals("热歌榜", rank.name)
        assertEquals("https://y.gtimg.cn/front.jpg", rank.coverUrl)
        assertEquals("每日更新", rank.updateFrequency)
        assertEquals("第一行\n第二行\n第三行", rank.intro)
        assertEquals(listOf("晴天 - 周杰伦", "无名歌"), rank.topSongs)

        val req0 = json.parseToJsonElement(server.takeRequest().body.readUtf8()).jsonObject["req_0"]!!.jsonObject
        assertEquals("musicToplist.ToplistInfoServer", req0["module"]!!.jsonPrimitive.content)
        assertEquals("GetAll", req0["method"]!!.jsonPrimitive.content)
    }

    @Test
    fun `榜单详情分页按原始条数计算 hasMore 并兼容 null 歌曲列表`() = runTest {
        server.enqueue(
            MockResponse().setBody(
                """
                {
                  "code": 0,
                  "req_0": {
                    "code": 0,
                    "data": {
                      "data": {
                        "totalNum": 300,
                        "title": "热歌榜",
                        "frontPicUrl": "http://y.gtimg.cn/front.jpg"
                      },
                      "songInfoList": [
                        {"id": 1, "mid": "00M1", "name": "歌1", "interval": 200, "singer": [{"name": "甲"}]},
                        {"mid": "", "name": "无效曲目应被过滤"}
                      ]
                    }
                  }
                }
                """.trimIndent()
            )
        )
        val repo = QqPlatformDiscoverRepository(discoverService)
        val rank = com.lin0721.linmusic.core.platform.repository.UnifiedRank(
            platform = MusicPlatform.QQ,
            id = "26",
            rawRankId = 26L,
            name = "热歌榜",
            coverUrl = ""
        )
        // offset=298 + 原始返回 2 条 == totalNum 300，因此 hasMore 为 false
        val lastPage = repo.getRankTracks(rank, page = 150, pageSize = 2).first().getOrThrow()
        assertEquals(1, lastPage.tracks.size)
        assertEquals(300, lastPage.totalCount)
        assertFalse(lastPage.hasMore)
        assertEquals("https://y.gtimg.cn/front.jpg", lastPage.rank.coverUrl)

        val reqParam = json.parseToJsonElement(server.takeRequest().body.readUtf8())
            .jsonObject["req_0"]!!.jsonObject["param"]!!.jsonObject
        assertEquals(26, reqParam["topId"]!!.jsonPrimitive.int)
        assertEquals(298, reqParam["offset"]!!.jsonPrimitive.int)
        assertEquals(2, reqParam["num"]!!.jsonPrimitive.int)
        assertEquals("", reqParam["period"]!!.jsonPrimitive.content)

        // 中间页：原始 2 条但过滤后 1 条，offset(0)+2 < totalNum(300) 仍为 true
        server.enqueue(
            MockResponse().setBody(
                """
                {
                  "code": 0,
                  "req_0": {
                    "code": 0,
                    "data": {
                      "data": {"totalNum": 300},
                      "songInfoList": [
                        {"id": 1, "mid": "00M1", "name": "歌1"},
                        {"mid": "", "name": "无效"}
                      ]
                    }
                  }
                }
                """.trimIndent()
            )
        )
        val page1 = repo.getRankTracks(rank, page = 1, pageSize = 2).first().getOrThrow()
        assertEquals(1, page1.tracks.size)
        assertTrue(page1.hasMore)
        server.takeRequest()

        // songInfoList 为 null
        server.enqueue(
            MockResponse().setBody(
                """{"code":0,"req_0":{"code":0,"data":{"data":{"totalNum":10},"songInfoList":null}}}"""
            )
        )
        val nullPage = repo.getRankTracks(rank, page = 1, pageSize = 30).first().getOrThrow()
        assertTrue(nullPage.tracks.isEmpty())
        assertFalse(nullPage.hasMore)
    }

    @Test
    fun `歌单分类保持组与子项分层避免 id 串号，分类歌单页码从 0 开始`() = runTest {
        server.enqueue(
            MockResponse().setBody(
                """
                {
                  "code": 0,
                  "req_0": {
                    "code": 0,
                    "data": {
                      "v_group": [
                        {
                          "group_id": 1,
                          "group_name": "热门",
                          "v_item": [
                            {"id": 3317, "name": "官方歌单"},
                            {"id": 1, "name": "国语"}
                          ]
                        }
                      ]
                    }
                  }
                }
                """.trimIndent()
            )
        )
        val repo = QqPlatformDiscoverRepository(discoverService)
        val tags = repo.getPlaylistTags(MusicPlatform.QQ).first().getOrThrow()
        assertEquals(1, tags.size)
        assertEquals(1, tags[0].id)
        assertEquals("热门", tags[0].name)
        assertEquals(listOf(3317, 1), tags[0].children.map { it.id })
        assertEquals(listOf("官方歌单", "国语"), tags[0].children.map { it.name })

        val tagReq = json.parseToJsonElement(server.takeRequest().body.readUtf8()).jsonObject["req_0"]!!.jsonObject
        assertEquals("music.playlist.PlaylistSquare", tagReq["module"]!!.jsonPrimitive.content)
        assertEquals("GetAllTag", tagReq["method"]!!.jsonPrimitive.content)

        server.enqueue(
            MockResponse().setBody(
                """
                {
                  "code": 0,
                  "req_0": {
                    "code": 0,
                    "data": {
                      "content": {
                        "total_cnt": 5,
                        "v_item": [
                          {
                            "basic": {
                              "tid": 555666,
                              "title": "分类歌单A",
                              "desc": "简介",
                              "play_cnt": 999,
                              "song_cnt": 20,
                              "fav_cnt": 10,
                              "cover": {
                                "big_url": "http://y.gtimg.cn/big.jpg",
                                "medium_url": "http://y.gtimg.cn/med.jpg"
                              },
                              "creator": {
                                "nick": "创建者",
                                "avatar": "http://y.gtimg.cn/av.jpg",
                                "encrypt_uin": "enc1"
                              }
                            }
                          }
                        ]
                      }
                    }
                  }
                }
                """.trimIndent()
            )
        )
        val catPage = discoverService.getCategoryPlaylists(3317, page = 2, size = 1).getOrThrow()
        assertEquals(1, catPage.playlists.size)
        assertEquals("https://y.gtimg.cn/big.jpg", catPage.playlists[0].coverUrl)
        assertEquals("https://y.gtimg.cn/av.jpg", catPage.playlists[0].creator?.avatarUrl)
        assertTrue(catPage.hasMore)

        val catReq = json.parseToJsonElement(server.takeRequest().body.readUtf8()).jsonObject["req_0"]!!.jsonObject
        assertEquals("playlist.PlayListCategoryServer", catReq["module"]!!.jsonPrimitive.content)
        assertEquals("get_category_content", catReq["method"]!!.jsonPrimitive.content)
        val catParam = catReq["param"]!!.jsonObject
        assertEquals("0", catParam["caller"]!!.jsonPrimitive.content)
        assertEquals(3317, catParam["category_id"]!!.jsonPrimitive.int)
        assertEquals(1, catParam["page"]!!.jsonPrimitive.int)
        assertEquals(1, catParam["size"]!!.jsonPrimitive.int)
        assertEquals(1, catParam["use_page"]!!.jsonPrimitive.int)

        // 超出末页返回空列表时没有下一页
        server.enqueue(
            MockResponse().setBody("""{"code":0,"req_0":{"code":0,"data":{"content":{"total_cnt":5,"v_item":[]}}}}""")
        )
        val emptyPage = repo.getCategoryPlaylists(
            MusicPlatform.QQ, UnifiedPlaylistTag(3317, "流行"), PlaylistCategorySort.HOT, cursor = "10"
        ).first().getOrThrow()
        assertTrue(emptyPage.playlists.isEmpty())
        assertNull(emptyPage.nextCursor)
    }

    @Test
    fun `发现页单接口失败不影响其他区块，全部失败才失败`() = runTest {
        server.dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse =
                when (requestMethod(request.body.clone().readUtf8())) {
                    "get_recommend_feed" -> MockResponse().setBody(
                        """{"code":0,"req_0":{"code":0,"data":{"v_shelf":[{"id":1,"title_content":"兜底","v_niche":[{"v_card":[{"type":500,"id":"456","title":"兜底歌单"}]}]}]}}}"""
                    )
                    else -> MockResponse().setBody("""{"code":0,"req_0":{"code":500,"data":{}}}""")
                }
        }
        val repo = QqPlatformDiscoverRepository(discoverService)
        val feed = repo.getDiscoverFeed(MusicPlatform.QQ).first().getOrThrow()
        assertEquals(listOf("兜底歌单"), feed.recommendPlaylists.map { it.name })
        assertTrue(feed.toplists.isEmpty())

        server.dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse =
                MockResponse().setBody("""{"code":0,"req_0":{"code":500,"data":{}}}""")
        }
        assertTrue(repo.getDiscoverFeed(MusicPlatform.QQ).first().isFailure)
    }

    @Test
    fun `评论发送未登录返回 Unauthorized，已登录可发送与删除`() = runTest {
        val repo = QqPlatformCommentRepository(commentService, ZoneId.of("Asia/Shanghai"))
        val target = CommentTarget.TrackTarget(TrackId.qq("0039MnYb0qxYhV"), qqSongId = 97773L)

        val unauth = repo.addComment(target, "好听").first()
        assertTrue(unauth.exceptionOrNull() is AppError.Unauthorized)
        assertEquals(0, server.requestCount)

        loginQqAccount()
        server.enqueue(
            MockResponse().setBody(
                """
                {
                  "code": 0,
                  "req_0": {
                    "code": 0,
                    "data": {
                      "SubCode": 0,
                      "Msg": "",
                      "AddedCmId": "cm_new_1",
                      "ParentCmId": "",
                      "VerifyUrl": ""
                    }
                  }
                }
                """.trimIndent()
            )
        )
        val added = repo.addComment(target, "经典").first().getOrThrow()
        assertEquals("cm_new_1", added?.id)
        assertEquals("经典", added?.content)
        val req0 = json.parseToJsonElement(server.takeRequest().body.readUtf8()).jsonObject["req_0"]!!.jsonObject
        assertEquals("music.globalComment.CommentWriteServer", req0["module"]!!.jsonPrimitive.content)
        assertEquals("AddComment", req0["method"]!!.jsonPrimitive.content)
        assertEquals("97773", req0["param"]!!.jsonObject["BizId"]!!.jsonPrimitive.content)
        assertEquals(1, req0["param"]!!.jsonObject["BizType"]!!.jsonPrimitive.int)

        server.enqueue(
            MockResponse().setBody(
                """{"code":0,"req_0":{"code":0,"data":{"SubCode":0,"AddedCmId":"","VerifyUrl":"https://verify.test/"}}}"""
            )
        )
        assertTrue(repo.addComment(target, "触发验证").first().exceptionOrNull() is AppError.BizError)

        server.takeRequest()

        server.enqueue(MockResponse().setBody("""{"code":0,"req_0":{"code":0,"data":{"Subcode":0}}}"""))
        assertTrue(repo.deleteComment(target, "cm_new_1").first().isSuccess)
        val deleteReq = json.parseToJsonElement(server.takeRequest().body.readUtf8()).jsonObject["req_0"]!!.jsonObject
        assertEquals("music.globalComment.CommentWriteServer", deleteReq["module"]!!.jsonPrimitive.content)
        assertEquals("DelComment", deleteReq["method"]!!.jsonPrimitive.content)
        assertEquals("cm_new_1", deleteReq["param"]!!.jsonObject["CommentId"]!!.jsonPrimitive.content)

        server.enqueue(MockResponse().setBody("""{"code":0,"req_0":{"code":0,"data":{"Subcode":1001,"Msg":"无权限"}}}"""))
        assertTrue(repo.deleteComment(target, "cm_other").first().exceptionOrNull() is AppError.BizError)

        val kuwoTarget = CommentTarget.TrackTarget(TrackId.of(MusicPlatform.KUWO, "123"), qqSongId = 97773L)
        val crossPlatformRes = repo.addComment(kuwoTarget, "不允许").first()
        assertTrue(crossPlatformRes.exceptionOrNull() is UnsupportedOperationException)
        assertTrue(repo.deleteComment(kuwoTarget, "cm1").first().exceptionOrNull() is UnsupportedOperationException)
    }

    @Test
    fun `平台关闭时发现与写评论拦截，QQ 评论仍可读`() = runTest {
        loginQqAccount()
        val discoverRepo = QqPlatformDiscoverRepository(discoverService) { false }
        val commentRepo = QqPlatformCommentRepository(commentService) { false }
        val target = CommentTarget.TrackTarget(TrackId.qq("0039MnYb0qxYhV"), qqSongId = 97773L)

        assertTrue(discoverRepo.getDailyRecommendSongs(MusicPlatform.QQ).first().isFailure)
        assertTrue(discoverRepo.getPersonalFmSongs(MusicPlatform.QQ).first().isFailure)
        assertTrue(discoverRepo.getRecommendedPlaylists(MusicPlatform.QQ).first().isFailure)
        assertTrue(
            discoverRepo.getCategoryPlaylists(
                MusicPlatform.QQ, UnifiedPlaylistTag(3317, "流行"), PlaylistCategorySort.HOT
            ).first().isFailure
        )
        assertTrue(discoverRepo.getPlaylistTags(MusicPlatform.QQ).first().isFailure)
        assertTrue(discoverRepo.getRankList(MusicPlatform.QQ).first().isFailure)
        assertTrue(
            discoverRepo.getRankTracks(
                com.lin0721.linmusic.core.platform.repository.UnifiedRank(
                    platform = MusicPlatform.QQ,
                    id = "26",
                    rawRankId = 26L,
                    name = "热歌榜",
                    coverUrl = ""
                )
            ).first().isFailure
        )
        assertTrue(discoverRepo.getDiscoverFeed(MusicPlatform.QQ).first().isFailure)
        assertTrue(commentRepo.addComment(target, "hi").first().isFailure)
        assertTrue(commentRepo.replyComment(target, "cm1", "reply").first().isFailure)
        assertTrue(commentRepo.deleteComment(target, "cm1").first().isFailure)
        assertEquals(0, server.requestCount)

        // QQ 关闭时读评论不拦截
        server.enqueue(qqCommentListResponse("""{"CmId":"c_read_1","Nick":"路人","Content":"关闭也可读","PubTime":1700000000}"""))
        val page = commentRepo.getComments(target, 1, 20, "0", CommentSortType.LATEST).first().getOrThrow()
        assertEquals("关闭也可读", page.comments.single().content)
        assertTrue(page.readOnly)
        assertEquals(1, server.requestCount)
    }

    private val ownAndOtherComments =
        """{"CmId":"1!mine","SeqNo":"2","Nick":"我","Content":"自己的","IsSelf":1,"IsPraised":1,"PraiseNum":5,"ReplyCnt":3},
           {"CmId":"1!other","SeqNo":"1","Nick":"他","Content":"别人的","IsSelf":0}"""

    @Test
    fun `评论读取解析 IsSelf 与游标，开关关闭时匿名请求`() = runTest {
        loginQqAccount()
        server.enqueue(qqCommentListResponse(ownAndOtherComments, total = 2, hasMore = true))
        val page = commentService.getComments("97773", hot = false, pageNo = 2, pageSize = 20, cursor = "900").getOrThrow()

        assertEquals(listOf(true, false), page.comments.map { it.isSelf })
        assertTrue(page.comments[0].liked)
        assertEquals(3, page.comments[0].replyCount)
        assertEquals("1", page.cursor)
        assertTrue(page.hasMore)

        val request = server.takeRequest()
        assertTrue(request.getHeader("Cookie").orEmpty().contains("qm_keyst="))
        val req0 = json.parseToJsonElement(request.body.readUtf8()).jsonObject["req_0"]!!.jsonObject
        assertEquals("GetNewCommentList", req0["method"]!!.jsonPrimitive.content)
        val param = req0["param"]!!.jsonObject
        assertEquals("900", param["LastCommentSeqNo"]!!.jsonPrimitive.content)
        assertEquals(1, param["PageNum"]!!.jsonPrimitive.int)
        assertEquals(1, param["BizType"]!!.jsonPrimitive.int)
        assertEquals(1, param["SelfSeeEnable"]!!.jsonPrimitive.int)

        server.enqueue(qqCommentListResponse(ownAndOtherComments))
        QqCommentService(cgiClient, userPreferences) { false }
            .getComments("97773", hot = false, pageNo = 1, pageSize = 20, cursor = "").getOrThrow()
        assertEquals(null, server.takeRequest().getHeader("Cookie"))
    }

    @Test
    fun `凭证失效时评论改为匿名读取`() = runTest {
        loginQqAccount()
        server.enqueue(MockResponse().setBody("""{"code":0,"req_0":{"code":1000,"data":{}}}"""))
        server.enqueue(qqCommentListResponse(ownAndOtherComments))

        val page = commentService.getComments("97773", hot = false, pageNo = 1, pageSize = 20, cursor = "")

        assertEquals(2, page.getOrThrow().comments.size)
        server.takeRequest()
        assertEquals(null, server.takeRequest().getHeader("Cookie"))
    }

    private fun requestMethod(body: String): String =
        json.parseToJsonElement(body).jsonObject["req_0"]!!.jsonObject["method"]!!.jsonPrimitive.content

    @Test
    fun `推荐页首屏附热评，回复携带 RepliedCmId 并回填本人资料`() = runTest {
        loginQqAccount()
        val repo = QqPlatformCommentRepository(commentService)
        val target = CommentTarget.TrackTarget(TrackId.qq("0039MnYb0qxYhV"), qqSongId = 97773L)

        // 热评与最新并发请求，按方法名应答
        server.dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse =
                when (requestMethod(request.body.clone().readUtf8())) {
                    "GetHotCommentList" -> qqCommentListResponse("""{"CmId":"1!hot","Content":"热评"}""")
                    "GetNewCommentList" -> qqCommentListResponse(ownAndOtherComments)
                    "AddComment" -> MockResponse()
                        .setBody("""{"code":0,"req_0":{"code":0,"data":{"SubCode":0,"AddedCmId":"1!reply"}}}""")
                    else -> MockResponse().setResponseCode(404)
                }
        }
        val page = repo.getComments(target, 1, 20, "", CommentSortType.RECOMMEND).first().getOrThrow()
        assertEquals(listOf("1!hot"), page.hotComments.map { it.id })
        assertEquals(listOf("1!mine", "1!other"), page.comments.map { it.id })
        assertEquals(listOf(true, false), page.comments.map { it.isSelf })
        val methods = List(2) { requestMethod(server.takeRequest().body.readUtf8()) }.toSet()
        assertEquals(setOf("GetHotCommentList", "GetNewCommentList"), methods)

        val reply = repo.replyComment(target, "1!other", "同意").first().getOrThrow()!!
        assertEquals("QQ测试账号", reply.author.nickname)
        assertTrue(reply.isSelf)
        val param = json.parseToJsonElement(server.takeRequest().body.readUtf8())
            .jsonObject["req_0"]!!.jsonObject["param"]!!.jsonObject
        assertEquals("1!other", param["RepliedCmId"]!!.jsonPrimitive.content)

        repo.replyComment(target, "1!root", "同意", pid = "1!child").first().getOrThrow()
        val subParam = json.parseToJsonElement(server.takeRequest().body.readUtf8())
            .jsonObject["req_0"]!!.jsonObject["param"]!!.jsonObject
        assertEquals("1!child", subParam["RepliedCmId"]!!.jsonPrimitive.content)
    }

    @Test
    fun `楼层回复携带 SeqNo 游标且每页不超过 20 条`() = runTest {
        val repo = QqPlatformCommentRepository(commentService) { false }
        val target = CommentTarget.TrackTarget(TrackId.qq("0039MnYb0qxYhV"), qqSongId = 97773L)
        server.enqueue(qqCommentListResponse("""{"CmId":"1!r1","SeqNo":"1668661708538358019"}""", total = 166, hasMore = true))
        server.enqueue(qqCommentListResponse(""))

        val first = repo.getFloorComments(target, "1!root", pageNo = 1, limit = 25).first().getOrThrow()
        assertEquals(1668661708538358019L, first.nextCursor)
        assertEquals(166, first.totalCount)
        assertTrue(first.hasMore)
        repo.getFloorComments(target, "1!root", cursorOrTime = first.nextCursor!!, pageNo = 2).first().getOrThrow()

        val requests = List(2) {
            json.parseToJsonElement(server.takeRequest().body.readUtf8()).jsonObject["req_0"]!!.jsonObject
        }
        assertEquals("music.globalComment.CommentRead", requests[0]["module"]!!.jsonPrimitive.content)
        assertEquals("GetReplyCommentList", requests[0]["method"]!!.jsonPrimitive.content)
        val params = requests.map { it["param"]!!.jsonObject }
        assertEquals("1!root", params[0]["RootCmId"]!!.jsonPrimitive.content)
        assertEquals("", params[0]["LastCommentSeqNo"]!!.jsonPrimitive.content)
        assertEquals("", params[0]["LastRankScore"]!!.jsonPrimitive.content)
        assertEquals(20, params[0]["PageSize"]!!.jsonPrimitive.int)
        assertEquals(0, params[0]["PageNum"]!!.jsonPrimitive.int)
        assertEquals("1668661708538358019", params[1]["LastCommentSeqNo"]!!.jsonPrimitive.content)
        assertEquals(1, params[1]["PageNum"]!!.jsonPrimitive.int)
    }

    @Test
    fun `歌单与专辑评论使用各自资源类型，专辑 mid 只解析一次数字 ID`() = runTest {
        val repo = QqPlatformCommentRepository(
            commentService,
            albumService = QqAlbumService(cgiClient, userPreferences)
        )
        server.dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse =
                if (request.body.clone().readUtf8().contains("GetAlbumDetail")) {
                    MockResponse().setBody(
                        """{"code":0,"req_0":{"code":0,"data":{"basicInfo":{"albumID":8220,"albumMid":"000MkMni19ClKG"}}}}"""
                    )
                } else {
                    qqCommentListResponse("")
                }
        }
        val playlist = CommentTarget.PlaylistTarget(PlaylistId.of(MusicPlatform.QQ, "7052783"))
        val album = CommentTarget.AlbumTarget(AlbumId.of(MusicPlatform.QQ, "000MkMni19ClKG"))
        repo.getComments(playlist, 1, 20, "", CommentSortType.LATEST).first().getOrThrow()
        repeat(2) { repo.getComments(album, 1, 20, "", CommentSortType.LATEST).first().getOrThrow() }

        val requests = List(server.requestCount) {
            json.parseToJsonElement(server.takeRequest().body.readUtf8()).jsonObject["req_0"]!!.jsonObject
        }
        assertEquals(1, requests.count { it["method"]!!.jsonPrimitive.content == "GetAlbumDetail" })
        val targets = requests.filter { it["method"]!!.jsonPrimitive.content != "GetAlbumDetail" }
            .map { it["param"]!!.jsonObject }
            .map { it["BizType"]!!.jsonPrimitive.int to it["BizId"]!!.jsonPrimitive.content }
        assertEquals(listOf(3 to "7052783", 2 to "8220", 2 to "8220"), targets)

        val unresolvable = CommentTarget.PlaylistTarget(PlaylistId.of(MusicPlatform.QQ, "dir:5"))
        assertTrue(repo.getComments(unresolvable, 1, 20, "", CommentSortType.LATEST).first().isFailure)
    }

    @Test
    fun `歌曲缺少数字 ID 时按 mid 反查一次`() = runTest {
        val repo = QqPlatformCommentRepository(
            commentService,
            playbackService = QqPlaybackService(cgiClient, userPreferences)
        )
        server.dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse =
                if (request.body.clone().readUtf8().contains("get_song_detail_yqq")) {
                    MockResponse().setBody(
                        """{"code":0,"req_0":{"code":0,"data":{"track_info":{"id":97773,"mid":"0039MnYb0qxYhV","name":"晴天"}}}}"""
                    )
                } else {
                    qqCommentListResponse("")
                }
        }
        val target = CommentTarget.TrackTarget(TrackId.qq("0039MnYb0qxYhV"))
        repeat(2) { repo.getComments(target, 1, 20, "", CommentSortType.LATEST).first().getOrThrow() }

        val requests = List(server.requestCount) {
            json.parseToJsonElement(server.takeRequest().body.readUtf8()).jsonObject["req_0"]!!.jsonObject
        }
        assertEquals(1, requests.count { it["method"]!!.jsonPrimitive.content == "get_song_detail_yqq" })
        val bizIds = requests.mapNotNull { it["param"]!!.jsonObject["BizId"]?.jsonPrimitive?.content }
        assertEquals(listOf("97773", "97773"), bizIds)
    }

    @Test
    fun `点赞与取消发送 UpdateHotComment，未登录或关闭时不发请求`() = runTest {
        val target = CommentTarget.TrackTarget(TrackId.qq("0039MnYb0qxYhV"), qqSongId = 97773L)
        val repo = QqPlatformCommentRepository(commentService)
        assertTrue(repo.likeComment(target, "1!c", true).first().exceptionOrNull() is AppError.Unauthorized)
        loginQqAccount()
        assertTrue(QqPlatformCommentRepository(commentService) { false }.likeComment(target, "1!c", true).first().isFailure)
        assertEquals(0, server.requestCount)

        repeat(2) { server.enqueue(MockResponse().setBody("""{"code":0,"req_0":{"code":0,"data":{}}}""")) }
        assertTrue(repo.likeComment(target, "1!c", true).first().isSuccess)
        assertTrue(repo.likeComment(target, "1!c", false).first().isSuccess)
        listOf(3, 4).forEach { type ->
            val req0 = json.parseToJsonElement(server.takeRequest().body.readUtf8()).jsonObject["req_0"]!!.jsonObject
            assertEquals("GlobalComment.GlobalCommentWriteServer", req0["module"]!!.jsonPrimitive.content)
            assertEquals("UpdateHotComment", req0["method"]!!.jsonPrimitive.content)
            val param = req0["param"]!!.jsonObject
            assertEquals("1!c", param["comment_id"]!!.jsonPrimitive.content)
            assertEquals(type, param["type"]!!.jsonPrimitive.int)
            assertEquals("10001", param["uin"]!!.jsonPrimitive.content)
        }

        server.enqueue(MockResponse().setBody("""{"code":0,"req_0":{"code":10000,"data":{}}}"""))
        assertTrue(repo.likeComment(target, "1!c", true).first().exceptionOrNull() is AppError.BizError)
        assertEquals(3, server.requestCount)
    }

    @Test
    fun `PlatformCapabilities QQ 声明与当前能力一致`() {
        val caps = PlatformCapabilities.of(MusicPlatform.QQ)
        assertTrue(caps.supportsSearch)
        assertTrue(caps.supportsPlayback)
        assertTrue(caps.supportsLogin)
        assertTrue(caps.supportsQrLogin)
        assertTrue(caps.supportsPhoneLogin)
        assertTrue(caps.supportsPersonalFm)
        assertTrue(caps.supportsDailyRecommend)
        assertFalse(caps.supportsCloudDisk)
        assertTrue(caps.supportsCommentRead)
        assertTrue(caps.supportsCommentSend)
        assertTrue(caps.supportsCommentDelete)
        assertTrue(caps.supportsPlaylistCreateEdit)
        assertTrue(caps.supportsPlaylistSort)
        assertTrue(caps.supportsLikeSync)
        assertTrue(caps.supportsDownload)
        assertTrue(caps.supportsLyrics)
    }
}
