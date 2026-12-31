package com.lin0721.linmusic.core.comment.domain

import com.lin0721.linmusic.core.auth.StoredAccount
import com.lin0721.linmusic.core.auth.UserPreferences
import com.lin0721.linmusic.core.auth.UserProfile
import com.lin0721.linmusic.core.comment.data.CommentRepository
import com.lin0721.linmusic.core.comment.data.CommentSortType
import com.lin0721.linmusic.core.comment.data.qqSongThreadId
import com.lin0721.linmusic.core.comment.ui.CommentsState
import com.lin0721.linmusic.core.i18n.AppI18n
import com.lin0721.linmusic.core.model.CommentItem
import com.lin0721.linmusic.core.model.CommentUser
import com.lin0721.linmusic.core.network.ResourceProvider
import com.lin0721.linmusic.core.platform.BrowsablePlatforms
import com.lin0721.linmusic.core.platform.PlatformEnablement
import com.lin0721.linmusic.core.platform.PlatformMessages
import com.lin0721.linmusic.core.platform.observeActiveAccounts
import com.lin0721.linmusic.core.platform.repository.CommentTarget
import com.lin0721.linmusic.core.platform.repository.PlatformCommentRouter
import com.lin0721.linmusic.core.platform.toLegacyExternalTrackOrNull
import com.lin0721.linmusic.core.platform.toUnified
import com.lin0721.linmusic.core.platform.usesPlatformRepository
import com.lin0721.linmusic.core.source.ExternalTrack
import com.lin0721.linmusic.core.source.MusicPlatform
import com.lin0721.linmusic.core.source.QQSongIdResolver
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

// 全局单曲评论控制器：独立于播放器与歌单控制器，供 Android 与桌面端共用
class SongCommentController(
    private val scope: CoroutineScope,
    commentRepository: CommentRepository,
    resourceProvider: ResourceProvider,
    private val userPreferences: UserPreferences,
    private val qqSongIdResolver: QQSongIdResolver,
    private val platformCommentRouter: PlatformCommentRouter? = null,
    private val platformEnablement: PlatformEnablement = PlatformEnablement.AlwaysEnabled
) {
    private val _toastEvent = MutableSharedFlow<String>(extraBufferCapacity = 8)
    val toastEvent: SharedFlow<String> = _toastEvent.asSharedFlow()

    private val commentsController = CommentsSectionController(
        scope = scope,
        repository = commentRepository,
        onToast = { message -> _toastEvent.emit(message) },
        resourceProvider = resourceProvider,
        platformCommentRouter = platformCommentRouter
    )

    private val _activeRequest = MutableStateFlow<SongCommentRequest?>(null)
    val activeRequest: StateFlow<SongCommentRequest?> = _activeRequest.asStateFlow()

    val commentsState: StateFlow<CommentsState> = commentsController.commentsState
    val composerState: StateFlow<CommentComposerState> = commentsController.composerState
    val floorState: StateFlow<CommentFloorState> = commentsController.floorState
    val commentTargetVersion: StateFlow<Int> = commentsController.targetVersion

    val userProfile: StateFlow<UserProfile?> = userPreferences.userProfile.stateIn(
        scope = scope,
        started = SharingStarted.WhileSubscribed(5000),
        initialValue = null
    )

    val platformAccounts: StateFlow<Map<MusicPlatform, StoredAccount?>> =
        userPreferences.observeActiveAccounts(BrowsablePlatforms).stateIn(
            scope = scope,
            started = SharingStarted.WhileSubscribed(5000),
            initialValue = emptyMap()
        )

    val activePlatform: MusicPlatform
        get() = commentsController.activePlatform

    private var resolveJob: Job? = null
    // 递增令牌，避免快速切歌时已被取代的异步解析结果写回新曲目状态
    private var requestToken: Long = 0L

    fun open(request: SongCommentRequest) {
        val previous = _activeRequest.value
        resolveJob?.cancel()
        val token = ++requestToken
        _activeRequest.value = request

        if (previous != request || commentsState.value !is CommentsState.Success) {
            commentsController.reset()
        } else {
            commentsController.resetTransientUi()
        }

        resolveJob = scope.launch {
            resolveAndLoad(request, token)
        }
    }

    fun close() {
        resolveJob?.cancel()
        resolveJob = null
        requestToken++
        commentsController.reset()
        _activeRequest.value = null
    }

    fun retry() {
        if (commentsController.hasActiveSource()) {
            commentsController.retry()
        } else {
            _activeRequest.value?.let(::open)
        }
    }

    fun likeComment(comment: CommentItem) {
        scope.launch {
            if (activePlatform.usesPlatformRepository) {
                // QQ 点赞需登录，先给出登录提示；酷狗不支持点赞的提示由 commentsController 统一发出
                if (activePlatform == MusicPlatform.QQ && resolveCommentAuthor() == null) return@launch
                commentsController.like(comment)
                return@launch
            }
            if (resolveCommentAuthor() == null) return@launch
            commentsController.like(comment)
        }
    }

    fun changeSort(sortType: CommentSortType) = commentsController.changeSort(sortType)

    fun loadMore() = commentsController.loadMore()

    fun submitComment(content: String) {
        if (!commentsController.hasActiveSource()) return
        scope.launch {
            val author = resolveCommentAuthor() ?: return@launch
            commentsController.submitComment(content, author)
        }
    }

    fun submitCommentReply(parentCommentId: Long, content: String) {
        if (!commentsController.hasActiveSource()) return
        scope.launch {
            val author = resolveCommentAuthor() ?: return@launch
            commentsController.submitReply(parentCommentId, content, author)
        }
    }

    fun deleteCommentItem(comment: CommentItem) = commentsController.deleteComment(comment)

    fun openCommentFloor(comment: CommentItem) = commentsController.openFloor(comment)

    fun retryCommentFloor() = commentsController.retryFloor()
    fun loadMoreCommentFloor() = commentsController.loadMoreFloor()

    fun closeCommentFloor() = commentsController.closeFloor()

    private suspend fun resolveAndLoad(request: SongCommentRequest, token: Long) {
        when (val target = request.target) {
            is SongCommentTarget.Netease -> {
                if (token != requestToken) return
                commentsController.load("R_SO_4_${target.songId}")
            }
            is SongCommentTarget.Unified -> {
                val track = target.track
                val neteaseId = track.id.neteaseIdOrNull()?.takeIf { it > 0L }
                if (neteaseId != null) {
                    if (token != requestToken) return
                    commentsController.load("R_SO_4_$neteaseId")
                    return
                }
                val platform = track.platform
                if ((platform == MusicPlatform.KUGOU || platform == MusicPlatform.QQ) &&
                    platformCommentRouter != null &&
                    platformEnablement.isEnabled(platform)
                ) {
                    if (token != requestToken) return
                    val qqSongId = if (platform == MusicPlatform.QQ) {
                        track.qqSongId?.takeIf { it > 0L }
                            ?: track.toLegacyExternalTrackOrNull()?.let { qqSongIdResolver.resolve(it) }
                    } else {
                        null
                    }
                    if (token != requestToken) return
                    commentsController.loadTarget(
                        CommentTarget.TrackTarget(
                            trackId = track.id,
                            kugouMixSongId = track.kugouMeta?.mixSongId,
                            qqSongId = qqSongId,
                            title = track.name.ifBlank { request.title },
                            artists = track.artistNames.ifBlank { request.artist }
                        )
                    )
                    return
                }
                val external = track.toLegacyExternalTrackOrNull()
                if (external != null) {
                    loadExternal(external, request, token)
                } else if (token == requestToken) {
                    commentsController.load(qqSongThreadId(0L))
                }
            }
            is SongCommentTarget.External -> loadExternal(target.track, request, token)
        }
    }

    private suspend fun loadExternal(track: ExternalTrack, request: SongCommentRequest, token: Long) {
        val platform = track.platform
        if (platform == MusicPlatform.KUGOU &&
            platformCommentRouter != null &&
            platformEnablement.isEnabled(MusicPlatform.KUGOU)
        ) {
            if (token != requestToken) return
            val unified = track.toUnified()
            commentsController.loadTarget(
                CommentTarget.TrackTarget(
                    trackId = unified.id,
                    kugouMixSongId = unified.kugouMeta?.mixSongId,
                    title = track.name.ifBlank { request.title },
                    artists = track.artists.ifBlank { request.artist }
                )
            )
            return
        }
        if (platform == MusicPlatform.QQ &&
            platformCommentRouter != null &&
            platformEnablement.isEnabled(MusicPlatform.QQ)
        ) {
            val qqSongId = track.qqSongId?.takeIf { it > 0L } ?: qqSongIdResolver.resolve(track)
            if (token != requestToken) return
            val unified = track.toUnified()
            commentsController.loadTarget(
                CommentTarget.TrackTarget(
                    trackId = unified.id,
                    qqSongId = qqSongId,
                    title = track.name.ifBlank { request.title },
                    artists = track.artists.ifBlank { request.artist }
                )
            )
            return
        }
        val resolvedId = qqSongIdResolver.resolve(track)
        if (token != requestToken) return
        commentsController.load(qqSongThreadId(resolvedId ?: 0L))
    }

    private suspend fun resolveCommentAuthor(): CommentUser? {
        val platform = commentsController.activePlatform
        return if (platform.usesPlatformRepository) {
            val account = userPreferences.activeAccountOf(platform).first()
            if (account == null) {
                _toastEvent.emit(PlatformMessages.loginPlatformFirstHomeToast(platform))
                null
            } else {
                CommentUser(
                    userId = account.uid,
                    nickname = account.nickname,
                    avatarUrl = account.avatarUrl,
                    platform = platform
                )
            }
        } else {
            val profile = userPreferences.userProfile.first()
            if (profile == null) {
                _toastEvent.emit(AppI18n.current.home.toastLoginAccountFirst)
                null
            } else {
                CommentUser(
                    userId = profile.uid,
                    nickname = profile.nickname,
                    avatarUrl = profile.avatarUrl
                )
            }
        }
    }
}
