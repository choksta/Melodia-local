package com.lin0721.linmusic.core.aiguide

import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import com.lin0721.linmusic.core.cache.MetadataCache
import com.lin0721.linmusic.core.i18n.ResolvedLanguage
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.builtins.serializer
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

class AiGuideWebSearchTest {

    @get:Rule
    val tempFolder = TemporaryFolder()

    private val track = AiGuideTrack(songId = 1L, title = "Cello Suite", artist = "Bach", album = "Suites")

    private fun MockWebServer.config(provider: AiGuideProvider, model: String = "m", webSearch: Boolean = true) =
        AiGuideConfig(
            baseUrl = url("/v1").toString(),
            apiKey = "sk",
            model = model,
            provider = provider,
            webSearch = webSearch
        )

    private fun chunk(content: String) =
        "data: {\"choices\":[{\"delta\":{\"content\":${Json.encodeToString(String.serializer(), content)}}}]}\n"

    private fun answer(vararg parts: String) =
        MockResponse().setBody(parts.joinToString("") { chunk(it) } + "data: [DONE]\n")

    private fun repository(config: AiGuideConfig): AiGuideRepository {
        val dir = tempFolder.newFolder()
        return AiGuideRepository(
            AiGuideConfigStore(PreferenceDataStoreFactory.create(produceFile = { File(dir, "c.preferences_pb") })),
            AiGuideClient(),
            MetadataCache.scoped(File(dir, "cache")) { "global" },
            configFlow = flowOf(config)
        )
    }

    private val plainBody = "{\"model\":\"m\",\"messages\":[{\"role\":\"user\",\"content\":\"hi\"}],\"stream\":true}"

    private suspend fun requestBody(server: MockWebServer, config: AiGuideConfig): String {
        server.enqueue(answer("好"))
        AiGuideClient().stream(config, listOf(AiGuideMessage("user", "hi"))).toList().forEach { it.getOrThrow() }
        return server.takeRequest().body.readUtf8()
    }

    @Test
    fun requestBodyPerProvider() = runTest {
        MockWebServer().use { server ->
            val extras = mapOf(
                AiGuideProvider.DEEPSEEK to "{\"tools\":[{\"type\":\"deepseek_web_search\"}],\"thinking\":{\"type\":\"disabled\"}}",
                AiGuideProvider.QWEN to
                    "{\"enable_search\":true,\"search_options\":{\"search_strategy\":\"turbo\",\"forced_search\":true}}",
                AiGuideProvider.ZHIPU to "{\"tools\":[{\"type\":\"web_search\",\"web_search\":{\"enable\":true," +
                    "\"search_engine\":\"search_std\",\"search_result\":false,\"count\":5,\"content_size\":\"medium\"}}]}"
            )
            for ((provider, extra) in extras) {
                val model = if (provider == AiGuideProvider.DEEPSEEK) DEEPSEEK_WEB_SEARCH_MODEL else "m"
                val body = Json.parseToJsonElement(requestBody(server, server.config(provider, model))).jsonObject
                val added = body.filterKeys { it !in setOf("model", "messages", "stream") }
                assertEquals(Json.parseToJsonElement(extra).jsonObject, added)
            }
        }
    }

    @Test
    fun requestBodyUnchangedWhenOffOrUnsupported() = runTest {
        MockWebServer().use { server ->
            for (provider in AiGuideProvider.entries) {
                assertEquals(plainBody, requestBody(server, server.config(provider, webSearch = false)))
            }
            val unsupported = listOf(
                AiGuideProvider.DEEPSEEK,
                AiGuideProvider.OPENAI,
                AiGuideProvider.SILICONFLOW,
                AiGuideProvider.CUSTOM,
                AiGuideProvider.KIMI
            )
            for (provider in unsupported) {
                assertEquals(plainBody, requestBody(server, server.config(provider)))
            }
        }
    }

    @Test
    fun testConnectionNeverSearches() = runTest {
        MockWebServer().use { server ->
            server.enqueue(answer("好"))
            AiGuideClient().testConnection(server.config(AiGuideProvider.QWEN))
            assertFalse(server.takeRequest().body.readUtf8().contains("search"))
        }
    }

    @Test
    fun kimiSearchesThenAnswers() = runTest {
        MockWebServer().use { server ->
            server.enqueue(
                MockResponse().setBody(
                    "{\"search_results\":[{\"title\":\"大提琴组曲\",\"url\":\"https://x.cn\",\"snippet\":\"s\"," +
                        "\"chunks\":[{\"text\":\"共六首\"}]},{\"title\":\"空\",\"snippet\":null}]}"
                )
            )
            server.enqueue(answer("正文"))
            val states = repository(server.config(AiGuideProvider.KIMI)).generate(track, ResolvedLanguage.ZH_CN).toList()
            assertEquals(AiGuideState.Done("正文", fromCache = false), states.last())

            val search = server.takeRequest()
            assertEquals("/v1/tools/search_pro", search.path)
            assertEquals("Bearer sk", search.getHeader("Authorization"))
            assertEquals(
                "{\"text_query\":\"Cello Suite Bach\",\"limit\":5,\"timeout_seconds\":30}",
                search.body.readUtf8()
            )
            val chat = server.takeRequest().body.readUtf8()
            assertTrue(chat.contains("网络资料：大提琴组曲：共六首"))
            assertFalse(chat.contains("x.cn"))
            assertFalse(chat.contains("\"tools\""))
        }
    }

    @Test
    fun kimiSearchFailureFallsBackToPlainPrompt() = runTest {
        MockWebServer().use { server ->
            server.enqueue(MockResponse().setResponseCode(500))
            server.enqueue(answer("正文"))
            val states = repository(server.config(AiGuideProvider.KIMI)).generate(track, ResolvedLanguage.ZH_CN).toList()
            assertEquals(AiGuideState.Done("正文", fromCache = false), states.last())
            server.takeRequest()
            val chat = server.takeRequest().body.readUtf8()
            assertFalse(chat.contains("网络资料"))
            assertFalse(chat.contains("联网检索"))
        }
    }

    @Test
    fun errorChunkIsNotCached() = runTest {
        MockWebServer().use { server ->
            for (webSearch in listOf(true, false)) {
                val repo = repository(server.config(AiGuideProvider.DEEPSEEK, DEEPSEEK_WEB_SEARCH_MODEL, webSearch))
                server.enqueue(
                    MockResponse().setBody(chunk("半截") + "data: {\"error\":{\"message\":\"x\"},\"choices\":[]}\n")
                )
                val states = repo.generate(track, ResolvedLanguage.ZH_CN).toList()
                assertEquals(AiGuideState.Error(AiGuideError.Incomplete), states.last())
                assertNull(repo.cached(track, ResolvedLanguage.ZH_CN))
            }
        }
    }

    @Test
    fun errorDuringSlowCollectIsStillReported() = runBlocking {
        MockWebServer().use { server ->
            server.enqueue(MockResponse().setBody(chunk("半截") + "data: {\"error\":{\"message\":\"x\"}}\n"))
            val states = mutableListOf<AiGuideState>()
            repository(server.config(AiGuideProvider.DEEPSEEK)).generate(track, ResolvedLanguage.ZH_CN).collect {
                states += it
                // 停留到错误到达，此时上一段内容还没处理完
                delay(300)
            }
            assertEquals(
                listOf(AiGuideState.Streaming("半截"), AiGuideState.Error(AiGuideError.Incomplete)),
                states
            )
        }
    }

    @Test
    fun badRequestIsReportedWithoutResend() = runTest {
        MockWebServer().use { server ->
            server.enqueue(MockResponse().setResponseCode(400))
            val searching = repository(server.config(AiGuideProvider.QWEN))
                .generate(track, ResolvedLanguage.ZH_CN).toList()
            assertEquals(AiGuideState.Error(AiGuideError.WebSearchUnsupported), searching.last())
            assertEquals(1, server.requestCount)

            server.enqueue(MockResponse().setResponseCode(400))
            val plain = repository(server.config(AiGuideProvider.QWEN, webSearch = false))
                .generate(track, ResolvedLanguage.ZH_CN).toList()
            assertEquals(AiGuideState.Error(AiGuideError.Server(400)), plain.last())
        }
    }

    @Test
    fun citationsAreRemovedFromStreamAndCache() = runTest {
        MockWebServer().use { server ->
            server.enqueue(answer("作于 1720 年", " [", "ref_1]。见[资料](https://", "a.com/b)。"))
            val repo = repository(server.config(AiGuideProvider.QWEN))
            val states = repo.generate(track, ResolvedLanguage.ZH_CN).toList()
            val expected = "作于 1720 年。见资料。"
            states.filterIsInstance<AiGuideState.Streaming>().forEach { assertTrue(expected.startsWith(it.text)) }
            assertEquals(AiGuideState.Done(expected, fromCache = false), states.last())
            assertEquals(expected, repo.cached(track, ResolvedLanguage.ZH_CN))
        }
    }

    @Test
    fun citationCleanerCases() {
        val cases = mapOf(
            "组曲[1]。" to "组曲。",
            "组曲 [ref_1] 完" to "组曲 完",
            "组曲[来源：ref_1]。" to "组曲。",
            "组曲[1, 2][^3]【4】。" to "组曲。",
            "见[维基百科](https://zh.wikipedia.org/wiki/A_(B))。" to "见维基百科。",
            "组曲[1](https://a.com)。" to "组曲。",
            "组曲（[来源](https://a.com)）。" to "组曲。",
            "见 https://a.com/x?y=1。" to "见。",
            "see www.example.com." to "see.",
            "链接（https://a.com）结束" to "链接结束",
            "Op. 27 No. 2" to "Op. 27 No. 2",
            "BWV 1007（1720）" to "BWV 1007（1720）",
            "Partita [Live] (remastered) [1998]" to "Partita [Live] (remastered) [1998]",
            "how the west was won (who" to "how the west was won (who",
            "未闭合 [Live\n下一行 [" to "未闭合 [Live\n下一行 ["
        )
        for ((input, expected) in cases) {
            assertEquals(input, expected, AiGuideCitationCleaner.clean(input, complete = true))
            var shown = ""
            for (length in 0..input.length) {
                val next = AiGuideCitationCleaner.clean(input.substring(0, length), complete = false)
                assertTrue("$input @$length: $next", next.startsWith(shown) && expected.startsWith(next))
                shown = next
            }
        }
    }

    @Test
    fun webSearchDefaultsOffAndKeepsOldSettings() = runTest {
        val dir = tempFolder.newFolder("store")
        val store = AiGuideConfigStore(
            PreferenceDataStoreFactory.create(produceFile = { File(dir, "c.preferences_pb") })
        )
        store.selectProvider(AiGuideProvider.QWEN)
        store.saveCredential(AiGuideProvider.QWEN, AiGuideCredential(apiKey = "sk", model = "qwen-plus"))
        assertFalse(store.config.first().webSearch)

        store.setWebSearch(true)
        val config = store.config.first()
        assertTrue(config.isWebSearchActive)
        assertEquals(AiGuideProvider.QWEN, config.provider)

        // 切到不支持的服务商只影响实际请求，不改开关值
        store.selectProvider(AiGuideProvider.OPENAI)
        assertTrue(store.config.first().webSearch)
        assertFalse(store.config.first().isWebSearchActive)
    }
}
