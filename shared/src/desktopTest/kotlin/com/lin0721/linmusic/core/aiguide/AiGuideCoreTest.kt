package com.lin0721.linmusic.core.aiguide

import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import com.lin0721.linmusic.core.cache.MetadataCache
import com.lin0721.linmusic.core.i18n.ResolvedLanguage
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.test.runTest
import okhttp3.OkHttpClient
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import okhttp3.mockwebserver.SocketPolicy
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

class AiGuideCoreTest {

    @get:Rule
    val tempFolder = TemporaryFolder()

    @Test
    fun configEndpointUrlNormalization() {
        assertEquals(
            "https://api.example.com/chat/completions",
            AiGuideConfig("https://api.example.com", "k", "m").endpointUrl()
        )
        assertEquals(
            "https://api.example.com/v1/chat/completions",
            AiGuideConfig("https://api.example.com/v1/", "k", "m").endpointUrl()
        )
        assertEquals(
            "http://localhost:11434/v1/chat/completions",
            AiGuideConfig("http://localhost:11434/v1/chat/completions/", "k", "m").endpointUrl()
        )
        assertNull(AiGuideConfig("ftp://api.example.com/v1", "k", "m").endpointUrl())
        assertNull(AiGuideConfig("file:///etc/passwd", "k", "m").endpointUrl())
        assertNull(AiGuideConfig("   ", "k", "m").endpointUrl())
        assertTrue(AiGuideConfig("https://api.example.com", " ", "m", provider = AiGuideProvider.CUSTOM).isConfigured)
        assertTrue(AiGuideConfig("https://api.example.com", "k", "m").isConfigured)
    }

    @Test
    fun secretObfuscatorRoundTripAndFallback() {
        val plain = "sk-test-1234567890_密钥!@#"
        val encoded = SecretObfuscator.encode(plain)
        assertNotEquals(plain, encoded)
        assertEquals(plain, SecretObfuscator.decode(encoded))
        assertEquals("", SecretObfuscator.encode(""))
        assertEquals("", SecretObfuscator.decode(""))
        assertEquals("", SecretObfuscator.decode("!!!not-valid-base64!!!"))
    }

    @Test
    fun trackCacheKeyUsesIdOrHash() {
        val netease = AiGuideTrack(songId = 12345L, title = "Nocturne", artist = "Chopin", album = "Op.9")
        assertEquals("ne_12345_zh", netease.cacheKey(ResolvedLanguage.ZH_CN))
        assertEquals("ne_12345_en", netease.cacheKey(ResolvedLanguage.EN))

        val local = AiGuideTrack(songId = null, title = "月光奏鸣曲", artist = "贝多芬", album = "Op.27 No.2")
        val localKey = local.cacheKey(ResolvedLanguage.ZH_CN)
        assertTrue(localKey.matches(Regex("^local_[0-9a-f]{16}_zh$")))
        val zeroIdKey = local.copy(songId = 0L).cacheKey(ResolvedLanguage.EN)
        assertEquals(localKey.removeSuffix("_zh") + "_en", zeroIdKey)
    }

    @Test
    fun sectionParserHandlesNormalUntitleAndPartial() {
        assertTrue(AiGuideSectionParser.parse("   \n  ").isEmpty())

        val noHeading = AiGuideSectionParser.parse("一段纯介绍文字")
        assertEquals(listOf(AiGuideSection(null, "一段纯介绍文字")), noHeading)

        val full = AiGuideSectionParser.parse(
            "前言\n## 作曲家\n肖邦。\n## 创作背景\n1830年。\n## 乐章结构\n单乐章。\n## 欣赏要点\n留意右手"
        )
        assertEquals(5, full.size)
        assertEquals(AiGuideSection(null, "前言"), full[0])
        assertEquals(AiGuideSection("作曲家", "肖邦。"), full[1])
        assertEquals(AiGuideSection("欣赏要点", "留意右手"), full[4])

        val partial = AiGuideSectionParser.parse("## 作曲家\n贝多芬\n## 创作")
        assertEquals(
            listOf(AiGuideSection("作曲家", "贝多芬"), AiGuideSection("创作", "")),
            partial
        )
    }

    @Test
    fun sseLineParsingAndErrorMapping() {
        assertNull(AiGuideClient.parseSseLine("event: message"))
        assertNull(AiGuideClient.parseSseLine("data:   "))
        assertEquals(SseEvent.Done, AiGuideClient.parseSseLine("data: [DONE]"))
        assertNull(AiGuideClient.parseSseLine("data: {bad json"))
        assertNull(AiGuideClient.parseSseLine("""data: {"choices":[]}"""))
        assertNull(AiGuideClient.parseSseLine("""data: {"choices":[{"delta":{}}]}"""))
        assertEquals(
            SseEvent.Content("你好"),
            AiGuideClient.parseSseLine("""data: {"choices":[{"delta":{"content":"你好"}}]}""")
        )

        assertEquals(AiGuideError.InvalidKey, AiGuideClient.mapHttpError(401))
        assertEquals(AiGuideError.InvalidKey, AiGuideClient.mapHttpError(403))
        assertEquals(AiGuideError.NotFound, AiGuideClient.mapHttpError(404))
        assertEquals(AiGuideError.RateLimited, AiGuideClient.mapHttpError(429))
        assertEquals(AiGuideError.Server(502), AiGuideClient.mapHttpError(502))
    }

    @Test
    fun clientStreamParsesSseAndDropsLoggingInterceptor() = runTest {
        MockWebServer().use { server ->
            val sseBody = listOf(
                ": keepalive",
                """data: {"choices":[{"delta":{"role":"assistant"}}]}""",
                """data: {"choices":[]}""",
                "data: not-json",
                """data: {"choices":[{"delta":{"content":"## 作曲家\n"}}]}""",
                """data: {"choices":[{"delta":{"content":"巴赫"}}]}""",
                "data: [DONE]",
                """data: {"choices":[{"delta":{"content":"ignored"}}]}"""
            ).joinToString("\n") + "\n"
            server.enqueue(
                MockResponse()
                    .setResponseCode(200)
                    .addHeader("Content-Type", "text/event-stream")
                    .setBody(sseBody)
            )
            var interceptedHeader: String? = null
            val leakyClient = OkHttpClient.Builder()
                .addInterceptor { chain ->
                    interceptedHeader = chain.request().header("Authorization")
                    chain.proceed(chain.request())
                }
                .build()
            val client = AiGuideClient(leakyClient)
            val config = AiGuideConfig(
                baseUrl = server.url("/v1").toString(),
                apiKey = "sk-secret",
                model = "gpt-test"
            )
            val chunks = client.stream(config, AiGuidePrompt.build(AiGuideTrack(1L, "G弦上的咏叹调", "巴赫", ""), ResolvedLanguage.ZH_CN)).toList().map { it.getOrThrow() }
            assertEquals(listOf("## 作曲家\n", "巴赫"), chunks)
            assertNull(interceptedHeader)

            val recorded = server.takeRequest()
            assertEquals("/v1/chat/completions", recorded.path)
            assertEquals("Bearer sk-secret", recorded.getHeader("Authorization"))
        }
    }

    @Test
    fun repositoryCacheHitForceAndPartialErrorNotPersisted() = runTest {
        MockWebServer().use { server ->
            val dataDir = tempFolder.newFolder("aiguide-test")
            val dataStore = PreferenceDataStoreFactory.create(
                produceFile = { File(dataDir, "ai_guide.preferences_pb") }
            )
            val configStore = AiGuideConfigStore(dataStore)
            val cache = MetadataCache.scoped(File(dataDir, "cache")) { "global" }
            val repo = AiGuideRepository(configStore, AiGuideClient(), cache)
            val track = AiGuideTrack(songId = 42L, title = "命运交响曲", artist = "贝多芬", album = "")

            // 未配置
            assertEquals(
                listOf(AiGuideState.NotConfigured),
                repo.generate(track, ResolvedLanguage.ZH_CN).toList()
            )

            // 保存配置后校验空白标题
            configStore.selectProvider(AiGuideProvider.CUSTOM)
            configStore.saveCredential(
                AiGuideProvider.CUSTOM,
                AiGuideCredential(apiKey = "sk-1", model = "m1", baseUrl = server.url("/v1").toString())
            )
            val blankStates = repo.generate(track.copy(title = " "), ResolvedLanguage.ZH_CN).toList()
            assertEquals(listOf(AiGuideState.Error(AiGuideError.Parse)), blankStates)

            // 首次生成成功并写入缓存
            server.enqueue(
                MockResponse()
                    .setResponseCode(200)
                    .setBody(
                        """data: {"choices":[{"delta":{"content":"## 作曲家\n贝多芬"}}]}""" + "\n" +
                            "data: [DONE]\n"
                    )
            )
            val firstStates = repo.generate(track, ResolvedLanguage.ZH_CN).toList()
            assertTrue(firstStates.first() is AiGuideState.Streaming)
            assertEquals(AiGuideState.Done("## 作曲家\n贝多芬", fromCache = false), firstStates.last())
            assertEquals("## 作曲家\n贝多芬", repo.cached(track, ResolvedLanguage.ZH_CN))

            // 非 force 命中缓存，不发起请求
            val cachedStates = repo.generate(track, ResolvedLanguage.ZH_CN, force = false).toList()
            assertEquals(listOf(AiGuideState.Done("## 作曲家\n贝多芬", fromCache = true)), cachedStates)
            assertEquals(1, server.requestCount)

            // force 跳过缓存重新请求
            server.enqueue(
                MockResponse()
                    .setResponseCode(200)
                    .setBody(
                        """data: {"choices":[{"delta":{"content":"## 作曲家\n路德维希·凡·贝多芬"}}]}""" + "\n" +
                            "data: [DONE]\n"
                    )
            )
            val forcedStates = repo.generate(track, ResolvedLanguage.ZH_CN, force = true).toList()
            assertEquals(
                AiGuideState.Done("## 作曲家\n路德维希·凡·贝多芬", fromCache = false),
                forcedStates.last()
            )
            assertEquals(2, server.requestCount)

            // 429 错误不写缓存
            val failingTrack = AiGuideTrack(songId = 99L, title = "冬之旅", artist = "舒伯特", album = "")
            server.enqueue(MockResponse().setResponseCode(429))
            val errorStates = repo.generate(failingTrack, ResolvedLanguage.ZH_CN).toList()
            assertEquals(listOf(AiGuideState.Error(AiGuideError.RateLimited)), errorStates)
            assertNull(repo.cached(failingTrack, ResolvedLanguage.ZH_CN))

            // 流式已输出部分内容后断连，不得落盘
            val truncatedTrack = AiGuideTrack(songId = 100L, title = "魔王", artist = "舒伯特", album = "")
            server.enqueue(
                MockResponse()
                    .setResponseCode(200)
                    .setChunkedBody("""data: {"choices":[{"delta":{"content":"## 作曲家\n舒伯"}}]}""" + "\n", 16)
                    .setSocketPolicy(SocketPolicy.DISCONNECT_DURING_RESPONSE_BODY)
            )
            val truncatedStates = repo.generate(truncatedTrack, ResolvedLanguage.ZH_CN).toList()
            assertTrue(truncatedStates.last() is AiGuideState.Error)
            assertNull(repo.cached(truncatedTrack, ResolvedLanguage.ZH_CN))
        }
    }

    @Test
    fun clientTestConnectionMapsResult() = runTest {
        MockWebServer().use { server ->
            val client = AiGuideClient()
            val unconfigured = client.testConnection(AiGuideConfig())
            assertTrue(unconfigured.exceptionOrNull() is AiGuideError.NotConfigured)

            val config = AiGuideConfig(server.url("/v1").toString(), "sk-ok", "gpt-test")
            server.enqueue(MockResponse().setResponseCode(200).setBody("data: [DONE]\n"))
            assertTrue(client.testConnection(config).isSuccess)
            val recorded = server.takeRequest()
            val body = recorded.body.readUtf8()
            assertFalse(body.contains("max_tokens"))
            assertTrue(body.contains("\"stream\":true"))

            server.enqueue(MockResponse().setResponseCode(401))
            assertEquals(AiGuideError.InvalidKey, client.testConnection(config).exceptionOrNull())
        }
    }

    @Test
    fun providerFromIdAndFromBaseUrl() {
        assertEquals(AiGuideProvider.DEEPSEEK, AiGuideProvider.fromId("deepseek"))
        assertNull(AiGuideProvider.fromId("unknown"))

        assertEquals(AiGuideProvider.DEEPSEEK, AiGuideProvider.fromBaseUrl("https://api.deepseek.com"))
        assertEquals(AiGuideProvider.DEEPSEEK, AiGuideProvider.fromBaseUrl("  https://API.DEEPSEEK.COM/v1/  "))
        assertEquals(
            AiGuideProvider.DEEPSEEK,
            AiGuideProvider.fromBaseUrl("https://api.deepseek.com/v1/chat/completions/")
        )
        assertEquals(
            AiGuideProvider.QWEN,
            AiGuideProvider.fromBaseUrl("https://dashscope.aliyuncs.com/compatible-mode/v1/chat/completions")
        )
        assertEquals(
            AiGuideProvider.OPENAI,
            AiGuideProvider.fromBaseUrl("https://api.openai.com/v1/")
        )
        assertEquals(AiGuideProvider.CUSTOM, AiGuideProvider.fromBaseUrl("https://my-proxy.example.com/v1"))
        assertEquals(AiGuideProvider.CUSTOM, AiGuideProvider.fromBaseUrl("   "))
    }

    @Test
    fun configMissingFieldOrder() {
        assertEquals(AiGuideConfigField.BASE_URL, AiGuideConfig("", "sk", "m").missingField)
        AiGuideProvider.entries.filter { it != AiGuideProvider.CUSTOM }.forEach { provider ->
            assertEquals(AiGuideConfigField.API_KEY, AiGuideConfig(provider.baseUrl, " ", "m", provider = provider).missingField)
        }
        assertEquals(AiGuideConfigField.MODEL, AiGuideConfig("https://api.openai.com/v1", "sk", "").missingField)
        assertNull(AiGuideConfig("https://api.openai.com/v1", "sk", "m").missingField)
    }

    @Test
    fun configStoreIsolatesCredentialsAcrossProviders() = runTest {
        val dataDir = tempFolder.newFolder("aiguide-isolation")
        val dataStore = PreferenceDataStoreFactory.create(
            produceFile = { File(dataDir, "ai_guide_iso.preferences_pb") }
        )
        val store = AiGuideConfigStore(dataStore)

        store.selectProvider(AiGuideProvider.DEEPSEEK)
        store.saveCredential(AiGuideProvider.DEEPSEEK, AiGuideCredential(apiKey = "sk-ds", model = "deepseek-chat"))
        store.selectProvider(AiGuideProvider.OPENAI)
        store.saveCredential(AiGuideProvider.OPENAI, AiGuideCredential(apiKey = "sk-oa", model = "gpt-4o"))
        store.saveCredential(
            AiGuideProvider.CUSTOM,
            AiGuideCredential(apiKey = "sk-cu", model = "local-m", baseUrl = "http://localhost:11434/v1")
        )
        store.setAutoGenerate(true)

        val onOpenAi = store.settings.first()
        assertEquals(AiGuideProvider.OPENAI, onOpenAi.provider)
        assertEquals("sk-oa", onOpenAi.toConfig().apiKey)
        assertEquals(AiGuideProvider.OPENAI.baseUrl, onOpenAi.toConfig().baseUrl)
        assertTrue(onOpenAi.autoGenerateOnTrackChange)

        // 切回 DeepSeek，原有 Key 和模型仍在
        store.selectProvider(AiGuideProvider.DEEPSEEK)
        val onDeepSeek = store.config.first()
        assertEquals(AiGuideProvider.DEEPSEEK.baseUrl, onDeepSeek.baseUrl)
        assertEquals("sk-ds", onDeepSeek.apiKey)
        assertEquals("deepseek-chat", onDeepSeek.model)

        // 切到 Custom，使用自填地址
        store.selectProvider(AiGuideProvider.CUSTOM)
        val onCustom = store.config.first()
        assertEquals("http://localhost:11434/v1", onCustom.baseUrl)
        assertEquals("sk-cu", onCustom.apiKey)
        assertEquals("local-m", onCustom.model)
    }

    @Test
    fun configStoreMigratesLegacyFormatsAndDeletesLegacyKeys() = runTest {
        val legacyBase = stringPreferencesKey("base_url")
        val legacyKey = stringPreferencesKey("api_key_obf")
        val legacyModel = stringPreferencesKey("model")
        val legacyAuto = booleanPreferencesKey("auto_generate_on_track_change")

        // 1. 预设地址且模型为空，仍保留 Key
        run {
            val dir = tempFolder.newFolder("legacy-preset")
            val ds = PreferenceDataStoreFactory.create { File(dir, "p.preferences_pb") }
            ds.edit {
                it[legacyBase] = "https://api.deepseek.com/v1/"
                it[legacyKey] = SecretObfuscator.encode("sk-ds-old")
                it[legacyModel] = ""
                it[legacyAuto] = true
            }
            val store = AiGuideConfigStore(ds)
            val s = store.settings.first()
            assertEquals(AiGuideProvider.DEEPSEEK, s.provider)
            assertEquals("sk-ds-old", s.credentialOf(AiGuideProvider.DEEPSEEK).apiKey)
            assertEquals("", s.credentialOf(AiGuideProvider.DEEPSEEK).model)
            assertTrue(s.autoGenerateOnTrackChange)

            store.setAutoGenerate(true)
            val raw = ds.data.first()
            assertFalse(raw.contains(legacyBase))
            assertFalse(raw.contains(legacyKey))
            assertFalse(raw.contains(legacyModel))
            assertEquals("deepseek", raw[stringPreferencesKey("provider")])
            assertEquals(SecretObfuscator.encode("sk-ds-old"), raw[stringPreferencesKey("api_key_obf_deepseek")])
        }

        // 2. 自定义地址
        run {
            val dir = tempFolder.newFolder("legacy-custom")
            val ds = PreferenceDataStoreFactory.create { File(dir, "c.preferences_pb") }
            ds.edit {
                it[legacyBase] = "https://proxy.example.com/v1"
                it[legacyKey] = SecretObfuscator.encode("sk-cu-old")
                it[legacyModel] = "my-model"
            }
            val store = AiGuideConfigStore(ds)
            val s = store.settings.first()
            assertEquals(AiGuideProvider.CUSTOM, s.provider)
            assertEquals("https://proxy.example.com/v1", s.credentialOf(AiGuideProvider.CUSTOM).baseUrl)
            assertEquals("sk-cu-old", s.credentialOf(AiGuideProvider.CUSTOM).apiKey)
            assertEquals("my-model", s.credentialOf(AiGuideProvider.CUSTOM).model)
        }

        // 3. 只有 Key 无地址，归入 CUSTOM
        run {
            val dir = tempFolder.newFolder("legacy-key-only")
            val ds = PreferenceDataStoreFactory.create { File(dir, "k.preferences_pb") }
            ds.edit {
                it[legacyBase] = ""
                it[legacyKey] = SecretObfuscator.encode("sk-only")
                it[legacyModel] = ""
            }
            val store = AiGuideConfigStore(ds)
            val s = store.settings.first()
            assertEquals(AiGuideProvider.CUSTOM, s.provider)
            assertEquals("sk-only", s.credentialOf(AiGuideProvider.CUSTOM).apiKey)
        }
    }

    @Test
    fun blankKeyOmitsAuthorizationHeader() = runTest {
        MockWebServer().use { server ->
            val client = AiGuideClient()
            val baseUrl = server.url("/v1").toString()

            server.enqueue(MockResponse().setBody("""{"data":[{"id":"qwen3"}]}"""))
            assertEquals(listOf("qwen3"), client.listModels(baseUrl, " ").getOrThrow().models)
            assertNull(server.takeRequest().getHeader("Authorization"))

            server.enqueue(
                MockResponse().setBody("""data: {"choices":[{"delta":{"content":"巴赫"}}]}""" + "\n\ndata: [DONE]\n")
            )
            val config = AiGuideConfig(baseUrl, " ", "qwen3", provider = AiGuideProvider.CUSTOM)
            assertEquals(listOf("巴赫"), client.stream(config, listOf(AiGuideMessage("user", "hi"))).toList().map { it.getOrThrow() })
            assertNull(server.takeRequest().getHeader("Authorization"))
        }
    }

    @Test
    fun clientListModelsSuccessAndErrors() = runTest {
        MockWebServer().use { server ->
            val client = AiGuideClient()

            // 地址无效
            assertEquals(AiGuideError.NotFound, client.listModels("ftp://bad", "sk-1").exceptionOrNull())

            // 成功：去重保序，且含 /chat/completions 时规范化到 /v1/models
            server.enqueue(
                MockResponse()
                    .setResponseCode(200)
                    .setBody(
                        """{"object":"list","data":[{"id":"m-b","owned_by":"x"},{"id":" m-a "},{"id":"m-b"},{"id":"   "},{"id":"m-c"}]}"""
                    )
            )
            val expectedV1Base = server.url("/v1").toString().trimEnd('/')
            val ok = client.listModels(server.url("/v1/chat/completions/").toString(), "sk-key").getOrThrow()
            assertEquals(AiGuideModelList(listOf("m-b", "m-a", "m-c"), expectedV1Base), ok)
            val req = server.takeRequest()
            assertEquals("/v1/models", req.path)
            assertEquals("GET", req.method)
            assertEquals("Bearer sk-key", req.getHeader("Authorization"))

            // 401 只发一次请求，不重试备选地址
            val before401 = server.requestCount
            server.enqueue(MockResponse().setResponseCode(401))
            assertEquals(
                AiGuideError.InvalidKey,
                client.listModels(server.url("/v1").toString(), "sk-bad").exceptionOrNull()
            )
            assertEquals(before401 + 1, server.requestCount)
            server.takeRequest()

            // 空列表不触发重试
            val beforeEmpty = server.requestCount
            server.enqueue(MockResponse().setResponseCode(200).setBody("""{"data":[]}"""))
            assertEquals(
                AiGuideError.Parse,
                client.listModels(server.url("/v1").toString(), "sk-key").exceptionOrNull()
            )
            assertEquals(beforeEmpty + 1, server.requestCount)
            server.takeRequest()

            // 坏 JSON 会重试一次备选地址；若仍失败则返回第一次的错误
            val beforeBad = server.requestCount
            server.enqueue(MockResponse().setResponseCode(200).setBody("{not-json"))
            server.enqueue(MockResponse().setResponseCode(500))
            assertEquals(
                AiGuideError.Parse,
                client.listModels(server.url("/v1").toString(), "sk-key").exceptionOrNull()
            )
            assertEquals(beforeBad + 2, server.requestCount)
            server.takeRequest()
            server.takeRequest()

            // 200 但不是模型列表时同样尝试备选地址
            server.enqueue(MockResponse().setResponseCode(200).setBody("""{"error":"not found"}"""))
            server.enqueue(MockResponse().setResponseCode(200).setBody("""{"data":[{"id":"m-1"}]}"""))
            assertEquals(
                listOf("m-1"),
                client.listModels(server.url("/").toString(), "sk-key").getOrThrow().models
            )
            server.takeRequest()
            server.takeRequest()

            // 根地址 404 后自动改用 /v1，返回的 baseUrl 带 /v1
            val rootBase = server.url("/").toString().trimEnd('/')
            server.enqueue(MockResponse().setResponseCode(404))
            server.enqueue(
                MockResponse()
                    .setResponseCode(200)
                    .setBody("""{"data":[{"id":"gpt-4o"},{"id":"text-embedding-3-small"}]}""")
            )
            val fallbackOk = client.listModels(rootBase, "sk-key").getOrThrow()
            assertEquals(AiGuideModelList(listOf("gpt-4o"), "$rootBase/v1"), fallbackOk)
            assertEquals("/models", server.takeRequest().path)
            assertEquals("/v1/models", server.takeRequest().path)
        }
    }

    @Test
    fun clientFiltersNonChatModelsWithFallback() {
        val mixed = listOf(
            "qwen-vl-max",
            "gpt-4o",
            "text-embedding-3-small",
            "gpt-image-1",
            "qwen-image-plus",
            "stable-diffusion-xl",
            "my-text-to-video",
            "whisper-large-v3",
            "bge-reranker-base",
            "gpt-4o-audio-omni"
        )
        assertEquals(
            listOf("qwen-vl-max", "gpt-4o", "gpt-4o-audio-omni"),
            AiGuideClient.filterChatModels(mixed)
        )

        val allNonChat = listOf("text-embedding-3-small", "gpt-image-1")
        assertEquals(allNonChat, AiGuideClient.filterChatModels(allNonChat))
    }
}
