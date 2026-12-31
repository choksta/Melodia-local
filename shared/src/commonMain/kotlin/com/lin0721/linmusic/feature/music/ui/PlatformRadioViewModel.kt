package com.lin0721.linmusic.feature.music.ui

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.lin0721.linmusic.core.auth.UserPreferences
import com.lin0721.linmusic.core.i18n.AppI18n
import com.lin0721.linmusic.core.kugou.runCatchingCancellable
import com.lin0721.linmusic.core.network.ResourceProvider
import com.lin0721.linmusic.core.network.toUserMessage
import com.lin0721.linmusic.core.platform.AccountId
import com.lin0721.linmusic.core.platform.PlatformEnablement
import com.lin0721.linmusic.core.platform.PlatformMessages
import com.lin0721.linmusic.core.platform.repository.PlatformDiscoverRepository
import com.lin0721.linmusic.core.platform.repository.UnifiedRadioGroup
import com.lin0721.linmusic.core.platform.repository.UnifiedRadioStation
import com.lin0721.linmusic.core.player.PlatformRadioController
import com.lin0721.linmusic.core.player.PlaySource
import com.lin0721.linmusic.core.player.PlaybackController
import com.lin0721.linmusic.core.player.QueueItem
import com.lin0721.linmusic.core.preferences.SettingsPreferences
import com.lin0721.linmusic.core.source.MusicPlatform
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

sealed interface PlatformRadioUiState {
    data object Loading : PlatformRadioUiState
    data object Empty : PlatformRadioUiState
    data object Disabled : PlatformRadioUiState
    data class Error(val message: String) : PlatformRadioUiState
    data class Success(
        val groups: List<UnifiedRadioGroup>,
        val selectedGroupIndex: Int = 0
    ) : PlatformRadioUiState
}

data class PlatformRadioStatus(
    val activeStationId: String? = null,
    val isPlaying: Boolean = false,
    val loadingStationId: String? = null
)

// 酷狗与 QQ 电台列表 ViewModel
class PlatformRadioViewModel(
    private val discoverRepository: PlatformDiscoverRepository,
    private val playbackController: PlaybackController,
    private val userPreferences: UserPreferences,
    private val resourceProvider: ResourceProvider,
    val platform: MusicPlatform = MusicPlatform.KUGOU,
    private val settingsPreferences: SettingsPreferences? = null,
    private val enablement: PlatformEnablement? = null,
    private val platformEnabledFlow: Flow<Boolean>? =
        enablement?.observe(platform) ?: settingsPreferences?.let { PlatformEnablement(it).observe(platform) }
) : ViewModel() {

    private val _uiState = MutableStateFlow<PlatformRadioUiState>(PlatformRadioUiState.Loading)
    val uiState: StateFlow<PlatformRadioUiState> = _uiState.asStateFlow()

    private val _toastEvent = MutableSharedFlow<String>()
    val toastEvent: SharedFlow<String> = _toastEvent.asSharedFlow()

    private val loadingStationId = MutableStateFlow<String?>(null)

    val status: StateFlow<PlatformRadioStatus> = combine(
        playbackController.playContext,
        playbackController.playWhenReady,
        loadingStationId
    ) { context, playing, loadingId ->
        val parsed = PlatformRadioController.parse(context)
        val activeId = parsed?.takeIf { it.platform == platform }?.id
        PlatformRadioStatus(
            activeStationId = activeId,
            isPlaying = activeId != null && playing,
            loadingStationId = loadingId
        )
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), PlatformRadioStatus())

    private var hasActivated = false
    private var accountInitialized = false
    private var lastAccountId: AccountId? = null
    private var loadSeq = 0L
    private var loadJob: Job? = null
    private var playJob: Job? = null

    init {
        viewModelScope.launch {
            userPreferences.activeAccountOf(platform).collect { account ->
                val currentId = account?.accountId
                if (!accountInitialized) {
                    accountInitialized = true
                    lastAccountId = currentId
                } else if (currentId != lastAccountId) {
                    lastAccountId = currentId
                    if (hasActivated) load()
                }
            }
        }
        platformEnabledFlow?.let { flow ->
            viewModelScope.launch {
                flow.collect { enabled ->
                    if (!enabled) {
                        loadJob?.cancel()
                        playJob?.cancel()
                        loadingStationId.value = null
                        _uiState.value = PlatformRadioUiState.Disabled
                    } else if (_uiState.value is PlatformRadioUiState.Disabled && hasActivated) {
                        load()
                    }
                }
            }
        }
    }

    fun loadIfNeeded() {
        hasActivated = true
        if (_uiState.value is PlatformRadioUiState.Success || loadJob?.isActive == true) return
        load()
    }

    fun refresh() = load()

    fun load() {
        hasActivated = true
        loadJob?.cancel()
        val seq = ++loadSeq
        _uiState.value = PlatformRadioUiState.Loading

        loadJob = viewModelScope.launch {
            if (!isPlatformEnabled()) {
                _uiState.value = PlatformRadioUiState.Disabled
                return@launch
            }
            val result = runCatchingCancellable {
                discoverRepository.getRadioGroups(platform).first().getOrThrow()
            }
            if (seq != loadSeq) return@launch
            result.fold(
                onSuccess = { groups ->
                    val nonEmpty = groups.filter { it.stations.isNotEmpty() }
                        .map { group -> group.copy(stations = group.stations.distinctBy { it.id }) }
                    _uiState.value = if (nonEmpty.isEmpty()) {
                        PlatformRadioUiState.Empty
                    } else {
                        PlatformRadioUiState.Success(groups = nonEmpty, selectedGroupIndex = 0)
                    }
                },
                onFailure = { error ->
                    _uiState.value = PlatformRadioUiState.Error(error.toUserMessage(resourceProvider))
                }
            )
        }
    }

    fun selectGroup(index: Int) {
        val current = _uiState.value as? PlatformRadioUiState.Success ?: return
        if (index !in current.groups.indices) return
        _uiState.value = current.copy(selectedGroupIndex = index)
    }

    fun togglePlay(station: UnifiedRadioStation) {
        playJob?.cancel()
        loadingStationId.value = null
        if (PlatformRadioController.isPlaying(playbackController.playContext.value, station)) {
            playbackController.togglePlayPause()
            return
        }
        playJob = viewModelScope.launch {
            if (!isPlatformEnabled()) {
                _toastEvent.emit(PlatformMessages.searchDisabledError(platform))
                return@launch
            }
            loadingStationId.value = station.id
            val result = runCatchingCancellable {
                discoverRepository.getRadioTracks(station, offset = -1).first().getOrThrow()
            }
            loadingStationId.value = null
            result.fold(
                onSuccess = { page ->
                    val items = page.tracks.map(QueueItem::fromUnified)
                        .filter { it.effectiveTrackId.rawId.isNotBlank() }
                        .distinctBy { it.effectiveTrackId.canonical }
                    if (items.isEmpty()) {
                        _toastEvent.emit(AppI18n.current.home.radioEmptyTracks)
                        return@fold
                    }
                    val source = PlaySource(
                        kind = PlaySource.Kind.STATION,
                        id = 0L,
                        name = station.name,
                        coverUrl = station.coverUrl,
                        platform = station.platform,
                        rawId = station.id
                    )
                    playbackController.playQueue(items, 0, playContext = PlatformRadioController.contextOf(station), source = source)
                },
                onFailure = { error ->
                    _toastEvent.emit(error.toUserMessage(resourceProvider))
                }
            )
        }
    }

    private suspend fun isPlatformEnabled(): Boolean =
        platformEnabledFlow?.first() ?: true
}
