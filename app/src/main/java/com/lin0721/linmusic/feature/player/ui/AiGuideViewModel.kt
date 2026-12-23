package com.lin0721.linmusic.feature.player.ui

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.lin0721.linmusic.core.aiguide.AiGuideConfigStore
import com.lin0721.linmusic.core.aiguide.AiGuideError
import com.lin0721.linmusic.core.aiguide.AiGuideRepository
import com.lin0721.linmusic.core.aiguide.AiGuideState
import com.lin0721.linmusic.core.aiguide.AiGuideTrack
import com.lin0721.linmusic.core.i18n.ResolvedLanguage
import com.lin0721.linmusic.core.i18n.strings.PlayerAiGuideStrings
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch

enum class AiGuideSurface {
    CARD,
    FULLSCREEN
}

data class AiGuideUiState(
    val state: AiGuideState = AiGuideState.Idle,
    val trackChanged: Boolean = false,
    // 正在查本地缓存，结果未定前不显示生成入口
    val resolving: Boolean = false
)

// AI 作品导听错误码与界面文案映射，导听页与设置页复用
fun AiGuideError.toLocalizedMessage(strings: PlayerAiGuideStrings): String = when (this) {
    AiGuideError.InvalidKey -> strings.errorInvalidKey
    AiGuideError.NotFound -> strings.errorNotFound
    AiGuideError.RateLimited -> strings.errorRateLimited
    is AiGuideError.Server -> strings.errorServer(code)
    is AiGuideError.Network -> strings.errorNetwork
    AiGuideError.Parse -> strings.errorParse
    AiGuideError.NotConfigured -> strings.errorNotConfigured
    AiGuideError.WebSearchUnsupported -> strings.errorWebSearchUnsupported
    AiGuideError.Incomplete -> strings.errorIncomplete
}

class AiGuideViewModel internal constructor(
    private val configStore: AiGuideConfigStore,
    private val cachedProvider: suspend (AiGuideTrack, ResolvedLanguage) -> String?,
    private val generateProvider: (AiGuideTrack, ResolvedLanguage, Boolean) -> Flow<AiGuideState>
) : ViewModel() {

    constructor(
        repository: AiGuideRepository,
        configStore: AiGuideConfigStore
    ) : this(
        configStore = configStore,
        cachedProvider = repository::cached,
        generateProvider = repository::generate
    )

    private val _uiState = MutableStateFlow(AiGuideUiState())
    val uiState: StateFlow<AiGuideUiState> = _uiState.asStateFlow()

    private val visibleSurfaces = mutableSetOf<AiGuideSurface>()
    private var activeTrack: AiGuideTrack? = null
    private var activeLang: ResolvedLanguage? = null
    private var currentTrackKey: String? = null
    private var checkedTrackKey: String? = null
    private val isLyricsLoading = MutableStateFlow(false)
    // 区分“首次打开播放页”与“切歌”，避免首次进入播放页时误触发自动生成
    private var pendingTrackSwitch: Boolean = false
    private var lookupJob: Job? = null
    private var generateJob: Job? = null

    fun setSurfaceVisible(surface: AiGuideSurface, visible: Boolean) {
        if (updateSurface(surface, visible)) refreshVisibleTrack()
    }

    private fun updateSurface(surface: AiGuideSurface, visible: Boolean): Boolean =
        if (visible) visibleSurfaces.add(surface) else visibleSurfaces.remove(surface)

    private fun refreshVisibleTrack() {
        if (visibleSurfaces.isNotEmpty()) {
            maybeCheckActiveTrack()
            return
        }
        cancelJobs()
        checkedTrackKey = null
        if (!isLyricsLoading.value) pendingTrackSwitch = false
    }

    // 曲目与卡片可见性须一并更新，分两步会在卡片出现前误清切歌标记
    fun syncTrack(
        track: AiGuideTrack?,
        lang: ResolvedLanguage,
        isLyricsLoading: Boolean = false,
        cardVisible: Boolean = AiGuideSurface.CARD in visibleSurfaces
    ) {
        updateSurface(AiGuideSurface.CARD, cardVisible)
        // 须先取消旧任务再更新歌词状态，否则会唤醒等待中的自动生成
        if (visibleSurfaces.isEmpty() || track?.cacheKey(lang) != currentTrackKey) cancelJobs()
        this.isLyricsLoading.value = isLyricsLoading
        if (track == null) {
            activeTrack = null
            activeLang = lang
            currentTrackKey = null
            checkedTrackKey = null
            pendingTrackSwitch = false
            _uiState.value = AiGuideUiState(state = AiGuideState.Idle, trackChanged = false)
            return
        }

        val newKey = track.cacheKey(lang)
        val previousKey = currentTrackKey
        val previousLang = activeLang
        if (newKey != previousKey) {
            // 切歌立即清掉上一首的内容，防止闪现旧文章
            _uiState.value = AiGuideUiState(state = AiGuideState.Idle, trackChanged = false)
            activeTrack = track
            activeLang = lang
            currentTrackKey = newKey
            checkedTrackKey = null
            pendingTrackSwitch = previousKey != null && previousLang == lang
        } else {
            activeTrack = track
            activeLang = lang
        }

        refreshVisibleTrack()
    }

    fun generate(force: Boolean = false) {
        val track = activeTrack ?: return
        val lang = activeLang ?: return
        val key = currentTrackKey ?: return
        cancelJobs()
        checkedTrackKey = key
        pendingTrackSwitch = false
        startGenerate(track, lang, force = force)
    }

    private fun maybeCheckActiveTrack() {
        val track = activeTrack ?: return
        val lang = activeLang ?: return
        val key = currentTrackKey ?: return
        if (visibleSurfaces.isEmpty()) return
        if (checkedTrackKey == key) return

        checkedTrackKey = key
        cancelJobs()
        if (_uiState.value.state !is AiGuideState.Done) _uiState.value = AiGuideUiState(resolving = true)
        lookupJob = viewModelScope.launch {
            val cached = cachedProvider(track, lang)
            if (currentTrackKey != key || visibleSurfaces.isEmpty()) return@launch
            if (cached != null) {
                _uiState.value = AiGuideUiState(
                    state = AiGuideState.Done(text = cached, fromCache = true),
                    trackChanged = false
                )
                return@launch
            }
            val config = configStore.config.first()
            if (currentTrackKey != key || visibleSurfaces.isEmpty()) return@launch
            if (!config.isConfigured) {
                _uiState.value = AiGuideUiState(
                    state = AiGuideState.NotConfigured,
                    trackChanged = false
                )
                return@launch
            }
            val isAutoEligibleSwitch = pendingTrackSwitch
            if (isAutoEligibleSwitch && config.autoGenerateOnTrackChange) {
                _uiState.value = AiGuideUiState(state = AiGuideState.Streaming(""))
                // 有歌词的歌卡片会隐藏，歌词结果出来前不发收费请求
                isLyricsLoading.first { !it }
                pendingTrackSwitch = false
                startGenerate(track, lang, force = false)
            } else {
                pendingTrackSwitch = false
                _uiState.value = AiGuideUiState(
                    state = AiGuideState.Idle,
                    trackChanged = isAutoEligibleSwitch
                )
            }
        }
    }

    private fun startGenerate(track: AiGuideTrack, lang: ResolvedLanguage, force: Boolean) {
        val expectedKey = currentTrackKey
        _uiState.value = AiGuideUiState(
            state = AiGuideState.Streaming(""),
            trackChanged = false
        )
        generateJob = viewModelScope.launch {
            generateProvider(track, lang, force).collect { next ->
                if (currentTrackKey != expectedKey) return@collect
                _uiState.value = AiGuideUiState(state = next, trackChanged = false)
            }
        }
    }

    private fun cancelJobs() {
        lookupJob?.cancel()
        lookupJob = null
        generateJob?.cancel()
        generateJob = null
    }

    override fun onCleared() {
        cancelJobs()
        super.onCleared()
    }
}
