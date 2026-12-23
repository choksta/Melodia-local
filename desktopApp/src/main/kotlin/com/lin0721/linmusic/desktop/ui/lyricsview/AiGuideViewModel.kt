package com.lin0721.linmusic.desktop.ui.lyricsview

import com.lin0721.linmusic.core.aiguide.AiGuideConfig
import com.lin0721.linmusic.core.aiguide.AiGuideConfigStore
import com.lin0721.linmusic.core.aiguide.AiGuideRepository
import com.lin0721.linmusic.core.aiguide.AiGuideState
import com.lin0721.linmusic.core.aiguide.AiGuideTrack
import com.lin0721.linmusic.core.i18n.AppI18n
import com.lin0721.linmusic.core.i18n.ResolvedLanguage
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

// 导听内容可能同时被小卡片与全屏歌词页挂载，全部不可见时才中止生成
enum class AiGuideSlot {
    CARD,
    LYRICS_VIEW
}

data class AiGuideUiState(
    val track: AiGuideTrack? = null,
    val state: AiGuideState = AiGuideState.Idle,
    val trackChanged: Boolean = false,
    // 正在查本地缓存，结果未定前不显示生成入口
    val resolving: Boolean = false
)

// 应用级 AI 导听状态持有者：双展示位置共享状态、切歌立即清旧内容、语言变化仅重查缓存
class AiGuideViewModel internal constructor(
    private val readCache: suspend (AiGuideTrack, ResolvedLanguage) -> String?,
    private val generateStream: (AiGuideTrack, ResolvedLanguage, Boolean) -> Flow<AiGuideState>,
    private val configFlow: Flow<AiGuideConfig>,
    private val languageFlow: Flow<ResolvedLanguage>,
    private val scope: CoroutineScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
) {
    constructor(
        repository: AiGuideRepository,
        configStore: AiGuideConfigStore,
        languageFlow: Flow<ResolvedLanguage> = AppI18n.languageFlow
    ) : this(
        readCache = repository::cached,
        generateStream = repository::generate,
        configFlow = configStore.config,
        languageFlow = languageFlow
    )

    private val _uiState = MutableStateFlow(AiGuideUiState())
    val uiState: StateFlow<AiGuideUiState> = _uiState.asStateFlow()

    private val visibleSlots = mutableSetOf<AiGuideSlot>()
    private var currentTrack: AiGuideTrack? = null
    private var currentTrackKey: String? = null
    // 仅在曲目从非空切到另一首时置位；启动或首次打开面板不视为切歌
    private var pendingTrackSwitch = false
    private val lyricsSettledState = MutableStateFlow(true)
    private var activeJob: Job? = null
    private var languageJob: Job? = null

    init {
        languageJob = scope.launch {
            languageFlow.distinctUntilChanged().drop(1).collect { lang ->
                val track = currentTrack ?: return@collect
                if (visibleSlots.isEmpty()) return@collect
                activeJob?.cancel()
                activeJob = null
                syncTrackForLanguage(track, lang)
            }
        }
    }

    val isVisible: Boolean get() = visibleSlots.isNotEmpty()

    fun setSlotVisible(
        slot: AiGuideSlot,
        visible: Boolean,
        track: AiGuideTrack?,
        lyricsSettled: Boolean = true
    ) {
        val wasVisible = visibleSlots.isNotEmpty()
        if (visible) visibleSlots.add(slot) else visibleSlots.remove(slot)
        val nowVisible = visibleSlots.isNotEmpty()

        val key = track?.let(::trackKeyOf)
        if (key != currentTrackKey) {
            applyTrackChange(track, key, lyricsSettled)
            return
        }
        if (visible) lyricsSettledState.value = lyricsSettled

        if (!nowVisible) {
            if (wasVisible) {
                activeJob?.cancel()
                activeJob = null
            }
            // 新曲目歌词加载完且未进入导听模式，清除切歌标记避免日后手动点开误触发自动生成
            if (lyricsSettled) {
                pendingTrackSwitch = false
            }
            return
        }

        if (!wasVisible) {
            if (track != null) {
                syncTrack(track)
            } else {
                _uiState.value = AiGuideUiState()
            }
        }
    }

    fun onTrackChanged(track: AiGuideTrack?, lyricsSettled: Boolean = true) {
        val key = track?.let(::trackKeyOf)
        if (key != currentTrackKey) {
            applyTrackChange(track, key, lyricsSettled)
            return
        }
        lyricsSettledState.value = lyricsSettled
        if (lyricsSettled && visibleSlots.isEmpty()) pendingTrackSwitch = false
    }

    fun generate(force: Boolean = false) {
        val track = currentTrack ?: return
        val expectedKey = trackKeyOf(track)
        activeJob?.cancel()
        pendingTrackSwitch = false
        _uiState.value = AiGuideUiState(track = track, state = AiGuideState.Streaming(""))
        activeJob = scope.launch {
            val lang = languageFlow.first()
            generateStream(track, lang, force).collect { next ->
                if (currentTrackKey != expectedKey) return@collect
                _uiState.update { it.copy(state = next, trackChanged = false) }
            }
        }
    }

    fun clear() {
        activeJob?.cancel()
        activeJob = null
        languageJob?.cancel()
        languageJob = null
        scope.cancel()
    }

    private fun applyTrackChange(track: AiGuideTrack?, key: String?, lyricsSettled: Boolean) {
        val isRealSwitch = currentTrackKey != null && key != null
        currentTrack = track
        currentTrackKey = key
        // 切歌时立即取消上一首请求并清空旧内容，防止闪现上一首文章
        activeJob?.cancel()
        activeJob = null
        // 须在取消之后更新，否则会唤醒上一首等待中的自动生成
        lyricsSettledState.value = lyricsSettled
        _uiState.value = AiGuideUiState(track = track, state = AiGuideState.Idle, trackChanged = false)

        if (track == null) {
            pendingTrackSwitch = false
            return
        }
        pendingTrackSwitch = isRealSwitch
        if (visibleSlots.isNotEmpty()) {
            syncTrack(track)
        } else if (lyricsSettled) {
            pendingTrackSwitch = false
        }
    }

    private fun syncTrack(track: AiGuideTrack) {
        val expectedKey = trackKeyOf(track)
        _uiState.value = AiGuideUiState(track = track, resolving = true)
        activeJob = scope.launch {
            val lang = languageFlow.first()
            val hit = readCache(track, lang)
            if (currentTrackKey != expectedKey) return@launch
            if (!hit.isNullOrBlank()) {
                _uiState.value = AiGuideUiState(
                    track = track,
                    state = AiGuideState.Done(text = hit, fromCache = true),
                    trackChanged = false
                )
                return@launch
            }
            val config = configFlow.first()
            if (currentTrackKey != expectedKey) return@launch
            if (!config.isConfigured) {
                _uiState.value = AiGuideUiState(
                    track = track,
                    state = AiGuideState.NotConfigured,
                    trackChanged = false
                )
                return@launch
            }
            val isTrackSwitch = pendingTrackSwitch
            if (isTrackSwitch && config.autoGenerateOnTrackChange) {
                _uiState.value = AiGuideUiState(track = track, state = AiGuideState.Streaming(""))
                // 有歌词的歌卡片会隐藏，歌词结果出来前不发收费请求
                lyricsSettledState.first { it }
                pendingTrackSwitch = false
                generateStream(track, lang, false).collect { next ->
                    if (currentTrackKey != expectedKey) return@collect
                    _uiState.update { it.copy(state = next, trackChanged = false) }
                }
            } else {
                pendingTrackSwitch = false
                _uiState.value = AiGuideUiState(
                    track = track,
                    state = AiGuideState.Idle,
                    trackChanged = isTrackSwitch
                )
            }
        }
    }

    private fun syncTrackForLanguage(track: AiGuideTrack, lang: ResolvedLanguage) {
        val expectedKey = trackKeyOf(track)
        _uiState.value = AiGuideUiState(track = track, resolving = true)
        activeJob = scope.launch {
            val hit = readCache(track, lang)
            if (currentTrackKey != expectedKey) return@launch
            if (!hit.isNullOrBlank()) {
                _uiState.value = AiGuideUiState(
                    track = track,
                    state = AiGuideState.Done(text = hit, fromCache = true),
                    trackChanged = false
                )
                return@launch
            }
            val config = configFlow.first()
            if (currentTrackKey != expectedKey) return@launch
            _uiState.value = AiGuideUiState(
                track = track,
                state = if (config.isConfigured) AiGuideState.Idle else AiGuideState.NotConfigured,
                trackChanged = false
            )
        }
    }

    private fun trackKeyOf(track: AiGuideTrack): String = track.cacheKey(ResolvedLanguage.ZH_CN)
}
