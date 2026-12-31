package com.lin0721.linmusic

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.lin0721.linmusic.core.comment.domain.CommentFloorState
import com.lin0721.linmusic.core.comment.domain.SongCommentController
import com.lin0721.linmusic.core.comment.domain.SongCommentRequest
import com.lin0721.linmusic.core.comment.domain.SongCommentTarget
import com.lin0721.linmusic.core.comment.presentation.commentViewerId
import com.lin0721.linmusic.core.comment.ui.CommentFloorScreen
import com.lin0721.linmusic.core.comment.ui.CommentFullScreen
import com.lin0721.linmusic.core.comment.ui.CommentsState
import com.lin0721.linmusic.core.platform.usesPlatformRepository
import com.lin0721.linmusic.core.source.MusicPlatform
import com.lin0721.linmusic.core.ui.back.MelodiaDismissBackHandler
import com.lin0721.linmusic.core.ui.back.backDismissPreview
import com.lin0721.linmusic.core.ui.back.rememberBackDismissState
import com.lin0721.linmusic.core.ui.theme.ScreenSlideDurationMs
import com.lin0721.linmusic.core.ui.theme.uiTween

val LocalOpenSongComments = compositionLocalOf<(SongCommentRequest) -> Unit> { {} }

@Composable
internal fun GlobalSongCommentOverlay(
    controller: SongCommentController,
    isLoginOverlayOpen: Boolean,
    onUserClick: (Long) -> Unit,
    onRequireNeteaseLogin: () -> Unit,
    onRequirePlatformLogin: (MusicPlatform) -> Unit,
    modifier: Modifier = Modifier
) {
    val activeRequest by controller.activeRequest.collectAsStateWithLifecycle()
    val commentsState by controller.commentsState.collectAsStateWithLifecycle()
    val composerState by controller.composerState.collectAsStateWithLifecycle()
    val floorState by controller.floorState.collectAsStateWithLifecycle()
    val commentTargetVersion by controller.commentTargetVersion.collectAsStateWithLifecycle()
    val userProfile by controller.userProfile.collectAsStateWithLifecycle()
    val platformAccounts by controller.platformAccounts.collectAsStateWithLifecycle()

    var showFloor by remember { mutableStateOf(false) }
    LaunchedEffect(floorState is CommentFloorState.Idle, showFloor) {
        if (controller.floorState.value is CommentFloorState.Idle) {
            showFloor = false
        }
    }
    // 退场动画期间保留最后一次请求，避免标题副标题瞬间闪空
    var lastRequest by remember { mutableStateOf<SongCommentRequest?>(null) }

    LaunchedEffect(activeRequest) {
        if (activeRequest != null) {
            lastRequest = activeRequest
        } else {
            showFloor = false
        }
    }

    val isVisible = activeRequest != null
    val shownRequest = activeRequest ?: lastRequest
    val commentSuccess = commentsState as? CommentsState.Success
    val commentPlatform = commentSuccess?.platform ?: when (val target = shownRequest?.target) {
        is SongCommentTarget.Netease -> MusicPlatform.NETEASE
        is SongCommentTarget.Unified -> target.track.platform.let {
            if (it == MusicPlatform.NETEASE || it == MusicPlatform.KUGOU || it == MusicPlatform.QQ) it else MusicPlatform.QQ
        }
        is SongCommentTarget.External -> target.track.platform.let {
            if (it == MusicPlatform.KUGOU || it == MusicPlatform.QQ) it else MusicPlatform.QQ
        }
        null -> controller.activePlatform
    }
    val currentCommentUserId = commentViewerId(commentPlatform, userProfile?.uid, platformAccounts)
    val requireCommentLogin: () -> Unit = {
        if (commentPlatform.usesPlatformRepository) {
            onRequirePlatformLogin(commentPlatform)
        } else {
            onRequireNeteaseLogin()
        }
    }
    val closeComments: () -> Unit = {
        showFloor = false
        controller.close()
    }
    val closeFloor: () -> Unit = {
        showFloor = false
        controller.closeCommentFloor()
    }

    val commentsDismissState = rememberBackDismissState()
    MelodiaDismissBackHandler(
        enabled = isVisible && !showFloor && !isLoginOverlayOpen,
        state = commentsDismissState
    ) {
        closeComments()
    }

    val floorDismissState = rememberBackDismissState()
    MelodiaDismissBackHandler(
        enabled = isVisible && showFloor && !isLoginOverlayOpen,
        state = floorDismissState
    ) {
        closeFloor()
    }

    Box(modifier = modifier.fillMaxSize()) {
        AnimatedVisibility(
            visible = isVisible,
            enter = slideInVertically(uiTween(ScreenSlideDurationMs)) { it } + fadeIn(uiTween(ScreenSlideDurationMs)),
            exit = slideOutVertically(uiTween(ScreenSlideDurationMs)) { it } + fadeOut(uiTween(ScreenSlideDurationMs))
        ) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .clickable(
                        interactionSource = remember { MutableInteractionSource() },
                        indication = null
                    ) {}
                    .backDismissPreview(commentsDismissState, TransformOrigin(0.5f, 1f))
            ) {
                CommentFullScreen(
                    commentsState = commentsState,
                    currentUserId = currentCommentUserId,
                    composerState = composerState,
                    targetVersion = commentTargetVersion,
                    onBack = closeComments,
                    onSortChange = controller::changeSort,
                    onLikeComment = controller::likeComment,
                    onUserClick = { uid ->
                        closeComments()
                        onUserClick(uid)
                    },
                    onExpandFloor = { comment ->
                        showFloor = true
                        controller.openCommentFloor(comment)
                    },
                    onDeleteClick = controller::deleteCommentItem,
                    onSubmitComment = { content, target ->
                        if (target != null) {
                            controller.submitCommentReply(target.commentId, content)
                        } else {
                            controller.submitComment(content)
                        }
                    },
                    onRequireLogin = requireCommentLogin,
                    onLoadMore = controller::loadMore,
                    onRetry = controller::retry,
                    bottomOverlayInset = 0.dp,
                    songTitle = shownRequest?.title,
                    songArtist = shownRequest?.artist
                )
            }
        }

        AnimatedVisibility(
            visible = isVisible && showFloor,
            enter = slideInVertically(uiTween(ScreenSlideDurationMs)) { it } + fadeIn(uiTween(ScreenSlideDurationMs)),
            exit = slideOutVertically(uiTween(ScreenSlideDurationMs)) { it } + fadeOut(uiTween(ScreenSlideDurationMs))
        ) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .clickable(
                        interactionSource = remember { MutableInteractionSource() },
                        indication = null
                    ) {}
                    .backDismissPreview(floorDismissState, TransformOrigin(0.5f, 1f))
            ) {
                CommentFloorScreen(
                    floorState = floorState,
                    commentsState = commentSuccess,
                    currentUserId = currentCommentUserId,
                    composerState = composerState,
                    onBack = closeFloor,
                    onLoadMore = controller::loadMoreCommentFloor,
                    onSubmitReply = { parentCommentId, content ->
                        controller.submitCommentReply(parentCommentId, content)
                    },
                    onRequireLogin = requireCommentLogin,
                    onDeleteClick = controller::deleteCommentItem,
                    onLikeClick = controller::likeComment,
                    onRetry = { if (showFloor && isVisible) controller.retryCommentFloor() },
                    onUserClick = { uid ->
                        closeComments()
                        onUserClick(uid)
                    },
                    isLikeClickable = commentSuccess?.canLike ?: true
                )
            }
        }
    }
}
