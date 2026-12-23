package com.lin0721.linmusic.core.comment.data

import com.lin0721.linmusic.core.model.CommentItem
import com.lin0721.linmusic.core.qq.anonymousQqCommentService
import com.lin0721.linmusic.core.qq.qqCommentListResponse
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.ZoneId

class QQAwareCommentRepositoryTest {

    private class FakeNetease : CommentRepository {
        var v2Calls = 0
        override fun getComments(songId: Long, limit: Int, offset: Int): Flow<Result<CommentsResponse>> = flowOf(Result.success(CommentsResponse()))
        override fun getComments(threadId: String, limit: Int, offset: Int): Flow<Result<CommentsResponse>> = flowOf(Result.success(CommentsResponse()))
        override fun likeComment(threadId: String, commentId: Long, like: Boolean): Flow<Result<Unit>> = flowOf(Result.success(Unit))
        override fun getCommentsV2(threadId: String, pageNo: Int, pageSize: Int, cursor: String, sortType: CommentSortType): Flow<Result<CommentsV2Data>> {
            v2Calls++
            return flowOf(Result.success(CommentsV2Data(totalCount = 7)))
        }
        override fun getFloorComments(threadId: String, parentCommentId: Long, time: Long, limit: Int): Flow<Result<FloorCommentsData>> = flowOf(Result.success(FloorCommentsData()))
        override fun addComment(threadId: String, content: String): Flow<Result<CommentItem?>> = flowOf(Result.success(null))
        override fun replyComment(threadId: String, commentId: Long, content: String): Flow<Result<CommentItem?>> = flowOf(Result.success(null))
        override fun deleteComment(threadId: String, commentId: Long): Flow<Result<Unit>> = flowOf(Result.success(Unit))
    }

    private val body = """
        {"CmId":"1!abc","SeqNo":"901","Nick":"甲","Avatar":"http://a","Content":"好听[em]e400822[/em]","PraiseNum":3,"PubTime":1700000000,"ReplyCnt":2,"IsSelf":0}
    """.trimIndent()

    private fun MockWebServer.takeReq0() =
        Json.parseToJsonElement(takeRequest().body.readUtf8()).jsonObject["req_0"]!!.jsonObject

    @Test
    fun latestCommentsArePagedBySeqNoAndEmojiCodesStripped() = runBlocking {
        MockWebServer().use { server ->
            server.enqueue(qqCommentListResponse(body, total = 45, hasMore = true))
            server.enqueue(qqCommentListResponse(body, total = 45))
            val repo = QQAwareCommentRepository(FakeNetease(), anonymousQqCommentService(server), ZoneId.of("Asia/Shanghai"))

            val data = repo.getCommentsV2(qqSongThreadId(97773), 1, 20, "", CommentSortType.LATEST).first().getOrThrow()

            val comment = data.comments.single()
            assertEquals("好听", comment.content)
            assertEquals("1!abc", comment.commentKey)
            assertEquals(1_700_000_000_000L, comment.time)
            assertEquals(45, data.totalCount)
            assertEquals("901", data.cursor)
            assertTrue(data.hasMore)

            val first = server.takeReq0()
            assertEquals("music.globalComment.CommentRead", first["module"]!!.jsonPrimitive.content)
            assertEquals("GetNewCommentList", first["method"]!!.jsonPrimitive.content)
            val param = first["param"]!!.jsonObject
            assertEquals("97773", param["BizId"]!!.jsonPrimitive.content)
            assertEquals("0", param["PageNum"]!!.jsonPrimitive.content)
            assertEquals("", param["LastCommentSeqNo"]!!.jsonPrimitive.content)

            repo.getCommentsV2(qqSongThreadId(97773), 2, 20, data.cursor, CommentSortType.LATEST).first().getOrThrow()
            val next = server.takeReq0()["param"]!!.jsonObject
            assertEquals("1", next["PageNum"]!!.jsonPrimitive.content)
            assertEquals("901", next["LastCommentSeqNo"]!!.jsonPrimitive.content)
        }
    }

    @Test
    fun hotSortRequestsHotList() = runBlocking {
        MockWebServer().use { server ->
            server.enqueue(qqCommentListResponse(body))
            val repo = QQAwareCommentRepository(FakeNetease(), anonymousQqCommentService(server))

            val data = repo.getCommentsV2(qqSongThreadId(1), 1, 20, "", CommentSortType.HOT).first().getOrThrow()

            assertFalse(data.hasMore)
            assertEquals("GetHotCommentList", server.takeReq0()["method"]!!.jsonPrimitive.content)
        }
    }

    @Test
    fun unmatchedSongAndWriteOperationsFailWithoutNetwork() = runBlocking {
        MockWebServer().use { server ->
            val netease = FakeNetease()
            val repo = QQAwareCommentRepository(netease, anonymousQqCommentService(server))

            val unmatched = repo.getCommentsV2(qqSongThreadId(0), 1, 20, "0", CommentSortType.LATEST).first()
            assertEquals("未在 QQ 音乐找到这首歌的评论", unmatched.exceptionOrNull()?.message)
            assertTrue(repo.addComment(qqSongThreadId(1), "hi").first().isFailure)
            assertTrue(repo.likeComment(qqSongThreadId(1), 1, true).first().isFailure)
            assertEquals(0, server.requestCount)
            assertEquals(0, netease.v2Calls)
        }
    }

    @Test
    fun neteaseThreadsAreDelegated() = runBlocking {
        val netease = FakeNetease()
        val repo = QQAwareCommentRepository(netease, anonymousQqCommentService(MockWebServer()))

        val data = repo.getCommentsV2("R_SO_4_1", 1, 20, "0", CommentSortType.RECOMMEND).first().getOrThrow()

        assertEquals(7, data.totalCount)
        assertEquals(1, netease.v2Calls)
    }

    @Test
    fun nonZeroCodeIsFailure() = runBlocking {
        MockWebServer().use { server ->
            server.enqueue(MockResponse().setBody("""{"code":-1}"""))
            val repo = QQAwareCommentRepository(FakeNetease(), anonymousQqCommentService(server))

            assertTrue(repo.getCommentsV2(qqSongThreadId(1), 1, 20, "0", CommentSortType.LATEST).first().isFailure)
        }
    }
}
