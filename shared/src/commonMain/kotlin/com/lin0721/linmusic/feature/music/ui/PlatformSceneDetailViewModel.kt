package com.lin0721.linmusic.feature.music.ui

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.lin0721.linmusic.core.kugou.runCatchingCancellable
import com.lin0721.linmusic.core.network.ResourceProvider
import com.lin0721.linmusic.core.network.toUserMessage
import com.lin0721.linmusic.core.platform.PlatformEnablement
import com.lin0721.linmusic.core.platform.UnifiedTrack
import com.lin0721.linmusic.core.platform.repository.PlatformDiscoverRepository
import com.lin0721.linmusic.core.platform.repository.UnifiedScene
import com.lin0721.linmusic.core.player.PlaybackController
import com.lin0721.linmusic.core.player.QueueItem
import com.lin0721.linmusic.core.preferences.SettingsPreferences
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

data class PlatformSceneTagTabState(
    val tracks: List<UnifiedTrack> = emptyList(),
    val page: Int = 0,
    val hasMore: Boolean = true,
    val isLoading: Boolean = false,
    val isLoadingMore: Boolean = false,
    val error: String? = null,
    val loadMoreError: String? = null
)

data class PlatformSceneDetailUiState(
    val scene: UnifiedScene,
    val selectedTagId: Long,
    val tabStates: Map<Long, PlatformSceneTagTabState> = emptyMap(),
    val disabled: Boolean = false
) {
    val currentTab: PlatformSceneTagTabState
        get() = tabStates[selectedTagId] ?: PlatformSceneTagTabState()
}

// 酷狗场景详情 ViewModel：按标签缓存已加载曲目，空页视为到底
class PlatformSceneDetailViewModel(
    val scene: UnifiedScene,
    private val discoverRepository: PlatformDiscoverRepository,
    private val playbackController: PlaybackController,
    private val resourceProvider: ResourceProvider,
    private val settingsPreferences: SettingsPreferences? = null,
    private val enablement: PlatformEnablement? = null,
    private val platformEnabledFlow: Flow<Boolean>? =
        enablement?.observe(scene.platform) ?: settingsPreferences?.let { PlatformEnablement(it).observe(scene.platform) }
) : ViewModel() {

    private val initialTagId = scene.tags.firstOrNull()?.id ?: 0L
    private val _uiState = MutableStateFlow(
        PlatformSceneDetailUiState(
            scene = scene,
            selectedTagId = initialTagId
        )
    )
    val uiState: StateFlow<PlatformSceneDetailUiState> = _uiState.asStateFlow()

    val isPlaying: StateFlow<Boolean> = combine(
        _uiState,
        playbackController.playContext,
        playbackController.playWhenReady
    ) { state, context, playing -> playing && context == playContextOf(state.selectedTagId) }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), false)

    private val tagJobs = HashMap<Long, Job>()
    private val tagSeq = HashMap<Long, Long>()

    init {
        platformEnabledFlow?.let { flow ->
            viewModelScope.launch {
                flow.collect { enabled ->
                    if (!enabled) {
                        tagJobs.values.forEach { it.cancel() }
                        tagJobs.clear()
                        markDisabled()
                    } else if (_uiState.value.disabled) {
                        _uiState.value = _uiState.value.copy(disabled = false)
                        loadIfNeeded()
                    }
                }
            }
        }
    }

    fun loadIfNeeded() {
        val tagId = _uiState.value.selectedTagId
        if (tagId <= 0L) return
        val tab = _uiState.value.tabStates[tagId]
        if (tab != null && (tab.tracks.isNotEmpty() || tab.isLoading || !tab.hasMore)) return
        loadTag(tagId, nextPage = 1, append = false)
    }

    fun refresh() {
        val tagId = _uiState.value.selectedTagId
        if (tagId <= 0L) return
        loadTag(tagId, nextPage = 1, append = false)
    }

    fun selectTag(tagId: Long) {
        if (scene.tags.none { it.id == tagId }) return
        _uiState.value = _uiState.value.copy(selectedTagId = tagId)
        loadIfNeeded()
    }

    fun loadMore() {
        val tagId = _uiState.value.selectedTagId
        val tab = _uiState.value.tabStates[tagId] ?: return
        if (tab.isLoading || tab.isLoadingMore || !tab.hasMore) return
        loadTag(tagId, nextPage = tab.page + 1, append = true)
    }

    fun retryLoadMore() {
        val tagId = _uiState.value.selectedTagId
        val tab = _uiState.value.tabStates[tagId] ?: return
        if (tab.isLoading || tab.isLoadingMore || !tab.hasMore) return
        loadTag(tagId, nextPage = tab.page + 1, append = true)
    }

    fun togglePlay() {
        if (playbackController.playContext.value == playContextOf(_uiState.value.selectedTagId)) {
            playbackController.togglePlayPause()
        } else {
            playAll()
        }
    }

    fun playAll(shuffle: Boolean = false) {
        val tracks = _uiState.value.currentTab.tracks
        play(if (shuffle) tracks.shuffled() else tracks, index = 0)
    }

    fun playSong(index: Int) = play(_uiState.value.currentTab.tracks, index)

    private fun play(tracks: List<UnifiedTrack>, index: Int) {
        if (tracks.isEmpty()) return
        val items = tracks.map(QueueItem::fromUnified)
        playbackController.playQueue(items, index.coerceIn(0, items.lastIndex), playContextOf(_uiState.value.selectedTagId))
    }

    private fun playContextOf(tagId: Long): String {
        val tagName = scene.tags.firstOrNull { it.id == tagId }?.name.orEmpty()
        return if (tagName.isNotEmpty()) "${scene.name} · $tagName" else scene.name
    }

    private fun loadTag(tagId: Long, nextPage: Int, append: Boolean) {
        tagJobs[tagId]?.cancel()
        val seq = (tagSeq[tagId] ?: 0L) + 1L
        tagSeq[tagId] = seq

        val existing = _uiState.value.tabStates[tagId] ?: PlatformSceneTagTabState()
        updateTab(tagId) {
            if (append) {
                existing.copy(isLoadingMore = true, loadMoreError = null)
            } else {
                existing.copy(isLoading = true, isLoadingMore = false, error = null, loadMoreError = null)
            }
        }

        tagJobs[tagId] = viewModelScope.launch {
            if (!(platformEnabledFlow?.first() ?: true)) {
                markDisabled()
                return@launch
            }
            val result = runCatchingCancellable {
                discoverRepository.getSceneTracks(scene, tagId, page = nextPage).first().getOrThrow()
            }
            if (tagSeq[tagId] != seq) return@launch
            result.fold(
                onSuccess = { fetched ->
                    updateTab(tagId) { current ->
                        if (append) {
                            val seen = current.tracks.asSequence().map { it.id.canonical }.toHashSet()
                            val appended = fetched.filter { seen.add(it.id.canonical) }
                            current.copy(
                                tracks = current.tracks + appended,
                                page = nextPage,
                                // 空页或整页重复都算到底
                                hasMore = appended.isNotEmpty(),
                                isLoadingMore = false,
                                loadMoreError = null
                            )
                        } else {
                            current.copy(
                                tracks = fetched.distinctBy { it.id.canonical },
                                page = nextPage,
                                hasMore = fetched.isNotEmpty(),
                                isLoading = false,
                                error = null,
                                loadMoreError = null
                            )
                        }
                    }
                },
                onFailure = { error ->
                    val message = error.toUserMessage(resourceProvider)
                    updateTab(tagId) { current ->
                        if (append) {
                            current.copy(isLoadingMore = false, loadMoreError = message)
                        } else {
                            current.copy(isLoading = false, error = message)
                        }
                    }
                }
            )
        }
    }

    // 加载标志一并复位，恢复后才能重新加载
    private fun markDisabled() {
        _uiState.update { state ->
            state.copy(
                disabled = true,
                tabStates = state.tabStates.mapValues { it.value.copy(isLoading = false, isLoadingMore = false) }
            )
        }
    }

    private fun updateTab(tagId: Long, transform: (PlatformSceneTagTabState) -> PlatformSceneTagTabState) {
        val current = _uiState.value
        val nextTabs = current.tabStates.toMutableMap()
        nextTabs[tagId] = transform(nextTabs[tagId] ?: PlatformSceneTagTabState())
        _uiState.value = current.copy(tabStates = nextTabs)
    }
}
