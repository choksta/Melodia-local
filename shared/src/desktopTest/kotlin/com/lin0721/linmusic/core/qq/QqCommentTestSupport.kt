package com.lin0721.linmusic.core.qq

import com.lin0721.linmusic.core.auth.UserPreferences
import com.lin0721.linmusic.feature.podcast.ui.InMemoryPreferencesStore
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer

// 未登录状态下指向 MockWebServer 的评论服务
fun anonymousQqCommentService(server: MockWebServer): QqCommentService {
    val userPreferences = UserPreferences(InMemoryPreferencesStore())
    val config = QqConfig(cgiUrl = server.url("/cgi-bin/musicu.fcg").toString(), urlRewriter = { it })
    return QqCommentService(QqCgiClient(config, userPreferences), userPreferences)
}

fun qqCommentListResponse(comments: String, total: Int = 1, hasMore: Boolean = false): MockResponse =
    MockResponse().setBody(
        """{"code":0,"req_0":{"code":0,"data":{"SubCode":0,"CommentList":{"Total":$total,"HasMore":${if (hasMore) 1 else 0},"Comments":[$comments]}}}}"""
    )
