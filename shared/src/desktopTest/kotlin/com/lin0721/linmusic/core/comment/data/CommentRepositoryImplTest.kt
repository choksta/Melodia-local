package com.lin0721.linmusic.core.comment.data

import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Test

class CommentRepositoryImplTest {

    private class FakeCommentApi(private val responseJson: String) : CommentApi {
        private val json = Json { ignoreUnknownKeys = true }

        override suspend fun getCommentsV2(body: CommentsV2Request): CommentsV2Response =
            json.decodeFromString(responseJson)

        override suspend fun getComments(threadId: String, body: CommentsRequest) = error("不应调用")
        override suspend fun likeComment(op: String, body: LikeCommentRequest) = error("不应调用")
        override suspend fun getFloorComments(body: FloorCommentsRequest) = error("不应调用")
        override suspend fun addComment(body: AddCommentRequest) = error("不应调用")
        override suspend fun replyComment(body: ReplyCommentRequest) = error("不应调用")
        override suspend fun deleteComment(body: DeleteCommentRequest) = error("不应调用")
    }

    private suspend fun load(comments: String, total: Int): CommentsV2Data {
        val api = FakeCommentApi("""{"code":200,"data":{"totalCount":$total,"hasMore":true,"cursor":"20","comments":[$comments]}}""")
        return CommentRepositoryImpl(api)
            .getCommentsV2("R_SO_4_1", 1, 20, "0", CommentSortType.RECOMMEND)
            .first()
            .getOrThrow()
    }

    @Test
    fun `过滤带 AI 标注的评论并保留普通评论与分页信息`() = runTest {
        val data = load(
            comments = """$AI_COMMENT,
                {"commentId":2,"user":{"nickname":"小宝"},"content":"同名用户","aiCommentLabel":null},
                {"commentId":3,"content":"好听","aiCommentLabel":""},
                {"commentId":4,"content":"无标注字段"}""",
            total = 3
        )

        assertEquals(listOf(2L, 3L, 4L), data.comments.map { it.commentId })
        assertEquals(3, data.totalCount)
        assertEquals(true, data.hasMore)
        assertEquals("20", data.cursor)
    }

    @Test
    fun `只有 AI 评论时返回空列表`() = runTest {
        val data = load(comments = AI_COMMENT, total = 0)

        assertEquals(emptyList<Long>(), data.comments.map { it.commentId })
        assertEquals(0, data.totalCount)
    }

    private companion object {
        const val AI_COMMENT =
            """{"commentId":9731082021,"user":{"nickname":"小宝"},"content":"你最喜欢的年度歌手是谁～","aiCommentLabel":"评论由AI生成"}"""
    }
}
