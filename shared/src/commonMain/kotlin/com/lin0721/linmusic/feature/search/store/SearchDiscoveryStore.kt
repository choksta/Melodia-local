package com.lin0721.linmusic.feature.search.store

import com.lin0721.linmusic.core.i18n.AppI18n
import com.lin0721.linmusic.core.model.Track
import com.lin0721.linmusic.core.network.ResourceProvider
import com.lin0721.linmusic.core.network.toUserMessage
import com.lin0721.linmusic.core.platform.ExternalBrowsablePlatforms
import com.lin0721.linmusic.core.platform.repository.PlatformSearchRouter
import com.lin0721.linmusic.core.platform.usesPlatformRepository
import com.lin0721.linmusic.core.preferences.SettingsPreferences
import com.lin0721.linmusic.core.songquality.SongQualityCache
import com.lin0721.linmusic.core.source.MusicPlatform
import com.lin0721.linmusic.feature.search.data.SearchRepository
import com.lin0721.linmusic.feature.search.domain.HotSearch
import com.lin0721.linmusic.feature.search.domain.HotSearchBoard
import com.lin0721.linmusic.feature.search.domain.SearchResultItem
import com.lin0721.linmusic.feature.search.domain.SearchType
import com.lin0721.linmusic.feature.search.ui.DiscoveryUiState
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.firstOrNull
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.launch

// 托管网易云与酷狗发现页状态（推荐词、热搜、歌单分类、头图歌曲）及设置响应
class SearchDiscoveryStore(
    private val scope: CoroutineScope,
    private val repository: SearchRepository,
    private val resourceProvider: ResourceProvider,
    private val settingsPreferences: SettingsPreferences?,
    private val platformSearchRouter: PlatformSearchRouter?,
    private val songQualityCache: SongQualityCache?,
    private val enabledPlatforms: StateFlow<Set<MusicPlatform>>,
    private val selectedPlatform: StateFlow<MusicPlatform>,
    private val onToast: suspend (String) -> Unit
) {

    private val _discoveryState = MutableStateFlow<DiscoveryUiState>(DiscoveryUiState.Loading)
    val discoveryState: StateFlow<DiscoveryUiState> = _discoveryState.asStateFlow()

    private val _platformDiscoveryStates: Map<MusicPlatform, MutableStateFlow<DiscoveryUiState>> =
        ExternalBrowsablePlatforms.associateWith { MutableStateFlow(DiscoveryUiState.Loading) }

    private val _featuredTrack = MutableStateFlow<Track?>(null)
    val featuredTrack: StateFlow<Track?> = _featuredTrack.asStateFlow()

    private var discoveryJob: Job? = null
    private val platformDiscoveryJobs = mutableMapOf<MusicPlatform, Job>()
    private val platformDiscoveryLoadedForHot = mutableMapOf<MusicPlatform, Boolean>()

    private var keywordEnabled = true
    private var hotSearchEnabled = true
    private var playlistTagsEnabled = true

    fun discoveryStateOf(platform: MusicPlatform): StateFlow<DiscoveryUiState> =
        _platformDiscoveryStates[platform] ?: discoveryState

    fun startObserving() {
        scope.launch {
            // 推荐词、热搜与歌单分类开关变化时重新加载发现页，首个值即触发首次加载
            combine(
                settingsPreferences?.searchDefaultKeywordEnabled ?: flowOf(true),
                settingsPreferences?.hotSearchEnabled ?: flowOf(true),
                settingsPreferences?.playlistTagsEnabled ?: flowOf(true)
            ) { keyword, hot, tags -> Triple(keyword, hot, tags) }
                .distinctUntilChanged()
                .collect { (keyword, hot, tags) ->
                    loadDiscoveryData(keyword, hot, tags)
                    val activePlatform = selectedPlatform.value
                    if (isNativeActive(activePlatform)) {
                        loadPlatformDiscoveryData(activePlatform, force = true)
                    } else {
                        platformDiscoveryLoadedForHot.clear()
                    }
                }
        }
    }

    fun onPlatformSelected(platform: MusicPlatform) {
        if (isNativeActive(platform)) {
            loadPlatformDiscoveryData(platform)
        }
    }

    fun clearPlatformDiscoveryState(platform: MusicPlatform) {
        platformDiscoveryJobs.remove(platform)?.cancel()
        platformDiscoveryLoadedForHot.remove(platform)
        _platformDiscoveryStates[platform]?.value = DiscoveryUiState.Success("", emptyList(), emptyList())
    }

    fun retryDiscovery() {
        val activePlatform = selectedPlatform.value
        if (isNativeActive(activePlatform)) {
            loadPlatformDiscoveryData(activePlatform, force = true)
        } else {
            loadDiscoveryData()
        }
    }

    fun loadDiscoveryData(
        keywordEnabled: Boolean = this.keywordEnabled,
        hotEnabled: Boolean = this.hotSearchEnabled,
        tagsEnabled: Boolean = this.playlistTagsEnabled
    ) {
        this.keywordEnabled = keywordEnabled
        this.hotSearchEnabled = hotEnabled
        this.playlistTagsEnabled = tagsEnabled
        discoveryJob?.cancel()
        discoveryJob = scope.launch {
            if (!hotEnabled) _featuredTrack.value = null
            // 热搜与歌单分类均关闭时，发现页正文保持空白，不展示骨架屏或错误态
            val showAnyDiscoveryBody = hotEnabled || tagsEnabled
            if (showAnyDiscoveryBody) {
                _discoveryState.value = DiscoveryUiState.Loading
            } else {
                val currentKeyword = when (val curr = _discoveryState.value) {
                    is DiscoveryUiState.Success -> curr.defaultKeyword
                    is DiscoveryUiState.Error -> curr.defaultKeyword
                    DiscoveryUiState.Loading -> ""
                }
                _discoveryState.value = DiscoveryUiState.Success(
                    defaultKeyword = if (keywordEnabled) currentKeyword else "",
                    hotSearches = emptyList(),
                    playlistTags = emptyList()
                )
            }

            val keywordDeferred = async { if (keywordEnabled) repository.getDefaultSearchKeyword().firstOrNull() else null }
            val hotSearchDeferred = async { if (hotEnabled) repository.getHotSearches().firstOrNull() else null }
            val tagsDeferred = async { if (tagsEnabled) repository.getPlaylistTags().firstOrNull() else null }

            val keywordResult = keywordDeferred.await()
            val hotSearchResult = hotSearchDeferred.await()
            val tagsResult = tagsDeferred.await()
            val defaultKeyword = keywordResult?.getOrNull().orEmpty()

            if (!showAnyDiscoveryBody) {
                _discoveryState.value = DiscoveryUiState.Success(
                    defaultKeyword = defaultKeyword,
                    hotSearches = emptyList(),
                    playlistTags = emptyList()
                )
                return@launch
            }

            // 仅判定已开启的正文接口（热搜/歌单分类）是否全部失败，避免默认词缓存命中掩盖正文失败导致白屏无重试
            val hotSucceeded = hotEnabled && hotSearchResult?.getOrNull() != null
            val tagsSucceeded = tagsEnabled && tagsResult?.getOrNull() != null
            val bodyResults = listOfNotNull(
                hotSearchResult.takeIf { hotEnabled },
                tagsResult.takeIf { tagsEnabled }
            )
            val failures = listOfNotNull(keywordResult, hotSearchResult, tagsResult).mapNotNull { it.exceptionOrNull() }

            if (!hotSucceeded && !tagsSucceeded) {
                _featuredTrack.value = null
                val bodyFailure = bodyResults.firstNotNullOfOrNull { it.exceptionOrNull() }
                    ?: failures.firstOrNull()
                _discoveryState.value = DiscoveryUiState.Error(
                    message = bodyFailure?.toUserMessage(resourceProvider) ?: AppI18n.current.search.searchFailed,
                    defaultKeyword = defaultKeyword
                )
                return@launch
            }

            val hotSearches = hotSearchResult?.getOrNull() ?: emptyList()
            _discoveryState.value = DiscoveryUiState.Success(
                defaultKeyword = defaultKeyword,
                hotSearches = hotSearches,
                playlistTags = tagsResult?.getOrNull() ?: emptyList()
            )
            failures.firstOrNull()?.let { onToast(it.toUserMessage(resourceProvider)) }
            if (hotSearches.isNotEmpty()) {
                loadFeaturedTrack(hotSearches.first().keyword)
            } else {
                _featuredTrack.value = null
            }
        }
    }

    fun loadPlatformDiscoveryData(platform: MusicPlatform, force: Boolean = false) {
        val router = platformSearchRouter ?: return
        val stateFlow = _platformDiscoveryStates[platform] ?: return
        if (platform !in enabledPlatforms.value) {
            stateFlow.value = DiscoveryUiState.Success("", emptyList(), emptyList())
            return
        }
        if (!hotSearchEnabled) {
            stateFlow.value = DiscoveryUiState.Success("", emptyList(), emptyList())
            platformDiscoveryLoadedForHot[platform] = false
            return
        }
        if (!force && platformDiscoveryLoadedForHot[platform] == hotSearchEnabled && stateFlow.value is DiscoveryUiState.Success) {
            return
        }
        platformDiscoveryJobs[platform]?.cancel()
        platformDiscoveryJobs[platform] = scope.launch {
            stateFlow.value = DiscoveryUiState.Loading
            val res = router.getHotSearchBoards(platform).firstOrNull()
            res?.fold(
                onSuccess = { data ->
                    val boards = data.boards.map { board ->
                        HotSearchBoard(
                            name = board.name,
                            items = board.items.map { item ->
                                HotSearch(
                                    keyword = item.keyword,
                                    score = item.score,
                                    description = item.description,
                                    iconUrl = item.iconUrl,
                                    coverUrl = item.coverUrl
                                )
                            }
                        )
                    }
                    val hotSearches = boards.firstOrNull()?.items.orEmpty()
                    platformDiscoveryLoadedForHot[platform] = true
                    stateFlow.value = DiscoveryUiState.Success(
                        defaultKeyword = if (keywordEnabled) hotSearches.firstOrNull()?.keyword.orEmpty() else "",
                        hotSearches = hotSearches,
                        playlistTags = emptyList(),
                        boards = boards,
                        updatedAt = data.updatedAt
                    )
                },
                onFailure = { error ->
                    platformDiscoveryLoadedForHot.remove(platform)
                    stateFlow.value = DiscoveryUiState.Error(error.toUserMessage(resourceProvider))
                }
            ) ?: run {
                platformDiscoveryLoadedForHot.remove(platform)
                val s = AppI18n.current.search
                stateFlow.value = DiscoveryUiState.Error(s.platformHotLoadFailed(s.platformDisplayName(platform)))
            }
        }
    }

    private suspend fun loadFeaturedTrack(keyword: String) {
        _featuredTrack.value = null
        repository.search(keyword, SearchType.SONG, offset = 0, limit = 1).firstOrNull()
            ?.getOrNull()
            ?.items
            ?.firstNotNullOfOrNull { (it as? SearchResultItem.SongItem)?.track }
            ?.let { track ->
                songQualityCache?.prefetch(listOf(track))
                _featuredTrack.value = track
            }
    }

    private fun isNativeActive(platform: MusicPlatform): Boolean =
        platform.usesPlatformRepository && platform in enabledPlatforms.value && platformSearchRouter != null
}
