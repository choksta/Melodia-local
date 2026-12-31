package com.lin0721.linmusic.feature.music.ui

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.lin0721.linmusic.core.auth.UserPreferences
import com.lin0721.linmusic.core.kugou.runCatchingCancellable
import com.lin0721.linmusic.core.network.ResourceProvider
import com.lin0721.linmusic.core.network.toUserMessage
import com.lin0721.linmusic.core.platform.AccountId
import com.lin0721.linmusic.core.platform.PlatformEnablement
import com.lin0721.linmusic.core.platform.repository.PlatformDiscoverRepository
import com.lin0721.linmusic.core.platform.repository.UnifiedPlaylistTag
import com.lin0721.linmusic.core.preferences.SettingsPreferences
import com.lin0721.linmusic.core.source.MusicPlatform
import com.lin0721.linmusic.feature.music.data.StyleCoverCache
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch

sealed interface PlatformMusicUiState {
    data object Loading : PlatformMusicUiState
    data object Empty : PlatformMusicUiState
    data object Disabled : PlatformMusicUiState
    data class Error(val message: String) : PlatformMusicUiState
    data class Success(
        val categories: List<UnifiedPlaylistTag>,
        val selectedCategoryId: Int,
        val covers: Map<Int, String> = emptyMap()
    ) : PlatformMusicUiState
}

// 平台首页「音乐」标签页 ViewModel：仅负责一级/二级歌单分类与当前选中一级分类
class PlatformMusicViewModel(
    private val discoverRepository: PlatformDiscoverRepository,
    private val userPreferences: UserPreferences,
    private val resourceProvider: ResourceProvider,
    val platform: MusicPlatform = MusicPlatform.KUGOU,
    private val settingsPreferences: SettingsPreferences? = null,
    private val enablement: PlatformEnablement? = null,
    private val platformEnabledFlow: Flow<Boolean>? =
        enablement?.observe(platform) ?: settingsPreferences?.let { PlatformEnablement(it).observe(platform) },
    private val coverCache: StyleCoverCache? = null
) : ViewModel() {

    private val _uiState = MutableStateFlow<PlatformMusicUiState>(PlatformMusicUiState.Loading)
    val uiState: StateFlow<PlatformMusicUiState> = _uiState.asStateFlow()

    private var hasActivated = false
    private var accountInitialized = false
    private var lastAccountId: AccountId? = null
    private var categoriesJob: Job? = null
    private val loadingCoverGroups = HashSet<Int>()

    init {
        viewModelScope.launch {
            userPreferences.activeAccountOf(platform).collect { account ->
                val currentId = account?.accountId
                if (!accountInitialized) {
                    accountInitialized = true
                    lastAccountId = currentId
                } else if (currentId != lastAccountId) {
                    lastAccountId = currentId
                    if (hasActivated) {
                        loadCategories()
                    }
                }
            }
        }
        platformEnabledFlow?.let { flow ->
            viewModelScope.launch {
                flow.collect { enabled ->
                    if (!enabled) {
                        categoriesJob?.cancel()
                        _uiState.value = PlatformMusicUiState.Disabled
                    } else if (_uiState.value is PlatformMusicUiState.Disabled && hasActivated) {
                        loadCategories()
                    }
                }
            }
        }
    }

    // 切到平台「音乐」标签时才触发首屏加载，已加载成功或加载中直接复用
    fun loadIfNeeded() {
        hasActivated = true
        if (_uiState.value is PlatformMusicUiState.Success || categoriesJob?.isActive == true) return
        loadCategories()
    }

    fun loadCategories() {
        hasActivated = true
        categoriesJob?.cancel()
        _uiState.value = PlatformMusicUiState.Loading

        categoriesJob = viewModelScope.launch {
            if (!isPlatformEnabled()) {
                _uiState.value = PlatformMusicUiState.Disabled
                return@launch
            }
            val result = runCatchingCancellable {
                discoverRepository.getPlaylistTags(platform).first().getOrThrow()
            }
            result.fold(
                onSuccess = { categories ->
                    if (categories.isEmpty()) {
                        _uiState.value = PlatformMusicUiState.Empty
                        return@fold
                    }
                    val cachedCovers = coverCache?.ensureLoaded()
                        ?.mapKeys { it.key.toInt() }
                        .orEmpty()
                    _uiState.value = PlatformMusicUiState.Success(
                        categories = categories,
                        selectedCategoryId = categories.first().id,
                        covers = cachedCovers
                    )
                },
                onFailure = { error ->
                    _uiState.value = PlatformMusicUiState.Error(error.toUserMessage(resourceProvider))
                }
            )
        }
    }

    fun selectCategory(categoryId: Int) {
        val current = _uiState.value as? PlatformMusicUiState.Success ?: return
        if (current.selectedCategoryId == categoryId) return
        if (current.categories.none { it.id == categoryId }) return
        _uiState.value = current.copy(selectedCategoryId = categoryId)
    }

    // 仅拉取指定一级分类下尚未有封面的二级分类，同组在拉取中跳过，失败不提示
    fun loadCovers(groupId: Int) {
        val current = _uiState.value as? PlatformMusicUiState.Success ?: return
        if (!loadingCoverGroups.add(groupId)) return
        val group = current.categories.firstOrNull { it.id == groupId } ?: run {
            loadingCoverGroups.remove(groupId)
            return
        }
        val missingIds = group.children.map { it.id }.filter { it !in current.covers }
        if (missingIds.isEmpty()) {
            loadingCoverGroups.remove(groupId)
            return
        }
        viewModelScope.launch {
            try {
                if (!isPlatformEnabled()) return@launch
                val fetched = runCatchingCancellable {
                    discoverRepository.getCategoryCovers(platform, missingIds).first().getOrThrow()
                }.getOrNull().orEmpty()
                if (fetched.isEmpty()) return@launch
                coverCache?.putAll(fetched.mapKeys { it.key.toLong() })
                val latest = _uiState.value as? PlatformMusicUiState.Success ?: return@launch
                _uiState.value = latest.copy(covers = latest.covers + fetched)
            } finally {
                loadingCoverGroups.remove(groupId)
            }
        }
    }

    private suspend fun isPlatformEnabled(): Boolean =
        platformEnabledFlow?.first() ?: true
}
