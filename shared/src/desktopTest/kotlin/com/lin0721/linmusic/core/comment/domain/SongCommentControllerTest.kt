package com.lin0721.linmusic.core.comment.domain

import com.lin0721.linmusic.core.auth.StoredAccount
import com.lin0721.linmusic.core.auth.UserPreferences
import com.lin0721.linmusic.core.auth.UserProfile
import com.lin0721.linmusic.core.comment.data.CommentSortType
import com.lin0721.linmusic.core.comment.data.CommentsV2Data
import com.lin0721.linmusic.core.comment.data.FloorCommentsData
import com.lin0721.linmusic.core.comment.ui.CommentsState
import com.lin0721.linmusic.core.i18n.AppI18n
import com.lin0721.linmusic.core.model.CommentItem
import com.lin0721.linmusic.core.network.AppString
import com.lin0721.linmusic.core.network.ResourceProvider
import com.lin0721.linmusic.core.platform.KugouTrackMeta
import com.lin0721.linmusic.core.platform.PlatformEnablement
import com.lin0721.linmusic.core.platform.TrackId
import com.lin0721.linmusic.core.platform.UnifiedComment
import com.lin0721.linmusic.core.platform.UnifiedCreator
import com.lin0721.linmusic.core.platform.UnifiedTrack
import com.lin0721.linmusic.core.platform.repository.CommentTarget
import com.lin0721.linmusic.core.platform.repository.PlatformCommentRepository
import com.lin0721.linmusic.core.platform.repository.PlatformCommentRouter
import com.lin0721.linmusic.core.platform.repository.UnifiedCommentsPage
import com.lin0721.linmusic.core.platform.repository.UnifiedFloorCommentsPage
import com.lin0721.linmusic.core.source.ExternalTrack
import com.lin0721.linmusic.core.source.MusicPlatform
import com.lin0721.linmusic.core.source.PlatformSearchProvider
import com.lin0721.linmusic.core.source.QQSongIdResolver
import com.lin0721.linmusic.feature.podcast.ui.InMemoryPreferencesStore
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class SongCommentControllerTest {

    private val fakeResourceProvider = object : ResourceProvider() {
        override fun getString(key: AppString): String = "error"
    }

    private class FakePlatformCommentRepo(private val platform: MusicPlatform) : PlatformCommentRepository {
        val loadedTargets = mutableListOf<CommentTarget>()
        var commentsPage: UnifiedCommentsPage = UnifiedCommentsPage(
            comments = listOf(
                UnifiedComment(
                    id = "101",
                    platform = platform,
                    author = UnifiedCreator(nickname = "测试"),
                    content = "平台评论"
                )
            ),
            totalCount = 1
        )
        var floorPage: UnifiedFloorCommentsPage = UnifiedFloorCommentsPage(
            comments = listOf(UnifiedComment(id = "201", platform = platform, content = "楼层回复")),
            totalCount = 1
        )

        override fun getComments(
            target: CommentTarget,
            pageNo: Int,
            pageSize: Int,
            cursor: String,
            sortType: CommentSortType
        ): Flow<Result<UnifiedCommentsPage>> {
            loadedTargets += target
            return flowOf(Result.success(commentsPage))
        }

        override fun getFloorComments(
            target: CommentTarget,
            parentCommentId: String,
            cursorOrTime: Long,
            pageNo: Int,
            limit: Int,
            kugouSpecialId: String?
        ): Flow<Result<UnifiedFloorCommentsPage>> = flowOf(Result.success(floorPage))

        override fun addComment(target: CommentTarget, content: String): Flow<Result<UnifiedComment?>> =
            flowOf(Result.success(UnifiedComment(id = "301", platform = platform, content = content)))

        override fun replyComment(
            target: CommentTarget,
            commentId: String,
            content: String,
            pid: String,
            replyUserName: String?,
            replyContent: String?,
            kugouSpecialId: String?
        ): Flow<Result<UnifiedComment?>> =
            flowOf(Result.success(UnifiedComment(id = "302", platform = platform, content = content)))

        override fun deleteComment(
            target: CommentTarget,
            commentId: String,
            tid: String?,
            kugouSpecialId: String?
        ): Flow<Result<Unit>> = flowOf(Result.success(Unit))

        override fun likeComment(target: CommentTarget, commentId: String, like: Boolean): Flow<Result<Unit>> =
            flowOf(Result.success(Unit))
    }

    private class FakeQqSearch(
        private val handler: suspend (String) -> List<ExternalTrack>
    ) : PlatformSearchProvider {
        override val platform: MusicPlatform = MusicPlatform.QQ
        override suspend fun search(keyword: String, offset: Int, limit: Int): List<ExternalTrack> = handler(keyword)
    }

    private fun TestScope.newController(
        commentRepository: FakeCommentRepository = FakeCommentRepository(),
        userPreferences: UserPreferences = UserPreferences(InMemoryPreferencesStore()),
        qqSearch: PlatformSearchProvider? = null,
        router: PlatformCommentRouter? = null,
        enablement: PlatformEnablement = PlatformEnablement.AlwaysEnabled
    ): Pair<SongCommentController, CoroutineScope> {
        val controllerScope = CoroutineScope(coroutineContext + SupervisorJob())
        val controller = SongCommentController(
            scope = controllerScope,
            commentRepository = commentRepository,
            resourceProvider = fakeResourceProvider,
            userPreferences = userPreferences,
            qqSongIdResolver = QQSongIdResolver(qqSearch),
            platformCommentRouter = router,
            platformEnablement = enablement
        )
        return controller to controllerScope
    }

    @Test
    fun `打开网易云曲目走R_SO_4线程并加载成功`() = runTest {
        val repo = FakeCommentRepository().apply {
            commentsV2Result = Result.success(
                CommentsV2Data(comments = listOf(CommentItem(commentId = 1L, content = "你好")), totalCount = 1)
            )
        }
        val (controller, scope) = newController(commentRepository = repo)
        try {
            val request = SongCommentRequest("歌名", "歌手", SongCommentTarget.Netease(12345L))

            controller.open(request)
            advanceUntilIdle()

            assertEquals("R_SO_4_12345", repo.lastGetCommentsV2Call?.threadId)
            assertEquals(request, controller.activeRequest.value)
            assertEquals(MusicPlatform.NETEASE, controller.activePlatform)
            val state = controller.commentsState.value as CommentsState.Success
            assertEquals(1, state.comments.size)
        } finally {
            scope.cancel()
        }
    }

    @Test
    fun `打开酷狗Unified走PlatformCommentRouter`() = runTest {
        val kugouRepo = FakePlatformCommentRepo(MusicPlatform.KUGOU)
        val router = PlatformCommentRouter(mapOf(MusicPlatform.KUGOU to kugouRepo))
        val (controller, scope) = newController(router = router)
        try {
            val unified = UnifiedTrack(
                id = TrackId.kugou("KG_1"),
                name = "酷狗歌",
                artists = emptyList(),
                artistNames = "歌手A",
                kugouMeta = KugouTrackMeta(hash = "KG_1", mixSongId = 777L)
            )

            controller.open(SongCommentRequest("酷狗歌", "歌手A", SongCommentTarget.Unified(unified)))
            advanceUntilIdle()

            assertEquals(MusicPlatform.KUGOU, controller.activePlatform)
            val target = kugouRepo.loadedTargets.single() as CommentTarget.TrackTarget
            assertEquals(777L, target.kugouMixSongId)
            assertEquals(TrackId.kugou("KG_1"), target.trackId)
        } finally {
            scope.cancel()
        }
    }

    @Test
    fun `外部酷我曲目经QQSongIdResolver解析后走QQ_SO线程`() = runTest {
        val repo = FakeCommentRepository()
        val kwTrack = ExternalTrack(id = "kw1", name = "夜曲", artists = "周杰伦", platform = MusicPlatform.KUWO)
        val qqSearch = FakeQqSearch {
            listOf(ExternalTrack(id = "mid1", name = "夜曲", artists = "周杰伦", platform = MusicPlatform.QQ, qqSongId = 6666L))
        }
        val (controller, scope) = newController(commentRepository = repo, qqSearch = qqSearch)
        try {
            controller.open(SongCommentRequests.fromExternal(kwTrack))
            advanceUntilIdle()

            assertEquals("QQ_SO_6666", repo.lastGetCommentsV2Call?.threadId)
            assertEquals(MusicPlatform.QQ, controller.activePlatform)
        } finally {
            scope.cancel()
        }
    }

    @Test
    fun `外部曲目解析失败时走QQ_SO_0线程`() = runTest {
        val repo = FakeCommentRepository()
        val kwTrack = ExternalTrack(id = "kw2", name = "未知歌", artists = "未知歌手", platform = MusicPlatform.KUWO)
        val qqSearch = FakeQqSearch { emptyList() }
        val (controller, scope) = newController(commentRepository = repo, qqSearch = qqSearch)
        try {
            controller.open(SongCommentRequests.fromExternal(kwTrack))
            advanceUntilIdle()

            assertEquals("QQ_SO_0", repo.lastGetCommentsV2Call?.threadId)
        } finally {
            scope.cancel()
        }
    }

    @Test
    fun `QQ平台关闭时外部QQ曲目回退到QQ_SO线程`() = runTest {
        val repo = FakeCommentRepository()
        val qqRepo = FakePlatformCommentRepo(MusicPlatform.QQ)
        val router = PlatformCommentRouter(
            repositories = mapOf(MusicPlatform.QQ to qqRepo),
            enablement = PlatformEnablement { it != MusicPlatform.QQ }
        )
        val qqTrack = ExternalTrack(
            id = "qq_mid",
            name = "青花瓷",
            artists = "周杰伦",
            platform = MusicPlatform.QQ,
            qqSongId = 9999L
        )
        val (controller, scope) = newController(
            commentRepository = repo,
            router = router,
            enablement = PlatformEnablement { it != MusicPlatform.QQ }
        )
        try {
            controller.open(SongCommentRequests.fromExternal(qqTrack))
            advanceUntilIdle()

            assertTrue(qqRepo.loadedTargets.isEmpty())
            assertEquals("QQ_SO_9999", repo.lastGetCommentsV2Call?.threadId)
        } finally {
            scope.cancel()
        }
    }

    @Test
    fun `快速切歌时先进入Loading且旧解析结果不覆盖新曲目`() = runTest {
        val deferredA = CompletableDeferred<List<ExternalTrack>>()
        val deferredB = CompletableDeferred<List<ExternalTrack>>()
        val repo = FakeCommentRepository().apply {
            commentsV2Result = Result.success(
                CommentsV2Data(comments = listOf(CommentItem(commentId = 1L, content = "ok")), totalCount = 1)
            )
        }
        val qqSearch = FakeQqSearch { keyword ->
            if (keyword.contains("歌A")) deferredA.await() else deferredB.await()
        }
        val (controller, scope) = newController(commentRepository = repo, qqSearch = qqSearch)
        try {
            val reqA = SongCommentRequests.fromExternal(
                ExternalTrack(id = "a", name = "歌A", artists = "歌手A", platform = MusicPlatform.KUWO)
            )
            val reqB = SongCommentRequests.fromExternal(
                ExternalTrack(id = "b", name = "歌B", artists = "歌手B", platform = MusicPlatform.KUWO)
            )

            controller.open(reqA)
            runCurrent()
            assertTrue(controller.commentsState.value is CommentsState.Loading)

            controller.open(reqB)
            runCurrent()
            assertTrue(controller.commentsState.value is CommentsState.Loading)

            deferredB.complete(
                listOf(ExternalTrack(id = "mb", name = "歌B", artists = "歌手B", platform = MusicPlatform.QQ, qqSongId = 2002L))
            )
            advanceUntilIdle()
            assertEquals("QQ_SO_2002", repo.lastGetCommentsV2Call?.threadId)

            deferredA.complete(
                listOf(ExternalTrack(id = "ma", name = "歌A", artists = "歌手A", platform = MusicPlatform.QQ, qqSongId = 1001L))
            )
            advanceUntilIdle()
            assertEquals("QQ_SO_2002", repo.lastGetCommentsV2Call?.threadId)
            assertEquals(reqB, controller.activeRequest.value)
        } finally {
            scope.cancel()
        }
    }

    @Test
    fun `切歌与close会关闭已展开楼层并清空activeRequest`() = runTest {
        val repo = FakeCommentRepository().apply {
            commentsV2Result = Result.success(
                CommentsV2Data(comments = listOf(CommentItem(commentId = 10L)), totalCount = 1)
            )
            floorResult = Result.success(
                FloorCommentsData(comments = listOf(CommentItem(commentId = 20L, parentCommentId = 10L)), totalCount = 1)
            )
        }
        val (controller, scope) = newController(commentRepository = repo)
        try {
            controller.open(SongCommentRequest("A", "X", SongCommentTarget.Netease(1L)))
            advanceUntilIdle()
            controller.openCommentFloor(CommentItem(commentId = 10L))
            advanceUntilIdle()
            assertTrue(controller.floorState.value is CommentFloorState.Success)

            controller.open(SongCommentRequest("B", "Y", SongCommentTarget.Netease(2L)))
            assertTrue(controller.floorState.value is CommentFloorState.Idle)
            assertTrue(controller.commentsState.value is CommentsState.Loading)
            advanceUntilIdle()
            assertTrue(controller.commentsState.value is CommentsState.Success)

            controller.close()
            assertNull(controller.activeRequest.value)
            assertTrue(controller.floorState.value is CommentFloorState.Idle)
            assertTrue(controller.commentsState.value is CommentsState.Loading)
        } finally {
            scope.cancel()
        }
    }

    @Test
    fun `未登录时网易云点赞与发评发提示且不发起写请求`() = runTest {
        val repo = FakeCommentRepository().apply {
            commentsV2Result = Result.success(
                CommentsV2Data(comments = listOf(CommentItem(commentId = 1L, liked = false)), totalCount = 1)
            )
        }
        val (controller, scope) = newController(commentRepository = repo)
        val toasts = mutableListOf<String>()
        val collectJob = launch { controller.toastEvent.collect { toasts += it } }
        try {
            controller.open(SongCommentRequest("歌", "人", SongCommentTarget.Netease(10L)))
            advanceUntilIdle()

            controller.likeComment(CommentItem(commentId = 1L, liked = false))
            controller.submitComment("你好")
            advanceUntilIdle()

            assertEquals(2, toasts.size)
            assertEquals(AppI18n.current.home.toastLoginAccountFirst, toasts.first())
            val state = controller.commentsState.value as CommentsState.Success
            assertEquals(false, state.comments.first().liked)
        } finally {
            collectJob.cancel()
            scope.cancel()
        }
    }

    @Test
    fun `酷狗点赞提示不支持且已登录网易云可正常发评点赞`() = runTest {
        val prefs = UserPreferences(InMemoryPreferencesStore())
        prefs.saveUserProfile(UserProfile(uid = 99L, nickname = "我", avatarUrl = ""))
        prefs.upsertPlatformAccount(
            StoredAccount(uid = 1L, nickname = "KG", platform = MusicPlatform.KUGOU),
            activate = true
        )
        val repo = FakeCommentRepository().apply {
            commentsV2Result = Result.success(
                CommentsV2Data(comments = listOf(CommentItem(commentId = 1L, liked = false)), totalCount = 1)
            )
            addCommentResult = Result.success(CommentItem(commentId = 2L, content = "新评"))
        }
        val kugouRepo = FakePlatformCommentRepo(MusicPlatform.KUGOU)
        val router = PlatformCommentRouter(mapOf(MusicPlatform.KUGOU to kugouRepo))
        val (controller, scope) = newController(commentRepository = repo, userPreferences = prefs, router = router)
        val toasts = mutableListOf<String>()
        val collectJob = launch { controller.toastEvent.collect { toasts += it } }
        try {
            controller.open(SongCommentRequest("NE", "人", SongCommentTarget.Netease(10L)))
            advanceUntilIdle()
            controller.likeComment(CommentItem(commentId = 1L, liked = false))
            controller.submitComment("新评")
            advanceUntilIdle()

            val neState = controller.commentsState.value as CommentsState.Success
            assertEquals(true, neState.comments.first { it.commentId == 1L }.liked)
            assertEquals(2L, neState.comments.first().commentId)

            controller.open(
                SongCommentRequest(
                    "KG",
                    "人",
                    SongCommentTarget.Unified(
                        UnifiedTrack(
                            id = TrackId.kugou("H1"),
                            name = "KG",
                            artists = emptyList(),
                            artistNames = "人",
                            kugouMeta = KugouTrackMeta(hash = "H1", mixSongId = 123L)
                        )
                    )
                )
            )
            advanceUntilIdle()
            controller.likeComment(CommentItem(commentId = 101L))
            advanceUntilIdle()

            assertTrue(toasts.contains(AppI18n.current.social.comment.toastKugouLikeUnsupported))
        } finally {
            collectJob.cancel()
            scope.cancel()
        }
    }

    @Test
    fun `外部曲目解析未完成时发评与回复不会发出空线程请求`() = runTest {
        val prefs = UserPreferences(InMemoryPreferencesStore())
        prefs.saveUserProfile(UserProfile(uid = 99L, nickname = "我", avatarUrl = ""))
        val gate = CompletableDeferred<List<ExternalTrack>>()
        var addCalled = false
        val repo = object : com.lin0721.linmusic.core.comment.data.CommentRepository by FakeCommentRepository() {
            override fun addComment(threadId: String, content: String) =
                flowOf(Result.success(null)).also { addCalled = true }
        }
        val qqSearch = FakeQqSearch { gate.await() }
        val controllerScope = CoroutineScope(coroutineContext + SupervisorJob())
        val controller = SongCommentController(
            scope = controllerScope,
            commentRepository = repo,
            resourceProvider = fakeResourceProvider,
            userPreferences = prefs,
            qqSongIdResolver = QQSongIdResolver(qqSearch)
        )
        try {
            controller.open(
                SongCommentRequests.fromExternal(
                    ExternalTrack(id = "kw_wait", name = "等待中", artists = "歌手", platform = MusicPlatform.KUWO)
                )
            )
            runCurrent()
            controller.submitComment("提前发送")
            controller.submitCommentReply(1L, "提前回复")
            runCurrent()

            assertEquals(false, addCalled)
            assertTrue(controller.composerState.value is CommentComposerState.Idle)
        } finally {
            gate.complete(emptyList())
            controllerScope.cancel()
        }
    }
}
