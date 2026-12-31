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
import com.lin0721.linmusic.core.platform.UnifiedTrack
import com.lin0721.linmusic.core.platform.repository.PlatformDiscoverRepository
import com.lin0721.linmusic.core.platform.repository.UnifiedStyleRecommend
import com.lin0721.linmusic.core.platform.repository.UnifiedStyleTag
import com.lin0721.linmusic.core.player.PlaybackController
import com.lin0721.linmusic.core.player.QueueItem
import com.lin0721.linmusic.core.preferences.SettingsPreferences
import com.lin0721.linmusic.core.source.MusicPlatform
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import java.time.LocalDate

sealed interface PlatformStyleSongsState {
    data object Idle : PlatformStyleSongsState
    data object Loading : PlatformStyleSongsState
    data class Error(val message: String) : PlatformStyleSongsState
    data class Success(
        val title: String = "",
        val tracks: List<UnifiedTrack> = emptyList()
    ) : PlatformStyleSongsState
}

sealed interface PlatformStyleRecommendUiState {
    data object Loading : PlatformStyleRecommendUiState
    data object Disabled : PlatformStyleRecommendUiState
    data class Success(
        val tags: List<UnifiedStyleTag> = emptyList(),
        val selectedTagId: String? = null,
        val songsState: PlatformStyleSongsState = PlatformStyleSongsState.Idle
    ) : PlatformStyleRecommendUiState
}

// 酷狗每日推荐顶部口味切换 ViewModel：只管理标签和按标签取歌，同一天内缓存已拉取的标签
class PlatformStyleRecommendViewModel(
    private val discoverRepository: PlatformDiscoverRepository,
    private val playbackController: PlaybackController,
    private val userPreferences: UserPreferences,
    private val resourceProvider: ResourceProvider,
    val platform: MusicPlatform = MusicPlatform.KUGOU,
    private val settingsPreferences: SettingsPreferences? = null,
    private val enablement: PlatformEnablement? = null,
    private val platformEnabledFlow: Flow<Boolean>? =
        enablement?.observe(platform) ?: settingsPreferences?.let { PlatformEnablement(it).observe(platform) },
    private val todayProvider: () -> LocalDate = { LocalDate.now() }
) : ViewModel() {

    private val _uiState = MutableStateFlow<PlatformStyleRecommendUiState>(PlatformStyleRecommendUiState.Loading)
    val uiState: StateFlow<PlatformStyleRecommendUiState> = _uiState.asStateFlow()

    private var tags: List<UnifiedStyleTag> = emptyList()
    private var selectedTagId: String? = null
    private var songsState: PlatformStyleSongsState = PlatformStyleSongsState.Idle
    private var cacheDate: LocalDate? = null
    private val dayCache = HashMap<String, UnifiedStyleRecommend>()

    private var hasActivated = false
    private var accountInitialized = false
    private var lastAccountId: AccountId? = null
    private var tagsJob: Job? = null
    private var songsJob: Job? = null
    private var requestSeq = 0L

    init {
        viewModelScope.launch {
            userPreferences.activeAccountOf(platform).collect { account ->
                val currentId = account?.accountId
                if (!accountInitialized) {
                    accountInitialized = true
                    lastAccountId = currentId
                } else if (currentId != lastAccountId) {
                    lastAccountId = currentId
                    songsJob?.cancel()
                    requestSeq++
                    dayCache.clear()
                    selectedTagId = null
                    songsState = PlatformStyleSongsState.Idle
                    if (hasActivated) {
                        loadTags()
                    }
                }
            }
        }
        platformEnabledFlow?.let { flow ->
            viewModelScope.launch {
                flow.collect { enabled ->
                    if (!enabled) {
                        cancelAllJobs()
                        dayCache.clear()
                        _uiState.value = PlatformStyleRecommendUiState.Disabled
                    } else if (_uiState.value is PlatformStyleRecommendUiState.Disabled && hasActivated) {
                        loadTags()
                    }
                }
            }
        }
    }

    fun loadIfNeeded() {
        hasActivated = true
        if (tags.isNotEmpty() || tagsJob?.isActive == true) return
        loadTags()
    }

    fun select(tagId: String?) {
        hasActivated = true
        ensureTodayCache()
        selectedTagId = tagId
        if (tagId == null) {
            songsJob?.cancel()
            requestSeq++
            songsState = PlatformStyleSongsState.Idle
            publishSuccess()
            return
        }
        val cached = dayCache[tagId]
        if (cached != null) {
            songsJob?.cancel()
            requestSeq++
            songsState = PlatformStyleSongsState.Success(title = cached.title, tracks = cached.tracks)
            publishSuccess()
            return
        }
        loadTagSongs(tagId)
    }

    fun retry() {
        val tagId = selectedTagId ?: return
        loadTagSongs(tagId)
    }

    fun play(index: Int) {
        val current = songsState as? PlatformStyleSongsState.Success ?: return
        if (current.tracks.isEmpty()) return
        val items = current.tracks.map(QueueItem::fromUnified)
        val queueName = current.title.ifBlank { AppI18n.current.home.shelfStyleRecommend }
        playbackController.playQueue(items, index.coerceIn(0, items.lastIndex), queueName)
    }

    private fun loadTags() {
        tagsJob?.cancel()
        tagsJob = viewModelScope.launch {
            if (!isPlatformEnabled()) {
                _uiState.value = PlatformStyleRecommendUiState.Disabled
                return@launch
            }
            val result = runCatchingCancellable {
                discoverRepository.getStyleRecommend(platform, tagId = "").first().getOrThrow()
            }
            // 标签拉取失败时不报错，下次进入页面再试
            result.onSuccess { rec ->
                tags = rec.tagGroups.flatMap { it.tags }
                if (rec.tagId.isNotBlank() && rec.tracks.isNotEmpty()) {
                    ensureTodayCache()
                    dayCache[rec.tagId] = rec
                }
            }
            publishSuccess()
        }
    }

    private fun loadTagSongs(tagId: String) {
        songsJob?.cancel()
        val seq = ++requestSeq
        songsState = PlatformStyleSongsState.Loading
        publishSuccess()

        songsJob = viewModelScope.launch {
            if (!isPlatformEnabled()) {
                _uiState.value = PlatformStyleRecommendUiState.Disabled
                return@launch
            }
            val result = runCatchingCancellable {
                discoverRepository.getStyleRecommend(platform, tagId = tagId).first().getOrThrow()
            }
            if (seq != requestSeq || selectedTagId != tagId) return@launch
            result.fold(
                onSuccess = { rec ->
                    ensureTodayCache()
                    dayCache[tagId] = rec
                    if (tags.isEmpty() && rec.tagGroups.isNotEmpty()) {
                        tags = rec.tagGroups.flatMap { it.tags }
                    }
                    songsState = PlatformStyleSongsState.Success(title = rec.title, tracks = rec.tracks)
                },
                onFailure = { error ->
                    songsState = PlatformStyleSongsState.Error(error.toUserMessage(resourceProvider))
                }
            )
            publishSuccess()
        }
    }

    private fun ensureTodayCache() {
        val today = todayProvider()
        if (cacheDate != today) {
            cacheDate = today
            dayCache.clear()
        }
    }

    private fun publishSuccess() {
        _uiState.value = PlatformStyleRecommendUiState.Success(
            tags = tags,
            selectedTagId = selectedTagId,
            songsState = songsState
        )
    }

    private suspend fun isPlatformEnabled(): Boolean =
        platformEnabledFlow?.first() ?: true

    private fun cancelAllJobs() {
        tagsJob?.cancel()
        songsJob?.cancel()
    }
}
