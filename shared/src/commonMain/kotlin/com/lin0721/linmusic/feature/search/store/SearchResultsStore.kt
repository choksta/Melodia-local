package com.lin0721.linmusic.feature.search.store

import com.lin0721.linmusic.core.i18n.AppI18n
import com.lin0721.linmusic.core.localmusic.data.LocalSearch
import com.lin0721.linmusic.core.model.Album
import com.lin0721.linmusic.core.model.Artist
import com.lin0721.linmusic.core.network.ResourceProvider
import com.lin0721.linmusic.core.network.toUserMessage
import com.lin0721.linmusic.core.platform.PlatformMessages
import com.lin0721.linmusic.core.platform.ExternalBrowsablePlatforms
import com.lin0721.linmusic.core.platform.TrackId
import com.lin0721.linmusic.core.platform.UnifiedTrack
import com.lin0721.linmusic.core.platform.repository.PlatformSearchRouter
import com.lin0721.linmusic.core.platform.repository.UnifiedSearchResultItem
import com.lin0721.linmusic.core.platform.repository.UnifiedSearchType
import com.lin0721.linmusic.core.platform.toDeterministicLegacyId
import com.lin0721.linmusic.core.platform.toDisplayPlaylistDetail
import com.lin0721.linmusic.core.platform.toDisplayTrack
import com.lin0721.linmusic.core.platform.usesPlatformRepository
import com.lin0721.linmusic.core.songquality.SongQualityCache
import com.lin0721.linmusic.core.source.ExternalTrack
import com.lin0721.linmusic.core.source.MusicPlatform
import com.lin0721.linmusic.core.source.PlatformSearchProvider
import com.lin0721.linmusic.feature.search.data.SearchRepository
import com.lin0721.linmusic.feature.search.domain.SearchResultItem
import com.lin0721.linmusic.feature.search.domain.SearchType
import com.lin0721.linmusic.feature.search.ui.ExternalSearchUiState
import com.lin0721.linmusic.feature.search.ui.PlatformSearchType
import com.lin0721.linmusic.feature.search.ui.SearchResultsUiState
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.firstOrNull
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

private const val PAGE_SIZE = 30
private const val RESULTS_CACHE_CAPACITY = 30
private const val RESULTS_CACHE_TTL_MS = 120_000L
private const val MAX_UNIFIED_TRACKS = 500
private const val EXTERNAL_TAB_KEY = "EXTERNAL"

private data class ResultsCacheKey(
    val platform: MusicPlatform,
    val tabKey: String,
    val normalizedQuery: String
)

private data class TimedCachedResult(
    val value: CachedSearchResult,
    val savedAtMs: Long
)

private sealed interface CachedSearchResult {
    data class Standard(
        val state: SearchResultsUiState,
        val nextOffset: Int
    ) : CachedSearchResult

    data class Platform(
        val state: SearchResultsUiState,
        val nextPage: Int,
        val unifiedTracks: Map<Long, UnifiedTrack>
    ) : CachedSearchResult

    data class External(
        val state: ExternalSearchUiState,
        val nextOffset: Int
    ) : CachedSearchResult
}

internal val ALL_EXTERNAL_PLATFORMS = listOf(
    MusicPlatform.KUGOU,
    MusicPlatform.KUWO,
    MusicPlatform.QQ,
    MusicPlatform.LX
)

// 托管各平台与分类 Tab 的搜索结果、分页状态、按 (Platform, Tab) 隔离的任务及 LRU 结果缓存
class SearchResultsStore(
    private val scope: CoroutineScope,
    private val repository: SearchRepository,
    private val resourceProvider: ResourceProvider,
    private val searchProviders: List<PlatformSearchProvider>,
    private val songQualityCache: SongQualityCache?,
    private val platformSearchRouter: PlatformSearchRouter?,
    private val enabledPlatforms: StateFlow<Set<MusicPlatform>>,
    private val clockMs: () -> Long = { System.currentTimeMillis() }
) {

    private val _committedQuery = MutableStateFlow("")
    val committedQuery: StateFlow<String> = _committedQuery.asStateFlow()

    // 每次新关键词提交自增，供双端 UI 自动重置列表滚动位置回顶部
    private val _searchSessionId = MutableStateFlow(0L)
    val searchSessionId: StateFlow<Long> = _searchSessionId.asStateFlow()

    private val _unifiedTracks = MutableStateFlow<Map<Long, UnifiedTrack>>(emptyMap())
    val unifiedTracks: StateFlow<Map<Long, UnifiedTrack>> = _unifiedTracks.asStateFlow()

    private val _selectedType = MutableStateFlow(SearchType.SONG)
    val selectedType: StateFlow<SearchType> = _selectedType.asStateFlow()

    private val _resultsByType: Map<SearchType, MutableStateFlow<SearchResultsUiState>> =
        SearchType.entries.associateWith { MutableStateFlow(SearchResultsUiState.Idle) }
    val resultsByType: Map<SearchType, StateFlow<SearchResultsUiState>> = _resultsByType

    private val _platformSelectedTypes: Map<MusicPlatform, MutableStateFlow<PlatformSearchType>> =
        ExternalBrowsablePlatforms.associateWith { MutableStateFlow(PlatformSearchType.SONG) }

    private val _platformResultsByType: Map<MusicPlatform, Map<PlatformSearchType, MutableStateFlow<SearchResultsUiState>>> =
        ExternalBrowsablePlatforms.associateWith {
            PlatformSearchType.entries.associateWith { MutableStateFlow(SearchResultsUiState.Idle) }
        }

    private val _externalResults: Map<MusicPlatform, MutableStateFlow<ExternalSearchUiState>> =
        ALL_EXTERNAL_PLATFORMS.associateWith { MutableStateFlow(ExternalSearchUiState.Idle) }
    val externalResults: Map<MusicPlatform, StateFlow<ExternalSearchUiState>> = _externalResults

    private val offsetByType = mutableMapOf<SearchType, Int>()
    private val platformNextPageByType = mutableMapOf<MusicPlatform, MutableMap<PlatformSearchType, Int>>()
    private val externalOffset = mutableMapOf<MusicPlatform, Int>()

    private val neteaseJobs = mutableMapOf<SearchType, Job>()
    private val platformJobs = mutableMapOf<MusicPlatform, MutableMap<PlatformSearchType, Job>>()
    private val externalJobs = mutableMapOf<MusicPlatform, Job>()

    private val cacheMutex = Mutex()
    private val resultsCache = LinkedHashMap<ResultsCacheKey, TimedCachedResult>()

    private fun isNativeActive(platform: MusicPlatform): Boolean =
        platform.usesPlatformRepository && platform in enabledPlatforms.value && platformSearchRouter != null

    fun selectedTypeOf(platform: MusicPlatform): StateFlow<PlatformSearchType> =
        _platformSelectedTypes.getValue(platform)

    fun resultsByTypeOf(platform: MusicPlatform): Map<PlatformSearchType, StateFlow<SearchResultsUiState>> =
        _platformResultsByType.getValue(platform)

    fun putUnifiedTracks(additions: Map<Long, UnifiedTrack>) {
        if (additions.isEmpty()) return
        _unifiedTracks.update { current ->
            val next = LinkedHashMap<Long, UnifiedTrack>(current.size + additions.size)
            current.forEach { (k, v) ->
                if (k !in additions) next[k] = v
            }
            next.putAll(additions)
            while (next.size > MAX_UNIFIED_TRACKS) {
                val oldestKey = next.keys.firstOrNull() ?: break
                next.remove(oldestKey)
            }
            next
        }
    }

    fun submitSearch(rawKeyword: String, activePlatform: MusicPlatform) {
        val keyword = rawKeyword.trim()
        if (keyword.isEmpty()) return

        // 先自增会话编号再取消旧任务，防止旧协程取消回调把新会话重置为 Idle
        _searchSessionId.update { it + 1L }
        cancelAllJobs()
        _committedQuery.value = keyword
        _unifiedTracks.value = emptyMap()

        _resultsByType.values.forEach { it.value = SearchResultsUiState.Idle }
        _platformResultsByType.values.forEach { byType -> byType.values.forEach { it.value = SearchResultsUiState.Idle } }
        _externalResults.values.forEach { it.value = ExternalSearchUiState.Idle }
        offsetByType.clear()
        platformNextPageByType.clear()
        externalOffset.clear()

        when {
            activePlatform == MusicPlatform.NETEASE -> {
                launchNeteaseSearch(keyword, _selectedType.value, isLoadMore = false, bypassCache = false)
            }
            isNativeActive(activePlatform) -> {
                val type = _platformSelectedTypes.getValue(activePlatform).value
                launchPlatformSearch(activePlatform, keyword, type, isLoadMore = false, bypassCache = false)
            }
            else -> {
                searchExternal(keyword, activePlatform, isLoadMore = false, bypassCache = false)
            }
        }
    }

    fun onPlatformSelected(platform: MusicPlatform) {
        val query = _committedQuery.value
        if (query.isBlank()) return
        when {
            platform == MusicPlatform.NETEASE -> {
                val type = _selectedType.value
                if (_resultsByType.getValue(type).value is SearchResultsUiState.Idle) {
                    launchNeteaseSearch(query, type, isLoadMore = false, bypassCache = false)
                }
            }
            isNativeActive(platform) -> {
                val type = _platformSelectedTypes.getValue(platform).value
                if (_platformResultsByType.getValue(platform).getValue(type).value is SearchResultsUiState.Idle) {
                    launchPlatformSearch(platform, query, type, isLoadMore = false, bypassCache = false)
                }
            }
            else -> {
                if (_externalResults[platform]?.value is ExternalSearchUiState.Idle) {
                    searchExternal(query, platform, isLoadMore = false, bypassCache = false)
                }
            }
        }
    }

    fun selectType(type: SearchType) {
        if (_selectedType.value == type) return
        _selectedType.value = type
        val query = _committedQuery.value
        if (query.isNotBlank() && _resultsByType.getValue(type).value is SearchResultsUiState.Idle) {
            launchNeteaseSearch(query, type, isLoadMore = false, bypassCache = false)
        }
    }

    fun selectPlatformType(platform: MusicPlatform, type: PlatformSearchType) {
        val selectedFlow = _platformSelectedTypes[platform] ?: return
        if (selectedFlow.value == type) return
        selectedFlow.value = type
        val query = _committedQuery.value
        if (query.isNotBlank() && isNativeActive(platform) &&
            _platformResultsByType.getValue(platform).getValue(type).value is SearchResultsUiState.Idle
        ) {
            launchPlatformSearch(platform, query, type, isLoadMore = false, bypassCache = false)
        }
    }

    fun retrySearch(activePlatform: MusicPlatform) {
        val keyword = _committedQuery.value
        if (keyword.isBlank()) return
        when {
            isNativeActive(activePlatform) -> {
                val type = _platformSelectedTypes.getValue(activePlatform).value
                launchPlatformSearch(activePlatform, keyword, type, isLoadMore = false, bypassCache = true)
            }
            activePlatform == MusicPlatform.NETEASE -> {
                launchNeteaseSearch(keyword, _selectedType.value, isLoadMore = false, bypassCache = true)
            }
            else -> {
                searchExternal(keyword, activePlatform, isLoadMore = false, bypassCache = true)
            }
        }
    }

    fun retryExternal(platform: MusicPlatform) {
        val keyword = _committedQuery.value
        if (keyword.isBlank()) return
        searchExternal(keyword, platform, isLoadMore = false, bypassCache = true)
    }

    fun loadMore(activePlatform: MusicPlatform) {
        val keyword = _committedQuery.value
        if (keyword.isBlank()) return
        if (isNativeActive(activePlatform)) {
            loadMorePlatform(activePlatform)
            return
        }
        val type = _selectedType.value
        val current = _resultsByType.getValue(type).value
        if (current !is SearchResultsUiState.Success || current.isLoadingMore || !current.hasMore) return
        launchNeteaseSearch(keyword, type, isLoadMore = true, bypassCache = false)
    }

    fun loadMorePlatform(platform: MusicPlatform) {
        val keyword = _committedQuery.value
        if (keyword.isBlank() || !isNativeActive(platform)) return
        val type = _platformSelectedTypes.getValue(platform).value
        val current = _platformResultsByType.getValue(platform).getValue(type).value
        if (current !is SearchResultsUiState.Success || current.isLoadingMore || !current.hasMore) return
        launchPlatformSearch(platform, keyword, type, isLoadMore = true, bypassCache = false)
    }

    fun loadMoreExternal(platform: MusicPlatform) {
        val query = _committedQuery.value
        if (query.isNotBlank()) {
            searchExternal(query, platform, isLoadMore = true, bypassCache = false)
        }
    }

    fun searchExternal(
        rawKeyword: String,
        platform: MusicPlatform,
        isLoadMore: Boolean,
        bypassCache: Boolean = false
    ) {
        val keyword = rawKeyword.trim()
        if (keyword.isEmpty()) return

        if (isNativeActive(platform)) {
            val type = _platformSelectedTypes.getValue(platform).value
            launchPlatformSearch(platform, keyword, type, isLoadMore = isLoadMore, bypassCache = bypassCache)
            return
        }
        val stateFlow = _externalResults[platform] ?: return
        val canTryQqRouter = platform == MusicPlatform.QQ && platformSearchRouter != null
        val provider = searchProviders.find { it.platform == platform }
        if (!canTryQqRouter && provider == null) {
            stateFlow.value = ExternalSearchUiState.Error(AppI18n.current.search.externalServiceNotFound)
            return
        }

        val effectiveBypass = bypassCache || stateFlow.value is ExternalSearchUiState.Error
        if (isLoadMore) {
            val curr = stateFlow.value
            if (curr !is ExternalSearchUiState.Success || curr.isLoadingMore || !curr.hasMore) return
            stateFlow.value = curr.copy(isLoadingMore = true, loadMoreError = null)
        }

        externalJobs[platform]?.cancel()
        val sessionId = _searchSessionId.value
        val job = scope.launch {
            val myJob = currentCoroutineContext()[Job]
            try {
                if (!isLoadMore && !effectiveBypass) {
                    val cached = getCached(ResultsCacheKey(platform, EXTERNAL_TAB_KEY, normalizeQuery(keyword)))
                        as? CachedSearchResult.External
                    if (cached != null) {
                        if (sessionId != _searchSessionId.value) return@launch
                        externalOffset[platform] = cached.nextOffset
                        stateFlow.value = cached.state
                        return@launch
                    }
                }

                if (!isLoadMore) {
                    stateFlow.value = ExternalSearchUiState.Loading
                    externalOffset[platform] = 0
                }

                val useQqPlatformRouter = canTryQqRouter && platformSearchRouter.isPlatformAvailable(MusicPlatform.QQ)
                if (!useQqPlatformRouter && provider == null) {
                    stateFlow.value = ExternalSearchUiState.Error(AppI18n.current.search.externalServiceNotFound)
                    return@launch
                }

                val offset = if (isLoadMore) externalOffset[platform] ?: 0 else 0
                val fetchedCount: Int
                val hasMore: Boolean
                val tracks: List<ExternalTrack>
                if (useQqPlatformRouter) {
                    val pageResult = platformSearchRouter.search(
                        platform = MusicPlatform.QQ,
                        keyword = keyword,
                        type = UnifiedSearchType.SONG,
                        offset = offset,
                        limit = PAGE_SIZE
                    ).firstOrNull()?.getOrThrow()
                    if (sessionId != _searchSessionId.value) return@launch
                    if (pageResult == null) {
                        resetCancelledExternalState(stateFlow, isLoadMore)
                        return@launch
                    }
                    val qqUnifiedTracks = pageResult.items
                        .filterIsInstance<UnifiedSearchResultItem.SongItem>()
                        .map { it.track }
                    if (qqUnifiedTracks.isNotEmpty()) {
                        val additions = LinkedHashMap<Long, UnifiedTrack>(qqUnifiedTracks.size)
                        qqUnifiedTracks.forEach { additions[it.id.toDeterministicLegacyId()] = it }
                        putUnifiedTracks(additions)
                    }
                    tracks = qqUnifiedTracks.map { it.toExternalTrack() }
                    fetchedCount = pageResult.rawFetchedCount.coerceAtLeast(tracks.size)
                    hasMore = pageResult.hasMore && fetchedCount > 0
                } else {
                    val providerTracks = provider!!.search(keyword, offset, PAGE_SIZE)
                    if (sessionId != _searchSessionId.value) return@launch
                    tracks = providerTracks
                    fetchedCount = providerTracks.size
                    hasMore = providerTracks.isNotEmpty() && providerTracks.size >= PAGE_SIZE
                }

                // QQ 平台仓库按页码 (offset / PAGE_SIZE + 1) 换算，需按整页步长推进避免少于 PAGE_SIZE 时重复请求同页
                val nextOffset = if (useQqPlatformRouter) offset + PAGE_SIZE else offset + fetchedCount
                externalOffset[platform] = nextOffset

                val existing = if (isLoadMore) {
                    (stateFlow.value as? ExternalSearchUiState.Success)?.tracks.orEmpty()
                } else {
                    emptyList()
                }
                val currentList = mergeAndRankExternalTracks(existing, tracks, keyword, isLoadMore)

                val newState = if (currentList.isEmpty()) {
                    ExternalSearchUiState.Empty
                } else {
                    ExternalSearchUiState.Success(
                        tracks = currentList,
                        hasMore = hasMore,
                        isLoadingMore = false
                    )
                }
                stateFlow.value = newState
                if (!isLoadMore) {
                    putCached(
                        ResultsCacheKey(platform, EXTERNAL_TAB_KEY, normalizeQuery(keyword)),
                        CachedSearchResult.External(newState, nextOffset)
                    )
                }
            } catch (e: CancellationException) {
                if (sessionId == _searchSessionId.value &&
                    (externalJobs[platform] == null || externalJobs[platform] === myJob)
                ) {
                    resetCancelledExternalState(stateFlow, isLoadMore)
                }
                throw e
            } catch (e: Exception) {
                if (sessionId != _searchSessionId.value) return@launch
                val current = stateFlow.value
                if (isLoadMore && current is ExternalSearchUiState.Success) {
                    stateFlow.value = current.copy(
                        isLoadingMore = false,
                        loadMoreError = e.toUserMessage(resourceProvider)
                    )
                } else {
                    stateFlow.value = ExternalSearchUiState.Error(e.toUserMessage(resourceProvider))
                }
            } finally {
                if (externalJobs[platform] === myJob) externalJobs.remove(platform)
            }
        }
        externalJobs[platform] = job
    }

    fun clearPlatformState(platform: MusicPlatform) {
        platformJobs.remove(platform)?.values?.forEach { it.cancel() }
        platformNextPageByType.remove(platform)
        _platformResultsByType[platform]?.values?.forEach { it.value = SearchResultsUiState.Idle }
        _unifiedTracks.update { current -> current.filterValues { it.platform != platform } }
        scope.launch { clearCacheForPlatform(platform) }
    }

    fun clearCache() {
        scope.launch {
            cacheMutex.withLock { resultsCache.clear() }
        }
    }

    fun resetAll() {
        cancelAllJobs()
        _committedQuery.value = ""
        offsetByType.clear()
        platformNextPageByType.clear()
        externalOffset.clear()
        _unifiedTracks.value = emptyMap()
        _resultsByType.values.forEach { it.value = SearchResultsUiState.Idle }
        _platformResultsByType.values.forEach { byType -> byType.values.forEach { it.value = SearchResultsUiState.Idle } }
        _externalResults.values.forEach { it.value = ExternalSearchUiState.Idle }
    }

    private fun cancelAllJobs() {
        neteaseJobs.values.forEach { it.cancel() }
        neteaseJobs.clear()
        platformJobs.values.forEach { jobs -> jobs.values.forEach { it.cancel() } }
        platformJobs.clear()
        externalJobs.values.forEach { it.cancel() }
        externalJobs.clear()
    }

    private fun launchNeteaseSearch(
        keyword: String,
        type: SearchType,
        isLoadMore: Boolean,
        bypassCache: Boolean
    ) {
        val stateFlow = _resultsByType.getValue(type)
        if (isLoadMore) {
            val current = stateFlow.value
            if (current !is SearchResultsUiState.Success || current.isLoadingMore || !current.hasMore) return
            stateFlow.value = current.copy(isLoadingMore = true, loadMoreError = null)
        }

        neteaseJobs[type]?.cancel()
        val sessionId = _searchSessionId.value
        val job = scope.launch {
            val myJob = currentCoroutineContext()[Job]
            try {
                if (!isLoadMore && !bypassCache) {
                    val cached = getCached(ResultsCacheKey(MusicPlatform.NETEASE, type.name, normalizeQuery(keyword)))
                        as? CachedSearchResult.Standard
                    if (cached != null) {
                        if (sessionId != _searchSessionId.value) return@launch
                        offsetByType[type] = cached.nextOffset
                        stateFlow.value = cached.state
                        return@launch
                    }
                }

                if (!isLoadMore) {
                    offsetByType[type] = 0
                    stateFlow.value = SearchResultsUiState.Loading
                }

                val offset = if (isLoadMore) offsetByType[type] ?: 0 else 0
                val result = repository.search(keyword, type, offset = offset).firstOrNull()
                if (sessionId != _searchSessionId.value) return@launch
                if (result == null) {
                    resetCancelledStandardState(stateFlow, isLoadMore)
                    return@launch
                }

                result.onSuccess { page ->
                    val nextOffset = offset + page.rawFetchedCount
                    offsetByType[type] = nextOffset
                    val newTracks = page.items.mapNotNull { item ->
                        when (item) {
                            is SearchResultItem.SongItem -> item.track
                            is SearchResultItem.LyricItem -> item.track
                            else -> null
                        }
                    }
                    if (newTracks.isNotEmpty()) songQualityCache?.prefetch(newTracks)
                    val currentItems = if (isLoadMore) {
                        val existing = (stateFlow.value as? SearchResultsUiState.Success)?.items.orEmpty()
                        val existingKeys = existing.mapTo(hashSetOf()) { it.stableKey }
                        existing + page.items.filter { it.stableKey !in existingKeys }
                    } else {
                        page.items.distinctBy { it.stableKey }
                    }

                    val newState = if (currentItems.isEmpty()) {
                        SearchResultsUiState.Empty
                    } else {
                        SearchResultsUiState.Success(
                            items = currentItems,
                            totalCount = page.totalCount,
                            hasMore = page.hasMore && page.items.isNotEmpty(),
                            isLoadingMore = false
                        )
                    }
                    stateFlow.value = newState
                    if (!isLoadMore) {
                        putCached(
                            ResultsCacheKey(MusicPlatform.NETEASE, type.name, normalizeQuery(keyword)),
                            CachedSearchResult.Standard(newState, nextOffset)
                        )
                    }
                }.onFailure { error ->
                    val current = stateFlow.value
                    if (isLoadMore && current is SearchResultsUiState.Success) {
                        stateFlow.value = current.copy(
                            isLoadingMore = false,
                            loadMoreError = error.toUserMessage(resourceProvider)
                        )
                    } else {
                        stateFlow.value = SearchResultsUiState.Error(error.toUserMessage(resourceProvider))
                    }
                }
            } catch (e: CancellationException) {
                if (sessionId == _searchSessionId.value &&
                    (neteaseJobs[type] == null || neteaseJobs[type] === myJob)
                ) {
                    resetCancelledStandardState(stateFlow, isLoadMore)
                }
                throw e
            } catch (e: Exception) {
                if (sessionId != _searchSessionId.value) return@launch
                val current = stateFlow.value
                if (isLoadMore && current is SearchResultsUiState.Success) {
                    stateFlow.value = current.copy(
                        isLoadingMore = false,
                        loadMoreError = e.toUserMessage(resourceProvider)
                    )
                } else {
                    stateFlow.value = SearchResultsUiState.Error(e.toUserMessage(resourceProvider))
                }
            } finally {
                if (neteaseJobs[type] === myJob) neteaseJobs.remove(type)
            }
        }
        neteaseJobs[type] = job
    }

    private fun launchPlatformSearch(
        platform: MusicPlatform,
        keyword: String,
        type: PlatformSearchType,
        isLoadMore: Boolean,
        bypassCache: Boolean
    ) {
        val router = platformSearchRouter ?: return
        val stateFlow = _platformResultsByType[platform]?.getValue(type) ?: return
        if (platform !in enabledPlatforms.value) {
            stateFlow.value = SearchResultsUiState.Error(PlatformMessages.searchDisabledError(platform))
            return
        }
        if (isLoadMore) {
            val current = stateFlow.value
            if (current !is SearchResultsUiState.Success || current.isLoadingMore || !current.hasMore) return
            stateFlow.value = current.copy(isLoadingMore = true, loadMoreError = null)
        }

        val jobs = platformJobs.getOrPut(platform) { mutableMapOf() }
        val nextPages = platformNextPageByType.getOrPut(platform) { mutableMapOf() }
        jobs[type]?.cancel()
        val sessionId = _searchSessionId.value
        val job = scope.launch {
            val myJob = currentCoroutineContext()[Job]
            try {
                if (!isLoadMore && !bypassCache) {
                    val cached = getCached(ResultsCacheKey(platform, type.name, normalizeQuery(keyword)))
                        as? CachedSearchResult.Platform
                    if (cached != null) {
                        if (sessionId != _searchSessionId.value) return@launch
                        putUnifiedTracks(cached.unifiedTracks)
                        nextPages[type] = cached.nextPage
                        stateFlow.value = cached.state
                        return@launch
                    }
                }

                if (!isLoadMore) {
                    nextPages[type] = 1
                    stateFlow.value = SearchResultsUiState.Loading
                }

                // 使用显式 1-based 页码换算 offset，避免单页不足 pageSize 时页码回退死循环
                val pageNumber = if (isLoadMore) nextPages[type] ?: 1 else 1
                val offset = (pageNumber - 1) * PAGE_SIZE
                val result = router.search(
                    platform,
                    keyword,
                    type.unifiedType,
                    offset = offset,
                    limit = PAGE_SIZE
                ).firstOrNull()
                if (sessionId != _searchSessionId.value) return@launch
                if (result == null) {
                    resetCancelledStandardState(stateFlow, isLoadMore)
                    return@launch
                }

                result.onSuccess { page ->
                    val nextPage = pageNumber + 1
                    nextPages[type] = nextPage
                    val platformTracks = page.items.mapNotNull { item ->
                        when (item) {
                            is UnifiedSearchResultItem.SongItem -> item.track
                            is UnifiedSearchResultItem.LyricItem -> item.track
                            else -> null
                        }
                    }
                    if (platformTracks.isNotEmpty()) {
                        songQualityCache?.prefetchTracks(platform, platformTracks)
                    }
                    val (mappedItems, newEntityIds, unifiedAdditions) = mapUnifiedSearchItems(page.items)
                    if (unifiedAdditions.isNotEmpty()) putUnifiedTracks(unifiedAdditions)
                    val newTrackIds = unifiedAdditions.mapValues { it.value.id }

                    val previous = if (isLoadMore) stateFlow.value as? SearchResultsUiState.Success else null
                    val currentItems = if (previous != null) {
                        val existingKeys = previous.items.mapTo(hashSetOf()) { it.stableKey }
                        previous.items + mappedItems.filter { it.stableKey !in existingKeys }
                    } else {
                        mappedItems.distinctBy { it.stableKey }
                    }
                    val mergedEntityIds = if (previous != null) previous.entityIds + newEntityIds else newEntityIds
                    val mergedTrackIds = if (previous != null) previous.trackIdByLegacyId + newTrackIds else newTrackIds

                    val newState = if (currentItems.isEmpty()) {
                        SearchResultsUiState.Empty
                    } else {
                        SearchResultsUiState.Success(
                            items = currentItems,
                            totalCount = page.totalCount,
                            hasMore = page.hasMore && mappedItems.isNotEmpty(),
                            isLoadingMore = false,
                            entityIds = mergedEntityIds,
                            trackIdByLegacyId = mergedTrackIds
                        )
                    }
                    stateFlow.value = newState
                    if (!isLoadMore) {
                        putCached(
                            ResultsCacheKey(platform, type.name, normalizeQuery(keyword)),
                            CachedSearchResult.Platform(newState, nextPage, unifiedAdditions)
                        )
                    }
                }.onFailure { error ->
                    val current = stateFlow.value
                    if (isLoadMore && current is SearchResultsUiState.Success) {
                        stateFlow.value = current.copy(
                            isLoadingMore = false,
                            loadMoreError = error.toUserMessage(resourceProvider)
                        )
                    } else {
                        stateFlow.value = SearchResultsUiState.Error(error.toUserMessage(resourceProvider))
                    }
                }
            } catch (e: CancellationException) {
                if (sessionId == _searchSessionId.value &&
                    (jobs[type] == null || jobs[type] === myJob)
                ) {
                    resetCancelledStandardState(stateFlow, isLoadMore)
                }
                throw e
            } catch (e: Exception) {
                if (sessionId != _searchSessionId.value) return@launch
                val current = stateFlow.value
                if (isLoadMore && current is SearchResultsUiState.Success) {
                    stateFlow.value = current.copy(
                        isLoadingMore = false,
                        loadMoreError = e.toUserMessage(resourceProvider)
                    )
                } else {
                    stateFlow.value = SearchResultsUiState.Error(e.toUserMessage(resourceProvider))
                }
            } finally {
                if (jobs[type] === myJob) jobs.remove(type)
            }
        }
        jobs[type] = job
    }

    private fun resetCancelledStandardState(
        stateFlow: MutableStateFlow<SearchResultsUiState>,
        isLoadMore: Boolean
    ) {
        if (isLoadMore) {
            stateFlow.update { state ->
                if (state is SearchResultsUiState.Success && state.isLoadingMore) {
                    state.copy(isLoadingMore = false)
                } else {
                    state
                }
            }
        } else {
            stateFlow.update { state ->
                if (state is SearchResultsUiState.Loading) SearchResultsUiState.Idle else state
            }
        }
    }

    private fun resetCancelledExternalState(
        stateFlow: MutableStateFlow<ExternalSearchUiState>,
        isLoadMore: Boolean
    ) {
        if (isLoadMore) {
            stateFlow.update { state ->
                if (state is ExternalSearchUiState.Success && state.isLoadingMore) {
                    state.copy(isLoadingMore = false)
                } else {
                    state
                }
            }
        } else {
            stateFlow.update { state ->
                if (state is ExternalSearchUiState.Loading) ExternalSearchUiState.Idle else state
            }
        }
    }

    private fun mergeAndRankExternalTracks(
        existing: List<ExternalTrack>,
        incoming: List<ExternalTrack>,
        keyword: String,
        isLoadMore: Boolean
    ): List<ExternalTrack> {
        val seenIds = HashSet<String>(existing.size + incoming.size)
        val seenSignatures = HashSet<String>(existing.size + incoming.size)
        existing.forEach { track ->
            seenIds.add(track.id)
            externalSignature(track)?.let(seenSignatures::add)
        }
        val accepted = ArrayList<ExternalTrack>(incoming.size)
        for (track in incoming) {
            if (!seenIds.add(track.id)) continue
            val sig = externalSignature(track)
            if (sig != null && !seenSignatures.add(sig)) continue
            accepted.add(track)
        }

        val normalizedQuery = LocalSearch.normalize(keyword)
        val rankedNew = if (normalizedQuery.isEmpty() || accepted.size <= 1) {
            accepted
        } else {
            accepted.sortedBy { externalRelevanceRank(it, normalizedQuery) }
        }
        return if (isLoadMore) existing + rankedNew else rankedNew
    }

    private fun UnifiedTrack.toExternalTrack(): ExternalTrack = ExternalTrack(
        id = id.rawId,
        name = name,
        artists = artistNames.ifBlank { artists.joinToString(" / ") { it.name } },
        artistList = artists.map { it.name }.filter { it.isNotBlank() },
        albumName = album?.name.orEmpty(),
        durationMs = durationMs,
        coverUrl = coverUrl,
        platform = id.platform,
        qqSongId = qqSongId
    )

    private fun externalSignature(track: ExternalTrack): String? {
        val normName = LocalSearch.normalize(track.name)
        val normArtists = LocalSearch.normalize(track.artists)
        if (normName.isEmpty() && normArtists.isEmpty()) return null
        return "$normName|$normArtists"
    }

    private fun externalRelevanceRank(track: ExternalTrack, normalizedQuery: String): Int {
        val normTitle = LocalSearch.normalize(track.name)
        return when {
            normTitle == normalizedQuery -> 0
            normTitle.startsWith(normalizedQuery) -> 1
            else -> 2
        }
    }

    private fun mapUnifiedSearchItems(
        items: List<UnifiedSearchResultItem>
    ): Triple<List<SearchResultItem>, Map<String, String>, Map<Long, UnifiedTrack>> {
        val mapped = ArrayList<SearchResultItem>(items.size)
        val entityIds = LinkedHashMap<String, String>(items.size)
        val unifiedAdditions = LinkedHashMap<Long, UnifiedTrack>()
        for (item in items) {
            when (item) {
                is UnifiedSearchResultItem.SongItem -> {
                    val track = item.track.toDisplayTrack()
                    unifiedAdditions[track.id] = item.track
                    val res = SearchResultItem.SongItem(track)
                    mapped.add(res)
                    entityIds[res.stableKey] = item.track.id.canonical
                }
                is UnifiedSearchResultItem.LyricItem -> {
                    val track = item.track.toDisplayTrack()
                    unifiedAdditions[track.id] = item.track
                    val res = SearchResultItem.LyricItem(
                        track = track,
                        matchedLyric = item.matchedLyric,
                        highlightText = item.highlightText
                    )
                    mapped.add(res)
                    entityIds[res.stableKey] = item.track.id.canonical
                }
                is UnifiedSearchResultItem.AlbumItem -> {
                    val album = Album(
                        id = item.album.id?.toDeterministicLegacyId() ?: 0L,
                        name = item.album.name,
                        picUrl = item.album.coverUrl,
                        artists = item.album.artists.map { a ->
                            Artist(
                                id = a.id?.toDeterministicLegacyId() ?: 0L,
                                name = a.name,
                                picUrl = a.picUrl,
                                img1v1Url = a.avatarUrl
                            )
                        },
                        publishTime = item.album.publishTimeMs
                    )
                    val res = SearchResultItem.AlbumItem(album)
                    mapped.add(res)
                    item.album.id?.let { entityIds[res.stableKey] = it.canonical }
                    item.album.artists.forEach { a ->
                        a.id?.let { aid -> entityIds["artist_${aid.toDeterministicLegacyId()}"] = aid.canonical }
                    }
                }
                is UnifiedSearchResultItem.ArtistItem -> {
                    val artist = Artist(
                        id = item.artist.id?.toDeterministicLegacyId() ?: 0L,
                        name = item.artist.name,
                        picUrl = item.artist.picUrl.ifBlank { item.artist.avatarUrl },
                        img1v1Url = item.artist.avatarUrl.ifBlank { item.artist.picUrl }
                    )
                    val res = SearchResultItem.ArtistItem(artist)
                    mapped.add(res)
                    item.artist.id?.let { entityIds[res.stableKey] = it.canonical }
                }
                is UnifiedSearchResultItem.PlaylistItem -> {
                    val playlist = item.playlist.toDisplayPlaylistDetail()
                    val res = SearchResultItem.PlaylistItem(playlist)
                    mapped.add(res)
                    entityIds[res.stableKey] = item.playlist.id.canonical
                }
                is UnifiedSearchResultItem.RadioItem -> mapped.add(SearchResultItem.RadioItem(item.radio))
                is UnifiedSearchResultItem.ProgramItem -> mapped.add(SearchResultItem.ProgramItem(item.program))
            }
        }
        return Triple(mapped, entityIds, unifiedAdditions)
    }

    private fun normalizeQuery(raw: String): String = raw.trim().lowercase()

    private suspend fun clearCacheForPlatform(platform: MusicPlatform) {
        cacheMutex.withLock {
            resultsCache.keys.removeAll { it.platform == platform }
        }
    }

    private suspend fun getCached(key: ResultsCacheKey): CachedSearchResult? =
        cacheMutex.withLock {
            val cached = resultsCache.remove(key) ?: return@withLock null
            if (clockMs() - cached.savedAtMs > RESULTS_CACHE_TTL_MS) {
                return@withLock null
            }
            resultsCache[key] = cached
            cached.value
        }

    private suspend fun putCached(key: ResultsCacheKey, entry: CachedSearchResult) {
        val now = clockMs()
        cacheMutex.withLock {
            resultsCache.remove(key)
            while (resultsCache.size >= RESULTS_CACHE_CAPACITY) {
                val oldestKey = resultsCache.keys.firstOrNull() ?: break
                resultsCache.remove(oldestKey)
            }
            resultsCache[key] = TimedCachedResult(value = entry, savedAtMs = now)
        }
    }
}
