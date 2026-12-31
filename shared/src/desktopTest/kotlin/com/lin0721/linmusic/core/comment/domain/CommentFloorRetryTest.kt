package com.lin0721.linmusic.core.comment.domain

import com.lin0721.linmusic.core.comment.data.CommentRepository
import com.lin0721.linmusic.core.comment.data.CommentSortType
import com.lin0721.linmusic.core.comment.data.FloorCommentsData
import com.lin0721.linmusic.core.model.CommentItem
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
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class CommentFloorRetryTest {
    private val resourceProvider = object : ResourceProvider() {
        override fun getString(key: AppString) = "error"
    }

    private class LegacyRepository : CommentRepository by FakeCommentRepository() {
        data class Call(val threadId: String, val ownerId: Long, val time: Long)
        val calls = mutableListOf<Call>()
        var result: Result<FloorCommentsData> = Result.failure(IllegalStateException("network"))
        override fun getFloorComments(threadId: String, parentCommentId: Long, time: Long, limit: Int) =
            flowOf(result).also { calls += Call(threadId, parentCommentId, time) }
    }

    private class RoutedRepository : PlatformCommentRepository {
        data class Call(val target: CommentTarget, val ownerKey: String, val time: Long, val pageNo: Int)
        val calls = mutableListOf<Call>()
        var result: Result<UnifiedFloorCommentsPage> = Result.failure(IllegalStateException("network"))

        override fun getComments(target: CommentTarget, pageNo: Int, pageSize: Int, cursor: String, sortType: CommentSortType) =
            flowOf(Result.success(UnifiedCommentsPage(emptyList())))
        override fun getFloorComments(target: CommentTarget, parentCommentId: String, cursorOrTime: Long, pageNo: Int, limit: Int, kugouSpecialId: String?) =
            flowOf(result).also { calls += Call(target, parentCommentId, cursorOrTime, pageNo) }
        override fun addComment(target: CommentTarget, content: String): Flow<Result<UnifiedComment?>> = flowOf(Result.success(null))
        override fun replyComment(target: CommentTarget, commentId: String, content: String, pid: String, replyUserName: String?, replyContent: String?, kugouSpecialId: String?): Flow<Result<UnifiedComment?>> =
            flowOf(Result.success(null))
        override fun deleteComment(target: CommentTarget, commentId: String, tid: String?, kugouSpecialId: String?) = flowOf(Result.success(Unit))
        override fun likeComment(target: CommentTarget, commentId: String, like: Boolean) = flowOf(Result.success(Unit))
    }

    private fun TestScope.legacyController(repo: LegacyRepository) =
        CommentsSectionController(this, repo, {}, resourceProvider).also {
            it.load("R_SO_4_1")
            runCurrent()
        }

    private val qqTarget = CommentTarget.TrackTarget(TrackId.qq("song"), qqSongId = 123L)
    private fun TestScope.routedController(repo: RoutedRepository) =
        CommentsSectionController(this, FakeCommentRepository(), {}, resourceProvider,
            PlatformCommentRouter(mapOf(MusicPlatform.QQ to repo))).also {
            it.loadTarget(qqTarget)
            runCurrent()
        }

    @Test
    fun `首屏失败后重试原楼主且连续点击只请求一次`() = runTest {
        val repo = LegacyRepository()
        val controller = legacyController(repo)
        val owner = CommentItem(commentId = 10L, content = "owner")
        controller.openFloor(owner)
        runCurrent()
        assertTrue(controller.floorState.value is CommentFloorState.Error)

        repo.result = Result.success(FloorCommentsData(listOf(CommentItem(commentId = 101L)), false))
        controller.retryFloor()
        controller.retryFloor()
        runCurrent()

        assertEquals(listOf(LegacyRepository.Call("R_SO_4_1", 10L, -1L), LegacyRepository.Call("R_SO_4_1", 10L, -1L)), repo.calls)
        val state = controller.floorState.value as CommentFloorState.Success
        assertEquals(owner, state.ownerComment)
        assertEquals(listOf(101L), state.replies.map { it.commentId })
    }

    @Test
    fun `路由楼层重试保留原评论键及首页游标`() = runTest {
        val repo = RoutedRepository()
        val controller = routedController(repo)
        val owner = CommentItem(commentId = -10L, commentKey = "qq!owner")
        controller.openFloor(owner)
        runCurrent()
        assertTrue(controller.floorState.value is CommentFloorState.Error)

        repo.result = Result.success(UnifiedFloorCommentsPage(listOf(UnifiedComment(id = "100", platform = MusicPlatform.QQ))))
        controller.retryFloor()
        runCurrent()

        val expected = RoutedRepository.Call(qqTarget, "qq!owner", -1L, 1)
        assertEquals(listOf(expected, expected), repo.calls)
        assertEquals(owner, (controller.floorState.value as CommentFloorState.Success).ownerComment)
    }

    @Test
    fun `重试再次失败时保留新的可重试入口`() = runTest {
        val repo = LegacyRepository()
        val controller = legacyController(repo)
        controller.openFloor(CommentItem(commentId = 10L))
        runCurrent()
        controller.retryFloor()
        runCurrent()
        assertTrue(controller.floorState.value is CommentFloorState.Error)
        repo.result = Result.success(FloorCommentsData())
        controller.retryFloor()
        runCurrent()
        assertEquals(3, repo.calls.size)
        assertTrue(controller.floorState.value is CommentFloorState.Success)
    }

    @Test
    fun `关闭失败楼层或切换曲目后旧重试不应重新发请求`() = runTest {
        val repo = LegacyRepository()
        val controller = legacyController(repo)
        controller.openFloor(CommentItem(commentId = 10L))
        runCurrent()
        controller.closeFloor()
        controller.retryFloor()
        runCurrent()
        assertEquals(1, repo.calls.size)
        assertTrue(controller.floorState.value is CommentFloorState.Idle)

        controller.openFloor(CommentItem(commentId = 20L))
        runCurrent()
        controller.load("R_SO_4_2")
        runCurrent()
        controller.retryFloor()
        runCurrent()
        assertEquals(2, repo.calls.size)
        assertTrue(controller.floorState.value is CommentFloorState.Idle)
    }

    @Test
    fun `切换路由目标后不能重试旧评论键`() = runTest {
        val repo = RoutedRepository()
        val controller = routedController(repo)
        controller.openFloor(CommentItem(commentId = -10L, commentKey = "old!owner"))
        runCurrent()
        controller.loadTarget(CommentTarget.TrackTarget(TrackId.qq("other"), qqSongId = 124L))
        runCurrent()
        controller.retryFloor()
        runCurrent()
        assertEquals(1, repo.calls.size)
        assertTrue(controller.floorState.value is CommentFloorState.Idle)
    }

    @Test
    fun `分页失败沿原分页接口重试而不重开首页`() = runTest {
        val repo = LegacyRepository()
        val controller = legacyController(repo)
        repo.result = Result.success(FloorCommentsData(listOf(CommentItem(commentId = 101L, time = 321L)), true))
        controller.openFloor(CommentItem(commentId = 10L))
        runCurrent()

        repo.result = Result.failure(IllegalStateException("pagination"))
        controller.loadMoreFloor()
        runCurrent()
        assertTrue((controller.floorState.value as CommentFloorState.Success).loadMoreError != null)

        repo.result = Result.success(FloorCommentsData(listOf(CommentItem(commentId = 102L)), false))
        controller.loadMoreFloor()
        runCurrent()
        assertEquals(listOf(-1L, 321L, 321L), repo.calls.map { it.time })
        assertEquals(listOf(101L, 102L), (controller.floorState.value as CommentFloorState.Success).replies.map { it.commentId })
    }
}
