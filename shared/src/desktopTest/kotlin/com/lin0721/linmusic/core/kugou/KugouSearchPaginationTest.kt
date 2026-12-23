package com.lin0721.linmusic.core.kugou

import com.lin0721.linmusic.core.auth.StoredAccount
import com.lin0721.linmusic.core.auth.UserPreferences
import com.lin0721.linmusic.core.contentfilter.ContentFilter
import com.lin0721.linmusic.core.platform.ArtistId
import com.lin0721.linmusic.core.platform.repository.KugouPlatformSearchRepository
import com.lin0721.linmusic.core.platform.repository.UnifiedSearchResultItem
import com.lin0721.linmusic.core.platform.repository.UnifiedSearchSuggestion
import com.lin0721.linmusic.core.platform.repository.UnifiedSearchType
import com.lin0721.linmusic.core.platform.toDeterministicLegacyId
import com.lin0721.linmusic.core.source.MusicPlatform
import com.lin0721.linmusic.feature.podcast.ui.InMemoryPreferencesStore
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import okhttp3.mockwebserver.Dispatcher
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import okhttp3.mockwebserver.RecordedRequest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.security.KeyPairGenerator
import java.util.Base64

class KugouSearchPaginationTest {

    private lateinit var server: MockWebServer
    private lateinit var store: InMemoryPreferencesStore
    private lateinit var userPreferences: UserPreferences
    private lateinit var searchService: KugouSearchService
    private lateinit var contentFilter: ContentFilter
    private lateinit var repository: KugouPlatformSearchRepository

    @Before
    fun setUp() = runTest {
        server = MockWebServer()
        server.start()

        val keyPair = KeyPairGenerator.getInstance("RSA").apply { initialize(1024) }.generateKeyPair()
        val publicKeyPem = "-----BEGIN PUBLIC KEY-----\n" +
            Base64.getEncoder().encodeToString(keyPair.public.encoded) +
            "\n-----END PUBLIC KEY-----"
        val baseUrl = server.url("/").toString().trimEnd('/')
        val config = KugouConfig(
            initialMode = KugouClientMode.LITE,
            gatewayBaseUrl = baseUrl,
            baseUrlRewriter = { baseUrl },
            overridePublicKeyPem = publicKeyPem
        )
        store = InMemoryPreferencesStore()
        userPreferences = UserPreferences(store)
        userPreferences.upsertPlatformAccount(
            StoredAccount(
                uid = 1001L,
                nickname = "KugouUser",
                platform = MusicPlatform.KUGOU,
                platformUid = "1001",
                credentials = mapOf("userid" to "1001", "token" to "tok")
            ),
            activate = true
        )
        val deviceStore = KugouDeviceStore(store).apply {
            getOrCreateDeviceIdentity()
            updateDfid("dfid_pagination")
        }
        val gatewayClient = KugouGatewayClient(config, deviceStore, userPreferences)
        searchService = KugouSearchService(config, gatewayClient)
        contentFilter = ContentFilter(userPreferences)
        repository = KugouPlatformSearchRepository(searchService, contentFilter = contentFilter)
    }

    @After
    fun tearDown() {
        server.shutdown()
    }

    @Test
    fun `total 恰好等于 pageSize 时 hasMore 为 false`() = runTest {
        val itemsJson = (1..30).joinToString(",") { idx ->
            """{"FileHash":"HASH_$idx","SongName":"歌$idx","SingerName":"歌手$idx","Duration":200}"""
        }
        server.enqueue(
            MockResponse().setResponseCode(200).setBody(
                """{"status":1,"error_code":0,"data":{"total":30,"lists":[$itemsJson]}}"""
            )
        )

        val page = searchService.search("测试", KugouSearchType.SONG, page = 1, pageSize = 30).getOrThrow()
        assertEquals(30, page.totalCount)
        assertEquals(30, page.rawFetchedCount)
        assertFalse(page.hasMore)
    }

    @Test
    fun `接口未返回有效 total 时按满页兜底判断 hasMore 并记录 rawFetchedCount`() = runTest {
        val fullPageWithOneInvalid = (1..29).joinToString(",") { idx ->
            """{"FileHash":"HASH_$idx","SongName":"歌$idx","SingerName":"歌手$idx","Duration":180}"""
        } + """,{"SongName":"无哈希条目"}"""

        val shortPage = (1..29).joinToString(",") { idx ->
            """{"FileHash":"HASH_S_$idx","SongName":"短页$idx","SingerName":"歌手$idx","Duration":180}"""
        }

        server.dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse {
                val page = request.requestUrl?.queryParameter("page")
                val body = if (page == "1") {
                    """{"status":1,"error_code":0,"data":{"total":0,"lists":[$fullPageWithOneInvalid]}}"""
                } else {
                    """{"status":1,"error_code":0,"data":{"total":0,"lists":[$shortPage]}}"""
                }
                return MockResponse().setResponseCode(200).setBody(body)
            }
        }

        val page1 = repository.search(MusicPlatform.KUGOU, "关键词", UnifiedSearchType.SONG, offset = 0, limit = 30)
            .first().getOrThrow()
        assertEquals(30, page1.rawFetchedCount)
        assertEquals(29, page1.items.size)
        assertTrue(page1.hasMore)

        val page2 = repository.search(MusicPlatform.KUGOU, "关键词", UnifiedSearchType.SONG, offset = 30, limit = 30)
            .first().getOrThrow()
        assertEquals(29, page2.rawFetchedCount)
        assertFalse(page2.hasMore)
    }

    @Test
    fun `COMPLEX 搜索分页仅统计单曲 rawSongsCount 与 totalSongs`() = runTest {
        server.enqueue(
            MockResponse().setResponseCode(200).setBody(
                """
                {
                  "status": 1,
                  "error_code": 0,
                  "data": {
                    "lists": [
                      {
                        "type": "author",
                        "lists": [
                          {"AuthorId": "200", "AuthorName": "歌手A"},
                          {"AuthorId": "201", "AuthorName": "歌手B"}
                        ]
                      },
                      {
                        "type": "album",
                        "lists": [{"albumid": "300", "albumname": "专辑A"}]
                      },
                      {
                        "type": "special",
                        "lists": [{"specialid": 400, "specialname": "歌单A"}]
                      },
                      {
                        "type": "song",
                        "total": 45,
                        "lists": [
                          {"hash": "H1", "songname": "单曲1", "singername": "歌手A", "duration": 200},
                          {"hash": "H2", "songname": "单曲2", "singername": "歌手B", "duration": 210},
                          {"songname": "无效单曲无hash"}
                        ]
                      }
                    ]
                  }
                }
                """.trimIndent()
            )
        )

        val page = repository.search(MusicPlatform.KUGOU, "周杰伦", UnifiedSearchType.COMPLEX, offset = 0, limit = 2)
            .first().getOrThrow()
        assertEquals(6, page.items.size)
        assertEquals(3, page.rawFetchedCount)
        assertEquals(45, page.totalCount)
        assertTrue(page.hasMore)
    }

    @Test
    fun `ContentFilter 过滤搜索结果与歌手联想且全屏蔽时停止翻页`() = runTest {
        val blockedArtistId = ArtistId.kugou("3520").toDeterministicLegacyId()
        userPreferences.toggleBlockArtist(blockedArtistId)

        server.dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse {
                return when (request.requestUrl?.encodedPath) {
                    "/v2/search/song" -> MockResponse().setResponseCode(200).setBody(
                        """
                        {
                          "status": 1,
                          "error_code": 0,
                          "data": {
                            "total": 20,
                            "lists": [
                              {
                                "FileHash": "H_BLOCKED",
                                "SongName": "被屏蔽歌曲",
                                "authors": [{"author_id": "3520", "author_name": "屏蔽歌手"}],
                                "Duration": 220
                              }
                            ]
                          }
                        }
                        """.trimIndent()
                    )
                    "/v1/search/lyric" -> MockResponse().setResponseCode(200).setBody(
                        """
                        {
                          "status": 1,
                          "error_code": 0,
                          "data": {
                            "total": 2,
                            "lists": [
                              {
                                "FileHash": "H_L1",
                                "SongName": "屏蔽歌词歌",
                                "authors": [{"author_id": "3520", "author_name": "屏蔽歌手"}],
                                "lyric": "词1"
                              },
                              {
                                "FileHash": "H_L2",
                                "SongName": "保留歌词歌",
                                "authors": [{"author_id": "9999", "author_name": "正常歌手"}],
                                "lyric": "词2"
                              }
                            ]
                          }
                        }
                        """.trimIndent()
                    )
                    "/v1/search/author" -> MockResponse().setResponseCode(200).setBody(
                        """
                        {
                          "status": 1,
                          "error_code": 0,
                          "data": {
                            "total": 2,
                            "lists": [
                              {"AuthorId": "3520", "AuthorName": "屏蔽歌手"},
                              {"AuthorId": "9999", "AuthorName": "正常歌手"}
                            ]
                          }
                        }
                        """.trimIndent()
                    )
                    "/v2/getSearchTip" -> MockResponse().setResponseCode(200).setBody(
                        """
                        {
                          "status": 1,
                          "error_code": 0,
                          "data": {
                            "AuthorTip": [
                              {"AuthorId": "3520", "AuthorName": "屏蔽歌手", "HintInfo": "屏蔽歌手"},
                              {"AuthorId": "9999", "AuthorName": "正常歌手", "HintInfo": "正常歌手"}
                            ]
                          }
                        }
                        """.trimIndent()
                    )
                    else -> MockResponse().setResponseCode(404)
                }
            }
        }

        val songPage = repository.search(MusicPlatform.KUGOU, "歌", UnifiedSearchType.SONG, offset = 0, limit = 1)
            .first().getOrThrow()
        assertTrue(songPage.items.isEmpty())
        assertEquals(1, songPage.rawFetchedCount)
        assertFalse(songPage.hasMore)

        val lyricPage = repository.search(MusicPlatform.KUGOU, "词", UnifiedSearchType.LYRIC, offset = 0, limit = 10)
            .first().getOrThrow()
        assertEquals(1, lyricPage.items.size)
        assertEquals("保留歌词歌", (lyricPage.items.single() as UnifiedSearchResultItem.LyricItem).track.name)

        val artistPage = repository.search(MusicPlatform.KUGOU, "歌手", UnifiedSearchType.ARTIST, offset = 0, limit = 10)
            .first().getOrThrow()
        assertEquals(1, artistPage.items.size)
        assertEquals("正常歌手", (artistPage.items.single() as UnifiedSearchResultItem.ArtistItem).artist.name)

        val suggestions = repository.getSuggestions(MusicPlatform.KUGOU, "歌手").first().getOrThrow()
        val artistMatches = suggestions.filterIsInstance<UnifiedSearchSuggestion.ArtistMatch>()
        assertEquals(1, artistMatches.size)
        assertEquals("正常歌手", artistMatches.single().text)
    }
}
