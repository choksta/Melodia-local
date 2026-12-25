package com.lin0721.linmusic.desktop.ui.settings

import com.lin0721.linmusic.core.aiguide.AiGuideClient
import com.lin0721.linmusic.core.aiguide.AiGuideConfig
import com.lin0721.linmusic.core.aiguide.AiGuideConfigField
import com.lin0721.linmusic.core.aiguide.AiGuideConfigStore
import com.lin0721.linmusic.core.aiguide.AiGuideCredential
import com.lin0721.linmusic.core.aiguide.AiGuideError
import com.lin0721.linmusic.core.aiguide.AiGuideModelList
import com.lin0721.linmusic.core.aiguide.AiGuideProvider
import com.lin0721.linmusic.core.aiguide.AiGuideSettings
import com.lin0721.linmusic.core.i18n.AppI18n
import com.lin0721.linmusic.desktop.ui.lyricsview.formatAiGuideError
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

private const val DEFAULT_SAVE_DEBOUNCE_MS = 500L

internal sealed interface TestConnectionState {
    data object Idle : TestConnectionState
    data object Testing : TestConnectionState
    data object Success : TestConnectionState
    data class Failed(val reason: String) : TestConnectionState
}

internal sealed interface FetchModelsState {
    data object Idle : FetchModelsState
    data object Fetching : FetchModelsState
    data class Failed(val reason: String) : FetchModelsState
}

internal data class AiGuideSettingsUiState(
    val hydrated: Boolean = false,
    val provider: AiGuideProvider = AiGuideProvider.DEEPSEEK,
    val baseUrl: String = "",
    val apiKey: String = "",
    val model: String = "",
    val autoGenerate: Boolean = false,
    val webSearch: Boolean = false,
    val showApiKey: Boolean = false,
    val testState: TestConnectionState = TestConnectionState.Idle,
    val fetchState: FetchModelsState = FetchModelsState.Idle,
    val modelPickerCandidates: List<String>? = null,
    val modelSearchQuery: String = ""
) {
    val filteredModels: List<String>
        get() {
            val all = modelPickerCandidates ?: return emptyList()
            val query = modelSearchQuery.trim()
            if (query.isEmpty()) return all
            return all.filter { it.contains(query, ignoreCase = true) }
        }
}

// 桌面端 AI 导听设置状态机：按服务商隔离凭据、防抖固定目标服务商、丢弃过期请求结果
internal class AiGuideSettingsState internal constructor(
    settingsFlow: Flow<AiGuideSettings>,
    private val saveProviderFn: suspend (AiGuideProvider) -> Unit,
    private val saveCredentialFn: suspend (AiGuideProvider, AiGuideCredential) -> Unit,
    private val saveAutoGenerateFn: suspend (Boolean) -> Unit,
    private val saveWebSearchFn: suspend (Boolean) -> Unit,
    private val testConnectionFn: suspend (AiGuideConfig) -> Result<Unit>,
    private val listModelsFn: suspend (baseUrl: String, apiKey: String) -> Result<AiGuideModelList>,
    private val scope: CoroutineScope,
    private val persistScope: CoroutineScope = scope,
    private val saveDebounceMs: Long = DEFAULT_SAVE_DEBOUNCE_MS
) {
    @OptIn(ExperimentalCoroutinesApi::class)
    constructor(
        configStore: AiGuideConfigStore,
        client: AiGuideClient,
        scope: CoroutineScope,
        // 独立于界面作用域，离开页面不中断写入；单并发保证先后顺序，避免旧内容后写入
        persistScope: CoroutineScope = CoroutineScope(SupervisorJob() + Dispatchers.IO.limitedParallelism(1))
    ) : this(
        settingsFlow = configStore.settings,
        saveProviderFn = configStore::selectProvider,
        saveCredentialFn = configStore::saveCredential,
        saveAutoGenerateFn = configStore::setAutoGenerate,
        saveWebSearchFn = configStore::setWebSearch,
        testConnectionFn = client::testConnection,
        listModelsFn = client::listModels,
        scope = scope,
        persistScope = persistScope
    )

    private val _uiState = MutableStateFlow(AiGuideSettingsUiState())
    val uiState: StateFlow<AiGuideSettingsUiState> = _uiState.asStateFlow()

    private val credentials = LinkedHashMap<AiGuideProvider, AiGuideCredential>()
    private val dirtyProviders = LinkedHashSet<AiGuideProvider>()

    private var hydrated = false
    private var currentProvider = AiGuideProvider.DEEPSEEK
    private var autoGenerate = false
    private var webSearch = false
    private var showApiKey = false
    private var testState: TestConnectionState = TestConnectionState.Idle
    private var fetchState: FetchModelsState = FetchModelsState.Idle
    private var modelPickerCandidates: List<String>? = null
    private var modelSearchQuery = ""

    private var debounceJob: Job? = null
    private var testJob: Job? = null
    private var fetchJob: Job? = null
    private var testToken = 0L
    private var fetchToken = 0L

    init {
        scope.launch {
            settingsFlow.collect { stored ->
                if (!hydrated) {
                    currentProvider = stored.provider
                    autoGenerate = stored.autoGenerateOnTrackChange
                    webSearch = stored.webSearch
                    credentials.clear()
                    AiGuideProvider.entries.forEach { provider ->
                        credentials[provider] = stored.credentialOf(provider)
                    }
                    hydrated = true
                    publish()
                }
            }
        }
    }

    fun selectProvider(next: AiGuideProvider) {
        if (!hydrated || next == currentProvider) return
        // 切换前先立即固定并落盘当前服务商的未保存编辑
        flushProvider(currentProvider)
        cancelPendingRequests()

        currentProvider = next
        showApiKey = false
        testState = TestConnectionState.Idle
        fetchState = FetchModelsState.Idle
        modelPickerCandidates = null
        modelSearchQuery = ""
        publish()

        persistScope.launch { saveProviderFn(next) }
    }

    fun updateBaseUrl(value: String) {
        if (!hydrated || currentProvider != AiGuideProvider.CUSTOM) return
        val updated = currentCredential().copy(baseUrl = value)
        credentials[currentProvider] = updated
        dirtyProviders.add(currentProvider)
        testState = TestConnectionState.Idle
        fetchState = FetchModelsState.Idle
        publish()
        scheduleDebouncedSave(currentProvider, updated)
    }

    fun updateApiKey(value: String) {
        if (!hydrated) return
        val updated = currentCredential().copy(apiKey = value)
        credentials[currentProvider] = updated
        dirtyProviders.add(currentProvider)
        testState = TestConnectionState.Idle
        fetchState = FetchModelsState.Idle
        publish()
        scheduleDebouncedSave(currentProvider, updated)
    }

    fun updateModel(value: String) {
        if (!hydrated) return
        val updated = currentCredential().copy(model = value)
        credentials[currentProvider] = updated
        dirtyProviders.add(currentProvider)
        testState = TestConnectionState.Idle
        publish()
        scheduleDebouncedSave(currentProvider, updated)
    }

    fun pasteApiKey(raw: String) {
        val trimmed = raw.trim()
        if (trimmed.isEmpty()) return
        updateApiKey(trimmed)
    }

    fun toggleShowApiKey() {
        showApiKey = !showApiKey
        publish()
    }

    fun setAutoGenerate(enabled: Boolean) {
        if (!hydrated) return
        autoGenerate = enabled
        publish()
        persistScope.launch { saveAutoGenerateFn(enabled) }
    }

    fun setWebSearch(enabled: Boolean) {
        if (!hydrated) return
        webSearch = enabled
        publish()
        persistScope.launch { saveWebSearchFn(enabled) }
    }

    fun fetchModels() {
        if (!hydrated) return
        val provider = currentProvider
        val credential = currentCredential()
        val effectiveUrl = effectiveBaseUrl(provider, credential)
        val trimmedKey = credential.apiKey.trim()

        val missing = when {
            effectiveUrl.isBlank() -> AiGuideConfigField.BASE_URL
            provider.requiresApiKey && trimmedKey.isBlank() -> AiGuideConfigField.API_KEY
            else -> null
        }
        if (missing != null) {
            fetchState = FetchModelsState.Failed(AppI18n.current.settingsDetail.aiGuide.missingField(missing))
            publish()
            return
        }

        flushProvider(provider)
        fetchJob?.cancel()
        val token = ++fetchToken
        fetchState = FetchModelsState.Fetching
        publish()

        fetchJob = scope.launch {
            val result = listModelsFn(effectiveUrl, trimmedKey)
            // 服务商或凭据已变时丢弃迟到响应
            if (token != fetchToken ||
                provider != currentProvider ||
                effectiveBaseUrl(currentProvider, currentCredential()) != effectiveUrl ||
                currentCredential().apiKey.trim() != trimmedKey
            ) {
                return@launch
            }
            result.fold(
                onSuccess = { list ->
                    fetchState = FetchModelsState.Idle
                    if (provider == AiGuideProvider.CUSTOM && list.baseUrl.isNotBlank() && list.baseUrl != effectiveUrl) {
                        val updatedCred = currentCredential().copy(baseUrl = list.baseUrl)
                        credentials[provider] = updatedCred
                        dirtyProviders.add(provider)
                        flushProvider(provider)
                    }
                    val currentModel = currentCredential().model.trim()
                    if (list.models.size == 1 && currentModel.isEmpty()) {
                        val only = list.models.first()
                        val updatedCred = currentCredential().copy(model = only)
                        credentials[provider] = updatedCred
                        dirtyProviders.add(provider)
                        testState = TestConnectionState.Idle
                        modelPickerCandidates = null
                        modelSearchQuery = ""
                        flushProvider(provider)
                    } else {
                        val candidates = if (currentModel.isNotEmpty() && currentModel !in list.models) {
                            listOf(currentModel) + list.models
                        } else {
                            list.models
                        }
                        modelPickerCandidates = candidates
                        modelSearchQuery = ""
                    }
                    publish()
                },
                onFailure = { error ->
                    fetchState = FetchModelsState.Failed(formatThrowable(error))
                    publish()
                }
            )
        }
    }

    fun updateModelSearchQuery(query: String) {
        modelSearchQuery = query
        publish()
    }

    fun selectModel(model: String) {
        if (!hydrated) return
        val updated = currentCredential().copy(model = model)
        credentials[currentProvider] = updated
        dirtyProviders.add(currentProvider)
        testState = TestConnectionState.Idle
        modelPickerCandidates = null
        modelSearchQuery = ""
        publish()
        flushProvider(currentProvider)
    }

    fun dismissModelPicker() {
        modelPickerCandidates = null
        modelSearchQuery = ""
        publish()
    }

    fun testConnection() {
        if (!hydrated) return
        val provider = currentProvider
        val config = buildConfig(provider, currentCredential())
        val missing = config.missingField
        if (missing != null) {
            testState = TestConnectionState.Failed(AppI18n.current.settingsDetail.aiGuide.missingField(missing))
            publish()
            return
        }

        flushProvider(provider)
        testJob?.cancel()
        val token = ++testToken
        testState = TestConnectionState.Testing
        publish()

        testJob = scope.launch {
            val result = testConnectionFn(config)
            if (token != testToken ||
                provider != currentProvider ||
                buildConfig(currentProvider, currentCredential()) != config
            ) {
                return@launch
            }
            testState = result.fold(
                onSuccess = { TestConnectionState.Success },
                onFailure = { TestConnectionState.Failed(formatThrowable(it)) }
            )
            publish()
        }
    }

    fun flushPendingSave() {
        if (!hydrated) return
        dirtyProviders.toList().forEach(::flushProvider)
    }

    fun onDispose() {
        cancelPendingRequests()
        flushPendingSave()
    }

    private fun scheduleDebouncedSave(targetProvider: AiGuideProvider, snapshot: AiGuideCredential) {
        debounceJob?.cancel()
        debounceJob = scope.launch {
            delay(saveDebounceMs)
            val normalized = normalizeCredential(snapshot)
            if (credentials[targetProvider]?.let(::normalizeCredential) == normalized) {
                dirtyProviders.remove(targetProvider)
            }
            persistScope.launch { saveCredentialFn(targetProvider, normalized) }
        }
    }

    private fun flushProvider(targetProvider: AiGuideProvider) {
        // 防抖任务持有旧快照，不取消会覆盖随后写入的新内容
        debounceJob?.cancel()
        debounceJob = null
        if (!dirtyProviders.remove(targetProvider)) return
        val normalized = normalizeCredential(credentials[targetProvider] ?: AiGuideCredential())
        persistScope.launch { saveCredentialFn(targetProvider, normalized) }
    }

    private fun cancelPendingRequests() {
        testToken++
        fetchToken++
        testJob?.cancel()
        testJob = null
        fetchJob?.cancel()
        fetchJob = null
    }

    private fun currentCredential(): AiGuideCredential =
        credentials[currentProvider] ?: AiGuideCredential()

    private fun effectiveBaseUrl(provider: AiGuideProvider, credential: AiGuideCredential): String =
        (if (provider == AiGuideProvider.CUSTOM) credential.baseUrl else provider.baseUrl).trim()

    private fun buildConfig(provider: AiGuideProvider, credential: AiGuideCredential): AiGuideConfig =
        AiGuideConfig(
            baseUrl = effectiveBaseUrl(provider, credential),
            apiKey = credential.apiKey.trim(),
            model = credential.model.trim(),
            autoGenerateOnTrackChange = autoGenerate,
            provider = provider,
            webSearch = webSearch
        )

    private fun normalizeCredential(credential: AiGuideCredential): AiGuideCredential =
        AiGuideCredential(
            apiKey = credential.apiKey.trim(),
            model = credential.model.trim(),
            baseUrl = credential.baseUrl.trim()
        )

    private fun formatThrowable(error: Throwable): String = when (error) {
        is AiGuideError -> formatAiGuideError(error)
        else -> AppI18n.current.player.aiGuide.errorNetwork
    }

    private fun publish() {
        val cred = currentCredential()
        _uiState.value = AiGuideSettingsUiState(
            hydrated = hydrated,
            provider = currentProvider,
            baseUrl = cred.baseUrl,
            apiKey = cred.apiKey,
            model = cred.model,
            autoGenerate = autoGenerate,
            webSearch = webSearch,
            showApiKey = showApiKey,
            testState = testState,
            fetchState = fetchState,
            modelPickerCandidates = modelPickerCandidates,
            modelSearchQuery = modelSearchQuery
        )
    }
}
