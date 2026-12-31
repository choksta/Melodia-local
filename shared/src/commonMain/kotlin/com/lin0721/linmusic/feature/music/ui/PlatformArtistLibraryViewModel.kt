package com.lin0721.linmusic.feature.music.ui

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.lin0721.linmusic.core.auth.UserPreferences
import com.lin0721.linmusic.core.kugou.runCatchingCancellable
import com.lin0721.linmusic.core.network.ResourceProvider
import com.lin0721.linmusic.core.network.toUserMessage
import com.lin0721.linmusic.core.platform.AccountId
import com.lin0721.linmusic.core.platform.PlatformEnablement
import com.lin0721.linmusic.core.platform.UnifiedArtist
import com.lin0721.linmusic.core.platform.repository.PlatformDiscoverRepository
import com.lin0721.linmusic.core.platform.repository.UnifiedArtistFilters
import com.lin0721.linmusic.core.platform.repository.UnifiedArtistQuery
import com.lin0721.linmusic.core.preferences.SettingsPreferences
import com.lin0721.linmusic.core.source.MusicPlatform
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch

sealed interface PlatformArtistLibraryUiState {
    data object Loading : PlatformArtistLibraryUiState
    data object Empty : PlatformArtistLibraryUiState
    data object Disabled : PlatformArtistLibraryUiState
    data class Error(val message: String) : PlatformArtistLibraryUiState
    data class Success(
        val filters: UnifiedArtistFilters,
        val query: UnifiedArtistQuery,
        val artists: List<UnifiedArtist>,
        val total: Int,
        val page: Int = 1,
        val hasMore: Boolean = false,
        val isLoadingList: Boolean = false,
        val isLoadingMore: Boolean = false,
        val listError: String? = null,
        val loadMoreError: String? = null
    ) : PlatformArtistLibraryUiState
}

// QQ 歌手库 ViewModel：首次加载后固定保留筛选项，切换筛选时保留筛选行
class PlatformArtistLibraryViewModel(
    private val discoverRepository: PlatformDiscoverRepository,
    private val userPreferences: UserPreferences,
    private val resourceProvider: ResourceProvider,
    val platform: MusicPlatform = MusicPlatform.QQ,
    private val settingsPreferences: SettingsPreferences? = null,
    private val enablement: PlatformEnablement? = null,
    private val platformEnabledFlow: Flow<Boolean>? =
        enablement?.observe(platform) ?: settingsPreferences?.let { PlatformEnablement(it).observe(platform) }
) : ViewModel() {

    private val _uiState = MutableStateFlow<PlatformArtistLibraryUiState>(PlatformArtistLibraryUiState.Loading)
    val uiState: StateFlow<PlatformArtistLibraryUiState> = _uiState.asStateFlow()

    private var cachedFilters: UnifiedArtistFilters? = null
    private var currentQuery = UnifiedArtistQuery()
    private var hasActivated = false
    private var accountInitialized = false
    private var lastAccountId: AccountId? = null
    private var requestSeq = 0L
    private var loadJob: Job? = null

    init {
        viewModelScope.launch {
            userPreferences.activeAccountOf(platform).collect { account ->
                val currentId = account?.accountId
                if (!accountInitialized) {
                    accountInitialized = true
                    lastAccountId = currentId
                } else if (currentId != lastAccountId) {
                    lastAccountId = currentId
                    if (hasActivated) refresh()
                }
            }
        }
        platformEnabledFlow?.let { flow ->
            viewModelScope.launch {
                flow.collect { enabled ->
                    if (!enabled) {
                        loadJob?.cancel()
                        _uiState.value = PlatformArtistLibraryUiState.Disabled
                    } else if (_uiState.value is PlatformArtistLibraryUiState.Disabled && hasActivated) {
                        refresh()
                    }
                }
            }
        }
    }

    fun loadIfNeeded() {
        hasActivated = true
        if (_uiState.value is PlatformArtistLibraryUiState.Success || loadJob?.isActive == true) return
        load(currentQuery, page = 1, append = false)
    }

    fun refresh() = load(currentQuery, page = 1, append = false)

    fun updateQuery(transform: (UnifiedArtistQuery) -> UnifiedArtistQuery) {
        val next = transform(currentQuery)
        if (next == currentQuery) return
        currentQuery = next
        load(next, page = 1, append = false)
    }

    fun loadMore() {
        val current = _uiState.value as? PlatformArtistLibraryUiState.Success ?: return
        if (current.isLoadingList || current.isLoadingMore || !current.hasMore) return
        load(current.query, page = current.page + 1, append = true)
    }

    fun retryLoadMore() {
        val current = _uiState.value as? PlatformArtistLibraryUiState.Success ?: return
        if (current.isLoadingList || current.isLoadingMore || !current.hasMore) return
        load(current.query, page = current.page + 1, append = true)
    }

    private fun load(query: UnifiedArtistQuery, page: Int, append: Boolean) {
        hasActivated = true
        loadJob?.cancel()
        val seq = ++requestSeq
        val existing = _uiState.value as? PlatformArtistLibraryUiState.Success
        val preservedFilters = cachedFilters ?: existing?.filters

        _uiState.value = when {
            append && existing != null -> existing.copy(isLoadingMore = true, loadMoreError = null)
            preservedFilters != null -> PlatformArtistLibraryUiState.Success(
                filters = preservedFilters,
                query = query,
                artists = emptyList(),
                total = 0,
                page = 1,
                hasMore = false,
                isLoadingList = true
            )
            else -> PlatformArtistLibraryUiState.Loading
        }

        loadJob = viewModelScope.launch {
            if (!(platformEnabledFlow?.first() ?: true)) {
                _uiState.value = PlatformArtistLibraryUiState.Disabled
                return@launch
            }
            val result = runCatchingCancellable {
                discoverRepository.getArtistLibrary(platform, query, page = page).first().getOrThrow()
            }
            if (seq != requestSeq) return@launch
            result.fold(
                onSuccess = { res ->
                    if (cachedFilters == null && !res.filters.isEmpty()) {
                        cachedFilters = res.filters
                    }
                    val filters = cachedFilters ?: res.filters
                    if (append && existing != null) {
                        val seen = existing.artists.asSequence().mapNotNull { it.id?.canonical }.toHashSet()
                        val appended = res.artists.filter { artist ->
                            val id = artist.id?.canonical ?: return@filter true
                            seen.add(id)
                        }
                        _uiState.value = existing.copy(
                            filters = filters,
                            artists = existing.artists + appended,
                            total = res.total,
                            page = res.page,
                            hasMore = res.hasMore && appended.isNotEmpty(),
                            isLoadingMore = false,
                            loadMoreError = null
                        )
                    } else if (res.artists.isEmpty() && cachedFilters == null) {
                        _uiState.value = PlatformArtistLibraryUiState.Empty
                    } else {
                        _uiState.value = PlatformArtistLibraryUiState.Success(
                            filters = filters,
                            query = query,
                            artists = res.artists.distinctBy { it.id?.canonical ?: it.name },
                            total = res.total,
                            page = res.page,
                            hasMore = res.hasMore,
                            isLoadingList = false,
                            listError = null
                        )
                    }
                },
                onFailure = { error ->
                    val message = error.toUserMessage(resourceProvider)
                    val current = _uiState.value as? PlatformArtistLibraryUiState.Success
                    _uiState.value = when {
                        append && current != null -> current.copy(isLoadingMore = false, loadMoreError = message)
                        preservedFilters != null -> PlatformArtistLibraryUiState.Success(
                            filters = preservedFilters,
                            query = query,
                            artists = emptyList(),
                            total = 0,
                            page = 1,
                            hasMore = false,
                            isLoadingList = false,
                            listError = message
                        )
                        else -> PlatformArtistLibraryUiState.Error(message)
                    }
                }
            )
        }
    }

    private fun UnifiedArtistFilters.isEmpty(): Boolean =
        areas.isEmpty() && genders.isEmpty() && genres.isEmpty() && initials.isEmpty()
}
