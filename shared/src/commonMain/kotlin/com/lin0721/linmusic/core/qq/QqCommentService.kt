package com.lin0721.linmusic.core.qq

import com.lin0721.linmusic.core.auth.UserPreferences
import com.lin0721.linmusic.core.i18n.AppI18n
import com.lin0721.linmusic.core.kugou.runCatchingCancellable
import com.lin0721.linmusic.core.network.AppError
import com.lin0721.linmusic.core.source.MusicPlatform
import kotlinx.coroutines.flow.first
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId

data class QqAddCommentResultDto(
    val commentId: String,
    val parentCommentId: String = "",
    val subCode: Int = 0,
    val message: String = "",
    val verifyUrl: String = "",
    val authorNickname: String = "",
    val authorAvatarUrl: String = ""
)

data class QqCommentDto(
    val commentId: String,
    val seqNo: String,
    val content: String,
    val nickname: String,
    val avatarUrl: String,
    val likedCount: Int,
    // 秒级时间戳
    val pubTime: Long,
    val replyCount: Int,
    val liked: Boolean,
    val isSelf: Boolean
) {
    fun formatDate(zone: ZoneId): String {
        if (pubTime <= 0L) return ""
        val date = Instant.ofEpochSecond(pubTime).atZone(zone).toLocalDate()
        val today = LocalDate.now(zone)
        val s = AppI18n.current.social.comment
        return when {
            date == today -> s.qqDateToday
            date.year == today.year -> s.formatQqDate(null, date.monthValue, date.dayOfMonth)
            else -> s.formatQqDate(date.year, date.monthValue, date.dayOfMonth)
        }
    }
}

data class QqCommentPageDto(
    val comments: List<QqCommentDto>,
    val total: Int,
    val hasMore: Boolean
) {
    // 翻页游标是本页最后一条的 SeqNo
    val cursor: String get() = comments.lastOrNull()?.seqNo.orEmpty()
}

// QQ 音乐评论读写服务；开关关闭时匿名读取
class QqCommentService(
    private val cgiClient: QqCgiClient,
    private val userPreferences: UserPreferences,
    private val isEnabled: suspend () -> Boolean = { true }
) {
    // pageNo 从 1 起；方法名与参数参照 L-1124/QQMusicApi 的 comment 模块
    suspend fun getComments(
        bizId: String,
        hot: Boolean,
        pageNo: Int,
        pageSize: Int,
        cursor: String,
        bizType: Int = BIZ_TYPE_SONG
    ): Result<QqCommentPageDto> = runCatchingCancellable {
        val param = buildJsonObject {
            put("BizType", bizType)
            put("BizId", bizId)
            // 首页游标传空串
            put("LastCommentSeqNo", cursor.takeIf { it != "0" }.orEmpty())
            put("PageSize", pageSize)
            put("PageNum", (pageNo - 1).coerceAtLeast(0))
            put("PicEnable", 1)
            if (hot) {
                put("HotType", 1)
                put("WithAirborne", 0)
            } else {
                put("HashTagID", "")
                put("AudioEnable", 1)
                put("SelfSeeEnable", 1)
            }
        }
        readList(if (hot) "GetHotCommentList" else "GetNewCommentList", param)
    }

    // 回复列表按时间正序；Total 只在首页下发
    suspend fun getReplies(
        rootCommentId: String,
        pageNo: Int,
        pageSize: Int,
        cursor: String
    ): Result<QqCommentPageDto> = runCatchingCancellable {
        readList(
            "GetReplyCommentList",
            buildJsonObject {
                put("RootCmId", rootCommentId)
                put("LastCommentSeqNo", cursor)
                // 超过 20 返回 10000
                put("PageSize", pageSize.coerceIn(1, MAX_REPLY_PAGE_SIZE))
                put("PageNum", (pageNo - 1).coerceAtLeast(0))
                put("LastRankScore", "")
                put("RankType", 0)
                put("PicEnable", 1)
            }
        )
    }

    private suspend fun readList(method: String, param: JsonObject): QqCommentPageDto {
        val credential = if (isEnabled()) activeCredential() else null
        val response = try {
            requestRead(method, param, credential)
        } catch (e: AppError.Unauthorized) {
            // 凭证失效不影响公开浏览
            if (credential == null) throw e
            requestRead(method, param, null)
        }
        val subCode = response.data.qqSafeInt("SubCode", 0)
        if (subCode != 0) throw AppError.BizError(subCode, response.data.qqSafeString("Msg"))
        val list = response.data["CommentList"] as? JsonObject ?: throw AppError.ParseError
        val comments = (list["Comments"] as? JsonArray).orEmpty()
            .filterIsInstance<JsonObject>()
            .mapNotNull { it.toComment() }
        return QqCommentPageDto(
            comments = comments,
            total = list.qqSafeInt("Total", 0),
            hasMore = comments.isNotEmpty() && list.qqSafeInt("HasMore", 0) == 1
        )
    }

    private suspend fun requestRead(method: String, param: JsonObject, credential: QqCredential?): QqCgiResponse =
        cgiClient.executeCgi(
            module = "music.globalComment.CommentRead",
            method = method,
            param = param,
            credentialOverride = credential,
            skipActiveAccountCookies = credential == null
        )

    private fun JsonObject.toComment(): QqCommentDto? {
        val id = qqSafeString("CmId").ifBlank { return null }
        return QqCommentDto(
            commentId = id,
            seqNo = qqSafeString("SeqNo"),
            content = qqSafeString("Content").replace(QQ_EMOJI_CODE, "").trim(),
            nickname = qqSafeString("Nick"),
            avatarUrl = qqSafeString("Avatar"),
            likedCount = qqSafeInt("PraiseNum", 0),
            pubTime = qqSafeLong("PubTime"),
            replyCount = qqSafeInt("ReplyCnt", 0),
            liked = qqSafeInt("IsPraised", 0) == 1,
            isSelf = qqSafeInt("IsSelf", 0) == 1
        )
    }

    suspend fun addComment(
        bizId: String,
        content: String,
        bizType: Int = BIZ_TYPE_SONG,
        replyCommentId: String? = null,
        bizSubType: Int? = null
    ): Result<QqAddCommentResultDto> = runCatchingCancellable {
        val credential = activeCredential() ?: throw AppError.Unauthorized
        val cleanBizId = bizId.trim()
        require(cleanBizId.isNotEmpty()) { "缺少 QQ 评论业务 ID" }
        val cleanContent = content.trim()
        require(cleanContent.isNotEmpty()) { "评论内容不能为空" }

        val response = cgiClient.executeCgi(
            module = "music.globalComment.CommentWriteServer",
            method = "AddComment",
            param = buildJsonObject {
                put("Content", cleanContent)
                put("BizType", bizType)
                put("BizId", cleanBizId)
                replyCommentId?.trim()?.takeIf { it.isNotEmpty() }?.let {
                    put("RepliedCmId", it)
                }
                if (bizSubType != null) {
                    put("BizSubType", bizSubType)
                }
            },
            credentialOverride = credential
        )
        val subCode = response.data.qqSafeInt("SubCode", 0)
        val msg = response.data.qqSafeString("Msg")
        if (subCode != 0) {
            throw AppError.BizError(subCode, msg.ifBlank { "QQ 音乐评论发送失败 ($subCode)" })
        }
        val commentId = response.data.qqSafeString("AddedCmId")
        val verifyUrl = response.data.qqSafeString("VerifyUrl")
        // 触发风控时 SubCode 仍可能为 0
        if (commentId.isBlank() && verifyUrl.isNotBlank()) {
            throw AppError.BizError(-1, msg.ifBlank { "QQ 音乐要求安全验证，评论未发送" })
        }
        val account = userPreferences.activeAccountOf(MusicPlatform.QQ).first()
        QqAddCommentResultDto(
            authorNickname = account?.nickname.orEmpty(),
            authorAvatarUrl = account?.avatarUrl.orEmpty(),
            commentId = commentId,
            parentCommentId = response.data.qqSafeString("ParentCmId"),
            subCode = subCode,
            message = msg,
            verifyUrl = verifyUrl
        )
    }

    suspend fun deleteComment(commentId: String): Result<Unit> = runCatchingCancellable {
        val credential = activeCredential() ?: throw AppError.Unauthorized
        val cleanId = commentId.trim()
        require(cleanId.isNotEmpty()) { "缺少 QQ 评论 ID" }

        val response = cgiClient.executeCgi(
            module = "music.globalComment.CommentWriteServer",
            method = "DelComment",
            param = buildJsonObject { put("CommentId", cleanId) },
            credentialOverride = credential
        )
        // 大小写与 AddComment 不一致，开源实现读 SubCode，两种都认
        val subCode = response.data.qqSafeInt("Subcode", response.data.qqSafeInt("SubCode", 0))
        if (subCode != 0) {
            throw AppError.BizError(
                subCode,
                response.data.qqSafeString("Msg").ifBlank { "QQ 音乐评论删除失败 ($subCode)" }
            )
        }
    }

    // 接口依据 huxint/lyren 的 qq.cpp，模块名不带 music 前缀；成败看子请求 code
    suspend fun likeComment(commentId: String, like: Boolean): Result<Unit> = runCatchingCancellable {
        val credential = activeCredential() ?: throw AppError.Unauthorized
        val cleanId = commentId.trim()
        require(cleanId.isNotEmpty()) { "缺少 QQ 评论 ID" }

        cgiClient.executeCgi(
            module = "GlobalComment.GlobalCommentWriteServer",
            method = "UpdateHotComment",
            param = buildJsonObject {
                put("comment_id", cleanId)
                put("type", if (like) LIKE_TYPE_ADD else LIKE_TYPE_CANCEL)
                put("uin", credential.effectiveMusicId)
            },
            credentialOverride = credential
        )
        Unit
    }

    private suspend fun activeCredential(): QqCredential? {
        val account = userPreferences.activeAccountOf(MusicPlatform.QQ).first() ?: return null
        return QqCredential.fromCredentialMap(account.credentials, fallbackUid = account.effectivePlatformUid)
            .takeIf { it.isValid }
    }

    companion object {
        private const val LIKE_TYPE_ADD = 3
        private const val LIKE_TYPE_CANCEL = 4
        private const val MAX_REPLY_PAGE_SIZE = 20
        const val BIZ_TYPE_SONG = 1
        const val BIZ_TYPE_ALBUM = 2
        const val BIZ_TYPE_PLAYLIST = 3
        private val QQ_EMOJI_CODE = Regex("""\[em]e\d+\[/em]""")
    }
}
