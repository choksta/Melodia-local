package com.lin0721.linmusic.core.comment.data

import com.lin0721.linmusic.core.i18n.AppI18n
import com.lin0721.linmusic.core.model.CommentItem
import com.lin0721.linmusic.core.model.CommentUser
import com.lin0721.linmusic.core.qq.QqCommentDto
import com.lin0721.linmusic.core.qq.QqCommentService
import com.lin0721.linmusic.core.source.MusicPlatform
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOf
import java.time.ZoneId

private const val QQ_THREAD_PREFIX = "QQ_SO_"

// 外部平台歌曲的评论线程，topId 为 0 表示没在 QQ 音乐匹配到
fun qqSongThreadId(qqSongId: Long): String = "$QQ_THREAD_PREFIX$qqSongId"

fun isQQThread(threadId: String): Boolean = threadId.startsWith(QQ_THREAD_PREFIX)

fun qqSongIdOfThread(threadId: String): Long? =
    threadId.takeIf(::isQQThread)?.removePrefix(QQ_THREAD_PREFIX)?.toLongOrNull()?.takeIf { it > 0L }

// 外部平台歌曲的评论取自 QQ 音乐，只读；其余线程照常交给网易云
class QQAwareCommentRepository(
    private val netease: CommentRepository,
    private val commentService: QqCommentService,
    private val zone: ZoneId = ZoneId.systemDefault()
) : CommentRepository {

    override fun getComments(songId: Long, limit: Int, offset: Int): Flow<Result<CommentsResponse>> =
        netease.getComments(songId, limit, offset)

    override fun getComments(threadId: String, limit: Int, offset: Int): Flow<Result<CommentsResponse>> =
        if (isQQThread(threadId)) unsupported() else netease.getComments(threadId, limit, offset)

    override fun likeComment(threadId: String, commentId: Long, like: Boolean): Flow<Result<Unit>> =
        if (isQQThread(threadId)) unsupported() else netease.likeComment(threadId, commentId, like)

    override fun getCommentsV2(
        threadId: String,
        pageNo: Int,
        pageSize: Int,
        cursor: String,
        sortType: CommentSortType
    ): Flow<Result<CommentsV2Data>> {
        if (!isQQThread(threadId)) return netease.getCommentsV2(threadId, pageNo, pageSize, cursor, sortType)
        val topId = qqSongIdOfThread(threadId)
        if (topId == null) {
            return flowOf(Result.failure(IllegalStateException(AppI18n.current.social.comment.qqCommentNotFound)))
        }
        return flow {
            val result = commentService.getComments(
                bizId = topId.toString(),
                hot = sortType == CommentSortType.HOT,
                pageNo = pageNo,
                pageSize = pageSize,
                cursor = cursor
            ).map { page ->
                CommentsV2Data(
                    comments = page.comments.map { it.toCommentItem() },
                    totalCount = page.total,
                    hasMore = page.hasMore,
                    cursor = page.cursor,
                    sortType = sortType.wireValue
                )
            }.recoverCatching {
                throw IllegalStateException(AppI18n.current.social.comment.qqCommentLoadFailed, it)
            }
            emit(result)
        }
    }

    private fun QqCommentDto.toCommentItem(): CommentItem = CommentItem(
        // QQ 评论 id 是字符串，数字 id 只用作列表 key
        commentId = commentId.hashCode().toLong() and 0xFFFFFFFFL,
        user = CommentUser(nickname = nickname, avatarUrl = avatarUrl, platform = MusicPlatform.QQ),
        content = content,
        time = pubTime * 1000,
        timeStr = formatDate(zone),
        likedCount = likedCount,
        liked = liked,
        replyCount = replyCount,
        commentKey = commentId,
        isSelf = isSelf
    )

    override fun getFloorComments(
        threadId: String,
        parentCommentId: Long,
        time: Long,
        limit: Int
    ): Flow<Result<FloorCommentsData>> =
        if (isQQThread(threadId)) unsupported() else netease.getFloorComments(threadId, parentCommentId, time, limit)

    override fun addComment(threadId: String, content: String): Flow<Result<CommentItem?>> =
        if (isQQThread(threadId)) unsupported() else netease.addComment(threadId, content)

    override fun replyComment(threadId: String, commentId: Long, content: String): Flow<Result<CommentItem?>> =
        if (isQQThread(threadId)) unsupported() else netease.replyComment(threadId, commentId, content)

    override fun deleteComment(threadId: String, commentId: Long): Flow<Result<Unit>> =
        if (isQQThread(threadId)) unsupported() else netease.deleteComment(threadId, commentId)

    private fun <T> unsupported(): Flow<Result<T>> =
        flowOf(Result.failure(IllegalStateException(AppI18n.current.social.comment.qqCommentReadOnly)))
}
