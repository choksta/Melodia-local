package com.lin0721.linmusic.core.platform.repository

import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import com.lin0721.linmusic.core.auth.UserPreferences
import com.lin0721.linmusic.core.kugou.KugouConfig
import com.lin0721.linmusic.core.kugou.KugouDeviceStore
import com.lin0721.linmusic.core.kugou.KugouDiscoverService
import com.lin0721.linmusic.core.kugou.KugouGatewayClient
import com.lin0721.linmusic.core.qq.QqCgiClient
import com.lin0721.linmusic.core.qq.QqConfig
import com.lin0721.linmusic.core.qq.QqDiscoverService
import com.lin0721.linmusic.core.source.MusicPlatform
import com.lin0721.linmusic.feature.music.data.StyleCoverCache
import com.lin0721.linmusic.feature.podcast.ui.InMemoryPreferencesStore
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.io.File
import java.nio.file.Files

class CategoryCoversAndPlaylistsTest {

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

    @Test
    fun `pickDistinctCovers 避免相邻重复，全部重复时兜底第一张`() {
        val picked = pickDistinctCovers(
            mapOf(
                1 to listOf("a", "b"),
                2 to listOf("a", "c"),
                3 to listOf("a", "b")
            )
        )
        assertEquals(mapOf(1 to "a", 2 to "c", 3 to "b"), picked)

        val fallback = pickDistinctCovers(mapOf(1 to listOf("x"), 2 to listOf("x")))
        assertEquals(mapOf(1 to "x", 2 to "x"), fallback)
    }

    @Test
    fun `cleanPlaylistBlurb 压缩换行、br 与连续空白`() {
        assertEquals("一句 推荐语", cleanPlaylistBlurb(" 一句 \n\t  推荐语  "))
        assertEquals("放松 放空", cleanPlaylistBlurb("放松<br><BR />放空<br/>"))
    }

    @Test
    fun `QQ 批量分类封面每批20个且单项失败不影响其他项`() = runTest {
        val baseUrl = server.url("/").toString().trimEnd('/')
        val prefs = UserPreferences(InMemoryPreferencesStore())
        val config = QqConfig(
            cgiUrl = "$baseUrl/cgi-bin/musicu.fcg",
            urlRewriter = { baseUrl + "/" + it.substringAfter("://").substringAfter("/", "") }
        )
        val service = QqDiscoverService(QqCgiClient(config, prefs), prefs)
        val body1 = buildString {
            append("""{"code":0,""")
            append((0 until 20).joinToString(",") { idx ->
                if (idx == 5) {
                    """"req_$idx":{"code":500,"data":{}}"""
                } else {
                    """"req_$idx":{"code":0,"data":{"content":{"v_item":[{"basic":{"tid":${100 + idx},"title":"P$idx","cover":{"big_url":"https://img/$idx.jpg"}}}]}}}"""
                }
            })
            append("}")
        }
        val body2 = """{"code":0,"req_0":{"code":0,"data":{"content":{"v_item":[{"basic":{"tid":999,"title":"P20","cover":{"big_url":"https://img/20.jpg"}}}]}}}}"""
        server.enqueue(MockResponse().setHeader("Content-Type", "application/json").setBody(body1))
        server.enqueue(MockResponse().setHeader("Content-Type", "application/json").setBody(body2))

        val ids = (1..21).toList()
        val covers = service.getCategoryCovers(ids).getOrThrow()
        assertEquals(2, server.requestCount)
        assertNull(covers[6])
        assertEquals("https://img/0.jpg", covers[1])
        assertEquals("https://img/20.jpg", covers[21])
    }

    @Test
    fun `酷狗分类歌单第一页为空时重试一次`() = runTest {
        val baseUrl = server.url("/").toString().trimEnd('/')
        val store = InMemoryPreferencesStore()
        val config = KugouConfig(gatewayBaseUrl = baseUrl, baseUrlRewriter = { baseUrl })
        val deviceStore = KugouDeviceStore(store)
        val prefs = UserPreferences(store)
        val service = KugouDiscoverService(config, deviceStore, KugouGatewayClient(config, deviceStore, prefs), prefs)
        val repo = KugouPlatformDiscoverRepository(service)

        server.enqueue(
            MockResponse().setHeader("Content-Type", "application/json")
                .setBody("""{"status":1,"errcode":0,"data":{"special_list":[]}}""")
        )
        server.enqueue(
            MockResponse().setHeader("Content-Type", "application/json")
                .setBody("""{"status":1,"errcode":0,"data":{"special_list":[{"specialid":123,"specialname":"流行精选","intro":"一句\n推荐"}]}}""")
        )

        val page = repo.getCategoryPlaylists(
            MusicPlatform.KUGOU,
            UnifiedPlaylistTag(10, "流行"),
            PlaylistCategorySort.RECOMMENDED,
            null
        ).first().getOrThrow()
        assertEquals(2, server.requestCount)
        assertEquals(1, page.playlists.size)
        assertEquals("一句 推荐", page.playlists.single().description)
        assertEquals(3, repo.categorySorts(MusicPlatform.KUGOU, UnifiedPlaylistTag(10, "流行")).size)
        assertEquals(
            listOf(PlaylistCategorySort.RECOMMENDED),
            repo.categorySorts(MusicPlatform.KUGOU, UnifiedPlaylistTag(1084, "精选"))
        )
    }

    @Test
    fun `StyleCoverCache 不同前缀互相隔离`() = runTest {
        val tempDir = Files.createTempDirectory("cover_cache_test").toFile()
        val file = File(tempDir, "covers.preferences_pb")
        val dataStore = PreferenceDataStoreFactory.create(produceFile = { file })
        val cacheA = StyleCoverCache(dataStore, keyPrefix = "kg_")
        val cacheB = StyleCoverCache(dataStore, keyPrefix = "qq_")
        cacheA.put(1L, "https://kg/1.jpg")
        cacheB.put(1L, "https://qq/1.jpg")

        val reloadA = StyleCoverCache(dataStore, keyPrefix = "kg_")
        val reloadB = StyleCoverCache(dataStore, keyPrefix = "qq_")
        assertEquals("https://kg/1.jpg", reloadA.ensureLoaded()[1L])
        assertEquals("https://qq/1.jpg", reloadB.ensureLoaded()[1L])
        assertTrue(reloadA.freshCovers().size == 1)
        tempDir.deleteRecursively()
    }
}
