package com.lin0721.linmusic.core.source.provider

import com.lin0721.linmusic.core.source.ExternalTrack
import com.lin0721.linmusic.core.source.LxAudioSourceProvider
import com.lin0721.linmusic.core.source.LxPluginInfo
import com.lin0721.linmusic.core.source.LxPluginItem
import com.lin0721.linmusic.core.source.LxPluginRuntime
import com.lin0721.linmusic.core.source.MusicPlatform
import com.lin0721.linmusic.core.source.PlatformSearchProvider
import com.lin0721.linmusic.core.source.QQSongIdResolver
import com.lin0721.linmusic.core.source.SourcePreferences
import com.lin0721.linmusic.feature.podcast.ui.InMemoryPreferencesStore
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.IOException

class ExternalSearchProviderErrorTest {

    @Test
    fun `KugouSearchProvider 网络异常与解析失败抛异常且不吞 CancellationException`() = runTest {
        val ioProvider = KugouSearchProvider(httpGet = { _, _ -> throw IOException("timeout") })
        assertThrows<IOException> { ioProvider.search("周杰伦") }

        val badJsonProvider = KugouSearchProvider(httpGet = { _, _ -> "{not-json" })
        assertThrows<Exception> { badJsonProvider.search("周杰伦") }

        val cancelProvider = KugouSearchProvider(httpGet = { _, _ -> throw CancellationException("cancelled") })
        assertThrows<CancellationException> { cancelProvider.search("周杰伦") }

        val emptyProvider = KugouSearchProvider(httpGet = { _, _ -> """{"status":1,"data":{"info":[]}}""" })
        assertTrue(emptyProvider.search("周杰伦").isEmpty())
    }

    @Test
    fun `KuwoSearchProvider 网络异常与解析失败抛异常且不吞 CancellationException`() = runTest {
        val ioProvider = KuwoSearchProvider(httpGet = { _, _ -> throw IOException("network down") })
        assertThrows<IOException> { ioProvider.search("晴天") }

        val missingContentProvider = KuwoSearchProvider(httpGet = { _, _ -> """{"ok":1}""" })
        assertThrows<IllegalStateException> { missingContentProvider.search("晴天") }

        val cancelProvider = KuwoSearchProvider(httpGet = { _, _ -> throw CancellationException("cancelled") })
        assertThrows<CancellationException> { cancelProvider.search("晴天") }

        val emptyProvider = KuwoSearchProvider(httpGet = { _, _ -> """{"content":[{"musicpage":{"abslist":[]}}]}""" })
        assertTrue(emptyProvider.search("晴天").isEmpty())
    }

    @Test
    fun `QQSearchProvider 异常与降级及 CancellationException 透传`() = runTest {
        // 标准与 smartbox 均异常时抛出异常
        val bothFail = QQSearchProvider(httpGet = { _, _ -> throw IOException("qq down") })
        assertThrows<IOException> { bothFail.search("七里香", offset = 0, limit = 10) }

        // 翻页(offset > 0)时不走 smartbox，标准接口异常直接抛出
        assertThrows<IOException> { bothFail.search("七里香", offset = 10, limit = 10) }

        // 标准接口异常但 smartbox 成功时正常降级返回 smartbox 结果
        val smartboxFallback = QQSearchProvider(
            httpGet = { url, _ ->
                if (url.contains("search_for_qq_cp")) {
                    throw IOException("primary fail")
                }
                """{"code":0,"data":{"song":{"itemlist":[{"mid":"M1","name":"七里香","singer":"周杰伦","id":99}]}}}"""
            }
        )
        val fallbackTracks = smartboxFallback.search("七里香", offset = 0, limit = 10)
        assertEquals(1, fallbackTracks.size)
        assertEquals("M1", fallbackTracks.single().id)

        // CancellationException 不被吞掉，也不会继续触发 smartbox
        var callCount = 0
        val cancelProvider = QQSearchProvider(
            httpGet = { _, _ ->
                callCount++
                throw CancellationException("cancelled")
            }
        )
        assertThrows<CancellationException> { cancelProvider.search("七里香", offset = 0, limit = 10) }
        assertEquals(1, callCount)
    }

    @Test
    fun `LxAudioSourceProvider 与 QQSongIdResolver 捕获非取消异常并透传 CancellationException`() = runTest {
        val prefs = SourcePreferences(InMemoryPreferencesStore()).apply {
            saveLxPluginEnabled(true)
            saveLxPlugins(listOf(LxPluginItem(id = "p1", name = "P1", sources = listOf("kw", "kg"))))
        }
        val runtime = object : LxPluginRuntime {
            override suspend fun downloadScript(url: String) = Result.success("")
            override suspend fun loadAndVerifyScript(scriptText: String) = Result.success(LxPluginInfo())
            override suspend fun activatePlugin(item: LxPluginItem) = true
            override fun deactivatePlugin(pluginId: String) = Unit
            override suspend fun syncActivePlugins(items: List<LxPluginItem>) = Unit
            override fun getSupportedSources(pluginId: String) = listOf("kw", "kg")
            override suspend fun resolveMusicUrl(
                pluginId: String,
                source: String,
                songId: String,
                songName: String,
                singer: String,
                albumName: String,
                durationMs: Long,
                quality: String
            ): String? = if (source == "kg" && songId == "KG_HASH") "https://kg/ok.mp3" else null
            override fun reset() = Unit
        }
        val failingKuwo = object : PlatformSearchProvider {
            override val platform = MusicPlatform.KUWO
            override suspend fun search(keyword: String, offset: Int, limit: Int): List<ExternalTrack> {
                throw IOException("kuwo down")
            }
        }
        val okKugou = object : PlatformSearchProvider {
            override val platform = MusicPlatform.KUGOU
            override suspend fun search(keyword: String, offset: Int, limit: Int): List<ExternalTrack> = listOf(
                ExternalTrack(
                    id = "KG_HASH",
                    name = "晴天",
                    artists = "周杰伦",
                    durationMs = 269_000L,
                    platform = MusicPlatform.KUGOU,
                    hash = "KG_HASH"
                )
            )
        }
        val lxProvider = LxAudioSourceProvider(runtime, prefs, listOf(failingKuwo, okKugou))
        val resolved = lxProvider.resolveUrl("100", "晴天", "周杰伦", "叶惠美", 269_000L, "lossless", MusicPlatform.NETEASE)
        assertEquals("https://kg/ok.mp3", resolved?.url)

        val cancellingKuwo = object : PlatformSearchProvider {
            override val platform = MusicPlatform.KUWO
            override suspend fun search(keyword: String, offset: Int, limit: Int): List<ExternalTrack> {
                throw CancellationException("cancel")
            }
        }
        val cancellingLx = LxAudioSourceProvider(runtime, prefs, listOf(cancellingKuwo))
        assertThrows<CancellationException> {
            cancellingLx.resolveUrl("100", "晴天", "周杰伦", "叶惠美", 269_000L, "lossless", MusicPlatform.NETEASE)
        }

        // QQSongIdResolver 遇到搜索失败返回 null 且不缓存，下次可恢复；遇到 CancellationException 原样透传
        var shouldFail = true
        var qqCalls = 0
        val qqFlaky = object : PlatformSearchProvider {
            override val platform = MusicPlatform.QQ
            override suspend fun search(keyword: String, offset: Int, limit: Int): List<ExternalTrack> {
                qqCalls++
                if (shouldFail) throw IOException("qq timeout")
                return listOf(
                    ExternalTrack(
                        id = "mid1",
                        name = "晴天",
                        artists = "周杰伦",
                        artistList = listOf("周杰伦"),
                        durationMs = 269_000L,
                        platform = MusicPlatform.QQ,
                        qqSongId = 97773L
                    )
                )
            }
        }
        val resolver = QQSongIdResolver(qqFlaky)
        val kuwoTrack = ExternalTrack(
            id = "w1",
            name = "晴天",
            artists = "周杰伦",
            artistList = listOf("周杰伦"),
            durationMs = 269_000L,
            platform = MusicPlatform.KUWO
        )
        assertNull(resolver.resolve(kuwoTrack))
        shouldFail = false
        assertEquals(97773L, resolver.resolve(kuwoTrack))
        assertEquals(2, qqCalls)

        val qqCancelling = QQSongIdResolver(
            object : PlatformSearchProvider {
                override val platform = MusicPlatform.QQ
                override suspend fun search(keyword: String, offset: Int, limit: Int): List<ExternalTrack> {
                    throw CancellationException("cancel")
                }
            }
        )
        assertThrows<CancellationException> { qqCancelling.resolve(kuwoTrack) }
    }

    private inline fun <reified T : Throwable> assertThrows(block: () -> Unit) {
        var thrown: Throwable? = null
        try {
            block()
        } catch (t: Throwable) {
            thrown = t
        }
        assertTrue("Expected ${T::class.simpleName}, got $thrown", thrown is T)
    }
}
