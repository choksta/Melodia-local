package com.lin0721.linmusic.feature.search.store

import com.lin0721.linmusic.core.localmusic.data.LocalCatalogSearchResult
import com.lin0721.linmusic.core.localmusic.data.LocalSearch
import com.lin0721.linmusic.core.localmusic.data.LocalSearchCatalog
import com.lin0721.linmusic.core.localmusic.data.PreparedLocalSearchIndex
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

private const val LOCAL_SEARCH_DEBOUNCE_MS = 120L

data class LocalSearchUiState(
    val query: String = "",
    val result: LocalCatalogSearchResult = LocalCatalogSearchResult.EMPTY,
    val isSearching: Boolean = false
)

// 托管本地曲库预归一化索引构建与防抖搜索
class LocalSearchStore(
    private val scope: CoroutineScope,
    private val dispatcher: CoroutineDispatcher = Dispatchers.Default
) {

    private val _state = MutableStateFlow(LocalSearchUiState())
    val state: StateFlow<LocalSearchUiState> = _state.asStateFlow()

    private var latestCatalog: LocalSearchCatalog? = null
    private var preparedIndex: PreparedLocalSearchIndex = LocalSearch.prepare(LocalSearchCatalog.EMPTY)
    private var indexJob: Job? = null
    private var searchJob: Job? = null

    fun updateCatalog(catalog: LocalSearchCatalog) {
        if (catalog == latestCatalog) return
        latestCatalog = catalog
        indexJob?.cancel()
        indexJob = scope.launch {
            val built = withContext(dispatcher) {
                LocalSearch.prepare(catalog)
            }
            preparedIndex = built
            val currentQuery = _state.value.query
            if (currentQuery.isNotBlank()) {
                launchSearch(query = currentQuery, debounceMs = 0L, indexOverride = built)
            }
        }
    }

    fun updateQuery(query: String) {
        if (query.isBlank()) {
            searchJob?.cancel()
            searchJob = null
            _state.value = LocalSearchUiState(
                query = query,
                result = LocalCatalogSearchResult.EMPTY,
                isSearching = false
            )
            return
        }
        val current = _state.value
        if (current.query == query && (current.isSearching || searchJob?.isActive == true || !current.result.isEmpty)) {
            return
        }
        launchSearch(query = query, debounceMs = LOCAL_SEARCH_DEBOUNCE_MS)
    }

    private fun launchSearch(
        query: String,
        debounceMs: Long,
        indexOverride: PreparedLocalSearchIndex? = null
    ) {
        searchJob?.cancel()
        _state.update { it.copy(query = query, isSearching = true) }
        val pendingIndexJob = if (indexOverride == null) indexJob else null
        searchJob = scope.launch {
            val myJob = currentCoroutineContext()[Job]
            try {
                if (debounceMs > 0L) delay(debounceMs)
                pendingIndexJob?.join()
                val targetIndex = indexOverride ?: preparedIndex
                val searchResult = withContext(dispatcher) {
                    targetIndex.search(query)
                }
                _state.update { current ->
                    if (current.query == query) {
                        current.copy(result = searchResult, isSearching = false)
                    } else {
                        current
                    }
                }
            } catch (e: CancellationException) {
                if (searchJob == null || searchJob === myJob) {
                    _state.update { current ->
                        if (current.query == query && current.isSearching) {
                            current.copy(isSearching = false)
                        } else {
                            current
                        }
                    }
                }
                throw e
            } finally {
                if (searchJob === myJob) searchJob = null
            }
        }
    }
}
