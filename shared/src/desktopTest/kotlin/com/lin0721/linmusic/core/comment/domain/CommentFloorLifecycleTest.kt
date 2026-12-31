package com.lin0721.linmusic.core.comment.domain

import com.lin0721.linmusic.core.comment.data.CommentRepository
import com.lin0721.linmusic.core.comment.data.FloorCommentsData
import com.lin0721.linmusic.core.model.CommentItem
import com.lin0721.linmusic.core.model.CommentUser
import com.lin0721.linmusic.core.network.AppString
import com.lin0721.linmusic.core.network.ResourceProvider
import com.lin0721.linmusic.core.platform.TrackId
import com.lin0721.linmusic.core.platform.UnifiedComment
import com.lin0721.linmusic.core.platform.repository.CommentTarget
import com.lin0721.linmusic.core.platform.repository.PlatformCommentRepository
import com.lin0721.linmusic.core.platform.repository.PlatformCommentRouter
import com.lin0721.linmusic.core.platform.repository.UnifiedCommentsPage
import com.lin0721.linmusic.core.platform.repository.UnifiedFloorCommentsPage
import com.lin0721.linmusic.core.source.MusicPlatform
import com.lin0721.linmusic.core.comment.data.CommentSortType
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class CommentFloorLifecycleTest {
    private val resourceProvider = object : ResourceProvider() {
        override fun getString(key: AppString) = "error"
    }

    private class DeferredRepository : CommentRepository by FakeCommentRepository() {
        val requests = mutableListOf<CompletableDeferred<Result<FloorCommentsData>>>()

        override fun getFloorComments(threadId: String, parentCommentId: Long, time: Long, limit: Int) = flow {
            val gate = CompletableDeferred<Result<FloorCommentsData>>()
            requests += gate
            emit(gate.await())
        }

        fun succeed(index: Int, id: Long, hasMore: Boolean = false) {
            requests[index].complete(
                Result.success(FloorCommentsData(listOf(CommentItem(commentId = id, time = 1L)), hasMore))
            )
        }
    }

    private class DeferredPlatformRepository : PlatformCommentRepository {
        val requests = mutableListOf<CompletableDeferred<Result<UnifiedFloorCommentsPage>>>()
        val cursors = mutableListOf<Long>()

        override fun getComments(target: CommentTarget, pageNo: Int, pageSize: Int, cursor: String, sortType: CommentSortType) =
            flowOf(Result.success(UnifiedCommentsPage(emptyList())))

        override fun getFloorComments(target: CommentTarget, parentCommentId: String, cursorOrTime: Long, pageNo: Int, limit: Int, kugouSpecialId: String?): Flow<Result<UnifiedFloorCommentsPage>> = flow {
            val gate = CompletableDeferred<Result<UnifiedFloorCommentsPage>>()
            cursors += cursorOrTime
            requests += gate
            emit(gate.await())
        }

        override fun addComment(target: CommentTarget, content: String): Flow<Result<UnifiedComment?>> =
            flowOf(Result.success(null))
        override fun replyComment(target: CommentTarget, commentId: String, content: String, pid: String, replyUserName: String?, replyContent: String?, kugouSpecialId: String?): Flow<Result<UnifiedComment?>> =
            flowOf(Result.success(null))
        override fun deleteComment(target: CommentTarget, commentId: String, tid: String?, kugouSpecialId: String?) =
            flowOf(Result.success(Unit))
        override fun likeComment(target: CommentTarget, commentId: String, like: Boolean) =
            flowOf(Result.success(Unit))

        fun succeed(index: Int, id: String, hasMore: Boolean = false, nextCursor: Long? = null) {
            requests[index].complete(Result.success(UnifiedFloorCommentsPage(
                comments = listOf(UnifiedComment(id = id, platform = MusicPlatform.QQ)),
                totalCount = 4, hasMore = hasMore, nextCursor = nextCursor
            )))
        }
    }

    private fun TestScope.routedController(repo: DeferredPlatformRepository) = CommentsSectionController(
        scope = this, repository = FakeCommentRepository(), onToast = {}, resourceProvider = resourceProvider,
        platformCommentRouter = PlatformCommentRouter(mapOf(MusicPlatform.QQ to repo))
    ).also {
        it.loadTarget(CommentTarget.TrackTarget(TrackId.qq("song"), qqSongId = 123L))
        runCurrent()
    }

    private fun TestScope.controller(repo: CommentRepository) = CommentsSectionController(
        scope = this, repository = repo, onToast = {}, resourceProvider = resourceProvider
    ).also {
        it.load("R_SO_4_1")
        runCurrent()
    }

    @Test
    fun `关闭加载中的楼层后迟到成功不会重新打开楼层`() = runTest {
        val repo = DeferredRepository()
        val controller = controller(repo)
        controller.openFloor(CommentItem(commentId = 10L))
        runCurrent()
        controller.closeFloor()
        repo.succeed(0, 101L)
        runCurrent()
        assertTrue(controller.floorState.value is CommentFloorState.Idle)
    }

    @Test
    fun `关闭楼层后迟到失败也不会重新打开楼层`() = runTest {
        val repo = DeferredRepository()
        val controller = controller(repo)
        controller.openFloor(CommentItem(commentId = 10L))
        runCurrent()
        controller.closeFloor()
        repo.requests[0].complete(Result.failure(IllegalStateException("old request")))
        runCurrent()
        assertTrue(controller.floorState.value is CommentFloorState.Idle)
    }

    @Test
    fun `切换楼层后旧响应不会覆盖当前楼层`() = runTest {
        val repo = DeferredRepository()
        val controller = controller(repo)
        controller.openFloor(CommentItem(commentId = 10L))
        runCurrent()
        controller.openFloor(CommentItem(commentId = 20L))
        runCurrent()
        repo.succeed(1, 201L)
        runCurrent()
        repo.succeed(0, 101L)
        runCurrent()
        val state = controller.floorState.value as CommentFloorState.Success
        assertEquals(20L, state.ownerComment.commentId)
        assertEquals(listOf(201L), state.replies.map { it.commentId })
    }

    @Test
    fun `旧楼层分页不会追加到重新打开的楼层`() = runTest {
        val repo = DeferredRepository()
        val controller = controller(repo)
        val owner = CommentItem(commentId = 10L)
        controller.openFloor(owner)
        runCurrent()
        repo.succeed(0, 101L, hasMore = true)
        runCurrent()
        controller.loadMoreFloor()
        runCurrent()
        controller.closeFloor()
        controller.openFloor(owner)
        runCurrent()
        repo.succeed(2, 102L)
        runCurrent()
        repo.succeed(1, 103L)
        runCurrent()
        val state = controller.floorState.value as CommentFloorState.Success
        assertEquals(listOf(102L), state.replies.map { it.commentId })
    }

    @Test
    fun `重开同一首歌重置临时状态后旧楼层不会重新打开`() = runTest {
        val repo = DeferredRepository()
        val controller = controller(repo)
        controller.openFloor(CommentItem(commentId = 10L))
        runCurrent()
        controller.resetTransientUi()
        repo.succeed(0, 101L)
        runCurrent()
        assertTrue(controller.floorState.value is CommentFloorState.Idle)
    }

    @Test
    fun `歌曲重置再开相同歌曲后旧楼层不会重新打开`() = runTest {
        val repo = DeferredRepository()
        val controller = controller(repo)
        controller.openFloor(CommentItem(commentId = 10L))
        runCurrent()
        controller.reset()
        controller.load("R_SO_4_1")
        repo.succeed(0, 101L)
        runCurrent()
        assertTrue(controller.floorState.value is CommentFloorState.Idle)
    }

    @Test
    fun `楼层加载中切歌会关闭楼层且旧响应不再写入`() = runTest {
        val repo = DeferredRepository()
        val controller = controller(repo)
        controller.openFloor(CommentItem(commentId = 10L))
        runCurrent()
        controller.load("R_SO_4_2")
        runCurrent()
        assertTrue(controller.floorState.value is CommentFloorState.Idle)
        repo.succeed(0, 101L)
        runCurrent()
        assertTrue(controller.floorState.value is CommentFloorState.Idle)
    }

    @Test
    fun `QQ楼层加载中切歌会关闭楼层且旧响应不再写入`() = runTest {
        val repo = DeferredPlatformRepository()
        val controller = routedController(repo)
        controller.openFloor(CommentItem(commentId = 10L, commentKey = "old"))
        runCurrent()
        controller.loadTarget(CommentTarget.TrackTarget(TrackId.qq("other"), qqSongId = 124L))
        runCurrent()
        assertTrue(controller.floorState.value is CommentFloorState.Idle)
        repo.succeed(0, "101")
        runCurrent()
        assertTrue(controller.floorState.value is CommentFloorState.Idle)
    }

    @Test
    fun `已加载的楼层切歌后关闭且旧分页不再写入`() = runTest {
        val repo = DeferredRepository()
        val controller = controller(repo)
        controller.openFloor(CommentItem(commentId = 10L))
        runCurrent()
        repo.succeed(0, 101L, hasMore = true)
        runCurrent()
        controller.loadMoreFloor()
        runCurrent()
        controller.load("R_SO_4_2")
        runCurrent()
        assertTrue(controller.floorState.value is CommentFloorState.Idle)
        repo.succeed(1, 102L)
        runCurrent()
        assertTrue(controller.floorState.value is CommentFloorState.Idle)
    }

    @Test
    fun `QQ已加载的楼层切歌后关闭`() = runTest {
        val repo = DeferredPlatformRepository()
        val controller = routedController(repo)
        controller.openFloor(CommentItem(commentId = 10L, commentKey = "old"))
        runCurrent()
        repo.succeed(0, "101")
        runCurrent()
        controller.loadTarget(CommentTarget.TrackTarget(TrackId.qq("other"), qqSongId = 124L))
        runCurrent()
        assertTrue(controller.floorState.value is CommentFloorState.Idle)
    }

    @Test
    fun `重复加载同一首歌不会关闭已打开的楼层`() = runTest {
        val repo = DeferredRepository()
        val controller = controller(repo)
        controller.openFloor(CommentItem(commentId = 10L))
        runCurrent()
        repo.succeed(0, 101L)
        runCurrent()
        controller.load("R_SO_4_1")
        runCurrent()
        assertTrue(controller.floorState.value is CommentFloorState.Success)
    }

    @Test
    fun `发送中切歌会恢复输入状态且旧结果不影响新歌`() = runTest {
        val gate = CompletableDeferred<Result<CommentItem?>>()
        val repo = object : CommentRepository by FakeCommentRepository() {
            override fun addComment(threadId: String, content: String) = flow { emit(gate.await()) }
        }
        val controller = controller(repo)
        controller.submitComment("content", CommentUser())
        runCurrent()
        assertTrue(controller.composerState.value is CommentComposerState.Submitting)
        controller.load("R_SO_4_2")
        runCurrent()
        assertTrue(controller.composerState.value is CommentComposerState.Idle)
        gate.complete(Result.failure(IllegalStateException("old request")))
        runCurrent()
        assertTrue(controller.composerState.value is CommentComposerState.Idle)
    }

    @Test
    fun `仅在更换评论对象时递增版本`() = runTest {
        val controller = controller(DeferredRepository())
        val initial = controller.targetVersion.value
        controller.load("R_SO_4_1")
        controller.retry()
        runCurrent()
        assertEquals(initial, controller.targetVersion.value)
        controller.load("R_SO_4_2")
        runCurrent()
        assertEquals(initial + 1, controller.targetVersion.value)
    }

    @Test
    fun `正常楼层分页仍然顺序追加`() = runTest {
        val repo = DeferredRepository()
        val controller = controller(repo)
        controller.openFloor(CommentItem(commentId = 10L))
        runCurrent()
        repo.succeed(0, 101L, hasMore = true)
        runCurrent()
        controller.loadMoreFloor()
        runCurrent()
        repo.succeed(1, 102L)
        runCurrent()
        val state = controller.floorState.value as CommentFloorState.Success
        assertEquals(listOf(101L, 102L), state.replies.map { it.commentId })
        assertEquals(false, state.hasMore)
    }

    @Test
    fun `QQ楼层关闭后迟到响应不重新打开`() = runTest {
        val repo = DeferredPlatformRepository()
        val controller = routedController(repo)
        controller.openFloor(CommentItem(commentId = 10L, commentKey = "old"))
        runCurrent()
        controller.closeFloor()
        repo.succeed(0, "101")
        runCurrent()
        assertTrue(controller.floorState.value is CommentFloorState.Idle)
    }

    @Test
    fun `QQ楼层切换后旧分页不能污染新楼层与游标`() = runTest {
        val repo = DeferredPlatformRepository()
        val controller = routedController(repo)
        controller.openFloor(CommentItem(commentId = 10L, commentKey = "old"))
        runCurrent()
        repo.succeed(0, "101", hasMore = true, nextCursor = 50L)
        runCurrent()
        controller.loadMoreFloor()
        runCurrent()
        controller.openFloor(CommentItem(commentId = 20L, commentKey = "new"))
        runCurrent()
        repo.succeed(2, "201", hasMore = true, nextCursor = 200L)
        runCurrent()
        repo.succeed(1, "102", nextCursor = 100L)
        runCurrent()
        val state = controller.floorState.value as CommentFloorState.Success
        assertEquals(20L, state.ownerComment.commentId)
        assertEquals(listOf("201"), state.replies.map { it.commentKey })
        assertTrue(state.hasMore)
        controller.loadMoreFloor()
        runCurrent()
        assertEquals(200L, repo.cursors.last())
        repo.succeed(3, "202")
        runCurrent()
    }
}
