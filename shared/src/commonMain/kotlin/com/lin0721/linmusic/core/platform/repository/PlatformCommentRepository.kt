package com.lin0721.linmusic.core.platform.repository

import com.lin0721.linmusic.core.comment.data.CommentRepository
import com.lin0721.linmusic.core.comment.data.CommentSortType
import com.lin0721.linmusic.core.i18n.AppI18n
import com.lin0721.linmusic.core.kugou.KugouCommentResourceType
import com.lin0721.linmusic.core.log.AppLogger
import com.lin0721.linmusic.core.kugou.KugouCommentService
import com.lin0721.linmusic.core.kugou.KugouPlaybackService
import com.lin0721.linmusic.core.kugou.runCatchingCancellable
import com.lin0721.linmusic.core.qq.QqAddCommentResultDto
import com.lin0721.linmusic.core.qq.QqCommentDto
import com.lin0721.linmusic.core.qq.QqCommentService
import com.lin0721.linmusic.core.platform.hasPublicFallback
import com.lin0721.linmusic.core.platform.AlbumId
import com.lin0721.linmusic.core.platform.PlatformEnablement
import com.lin0721.linmusic.core.platform.PlaylistId
import com.lin0721.linmusic.core.platform.TrackId
import com.lin0721.linmusic.core.platform.UnifiedComment
import com.lin0721.linmusic.core.platform.UnifiedCreator
import com.lin0721.linmusic.core.platform.toUnified
import com.lin0721.linmusic.core.qq.QqAlbumService
import com.lin0721.linmusic.core.qq.QqPlaybackService
import com.lin0721.linmusic.core.source.MusicPlatform
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.emitAll
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import java.time.ZoneId
import java.util.concurrent.ConcurrentHashMap

private const val KUGOU_COMMENT_TAG = "PlatformComment"

sealed interface CommentTarget {
    val platform: MusicPlatform

    data class TrackTarget(
        val trackId: TrackId,
        val kugouMixSongId: Long? = null,
        val qqSongId: Long? = null,
        val title: String = "",
        val artists: String = "",
        val specialId: String? = null
    ) : CommentTarget {
        override val platform: MusicPlatform get() = trackId.platform
    }

    data class PlaylistTarget(
        val playlistId: PlaylistId,
        val name: String = ""
    ) : CommentTarget {
        override val platform: MusicPlatform get() = playlistId.platform
    }

    data class AlbumTarget(
        val albumId: AlbumId,
        val name: String = ""
    ) : CommentTarget {
        override val platform: MusicPlatform get() = albumId.platform
    }

    data class RawNeteaseThread(val threadId: String) : CommentTarget {
        override val platform: MusicPlatform get() = MusicPlatform.NETEASE
    }
}

data class UnifiedCommentsPage(
    val comments: List<UnifiedComment>,
    val hotComments: List<UnifiedComment> = emptyList(),
    val totalCount: Int = comments.size,
    val hasMore: Boolean = false,
    val cursor: String = "0",
    val kugouSpecialId: String? = null,
    val kugouSpecialName: String? = null,
    val readOnly: Boolean = false
)

data class UnifiedFloorCommentsPage(
    val comments: List<UnifiedComment>,
    val totalCount: Int = comments.size,
    val hasMore: Boolean = false,
    // 只有按游标翻页的平台下发，其余沿用末条回复时间
    val nextCursor: Long? = null
)

interface PlatformCommentRepository {
    fun getComments(
        target: CommentTarget,
        pageNo: Int = 1,
        pageSize: Int = 30,
        cursor: String = "0",
        sortType: CommentSortType = CommentSortType.LATEST
    ): Flow<Result<UnifiedCommentsPage>>

    fun getFloorComments(
        target: CommentTarget,
        parentCommentId: String,
        cursorOrTime: Long = -1L,
        pageNo: Int = 1,
        limit: Int = 20,
        kugouSpecialId: String? = null
    ): Flow<Result<UnifiedFloorCommentsPage>>

    fun addComment(target: CommentTarget, content: String): Flow<Result<UnifiedComment?>>

    fun replyComment(
        target: CommentTarget,
        commentId: String,
        content: String,
        pid: String = "0",
        replyUserName: String? = null,
        replyContent: String? = null,
        kugouSpecialId: String? = null
    ): Flow<Result<UnifiedComment?>>

    fun deleteComment(
        target: CommentTarget,
        commentId: String,
        tid: String? = null,
        kugouSpecialId: String? = null
    ): Flow<Result<Unit>>

    fun likeComment(
        target: CommentTarget,
        commentId: String,
        like: Boolean
    ): Flow<Result<Unit>>
}

class NeteasePlatformCommentRepository(
    private val commentRepository: CommentRepository
) : PlatformCommentRepository {

    override fun getComments(
        target: CommentTarget,
        pageNo: Int,
        pageSize: Int,
        cursor: String,
        sortType: CommentSortType
    ): Flow<Result<UnifiedCommentsPage>> {
        val threadId = resolveNeteaseThreadId(target)
            ?: return flowOf(Result.failure(IllegalArgumentException("无法解析网易云评论线程 ID")))
        return commentRepository.getCommentsV2(threadId, pageNo, pageSize, cursor, sortType).map { result ->
            result.map { data ->
                UnifiedCommentsPage(
                    comments = data.comments.map { it.toUnified(MusicPlatform.NETEASE) },
                    totalCount = data.totalCount,
                    hasMore = data.hasMore,
                    cursor = data.cursor
                )
            }
        }
    }

    override fun getFloorComments(
        target: CommentTarget,
        parentCommentId: String,
        cursorOrTime: Long,
        pageNo: Int,
        limit: Int,
        kugouSpecialId: String?
    ): Flow<Result<UnifiedFloorCommentsPage>> {
        val threadId = resolveNeteaseThreadId(target)
            ?: return flowOf(Result.failure(IllegalArgumentException("无法解析网易云评论线程 ID")))
        val numericParent = parentCommentId.toLongOrNull()
            ?: return flowOf(Result.failure(IllegalArgumentException("无效网易云父评论 ID: $parentCommentId")))
        return commentRepository.getFloorComments(threadId, numericParent, cursorOrTime, limit).map { result ->
            result.map { data ->
                UnifiedFloorCommentsPage(
                    comments = data.comments.map { it.toUnified(MusicPlatform.NETEASE) },
                    totalCount = data.totalCount,
                    hasMore = data.hasMore
                )
            }
        }
    }

    override fun addComment(target: CommentTarget, content: String): Flow<Result<UnifiedComment?>> {
        val threadId = resolveNeteaseThreadId(target)
            ?: return flowOf(Result.failure(IllegalArgumentException("无法解析网易云评论线程 ID")))
        return commentRepository.addComment(threadId, content).map { result ->
            result.map { it?.toUnified(MusicPlatform.NETEASE) }
        }
    }

    override fun replyComment(
        target: CommentTarget,
        commentId: String,
        content: String,
        pid: String,
        replyUserName: String?,
        replyContent: String?,
        kugouSpecialId: String?
    ): Flow<Result<UnifiedComment?>> {
        val threadId = resolveNeteaseThreadId(target)
            ?: return flowOf(Result.failure(IllegalArgumentException("无法解析网易云评论线程 ID")))
        val numericId = commentId.toLongOrNull()
            ?: return flowOf(Result.failure(IllegalArgumentException("无效网易云评论 ID: $commentId")))
        return commentRepository.replyComment(threadId, numericId, content).map { result ->
            result.map { it?.toUnified(MusicPlatform.NETEASE) }
        }
    }

    override fun deleteComment(
        target: CommentTarget,
        commentId: String,
        tid: String?,
        kugouSpecialId: String?
    ): Flow<Result<Unit>> {
        val threadId = resolveNeteaseThreadId(target)
            ?: return flowOf(Result.failure(IllegalArgumentException("无法解析网易云评论线程 ID")))
        val numericId = commentId.toLongOrNull()
            ?: return flowOf(Result.failure(IllegalArgumentException("无效网易云评论 ID: $commentId")))
        return commentRepository.deleteComment(threadId, numericId)
    }

    override fun likeComment(
        target: CommentTarget,
        commentId: String,
        like: Boolean
    ): Flow<Result<Unit>> {
        val threadId = resolveNeteaseThreadId(target)
            ?: return flowOf(Result.failure(IllegalArgumentException("无法解析网易云评论线程 ID")))
        val numericId = commentId.toLongOrNull()
            ?: return flowOf(Result.failure(IllegalArgumentException("无效网易云评论 ID: $commentId")))
        return commentRepository.likeComment(threadId, numericId, like)
    }

    private fun resolveNeteaseThreadId(target: CommentTarget): String? = when (target) {
        is CommentTarget.TrackTarget -> target.trackId.neteaseIdOrNull()?.let { "R_SO_4_$it" }
        is CommentTarget.PlaylistTarget -> target.playlistId.neteaseIdOrNull()?.let { "A_PL_0_$it" }
        is CommentTarget.AlbumTarget -> target.albumId.neteaseIdOrNull()?.let { "R_AL_3_$it" }
        is CommentTarget.RawNeteaseThread -> target.threadId
    }
}

class KugouPlatformCommentRepository(
    private val commentService: KugouCommentService,
    private val playbackService: KugouPlaybackService? = null,
    private val isEnabled: suspend () -> Boolean = { true }
) : PlatformCommentRepository {

    override fun getComments(
        target: CommentTarget,
        pageNo: Int,
        pageSize: Int,
        cursor: String,
        sortType: CommentSortType
    ): Flow<Result<UnifiedCommentsPage>> = flow {
        if (!isEnabled()) {
            emit(Result.failure(IllegalStateException("酷狗音乐平台已关闭")))
            return@flow
        }
        val res = when (target) {
            is CommentTarget.TrackTarget -> {
                val mixSongId = resolveMixSongId(target)
                if (mixSongId <= 0L) {
                    AppLogger.w(KUGOU_COMMENT_TAG, "评论缺少 mixsongid track=${target.trackId.canonical}")
                    Result.failure(IllegalArgumentException("缺少酷狗歌曲 mixsongid，无法加载评论"))
                } else {
                    commentService.getMusicComments(mixSongId, pageNo, pageSize).onFailure {
                        AppLogger.w(KUGOU_COMMENT_TAG, "评论加载失败 mixsongid=$mixSongId track=${target.trackId.canonical}", it)
                    }
                }
            }
            is CommentTarget.PlaylistTarget -> commentService.getPlaylistComments(target.playlistId.rawId, pageNo, pageSize)
            is CommentTarget.AlbumTarget -> commentService.getAlbumComments(target.albumId.rawId, pageNo, pageSize)
            is CommentTarget.RawNeteaseThread -> Result.failure(IllegalArgumentException("酷狗不支持网易云线程 ID"))
        }
        emit(
            res.map { page ->
                val hotList = page.weightComments.map { it.toUnifiedComment() }
                val normalList = page.comments.map { it.toUnifiedComment() }
                val specialId = page.specialId.takeIf { it.isNotBlank() }
                val specialName = page.specialName.takeIf { it.isNotBlank() }
                when (sortType) {
                    CommentSortType.HOT -> UnifiedCommentsPage(
                        comments = if (pageNo <= 1) hotList else emptyList(),
                        hotComments = emptyList(),
                        totalCount = page.totalCount,
                        hasMore = false,
                        cursor = pageNo.toString(),
                        kugouSpecialId = specialId,
                        kugouSpecialName = specialName
                    )
                    CommentSortType.LATEST -> UnifiedCommentsPage(
                        comments = normalList,
                        hotComments = emptyList(),
                        totalCount = page.totalCount,
                        hasMore = page.hasMore,
                        cursor = pageNo.toString(),
                        kugouSpecialId = specialId,
                        kugouSpecialName = specialName
                    )
                    CommentSortType.RECOMMEND -> UnifiedCommentsPage(
                        comments = normalList,
                        hotComments = if (pageNo <= 1) hotList else emptyList(),
                        totalCount = page.totalCount,
                        hasMore = page.hasMore,
                        cursor = pageNo.toString(),
                        kugouSpecialId = specialId,
                        kugouSpecialName = specialName
                    )
                }
            }
        )
    }

    override fun getFloorComments(
        target: CommentTarget,
        parentCommentId: String,
        cursorOrTime: Long,
        pageNo: Int,
        limit: Int,
        kugouSpecialId: String?
    ): Flow<Result<UnifiedFloorCommentsPage>> = flow {
        if (!isEnabled()) {
            emit(Result.failure(IllegalStateException("酷狗音乐平台已关闭")))
            return@flow
        }
        val (type, specialId, mixSongId) = resolveCommentMeta(target, kugouSpecialId)
        val effectiveSpecialId = specialId.ifBlank {
            if (mixSongId != null && mixSongId > 0L) {
                commentService.getMusicComments(mixSongId, page = 1, pageSize = 1).getOrNull()?.specialId.orEmpty()
            } else {
                ""
            }
        }
        if (effectiveSpecialId.isBlank()) {
            emit(Result.failure(IllegalArgumentException("缺少酷狗评论资源 special_id")))
            return@flow
        }
        val res = commentService.getFloorComments(
            resourceType = type,
            specialId = effectiveSpecialId,
            tid = parentCommentId,
            mixSongId = mixSongId,
            page = pageNo,
            pageSize = limit
        ).map { page ->
            UnifiedFloorCommentsPage(
                comments = page.comments.map { it.toUnifiedComment() },
                totalCount = page.totalCount,
                hasMore = page.hasMore
            )
        }
        emit(res)
    }

    override fun addComment(target: CommentTarget, content: String): Flow<Result<UnifiedComment?>> = flow {
        if (!isEnabled()) {
            emit(Result.failure(IllegalStateException("酷狗音乐平台已关闭")))
            return@flow
        }
        val (type, specialId, mixSongId, name) = resolveSendMeta(target)
        val res = commentService.sendComment(
            resourceType = type,
            content = content,
            specialId = specialId.takeIf { it.isNotBlank() },
            mixSongId = mixSongId,
            resourceName = name.takeIf { it.isNotBlank() }
        ).map { it?.toUnifiedComment() }
        emit(res)
    }

    override fun replyComment(
        target: CommentTarget,
        commentId: String,
        content: String,
        pid: String,
        replyUserName: String?,
        replyContent: String?,
        kugouSpecialId: String?
    ): Flow<Result<UnifiedComment?>> = flow {
        if (!isEnabled()) {
            emit(Result.failure(IllegalStateException("酷狗音乐平台已关闭")))
            return@flow
        }
        val (type, specialId, mixSongId, name) = resolveSendMeta(target, kugouSpecialId)
        val effectiveSpecialId = specialId.ifBlank {
            if (mixSongId != null && mixSongId > 0L) {
                commentService.getMusicComments(mixSongId, page = 1, pageSize = 1).getOrNull()?.specialId.orEmpty()
            } else {
                ""
            }
        }
        if (effectiveSpecialId.isBlank()) {
            emit(Result.failure(IllegalArgumentException("缺少酷狗评论资源 special_id")))
            return@flow
        }
        val res = commentService.replyComment(
            resourceType = type,
            specialId = effectiveSpecialId,
            tid = commentId,
            content = content,
            pid = pid,
            replyUserName = replyUserName,
            replyContent = replyContent,
            resourceName = name.takeIf { it.isNotBlank() }
        ).map { it?.toUnifiedComment() }
        emit(res)
    }

    override fun deleteComment(
        target: CommentTarget,
        commentId: String,
        tid: String?,
        kugouSpecialId: String?
    ): Flow<Result<Unit>> = flow {
        if (!isEnabled()) {
            emit(Result.failure(IllegalStateException("酷狗音乐平台已关闭")))
            return@flow
        }
        val (type, specialId, mixSongId) = resolveCommentMeta(target, kugouSpecialId)
        val res = commentService.deleteComment(
            resourceType = type,
            cid = commentId,
            specialId = specialId.takeIf { it.isNotBlank() },
            tid = tid,
            mixSongId = mixSongId
        )
        emit(res)
    }

    override fun likeComment(
        target: CommentTarget,
        commentId: String,
        like: Boolean
    ): Flow<Result<Unit>> =
        flowOf(Result.failure(UnsupportedOperationException("酷狗暂未开放评论点赞接口")))

    private suspend fun resolveMixSongId(target: CommentTarget.TrackTarget): Long {
        target.kugouMixSongId?.takeIf { it > 0L }?.let { return it }
        val service = playbackService ?: return 0L
        val result = service.getPrivilegeLite(listOf(target.trackId.rawId))
        val mixSongId = result.getOrNull()?.firstOrNull()?.mixSongId ?: 0L
        AppLogger.d(
            KUGOU_COMMENT_TAG,
            "评论按 hash 补查 mixsongid=$mixSongId hash=${target.trackId.rawId} 失败=${result.exceptionOrNull()?.message}"
        )
        return mixSongId
    }

    private suspend fun resolveCommentMeta(
        target: CommentTarget,
        overrideSpecialId: String?
    ): Triple<KugouCommentResourceType, String, Long?> = when (target) {
        is CommentTarget.TrackTarget -> Triple(
            KugouCommentResourceType.SONG,
            overrideSpecialId?.takeIf { it.isNotBlank() } ?: target.specialId.orEmpty(),
            resolveMixSongId(target).takeIf { it > 0L }
        )
        is CommentTarget.PlaylistTarget -> Triple(
            KugouCommentResourceType.PLAYLIST,
            overrideSpecialId?.takeIf { it.isNotBlank() } ?: target.playlistId.rawId,
            null
        )
        is CommentTarget.AlbumTarget -> Triple(
            KugouCommentResourceType.ALBUM,
            overrideSpecialId?.takeIf { it.isNotBlank() } ?: target.albumId.rawId,
            null
        )
        is CommentTarget.RawNeteaseThread -> Triple(KugouCommentResourceType.SONG, "", null)
    }

    private suspend fun resolveSendMeta(
        target: CommentTarget,
        overrideSpecialId: String? = null
    ): SendMeta = when (target) {
        is CommentTarget.TrackTarget -> SendMeta(
            type = KugouCommentResourceType.SONG,
            specialId = overrideSpecialId?.takeIf { it.isNotBlank() } ?: target.specialId.orEmpty(),
            mixSongId = resolveMixSongId(target).takeIf { it > 0L },
            name = target.title
        )
        is CommentTarget.PlaylistTarget -> SendMeta(
            type = KugouCommentResourceType.PLAYLIST,
            specialId = overrideSpecialId?.takeIf { it.isNotBlank() } ?: target.playlistId.rawId,
            mixSongId = null,
            name = target.name
        )
        is CommentTarget.AlbumTarget -> SendMeta(
            type = KugouCommentResourceType.ALBUM,
            specialId = overrideSpecialId?.takeIf { it.isNotBlank() } ?: target.albumId.rawId,
            mixSongId = null,
            name = target.name
        )
        is CommentTarget.RawNeteaseThread -> SendMeta(KugouCommentResourceType.SONG, "", null, "")
    }

    private data class SendMeta(
        val type: KugouCommentResourceType,
        val specialId: String,
        val mixSongId: Long?,
        val name: String
    )
}

class QqPlatformCommentRepository(
    private val commentService: QqCommentService,
    private val zone: ZoneId = ZoneId.systemDefault(),
    private val albumService: QqAlbumService? = null,
    private val playbackService: QqPlaybackService? = null,
    private val isEnabled: suspend () -> Boolean = { true }
) : PlatformCommentRepository {

    private val numericIds = ConcurrentHashMap<String, Long>()

    override fun getComments(
        target: CommentTarget,
        pageNo: Int,
        pageSize: Int,
        cursor: String,
        sortType: CommentSortType
    ): Flow<Result<UnifiedCommentsPage>> = flow {
        val (bizType, bizId) = resolveBizTarget(target).getOrElse {
            val strings = AppI18n.current.social.comment
            val message = if (it is IllegalArgumentException) strings.qqCommentNotFound else strings.qqCommentLoadFailed
            emit(Result.failure(IllegalStateException(message, it)))
            return@flow
        }
        suspend fun fetch(hot: Boolean) =
            commentService.getComments(bizId, hot, pageNo, pageSize, cursor, bizType)
        val readOnly = !isEnabled()
        // 推荐页首屏在最新评论上方附热评，热评失败不影响主列表
        val (result, hotComments) = coroutineScope {
            val hot = if (sortType == CommentSortType.RECOMMEND && pageNo <= 1) async { fetch(hot = true) } else null
            fetch(hot = sortType == CommentSortType.HOT) to hot?.await()?.getOrNull()?.comments.orEmpty()
        }
        emit(
            result.map { page ->
                UnifiedCommentsPage(
                    comments = page.comments.map { it.toUnifiedComment() },
                    hotComments = hotComments.map { it.toUnifiedComment() },
                    totalCount = page.total,
                    hasMore = page.hasMore,
                    cursor = page.cursor,
                    readOnly = readOnly
                )
            }.recoverCatching {
                throw IllegalStateException(AppI18n.current.social.comment.qqCommentLoadFailed, it)
            }
        )
    }

    override fun getFloorComments(
        target: CommentTarget,
        parentCommentId: String,
        cursorOrTime: Long,
        pageNo: Int,
        limit: Int,
        kugouSpecialId: String?
    ): Flow<Result<UnifiedFloorCommentsPage>> = flow {
        // SeqNo 是 19 位整数，Long 可无损承载
        val cursor = cursorOrTime.takeIf { it > 0L }?.toString().orEmpty()
        emit(
            commentService.getReplies(parentCommentId, pageNo, limit, cursor).map { page ->
                UnifiedFloorCommentsPage(
                    comments = page.comments.map { it.toUnifiedComment() },
                    totalCount = page.total,
                    hasMore = page.hasMore,
                    nextCursor = page.cursor.toLongOrNull()
                )
            }.recoverCatching {
                throw IllegalStateException(AppI18n.current.social.comment.qqCommentLoadFailed, it)
            }
        )
    }

    override fun addComment(target: CommentTarget, content: String): Flow<Result<UnifiedComment?>> = flow {
        if (target.platform != MusicPlatform.QQ) {
            emit(Result.failure(UnsupportedOperationException("仅 QQ 音乐资源支持发送评论")))
            return@flow
        }
        if (!isEnabled()) {
            emit(Result.failure(IllegalStateException("QQ 音乐平台已关闭")))
            return@flow
        }
        val trimmed = content.trim()
        if (trimmed.isEmpty()) {
            emit(Result.failure(IllegalArgumentException("评论内容不能为空")))
            return@flow
        }
        val biz = resolveBizTarget(target).getOrElse {
            emit(Result.failure(it))
            return@flow
        }
        emit(
            commentService.addComment(
                bizId = biz.second,
                content = trimmed,
                bizType = biz.first
            ).map { added ->
                added.toOwnComment(trimmed)
            }
        )
    }

    override fun replyComment(
        target: CommentTarget,
        commentId: String,
        content: String,
        pid: String,
        replyUserName: String?,
        replyContent: String?,
        kugouSpecialId: String?
    ): Flow<Result<UnifiedComment?>> = flow {
        if (target.platform != MusicPlatform.QQ) {
            emit(Result.failure(UnsupportedOperationException("仅 QQ 音乐资源支持回复评论")))
            return@flow
        }
        if (!isEnabled()) {
            emit(Result.failure(IllegalStateException("QQ 音乐平台已关闭")))
            return@flow
        }
        val trimmed = content.trim()
        if (trimmed.isEmpty()) {
            emit(Result.failure(IllegalArgumentException("评论内容不能为空")))
            return@flow
        }
        val biz = resolveBizTarget(target).getOrElse {
            emit(Result.failure(it))
            return@flow
        }
        emit(
            commentService.addComment(
                bizId = biz.second,
                content = trimmed,
                bizType = biz.first,
                // 回复楼中回复时要指向那一条，而不是楼主评论
                replyCommentId = pid.takeIf { it.isNotBlank() && it != "0" } ?: commentId
            ).map { added ->
                added.toOwnComment(trimmed)
            }
        )
    }

    override fun deleteComment(
        target: CommentTarget,
        commentId: String,
        tid: String?,
        kugouSpecialId: String?
    ): Flow<Result<Unit>> = flow {
        if (target.platform != MusicPlatform.QQ) {
            emit(Result.failure(UnsupportedOperationException("仅 QQ 音乐资源支持删除评论")))
            return@flow
        }
        if (!isEnabled()) {
            emit(Result.failure(IllegalStateException("QQ 音乐平台已关闭")))
            return@flow
        }
        emit(commentService.deleteComment(commentId))
    }

    override fun likeComment(
        target: CommentTarget,
        commentId: String,
        like: Boolean
    ): Flow<Result<Unit>> = flow {
        if (target.platform != MusicPlatform.QQ) {
            emit(Result.failure(UnsupportedOperationException("仅 QQ 音乐资源支持点赞评论")))
            return@flow
        }
        if (!isEnabled()) {
            emit(Result.failure(IllegalStateException("QQ 音乐平台已关闭")))
            return@flow
        }
        emit(commentService.likeComment(commentId, like))
    }

    private suspend fun resolveBizTarget(target: CommentTarget): Result<Pair<Int, String>> = runCatchingCancellable {
        val (bizType, id) = when (target) {
            is CommentTarget.TrackTarget -> QqCommentService.BIZ_TYPE_SONG to (
                target.qqSongId?.takeIf { it > 0L }
                    ?: target.trackId.takeIf { it.platform == MusicPlatform.QQ }?.let { track ->
                        resolveNumericId(QqCommentService.BIZ_TYPE_SONG, track.rawId) {
                            playbackService?.getSongDetail(track.rawId)?.getOrThrow()?.songId
                        }
                    }
                )
            is CommentTarget.AlbumTarget -> QqCommentService.BIZ_TYPE_ALBUM to
                target.albumId.takeIf { it.platform == MusicPlatform.QQ }?.let { album ->
                    resolveNumericId(QqCommentService.BIZ_TYPE_ALBUM, album.rawId) {
                        albumService?.getAlbumDetail(album.rawId)?.getOrThrow()?.id
                    }
                }
            is CommentTarget.PlaylistTarget -> QqCommentService.BIZ_TYPE_PLAYLIST to
                target.playlistId.takeIf { it.platform == MusicPlatform.QQ }?.rawId?.toLongOrNull()
            is CommentTarget.RawNeteaseThread -> QqCommentService.BIZ_TYPE_SONG to null
        }
        requireNotNull(id?.takeIf { it > 0L }) { "缺少 QQ 评论资源数字 ID" }.let { bizType to it.toString() }
    }

    // 评论只认数字 ID，页面与队列可能只持有 mid
    private suspend fun resolveNumericId(bizType: Int, mid: String, fetch: suspend () -> Long?): Long? {
        mid.toLongOrNull()?.let { return it }
        val key = "$bizType:$mid"
        numericIds[key]?.let { return it }
        return fetch()?.takeIf { it > 0L }?.also { numericIds[key] = it }
    }

    private fun QqCommentDto.toUnifiedComment(): UnifiedComment = UnifiedComment(
        id = commentId,
        platform = MusicPlatform.QQ,
        author = UnifiedCreator(nickname = nickname, avatarUrl = avatarUrl),
        content = content,
        timeMs = pubTime * 1000L,
        timeText = formatDate(zone),
        likedCount = likedCount,
        liked = liked,
        replyCount = replyCount,
        isSelf = isSelf
    )

    private fun QqAddCommentResultDto.toOwnComment(content: String): UnifiedComment = UnifiedComment(
        id = commentId,
        platform = MusicPlatform.QQ,
        author = UnifiedCreator(nickname = authorNickname, avatarUrl = authorAvatarUrl),
        content = content,
        timeMs = System.currentTimeMillis(),
        timeText = AppI18n.current.social.comment.timeJustNow,
        likedCount = 0,
        isSelf = true
    )
}

// 跨平台评论路由：网易走原生评论、酷狗原生通道、QQ 与外部匹配曲目保留 QQ 只读兜底
class PlatformCommentRouter(
    private val repositories: Map<MusicPlatform, PlatformCommentRepository>,
    private val enablement: PlatformEnablement = PlatformEnablement.AlwaysEnabled
) : PlatformCommentRepository {

    override fun getComments(
        target: CommentTarget,
        pageNo: Int,
        pageSize: Int,
        cursor: String,
        sortType: CommentSortType
    ): Flow<Result<UnifiedCommentsPage>> = route(target, allowWhenDisabled = target.platform.hasPublicFallback) {
        it.getComments(target, pageNo, pageSize, cursor, sortType)
    }

    override fun getFloorComments(
        target: CommentTarget,
        parentCommentId: String,
        cursorOrTime: Long,
        pageNo: Int,
        limit: Int,
        kugouSpecialId: String?
    ): Flow<Result<UnifiedFloorCommentsPage>> = route(target, allowWhenDisabled = target.platform.hasPublicFallback) {
        it.getFloorComments(target, parentCommentId, cursorOrTime, pageNo, limit, kugouSpecialId)
    }

    override fun addComment(target: CommentTarget, content: String): Flow<Result<UnifiedComment?>> =
        route(target) { it.addComment(target, content) }

    override fun replyComment(
        target: CommentTarget,
        commentId: String,
        content: String,
        pid: String,
        replyUserName: String?,
        replyContent: String?,
        kugouSpecialId: String?
    ): Flow<Result<UnifiedComment?>> = route(target) {
        it.replyComment(target, commentId, content, pid, replyUserName, replyContent, kugouSpecialId)
    }

    override fun deleteComment(
        target: CommentTarget,
        commentId: String,
        tid: String?,
        kugouSpecialId: String?
    ): Flow<Result<Unit>> = route(target) {
        it.deleteComment(target, commentId, tid, kugouSpecialId)
    }

    override fun likeComment(target: CommentTarget, commentId: String, like: Boolean): Flow<Result<Unit>> =
        route(target) { it.likeComment(target, commentId, like) }

    private fun <T> route(
        target: CommentTarget,
        allowWhenDisabled: Boolean = false,
        call: (PlatformCommentRepository) -> Flow<Result<T>>
    ): Flow<Result<T>> {
        val platform = target.platform
        val repo = repositories[platform]
            ?: return flowOf(
                Result.failure(
                    UnsupportedOperationException(
                        if (platform == MusicPlatform.LOCAL) {
                            "本地曲目不支持评论"
                        } else {
                            "暂不支持该平台评论: ${platform.key}"
                        }
                    )
                )
            )
        return if (platform == MusicPlatform.NETEASE || allowWhenDisabled) {
            call(repo)
        } else {
            flow {
                if (!enablement.isEnabled(platform)) {
                    emit(Result.failure(IllegalStateException("${platform.displayName}平台已关闭")))
                } else {
                    emitAll(call(repo))
                }
            }
        }
    }
}
