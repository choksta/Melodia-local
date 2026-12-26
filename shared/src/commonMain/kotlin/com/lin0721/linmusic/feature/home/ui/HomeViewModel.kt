package com.lin0721.linmusic.feature.home.ui

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.lin0721.linmusic.core.auth.AccountEvents
import com.lin0721.linmusic.core.auth.AccountSwitcher
import com.lin0721.linmusic.core.auth.AuthRepository
import com.lin0721.linmusic.core.auth.LoginSyncResult
import com.lin0721.linmusic.core.auth.StoredAccount
import com.lin0721.linmusic.core.auth.UserPreferences
import com.lin0721.linmusic.core.auth.UserProfile
import com.lin0721.linmusic.core.api.AccountInfoResponse
import com.lin0721.linmusic.core.i18n.AppI18n
import com.lin0721.linmusic.core.log.AppLogger
import com.lin0721.linmusic.feature.home.data.DailySong
import com.lin0721.linmusic.core.auth.SyncProfileAfterLoginUseCase
import com.lin0721.linmusic.feature.home.data.HomeRepository
import com.lin0721.linmusic.feature.recent.data.RecentRepository
import com.lin0721.linmusic.feature.home.data.PersonalizedData
import com.lin0721.linmusic.feature.home.data.PersonalizedPlaylist
import com.lin0721.linmusic.feature.home.domain.HomeCard
import com.lin0721.linmusic.feature.home.domain.IntelligenceStartResult
import com.lin0721.linmusic.feature.home.domain.StartIntelligenceModeUseCase
import com.lin0721.linmusic.feature.home.domain.toIntelligenceSeed
import com.lin0721.linmusic.core.player.data.PlaybackRepository
import com.lin0721.linmusic.feature.home.domain.ToplistInfo
import com.lin0721.linmusic.feature.home.domain.pickHotlist
import com.lin0721.linmusic.feature.home.domain.pickRadarPlaylist
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.Job
import kotlinx.coroutines.channels.BufferOverflow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.mapLatest
import kotlinx.coroutines.flow.transformLatest
import com.lin0721.linmusic.core.network.AppString
import com.lin0721.linmusic.core.network.OnlineStateProvider
import com.lin0721.linmusic.core.network.ResourceProvider
import com.lin0721.linmusic.core.network.toUserMessage
import com.lin0721.linmusic.core.songlike.LoadLikedSongIdsUseCase
import com.lin0721.linmusic.core.songlike.SongLikeRepository
import com.lin0721.linmusic.core.ui.components.CollectPromptEvent
import com.lin0721.linmusic.core.ui.components.PlaylistCollectItem
import com.lin0721.linmusic.core.ui.components.PlaylistCollectState
import com.lin0721.linmusic.feature.playlist.domain.CollectionActionsDelegate
import com.lin0721.linmusic.feature.playlist.domain.SongCollectDelegate
import com.lin0721.linmusic.feature.podcast.ui.PodcastPlayerController
import com.lin0721.linmusic.feature.podcast.ui.PodcastPlayerState
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import com.lin0721.linmusic.core.download.SongDownloader
import com.lin0721.linmusic.core.model.Track
import com.lin0721.linmusic.core.model.isLikedSongsPlaylist
import com.lin0721.linmusic.core.playlistexternal.PlaylistCoverMeta
import com.lin0721.linmusic.core.playlistexternal.PlaylistCoverResolver
import com.lin0721.linmusic.core.playlistexternal.PlaylistExternalEntry
import com.lin0721.linmusic.core.playlistexternal.PlaylistExternalTrackStore
import com.lin0721.linmusic.core.playlistexternal.PlaylistUnifiedEntry
import com.lin0721.linmusic.core.playlistexternal.ResolvedPlaylistCover
import com.lin0721.linmusic.core.playlistmutation.PlaylistMutationBus
import com.lin0721.linmusic.core.userplaylist.UserPlaylist
import com.lin0721.linmusic.core.userplaylist.UserPlaylistRepository
import com.lin0721.linmusic.core.player.PersonalFmMode
import com.lin0721.linmusic.core.player.LocalRecentPlaylist
import com.lin0721.linmusic.core.player.PlaySource
import com.lin0721.linmusic.core.player.PlaybackController
import com.lin0721.linmusic.core.player.PlaybackPreferences
import com.lin0721.linmusic.core.player.QueueItem
import com.lin0721.linmusic.core.player.RecentFmTrack
import com.lin0721.linmusic.core.librarystore.RecentContent
import com.lin0721.linmusic.core.librarystore.RecentStore
import com.lin0721.linmusic.core.librarystore.RecentStoreKey
import com.lin0721.linmusic.core.librarystore.mergeOrderedIfEqual
import com.lin0721.linmusic.core.platform.PlaylistId
import com.lin0721.linmusic.core.platform.UnifiedAlbum
import com.lin0721.linmusic.core.platform.UnifiedTrack
import com.lin0721.linmusic.core.platform.repository.PlatformAlbumRouter
import com.lin0721.linmusic.core.platform.repository.PlatformDiscoverRouter
import com.lin0721.linmusic.core.platform.repository.PlatformLibraryRepository
import com.lin0721.linmusic.core.platform.repository.PlatformPlaylistRouter
import com.lin0721.linmusic.core.platform.repository.UnifiedRank
import com.lin0721.linmusic.core.platform.repository.UnifiedStyleRecommend
import com.lin0721.linmusic.core.platform.repository.UnifiedUserPlaylist
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flowOf
import com.lin0721.linmusic.feature.home.domain.HomeCardKind
import com.lin0721.linmusic.feature.home.domain.HomeCardTarget
import com.lin0721.linmusic.feature.home.domain.HomeSection
import com.lin0721.linmusic.feature.home.domain.HomeSectionCard
import com.lin0721.linmusic.feature.playlist.ui.platformRankEntityId
import com.lin0721.linmusic.feature.playlist.ui.parsePlatformRankEntityId
import com.lin0721.linmusic.core.kugou.runCatchingCancellable
import com.lin0721.linmusic.core.librarystore.LibraryListStore
import com.lin0721.linmusic.core.platform.AccountId
import com.lin0721.linmusic.core.platform.BrowsablePlatforms
import com.lin0721.linmusic.core.platform.PlatformEnablement
import com.lin0721.linmusic.core.platform.PlatformMessages
import com.lin0721.linmusic.core.platform.observeActiveAccounts
import com.lin0721.linmusic.core.platform.usesPlatformRepository
import com.lin0721.linmusic.core.preferences.SettingsPreferences
import com.lin0721.linmusic.core.source.MusicPlatform
import com.lin0721.linmusic.feature.playlist.data.PlaylistRepository
import kotlinx.coroutines.flow.combine

private const val TAG = "HomeViewModel"

// 首页 ViewModel
class HomeViewModel(
    private val syncProfileAfterLoginUseCase: SyncProfileAfterLoginUseCase,
    private val accountSwitcher: AccountSwitcher,
    private val playbackRepository: PlaybackRepository,
    private val homeRepository: HomeRepository,
    private val recentRepository: RecentRepository,
    val playerManager: PlaybackController,
    private val userPreferences: UserPreferences,
    private val authRepository: AuthRepository,
    private val resourceProvider: ResourceProvider,
    private val loadLikedSongIdsUseCase: LoadLikedSongIdsUseCase,
    private val songLikeRepository: SongLikeRepository,
    private val songCollectDelegate: SongCollectDelegate,
    private val podcastPlayer: PodcastPlayerController,
    private val playlistRepository: PlaylistRepository,
    private val onlineState: OnlineStateProvider,
    private val userPlaylistRepository: UserPlaylistRepository,
    private val songDownloadManager: SongDownloader,
    private val playlistMutationBus: PlaylistMutationBus,
    private val settingsPreferences: SettingsPreferences,
    private val playbackPreferences: PlaybackPreferences,
    private val platformDiscoverRouter: PlatformDiscoverRouter? = null,
    private val platformPlaylistRouter: PlatformPlaylistRouter? = null,
    private val platformAlbumRouter: PlatformAlbumRouter? = null,
    private val platformLibraryRepository: PlatformLibraryRepository? = null,
    private val externalStore: PlaylistExternalTrackStore? = null,
    private val recentStore: RecentStore? = null,
    private val libraryListStore: LibraryListStore? = null,
    private val startIntelligenceModeUseCase: StartIntelligenceModeUseCase =
        StartIntelligenceModeUseCase(playbackRepository, playerManager),
    private val platformEnablement: PlatformEnablement = PlatformEnablement(settingsPreferences)
) : ViewModel() {

    private var loadHomeJob: Job? = null

    private val _uiState = MutableStateFlow<HomeUiState>(HomeUiState.Loading)
    val uiState: StateFlow<HomeUiState> = _uiState.asStateFlow()

    val userProfile: StateFlow<UserProfile?> = userPreferences.userProfile
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), null)

    private val effectiveBrowsePlatformFlow =
        platformEnablement.observeEffectivePlatform(userPreferences.currentPlatform)

    // 当前首页浏览平台，受平台启用开关门控
    val browsePlatform: StateFlow<MusicPlatform> = effectiveBrowsePlatformFlow
        .stateIn(viewModelScope, SharingStarted.Eagerly, MusicPlatform.NETEASE)

    val enabledPlatforms: StateFlow<Set<MusicPlatform>> = platformEnablement.observeEnabledPlatforms()
        .stateIn(viewModelScope, SharingStarted.Eagerly, BrowsablePlatforms.toSet())

    val platformAccounts: StateFlow<Map<MusicPlatform, StoredAccount?>> =
        userPreferences.observeActiveAccounts(BrowsablePlatforms)
            .stateIn(viewModelScope, SharingStarted.Eagerly, emptyMap())

    // 数据照常加载，开关只决定是否显示，重新打开无需刷新
    val showRecentPlay: StateFlow<Boolean> = settingsPreferences.homeRecentPlayEnabled
        .stateIn(viewModelScope, SharingStarted.Eagerly, true)
    val showForYou: StateFlow<Boolean> = settingsPreferences.homeForYouEnabled
        .stateIn(viewModelScope, SharingStarted.Eagerly, true)
    val showSearchButton: StateFlow<Boolean> = settingsPreferences.homeSearchButtonEnabled
        .stateIn(viewModelScope, SharingStarted.Eagerly, true)

    private data class ExternalCoverBundle(
        val legacyEntries: Map<Long, List<PlaylistExternalEntry>> = emptyMap(),
        val unifiedEntries: Map<PlaylistId, List<PlaylistUnifiedEntry>> = emptyMap(),
        val coverMeta: Map<PlaylistId, PlaylistCoverMeta> = emptyMap()
    )

    private val _userPlaylistsMap = MutableStateFlow<Map<Long, UserPlaylist>>(emptyMap())
    private val _platformPlaylistsMap = MutableStateFlow<Map<MusicPlatform, Map<String, UnifiedUserPlaylist>>>(emptyMap())

    private val externalCoverBundleFlow: Flow<ExternalCoverBundle> = if (externalStore != null) {
        combine(
            externalStore.all,
            externalStore.allUnified,
            externalStore.allCoverMeta
        ) { legacy, unified, meta ->
            ExternalCoverBundle(legacy, unified, meta)
        }.distinctUntilChanged()
    } else {
        flowOf(ExternalCoverBundle())
    }

    // 平台无关的首页区块流，供桌面端与 Android 端统一渲染；订阅语言流以支持热切换重建货架标题
    val sections: StateFlow<List<HomeSection>> = combine(
        _uiState,
        combine(showRecentPlay, AppI18n.stringsFlow) { enabled, _ -> enabled },
        _userPlaylistsMap,
        combine(userPreferences.userProfile, _platformPlaylistsMap) { profile, platformMap -> profile to platformMap },
        externalCoverBundleFlow
    ) { state, recentEnabled, neteasePlaylists, (profile, platformPlaylists), externalBundle ->
        val data = (state as? HomeUiState.Success)?.data ?: return@combine emptyList()
        buildHomeSections(
            data = data,
            showRecentPlay = recentEnabled,
            neteasePlaylists = neteasePlaylists,
            platformPlaylists = platformPlaylists,
            neteaseProfile = profile,
            externalBundle = externalBundle
        )
    }.stateIn(viewModelScope, SharingStarted.Eagerly, emptyList())
    val personalFmMode: StateFlow<PersonalFmMode> = settingsPreferences.personalFmMode
        .stateIn(viewModelScope, SharingStarted.Eagerly, PersonalFmMode.DEFAULT)
    val recentFmTracks: StateFlow<List<RecentFmTrack>> = playbackPreferences.recentFmTracks
        .stateIn(viewModelScope, SharingStarted.Eagerly, emptyList())

    // 首页加载或刷新成功的信号；StateFlow 会去重相同数据，刷新时就无法重试
    private val _homeFeedLoaded = MutableSharedFlow<HomeFeedData>(
        replay = 1,
        onBufferOverflow = BufferOverflow.DROP_OLDEST
    )

    private var lastHotlistId: Long? = null
    private var lastHotlistCoverUrl: String = ""

    // 榜单接口只返回前几首的歌名，热歌榜卡片要的榜首封面借歌单详情补，每次加载完成都重新获取
    @OptIn(ExperimentalCoroutinesApi::class)
    val hotlistTopCoverUrl: StateFlow<String> = _homeFeedLoaded
        .mapLatest { feed ->
            val id = feed.takeIf { it.browsePlatform == MusicPlatform.NETEASE }?.toplistItems?.pickHotlist()?.id
            if (id != lastHotlistId) {
                lastHotlistId = id
                lastHotlistCoverUrl = ""
            }
            if (id != null) {
                runCatchingCancellable { playlistRepository.getPlaylistDetail(id).first() }
                    .getOrNull()?.getOrNull()
                    ?.tracks?.firstOrNull()?.al?.picUrl
                    ?.takeIf { it.isNotBlank() }
                    ?.let { lastHotlistCoverUrl = if ('?' in it) it else "$it?param=300y300" }
            }
            lastHotlistCoverUrl
        }
        .stateIn(viewModelScope, SharingStarted.Eagerly, "")

    @OptIn(ExperimentalCoroutinesApi::class)
    val radarPlaylist: StateFlow<PersonalizedPlaylist?> = _homeFeedLoaded
        .mapLatest { feed ->
            if (feed.browsePlatform != MusicPlatform.NETEASE) return@mapLatest null
            val picked = pickRadarPlaylist(feed.recommendPlaylists, feed.shelves)
            runCatchingCancellable { homeRepository.resolveRadarPlaylist(picked).first() }
                .getOrNull()?.getOrNull() ?: picked
        }
        .stateIn(viewModelScope, SharingStarted.Eagerly, null)

    data class FmPreview(
        val uid: Long,
        val mode: PersonalFmMode,
        val items: List<QueueItem>,
        val consumed: Boolean = false
    )

    private data class FmPreviewTrigger(
        val isNeteaseLoaded: Boolean,
        val showForYou: Boolean,
        val uid: Long?,
        val hasRecentCover: Boolean,
        val mode: PersonalFmMode
    )

    private var cachedFmPreview: FmPreview? = null

    // 桌面端不订阅，用 Lazily 避免多余请求；偏好每次写入都会重发，各输入须去重，否则反复触发预取
    @OptIn(ExperimentalCoroutinesApi::class)
    val fmPreview: StateFlow<FmPreview?> = combine(
        _homeFeedLoaded.map { it.browsePlatform == MusicPlatform.NETEASE },
        settingsPreferences.homeForYouEnabled.distinctUntilChanged(),
        userPreferences.userProfile.map { it?.uid }.distinctUntilChanged(),
        playbackPreferences.recentFmTracks.map { list -> list.any { it.coverUrl.isNotBlank() } }.distinctUntilChanged(),
        settingsPreferences.personalFmMode.distinctUntilChanged(),
        ::FmPreviewTrigger
    )
        .transformLatest { trigger ->
            val uid = trigger.uid
            // 已有播放记录时旧预取不再展示，留着会在之后点击时播出过期内容
            val reusable = cachedFmPreview?.takeIf {
                it.uid == uid && it.mode == trigger.mode && !it.consumed && !trigger.hasRecentCover
            }
            cachedFmPreview = reusable
            if (!trigger.isNeteaseLoaded || !trigger.showForYou || uid == null || trigger.hasRecentCover) {
                emit(null)
                return@transformLatest
            }
            emit(reusable)
            if (reusable != null) return@transformLatest

            runCatchingCancellable { playbackRepository.getPersonalFmSongs(trigger.mode).first().getOrThrow() }
                .onSuccess { tracks ->
                    val items = tracks.toFmQueueItems()
                    if (items.isNotEmpty()) {
                        val preview = FmPreview(uid = uid, mode = trigger.mode, items = items)
                        cachedFmPreview = preview
                        emit(preview)
                    }
                }
                .onFailure { AppLogger.w(TAG, "预取私人FM失败 mode=${trigger.mode}", it) }
        }
        .stateIn(viewModelScope, SharingStarted.Lazily, null)

    private val _toastEvent = MutableSharedFlow<String>()
    val toastEvent: SharedFlow<String> = _toastEvent.asSharedFlow()

    private val _isRefreshing = MutableStateFlow(false)
    val isRefreshing: StateFlow<Boolean> = _isRefreshing.asStateFlow()

    // mini 栏"收藏到歌单"弹层，跟全屏播放页共用同一套 SongCollectDelegate 机制，各自持一份独立实例；
    // 用 StateFlow 而不是普通 Set，mini 栏爱心图标要跟着这份数据变化重组
    val likedSongIds: StateFlow<Set<Long>> = songLikeRepository.likedSongIds
    val collectState: StateFlow<PlaylistCollectState> = songCollectDelegate.state
    val collectPromptEvent: SharedFlow<CollectPromptEvent> = songCollectDelegate.collectPromptEvent

    // 迷你条的播客订阅按钮，状态与全屏播放页共用
    val podcastState: StateFlow<PodcastPlayerState> = podcastPlayer.state

    // 用户已创建与已收藏的歌单 ID 集合，供首页推荐卡片和最近播放判断是否展示“收藏歌单”
    private val _subscribedPlaylistIds = MutableStateFlow<Set<Long>>(emptySet())
    val subscribedPlaylistIds: StateFlow<Set<Long>> = _subscribedPlaylistIds.asStateFlow()

    fun toggleSubscribe() = podcastPlayer.toggleSubscribe { _toastEvent.emit(it) }

    init {
        viewModelScope.launch {
            var lastLoadedPlatform: MusicPlatform? = null
            effectiveBrowsePlatformFlow.collect { platform ->
                if (lastLoadedPlatform != platform) {
                    lastLoadedPlatform = platform
                    loadHomeData(refresh = false)
                }
            }
        }
        viewModelScope.launch {
            playerManager.initController()
            playerManager.autoPlayOnStartupIfNeeded()
        }
        viewModelScope.launch {
            playbackRepository.playlistRecorded.collect {
                if (recentStore == null) {
                    refreshRecentPlaylists()
                }
            }
        }
        // 网易首页最近播放订阅 RecentStore，播放后无需手动全量重拉
        if (recentStore != null) {
            viewModelScope.launch {
                userPreferences.activeAccountOf(MusicPlatform.NETEASE)
                    .map { it?.accountId?.canonical.orEmpty() }
                    .distinctUntilChanged()
                    .collectLatest { accountKey ->
                        recentStore.observe(RecentStoreKey(MusicPlatform.NETEASE, accountKey)).collect { snapshot ->
                            val latest = snapshot.data ?: return@collect
                            val current = _uiState.value as? HomeUiState.Success ?: return@collect
                            if (current.data.browsePlatform != MusicPlatform.NETEASE) return@collect
                            val playlists = mergeOrderedIfEqual(current.data.recentPlaylists, latest.playlists) { it.id }
                            val albums = mergeOrderedIfEqual(current.data.recentAlbums, latest.albums) { it.id }
                            if (playlists != current.data.recentPlaylists || albums != current.data.recentAlbums) {
                                _uiState.value = HomeUiState.Success(
                                    current.data.copy(recentPlaylists = playlists, recentAlbums = albums)
                                )
                            }
                        }
                    }
            }
        }
        // 本机最近播放记录变化时只替换当前平台该区块
        viewModelScope.launch {
            combine(
                playbackPreferences.recentPlaylists,
                effectiveBrowsePlatformFlow,
                platformAccounts
            ) { all, platform, accounts ->
                if (!platform.usesPlatformRepository) return@combine null
                val accountKey = accounts[platform]?.accountId?.canonical.orEmpty()
                Triple(platform, accountKey, platformRecentOf(platform, all, accountKey.ifBlank { null }))
            }
                .distinctUntilChanged()
                .collect { update ->
                    val (platform, accountKey, latest) = update ?: return@collect
                    val current = _uiState.value as? HomeUiState.Success ?: return@collect
                    if (current.data.browsePlatform != platform) return@collect
                    val existing = current.data.platformState(platform) ?: return@collect
                    if (existing.accountKey != accountKey) return@collect
                    if (existing.recentPlaylists != latest) {
                        val updated = existing.copy(recentPlaylists = latest)
                        _uiState.value = HomeUiState.Success(
                            current.data.copy(
                                platformStates = current.data.platformStates + (platform to updated)
                            )
                        )
                    }
                }
        }
        // 离线转在线后重新拉取，替换离线时展示的缓存；首页尚未加载成功时走完整加载
        viewModelScope.launch {
            var wasOnline = onlineState.isOnline()
            onlineState.online.collect { online ->
                if (online && !wasOnline) {
                    if (_uiState.value is HomeUiState.Success) refreshHomeData() else loadHomeData()
                }
                wasOnline = online
            }
        }
        viewModelScope.launch {
            combine(userProfile, userPreferences.currentPlatform) { profile, platform ->
                profile to (platform == MusicPlatform.LOCAL)
            }.distinctUntilChanged().collectLatest { (profile, isLocal) ->
                if (profile != null && !isLocal) {
                    loadLikedSongIdsUseCase()
                    if (libraryListStore != null) {
                        libraryListStore.observeUserPlaylists(AccountId.netease(profile.uid)).collect { snap ->
                            snap.data?.let { list ->
                                _subscribedPlaylistIds.value = list.mapNotNull { it.id.neteaseIdOrNull() }.toSet()
                                _userPlaylistsMap.value = list.mapNotNull { item ->
                                    val nid = item.id.neteaseIdOrNull() ?: return@mapNotNull null
                                    nid to UserPlaylist(
                                        id = nid,
                                        name = item.name,
                                        coverImgUrl = item.coverUrl,
                                        playCount = item.playCount,
                                        trackCount = item.trackCount,
                                        userId = if (item.isCollected) 0L else profile.uid,
                                        updateTime = item.updateTimeMs,
                                        top = item.isTop,
                                        specialType = if (item.isLikedPlaylist) UserPlaylist.SPECIAL_TYPE_LIKED else 0,
                                        trackUpdateTime = item.trackUpdateTimeMs
                                    )
                                }.toMap()
                            }
                        }
                    } else {
                        userPlaylistRepository.getUserPlaylists(profile.uid).collect { result ->
                            result.getOrNull()?.let { list ->
                                _subscribedPlaylistIds.value = list.map { it.id }.toSet()
                                _userPlaylistsMap.value = list.associateBy { it.id }
                            }
                        }
                    }
                } else {
                    _subscribedPlaylistIds.value = emptySet()
                    _userPlaylistsMap.value = emptyMap()
                }
            }
        }
        viewModelScope.launch {
            combine(platformAccounts, effectiveBrowsePlatformFlow) { accounts, platform ->
                if (platform != MusicPlatform.NETEASE && platform != MusicPlatform.LOCAL) {
                    platform to accounts[platform]
                } else {
                    platform to null
                }
            }.distinctUntilChanged().collectLatest { (platform, acc) ->
                if (acc != null && libraryListStore != null) {
                    libraryListStore.observeUserPlaylists(acc.accountId).collect { snap ->
                        snap.data?.let { list ->
                            _platformPlaylistsMap.value = _platformPlaylistsMap.value +
                                (platform to list.associateBy { it.id.canonical })
                        }
                    }
                } else if (acc != null && platformLibraryRepository != null) {
                    runCatchingCancellable {
                        platformLibraryRepository.getUserPlaylists(acc.accountId).first().getOrNull()
                    }.getOrNull()?.let { list ->
                        _platformPlaylistsMap.value = _platformPlaylistsMap.value +
                            (platform to list.associateBy { it.id.canonical })
                    }
                } else if (acc == null && platform in BrowsablePlatforms && platform != MusicPlatform.NETEASE) {
                    _platformPlaylistsMap.value = _platformPlaylistsMap.value - platform
                }
            }
        }
        viewModelScope.launch {
            AccountEvents.switched.collect {
                if (resolveEffectiveBrowsePlatform() == MusicPlatform.NETEASE) {
                    loadHomeData(refresh = true)
                }
            }
        }
        viewModelScope.launch {
            AccountEvents.platformSwitched.collect { event ->
                if (event.platform.usesPlatformRepository) {
                    val current = _uiState.value as? HomeUiState.Success
                    if (current != null && event.platform in current.data.platformStates) {
                        _uiState.value = HomeUiState.Success(
                            current.data.copy(platformStates = current.data.platformStates - event.platform)
                        )
                    }
                    _platformPlaylistsMap.value = _platformPlaylistsMap.value - event.platform
                }
                if (event.platform == MusicPlatform.LOCAL) {
                    loadHomeData(refresh = false)
                } else if (event.platform == resolveEffectiveBrowsePlatform()) {
                    loadHomeData(refresh = true)
                }
            }
        }
    }

    private suspend fun resolveEffectiveBrowsePlatform(): MusicPlatform =
        platformEnablement.resolveEffectivePlatform(userPreferences.currentPlatform.first())

    // 一键收藏到“已点赞的歌曲”
    fun quickLike(songId: Long) {
        viewModelScope.launch {
            songCollectDelegate.quickLike(songId) { _toastEvent.emit(it) }
        }
    }

    fun prepareCollectDialog(songId: Long) {
        viewModelScope.launch {
            songCollectDelegate.prepare(songId, songLikeRepository.likedSongIds.value) { _toastEvent.emit(it) }
        }
    }

    fun savePlaylistCollection(songId: Long, items: List<PlaylistCollectItem>, silent: Boolean = false) {
        viewModelScope.launch {
            songCollectDelegate.save(
                songId = songId,
                items = items,
                silent = silent,
                likedSongIds = songLikeRepository.likedSongIds.value,
                onToast = { _toastEvent.emit(it) },
                onLikedChanged = { newLiked ->
                    songLikeRepository.syncLikedSongIds(newLiked)
                }
            )
        }
    }

    fun createPlaylistAndAddSong(name: String, songId: Long) {
        viewModelScope.launch {
            songCollectDelegate.createAndAdd(name, songId, songLikeRepository.likedSongIds.value) { _toastEvent.emit(it) }
        }
    }

    fun loadHomeData(refresh: Boolean = false) {
        loadHomeJob?.cancel()
        _uiState.value = HomeUiState.Loading

        loadHomeJob = viewModelScope.launch {
            val result = fetchHomeFeedData(refresh)
            _uiState.value = result.fold(
                onSuccess = { HomeUiState.Success(it) },
                onFailure = { HomeUiState.Error(it.toUserMessage(resourceProvider)) }
            )
            result.onSuccess { _homeFeedLoaded.tryEmit(it) }
        }
    }

    // 下拉刷新：保留当前已渲染内容不被清空，成功后整体替换，失败仅提示、不打断原有展示
    fun refreshHomeData() {
        if (_isRefreshing.value) return
        _isRefreshing.value = true

        viewModelScope.launch {
            fetchHomeFeedData(refresh = true).fold(
                onSuccess = {
                    _uiState.value = HomeUiState.Success(it)
                    _homeFeedLoaded.tryEmit(it)
                },
                onFailure = { _toastEvent.emit(it.toUserMessage(resourceProvider)) }
            )
            _isRefreshing.value = false
        }
    }

    // 仅替换最近播放一块；失败或首页尚未加载完时保持原状
    private suspend fun refreshRecentPlaylists() {
        val current = _uiState.value as? HomeUiState.Success ?: return
        if (current.data.browsePlatform != MusicPlatform.NETEASE) return
        val latest = runCatching { recentRepository.getRecentPlaylists().first() }
            .getOrNull()?.getOrNull() ?: return
        val after = _uiState.value as? HomeUiState.Success ?: return
        if (after.data.browsePlatform == MusicPlatform.NETEASE) {
            _uiState.value = HomeUiState.Success(after.data.copy(recentPlaylists = latest))
        }
    }

    // 货架序列是整页主数据源，它失败才算整页失败；其余几项各自兜底不影响渲染
    private suspend fun fetchHomeFeedData(refresh: Boolean): Result<HomeFeedData> {
        val isLocal = runCatchingCancellable { resolveEffectiveBrowsePlatform() == MusicPlatform.LOCAL }.getOrDefault(false)
        if (isLocal) return Result.success(HomeFeedData(browsePlatform = MusicPlatform.LOCAL))
        return fetchOnlineHomeFeedData(refresh)
    }

    private suspend fun fetchOnlineHomeFeedData(refresh: Boolean): Result<HomeFeedData> = try {
        val targetPlatform = resolveEffectiveBrowsePlatform()
        val discoverRouter = platformDiscoverRouter
        if (targetPlatform.usesPlatformRepository && discoverRouter != null) {
            coroutineScope {
                val accountKey = userPreferences.activeAccountOf(targetPlatform)
                    .first()?.accountId?.canonical.orEmpty()
                val feedDeferred = async {
                    discoverRouter.getDiscoverFeed(targetPlatform, refresh).first()
                }
                val recentPlaylistsDeferred = async {
                    runCatchingCancellable {
                        platformRecentOf(
                            targetPlatform,
                            playbackPreferences.recentPlaylists.first(),
                            accountKey.ifBlank { null }
                        )
                    }.getOrDefault(emptyList())
                }
                val feedResult = feedDeferred.await()
                val recentPlaylists = recentPlaylistsDeferred.await()
                feedResult.map { feed ->
                    val state = PlatformHomeState(
                        platform = targetPlatform,
                        accountKey = accountKey,
                        discoverTracks = feed.discoverTracks,
                        newSongs = feed.newSongs,
                        newAlbums = feed.newAlbums,
                        styleRecommend = feed.styleRecommend,
                        dailySongs = feed.dailySongs,
                        playlists = feed.recommendPlaylists,
                        toplists = feed.toplists,
                        recentPlaylists = recentPlaylists,
                        playlistPage = 1,
                        hasMore = feed.recommendPlaylistsHasMore
                    )
                    HomeFeedData(
                        browsePlatform = targetPlatform,
                        hasMore = feed.recommendPlaylistsHasMore,
                        platformStates = mapOf(targetPlatform to state)
                    )
                }
            }
        } else {
            coroutineScope {
                val blockPageDeferred = async {
                    homeRepository.getHomeBlockPage(refresh = refresh).first()
                }

                val playlistsDeferred = async {
                    runCatching { homeRepository.getPersonalizedPlaylists().first() }
                        .getOrDefault(Result.success(PersonalizedData()))
                }

                val recentDeferred = async {
                    if (recentStore != null) {
                        val accountKey = runCatchingCancellable {
                            userPreferences.activeAccountOf(MusicPlatform.NETEASE).first()?.accountId?.canonical
                        }.getOrNull().orEmpty()
                        val key = RecentStoreKey(MusicPlatform.NETEASE, accountKey)
                        val cached = if (!refresh) recentStore.observe(key).value.data else null
                        cached ?: runCatchingCancellable {
                            recentStore.refresh(key, force = refresh).getOrNull()
                        }.getOrNull()
                    } else {
                        RecentContent(
                            platform = MusicPlatform.NETEASE,
                            playlists = runCatchingCancellable { recentRepository.getRecentPlaylists().first().getOrNull() }
                                .getOrNull().orEmpty(),
                            albums = runCatchingCancellable { recentRepository.getRecentAlbums().first().getOrNull() }
                                .getOrNull().orEmpty()
                        )
                    }
                }

                val dailySongsDeferred = async {
                    runCatching { homeRepository.getDailyRecommendSongs().first() }
                        .getOrDefault(Result.success(emptyList()))
                }

                val toplistDeferred = async {
                    runCatching { homeRepository.getToplistDetail().first() }
                        .getOrDefault(Result.success(emptyList<ToplistInfo>()))
                }

                val blockPageResult = blockPageDeferred.await()
                val playlistsResult = playlistsDeferred.await()
                val recent = recentDeferred.await()
                val dailySongsResult = dailySongsDeferred.await()
                val toplistResult = toplistDeferred.await()

                val blockPage = blockPageResult.getOrNull()
                if (blockPage != null) {
                    Result.success(
                        HomeFeedData(
                            shelves = blockPage.shelves,
                            recommendPlaylists = playlistsResult.getOrNull()?.playlists.orEmpty(),
                            recentPlaylists = recent?.playlists.orEmpty(),
                            recentAlbums = recent?.albums.orEmpty(),
                            dailySongs = dailySongsResult.getOrDefault(emptyList()),
                            toplistItems = toplistResult.getOrDefault(emptyList()),
                            nextCursor = blockPage.nextCursor,
                            hasMore = blockPage.hasMore,
                            browsePlatform = MusicPlatform.NETEASE
                        )
                    )
                } else {
                    Result.failure(
                        blockPageResult.exceptionOrNull()
                            ?: RuntimeException(resourceProvider.getString(AppString.ErrorBizDefault))
                    )
                }
            }
        }
    } catch (e: Exception) {
        Result.failure(e)
    }

    // 滚到底时追加下一页货架/推荐歌单
    fun loadMoreShelves() {
        val current = _uiState.value as? HomeUiState.Success ?: return
        if (current.data.isLoadingMore) return
        if (current.data.browsePlatform.usesPlatformRepository) {
            val targetPlatform = current.data.browsePlatform
            val router = platformDiscoverRouter ?: return
            val existing = current.data.platformState(targetPlatform) ?: return
            if (!current.data.hasMore) return
            val nextPage = existing.playlistPage + 1
            val expectedAccountKey = existing.accountKey
            _uiState.value = HomeUiState.Success(current.data.copy(isLoadingMore = true, loadMoreError = null))
            viewModelScope.launch {
                val result = runCatchingCancellable {
                    router.getRecommendedPlaylists(targetPlatform, page = nextPage, pageSize = 30).first()
                }.getOrElse { Result.failure(it) }
                val pageResult = result.getOrNull()
                val latest = _uiState.value as? HomeUiState.Success ?: return@launch
                if (latest.data.browsePlatform != targetPlatform) return@launch
                val latestState = latest.data.platformState(targetPlatform) ?: return@launch
                if (latestState.accountKey != expectedAccountKey) return@launch
                _uiState.value = if (pageResult == null) {
                    val errorMsg = result.exceptionOrNull()?.toUserMessage(resourceProvider)
                        ?: resourceProvider.getString(AppString.ErrorBizDefault)
                    AppLogger.w(TAG, "${targetPlatform.shortName}首页推荐歌单翻页失败")
                    HomeUiState.Success(
                        latest.data.copy(
                            isLoadingMore = false,
                            loadMoreError = errorMsg
                        )
                    )
                } else {
                    val existingIds = latestState.playlists.mapTo(HashSet()) { it.id.canonical }
                    val additions = pageResult.playlists.filter { existingIds.add(it.id.canonical) }
                    val updated = latestState.copy(
                        playlists = latestState.playlists + additions,
                        playlistPage = pageResult.page.coerceAtLeast(nextPage),
                        hasMore = pageResult.hasMore && additions.isNotEmpty()
                    )
                    HomeUiState.Success(
                        latest.data.copy(
                            hasMore = updated.hasMore,
                            isLoadingMore = false,
                            loadMoreError = null,
                            platformStates = latest.data.platformStates + (targetPlatform to updated)
                        )
                    )
                }
            }
            return
        }
        if (current.data.browsePlatform != MusicPlatform.NETEASE) return
        val cursor = current.data.nextCursor ?: return

        _uiState.value = HomeUiState.Success(current.data.copy(isLoadingMore = true, loadMoreError = null))

        viewModelScope.launch {
            val rawResult = runCatchingCancellable { homeRepository.getHomeBlockPage(cursor = cursor).first() }
                .getOrElse { Result.failure(it) }
            val result = rawResult.getOrNull()

            val latest = _uiState.value as? HomeUiState.Success ?: return@launch
            if (latest.data.browsePlatform != MusicPlatform.NETEASE) return@launch
            _uiState.value = if (result == null) {
                val errorMsg = rawResult.exceptionOrNull()?.toUserMessage(resourceProvider)
                    ?: resourceProvider.getString(AppString.ErrorBizDefault)
                AppLogger.w(TAG, "翻页失败，保留游标等待重试")
                HomeUiState.Success(latest.data.copy(isLoadingMore = false, loadMoreError = errorMsg))
            } else {
                HomeUiState.Success(
                    latest.data.copy(
                        shelves = latest.data.shelves + result.shelves,
                        nextCursor = result.nextCursor,
                        hasMore = result.hasMore,
                        isLoadingMore = false,
                        loadMoreError = null
                    )
                )
            }
        }
    }

    fun playDailySong(index: Int = 0) {
        val state = uiState.value
        if (state is HomeUiState.Success) {
            val platformDaily = state.data.platformState()?.dailySongs.orEmpty()
            if (state.data.browsePlatform.usesPlatformRepository && platformDaily.isNotEmpty()) {
                val queueItems = platformDaily.map { QueueItem.fromUnified(it.track) }
                playerManager.playQueue(queueItems, index.coerceIn(0, queueItems.size - 1), "每日推荐")
                return
            }
            if (state.data.dailySongs.isNotEmpty()) {
                val queueItems = state.data.dailySongs.map { song ->
                    QueueItem(song.id, song.name, song.ar.joinToString { it.name }, song.al.picUrl)
                }
                playerManager.playQueue(queueItems, index.coerceIn(0, queueItems.size - 1), "每日推荐")
                return
            }
        }
        viewModelScope.launch { _toastEvent.emit(AppI18n.current.home.toastDailyNoSongs) }
    }

    fun playPlatformDiscoverTrack(platform: MusicPlatform, index: Int = 0) {
        val state = uiState.value
        val tracks = (state as? HomeUiState.Success)?.data?.platformState(platform)?.discoverTracks.orEmpty()
        if (tracks.isNotEmpty()) {
            val queueItems = tracks.map(QueueItem::fromUnified)
            playerManager.playQueue(queueItems, index.coerceIn(0, queueItems.size - 1), PlatformMessages.discoverSourceName(platform))
        } else {
            viewModelScope.launch { _toastEvent.emit(AppI18n.current.home.toastDiscoverNoSongs) }
        }
    }

    fun addUnifiedTrackToPlayNext(track: UnifiedTrack) {
        playerManager.addToPlayNext(listOf(QueueItem.fromUnified(track)))
        viewModelScope.launch { _toastEvent.emit(AppI18n.current.home.toastAddedToPlayNext) }
    }

    fun playPlatformRank(rank: UnifiedRank, startIndex: Int = 0) {
        val router = platformDiscoverRouter ?: return
        viewModelScope.launch {
            router.getRankTracks(rank, page = 1, pageSize = 50).first().fold(
                onSuccess = { page ->
                    if (page.tracks.isEmpty()) {
                        _toastEvent.emit(AppI18n.current.home.toastToplistEmpty)
                    } else {
                        val queueItems = page.tracks.map(QueueItem::fromUnified)
                        val source = PlaySource(
                            kind = PlaySource.Kind.RANK,
                            id = 0L,
                            name = rank.name,
                            coverUrl = rank.coverUrl,
                            platform = rank.platform,
                            rawId = platformRankEntityId(rank)
                        )
                        playerManager.playQueue(queueItems, startIndex.coerceIn(0, queueItems.size - 1), rank.name, source)
                    }
                },
                onFailure = { _toastEvent.emit(it.toUserMessage(resourceProvider)) }
            )
        }
    }

    fun addPlatformRankToPlayNext(rank: UnifiedRank) {
        val router = platformDiscoverRouter ?: return
        viewModelScope.launch {
            router.getRankTracks(rank, page = 1, pageSize = 50).first().fold(
                onSuccess = { page ->
                    if (page.tracks.isEmpty()) {
                        _toastEvent.emit("榜单暂无曲目")
                    } else {
                        playerManager.addToPlayNext(page.tracks.map(QueueItem::fromUnified))
                        _toastEvent.emit("已添加至下一首播放")
                    }
                },
                onFailure = { _toastEvent.emit(it.toUserMessage(resourceProvider)) }
            )
        }
    }

    private val collectionActions = CollectionActionsDelegate(
        playlistRepository = playlistRepository,
        playerManager = playerManager,
        songDownloadManager = songDownloadManager,
        playlistMutationBus = playlistMutationBus,
        resourceProvider = resourceProvider,
        platformPlaylistRouter = platformPlaylistRouter,
        platformAlbumRouter = platformAlbumRouter,
        libraryListStore = libraryListStore,
        userPreferences = userPreferences
    )

    // 卡片上直接播放歌单/专辑：先拉详情，歌单还要补全被服务端截断的曲目，再整列起播
    fun playCollection(id: Long, isAlbum: Boolean) {
        viewModelScope.launch { collectionActions.play(id, isAlbum) { _toastEvent.emit(it) } }
    }

    fun playCollectionEntity(entityId: String, isAlbum: Boolean) {
        viewModelScope.launch { collectionActions.playEntity(entityId, isAlbum) { _toastEvent.emit(it) } }
    }

    // 歌单或专辑全部加入下一首播放
    fun addCollectionToPlayNext(id: Long, isAlbum: Boolean) {
        viewModelScope.launch { collectionActions.addToPlayNext(id, isAlbum) { _toastEvent.emit(it) } }
    }

    fun addCollectionEntityToPlayNext(entityId: String, isAlbum: Boolean) {
        viewModelScope.launch { collectionActions.addEntityToPlayNext(entityId, isAlbum) { _toastEvent.emit(it) } }
    }

    // 批量下载歌单或专辑
    fun downloadCollection(id: Long, isAlbum: Boolean, level: String) {
        viewModelScope.launch {
            collectionActions.download(id, isAlbum, level, "home_collection_$id") { _toastEvent.emit(it) }
        }
    }

    fun downloadCollectionEntity(entityId: String, isAlbum: Boolean, level: String) {
        viewModelScope.launch {
            collectionActions.downloadEntity(entityId, isAlbum, level, "home_collection_$entityId") { _toastEvent.emit(it) }
        }
    }

    // 收藏歌单
    fun subscribePlaylist(playlistId: Long) {
        val optimistic = findHomeNeteasePlaylist(playlistId)
        viewModelScope.launch {
            if (collectionActions.subscribePlaylist(playlistId, optimisticItem = optimistic) { _toastEvent.emit(it) }) {
                _subscribedPlaylistIds.value = _subscribedPlaylistIds.value + playlistId
            }
        }
    }

    fun subscribePlaylistEntity(entityId: String) {
        val optimistic = findHomeEntityPlaylist(entityId)
        viewModelScope.launch {
            collectionActions.subscribeEntity(entityId, optimisticItem = optimistic) { _toastEvent.emit(it) }
        }
    }

    private fun findHomeNeteasePlaylist(playlistId: Long): UnifiedUserPlaylist? {
        val feed = (_uiState.value as? HomeUiState.Success)?.data ?: return null
        val pid = PlaylistId.netease(playlistId)
        feed.recommendPlaylists.firstOrNull { it.id == playlistId }?.let {
            return UnifiedUserPlaylist(
                id = pid,
                name = it.name,
                coverUrl = it.picUrl,
                isCollected = true
            )
        }
        feed.shelves.asSequence()
            .flatMap { it.cards.asSequence() }
            .filterIsInstance<HomeCard.Playlist>()
            .firstOrNull { it.id == playlistId }
            ?.let {
                return UnifiedUserPlaylist(
                    id = pid,
                    name = it.title,
                    coverUrl = it.coverUrl,
                    isCollected = true
                )
            }
        feed.toplistItems.firstOrNull { it.id == playlistId }?.let {
            return UnifiedUserPlaylist(
                id = pid,
                name = it.name,
                coverUrl = it.coverUrl,
                isCollected = true
            )
        }
        return null
    }

    private fun findHomeEntityPlaylist(entityId: String): UnifiedUserPlaylist? {
        val pid = PlaylistId.parseOrNull(entityId) ?: return null
        pid.neteaseIdOrNull()?.let { return findHomeNeteasePlaylist(it) }
        val feed = (_uiState.value as? HomeUiState.Success)?.data ?: return null
        feed.platformState(pid.platform)?.playlists?.firstOrNull { it.id == pid }?.let {
            return UnifiedUserPlaylist(
                id = pid,
                name = it.name,
                coverUrl = it.coverUrl,
                playCount = it.playCount,
                trackCount = it.trackCount,
                creator = it.creator,
                isCollected = true
            )
        }
        return null
    }

    // 播放货架里的单曲，队列取同一货架内的全部歌曲卡片，播完能自动接续下一首
    fun playShelfSong(shelfTitle: String, songs: List<HomeCard.Song>, song: HomeCard.Song) {
        val queueItems = songs.map { QueueItem(it.id, it.title, it.artist, it.coverUrl) }
        val startIndex = songs.indexOf(song).coerceAtLeast(0)
        playerManager.playQueue(queueItems, startIndex, playContext = shelfTitle)
    }

    fun addShelfSongToPlayNext(song: HomeCard.Song) {
        playerManager.addToPlayNext(listOf(QueueItem(song.id, song.title, song.artist, song.coverUrl)))
        viewModelScope.launch { _toastEvent.emit(AppI18n.current.home.toastAddedToPlayNext) }
    }

    fun playShelfVoice(shelfTitle: String, voices: List<HomeCard.Voice>, voice: HomeCard.Voice) {
        val queueItems = voices.map { QueueItem(it.songId, it.title, it.caption, it.coverUrl) }
        val startIndex = voices.indexOf(voice).coerceAtLeast(0)
        playerManager.playQueue(queueItems, startIndex, playContext = shelfTitle)
    }

    fun addShelfVoiceToPlayNext(voice: HomeCard.Voice) {
        playerManager.addToPlayNext(listOf(QueueItem(voice.songId, voice.title, voice.caption, voice.coverUrl)))
        viewModelScope.launch { _toastEvent.emit(AppI18n.current.home.toastAddedToPlayNext) }
    }

    fun togglePlayPause() {
        playerManager.togglePlayPause()
    }

    fun handleLoginSuccess(cookies: String) {
        viewModelScope.launch {
            when (val result = syncProfileAfterLoginUseCase.syncAccount(cookies)) {
                is LoginSyncResult.Success -> {
                    _toastEvent.emit(AppI18n.current.home.toastWelcomeBack(result.profile.nickname))
                }
                LoginSyncResult.LimitReached -> {
                    _toastEvent.emit(AppI18n.current.common.onboardingAccountLimitReached(5))
                }
                LoginSyncResult.Failed -> {
                    _toastEvent.emit(AppI18n.current.common.onboardingLoginFailed)
                }
            }
        }
    }

    fun logout() {
        viewModelScope.launch {
            accountSwitcher.logoutCurrentAccount()
            _toastEvent.emit(AppI18n.current.home.toastLoggedOut)
        }
    }

    // 开启相似歌曲漫游
    fun startRoaming() {
        val current = playerManager.nowPlaying.value
        if (current != null) {
            val songId = current.songId ?: return
            val title = current.title
            val artist = current.artist
            val coverUrl = current.artworkUri.orEmpty()
            viewModelScope.launch {
                playbackRepository.getSimilarSongs(songId).collect { result ->
                    result.onSuccess { simiSongs ->
                        if (simiSongs.isNotEmpty()) {
                            val currentItem = QueueItem(songId, title, artist, coverUrl)
                            val simiItems = simiSongs.map { track ->
                                QueueItem(
                                    songId = track.id,
                                    title = track.name,
                                    artist = track.ar.joinToString("/") { it.name },
                                    coverUrl = track.al.picUrl
                                )
                            }
                            val roamingQueue = listOf(currentItem) + simiItems
                            playerManager.playQueue(roamingQueue, 0, playContext = "similar_roaming")
                            _toastEvent.emit(AppI18n.current.home.toastRoamingStarted)
                        } else {
                            _toastEvent.emit(AppI18n.current.home.toastRoamingNoSimilar)
                        }
                    }.onFailure {
                        _toastEvent.emit(it.toUserMessage(resourceProvider))
                    }
                }
            }
        } else {
            val state = uiState.value
            if (state is HomeUiState.Success && state.data.dailySongs.isNotEmpty()) {
                val firstSong = state.data.dailySongs.first()
                viewModelScope.launch {
                    playbackRepository.getSimilarSongs(firstSong.id).collect { result ->
                        result.onSuccess { simiSongs ->
                            val currentItem = QueueItem(firstSong.id, firstSong.name, firstSong.ar.joinToString("/") { it.name }, firstSong.al.picUrl)
                            val simiItems = simiSongs.map { track ->
                                QueueItem(track.id, track.name, track.ar.joinToString("/") { it.name }, track.al.picUrl)
                            }
                            val roamingQueue = listOf(currentItem) + simiItems
                            playerManager.playQueue(roamingQueue, 0, playContext = "similar_roaming")
                            _toastEvent.emit(AppI18n.current.home.toastRoamingTrackStarted(firstSong.name))
                        }.onFailure {
                            _toastEvent.emit(it.toUserMessage(resourceProvider))
                        }
                    }
                }
            } else {
                viewModelScope.launch { _toastEvent.emit(AppI18n.current.home.toastQueueAndDailyEmpty) }
            }
        }
    }

    // 开启心动模式
    fun startIntelligenceMode() {
        val current = playerManager.nowPlaying.value
        if (current != null) {
            val songId = current.songId ?: return
            val seed = QueueItem(songId, current.title, current.artist, current.artworkUri.orEmpty())
            viewModelScope.launch {
                startIntelligenceModeUseCase(seed, requireRecommendations = true).collect { result ->
                    _toastEvent.emit(
                        when (result) {
                            IntelligenceStartResult.Started -> AppI18n.current.home.toastHeartModeStarted
                            IntelligenceStartResult.NoRecommendation -> AppI18n.current.home.toastHeartModeFailed
                            is IntelligenceStartResult.Failed -> result.error.toUserMessage(resourceProvider)
                        }
                    )
                }
            }
        } else {
            val firstSong = (uiState.value as? HomeUiState.Success)?.data?.dailySongs?.firstOrNull()
            if (firstSong == null) {
                viewModelScope.launch { _toastEvent.emit(AppI18n.current.home.toastPlaySongFirst) }
                return
            }
            viewModelScope.launch {
                startIntelligenceModeUseCase(firstSong.toIntelligenceSeed()).collect { result ->
                    _toastEvent.emit(
                        when (result) {
                            is IntelligenceStartResult.Failed -> result.error.toUserMessage(resourceProvider)
                            else -> AppI18n.current.home.toastHeartModeFromTrack(firstSong.name)
                        }
                    )
                }
            }
        }
    }

    // 开启私人FM；未登录时仅提示，不修改播放队列
    fun startPersonalFm(mode: PersonalFmMode? = null) {
        viewModelScope.launch {
            val targetPlatform = resolveEffectiveBrowsePlatform()
            if (targetPlatform.usesPlatformRepository && platformDiscoverRouter != null) {
                if (userPreferences.activeAccountOf(targetPlatform).first() == null) {
                    _toastEvent.emit(PlatformMessages.loginPlatformFirstHomeToast(targetPlatform))
                    return@launch
                }
                val targetMode = mode ?: settingsPreferences.personalFmMode.first()
                platformDiscoverRouter.getPersonalFmSongs(targetPlatform, targetMode).first().fold(
                    onSuccess = { tracks ->
                        val items = tracks.map(QueueItem::fromUnified)
                            .filter { it.effectiveTrackId.rawId.isNotBlank() }
                            .distinctBy { it.effectiveTrackId.canonical }
                        if (items.isNotEmpty()) {
                            playerManager.startPersonalFm(items, targetPlatform)
                        } else {
                            _toastEvent.emit(AppI18n.current.home.toastPersonalFmEmpty)
                        }
                    },
                    onFailure = { _toastEvent.emit(it.toUserMessage(resourceProvider)) }
                )
                return@launch
            }

            val profile = userPreferences.userProfile.first()
            if (profile == null) {
                _toastEvent.emit(AppI18n.current.home.toastLoginAccountFirst)
                return@launch
            }
            if (playerManager.playContext.value == PlaybackController.CONTEXT_PERSONAL_FM && mode != null) {
                playerManager.switchPersonalFmMode(mode)
                return@launch
            }
            val targetMode = mode ?: settingsPreferences.personalFmMode.first()
            val preview = cachedFmPreview
            if (preview != null && !preview.consumed && preview.uid == profile.uid && preview.mode == targetMode) {
                cachedFmPreview = preview.copy(consumed = true)
                if (mode != null) {
                    playerManager.switchPersonalFmMode(targetMode)
                }
                playerManager.startPersonalFm(preview.items, MusicPlatform.NETEASE)
                return@launch
            }
            playbackRepository.getPersonalFmSongs(targetMode).collect { result ->
                result.onSuccess { tracks ->
                    val items = tracks.toFmQueueItems()
                    if (items.isNotEmpty()) {
                        if (mode != null) {
                            playerManager.switchPersonalFmMode(targetMode)
                        }
                        playerManager.startPersonalFm(items, MusicPlatform.NETEASE)
                    } else {
                        _toastEvent.emit(AppI18n.current.home.toastPersonalFmEmpty)
                    }
                }.onFailure {
                    _toastEvent.emit(it.toUserMessage(resourceProvider))
                }
            }
        }
    }

    private fun List<Track>.toFmQueueItems(): List<QueueItem> =
        filter { it.id > 0L }
            .distinctBy { it.id }
            .map { track ->
                QueueItem(
                    songId = track.id,
                    title = track.name,
                    artist = track.ar.joinToString("/") { it.name },
                    coverUrl = track.al.picUrl
                )
            }

    fun switchPersonalFmMode(mode: PersonalFmMode) {
        viewModelScope.launch {
            val targetPlatform = resolveEffectiveBrowsePlatform()
            if (targetPlatform.usesPlatformRepository) {
                if (userPreferences.activeAccountOf(targetPlatform).first() == null) {
                    _toastEvent.emit(PlatformMessages.loginPlatformFirstHomeToast(targetPlatform))
                    return@launch
                }
            } else if (userPreferences.userProfile.first() == null) {
                _toastEvent.emit(AppI18n.current.home.toastLoginAccountFirst)
                return@launch
            }
            if (playerManager.playContext.value == PlaybackController.CONTEXT_PERSONAL_FM) {
                playerManager.switchPersonalFmMode(mode)
            } else {
                startPersonalFm(mode)
            }
        }
    }

    fun trashCurrentFmSong() {
        playerManager.trashCurrentFmSong()
    }

    fun disablePersonalFm() {
        playerManager.disablePersonalFm()
    }

    // 统一播放卡片动作，按平台分派到网易或酷狗实现
    fun playCard(
        card: HomeSectionCard,
        shelfCards: List<HomeSectionCard> = emptyList(),
        shelfTitle: String = ""
    ) {
        when (card.kind) {
            HomeCardKind.PLAYLIST, HomeCardKind.ALBUM -> {
                val isAlbum = card.kind == HomeCardKind.ALBUM
                if (card.platform == MusicPlatform.NETEASE) {
                    val id = card.entityId.toLongOrNull() ?: return
                    playCollection(id, isAlbum = isAlbum)
                } else {
                    playCollectionEntity(card.entityId, isAlbum = isAlbum)
                }
            }
            HomeCardKind.RANK -> {
                if (card.platform.usesPlatformRepository) {
                    val rank = resolvePlatformRank(card)
                    if (rank != null) playPlatformRank(rank)
                }
            }
            HomeCardKind.SONG -> {
                if (card.platform.usesPlatformRepository) {
                    val data = (_uiState.value as? HomeUiState.Success)?.data ?: return
                    val tracks = resolvePlatformShelfTracks(data, card.platform, card.entityId, shelfCards)
                    val index = tracks.indexOfFirst { it.id.canonical == card.entityId }
                    if (index >= 0) {
                        val queueItems = tracks.map(QueueItem::fromUnified)
                        playerManager.playQueue(
                            queueItems,
                            index,
                            shelfTitle.ifBlank { PlatformMessages.discoverSourceName(card.platform) }
                        )
                    }
                } else {
                    val songs = shelfCards.filter { it.kind == HomeCardKind.SONG }.mapNotNull { item ->
                        val id = item.entityId.toLongOrNull() ?: return@mapNotNull null
                        HomeCard.Song(
                            id = id,
                            title = item.title,
                            coverUrl = item.coverUrl,
                            caption = item.caption,
                            artist = item.artist
                        )
                    }
                    val target = card.entityId.toLongOrNull()?.let { id ->
                        songs.firstOrNull { it.id == id }
                    }
                    if (target != null && songs.isNotEmpty()) {
                        playShelfSong(shelfTitle, songs, target)
                    }
                }
            }
            HomeCardKind.VOICE -> {
                val voices = shelfCards.filter { it.kind == HomeCardKind.VOICE }.mapNotNull { item ->
                    val id = item.entityId.toLongOrNull() ?: return@mapNotNull null
                    val songId = item.voiceSongId ?: return@mapNotNull null
                    HomeCard.Voice(id = id, songId = songId, title = item.title, coverUrl = item.coverUrl, caption = item.caption)
                }
                val target = card.entityId.toLongOrNull()?.let { id ->
                    voices.firstOrNull { it.id == id }
                }
                if (target != null && voices.isNotEmpty()) {
                    playShelfVoice(shelfTitle, voices, target)
                }
            }
        }
    }

    // 统一加入下一首播放动作，按平台分派
    fun addCardToPlayNext(card: HomeSectionCard) {
        when (card.kind) {
            HomeCardKind.PLAYLIST, HomeCardKind.ALBUM -> {
                val isAlbum = card.kind == HomeCardKind.ALBUM
                if (card.platform == MusicPlatform.NETEASE) {
                    val id = card.entityId.toLongOrNull() ?: return
                    addCollectionToPlayNext(id, isAlbum = isAlbum)
                } else {
                    addCollectionEntityToPlayNext(card.entityId, isAlbum = isAlbum)
                }
            }
            HomeCardKind.SONG -> {
                if (card.platform.usesPlatformRepository) {
                    val data = (_uiState.value as? HomeUiState.Success)?.data ?: return
                    val track = resolvePlatformShelfTracks(data, card.platform, card.entityId, emptyList())
                        .firstOrNull { it.id.canonical == card.entityId }
                    if (track != null) addUnifiedTrackToPlayNext(track)
                } else {
                    val id = card.entityId.toLongOrNull() ?: return
                    addShelfSongToPlayNext(
                        HomeCard.Song(
                            id = id,
                            title = card.title,
                            coverUrl = card.coverUrl,
                            caption = card.caption,
                            artist = card.artist
                        )
                    )
                }
            }
            HomeCardKind.VOICE -> {
                val id = card.entityId.toLongOrNull() ?: return
                val songId = card.voiceSongId ?: return
                addShelfVoiceToPlayNext(
                    HomeCard.Voice(id = id, songId = songId, title = card.title, coverUrl = card.coverUrl, caption = card.caption)
                )
            }
            HomeCardKind.RANK -> {
                if (card.platform.usesPlatformRepository) {
                    val rank = resolvePlatformRank(card)
                    if (rank != null) addPlatformRankToPlayNext(rank)
                }
            }
        }
    }

    private fun resolvePlatformRank(card: HomeSectionCard): UnifiedRank? {
        val fromFeed = (_uiState.value as? HomeUiState.Success)
            ?.data?.platformState(card.platform)?.toplists
            ?.firstOrNull { platformRankEntityId(it) == card.entityId }
        if (fromFeed != null) return fromFeed
        val parsed = parsePlatformRankEntityId(card.entityId) ?: return null
        return UnifiedRank(
            platform = card.platform,
            id = "${card.platform.key}:rank:${parsed.rawRankId}",
            rawRankId = parsed.rawRankId,
            rankCid = parsed.rankCid,
            name = parsed.name.ifBlank { card.title },
            coverUrl = card.coverUrl
        )
    }

    // 返回平台无关的打开目标，供界面层导航
    fun openTargetOf(card: HomeSectionCard): HomeCardTarget {
        return when (card.kind) {
            HomeCardKind.PLAYLIST, HomeCardKind.RANK -> {
                HomeCardTarget.PlaylistEntity(entityId = card.entityId, title = card.title, isAlbum = false)
            }
            HomeCardKind.ALBUM -> {
                HomeCardTarget.PlaylistEntity(entityId = card.entityId, title = card.title, isAlbum = true)
            }
            HomeCardKind.SONG, HomeCardKind.VOICE -> HomeCardTarget.None
        }
    }

    private fun buildHomeSections(
        data: HomeFeedData,
        showRecentPlay: Boolean,
        neteasePlaylists: Map<Long, UserPlaylist>,
        platformPlaylists: Map<MusicPlatform, Map<String, UnifiedUserPlaylist>>,
        neteaseProfile: UserProfile?,
        externalBundle: ExternalCoverBundle
    ): List<HomeSection> {
        return when {
            data.browsePlatform == MusicPlatform.LOCAL -> emptyList()
            data.browsePlatform.usesPlatformRepository -> buildPlatformSections(
                platform = data.browsePlatform,
                data = data,
                showRecentPlay = showRecentPlay,
                userPlaylists = platformPlaylists[data.browsePlatform].orEmpty(),
                externalBundle = externalBundle
            )
            else -> buildNeteaseSections(data, showRecentPlay, neteasePlaylists, neteaseProfile, externalBundle)
        }
    }

    private fun buildNeteaseSections(
        data: HomeFeedData,
        showRecentPlay: Boolean,
        neteasePlaylists: Map<Long, UserPlaylist>,
        neteaseProfile: UserProfile?,
        externalBundle: ExternalCoverBundle
    ): List<HomeSection> {
        val neteaseUid = neteaseProfile?.uid
        val result = mutableListOf<HomeSection>()
        if (showRecentPlay && (data.recentPlaylists.isNotEmpty() || data.recentAlbums.isNotEmpty())) {
            val playlistCards = data.recentPlaylists.map { playlist ->
                val resolved = if (externalStore != null && playlist.id > 0L) {
                    val userPl = neteasePlaylists[playlist.id]
                    val isOwnedByMe = userPl != null && neteaseUid != null &&
                        (userPl.userId == neteaseUid || userPl.creator?.userId == neteaseUid)
                    val isLiked = if (userPl != null) {
                        isOwnedByMe && (userPl.isLikedPlaylist || isLikedSongsPlaylist(userPl.name, userPl.id, neteaseUid))
                    } else {
                        neteasePlaylists.isEmpty() &&
                            neteaseUid != null &&
                            isLikedSongsPlaylist(playlist.name, playlist.id, neteaseUid) &&
                            (playlist.creatorName.isBlank() || playlist.creatorName == neteaseProfile.nickname)
                    }
                    val remoteCover = userPl?.coverImgUrl?.takeIf { it.isNotBlank() } ?: playlist.coverUrl
                    val pid = PlaylistId.netease(playlist.id)
                    val candidates = PlaylistCoverResolver.collectNeteaseExternalCovers(
                        playlistId = playlist.id,
                        uid = neteaseUid,
                        isLikedPlaylist = isLiked,
                        legacyEntries = externalBundle.legacyEntries,
                        unifiedEntries = externalBundle.unifiedEntries
                    )
                    PlaylistCoverResolver.resolveNeteaseListCover(
                        remoteCoverUrl = remoteCover,
                        remoteTrackCount = userPl?.trackCount ?: 1,
                        trackUpdateTime = userPl?.trackUpdateTime ?: 0L,
                        updateTime = userPl?.updateTime ?: 0L,
                        isLikedPlaylist = isLiked,
                        externalEntries = candidates,
                        cachedMeta = externalBundle.coverMeta[pid]
                    )
                } else {
                    ResolvedPlaylistCover(playlist.coverUrl, overlayLikedHeart = false)
                }
                playlist.playTime to HomeSectionCard(
                    platform = MusicPlatform.NETEASE,
                    entityId = playlist.id.toString(),
                    kind = HomeCardKind.PLAYLIST,
                    title = playlist.name,
                    coverUrl = resolved.coverUrl,
                    caption = playlist.creatorName,
                    overlayLikedHeart = resolved.overlayLikedHeart
                )
            }
            val albumCards = data.recentAlbums.map { album ->
                album.playTime to HomeSectionCard(
                    platform = MusicPlatform.NETEASE,
                    entityId = album.id.toString(),
                    kind = HomeCardKind.ALBUM,
                    title = album.name,
                    coverUrl = album.coverUrl,
                    caption = album.artistName
                )
            }
            result += HomeSection.Quick(
                items = (playlistCards + albumCards).sortedByDescending { it.first }.map { it.second }
            )
        }
        if (data.dailySongs.isNotEmpty()) {
            result += HomeSection.Daily(
                items = data.dailySongs.map { song ->
                    HomeSectionCard(
                        platform = MusicPlatform.NETEASE,
                        entityId = song.id.toString(),
                        kind = HomeCardKind.SONG,
                        title = song.name,
                        coverUrl = song.al.picUrl,
                        caption = song.ar.joinToString(" / ") { it.name }
                    )
                },
                platform = MusicPlatform.NETEASE
            )
        }
        if (data.shelves.isEmpty() && data.recommendPlaylists.isNotEmpty()) {
            result += HomeSection.Shelf(
                blockCode = "recommend",
                title = AppI18n.current.home.shelfRecommendPlaylists,
                cards = data.recommendPlaylists.map { playlist ->
                    HomeSectionCard(
                        platform = MusicPlatform.NETEASE,
                        entityId = playlist.id.toString(),
                        kind = HomeCardKind.PLAYLIST,
                        title = playlist.name,
                        coverUrl = playlist.picUrl,
                        caption = ""
                    )
                }
            )
        }
        data.shelves.forEach { shelf ->
            result += HomeSection.Shelf(
                blockCode = shelf.blockCode,
                title = shelf.title,
                showRank = shelf.showRank,
                cards = shelf.cards.map { card ->
                    when (card) {
                        is HomeCard.Playlist -> HomeSectionCard(
                            platform = MusicPlatform.NETEASE,
                            entityId = card.id.toString(),
                            kind = HomeCardKind.PLAYLIST,
                            title = card.title,
                            coverUrl = card.coverUrl,
                            caption = card.caption
                        )
                        is HomeCard.Album -> HomeSectionCard(
                            platform = MusicPlatform.NETEASE,
                            entityId = card.id.toString(),
                            kind = HomeCardKind.ALBUM,
                            title = card.title,
                            coverUrl = card.coverUrl,
                            caption = card.caption
                        )
                        is HomeCard.Song -> HomeSectionCard(
                            platform = MusicPlatform.NETEASE,
                            entityId = card.id.toString(),
                            kind = HomeCardKind.SONG,
                            title = card.title,
                            coverUrl = card.coverUrl,
                            caption = card.caption,
                            artist = card.artist
                        )
                        is HomeCard.Voice -> HomeSectionCard(
                            platform = MusicPlatform.NETEASE,
                            entityId = card.id.toString(),
                            kind = HomeCardKind.VOICE,
                            title = card.title,
                            coverUrl = card.coverUrl,
                            caption = card.caption,
                            voiceSongId = card.songId
                        )
                    }
                }
            )
        }
        return result
    }

    private fun platformRecentOf(
        platform: MusicPlatform,
        all: List<LocalRecentPlaylist>,
        accountKey: String?
    ): List<LocalRecentPlaylist> {
        if (accountKey == null) return emptyList()
        return all.filter { it.platform == platform && it.accountKey == accountKey }
            .sortedByDescending { it.playTime }
            .take(PLATFORM_RECENT_LIMIT)
    }

    private fun buildPlatformSections(
        platform: MusicPlatform,
        data: HomeFeedData,
        showRecentPlay: Boolean,
        userPlaylists: Map<String, UnifiedUserPlaylist>,
        externalBundle: ExternalCoverBundle
    ): List<HomeSection> {
        val state = data.platformState(platform) ?: return emptyList()
        val result = mutableListOf<HomeSection>()
        if (showRecentPlay) {
            val recentCards = state.recentPlaylists.take(PLATFORM_RECENT_LIMIT).map { item ->
                val (kind, entityId) = when (item.kind) {
                    PlaySource.Kind.ALBUM -> HomeCardKind.ALBUM to com.lin0721.linmusic.core.platform.AlbumId.of(platform, item.effectiveRawId).canonical
                    PlaySource.Kind.RANK -> HomeCardKind.RANK to item.effectiveRawId
                    PlaySource.Kind.PLAYLIST, PlaySource.Kind.RADIO -> HomeCardKind.PLAYLIST to PlaylistId.of(platform, item.effectiveRawId).canonical
                }
                val resolved = if (item.kind == PlaySource.Kind.PLAYLIST && externalStore != null) {
                    val pid = PlaylistId.of(platform, item.effectiveRawId)
                    val userPl = userPlaylists[pid.canonical]
                    val remoteCover = if (userPl != null) userPl.coverUrl else item.coverUrl
                    PlaylistCoverResolver.resolveKugouListCover(
                        remoteCoverUrl = remoteCover,
                        hasCustomCover = userPl?.hasCustomCover ?: false,
                        remoteTrackCount = userPl?.trackCount ?: 1,
                        remoteTopTrackAt = userPl?.remoteTopTrackAt ?: 0L,
                        unifiedEntries = externalBundle.unifiedEntries[pid].orEmpty(),
                        cachedMeta = externalBundle.coverMeta[pid]
                    )
                } else {
                    ResolvedPlaylistCover(item.coverUrl, overlayLikedHeart = false)
                }
                HomeSectionCard(
                    platform = platform,
                    entityId = entityId,
                    kind = kind,
                    title = item.name,
                    coverUrl = resolved.coverUrl,
                    overlayLikedHeart = resolved.overlayLikedHeart
                )
            }
            if (recentCards.isNotEmpty()) {
                result += HomeSection.Quick(items = recentCards)
            }
        }

        if (state.dailySongs.isNotEmpty()) {
            result += HomeSection.Daily(
                items = state.dailySongs.map { daily ->
                    HomeSectionCard(
                        platform = platform,
                        entityId = daily.track.id.canonical,
                        kind = HomeCardKind.SONG,
                        title = daily.track.name,
                        coverUrl = daily.track.coverUrl,
                        caption = daily.track.artists.joinToString(" / ") { it.name }
                    )
                },
                platform = platform
            )
        }
        val homeStrings = AppI18n.current.home
        if (state.discoverTracks.isNotEmpty()) {
            result += HomeSection.Shelf(
                blockCode = "${platform.key}_discover_tracks",
                title = homeStrings.shelfDiscoverNewSongs,
                cards = state.discoverTracks.map { it.toHomeSongCard() }
            )
        }
        if (state.newSongs.isNotEmpty()) {
            result += HomeSection.Shelf(
                blockCode = "${platform.key}_new_songs",
                title = homeStrings.shelfNewSongExpress,
                cards = state.newSongs.map { it.toHomeSongCard() }
            )
        }
        val styleRec = state.styleRecommend
        if (styleRec != null && styleRec.tracks.isNotEmpty()) {
            val styleTitle = if (styleRec.title.isNotBlank()) {
                homeStrings.shelfStyleRecommendTitled(styleRec.title)
            } else {
                homeStrings.shelfStyleRecommend
            }
            result += HomeSection.Shelf(
                blockCode = "${platform.key}_style_recommend",
                title = styleTitle,
                cards = styleRec.tracks.map { it.toHomeSongCard() }
            )
        }
        if (state.playlists.isNotEmpty()) {
            result += HomeSection.Shelf(
                blockCode = "${platform.key}_playlists",
                title = homeStrings.shelfRecommendPlaylists,
                cards = state.playlists.map { playlist ->
                    HomeSectionCard(
                        platform = platform,
                        entityId = playlist.id.canonical,
                        kind = HomeCardKind.PLAYLIST,
                        title = playlist.name,
                        coverUrl = playlist.coverUrl,
                        caption = playlist.creator?.nickname.orEmpty()
                    )
                }
            )
        }
        if (state.newAlbums.isNotEmpty()) {
            result += HomeSection.Shelf(
                blockCode = "${platform.key}_new_albums",
                title = homeStrings.shelfNewAlbums,
                cards = state.newAlbums.mapNotNull { album ->
                    val entityId = album.id?.canonical ?: return@mapNotNull null
                    HomeSectionCard(
                        platform = platform,
                        entityId = entityId,
                        kind = HomeCardKind.ALBUM,
                        title = album.name,
                        coverUrl = album.coverUrl,
                        caption = album.artists.joinToString(" / ") { it.name }
                    )
                }
            )
        }
        if (state.toplists.isNotEmpty()) {
            result += HomeSection.Shelf(
                blockCode = "${platform.key}_toplists",
                title = PlatformMessages.toplistsShelfTitle(platform),
                showRank = true,
                cards = state.toplists.map { rank ->
                    HomeSectionCard(
                        platform = platform,
                        entityId = platformRankEntityId(rank),
                        kind = HomeCardKind.RANK,
                        title = rank.name,
                        coverUrl = rank.coverUrl,
                        caption = rank.updateFrequency
                    )
                }
            )
        }
        return result
    }

    // 按所属货架的卡片顺序取曲目；无货架上下文时只取该曲
    private fun resolvePlatformShelfTracks(
        data: HomeFeedData,
        platform: MusicPlatform,
        entityId: String,
        shelfCards: List<HomeSectionCard>
    ): List<UnifiedTrack> {
        val state = data.platformState(platform) ?: return emptyList()
        val byId = sequenceOf(
            state.discoverTracks,
            state.newSongs,
            state.styleRecommend?.tracks.orEmpty(),
            state.dailySongs.map { it.track }
        ).flatten().associateBy { it.id.canonical }
        if (shelfCards.isEmpty()) return listOfNotNull(byId[entityId])
        return shelfCards.mapNotNull { byId[it.entityId] }
    }

    private fun UnifiedTrack.toHomeSongCard(): HomeSectionCard = HomeSectionCard(
        platform = platform,
        entityId = id.canonical,
        kind = HomeCardKind.SONG,
        title = name,
        coverUrl = coverUrl,
        caption = artists.joinToString(" / ") { it.name }
    )
}

private const val PLATFORM_RECENT_LIMIT = 8
