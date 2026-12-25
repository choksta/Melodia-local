package com.lin0721.linmusic.feature.settings.ui

import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.emptyPreferences
import com.lin0721.linmusic.core.aiguide.AiGuideClient
import com.lin0721.linmusic.core.aiguide.AiGuideConfigField
import com.lin0721.linmusic.core.aiguide.AiGuideConfigStore
import com.lin0721.linmusic.core.aiguide.AiGuideCredential
import com.lin0721.linmusic.core.aiguide.AiGuideModelList
import com.lin0721.linmusic.core.aiguide.AiGuideProvider
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class AiGuideSettingsViewModelTest {

    private val testDispatcher = StandardTestDispatcher()

    @Before
    fun setUp() {
        Dispatchers.setMain(testDispatcher)
    }

    @After
    fun tearDown() {
        Dispatchers.resetMain()
    }

    @Test
    fun `编辑A家Key后立即切换B家_A家落盘且B家不受影响_切回仍在`() = runTest(testDispatcher) {
        val dataStore = InMemoryPreferencesDataStore()
        val store = AiGuideConfigStore(dataStore)
        val vm = createViewModel(store, this)

        advanceUntilIdle()
        assertEquals(AiGuideProvider.DEEPSEEK, vm.uiState.value.provider)

        vm.updateApiKey("sk-deepseek-123")
        vm.selectProvider(AiGuideProvider.OPENAI)
        advanceUntilIdle()

        assertEquals(AiGuideProvider.OPENAI, vm.uiState.value.provider)
        assertEquals("", vm.uiState.value.apiKey)

        val persisted = store.settings.first()
        assertEquals(AiGuideProvider.OPENAI, persisted.provider)
        assertEquals("sk-deepseek-123", persisted.credentialOf(AiGuideProvider.DEEPSEEK).apiKey)
        assertEquals("", persisted.credentialOf(AiGuideProvider.OPENAI).apiKey)

        vm.selectProvider(AiGuideProvider.DEEPSEEK)
        advanceUntilIdle()
        assertEquals("sk-deepseek-123", vm.uiState.value.apiKey)
    }

    @Test
    fun `缺少必填字段时不发请求_自定义服务商可不填Key`() = runTest(testDispatcher) {
        val dataStore = InMemoryPreferencesDataStore()
        val store = AiGuideConfigStore(dataStore)
        var listCalls = 0
        var testCalls = 0
        val vm = createViewModel(
            store = store,
            scope = this,
            listModelsCall = { _, _ ->
                listCalls++
                Result.success(AiGuideModelList(listOf("m1"), AiGuideProvider.DEEPSEEK.baseUrl))
            },
            testConnectionCall = {
                testCalls++
                Result.success(Unit)
            }
        )
        advanceUntilIdle()

        vm.fetchModels()
        assertEquals(AiGuideFetchModelsState.MissingField(AiGuideConfigField.API_KEY), vm.uiState.value.fetchModelsState)
        assertEquals(0, listCalls)

        vm.testConnection()
        assertEquals(AiGuideTestState.MissingField(AiGuideConfigField.API_KEY), vm.uiState.value.testState)
        assertEquals(0, testCalls)

        vm.updateApiKey("sk-test")
        vm.testConnection()
        assertEquals(AiGuideTestState.MissingField(AiGuideConfigField.MODEL), vm.uiState.value.testState)
        assertEquals(0, testCalls)

        vm.selectProvider(AiGuideProvider.CUSTOM)
        vm.fetchModels()
        assertEquals(AiGuideFetchModelsState.MissingField(AiGuideConfigField.BASE_URL), vm.uiState.value.fetchModelsState)
        assertEquals(0, listCalls)

        vm.updateBaseUrl("http://localhost:11434/v1")
        vm.fetchModels()
        advanceUntilIdle()
        assertEquals(1, listCalls)
        assertEquals("m1", vm.uiState.value.model)

        vm.testConnection()
        advanceUntilIdle()
        assertEquals(1, testCalls)
        assertEquals(AiGuideTestState.Success, vm.uiState.value.testState)
    }

    @Test
    fun `切换服务商后迟到的获取模型结果被丢弃`() = runTest(testDispatcher) {
        val dataStore = InMemoryPreferencesDataStore()
        val store = AiGuideConfigStore(dataStore)
        val deferred = CompletableDeferred<Result<AiGuideModelList>>()
        val vm = createViewModel(
            store = store,
            scope = this,
            listModelsCall = { _, _ -> deferred.await() }
        )
        advanceUntilIdle()

        vm.updateApiKey("sk-deepseek")
        vm.fetchModels()
        testScheduler.runCurrent()
        assertEquals(AiGuideFetchModelsState.Fetching, vm.uiState.value.fetchModelsState)

        vm.selectProvider(AiGuideProvider.KIMI)
        testScheduler.runCurrent()
        assertEquals(AiGuideFetchModelsState.Idle, vm.uiState.value.fetchModelsState)

        deferred.complete(
            Result.success(
                AiGuideModelList(
                    models = listOf("deepseek-chat", "deepseek-reasoner"),
                    baseUrl = AiGuideProvider.DEEPSEEK.baseUrl
                )
            )
        )
        advanceUntilIdle()

        assertEquals(AiGuideProvider.KIMI, vm.uiState.value.provider)
        assertEquals(AiGuideFetchModelsState.Idle, vm.uiState.value.fetchModelsState)
        assertFalse(vm.uiState.value.showModelPicker)
        assertEquals("", vm.uiState.value.model)
    }

    @Test
    fun `自定义服务商获取模型自动补全v1并回写保存_单模型且空值时直接选中不弹层`() = runTest(testDispatcher) {
        val dataStore = InMemoryPreferencesDataStore()
        val store = AiGuideConfigStore(dataStore)
        store.selectProvider(AiGuideProvider.CUSTOM)
        store.saveCredential(
            AiGuideProvider.CUSTOM,
            AiGuideCredential(baseUrl = "https://example.com", apiKey = "sk-custom", model = "")
        )

        val vm = createViewModel(
            store = store,
            scope = this,
            listModelsCall = { _, _ ->
                Result.success(AiGuideModelList(listOf("my-single-model"), "https://example.com/v1"))
            }
        )
        advanceUntilIdle()

        vm.fetchModels()
        advanceUntilIdle()

        assertEquals("https://example.com/v1", vm.uiState.value.baseUrl)
        assertEquals("my-single-model", vm.uiState.value.model)
        assertFalse(vm.uiState.value.showModelPicker)
        assertTrue(vm.uiState.value.fetchModelsState is AiGuideFetchModelsState.Success)

        val persisted = store.settings.first().credentialOf(AiGuideProvider.CUSTOM)
        assertEquals("https://example.com/v1", persisted.baseUrl)
        assertEquals("my-single-model", persisted.model)
    }

    private fun createViewModel(
        store: AiGuideConfigStore,
        scope: TestScope,
        listModelsCall: suspend (String, String) -> Result<AiGuideModelList> = { _, _ ->
            Result.success(AiGuideModelList(emptyList(), ""))
        },
        testConnectionCall: suspend (com.lin0721.linmusic.core.aiguide.AiGuideConfig) -> Result<Unit> = {
            Result.success(Unit)
        }
    ): AiGuideSettingsViewModel = AiGuideSettingsViewModel(
        configStore = store,
        client = AiGuideClient(),
        persistScope = scope,
        listModelsCall = listModelsCall,
        testConnectionCall = testConnectionCall
    )

    private class InMemoryPreferencesDataStore(
        initial: Preferences = emptyPreferences()
    ) : DataStore<Preferences> {
        private val state = MutableStateFlow(initial)
        override val data: Flow<Preferences> = state

        override suspend fun updateData(transform: suspend (t: Preferences) -> Preferences): Preferences {
            val updated = transform(state.value)
            state.value = updated
            return updated
        }
    }
}
