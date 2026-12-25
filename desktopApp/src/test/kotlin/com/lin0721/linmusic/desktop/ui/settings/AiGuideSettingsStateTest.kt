package com.lin0721.linmusic.desktop.ui.settings

import com.lin0721.linmusic.core.aiguide.AiGuideConfig
import com.lin0721.linmusic.core.aiguide.AiGuideConfigField
import com.lin0721.linmusic.core.aiguide.AiGuideCredential
import com.lin0721.linmusic.core.aiguide.AiGuideModelList
import com.lin0721.linmusic.core.aiguide.AiGuideProvider
import com.lin0721.linmusic.core.aiguide.AiGuideSettings
import com.lin0721.linmusic.core.i18n.AppI18n
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class AiGuideSettingsStateTest {

    private class Harness(
        val settingsFlow: MutableSharedFlow<AiGuideSettings>,
        val savedProviders: MutableList<AiGuideProvider>,
        val savedCredentials: MutableList<Pair<AiGuideProvider, AiGuideCredential>>,
        val savedAutoGenerate: MutableList<Boolean>,
        val testCalls: MutableList<AiGuideConfig>,
        val listCalls: MutableList<Pair<String, String>>,
        val state: AiGuideSettingsState
    )

    private fun TestScope.createHarness(
        testConnectionFn: suspend (AiGuideConfig) -> Result<Unit> = { Result.success(Unit) },
        listModelsFn: suspend (String, String) -> Result<AiGuideModelList> = { url, _ ->
            Result.success(AiGuideModelList(listOf("m1", "m2"), url))
        },
        debounceMs: Long = 500L
    ): Harness {
        val flow = MutableSharedFlow<AiGuideSettings>(replay = 1)
        val savedProviders = mutableListOf<AiGuideProvider>()
        val savedCredentials = mutableListOf<Pair<AiGuideProvider, AiGuideCredential>>()
        val savedAutoGenerate = mutableListOf<Boolean>()
        val testCalls = mutableListOf<AiGuideConfig>()
        val listCalls = mutableListOf<Pair<String, String>>()
        val state = AiGuideSettingsState(
            settingsFlow = flow,
            saveProviderFn = { savedProviders.add(it) },
            saveCredentialFn = { p, c -> savedCredentials.add(p to c) },
            saveAutoGenerateFn = { savedAutoGenerate.add(it) },
            saveWebSearchFn = {},
            testConnectionFn = { cfg ->
                testCalls.add(cfg)
                testConnectionFn(cfg)
            },
            listModelsFn = { url, key ->
                listCalls.add(url to key)
                listModelsFn(url, key)
            },
            scope = backgroundScope,
            persistScope = backgroundScope,
            saveDebounceMs = debounceMs
        )
        return Harness(flow, savedProviders, savedCredentials, savedAutoGenerate, testCalls, listCalls, state)
    }

    @Test
    fun `加载完成前不写盘且已存配置不被清空`() = runTest(UnconfinedTestDispatcher()) {
        val h = createHarness()

        h.state.updateApiKey("sk-before-load")
        h.state.selectProvider(AiGuideProvider.OPENAI)
        h.state.setAutoGenerate(true)
        h.state.flushPendingSave()
        advanceTimeBy(1_000L)
        runCurrent()

        assertTrue(h.savedCredentials.isEmpty())
        assertTrue(h.savedProviders.isEmpty())
        assertTrue(h.savedAutoGenerate.isEmpty())
        assertFalse(h.state.uiState.value.hydrated)

        val stored = AiGuideSettings(
            provider = AiGuideProvider.KIMI,
            credentials = mapOf(
                AiGuideProvider.KIMI to AiGuideCredential(apiKey = "sk-kimi", model = "moonshot-v1-8k")
            ),
            autoGenerateOnTrackChange = true
        )
        h.settingsFlow.emit(stored)
        runCurrent()

        assertTrue(h.state.uiState.value.hydrated)
        assertEquals(AiGuideProvider.KIMI, h.state.uiState.value.provider)
        assertEquals("sk-kimi", h.state.uiState.value.apiKey)
        assertEquals("moonshot-v1-8k", h.state.uiState.value.model)
        assertTrue(h.state.uiState.value.autoGenerate)
    }

    @Test
    fun `编辑 Key 后立即切换服务商，各自凭据隔离且切回后仍在`() = runTest(UnconfinedTestDispatcher()) {
        val h = createHarness()
        h.settingsFlow.emit(
            AiGuideSettings(
                provider = AiGuideProvider.DEEPSEEK,
                credentials = mapOf(
                    AiGuideProvider.OPENAI to AiGuideCredential(apiKey = "sk-openai", model = "gpt-4o-mini")
                )
            )
        )
        runCurrent()

        h.state.updateApiKey("sk-deepseek-new")
        h.state.selectProvider(AiGuideProvider.OPENAI)
        advanceTimeBy(1_000L)
        runCurrent()

        assertEquals(
            listOf(AiGuideProvider.DEEPSEEK to AiGuideCredential(apiKey = "sk-deepseek-new", model = "")),
            h.savedCredentials
        )
        assertEquals(listOf(AiGuideProvider.OPENAI), h.savedProviders)
        assertEquals("sk-openai", h.state.uiState.value.apiKey)
        assertEquals("gpt-4o-mini", h.state.uiState.value.model)

        h.state.selectProvider(AiGuideProvider.DEEPSEEK)
        runCurrent()
        assertEquals("sk-deepseek-new", h.state.uiState.value.apiKey)
    }

    @Test
    fun `缺少必填字段时不发请求并提示缺失项`() = runTest(UnconfinedTestDispatcher()) {
        val h = createHarness()
        val strings = AppI18n.current.settingsDetail.aiGuide
        h.settingsFlow.emit(AiGuideSettings(provider = AiGuideProvider.CUSTOM))
        runCurrent()

        h.state.fetchModels()
        assertTrue(h.listCalls.isEmpty())
        assertEquals(
            FetchModelsState.Failed(strings.missingField(AiGuideConfigField.BASE_URL)),
            h.state.uiState.value.fetchState
        )

        h.state.selectProvider(AiGuideProvider.OPENAI)
        h.state.fetchModels()
        assertTrue(h.listCalls.isEmpty())
        assertEquals(
            FetchModelsState.Failed(strings.missingField(AiGuideConfigField.API_KEY)),
            h.state.uiState.value.fetchState
        )

        h.state.updateApiKey("sk-openai")
        h.state.testConnection()
        assertTrue(h.testCalls.isEmpty())
        assertEquals(
            TestConnectionState.Failed(strings.missingField(AiGuideConfigField.MODEL)),
            h.state.uiState.value.testState
        )
    }

    @Test
    fun `自定义服务商不填 Key 也能获取模型与测试连接`() = runTest(UnconfinedTestDispatcher()) {
        val h = createHarness()
        h.settingsFlow.emit(AiGuideSettings(provider = AiGuideProvider.CUSTOM))
        runCurrent()

        h.state.updateBaseUrl("http://localhost:11434/v1")
        h.state.fetchModels()
        runCurrent()
        assertEquals(listOf("http://localhost:11434/v1" to ""), h.listCalls)

        h.state.selectModel("m1")
        h.state.testConnection()
        runCurrent()
        assertEquals("", h.testCalls.single().apiKey)
        assertEquals(TestConnectionState.Success, h.state.uiState.value.testState)
    }

    @Test
    fun `切换服务商后迟到的获取模型结果被丢弃`() = runTest(UnconfinedTestDispatcher()) {
        val gate = CompletableDeferred<Result<AiGuideModelList>>()
        val h = createHarness(listModelsFn = { _, _ -> gate.await() })
        h.settingsFlow.emit(
            AiGuideSettings(
                provider = AiGuideProvider.DEEPSEEK,
                credentials = mapOf(
                    AiGuideProvider.DEEPSEEK to AiGuideCredential(apiKey = "sk-ds")
                )
            )
        )
        runCurrent()

        h.state.fetchModels()
        runCurrent()
        assertEquals(FetchModelsState.Fetching, h.state.uiState.value.fetchState)

        h.state.selectProvider(AiGuideProvider.OPENAI)
        runCurrent()
        assertEquals(FetchModelsState.Idle, h.state.uiState.value.fetchState)

        gate.complete(Result.success(AiGuideModelList(listOf("deepseek-chat"), AiGuideProvider.DEEPSEEK.baseUrl)))
        runCurrent()

        assertNull(h.state.uiState.value.modelPickerCandidates)
        assertEquals("", h.state.uiState.value.model)
        assertEquals(AiGuideProvider.OPENAI, h.state.uiState.value.provider)
    }

    @Test
    fun `自定义服务商自动补齐 v1 地址并回填保存，单模型且空值时直接选中`() = runTest(UnconfinedTestDispatcher()) {
        val h = createHarness(
            listModelsFn = { _, _ ->
                Result.success(AiGuideModelList(listOf("only-model"), "https://custom.example.com/v1"))
            }
        )
        h.settingsFlow.emit(
            AiGuideSettings(
                provider = AiGuideProvider.CUSTOM,
                credentials = mapOf(
                    AiGuideProvider.CUSTOM to AiGuideCredential(
                        baseUrl = "https://custom.example.com",
                        apiKey = "sk-custom"
                    )
                )
            )
        )
        runCurrent()

        h.state.fetchModels()
        runCurrent()

        assertEquals("https://custom.example.com/v1", h.state.uiState.value.baseUrl)
        assertEquals("only-model", h.state.uiState.value.model)
        assertNull(h.state.uiState.value.modelPickerCandidates)
        assertEquals(
            AiGuideCredential(
                apiKey = "sk-custom",
                model = "only-model",
                baseUrl = "https://custom.example.com/v1"
            ),
            h.savedCredentials.last().second
        )
    }

    @Test
    fun `输入后立即获取模型时，防抖保存不会覆盖补齐后的地址`() = runTest(UnconfinedTestDispatcher()) {
        val h = createHarness(
            listModelsFn = { url, _ -> Result.success(AiGuideModelList(listOf("m1", "m2"), "$url/v1")) }
        )
        h.settingsFlow.emit(
            AiGuideSettings(
                provider = AiGuideProvider.CUSTOM,
                credentials = mapOf(AiGuideProvider.CUSTOM to AiGuideCredential(apiKey = "sk-custom"))
            )
        )
        runCurrent()

        h.state.updateBaseUrl("https://custom.example.com")
        h.state.fetchModels()
        advanceTimeBy(1_000L)
        runCurrent()

        assertEquals("https://custom.example.com/v1", h.savedCredentials.last().second.baseUrl)
    }

    @Test
    fun `已填模型不在返回列表时置顶展示且搜索忽略大小写`() = runTest(UnconfinedTestDispatcher()) {
        val h = createHarness(
            listModelsFn = { url, _ ->
                Result.success(AiGuideModelList(listOf("gpt-4o-mini", "gpt-4.1"), url))
            }
        )
        h.settingsFlow.emit(
            AiGuideSettings(
                provider = AiGuideProvider.OPENAI,
                credentials = mapOf(
                    AiGuideProvider.OPENAI to AiGuideCredential(apiKey = "sk-oai", model = "custom-model")
                )
            )
        )
        runCurrent()

        h.state.fetchModels()
        runCurrent()

        assertEquals(listOf("custom-model", "gpt-4o-mini", "gpt-4.1"), h.state.uiState.value.modelPickerCandidates)
        h.state.updateModelSearchQuery("MINI")
        assertEquals(listOf("gpt-4o-mini"), h.state.uiState.value.filteredModels)
    }

    @Test
    fun `离开页面时 onDispose 立即落盘未保存编辑`() = runTest(UnconfinedTestDispatcher()) {
        val h = createHarness()
        h.settingsFlow.emit(AiGuideSettings(provider = AiGuideProvider.DEEPSEEK))
        runCurrent()

        h.state.updateApiKey("sk-last-edit")
        assertTrue(h.savedCredentials.isEmpty())

        h.state.onDispose()
        runCurrent()

        assertEquals(
            listOf(AiGuideProvider.DEEPSEEK to AiGuideCredential(apiKey = "sk-last-edit", model = "")),
            h.savedCredentials
        )
    }
}
