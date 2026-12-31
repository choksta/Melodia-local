package com.lin0721.linmusic.feature.music.ui

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.lin0721.linmusic.core.auth.UserPreferences
import com.lin0721.linmusic.core.i18n.AppI18n
import com.lin0721.linmusic.core.i18n.strings.HomeStrings
import com.lin0721.linmusic.core.kugou.runCatchingCancellable
import com.lin0721.linmusic.core.network.ResourceProvider
import com.lin0721.linmusic.core.network.toUserMessage
import com.lin0721.linmusic.core.platform.AccountId
import com.lin0721.linmusic.core.platform.PlatformEnablement
import com.lin0721.linmusic.core.platform.PlatformMessages
import com.lin0721.linmusic.core.platform.repository.PlatformDiscoverRepository
import com.lin0721.linmusic.core.platform.repository.UnifiedRank
import com.lin0721.linmusic.core.platform.repository.UnifiedRankTracksPage
import com.lin0721.linmusic.core.player.PlaySource
import com.lin0721.linmusic.core.player.PlaybackController
import com.lin0721.linmusic.core.player.QueueItem
import com.lin0721.linmusic.core.preferences.SettingsPreferences
import com.lin0721.linmusic.core.source.MusicPlatform
import com.lin0721.linmusic.feature.playlist.ui.platformRankEntityId
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

data class PlatformRankGroup(
    val key: Int,
    val name: String,
    val ranks: List<UnifiedRank>
) {
    // 酷狗只下发分组编号，标题随界面语言取；QQ 用服务端组名
    fun title(strings: HomeStrings): String = name.ifBlank {
        when (key) {
            5 -> strings.rankGroupGenre
            2 -> strings.rankGroupRegion
            3 -> strings.rankGroupFeature
            4 -> strings.rankGroupGlobal
            else -> strings.rankGroupHot
        }
    }
}

sealed interface PlatformRankDetailState {
    data object Loading : PlatformRankDetailState
    data class Error(val message: String) : PlatformRankDetailState
    data class Success(val page: UnifiedRankTracksPage) : PlatformRankDetailState
}

data class PlatformFeaturedRank(
    val ranks: List<UnifiedRank>,
    val selectedRankId: Long,
    val detail: PlatformRankDetailState
)

sealed interface PlatformRankUiState {
    data object Loading : PlatformRankUiState
    data object Empty : PlatformRankUiState
    data object Disabled : PlatformRankUiState
    data class Error(val message: String) : PlatformRankUiState
    data class Success(
        val groups: List<PlatformRankGroup> = emptyList(),
        val selectedGroupKey: Int = 0,
        val featured: PlatformFeaturedRank? = null
    ) : PlatformRankUiState
}

// 供 HomeViewModel 与 PlatformRankViewModel 共用的榜单播放入口
internal suspend fun playPlatformRankTracks(
    discoverRepository: PlatformDiscoverRepository,
    playbackController: PlaybackController,
    resourceProvider: ResourceProvider,
    rank: UnifiedRank,
    startIndex: Int = 0,
    onToast: suspend (String) -> Unit
) {
    discoverRepository.getRankTracks(rank, page = 1, pageSize = 50).first().fold(
        onSuccess = { page ->
            if (page.tracks.isEmpty()) {
                onToast(AppI18n.current.home.toastToplistEmpty)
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
                playbackController.playQueue(
                    queueItems,
                    startIndex.coerceIn(0, queueItems.size - 1),
                    rank.name,
                    source
                )
            }
        },
        onFailure = { onToast(it.toUserMessage(resourceProvider)) }
    )
}

// 酷狗与 QQ 首页「榜单」页 ViewModel：无需登录，懒加载并缓存 QQ 巅峰榜详情
class PlatformRankViewModel(
    private val discoverRepository: PlatformDiscoverRepository,
    private val playbackController: PlaybackController,
    private val userPreferences: UserPreferences,
    private val resourceProvider: ResourceProvider,
    val platform: MusicPlatform = MusicPlatform.KUGOU,
    private val settingsPreferences: SettingsPreferences? = null,
    private val enablement: PlatformEnablement? = null,
    private val platformEnabledFlow: Flow<Boolean>? =
        enablement?.observe(platform) ?: settingsPreferences?.let { PlatformEnablement(it).observe(platform) }
) : ViewModel() {

    private val _uiState = MutableStateFlow<PlatformRankUiState>(PlatformRankUiState.Loading)
    val uiState: StateFlow<PlatformRankUiState> = _uiState.asStateFlow()

    private val _isRefreshing = MutableStateFlow(false)
    val isRefreshing: StateFlow<Boolean> = _isRefreshing.asStateFlow()

    private val _toastEvent = MutableSharedFlow<String>()
    val toastEvent: SharedFlow<String> = _toastEvent.asSharedFlow()

    private val featuredDetailCache = HashMap<Long, UnifiedRankTracksPage>()
    private var hasActivated = false
    private var accountInitialized = false
    private var lastAccountId: AccountId? = null
    private var loadSeq = 0L
    private var detailSeq = 0L
    private var loadJob: Job? = null
    private var detailJob: Job? = null
    private var refreshJob: Job? = null
    private var playJob: Job? = null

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
                        load()
                    }
                }
            }
        }
        platformEnabledFlow?.let { flow ->
            viewModelScope.launch {
                flow.collect { enabled ->
                    if (!enabled) {
                        cancelAllJobs()
                        featuredDetailCache.clear()
                        _uiState.value = PlatformRankUiState.Disabled
                    } else if (_uiState.value is PlatformRankUiState.Disabled && hasActivated) {
                        load()
                    }
                }
            }
        }
    }

    fun loadIfNeeded() {
        hasActivated = true
        if (_uiState.value is PlatformRankUiState.Success || loadJob?.isActive == true) return
        load()
    }

    fun load() {
        hasActivated = true
        cancelAllJobs()
        featuredDetailCache.clear()
        val seq = ++loadSeq
        _uiState.value = PlatformRankUiState.Loading

        loadJob = viewModelScope.launch {
            if (!isPlatformEnabled()) {
                _uiState.value = PlatformRankUiState.Disabled
                return@launch
            }
            val result = runCatchingCancellable {
                discoverRepository.getRankList(platform).first().getOrThrow()
            }
            if (seq != loadSeq) return@launch

            result.fold(
                onSuccess = { ranks ->
                    if (ranks.isEmpty()) {
                        _uiState.value = PlatformRankUiState.Empty
                        return@fold
                    }
                    val (groups, featured) = groupRanks(ranks)
                    if (groups.isEmpty() && featured == null) {
                        _uiState.value = PlatformRankUiState.Empty
                        return@fold
                    }
                    val initialGroupKey = groups.firstOrNull()?.key ?: 0
                    _uiState.value = PlatformRankUiState.Success(
                        groups = groups,
                        selectedGroupKey = initialGroupKey,
                        featured = featured
                    )
                    featured?.ranks?.firstOrNull()?.let { firstRank ->
                        loadFeaturedDetail(firstRank)
                    }
                },
                onFailure = { error ->
                    _uiState.value = PlatformRankUiState.Error(error.toUserMessage(resourceProvider))
                }
            )
        }
    }

    // 下拉刷新：保留已显示的内容和选中项，成功后整体替换，失败只提示
    fun refresh() {
        if (_uiState.value !is PlatformRankUiState.Success) {
            load()
            return
        }
        if (refreshJob?.isActive == true) return
        refreshJob = viewModelScope.launch {
            _isRefreshing.value = true
            try {
                val (groups, featured) = runCatchingCancellable {
                    groupRanks(discoverRepository.getRankList(platform).first().getOrThrow())
                }.getOrElse { error ->
                    _toastEvent.emit(error.toUserMessage(resourceProvider))
                    return@launch
                }
                val shown = _uiState.value as? PlatformRankUiState.Success ?: return@launch
                if (groups.isEmpty() && featured == null) return@launch
                val target = featured?.ranks?.firstOrNull { it.rawRankId == shown.featured?.selectedRankId }
                    ?: featured?.ranks?.firstOrNull()
                val page = target?.let { rank ->
                    runCatchingCancellable {
                        discoverRepository.getRankTracks(rank, page = 1, pageSize = FEATURED_DETAIL_SIZE).first().getOrThrow()
                    }.getOrNull()
                }
                featuredDetailCache.clear()
                if (target != null && page != null) featuredDetailCache[target.rawRankId] = page
                applyRefreshed(groups, featured)
            } finally {
                _isRefreshing.value = false
            }
        }
    }

    // 刷新期间用户可能切过分组或榜单，以当前选中项为准
    private fun applyRefreshed(groups: List<PlatformRankGroup>, featured: PlatformFeaturedRank?) {
        val shown = _uiState.value as? PlatformRankUiState.Success ?: return
        val selected = featured?.ranks?.firstOrNull { it.rawRankId == shown.featured?.selectedRankId }
            ?: featured?.ranks?.firstOrNull()
        val cached = selected?.let { featuredDetailCache[it.rawRankId] }
        val keepsSelection = selected != null && selected.rawRankId == shown.featured?.selectedRankId
        _uiState.value = PlatformRankUiState.Success(
            groups = groups,
            selectedGroupKey = shown.selectedGroupKey.takeIf { key -> groups.any { it.key == key } }
                ?: groups.firstOrNull()?.key ?: 0,
            featured = if (featured == null || selected == null) null else featured.copy(
                selectedRankId = selected.rawRankId,
                detail = when {
                    cached != null -> PlatformRankDetailState.Success(cached)
                    keepsSelection -> shown.featured?.detail ?: PlatformRankDetailState.Loading
                    else -> PlatformRankDetailState.Loading
                }
            )
        )
        if (selected != null && cached == null && !keepsSelection) loadFeaturedDetail(selected)
    }

    fun selectGroup(key: Int) {
        _uiState.update { state ->
            if (state !is PlatformRankUiState.Success || state.groups.none { it.key == key }) {
                state
            } else {
                state.copy(selectedGroupKey = key)
            }
        }
    }

    fun selectFeatured(rankId: Long) {
        val state = _uiState.value as? PlatformRankUiState.Success ?: return
        val featured = state.featured ?: return
        val targetRank = featured.ranks.firstOrNull { it.rawRankId == rankId } ?: return
        val cached = featuredDetailCache[rankId]
        if (cached != null) {
            detailJob?.cancel()
            detailSeq++
            _uiState.value = state.copy(
                featured = featured.copy(
                    selectedRankId = rankId,
                    detail = PlatformRankDetailState.Success(cached)
                )
            )
            return
        }
        _uiState.value = state.copy(
            featured = featured.copy(
                selectedRankId = rankId,
                detail = PlatformRankDetailState.Loading
            )
        )
        loadFeaturedDetail(targetRank)
    }

    fun retryFeatured() {
        val state = _uiState.value as? PlatformRankUiState.Success ?: return
        val featured = state.featured ?: return
        val targetRank = featured.ranks.firstOrNull { it.rawRankId == featured.selectedRankId } ?: return
        _uiState.value = state.copy(
            featured = featured.copy(detail = PlatformRankDetailState.Loading)
        )
        loadFeaturedDetail(targetRank)
    }

    fun playRank(rank: UnifiedRank, startIndex: Int = 0) {
        playJob?.cancel()
        playJob = viewModelScope.launch {
            if (!isPlatformEnabled()) {
                _toastEvent.emit(PlatformMessages.searchDisabledError(platform))
                return@launch
            }
            playPlatformRankTracks(
                discoverRepository = discoverRepository,
                playbackController = playbackController,
                resourceProvider = resourceProvider,
                rank = rank,
                startIndex = startIndex,
                onToast = { _toastEvent.emit(it) }
            )
        }
    }

    fun entityIdOf(rank: UnifiedRank): String = platformRankEntityId(rank)

    private fun loadFeaturedDetail(rank: UnifiedRank) {
        val rankId = rank.rawRankId
        detailJob?.cancel()
        val seq = ++detailSeq
        detailJob = viewModelScope.launch {
            if (!isPlatformEnabled()) {
                _uiState.value = PlatformRankUiState.Disabled
                return@launch
            }
            val result = runCatchingCancellable {
                discoverRepository.getRankTracks(rank, page = 1, pageSize = FEATURED_DETAIL_SIZE).first().getOrThrow()
            }
            if (seq != detailSeq) return@launch
            result.fold(
                onSuccess = { page ->
                    featuredDetailCache[rankId] = page
                    updateFeaturedDetail(rankId, PlatformRankDetailState.Success(page))
                },
                onFailure = { error ->
                    updateFeaturedDetail(rankId, PlatformRankDetailState.Error(error.toUserMessage(resourceProvider)))
                }
            )
        }
    }

    private fun updateFeaturedDetail(rankId: Long, detail: PlatformRankDetailState) {
        _uiState.update { state ->
            val current = state as? PlatformRankUiState.Success ?: return@update state
            val featured = current.featured ?: return@update state
            if (featured.selectedRankId != rankId) return@update state
            current.copy(featured = featured.copy(detail = detail))
        }
    }

    private fun groupRanks(ranks: List<UnifiedRank>): Pair<List<PlatformRankGroup>, PlatformFeaturedRank?> {
        return if (platform == MusicPlatform.QQ) {
            val featuredRanks = ranks.filter { it.groupId == QQ_FEATURED_GROUP_ID }
            val featured = featuredRanks.firstOrNull()?.let { first ->
                PlatformFeaturedRank(
                    ranks = featuredRanks,
                    selectedRankId = first.rawRankId,
                    detail = PlatformRankDetailState.Loading
                )
            }
            val otherGroups = ranks
                .filter { it.groupId != QQ_FEATURED_GROUP_ID }
                .groupBy { it.groupId }
                .entries
                .map { (groupId, items) ->
                    PlatformRankGroup(
                        key = groupId,
                        name = items.firstOrNull { it.groupName.isNotBlank() }?.groupName.orEmpty(),
                        ranks = items
                    )
                }
            otherGroups to featured
        } else {
            val byGroup = ranks.groupBy { rank ->
                rank.groupId.takeIf { it in KUGOU_GROUP_ORDER } ?: KUGOU_HOT_GROUP_ID
            }
            val groups = KUGOU_GROUP_ORDER.mapNotNull { key ->
                byGroup[key]?.let { PlatformRankGroup(key = key, name = "", ranks = it) }
            }
            groups to null
        }
    }

    private suspend fun isPlatformEnabled(): Boolean =
        platformEnabledFlow?.first() ?: true

    private fun cancelAllJobs() {
        loadJob?.cancel()
        detailJob?.cancel()
        refreshJob?.cancel()
    }

    private companion object {
        const val QQ_FEATURED_GROUP_ID = 0
        const val KUGOU_HOT_GROUP_ID = 1
        const val FEATURED_DETAIL_SIZE = 50
        val KUGOU_GROUP_ORDER = listOf(1, 5, 2, 3, 4)
    }
}
