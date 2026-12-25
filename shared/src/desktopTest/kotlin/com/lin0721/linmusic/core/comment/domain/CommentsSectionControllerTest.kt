package com.lin0721.linmusic.core.comment.domain

import com.lin0721.linmusic.core.comment.data.CommentSortType
import com.lin0721.linmusic.core.comment.data.CommentsV2Data
import com.lin0721.linmusic.core.comment.data.FloorCommentsData
import com.lin0721.linmusic.core.comment.ui.CommentsState
import com.lin0721.linmusic.core.model.CommentItem
import com.lin0721.linmusic.core.model.CommentUser
import com.lin0721.linmusic.core.network.AppError
import com.lin0721.linmusic.core.network.AppString
import com.lin0721.linmusic.core.comment.data.QQAwareCommentRepository
import com.lin0721.linmusic.core.comment.data.qqSongThreadId
import com.lin0721.linmusic.core.network.ResourceProvider
import com.lin0721.linmusic.core.platform.AccountId
import com.lin0721.linmusic.core.platform.TrackId
import com.lin0721.linmusic.core.platform.UnifiedComment
import com.lin0721.linmusic.core.platform.UnifiedCreator
import com.lin0721.linmusic.core.platform.UnifiedRepliedComment
import com.lin0721.linmusic.core.platform.repository.CommentTarget
import com.lin0721.linmusic.core.platform.repository.PlatformCommentRepository
import com.lin0721.linmusic.core.platform.repository.PlatformCommentRouter
import com.lin0721.linmusic.core.platform.repository.UnifiedCommentsPage
import com.lin0721.linmusic.core.platform.repository.UnifiedFloorCommentsPage
import com.lin0721.linmusic.core.source.MusicPlatform
import com.lin0721.linmusic.core.qq.anonymousQqCommentService
import com.lin0721.linmusic.core.qq.qqCommentListResponse
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runTest
import okhttp3.mockwebserver.MockWebServer
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlinx.coroutines.ExperimentalCoroutinesApi

@OptIn(ExperimentalCoroutinesApi::class)
class CommentsSectionControllerTest {

    private val fakeResourceProvider = object : ResourceProvider() {
        override fun getString(key: AppString): String = "error"
    }

    private val testAuthor = CommentUser(userId = 99L, nickname = "测试用户", avatarUrl = "")

    private fun newController(repository: FakeCommentRepository, scope: TestScope) =
        CommentsSectionController(
            scope = scope,
            repository = repository,
            onToast = {},
            resourceProvider = fakeResourceProvider
        )

    @Test
    fun `load成功后状态为Success且带上第一页游标信息`() = runTest {
        val repository = FakeCommentRepository().apply {
            commentsV2Result = Result.success(
                CommentsV2Data(
                    comments = listOf(CommentItem(commentId = 1)),
                    totalCount = 100,
                    hasMore = true,
                    cursor = "999",
                    sortType = CommentSortType.RECOMMEND.wireValue
                )
            )
        }
        val controller = newController(repository, this)

        controller.load("R_SO_4_1")
        advanceUntilIdle()

        val state = controller.commentsState.value as CommentsState.Success
        assertEquals(1, state.comments.size)
        assertEquals(100, state.total)
        assertTrue(state.hasMore)
        assertEquals("999", state.cursor)
        assertEquals(CommentSortType.RECOMMEND, state.sortType)
    }

    @Test
    fun `load失败后状态为Error`() = runTest {
        val repository = FakeCommentRepository().apply {
            commentsV2Result = Result.failure(AppError.NetworkError)
        }
        val controller = newController(repository, this)

        controller.load("R_SO_4_1")
        advanceUntilIdle()

        assertTrue(controller.commentsState.value is CommentsState.Error)
    }

    @Test
    fun `loadMore请求第二页并把新评论追加到列表末尾`() = runTest {
        val repository = FakeCommentRepository().apply {
            commentsV2Result = Result.success(
                CommentsV2Data(comments = listOf(CommentItem(commentId = 1)), hasMore = true, cursor = "10")
            )
        }
        val controller = newController(repository, this)
        controller.load("R_SO_4_1")
        advanceUntilIdle()

        repository.commentsV2Result = Result.success(
            CommentsV2Data(comments = listOf(CommentItem(commentId = 2)), hasMore = false, cursor = "20")
        )
        controller.loadMore()
        advanceUntilIdle()

        val state = controller.commentsState.value as CommentsState.Success
        assertEquals(listOf(1L, 2L), state.comments.map { it.commentId })
        assertEquals(2, repository.lastGetCommentsV2Call?.pageNo)
        assertEquals(false, state.hasMore)
    }

    @Test
    fun `changeSort会重置分页并重新从第一页加载`() = runTest {
        val repository = FakeCommentRepository().apply {
            commentsV2Result = Result.success(CommentsV2Data(comments = listOf(CommentItem(commentId = 1))))
        }
        val controller = newController(repository, this)
        controller.load("R_SO_4_1")
        advanceUntilIdle()

        controller.changeSort(CommentSortType.HOT)
        advanceUntilIdle()

        assertEquals(1, repository.lastGetCommentsV2Call?.pageNo)
        assertEquals(CommentSortType.HOT, repository.lastGetCommentsV2Call?.sortType)
        val state = controller.commentsState.value as CommentsState.Success
        assertEquals(CommentSortType.HOT, state.sortType)
    }

    @Test
    fun `点赞先乐观更新再请求成功后保留新状态`() = runTest {
        val repository = FakeCommentRepository().apply {
            commentsV2Result = Result.success(
                CommentsV2Data(comments = listOf(CommentItem(commentId = 1, likedCount = 5, liked = false)))
            )
            likeResult = Result.success(Unit)
        }
        val controller = newController(repository, this)
        controller.load("R_SO_4_1")
        advanceUntilIdle()

        controller.like((controller.commentsState.value as CommentsState.Success).comments.first())
        advanceUntilIdle()

        val comment = (controller.commentsState.value as CommentsState.Success).comments.first()
        assertTrue(comment.liked)
        assertEquals(6, comment.likedCount)
    }

    @Test
    fun `点赞请求失败会回滚到点赞前的状态`() = runTest {
        val repository = FakeCommentRepository().apply {
            commentsV2Result = Result.success(
                CommentsV2Data(comments = listOf(CommentItem(commentId = 1, likedCount = 5, liked = false)))
            )
            likeResult = Result.failure(AppError.NetworkError)
        }
        val controller = newController(repository, this)
        controller.load("R_SO_4_1")
        advanceUntilIdle()

        controller.like((controller.commentsState.value as CommentsState.Success).comments.first())
        advanceUntilIdle()

        val comment = (controller.commentsState.value as CommentsState.Success).comments.first()
        assertEquals(false, comment.liked)
        assertEquals(5, comment.likedCount)
    }

    @Test
    fun `submitComment成功后把新评论插到列表最前面`() = runTest {
        val repository = FakeCommentRepository().apply {
            commentsV2Result = Result.success(CommentsV2Data(comments = listOf(CommentItem(commentId = 1))))
            addCommentResult = Result.success(CommentItem(commentId = 2, content = "hi"))
        }
        val controller = newController(repository, this)
        controller.load("R_SO_4_1")
        advanceUntilIdle()

        controller.submitComment("hi", testAuthor)
        advanceUntilIdle()

        val state = controller.commentsState.value as CommentsState.Success
        assertEquals(listOf(2L, 1L), state.comments.map { it.commentId })
    }

    @Test
    fun `submitComment拿不到新评论对象时插入本地乐观评论且total加1`() = runTest {
        val repository = FakeCommentRepository().apply {
            commentsV2Result = Result.success(CommentsV2Data(comments = listOf(CommentItem(commentId = 1)), totalCount = 10))
            addCommentResult = Result.success(null)
        }
        val controller = newController(repository, this)
        controller.load("R_SO_4_1")
        advanceUntilIdle()

        controller.submitComment("hi", testAuthor)
        advanceUntilIdle()

        val state = controller.commentsState.value as CommentsState.Success
        assertEquals(2, state.comments.size)
        assertEquals("hi", state.comments.first().content)
        assertEquals(testAuthor, state.comments.first().user)
        assertEquals(1L, state.comments[1].commentId)
        assertEquals(11, state.total)
    }

    @Test
    fun `deleteComment成功后从列表移除`() = runTest {
        val repository = FakeCommentRepository().apply {
            commentsV2Result = Result.success(
                CommentsV2Data(comments = listOf(CommentItem(commentId = 1), CommentItem(commentId = 2)), totalCount = 2)
            )
            deleteCommentResult = Result.success(Unit)
        }
        val controller = newController(repository, this)
        controller.load("R_SO_4_1")
        advanceUntilIdle()

        controller.deleteComment(CommentItem(commentId = 1))
        advanceUntilIdle()

        val state = controller.commentsState.value as CommentsState.Success
        assertEquals(listOf(2L), state.comments.map { it.commentId })
        assertEquals(1, state.total)
    }

    @Test
    fun `deleteComment失败后恢复原列表`() = runTest {
        val repository = FakeCommentRepository().apply {
            commentsV2Result = Result.success(CommentsV2Data(comments = listOf(CommentItem(commentId = 1)), totalCount = 1))
            deleteCommentResult = Result.failure(AppError.NetworkError)
        }
        val controller = newController(repository, this)
        controller.load("R_SO_4_1")
        advanceUntilIdle()

        controller.deleteComment(CommentItem(commentId = 1))
        advanceUntilIdle()

        val state = controller.commentsState.value as CommentsState.Success
        assertEquals(listOf(1L), state.comments.map { it.commentId })
        assertEquals(1, state.total)
    }

    private fun floorRepository(likeResult: Result<Unit>) = FakeCommentRepository().apply {
        commentsV2Result = Result.success(
            CommentsV2Data(comments = listOf(CommentItem(commentId = 1, likedCount = 5, liked = false)))
        )
        floorResult = Result.success(
            FloorCommentsData(
                comments = listOf(CommentItem(commentId = 2, likedCount = 3, liked = false, parentCommentId = 1)),
                hasMore = false,
                totalCount = 1
            )
        )
        this.likeResult = likeResult
    }

    @Test
    fun `楼层里给回复点赞会更新楼层状态`() = runTest {
        val controller = newController(floorRepository(Result.success(Unit)), this)
        controller.load("R_SO_4_1")
        advanceUntilIdle()
        controller.openFloor((controller.commentsState.value as CommentsState.Success).comments.first())
        advanceUntilIdle()

        controller.like((controller.floorState.value as CommentFloorState.Success).replies.first())
        advanceUntilIdle()

        val reply = (controller.floorState.value as CommentFloorState.Success).replies.first()
        assertTrue(reply.liked)
        assertEquals(4, reply.likedCount)
        val main = (controller.commentsState.value as CommentsState.Success).comments.first()
        assertEquals(false, main.liked)
        assertEquals(5, main.likedCount)
    }

    @Test
    fun `楼层里给回复点赞失败会回滚`() = runTest {
        val controller = newController(floorRepository(Result.failure(AppError.NetworkError)), this)
        controller.load("R_SO_4_1")
        advanceUntilIdle()
        controller.openFloor((controller.commentsState.value as CommentsState.Success).comments.first())
        advanceUntilIdle()

        controller.like((controller.floorState.value as CommentFloorState.Success).replies.first())
        advanceUntilIdle()

        val reply = (controller.floorState.value as CommentFloorState.Success).replies.first()
        assertEquals(false, reply.liked)
        assertEquals(3, reply.likedCount)
    }

    @Test
    fun `楼层里给楼主点赞同步到主列表`() = runTest {
        val controller = newController(floorRepository(Result.success(Unit)), this)
        controller.load("R_SO_4_1")
        advanceUntilIdle()
        controller.openFloor((controller.commentsState.value as CommentsState.Success).comments.first())
        advanceUntilIdle()

        controller.like((controller.floorState.value as CommentFloorState.Success).ownerComment)
        advanceUntilIdle()

        val owner = (controller.floorState.value as CommentFloorState.Success).ownerComment
        assertTrue(owner.liked)
        assertEquals(6, owner.likedCount)
        val main = (controller.commentsState.value as CommentsState.Success).comments.first()
        assertTrue(main.liked)
        assertEquals(6, main.likedCount)
    }

    @Test
    fun `openFloor成功后floorState为Success`() = runTest {
        val owner = CommentItem(commentId = 1, content = "owner")
        val repository = FakeCommentRepository().apply {
            floorResult = Result.success(
                FloorCommentsData(
                    comments = listOf(CommentItem(commentId = 2, content = "reply", parentCommentId = 1)),
                    hasMore = false,
                    totalCount = 1
                )
            )
        }
        val controller = newController(repository, this)

        controller.openFloor(owner)
        advanceUntilIdle()

        val state = controller.floorState.value as CommentFloorState.Success
        assertEquals(1L, state.ownerComment.commentId)
        assertEquals(listOf(2L), state.replies.map { it.commentId })
        assertEquals(false, state.hasMore)
    }

    @Test
    fun `closeFloor把floorState重置为Idle`() = runTest {
        val repository = FakeCommentRepository()
        val controller = newController(repository, this)
        controller.openFloor(CommentItem(commentId = 1))
        advanceUntilIdle()

        controller.closeFloor()

        assertTrue(controller.floorState.value is CommentFloorState.Idle)
    }

    @Test
    fun `切换排序后切回原排序命中缓存不重复发起网络请求`() = runTest {
        val repository = FakeCommentRepository().apply {
            commentsV2Result = Result.success(
                CommentsV2Data(comments = listOf(CommentItem(commentId = 101, content = "推荐内容")))
            )
        }
        val controller = newController(repository, this)

        // 1. 初次加载推荐
        controller.load("R_SO_4_1")
        advanceUntilIdle()
        val firstState = controller.commentsState.value as CommentsState.Success
        assertEquals(101L, firstState.comments.first().commentId)

        // 2. 切换到最新
        repository.commentsV2Result = Result.success(
            CommentsV2Data(comments = listOf(CommentItem(commentId = 202, content = "最新内容")))
        )
        controller.changeSort(CommentSortType.LATEST)
        advanceUntilIdle()
        val latestState = controller.commentsState.value as CommentsState.Success
        assertEquals(202L, latestState.comments.first().commentId)

        // 3. 切回推荐：直接命中缓存，哪怕 repository 失败也能立即呈现原推荐内容
        repository.commentsV2Result = Result.failure(AppError.NetworkError)
        controller.changeSort(CommentSortType.RECOMMEND)
        advanceUntilIdle()

        val restoredState = controller.commentsState.value as CommentsState.Success
        assertEquals(CommentSortType.RECOMMEND, restoredState.sortType)
        assertEquals(101L, restoredState.comments.first().commentId)
    }

    @Test
    fun `酷狗评论与楼层回复映射会保留 CommentUser platform 为 KUGOU`() = runTest {
        val kugouCommentsRepo = object : PlatformCommentRepository {
            override fun getComments(target: CommentTarget, pageNo: Int, pageSize: Int, cursor: String, sortType: CommentSortType) =
                flowOf(
                    Result.success(
                        UnifiedCommentsPage(
                            comments = listOf(
                                UnifiedComment(
                                    id = "7001",
                                    platform = MusicPlatform.KUGOU,
                                    author = UnifiedCreator(id = AccountId.kugou(123L), nickname = "酷狗主评"),
                                    content = "主评论",
                                    repliedTo = listOf(
                                        UnifiedRepliedComment(
                                            author = UnifiedCreator(id = AccountId.kugou(456L), nickname = "酷狗被回复人"),
                                            content = "原句",
                                            commentId = "7000"
                                        )
                                    )
                                )
                            )
                        )
                    )
                )
            override fun getFloorComments(target: CommentTarget, parentCommentId: String, cursorOrTime: Long, pageNo: Int, limit: Int, kugouSpecialId: String?) =
                flowOf(Result.success(UnifiedFloorCommentsPage(emptyList())))
            override fun addComment(target: CommentTarget, content: String) = flowOf(Result.success<UnifiedComment?>(null))
            override fun replyComment(target: CommentTarget, commentId: String, content: String, pid: String, replyUserName: String?, replyContent: String?, kugouSpecialId: String?) =
                flowOf(Result.success<UnifiedComment?>(null))
            override fun deleteComment(target: CommentTarget, commentId: String, tid: String?, kugouSpecialId: String?) = flowOf(Result.success(Unit))
            override fun likeComment(target: CommentTarget, commentId: String, like: Boolean) = flowOf(Result.success(Unit))
        }
        val stubRepo = object : PlatformCommentRepository {
            override fun getComments(target: CommentTarget, pageNo: Int, pageSize: Int, cursor: String, sortType: CommentSortType) =
                flowOf(Result.success(UnifiedCommentsPage(emptyList())))
            override fun getFloorComments(target: CommentTarget, parentCommentId: String, cursorOrTime: Long, pageNo: Int, limit: Int, kugouSpecialId: String?) =
                flowOf(Result.success(UnifiedFloorCommentsPage(emptyList())))
            override fun addComment(target: CommentTarget, content: String) = flowOf(Result.success<UnifiedComment?>(null))
            override fun replyComment(target: CommentTarget, commentId: String, content: String, pid: String, replyUserName: String?, replyContent: String?, kugouSpecialId: String?) =
                flowOf(Result.success<UnifiedComment?>(null))
            override fun deleteComment(target: CommentTarget, commentId: String, tid: String?, kugouSpecialId: String?) = flowOf(Result.success(Unit))
            override fun likeComment(target: CommentTarget, commentId: String, like: Boolean) = flowOf(Result.success(Unit))
        }
        val router = PlatformCommentRouter(
            mapOf(
                MusicPlatform.NETEASE to stubRepo,
                MusicPlatform.KUGOU to kugouCommentsRepo,
                MusicPlatform.QQ to stubRepo,
                MusicPlatform.KUWO to stubRepo,
                MusicPlatform.MIGU to stubRepo,
                MusicPlatform.LX to stubRepo
            )
        )
        val controller = CommentsSectionController(
            scope = this,
            repository = FakeCommentRepository(),
            onToast = {},
            resourceProvider = fakeResourceProvider,
            platformCommentRouter = router
        )

        controller.loadTarget(CommentTarget.TrackTarget(TrackId.kugou("KG_CMT_1")))
        advanceUntilIdle()

        val state = controller.commentsState.value as CommentsState.Success
        val item = state.comments.single()
        assertEquals(MusicPlatform.KUGOU, item.user.platform)
        assertEquals(123L, item.user.userId)
        assertEquals(MusicPlatform.KUGOU, item.beReplied?.single()?.user?.platform)
    }

    @Test
    fun `QQAwareCommentRepository 解析出的 CommentUser platform 为 QQ`() = runTest {
        val server = MockWebServer()
        server.enqueue(qqCommentListResponse("""{"CmId":"q1","Nick":"Q友","Content":"真好听","PubTime":1700000000}"""))
        server.start()
        try {
            val qqRepo = QQAwareCommentRepository(
                netease = FakeCommentRepository(),
                commentService = anonymousQqCommentService(server)
            )
            val flow = qqRepo.getCommentsV2(qqSongThreadId(12345L), 1, 20, "", CommentSortType.LATEST)
            var result: CommentsV2Data? = null
            flow.collect { result = it.getOrThrow() }
            assertEquals(MusicPlatform.QQ, result?.comments?.single()?.user?.platform)
        } finally {
            server.shutdown()
        }
    }

    private class RecordingQqRepository(var readOnly: Boolean = false) : PlatformCommentRepository {
        val cursors = mutableListOf<String>()
        val replied = mutableListOf<String>()
        val deleted = mutableListOf<String>()
        val floorCursors = mutableListOf<Long>()
        var writeResult: Result<Unit> = Result.success(Unit)
        var floorPages: List<UnifiedFloorCommentsPage> = emptyList()

        override fun getComments(target: CommentTarget, pageNo: Int, pageSize: Int, cursor: String, sortType: CommentSortType): Flow<Result<UnifiedCommentsPage>> {
            cursors += cursor
            val comments = if (pageNo == 1) {
                listOf(
                    UnifiedComment(id = "1!mine", platform = MusicPlatform.QQ, isSelf = true),
                    UnifiedComment(id = "1!other", platform = MusicPlatform.QQ)
                )
            } else {
                emptyList()
            }
            return flowOf(Result.success(UnifiedCommentsPage(comments, hasMore = true, cursor = "seq$pageNo", readOnly = readOnly)))
        }

        override fun getFloorComments(target: CommentTarget, parentCommentId: String, cursorOrTime: Long, pageNo: Int, limit: Int, kugouSpecialId: String?): Flow<Result<UnifiedFloorCommentsPage>> {
            floorCursors += cursorOrTime
            return flowOf(Result.success(floorPages.getOrElse(pageNo - 1) { UnifiedFloorCommentsPage(emptyList()) }))
        }
        override fun addComment(target: CommentTarget, content: String) = flowOf(Result.success<UnifiedComment?>(null))
        override fun replyComment(target: CommentTarget, commentId: String, content: String, pid: String, replyUserName: String?, replyContent: String?, kugouSpecialId: String?): Flow<Result<UnifiedComment?>> {
            replied += commentId
            return flowOf(Result.success(null))
        }
        override fun deleteComment(target: CommentTarget, commentId: String, tid: String?, kugouSpecialId: String?): Flow<Result<Unit>> {
            deleted += commentId
            return flowOf(writeResult)
        }
        override fun likeComment(target: CommentTarget, commentId: String, like: Boolean) = flowOf(writeResult)
    }

    private fun qqController(repository: RecordingQqRepository, scope: TestScope) = CommentsSectionController(
        scope = scope,
        repository = FakeCommentRepository(),
        onToast = {},
        resourceProvider = fakeResourceProvider,
        platformCommentRouter = PlatformCommentRouter(mapOf(MusicPlatform.QQ to repository))
    )

    private val qqTarget = CommentTarget.TrackTarget(TrackId.qq("mid"), qqSongId = 1L)

    @Test
    fun `QQ 开放点赞楼层回复删除与排序，且只能删本人评论`() = runTest {
        val repository = RecordingQqRepository()
        val controller = qqController(repository, this)
        controller.loadTarget(qqTarget)
        advanceUntilIdle()

        val state = controller.commentsState.value as CommentsState.Success
        assertFalse(state.readOnly)
        assertTrue(state.canLike && state.supportsFloor)
        assertTrue(state.canReply && state.canDelete && state.supportsSort)
        val (mine, other) = state.comments
        assertTrue(state.canDeleteComment(mine, currentUserId = null))
        assertFalse(state.canDeleteComment(other, currentUserId = 0L))

        controller.submitReply(other.commentId, "回复", testAuthor)
        controller.deleteComment(other)
        controller.deleteComment(mine)
        advanceUntilIdle()

        assertEquals(listOf("1!other"), repository.replied)
        assertEquals(listOf("1!mine"), repository.deleted)
    }

    @Test
    fun `QQ 翻页回传上一页游标而不是按页码换算`() = runTest {
        val repository = RecordingQqRepository()
        val controller = qqController(repository, this)
        controller.loadTarget(qqTarget)
        advanceUntilIdle()
        controller.loadMore()
        advanceUntilIdle()
        controller.changeSort(CommentSortType.HOT)
        advanceUntilIdle()

        assertEquals(listOf("", "seq1", ""), repository.cursors)
    }

    @Test
    fun `QQ 只读页不开放写操作但保留排序`() = runTest {
        val controller = qqController(RecordingQqRepository(readOnly = true), this)
        controller.loadTarget(qqTarget)
        advanceUntilIdle()

        val state = controller.commentsState.value as CommentsState.Success
        assertTrue(state.readOnly)
        assertFalse(state.canReply || state.canDelete || state.canLike)
        assertTrue(state.supportsSort && state.supportsFloor)
    }

    private fun floorPage(cursor: Long, vararg ids: String, total: Int = 0) = UnifiedFloorCommentsPage(
        comments = ids.map { UnifiedComment(id = it, platform = MusicPlatform.QQ, isSelf = true) },
        totalCount = total,
        hasMore = true,
        nextCursor = cursor
    )

    @Test
    fun `QQ 楼层用游标翻页，达到首页 Total 后停止`() = runTest {
        val repository = RecordingQqRepository(readOnly = true).apply {
            floorPages = listOf(floorPage(11L, "r1", "r2", total = 3), floorPage(22L, "r3"))
        }
        val controller = qqController(repository, this)
        controller.loadTarget(qqTarget)
        advanceUntilIdle()
        controller.openFloor((controller.commentsState.value as CommentsState.Success).comments.first())
        advanceUntilIdle()
        controller.loadMoreFloor()
        advanceUntilIdle()
        controller.loadMoreFloor()
        advanceUntilIdle()

        val floor = controller.floorState.value as CommentFloorState.Success
        assertEquals(listOf("r1", "r2", "r3"), floor.replies.map { it.commentKey })
        assertFalse(floor.hasMore)
        assertEquals(listOf(-1L, 11L), repository.floorCursors)
    }

    @Test
    fun `QQ 点赞失败回滚`() = runTest {
        val repository = RecordingQqRepository().apply { writeResult = Result.failure(AppError.NetworkError()) }
        val controller = qqController(repository, this)
        controller.loadTarget(qqTarget)
        advanceUntilIdle()

        controller.like((controller.commentsState.value as CommentsState.Success).comments.first())
        advanceUntilIdle()

        val comment = (controller.commentsState.value as CommentsState.Success).comments.first()
        assertFalse(comment.liked)
        assertEquals(0, comment.likedCount)
    }

    @Test
    fun `QQ 删除楼层回复只改楼层，失败时放回原位`() = runTest {
        val repository = RecordingQqRepository().apply { floorPages = listOf(floorPage(11L, "r1", "r2")) }
        val controller = qqController(repository, this)
        controller.loadTarget(qqTarget)
        advanceUntilIdle()
        controller.openFloor((controller.commentsState.value as CommentsState.Success).comments.first())
        advanceUntilIdle()
        fun floorKeys() = (controller.floorState.value as CommentFloorState.Success).replies.map { it.commentKey }
        val total = (controller.commentsState.value as CommentsState.Success).total

        repository.writeResult = Result.failure(AppError.NetworkError())
        controller.deleteComment((controller.floorState.value as CommentFloorState.Success).replies.first())
        advanceUntilIdle()
        assertEquals(listOf("r1", "r2"), floorKeys())

        repository.writeResult = Result.success(Unit)
        controller.deleteComment((controller.floorState.value as CommentFloorState.Success).replies.first())
        advanceUntilIdle()
        assertEquals(listOf("r2"), floorKeys())
        assertEquals(total, (controller.commentsState.value as CommentsState.Success).total)
    }

    @Test
    fun `QQ 只读线程可经平台路由展开楼层`() = runTest {
        val repository = RecordingQqRepository().apply { floorPages = listOf(floorPage(11L, "r1")) }
        val controller = CommentsSectionController(
            scope = this,
            repository = FakeCommentRepository(),
            onToast = {},
            resourceProvider = fakeResourceProvider,
            platformCommentRouter = PlatformCommentRouter(mapOf(MusicPlatform.QQ to repository))
        )
        controller.load(qqSongThreadId(1L))
        advanceUntilIdle()
        controller.openFloor(CommentItem(commentId = 5, commentKey = "1!root"))
        advanceUntilIdle()

        val floor = controller.floorState.value as CommentFloorState.Success
        assertEquals(listOf("r1"), floor.replies.map { it.commentKey })
    }

    @Test
    fun `评论翻页失败保留hasMore并记录loadMoreError，重试成功后清空并追加`() = runTest {
        val toasts = mutableListOf<String>()
        val repo = FakeCommentRepository().apply {
            commentsV2Result = Result.success(CommentsV2Data(comments = listOf(CommentItem(commentId = 1)), hasMore = true, cursor = "10"))
        }
        val controller = CommentsSectionController(this, repo, { toasts += it }, fakeResourceProvider)
        controller.load("R_SO_4_1")
        advanceUntilIdle()

        repo.commentsV2Result = Result.failure(IllegalStateException("翻页失败"))
        controller.loadMore()
        advanceUntilIdle()
        val failed = controller.commentsState.value as CommentsState.Success
        assertEquals(listOf(1L), failed.comments.map { it.commentId })
        assertTrue(failed.hasMore)
        assertFalse(failed.isLoadingMore)
        assertEquals("翻页失败", failed.loadMoreError)
        assertTrue(toasts.isEmpty())

        repo.commentsV2Result = Result.success(CommentsV2Data(comments = listOf(CommentItem(commentId = 2)), hasMore = false, cursor = "20"))
        controller.loadMore()
        advanceUntilIdle()
        val retried = controller.commentsState.value as CommentsState.Success
        assertEquals(listOf(1L, 2L), retried.comments.map { it.commentId })
        assertFalse(retried.hasMore)
        assertEquals(null, retried.loadMoreError)
    }
}
