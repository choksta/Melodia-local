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
import com.lin0721.linmusic.core.platform.repository.UnifiedScene
import com.lin0721.linmusic.core.preferences.SettingsPreferences
import com.lin0721.linmusic.core.source.MusicPlatform
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch

// 酷狗歌单一级分类里承载场景专区的分类名，由接口下发
const val KUGOU_SCENE_CATEGORY_NAME = "场景"

sealed interface PlatformSceneUiState {
    data object Loading : PlatformSceneUiState
    data object Empty : PlatformSceneUiState
    data object Disabled : PlatformSceneUiState
    data class Error(val message: String) : PlatformSceneUiState
    data class Success(val scenes: List<UnifiedScene>) : PlatformSceneUiState
}

// 酷狗场景专区列表 ViewModel
class PlatformSceneViewModel(
    private val discoverRepository: PlatformDiscoverRepository,
    private val userPreferences: UserPreferences,
    private val resourceProvider: ResourceProvider,
    val platform: MusicPlatform = MusicPlatform.KUGOU,
    private val settingsPreferences: SettingsPreferences? = null,
    private val enablement: PlatformEnablement? = null,
    private val platformEnabledFlow: Flow<Boolean>? =
        enablement?.observe(platform) ?: settingsPreferences?.let { PlatformEnablement(it).observe(platform) }
) : ViewModel() {

    private val _uiState = MutableStateFlow<PlatformSceneUiState>(PlatformSceneUiState.Loading)
    val uiState: StateFlow<PlatformSceneUiState> = _uiState.asStateFlow()

    private var hasActivated = false
    private var accountInitialized = false
    private var lastAccountId: AccountId? = null
    private var loadSeq = 0L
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
                    if (hasActivated) load()
                }
            }
        }
        platformEnabledFlow?.let { flow ->
            viewModelScope.launch {
                flow.collect { enabled ->
                    if (!enabled) {
                        loadJob?.cancel()
                        _uiState.value = PlatformSceneUiState.Disabled
                    } else if (_uiState.value is PlatformSceneUiState.Disabled && hasActivated) {
                        load()
                    }
                }
            }
        }
    }

    fun loadIfNeeded() {
        hasActivated = true
        if (_uiState.value is PlatformSceneUiState.Success || loadJob?.isActive == true) return
        load()
    }

    fun refresh() = load()

    fun load() {
        hasActivated = true
        loadJob?.cancel()
        val seq = ++loadSeq
        _uiState.value = PlatformSceneUiState.Loading

        loadJob = viewModelScope.launch {
            if (!isPlatformEnabled()) {
                _uiState.value = PlatformSceneUiState.Disabled
                return@launch
            }
            val result = runCatchingCancellable {
                discoverRepository.getScenes(platform).first().getOrThrow()
            }
            if (seq != loadSeq) return@launch
            result.fold(
                onSuccess = { scenes ->
                    _uiState.value = if (scenes.isEmpty()) {
                        PlatformSceneUiState.Empty
                    } else {
                        PlatformSceneUiState.Success(scenes)
                    }
                },
                onFailure = { error ->
                    _uiState.value = PlatformSceneUiState.Error(error.toUserMessage(resourceProvider))
                }
            )
        }
    }

    // 去掉已有场景专区覆盖的重复标签；对应专区未下发时保留
    fun remainingTags(children: List<UnifiedPlaylistTag>): List<UnifiedPlaylistTag> {
        val scenes = (_uiState.value as? PlatformSceneUiState.Success)?.scenes ?: return children
        val sceneIds = scenes.mapTo(HashSet()) { it.id }
        val coveredNames = HashSet<String>()
        SCENE_COVERED_TAG_NAMES.forEach { (sceneId, names) ->
            if (sceneId in sceneIds) coveredNames.addAll(names)
        }
        return if (coveredNames.isEmpty()) children else children.filterNot { it.name in coveredNames }
    }

    private suspend fun isPlatformEnabled(): Boolean =
        platformEnabledFlow?.first() ?: true

    private companion object {
        val SCENE_COVERED_TAG_NAMES: Map<Long, Set<String>> = mapOf(
            1L to setOf("睡前"),
            17L to setOf("车载"),
            5L to setOf("学习", "工作"),
            3L to setOf("运动"),
            7L to setOf("店铺"),
            18L to setOf("婚礼")
        )
    }
}
