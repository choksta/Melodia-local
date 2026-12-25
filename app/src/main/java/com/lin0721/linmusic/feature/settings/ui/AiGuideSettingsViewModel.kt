package com.lin0721.linmusic.feature.settings.ui

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.lin0721.linmusic.core.aiguide.AiGuideClient
import com.lin0721.linmusic.core.aiguide.AiGuideConfig
import com.lin0721.linmusic.core.aiguide.AiGuideConfigField
import com.lin0721.linmusic.core.aiguide.AiGuideConfigStore
import com.lin0721.linmusic.core.aiguide.AiGuideCredential
import com.lin0721.linmusic.core.aiguide.AiGuideError
import com.lin0721.linmusic.core.aiguide.AiGuideModelList
import com.lin0721.linmusic.core.aiguide.AiGuideProvider
import com.lin0721.linmusic.core.aiguide.AiGuideSettings
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

sealed interface AiGuideTestState {
    data object Idle : AiGuideTestState
    data object Testing : AiGuideTestState
    data object Success : AiGuideTestState
    data class Failed(val error: AiGuideError) : AiGuideTestState
    data class MissingField(val field: AiGuideConfigField) : AiGuideTestState
}

sealed interface AiGuideFetchModelsState {
    data object Idle : AiGuideFetchModelsState
    data object Fetching : AiGuideFetchModelsState
    data class Success(val models: List<String>) : AiGuideFetchModelsState
    data class Failed(val error: AiGuideError) : AiGuideFetchModelsState
    data class MissingField(val field: AiGuideConfigField) : AiGuideFetchModelsState
}

data class AiGuideSettingsUiState(
    val provider: AiGuideProvider = AiGuideProvider.DEEPSEEK,
    val credentials: Map<AiGuideProvider, AiGuideCredential> = emptyMap(),
    val autoGenerateOnTrackChange: Boolean = false,
    val webSearch: Boolean = false,
    val testState: AiGuideTestState = AiGuideTestState.Idle,
    val fetchModelsState: AiGuideFetchModelsState = AiGuideFetchModelsState.Idle,
    val showModelPicker: Boolean = false,
    val loaded: Boolean = false
) {
    val currentCredential: AiGuideCredential
        get() = credentials[provider] ?: AiGuideCredential()

    val baseUrl: String
        get() = if (provider == AiGuideProvider.CUSTOM) currentCredential.baseUrl else provider.baseUrl

    val apiKey: String
        get() = currentCredential.apiKey

    val model: String
        get() = currentCredential.model

    fun toConfig(): AiGuideConfig = AiGuideSettings(
        provider = provider,
        credentials = credentials,
        autoGenerateOnTrackChange = autoGenerateOnTrackChange,
        webSearch = webSearch
    ).toConfig()
}

class AiGuideSettingsViewModel internal constructor(
    private val configStore: AiGuideConfigStore,
    private val client: AiGuideClient,
    private val persistScope: CoroutineScope,
    private val listModelsCall: suspend (baseUrl: String, apiKey: String) -> Result<AiGuideModelList>,
    private val testConnectionCall: suspend (AiGuideConfig) -> Result<Unit>
) : ViewModel() {

    @OptIn(ExperimentalCoroutinesApi::class)
    constructor(
        configStore: AiGuideConfigStore,
        client: AiGuideClient
    ) : this(
        configStore = configStore,
        client = client,
        // 单并发保证写入按发起顺序执行，避免旧内容后写入
        persistScope = CoroutineScope(SupervisorJob() + Dispatchers.IO.limitedParallelism(1)),
        listModelsCall = client::listModels,
        testConnectionCall = client::testConnection
    )

    private val _uiState = MutableStateFlow(AiGuideSettingsUiState())
    val uiState: StateFlow<AiGuideSettingsUiState> = _uiState.asStateFlow()

    private val saveJobs = HashMap<AiGuideProvider, Job>()
    private val dirtyCredentials = HashMap<AiGuideProvider, AiGuideCredential>()
    private val persistMutex = Mutex()

    private var loaded: Boolean = false
    private var providerTouched: Boolean = false
    private var autoGenerateTouched: Boolean = false
    private var webSearchTouched: Boolean = false
    private var pendingProvider: AiGuideProvider? = null
    private var pendingAutoGenerate: Boolean? = null
    private var pendingWebSearch: Boolean? = null

    private var testJob: Job? = null
    private var fetchModelsJob: Job? = null
    private var testRequestSeq: Long = 0L
    private var fetchRequestSeq: Long = 0L

    init {
        viewModelScope.launch {
            val initial = configStore.settings.first()
            loaded = true
            _uiState.update { current ->
                // 以已落盘配置为底，再用加载完成前用户已编辑的内容覆盖，避免覆盖用户输入
                val mergedCredentials = LinkedHashMap<AiGuideProvider, AiGuideCredential>(initial.credentials)
                for ((provider, cred) in dirtyCredentials) {
                    mergedCredentials[provider] = cred
                }
                AiGuideSettingsUiState(
                    provider = if (providerTouched) current.provider else initial.provider,
                    credentials = mergedCredentials,
                    autoGenerateOnTrackChange = if (autoGenerateTouched) {
                        current.autoGenerateOnTrackChange
                    } else {
                        initial.autoGenerateOnTrackChange
                    },
                    webSearch = if (webSearchTouched) current.webSearch else initial.webSearch,
                    testState = current.testState,
                    fetchModelsState = current.fetchModelsState,
                    showModelPicker = current.showModelPicker,
                    loaded = true
                )
            }
            if (dirtyCredentials.isNotEmpty() || pendingProvider != null || pendingAutoGenerate != null ||
                pendingWebSearch != null
            ) {
                flushSave()
            }
        }
    }

    fun selectProvider(provider: AiGuideProvider) {
        val previous = _uiState.value.provider
        if (previous == provider) return

        // 先固定并落盘旧服务商未保存的编辑，再切换并中止旧请求
        flushCredential(previous)
        cancelRequests()

        providerTouched = true
        _uiState.update {
            it.copy(
                provider = provider,
                testState = AiGuideTestState.Idle,
                fetchModelsState = AiGuideFetchModelsState.Idle,
                showModelPicker = false
            )
        }
        if (loaded) {
            persistAsync { configStore.selectProvider(provider) }
        } else {
            pendingProvider = provider
        }
    }

    fun updateBaseUrl(value: String) {
        val provider = _uiState.value.provider
        if (provider != AiGuideProvider.CUSTOM) return
        updateCredential(provider, clearFetchState = true) { it.copy(baseUrl = value) }
    }

    fun updateApiKey(value: String) {
        val provider = _uiState.value.provider
        updateCredential(provider, clearFetchState = true) { it.copy(apiKey = value) }
    }

    fun updateModel(value: String) {
        val provider = _uiState.value.provider
        updateCredential(provider, clearFetchState = false) { it.copy(model = value) }
    }

    fun selectModel(model: String) {
        val provider = _uiState.value.provider
        val updated = (_uiState.value.credentials[provider] ?: AiGuideCredential()).copy(model = model)
        _uiState.update { current ->
            val nextCreds = current.credentials.toMutableMap().apply { put(provider, updated) }
            current.copy(
                credentials = nextCreds,
                testState = AiGuideTestState.Idle,
                showModelPicker = false
            )
        }
        dirtyCredentials[provider] = updated
        flushCredential(provider)
    }

    fun dismissModelPicker() {
        _uiState.update { it.copy(showModelPicker = false) }
    }

    fun updateAutoGenerateOnTrackChange(enabled: Boolean) {
        autoGenerateTouched = true
        _uiState.update { it.copy(autoGenerateOnTrackChange = enabled) }
        if (loaded) {
            persistAsync { configStore.setAutoGenerate(enabled) }
        } else {
            pendingAutoGenerate = enabled
        }
    }

    fun updateWebSearch(enabled: Boolean) {
        webSearchTouched = true
        _uiState.update { it.copy(webSearch = enabled) }
        if (loaded) {
            persistAsync { configStore.setWebSearch(enabled) }
        } else {
            pendingWebSearch = enabled
        }
    }

    fun fetchModels() {
        if (_uiState.value.fetchModelsState is AiGuideFetchModelsState.Fetching) return
        val snapshot = _uiState.value
        val provider = snapshot.provider
        val baseUrl = snapshot.baseUrl.trim()
        val apiKey = snapshot.apiKey.trim()

        if (baseUrl.isBlank()) {
            _uiState.update {
                it.copy(fetchModelsState = AiGuideFetchModelsState.MissingField(AiGuideConfigField.BASE_URL))
            }
            return
        }
        if (provider.requiresApiKey && apiKey.isBlank()) {
            _uiState.update {
                it.copy(fetchModelsState = AiGuideFetchModelsState.MissingField(AiGuideConfigField.API_KEY))
            }
            return
        }

        flushCredential(provider)
        val requestId = ++fetchRequestSeq
        fetchModelsJob?.cancel()
        _uiState.update {
            it.copy(
                fetchModelsState = AiGuideFetchModelsState.Fetching,
                showModelPicker = false
            )
        }

        fetchModelsJob = viewModelScope.launch {
            val result = listModelsCall(baseUrl, apiKey)
            val current = _uiState.value
            if (requestId != fetchRequestSeq ||
                current.provider != provider ||
                current.baseUrl.trim() != baseUrl ||
                current.apiKey.trim() != apiKey
            ) {
                return@launch
            }
            result.fold(
                onSuccess = { list ->
                    val currentModel = current.model.trim()
                    val shouldUpdateBaseUrl = provider == AiGuideProvider.CUSTOM &&
                        list.baseUrl.isNotBlank() &&
                        list.baseUrl != baseUrl
                    val shouldAutoSelect = list.models.size == 1 && currentModel.isEmpty()

                    if (shouldUpdateBaseUrl || shouldAutoSelect) {
                        val updated = (current.credentials[provider] ?: AiGuideCredential()).copy(
                            baseUrl = if (shouldUpdateBaseUrl) list.baseUrl else current.currentCredential.baseUrl,
                            model = if (shouldAutoSelect) list.models.first() else current.currentCredential.model
                        )
                        _uiState.update { state ->
                            val nextCreds = state.credentials.toMutableMap().apply { put(provider, updated) }
                            state.copy(
                                credentials = nextCreds,
                                fetchModelsState = AiGuideFetchModelsState.Success(list.models),
                                showModelPicker = !shouldAutoSelect
                            )
                        }
                        dirtyCredentials[provider] = updated
                        flushCredential(provider)
                    } else {
                        _uiState.update { state ->
                            state.copy(
                                fetchModelsState = AiGuideFetchModelsState.Success(list.models),
                                showModelPicker = true
                            )
                        }
                    }
                },
                onFailure = { error ->
                    val aiError = error as? AiGuideError ?: AiGuideError.Network(error)
                    _uiState.update {
                        it.copy(fetchModelsState = AiGuideFetchModelsState.Failed(aiError))
                    }
                }
            )
        }
    }

    fun testConnection() {
        if (_uiState.value.testState is AiGuideTestState.Testing) return
        val snapshot = _uiState.value
        val provider = snapshot.provider
        val config = snapshot.toConfig()
        val missing = config.missingField
        if (missing != null) {
            _uiState.update { it.copy(testState = AiGuideTestState.MissingField(missing)) }
            return
        }

        flushCredential(provider)
        val requestId = ++testRequestSeq
        testJob?.cancel()
        _uiState.update { it.copy(testState = AiGuideTestState.Testing) }

        val trimmedBaseUrl = config.baseUrl.trim()
        val trimmedApiKey = config.apiKey.trim()
        val trimmedModel = config.model.trim()
        testJob = viewModelScope.launch {
            val result = testConnectionCall(config)
            val current = _uiState.value
            if (requestId != testRequestSeq ||
                current.provider != provider ||
                current.baseUrl.trim() != trimmedBaseUrl ||
                current.apiKey.trim() != trimmedApiKey ||
                current.model.trim() != trimmedModel
            ) {
                return@launch
            }
            _uiState.update { state ->
                val next = result.fold(
                    onSuccess = { AiGuideTestState.Success },
                    onFailure = { error ->
                        AiGuideTestState.Failed(error as? AiGuideError ?: AiGuideError.Network(error))
                    }
                )
                state.copy(testState = next)
            }
        }
    }

    // 首次加载完成前不落盘；通过独立的 persistScope 写入，避免 onCleared 时 viewModelScope 已取消导致丢失
    fun flushSave() {
        if (!loaded) return
        val providerToSave = pendingProvider
        val autoGenerateToSave = pendingAutoGenerate
        val webSearchToSave = pendingWebSearch
        pendingProvider = null
        pendingAutoGenerate = null
        pendingWebSearch = null

        val snapshots = dirtyCredentials.entries.map { it.key to it.value }
        saveJobs.values.forEach { it.cancel() }
        saveJobs.clear()
        dirtyCredentials.clear()

        if (snapshots.isEmpty() && providerToSave == null && autoGenerateToSave == null && webSearchToSave == null) return
        persistAsync {
            for ((provider, credential) in snapshots) {
                configStore.saveCredential(provider, credential)
            }
            if (providerToSave != null) {
                configStore.selectProvider(providerToSave)
            }
            if (autoGenerateToSave != null) {
                configStore.setAutoGenerate(autoGenerateToSave)
            }
            if (webSearchToSave != null) {
                configStore.setWebSearch(webSearchToSave)
            }
        }
    }

    private fun updateCredential(
        provider: AiGuideProvider,
        clearFetchState: Boolean,
        transform: (AiGuideCredential) -> AiGuideCredential
    ) {
        val currentCred = _uiState.value.credentials[provider] ?: AiGuideCredential()
        val updated = transform(currentCred)
        dirtyCredentials[provider] = updated
        _uiState.update { current ->
            val nextCreds = current.credentials.toMutableMap().apply { put(provider, updated) }
            val nextFetchState = if (clearFetchState) {
                AiGuideFetchModelsState.Idle
            } else if (current.fetchModelsState is AiGuideFetchModelsState.Failed ||
                current.fetchModelsState is AiGuideFetchModelsState.MissingField
            ) {
                AiGuideFetchModelsState.Idle
            } else {
                current.fetchModelsState
            }
            current.copy(
                credentials = nextCreds,
                testState = AiGuideTestState.Idle,
                fetchModelsState = nextFetchState,
                showModelPicker = if (clearFetchState) false else current.showModelPicker
            )
        }
        if (loaded) {
            scheduleCredentialSave(provider, updated)
        }
    }

    // 调度时固定目标服务商和凭据快照，防止切换服务商后把旧输入写入新服务商
    private fun scheduleCredentialSave(provider: AiGuideProvider, snapshot: AiGuideCredential) {
        saveJobs.remove(provider)?.cancel()
        saveJobs[provider] = viewModelScope.launch {
            delay(SAVE_DEBOUNCE_MS)
            saveJobs.remove(provider)
            val toWrite = if (dirtyCredentials[provider] == snapshot) {
                dirtyCredentials.remove(provider)
            } else {
                null
            } ?: return@launch
            persistAsync { configStore.saveCredential(provider, toWrite) }
        }
    }

    private fun flushCredential(provider: AiGuideProvider) {
        saveJobs.remove(provider)?.cancel()
        if (!loaded) return
        val snapshot = dirtyCredentials.remove(provider) ?: return
        persistAsync { configStore.saveCredential(provider, snapshot) }
    }

    private fun cancelRequests() {
        testRequestSeq++
        fetchRequestSeq++
        testJob?.cancel()
        testJob = null
        fetchModelsJob?.cancel()
        fetchModelsJob = null
    }

    private fun persistAsync(block: suspend () -> Unit) {
        persistScope.launch {
            persistMutex.withLock {
                block()
            }
        }
    }

    override fun onCleared() {
        cancelRequests()
        flushSave()
        super.onCleared()
    }

    private companion object {
        const val SAVE_DEBOUNCE_MS = 500L
    }
}
