package com.lin0721.linmusic.feature.music.ui

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.lin0721.linmusic.core.auth.UserPreferences
import com.lin0721.linmusic.core.i18n.MelodiaStrings
import com.lin0721.linmusic.core.kugou.runCatchingCancellable
import com.lin0721.linmusic.core.network.ResourceProvider
import com.lin0721.linmusic.core.network.toUserMessage
import com.lin0721.linmusic.core.platform.AccountId
import com.lin0721.linmusic.core.platform.PlatformEnablement
import com.lin0721.linmusic.core.platform.UnifiedPlaylist
import com.lin0721.linmusic.core.platform.repository.PlatformDiscoverRepository
import com.lin0721.linmusic.core.platform.repository.PlaylistCategorySort
import com.lin0721.linmusic.core.platform.repository.UnifiedCategoryPlaylistsPage
import com.lin0721.linmusic.core.platform.repository.UnifiedPlaylistTag
import com.lin0721.linmusic.core.player.PlaybackController
import com.lin0721.linmusic.core.preferences.SettingsPreferences
import com.lin0721.linmusic.core.source.MusicPlatform
import com.lin0721.linmusic.feature.playlist.domain.PlaylistQueueLoader
import kotlinx.coroutines.Job
import kotlinx.coroutines.coroutineScope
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
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

sealed interface CategoryPlaylistsListState {
    data object Loading : CategoryPlaylistsListState
    data object Empty : CategoryPlaylistsListState
    data class Error(val message: String) : CategoryPlaylistsListState
    data class Success(
        val playlists: List<UnifiedPlaylist>,
        val isLoadingMore: Boolean = false,
        val hasMore: Boolean = false,
        val loadMoreError: String? = null
    ) : CategoryPlaylistsListState
}

data class CategoryPlaylistsUiState(
    val category: UnifiedPlaylistTag? = null,
    val sorts: List<PlaylistCategorySort> = emptyList(),
    val selectedSort: PlaylistCategorySort = PlaylistCategorySort.HOT,
    val featured: UnifiedPlaylist? = null,
    val list: CategoryPlaylistsListState = CategoryPlaylistsListState.Loading,
    val isFeaturedLoading: Boolean = false,
    val disabled: Boolean = false
)

// 按热度排：网易云叫「热门」，酷狗叫「最热」
fun PlaylistCategorySort.label(platform: MusicPlatform, strings: MelodiaStrings): String = when (this) {
    PlaylistCategorySort.RECOMMENDED -> strings.playlist.categorySortRecommended
    PlaylistCategorySort.HOT ->
        if (platform == MusicPlatform.NETEASE) strings.playlist.categorySortHot else strings.playlist.categorySortHottest
    PlaylistCategorySort.NEWEST -> strings.playlist.categorySortNewest
    PlaylistCategorySort.FEATURED -> strings.playlist.categorySortFeatured
}

// 歌单分类详情页 ViewModel：三平台共用，首个歌单放大展示，其余进网格并按排序独立缓存
class PlatformCategoryPlaylistsViewModel(
    private val discoverRepository: PlatformDiscoverRepository,
    private val userPreferences: UserPreferences,
    private val resourceProvider: ResourceProvider,
    private val playbackController: PlaybackController,
    private val playlistQueueLoader: PlaylistQueueLoader,
    val platform: MusicPlatform = MusicPlatform.KUGOU,
    private val settingsPreferences: SettingsPreferences? = null,
    private val enablement: PlatformEnablement? = null,
    private val platformEnabledFlow: Flow<Boolean>? = if (platform == MusicPlatform.NETEASE) {
        null
    } else {
        enablement?.observe(platform) ?: settingsPreferences?.let { PlatformEnablement(it).observe(platform) }
    }
) : ViewModel() {

    private data class CachedSortPage(val playlists: List<UnifiedPlaylist>, val nextCursor: String?) {
        val featured: UnifiedPlaylist? get() = playlists.firstOrNull()

        fun toListState(): CategoryPlaylistsListState =
            if (playlists.isEmpty()) {
                CategoryPlaylistsListState.Empty
            } else {
                CategoryPlaylistsListState.Success(playlists = playlists.drop(1), hasMore = nextCursor != null)
            }
    }

    private val _uiState = MutableStateFlow(CategoryPlaylistsUiState())
    val uiState: StateFlow<CategoryPlaylistsUiState> = _uiState.asStateFlow()

    private val _toastEvent = MutableSharedFlow<String>()
    val toastEvent: SharedFlow<String> = _toastEvent.asSharedFlow()

    val isFeaturedPlaying: StateFlow<Boolean> = combine(
        _uiState,
        playbackController.playSource,
        playbackController.playWhenReady
    ) { state, _, playing -> playing && isCurrentSource(state.featured) }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), false)

    private val sortCache = HashMap<PlaylistCategorySort, CachedSortPage>()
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
                    _uiState.value.category?.let(::resetAndLoad)
                }
            }
        }
        platformEnabledFlow?.let { flow ->
            viewModelScope.launch {
                flow.collect { enabled ->
                    if (!enabled) {
                        cancelLoads()
                        _uiState.update { it.copy(disabled = true) }
                    } else if (_uiState.value.disabled) {
                        _uiState.update { it.copy(disabled = false) }
                        _uiState.value.category?.let(::resetAndLoad)
                    }
                }
            }
        }
    }

    fun load(category: UnifiedPlaylistTag) {
        val current = _uiState.value
        val isSame = current.category?.id == category.id && current.category.name == category.name
        if (isSame && (sortCache.containsKey(current.selectedSort) || loadJob?.isActive == true)) return
        resetAndLoad(category)
    }

    fun selectSort(sort: PlaylistCategorySort) {
        val current = _uiState.value
        if (sort !in current.sorts || sort == current.selectedSort) return
        cancelLoads()
        val cached = sortCache[sort]
        if (cached != null) {
            showPage(sort, cached)
        } else {
            _uiState.update { it.copy(selectedSort = sort, list = CategoryPlaylistsListState.Loading) }
            loadSelectedSort()
        }
    }

    fun retry() {
        val category = _uiState.value.category ?: return
        if (_uiState.value.list is CategoryPlaylistsListState.Loading) return
        // 一个排序都没取到时整页重来，精品页签才有机会回来
        if (sortCache.isEmpty()) {
            resetAndLoad(category)
            return
        }
        _uiState.update { it.copy(list = CategoryPlaylistsListState.Loading) }
        loadSelectedSort()
    }

    fun loadMore() {
        val current = _uiState.value
        val category = current.category ?: return
        val sort = current.selectedSort
        val cached = sortCache[sort] ?: return
        val cursor = cached.nextCursor ?: return
        if (loadMoreJob?.isActive == true) return

        updateLoadedList { it.copy(isLoadingMore = true, loadMoreError = null) }
        loadMoreJob = viewModelScope.launch {
            fetchPage(category, sort, cursor).fold(
                onSuccess = { page ->
                    val playlists = (cached.playlists + page.playlists).distinctBy { it.id.canonical }
                    // 整页都是重复的就当到底，免得在列表末尾反复请求
                    val merged = CachedSortPage(playlists, page.nextCursor.takeIf { playlists.size > cached.playlists.size })
                    sortCache[sort] = merged
                    showPage(sort, merged)
                },
                onFailure = { error ->
                    updateLoadedList {
                        it.copy(isLoadingMore = false, loadMoreError = error.toUserMessage(resourceProvider))
                    }
                }
            )
        }
    }

    fun toggleFeatured() {
        if (isCurrentSource(_uiState.value.featured)) {
            playbackController.togglePlayPause()
        } else {
            playFeatured(shuffle = false)
        }
    }

    fun playFeatured(shuffle: Boolean) {
        val current = _uiState.value
        val featured = current.featured ?: return
        if (current.isFeaturedLoading) return

        _uiState.update { it.copy(isFeaturedLoading = true) }
        viewModelScope.launch {
            playlistQueueLoader.load(featured.id).fold(
                onSuccess = { queue ->
                    queue.partialError?.let { _toastEvent.emit(it.toUserMessage(resourceProvider)) }
                    val items = if (shuffle) queue.items.shuffled() else queue.items
                    playbackController.playQueue(items, 0, queue.source.name, queue.source)
                },
                onFailure = { _toastEvent.emit(it.toUserMessage(resourceProvider)) }
            )
            _uiState.update { it.copy(isFeaturedLoading = false) }
        }
    }

    private fun isCurrentSource(playlist: UnifiedPlaylist?): Boolean =
        playlist != null && playbackController.playSource.value?.playlistIdOrNull == playlist.id

    private fun resetAndLoad(category: UnifiedPlaylistTag) {
        cancelLoads()
        sortCache.clear()
        val sorts = discoverRepository.categorySorts(platform, category)
        val disabled = _uiState.value.disabled
        _uiState.value = CategoryPlaylistsUiState(
            category = category,
            sorts = sorts,
            selectedSort = sorts.firstOrNull() ?: PlaylistCategorySort.HOT,
            disabled = disabled
        )
        if (disabled) return
        loadJob = viewModelScope.launch {
            coroutineScope {
                if (PlaylistCategorySort.FEATURED in sorts) launch { prefetchFeaturedSort(category) }
                loadFirstPage(category, _uiState.value.selectedSort)
            }
        }
    }

    // 部分分类没有精品，取不到就不显示这个页签
    private suspend fun prefetchFeaturedSort(category: UnifiedPlaylistTag) {
        val page = fetchPage(category, PlaylistCategorySort.FEATURED).getOrNull()
        if (page == null || page.playlists.isEmpty()) {
            hideFeaturedSort()
        } else {
            sortCache[PlaylistCategorySort.FEATURED] = CachedSortPage(page.playlists, page.nextCursor)
        }
    }

    private fun hideFeaturedSort() {
        _uiState.update { it.copy(sorts = it.sorts - PlaylistCategorySort.FEATURED) }
    }

    private fun loadSelectedSort() {
        val current = _uiState.value
        val category = current.category ?: return
        cancelLoads()
        loadJob = viewModelScope.launch { loadFirstPage(category, current.selectedSort) }
    }

    private suspend fun loadFirstPage(category: UnifiedPlaylistTag, sort: PlaylistCategorySort) {
        fetchPage(category, sort).fold(
            onSuccess = { page ->
                // 预取没完成就点进精品，发现是空的就退回默认排序
                if (sort == PlaylistCategorySort.FEATURED && page.playlists.isEmpty()) {
                    hideFeaturedSort()
                    _uiState.value.sorts.firstOrNull()?.let(::selectSort)
                    return
                }
                val cached = CachedSortPage(page.playlists, page.nextCursor)
                sortCache[sort] = cached
                showPage(sort, cached)
            },
            onFailure = { error ->
                _uiState.update {
                    it.copy(list = CategoryPlaylistsListState.Error(error.toUserMessage(resourceProvider)))
                }
            }
        )
    }

    private suspend fun fetchPage(
        category: UnifiedPlaylistTag,
        sort: PlaylistCategorySort,
        cursor: String? = null
    ): Result<UnifiedCategoryPlaylistsPage> = runCatchingCancellable {
        val page = discoverRepository.getCategoryPlaylists(platform, category, sort, cursor).first().getOrThrow()
        page.copy(playlists = page.playlists.distinctBy { it.id.canonical })
    }

    private fun showPage(sort: PlaylistCategorySort, page: CachedSortPage) {
        _uiState.update {
            it.copy(selectedSort = sort, featured = page.featured ?: it.featured, list = page.toListState())
        }
    }

    private fun updateLoadedList(transform: (CategoryPlaylistsListState.Success) -> CategoryPlaylistsListState.Success) {
        _uiState.update { state ->
            val list = state.list as? CategoryPlaylistsListState.Success ?: return@update state
            state.copy(list = transform(list))
        }
    }

    private fun cancelLoads() {
        loadJob?.cancel()
        loadMoreJob?.cancel()
    }
}
