package com.lin0721.linmusic.feature.search.ui

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.lin0721.linmusic.core.auth.StoredAccount
import com.lin0721.linmusic.core.auth.SyncProfileAfterLoginUseCase
import com.lin0721.linmusic.core.auth.UserPreferences
import com.lin0721.linmusic.core.auth.UserProfile
import com.lin0721.linmusic.core.deeplink.LinkPreview
import com.lin0721.linmusic.core.deeplink.LinkPreviewResolver
import com.lin0721.linmusic.core.deeplink.SongLinkTarget
import com.lin0721.linmusic.core.librarystore.LibraryListStore
import com.lin0721.linmusic.core.localmusic.data.LocalSearchCatalog
import com.lin0721.linmusic.core.model.Track
import com.lin0721.linmusic.core.network.ResourceProvider
import com.lin0721.linmusic.core.platform.BrowsablePlatforms
import com.lin0721.linmusic.core.platform.ExternalBrowsablePlatforms
import com.lin0721.linmusic.core.platform.PlatformEnablement
import com.lin0721.linmusic.core.platform.TrackId
import com.lin0721.linmusic.core.platform.observeActiveAccounts
import com.lin0721.linmusic.core.platform.hasPublicFallback
import com.lin0721.linmusic.core.platform.usesPlatformRepository
import com.lin0721.linmusic.core.platform.UnifiedTrack
import com.lin0721.linmusic.core.platform.repository.ArtistAvatarKey
import com.lin0721.linmusic.core.platform.repository.ArtistAvatarResolver
import com.lin0721.linmusic.core.platform.repository.PlatformAlbumRepository
import com.lin0721.linmusic.core.platform.repository.PlatformArtistRouter
import com.lin0721.linmusic.core.platform.repository.PlatformSearchRouter
import com.lin0721.linmusic.core.player.PlaybackController
import com.lin0721.linmusic.core.preferences.SettingsPreferences
import com.lin0721.linmusic.core.songlike.LoadLikedSongIdsUseCase
import com.lin0721.linmusic.core.songlike.SongLikeRepository
import com.lin0721.linmusic.core.songquality.SongQualityCache
import com.lin0721.linmusic.core.source.ExternalTrack
import com.lin0721.linmusic.core.source.ExternalTrackResolver
import com.lin0721.linmusic.core.source.MusicPlatform
import com.lin0721.linmusic.core.source.PlatformSearchProvider
import com.lin0721.linmusic.core.source.SourcePreferences
import com.lin0721.linmusic.core.ui.components.CollectPromptEvent
import com.lin0721.linmusic.core.ui.components.PlaylistCollectItem
import com.lin0721.linmusic.core.ui.components.PlaylistCollectState
import com.lin0721.linmusic.feature.artist.data.ArtistRepository
import com.lin0721.linmusic.feature.playlist.domain.CollectionActionsDelegate
import com.lin0721.linmusic.feature.playlist.domain.SongCollectDelegate
import com.lin0721.linmusic.feature.podcast.data.PodcastRepository
import com.lin0721.linmusic.feature.podcast.domain.PodcastProgram
import com.lin0721.linmusic.feature.search.data.SearchHistoryPreferences
import com.lin0721.linmusic.feature.search.data.SearchRepository
import com.lin0721.linmusic.feature.search.domain.SearchType
import com.lin0721.linmusic.feature.search.store.ALL_EXTERNAL_PLATFORMS
import com.lin0721.linmusic.feature.search.store.LocalSearchStore
import com.lin0721.linmusic.feature.search.store.LocalSearchUiState
import com.lin0721.linmusic.feature.search.store.SearchActionDelegate
import com.lin0721.linmusic.feature.search.store.SearchDiscoveryStore
import com.lin0721.linmusic.feature.search.store.SearchInputStore
import com.lin0721.linmusic.feature.search.store.SearchResultsStore
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

class SearchViewModel(
    private val repository: SearchRepository,
    private val historyPreferences: SearchHistoryPreferences,
    val playerManager: PlaybackController,
    private val userPreferences: UserPreferences,
    private val resourceProvider: ResourceProvider,
    private val songCollectDelegate: SongCollectDelegate,
    private val loadLikedSongIdsUseCase: LoadLikedSongIdsUseCase,
    private val songLikeRepository: SongLikeRepository,
    private val syncProfileAfterLoginUseCase: SyncProfileAfterLoginUseCase,
    private val externalResolver: ExternalTrackResolver? = null,
    private val searchProviders: List<PlatformSearchProvider> = emptyList(),
    private val settingsPreferences: SettingsPreferences? = null,
    private val sourcePreferences: SourcePreferences? = null,
    private val collectionActions: CollectionActionsDelegate? = null,
    private val artistRepository: ArtistRepository? = null,
    private val podcastRepository: PodcastRepository? = null,
    private val linkPreviewResolver: LinkPreviewResolver? = null,
    private val songQualityCache: SongQualityCache? = null,
    private val platformSearchRouter: PlatformSearchRouter? = null,
    private val platformArtistRouter: PlatformArtistRouter? = null,
    private val libraryListStore: LibraryListStore? = null,
    private val artistAvatarResolver: ArtistAvatarResolver? = null,
    private val platformAlbumRepository: PlatformAlbumRepository? = null,
    private val localSearchDispatcher: CoroutineDispatcher = Dispatchers.Default,
    private val platformEnablement: PlatformEnablement = PlatformEnablement(settingsPreferences)
) : ViewModel() {

    val userProfile: StateFlow<UserProfile?> = userPreferences.userProfile
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), null)

    val platformAccounts: StateFlow<Map<MusicPlatform, StoredAccount?>> =
        userPreferences.observeActiveAccounts(BrowsablePlatforms)
            .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyMap())

    val currentPlatform: StateFlow<MusicPlatform> = userPreferences.currentPlatform
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), MusicPlatform.NETEASE)

    val likedSongIds: StateFlow<Set<Long>> = songLikeRepository.likedSongIds
    val likedTrackIds: StateFlow<Set<TrackId>> = songLikeRepository.likedTrackIds

    val collectState: StateFlow<PlaylistCollectState> = songCollectDelegate.state
    val collectPromptEvent: SharedFlow<CollectPromptEvent> = songCollectDelegate.collectPromptEvent

    val history: StateFlow<List<String>> = historyPreferences.history
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val enabledPlatforms: StateFlow<Set<MusicPlatform>> = platformEnablement.observeEnabledPlatforms()
        .stateIn(viewModelScope, SharingStarted.Eagerly, BrowsablePlatforms.toSet())

    // 原生浏览平台受启用开关门控，其余外部源（含 QQ）受聚合搜索开关门控；当前平台排第一位
    val searchPlatforms: StateFlow<List<MusicPlatform>> = combine(
        sourcePreferences?.searchAggregationEnabled ?: flowOf(false),
        searchProviders.firstOrNull { it.platform == MusicPlatform.LX }?.available ?: flowOf(false),
        platformEnablement.observeEnabledPlatforms(),
        userPreferences.currentPlatform
    ) { aggregationEnabled, pluginAvailable, enabled, currentPlatform ->
        val enabledNative = ExternalBrowsablePlatforms.filter { it in enabled && platformSearchRouter != null }
        val external = if (aggregationEnabled) {
            val available = searchProviders.mapTo(hashSetOf()) { it.platform }
            ALL_EXTERNAL_PLATFORMS.filter {
                it != MusicPlatform.LX &&
                    (!it.usesPlatformRepository || it.hasPublicFallback || it in enabled) &&
                    (it in available || (it.usesPlatformRepository && it in enabledNative))
            }
        } else {
            enabledNative
        }
        val base = listOf(MusicPlatform.NETEASE) + external + listOfNotNull(MusicPlatform.LX.takeIf { pluginAvailable })
        if (currentPlatform in base) {
            listOf(currentPlatform) + base.filter { it != currentPlatform }
        } else {
            base
        }
    }
        .stateIn(viewModelScope, SharingStarted.Eagerly, listOf(MusicPlatform.NETEASE))

    private val _selectedPlatform = MutableStateFlow(MusicPlatform.NETEASE)
    val selectedPlatform: StateFlow<MusicPlatform> = _selectedPlatform.asStateFlow()

    private val _mode = MutableStateFlow(SearchMode.Discovery)
    val mode: StateFlow<SearchMode> = _mode.asStateFlow()

    private val _toastEvent = MutableSharedFlow<String>()
    val toastEvent: SharedFlow<String> = _toastEvent.asSharedFlow()

    // 默认标签跟随当前平台；手动选过标签后，当前平台再次变化前不覆盖
    private var followCurrentPlatform = true

    // 子 Store 必须在 init 之前声明，确保 Main.immediate 下首轮流收集可立即执行
    private val discoveryStore = SearchDiscoveryStore(
        scope = viewModelScope,
        repository = repository,
        resourceProvider = resourceProvider,
        settingsPreferences = settingsPreferences,
        platformSearchRouter = platformSearchRouter,
        songQualityCache = songQualityCache,
        enabledPlatforms = enabledPlatforms,
        selectedPlatform = selectedPlatform,
        onToast = { _toastEvent.emit(it) }
    )

    private val resultsStore = SearchResultsStore(
        scope = viewModelScope,
        repository = repository,
        resourceProvider = resourceProvider,
        searchProviders = searchProviders,
        songQualityCache = songQualityCache,
        platformSearchRouter = platformSearchRouter,
        enabledPlatforms = enabledPlatforms,
        onToast = { _toastEvent.emit(it) }
    )

    private val inputStore = SearchInputStore(
        scope = viewModelScope,
        repository = repository,
        linkPreviewResolver = linkPreviewResolver,
        songQualityCache = songQualityCache,
        platformSearchRouter = platformSearchRouter,
        platformAlbumRepository = platformAlbumRepository,
        enabledPlatforms = enabledPlatforms,
        onUnifiedTracksDiscovered = resultsStore::putUnifiedTracks
    )

    private val localSearchStore = LocalSearchStore(
        scope = viewModelScope,
        dispatcher = localSearchDispatcher
    )

    private val actionDelegate = SearchActionDelegate(
        scope = viewModelScope,
        historyPreferences = historyPreferences,
        playerManager = playerManager,
        userPreferences = userPreferences,
        resourceProvider = resourceProvider,
        songCollectDelegate = songCollectDelegate,
        loadLikedSongIdsUseCase = loadLikedSongIdsUseCase,
        songLikeRepository = songLikeRepository,
        syncProfileAfterLoginUseCase = syncProfileAfterLoginUseCase,
        externalResolver = externalResolver,
        collectionActions = collectionActions,
        artistRepository = artistRepository,
        podcastRepository = podcastRepository,
        linkPreviewResolver = linkPreviewResolver,
        platformSearchRouter = platformSearchRouter,
        platformArtistRouter = platformArtistRouter,
        libraryListStore = libraryListStore,
        artistAvatarResolver = artistAvatarResolver,
        enabledPlatforms = enabledPlatforms,
        selectedPlatform = selectedPlatform,
        discoveryStore = discoveryStore,
        inputStore = inputStore,
        resultsStore = resultsStore,
        onToast = { _toastEvent.emit(it) }
    )

    val discoveryState: StateFlow<DiscoveryUiState> = discoveryStore.discoveryState
    val featuredTrack: StateFlow<Track?> = discoveryStore.featuredTrack

    val inputState: StateFlow<SearchInputState> = inputStore.inputState
    var songHitsEnabled: Boolean
        get() = inputStore.songHitsEnabled
        set(value) {
            inputStore.songHitsEnabled = value
        }

    val committedQuery: StateFlow<String> = resultsStore.committedQuery
    val searchSessionId: StateFlow<Long> = resultsStore.searchSessionId
    val unifiedTracks: StateFlow<Map<Long, UnifiedTrack>> = resultsStore.unifiedTracks
    val externalResults: Map<MusicPlatform, StateFlow<ExternalSearchUiState>> = resultsStore.externalResults
    val selectedType: StateFlow<SearchType> = resultsStore.selectedType
    val resultsByType: Map<SearchType, StateFlow<SearchResultsUiState>> = resultsStore.resultsByType

    fun discoveryStateOf(platform: MusicPlatform): StateFlow<DiscoveryUiState> =
        discoveryStore.discoveryStateOf(platform)

    fun selectedTypeOf(platform: MusicPlatform): StateFlow<PlatformSearchType> =
        resultsStore.selectedTypeOf(platform)

    fun resultsByTypeOf(platform: MusicPlatform): Map<PlatformSearchType, StateFlow<SearchResultsUiState>> =
        resultsStore.resultsByTypeOf(platform)

    val localSearchState: StateFlow<LocalSearchUiState> = localSearchStore.state
    val resolvingTrackKey: StateFlow<String?> = actionDelegate.resolvingTrackKey

    init {
        discoveryStore.startObserving()
        viewModelScope.launch {
            (settingsPreferences?.searchSuggestionEnabled ?: flowOf(true))
                .distinctUntilChanged()
                .collect { enabled ->
                    inputStore.onSuggestionEnabledChanged(
                        enabled = enabled,
                        isTyping = _mode.value == SearchMode.Typing,
                        platform = _selectedPlatform.value
                    )
                }
        }
        actionDelegate.loadLikedSongIds()
        viewModelScope.launch {
            var lastCurrent: MusicPlatform? = null
            combine(userPreferences.currentPlatform, searchPlatforms) { current, platforms -> current to platforms }
                .collect { (current, platforms) ->
                    if (current != lastCurrent) {
                        lastCurrent = current
                        followCurrentPlatform = true
                    }
                    val desired = if (followCurrentPlatform) current else _selectedPlatform.value
                    val next = if (desired in platforms) desired else MusicPlatform.NETEASE
                    if (next != _selectedPlatform.value) {
                        _selectedPlatform.value = next
                        discoveryStore.onPlatformSelected(next)
                        inputStore.onPlatformChanged(next, isTyping = _mode.value == SearchMode.Typing)
                        resultsStore.onPlatformSelected(next)
                    }
                }
        }
        viewModelScope.launch {
            platformEnablement.observeEnabledPlatforms()
                .collect { enabled ->
                    ExternalBrowsablePlatforms.forEach { platform ->
                        if (platform !in enabled) {
                            discoveryStore.clearPlatformDiscoveryState(platform)
                            resultsStore.clearPlatformState(platform)
                        }
                    }
                }
        }
        viewModelScope.launch {
            combine(userPreferences.activeUid, userPreferences.blockedArtistIds) { uid, blocked -> uid to blocked }
                .distinctUntilChanged()
                .drop(1)
                .collect {
                    resultsStore.clearCache()
                }
        }
    }

    fun activateSearch() {
        if (_mode.value == SearchMode.Discovery) _mode.value = SearchMode.Typing
    }

    fun editQuery() {
        if (_mode.value != SearchMode.Results) return
        _mode.value = SearchMode.Typing
        inputStore.refreshSuggestionsAndLinks(_selectedPlatform.value)
    }

    fun cancelSearch() {
        _mode.value = SearchMode.Discovery
        inputStore.reset(_selectedPlatform.value)
        resultsStore.resetAll()
    }

    fun updateQuery(newQuery: String) {
        if (_mode.value == SearchMode.Results) _mode.value = SearchMode.Typing
        inputStore.updateQuery(newQuery, _selectedPlatform.value)
    }

    fun updateDraft(newQuery: String) {
        inputStore.updateQuery(newQuery, _selectedPlatform.value)
    }

    fun searchWithKeyword(keyword: String) {
        val trimmed = keyword.trim()
        if (trimmed.isEmpty()) return
        _mode.value = SearchMode.Results
        inputStore.commitQuery(trimmed, _selectedPlatform.value)
        viewModelScope.launch { historyPreferences.addKeyword(trimmed) }
        resultsStore.submitSearch(trimmed, _selectedPlatform.value)
    }

    fun selectPlatform(platform: MusicPlatform) {
        if (_selectedPlatform.value == platform) return
        if (platform.usesPlatformRepository && !platform.hasPublicFallback && platform !in enabledPlatforms.value) return
        followCurrentPlatform = false
        _selectedPlatform.value = platform
        discoveryStore.onPlatformSelected(platform)
        inputStore.onPlatformChanged(platform, isTyping = _mode.value == SearchMode.Typing)
        resultsStore.onPlatformSelected(platform)
    }

    fun retryDiscovery() = discoveryStore.retryDiscovery()
    fun retrySearch() = resultsStore.retrySearch(_selectedPlatform.value)
    fun retryExternal(platform: MusicPlatform) = resultsStore.retryExternal(platform)
    fun selectType(type: SearchType) = resultsStore.selectType(type)
    fun selectPlatformType(platform: MusicPlatform, type: PlatformSearchType) =
        resultsStore.selectPlatformType(platform, type)
    fun loadMore() = resultsStore.loadMore(_selectedPlatform.value)
    fun loadMorePlatform(platform: MusicPlatform) = resultsStore.loadMorePlatform(platform)
    fun searchExternal(keyword: String, platform: MusicPlatform, isLoadMore: Boolean) =
        resultsStore.searchExternal(keyword, platform, isLoadMore)
    fun loadMoreExternal(platform: MusicPlatform) = resultsStore.loadMoreExternal(platform)

    fun updateLocalCatalog(catalog: LocalSearchCatalog) = localSearchStore.updateCatalog(catalog)
    fun updateLocalQuery(query: String) = localSearchStore.updateQuery(query)

    fun clearHistory() {
        viewModelScope.launch { historyPreferences.clear() }
    }

    fun removeHistory(keyword: String) {
        viewModelScope.launch { historyPreferences.removeKeyword(keyword) }
    }

    fun loadLikedSongIds() = actionDelegate.loadLikedSongIds()
    fun addTrackToPlayNext(track: Track) = actionDelegate.addTrackToPlayNext(track)
    fun quickLike(songId: Long) = actionDelegate.quickLike(songId)
    fun prepareCollectDialog(songId: Long) = actionDelegate.prepareCollectDialog(songId)
    fun savePlaylistCollection(songId: Long, items: List<PlaylistCollectItem>, silent: Boolean = false) =
        actionDelegate.savePlaylistCollection(songId, items, silent)
    fun createPlaylistAndAddSong(name: String, songId: Long) = actionDelegate.createPlaylistAndAddSong(name, songId)
    fun createPlaylistAndAddSongForPlatform(platform: MusicPlatform, name: String, songId: Long) =
        actionDelegate.createPlaylistAndAddSongForPlatform(platform, name, songId)
    fun toggleLikeSong(songId: Long, like: Boolean) = actionDelegate.toggleLikeSong(songId, like)
    fun handleLoginSuccess(cookies: String) = actionDelegate.handleLoginSuccess(cookies)

    fun playLinkSong(songId: Long, cachedTrack: Track? = null, onOpened: (() -> Unit)? = null) =
        actionDelegate.playLinkSong(songId, cachedTrack, onOpened)
    fun playLinkTarget(target: SongLinkTarget, cachedPreview: LinkPreview? = null, onOpened: (() -> Unit)? = null) =
        actionDelegate.playLinkTarget(target, cachedPreview, onOpened)
    fun enqueueLinkSongNext(songId: Long, cachedTrack: Track? = null) =
        actionDelegate.enqueueLinkSongNext(songId, cachedTrack)
    fun enqueueLinkTargetNext(target: SongLinkTarget, cachedPreview: LinkPreview? = null) =
        actionDelegate.enqueueLinkTargetNext(target, cachedPreview)
    fun playSongHit(track: Track) = actionDelegate.playSongHit(track)

    fun playExternalTrack(track: ExternalTrack) = actionDelegate.playExternalTrack(track)
    fun addExternalToPlayNext(track: ExternalTrack) = actionDelegate.addExternalToPlayNext(track)
    fun quickLikeExternal(track: ExternalTrack) = actionDelegate.quickLikeExternal(track)
    fun prepareExternalCollectDialog(track: ExternalTrack) = actionDelegate.prepareExternalCollectDialog(track)
    fun saveExternalCollection(track: ExternalTrack, items: List<PlaylistCollectItem>, silent: Boolean = false) =
        actionDelegate.saveExternalCollection(track, items, silent)
    fun createPlaylistAndAddExternal(name: String, track: ExternalTrack) =
        actionDelegate.createPlaylistAndAddExternal(name, track)

    fun searchOnNetease(track: ExternalTrack) {
        selectPlatform(MusicPlatform.NETEASE)
        searchWithKeyword("${track.name} ${track.artists}".trim())
    }

    fun playCollection(id: Long, isAlbum: Boolean) = actionDelegate.playCollection(id, isAlbum)
    fun playCollectionEntity(entityId: String, isAlbum: Boolean) = actionDelegate.playCollectionEntity(entityId, isAlbum)
    fun addCollectionToPlayNext(id: Long, isAlbum: Boolean) = actionDelegate.addCollectionToPlayNext(id, isAlbum)
    fun addCollectionEntityToPlayNext(entityId: String, isAlbum: Boolean) =
        actionDelegate.addCollectionEntityToPlayNext(entityId, isAlbum)
    fun downloadCollection(id: Long, isAlbum: Boolean, level: String) =
        actionDelegate.downloadCollection(id, isAlbum, level)
    fun downloadCollectionEntity(entityId: String, isAlbum: Boolean, level: String) =
        actionDelegate.downloadCollectionEntity(entityId, isAlbum, level)
    fun subscribePlaylist(playlistId: Long) = actionDelegate.subscribePlaylist(playlistId)
    fun subscribePlaylistEntity(entityId: String) = actionDelegate.subscribePlaylistEntity(entityId)

    suspend fun isArtistFollowed(artistId: Long, entityId: String? = null): Boolean? =
        actionDelegate.isArtistFollowed(artistId, entityId)
    fun setArtistFollowed(artistId: Long, follow: Boolean, entityId: String? = null) =
        actionDelegate.setArtistFollowed(artistId, follow, entityId)

    suspend fun isRadioSubscribed(radioId: Long): Boolean? = actionDelegate.isRadioSubscribed(radioId)
    fun setRadioSubscribed(radioId: Long, subscribe: Boolean) = actionDelegate.setRadioSubscribed(radioId, subscribe)
    fun addProgramToPlayNext(program: PodcastProgram) = actionDelegate.addProgramToPlayNext(program)
    fun playFeaturedTrack() = actionDelegate.playFeaturedTrack()
    fun playSong(track: Track) = actionDelegate.playSong(track)
    suspend fun resolveArtistAvatars(keys: List<ArtistAvatarKey>): Map<String, String> =
        actionDelegate.resolveArtistAvatars(keys)
    fun playProgram(program: PodcastProgram) = actionDelegate.playProgram(program)
}
