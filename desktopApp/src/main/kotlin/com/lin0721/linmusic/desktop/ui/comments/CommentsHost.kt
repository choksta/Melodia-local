package com.lin0721.linmusic.desktop.ui.comments

import com.lin0721.linmusic.core.auth.StoredAccount
import com.lin0721.linmusic.core.auth.UserProfile
import com.lin0721.linmusic.core.comment.data.CommentSortType
import com.lin0721.linmusic.core.comment.domain.CommentComposerState
import com.lin0721.linmusic.core.comment.domain.CommentFloorState
import com.lin0721.linmusic.core.comment.domain.SongCommentController
import com.lin0721.linmusic.core.comment.domain.SongCommentRequest
import com.lin0721.linmusic.core.comment.ui.CommentsState
import com.lin0721.linmusic.core.model.CommentItem
import com.lin0721.linmusic.core.source.MusicPlatform
import com.lin0721.linmusic.feature.player.ui.PlayerViewModel
import com.lin0721.linmusic.feature.playlist.ui.PlaylistViewModel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map

// 评论面板的数据来源：歌曲与歌单各有自己的评论线程，面板只依赖这一层
interface CommentsHost {
    val commentsState: StateFlow<CommentsState>
    val composerState: StateFlow<CommentComposerState>
    val floorState: StateFlow<CommentFloorState>
    val targetVersion: StateFlow<Int>
    val userProfile: StateFlow<UserProfile?>
    val platformAccounts: StateFlow<Map<MusicPlatform, StoredAccount?>> get() = MutableStateFlow(emptyMap())
    val subtitle: String? get() = null
    // 面板展开期间切歌时，通过 Flow 实时刷新抬头副标题
    val subtitleFlow: Flow<String?> get() = flowOf(subtitle)
    // 面板展开期间切歌时复位局部输入与楼层状态
    val sessionKeyFlow: Flow<Any?> get() = subtitleFlow

    fun retry()
    fun like(comment: CommentItem)
    fun changeSort(sortType: CommentSortType)
    fun loadMore()
    fun submit(content: String)
    fun reply(parentCommentId: Long, content: String)
    fun delete(comment: CommentItem)
    fun openFloor(comment: CommentItem)
    fun loadMoreFloor()
    fun closeFloor()
}

private fun formatSongCommentSubtitle(request: SongCommentRequest?): String? {
    request ?: return null
    val title = request.title.trim()
    val artist = request.artist.trim()
    return when {
        title.isNotEmpty() && artist.isNotEmpty() -> "$title - $artist"
        title.isNotEmpty() -> title
        artist.isNotEmpty() -> artist
        else -> null
    }
}

fun SongCommentController.asCommentsHost(): CommentsHost {
    val controller = this
    return object : CommentsHost {
        override val commentsState = controller.commentsState
        override val composerState = controller.composerState
        override val floorState = controller.floorState
        override val targetVersion = controller.commentTargetVersion
        override val userProfile = controller.userProfile
        override val platformAccounts = controller.platformAccounts
        override val subtitle: String? get() = formatSongCommentSubtitle(controller.activeRequest.value)
        override val subtitleFlow: Flow<String?> = controller.activeRequest.map(::formatSongCommentSubtitle)
        override val sessionKeyFlow: Flow<Any?> = controller.activeRequest

        override fun retry() = controller.retry()
        override fun like(comment: CommentItem) = controller.likeComment(comment)
        override fun changeSort(sortType: CommentSortType) = controller.changeSort(sortType)
        override fun loadMore() = controller.loadMore()
        override fun submit(content: String) = controller.submitComment(content)
        override fun reply(parentCommentId: Long, content: String) = controller.submitCommentReply(parentCommentId, content)
        override fun delete(comment: CommentItem) = controller.deleteCommentItem(comment)
        override fun openFloor(comment: CommentItem) = controller.openCommentFloor(comment)
        override fun loadMoreFloor() = controller.loadMoreCommentFloor()
        override fun closeFloor() = controller.closeCommentFloor()
    }
}

fun PlayerViewModel.asCommentsHost(): CommentsHost = object : CommentsHost {
    override val commentsState = this@asCommentsHost.commentsState
    override val composerState = this@asCommentsHost.composerState
    override val floorState = this@asCommentsHost.floorState
    override val targetVersion = commentTargetVersion
    override val userProfile = this@asCommentsHost.userProfile
    override val platformAccounts = this@asCommentsHost.platformAccounts

    override fun retry() = retryComments()
    override fun like(comment: CommentItem) = likeComment(comment)
    override fun changeSort(sortType: CommentSortType) = changeCommentSort(sortType)
    override fun loadMore() = loadMoreComments()
    override fun submit(content: String) = submitComment(content)
    override fun reply(parentCommentId: Long, content: String) = submitCommentReply(parentCommentId, content)
    override fun delete(comment: CommentItem) = deleteCommentItem(comment)
    override fun openFloor(comment: CommentItem) = openCommentFloor(comment)
    override fun loadMoreFloor() = loadMoreCommentFloor()
    override fun closeFloor() = closeCommentFloor()
}

fun PlaylistViewModel.asCommentsHost(): CommentsHost = object : CommentsHost {
    override val commentsState = this@asCommentsHost.commentsState
    override val composerState = this@asCommentsHost.composerState
    override val floorState = this@asCommentsHost.floorState
    override val targetVersion = commentTargetVersion
    override val userProfile = this@asCommentsHost.userProfile
    override val platformAccounts = this@asCommentsHost.platformAccounts

    override fun retry() = retryComments()
    override fun like(comment: CommentItem) = likeComment(comment)
    override fun changeSort(sortType: CommentSortType) = changeCommentSort(sortType)
    override fun loadMore() = loadMoreComments()
    override fun submit(content: String) = submitComment(content)
    override fun reply(parentCommentId: Long, content: String) = submitCommentReply(parentCommentId, content)
    override fun delete(comment: CommentItem) = deleteCommentItem(comment)
    override fun openFloor(comment: CommentItem) = openCommentFloor(comment)
    override fun loadMoreFloor() = loadMoreCommentFloor()
    override fun closeFloor() = closeCommentFloor()
}
