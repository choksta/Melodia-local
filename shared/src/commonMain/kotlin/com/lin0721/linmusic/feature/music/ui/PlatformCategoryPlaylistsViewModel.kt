package com.lin0721.linmusic.feature.music.ui

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.lin0721.linmusic.core.auth.UserPreferences
import com.lin0721.linmusic.core.kugou.runCatchingCancellable
import com.lin0721.linmusic.core.network.ResourceProvider
import com.lin0721.linmusic.core.network.toUserMessage
import com.lin0721.linmusic.core.platform.AccountId
import com.lin0721.linmusic.core.platform.PlatformEnablement
import com.lin0721.linmusic.core.platform.UnifiedPlaylist
import com.lin0721.linmusic.core.platform.repository.PlatformDiscoverRepository
import com.lin0721.linmusic.core.preferences.SettingsPreferences
import com.lin0721.linmusic.core.source.MusicPlatform
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

sealed interface PlatformCategoryPlaylistsUiState {
    data object Loading : PlatformCategoryPlaylistsUiState
    data object Empty : PlatformCategoryPlaylistsUiState
    data object Disabled : PlatformCategoryPlaylistsUiState
    data class Error(val message: String) : PlatformCategoryPlaylistsUiState
    data class Success(
        val playlists: List<UnifiedPlaylist>,
        val page: Int = 1,
        val hasMore: Boolean = false,
        val isLoadingMore: Boolean = false,
        val loadMoreError: String? = null
    ) : PlatformCategoryPlaylistsUiState
}

// 平台歌单二级分类详情页 ViewModel：负责该分类下的歌单分页加载、账号切换刷新与平台禁用态
class PlatformCategoryPlaylistsViewModel(
    private val discoverRepository: PlatformDiscoverRepository,
    private val userPreferences: UserPreferences,
    private val resourceProvider: ResourceProvider,
    val platform: MusicPlatform = MusicPlatform.KUGOU,
    private val settingsPreferences: SettingsPreferences? = null,
    private val enablement: PlatformEnablement? = null,
    private val platformEnabledFlow: Flow<Boolean>? =
        enablement?.observe(platform) ?: settingsPreferences?.let { PlatformEnablement(it).observe(platform) }
) : ViewModel() {

    private val _uiState = MutableStateFlow<PlatformCategoryPlaylistsUiState>(PlatformCategoryPlaylistsUiState.Loading)
    val uiState: StateFlow<PlatformCategoryPlaylistsUiState> = _uiState.asStateFlow()

    private var currentCategoryId: Int? = null
    private var accountInitialized = false
    private var lastAccountId: AccountId? = null
    private var loadJob: Job? = null
    private var loadMoreJob: Job? = null

    init {
        viewModelScope.launch {
            userPreferences.activeAccountOf(platform).collect { account ->
                val currentId = account?.accountId
                if (!accountInitialized) {
                    accountInitialized = true
                    lastAccountId = currentId
                } else if (currentId != lastAccountId) {
                    lastAccountId = currentId
                    currentCategoryId?.let(::fetchFirstPage)
                }
            }
        }
        platformEnabledFlow?.let { flow ->
            viewModelScope.launch {
                flow.collect { enabled ->
                    if (!enabled) {
                        cancelAllJobs()
                        _uiState.value = PlatformCategoryPlaylistsUiState.Disabled
                    } else if (_uiState.value is PlatformCategoryPlaylistsUiState.Disabled) {
                        currentCategoryId?.let(::fetchFirstPage)
                    }
                }
            }
        }
    }

    fun load(categoryId: Int) {
        if (currentCategoryId == categoryId &&
            (_uiState.value is PlatformCategoryPlaylistsUiState.Success ||
                _uiState.value is PlatformCategoryPlaylistsUiState.Empty ||
                loadJob?.isActive == true)
        ) {
            return
        }
        currentCategoryId = categoryId
        fetchFirstPage(categoryId)
    }

    fun retry() {
        val categoryId = currentCategoryId ?: return
        fetchFirstPage(categoryId)
    }

    fun loadMore() {
        val current = _uiState.value as? PlatformCategoryPlaylistsUiState.Success ?: return
        val categoryId = currentCategoryId ?: return
        if (current.isLoadingMore || !current.hasMore) return
        if (loadMoreJob?.isActive == true) return

        val nextPage = current.page + 1
        _uiState.update { state ->
            if (state is PlatformCategoryPlaylistsUiState.Success) state.copy(isLoadingMore = true, loadMoreError = null) else state
        }

        loadMoreJob = viewModelScope.launch {
            if (!isPlatformEnabled()) {
                _uiState.value = PlatformCategoryPlaylistsUiState.Disabled
                return@launch
            }
            val result = runCatchingCancellable {
                discoverRepository.getRecommendedPlaylists(
                    platform = platform,
                    page = nextPage,
                    pageSize = PAGE_SIZE,
                    categoryId = categoryId
                ).first().getOrThrow()
            }
            _uiState.update { state ->
                if (state !is PlatformCategoryPlaylistsUiState.Success || currentCategoryId != categoryId) {
                    return@update state
                }
                result.fold(
                    onSuccess = { pageData ->
                        val existingIds = state.playlists.asSequence().map { it.id.canonical }.toHashSet()
                        val appended = pageData.playlists.filter { existingIds.add(it.id.canonical) }
                        state.copy(
                            playlists = state.playlists + appended,
                            page = pageData.page,
                            hasMore = pageData.hasMore,
                            isLoadingMore = false
                        )
                    },
                    onFailure = { error ->
                        state.copy(isLoadingMore = false, loadMoreError = error.toUserMessage(resourceProvider))
                    }
                )
            }
        }
    }

    private fun fetchFirstPage(categoryId: Int) {
        cancelAllJobs()
        _uiState.value = PlatformCategoryPlaylistsUiState.Loading

        loadJob = viewModelScope.launch {
            if (!isPlatformEnabled()) {
                _uiState.value = PlatformCategoryPlaylistsUiState.Disabled
                return@launch
            }
            val result = runCatchingCancellable {
                discoverRepository.getRecommendedPlaylists(
                    platform = platform,
                    page = 1,
                    pageSize = PAGE_SIZE,
                    categoryId = categoryId
                ).first().getOrThrow()
            }
            if (currentCategoryId != categoryId) return@launch

            result.fold(
                onSuccess = { pageData ->
                    _uiState.value = if (pageData.playlists.isEmpty()) {
                        PlatformCategoryPlaylistsUiState.Empty
                    } else {
                        PlatformCategoryPlaylistsUiState.Success(
                            playlists = pageData.playlists,
                            page = pageData.page,
                            hasMore = pageData.hasMore
                        )
                    }
                },
                onFailure = { error ->
                    _uiState.value = PlatformCategoryPlaylistsUiState.Error(error.toUserMessage(resourceProvider))
                }
            )
        }
    }

    private suspend fun isPlatformEnabled(): Boolean =
        platformEnabledFlow?.first() ?: true

    private fun cancelAllJobs() {
        loadJob?.cancel()
        loadMoreJob?.cancel()
    }

    private companion object {
        const val PAGE_SIZE = 30
    }
}
