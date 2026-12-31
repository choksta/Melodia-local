package com.lin0721.linmusic.feature.home.ui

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
import com.lin0721.linmusic.core.player.PersonalFmMode
import com.lin0721.linmusic.core.player.PlaybackController
import com.lin0721.linmusic.core.player.QueueItem
import com.lin0721.linmusic.core.preferences.SettingsPreferences
import com.lin0721.linmusic.core.source.MusicPlatform
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch

data class PlatformPersonalFmUiState(
    val isLoggedIn: Boolean = false,
    val isActive: Boolean = false,
    val isPlaying: Boolean = false,
    val isStarting: Boolean = false,
    val modes: List<PersonalFmMode> = emptyList(),
    val selectedMode: PersonalFmMode = PersonalFmMode.DEFAULT,
    val songs: List<QueueItem> = emptyList(),
    // 刚切模式，songs 还是上一个模式的预览
    val isSwitchingMode: Boolean = false
)

// 外部平台首页私人 FM 卡片 ViewModel，酷狗与 QQ 共用
class PlatformPersonalFmViewModel(
    private val discoverRepository: PlatformDiscoverRepository,
    private val playbackController: PlaybackController,
    private val userPreferences: UserPreferences,
    private val settingsPreferences: SettingsPreferences,
    private val resourceProvider: ResourceProvider,
    val platform: MusicPlatform = MusicPlatform.KUGOU,
    private val enablement: PlatformEnablement = PlatformEnablement(settingsPreferences),
    private val platformEnabledFlow: Flow<Boolean> = enablement.observe(platform)
) : ViewModel() {

    private data class PrefetchKey(val accountId: AccountId, val mode: PersonalFmMode)

    private val _uiState = MutableStateFlow(
        PlatformPersonalFmUiState(
            modes = PersonalFmMode.modesOf(platform),
            selectedMode = PersonalFmMode.defaultOf(platform)
        )
    )
    val uiState: StateFlow<PlatformPersonalFmUiState> = _uiState.asStateFlow()

    private val _toastEvent = MutableSharedFlow<String>()
    val toastEvent: SharedFlow<String> = _toastEvent.asSharedFlow()

    private val modes: List<PersonalFmMode> = PersonalFmMode.modesOf(platform)
    private var hasActivated = false
    private var currentAccountId: AccountId? = null
    private var selectedMode: PersonalFmMode = PersonalFmMode.defaultOf(platform)
    private var isActive = false
    private var isPlaying = false
    private var isStarting = false
    private var activeSongs: List<QueueItem> = emptyList()
    private var previewSongs: List<QueueItem> = emptyList()
    private var prefetchedKey: PrefetchKey? = null
    private var previewJob: Job? = null
    private var startJob: Job? = null

    init {
        viewModelScope.launch {
            combine(
                userPreferences.activeAccountOf(platform),
                settingsPreferences.personalFmModeOf(platform)
            ) { account, mode ->
                account?.accountId to normalizeMode(mode)
            }.collect { (accountId, mode) ->
                val accountChanged = currentAccountId != accountId
                val modeChanged = selectedMode != mode
                currentAccountId = accountId
                selectedMode = mode
                if (accountChanged || modeChanged) {
                    if (accountChanged || !isActive) {
                        // 只换模式时旧预览留到新歌到达，避免卡片先塌下去再弹回来
                        if (accountChanged) previewSongs = emptyList()
                        prefetchedKey = null
                        previewJob?.cancel()
                    }
                    if (hasActivated && accountId != null && !isActive) {
                        prefetchIfNeeded(accountId, mode)
                    }
                }
                publish()
            }
        }
        viewModelScope.launch {
            combine(
                playbackController.playContext,
                playbackController.currentQueueItem,
                playbackController.queue,
                playbackController.currentIndex,
                playbackController.playWhenReady
            ) { context, currentItem, queue, currentIndex, playWhenReady ->
                val active = context == PlaybackController.CONTEXT_PERSONAL_FM &&
                    currentItem?.effectivePlatform == platform
                val slice = if (active && currentIndex in queue.indices) {
                    queue.drop(currentIndex).take(PREVIEW_LIMIT)
                } else {
                    emptyList()
                }
                Triple(active, playWhenReady && active, slice)
            }.collect { (active, playing, slice) ->
                val stopped = isActive && !active
                isActive = active
                isPlaying = playing
                activeSongs = slice
                publish()
                // 退出 FM 后补一批预览，否则卡片会空着
                if (stopped && hasActivated) loadIfNeeded()
            }
        }
    }

    fun loadIfNeeded() {
        hasActivated = true
        val accountId = currentAccountId ?: return
        if (!isActive) {
            prefetchIfNeeded(accountId, selectedMode)
        }
    }

    fun playOrToggle() {
        if (isActive) {
            playbackController.togglePlayPause()
            return
        }
        val accountId = currentAccountId
        if (accountId == null) {
            viewModelScope.launch { _toastEvent.emit(PlatformMessages.loginPlatformFirstHomeToast(platform)) }
            return
        }
        val cached = previewSongs
        if (cached.isNotEmpty() && prefetchedKey == PrefetchKey(accountId, selectedMode)) {
            previewSongs = emptyList()
            prefetchedKey = null
            playbackController.startPersonalFm(cached, platform)
            return
        }
        startJob?.cancel()
        startJob = viewModelScope.launch {
            if (!platformEnabledFlow.first()) {
                _toastEvent.emit(PlatformMessages.searchDisabledError(platform))
                return@launch
            }
            isStarting = true
            publish()
            val result = runCatchingCancellable {
                discoverRepository.getPersonalFmSongs(platform, selectedMode).first().getOrThrow()
            }
            isStarting = false
            publish()
            result.fold(
                onSuccess = { tracks ->
                    val items = tracks.map(QueueItem::fromUnified)
                        .filter { it.effectiveTrackId.rawId.isNotBlank() }
                        .distinctBy { it.effectiveTrackId.canonical }
                    if (items.isEmpty()) {
                        _toastEvent.emit(AppI18n.current.home.toastPersonalFmEmpty)
                    } else {
                        previewSongs = emptyList()
                        prefetchedKey = null
                        playbackController.startPersonalFm(items, platform)
                    }
                },
                onFailure = { error ->
                    _toastEvent.emit(error.toUserMessage(resourceProvider))
                }
            )
        }
    }

    fun next() {
        if (!isActive) return
        playbackController.playNext()
    }

    fun dislike() {
        if (!isActive) return
        playbackController.trashCurrentFmSong()
    }

    fun skipTo(offset: Int) {
        if (!isActive || offset <= 0) return
        val targetIndex = playbackController.currentIndex.value + offset
        if (targetIndex in playbackController.queue.value.indices) {
            playbackController.playAtIndex(targetIndex)
        }
    }

    fun selectMode(mode: PersonalFmMode) {
        val target = normalizeMode(mode)
        if (isActive) {
            selectedMode = target
            playbackController.switchPersonalFmMode(target)
            publish()
            return
        }
        selectedMode = target
        prefetchedKey = null
        previewJob?.cancel()
        viewModelScope.launch { settingsPreferences.savePersonalFmMode(target) }
        if (isStarting) {
            // 正在起播，按新模式重新取歌
            playOrToggle()
            return
        }
        publish()
        currentAccountId?.let { prefetchIfNeeded(it, target) }
    }

    private fun prefetchIfNeeded(accountId: AccountId, mode: PersonalFmMode) {
        val key = PrefetchKey(accountId, mode)
        if (prefetchedKey == key || previewJob?.isActive == true) return
        previewJob = viewModelScope.launch {
            if (!platformEnabledFlow.first()) return@launch
            val result = runCatchingCancellable {
                discoverRepository.getPersonalFmSongs(platform, mode).first().getOrThrow()
            }
            if (currentAccountId != accountId || selectedMode != mode || isActive) return@launch
            // 失败不提示，下次进入页面或点播放时重新拉取
            if (result.isSuccess) prefetchedKey = key
            previewSongs = result.getOrDefault(emptyList()).map(QueueItem::fromUnified)
                .filter { it.effectiveTrackId.rawId.isNotBlank() }
                .distinctBy { it.effectiveTrackId.canonical }
            publish()
        }
    }

    private fun normalizeMode(mode: PersonalFmMode): PersonalFmMode =
        if (mode.platform == platform) mode else PersonalFmMode.defaultOf(platform)

    private fun publish() {
        _uiState.value = PlatformPersonalFmUiState(
            isLoggedIn = currentAccountId != null,
            isActive = isActive,
            isPlaying = isPlaying,
            isStarting = isStarting,
            modes = modes,
            selectedMode = selectedMode,
            songs = if (isActive) activeSongs else previewSongs.take(PREVIEW_LIMIT),
            isSwitchingMode = !isActive && previewSongs.isNotEmpty() && prefetchedKey == null
        )
    }

    private companion object {
        const val PREVIEW_LIMIT = 3
    }
}
