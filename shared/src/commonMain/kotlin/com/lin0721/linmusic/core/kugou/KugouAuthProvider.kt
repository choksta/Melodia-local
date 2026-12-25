package com.lin0721.linmusic.core.kugou

import com.lin0721.linmusic.core.auth.PlatformAuthProvider
import com.lin0721.linmusic.core.auth.PlatformAuthResult
import com.lin0721.linmusic.core.auth.PlatformQrKey
import com.lin0721.linmusic.core.auth.PlatformQrPollResult
import com.lin0721.linmusic.core.auth.PlatformUserDetail
import com.lin0721.linmusic.core.auth.QrLoginMethod
import com.lin0721.linmusic.core.auth.StoredAccount
import com.lin0721.linmusic.core.log.AppLogger
import com.lin0721.linmusic.core.network.AppError
import com.lin0721.linmusic.core.platform.AccountId
import com.lin0721.linmusic.core.source.MusicPlatform

private const val TAG = "KugouAuthProvider"

// 酷狗音乐平台鉴权提供方
class KugouAuthProvider(
    private val authService: KugouAuthService,
    private val nowMs: () -> Long = { System.currentTimeMillis() }
) : PlatformAuthProvider {

    override val platform: MusicPlatform = MusicPlatform.KUGOU

    override suspend fun createQrLogin(method: QrLoginMethod): Result<PlatformQrKey> =
        authService.createQrLogin().map { qr ->
            PlatformQrKey(
                platform = MusicPlatform.KUGOU,
                key = qr.key,
                qrUrl = qr.qrUrl,
                qrImageBase64 = qr.qrImageBase64
            )
        }

    override suspend fun pollQrLogin(key: String): Result<PlatformQrPollResult> =
        runCatchingCancellable {
            val poll = authService.pollQrLogin(key).getOrThrow()
            when (poll.state) {
                KugouQrPollResult.State.EXPIRED -> PlatformQrPollResult.Expired
                KugouQrPollResult.State.WAITING -> PlatformQrPollResult.Waiting
                KugouQrPollResult.State.CONFIRMING -> PlatformQrPollResult.Confirming(
                    nickname = poll.nickname.ifBlank { null },
                    avatarUrl = poll.avatarUrl.ifBlank { null }
                )
                KugouQrPollResult.State.FAILED -> PlatformQrPollResult.Failed(
                    message = poll.message.ifBlank { "酷狗二维码登录失败" },
                    errorCode = poll.rawStatus
                )
                KugouQrPollResult.State.AUTHORIZED -> {
                    val auth = toAuthResult(
                        userid = poll.userid,
                        nickname = poll.nickname,
                        avatarUrl = poll.avatarUrl,
                        credentials = mapOf("token" to poll.token, "userid" to poll.userid)
                    )
                    // 扫码结果不含 vip_token、t1，续期一次补齐
                    val completed = refreshSession(auth.account).getOrElse {
                        AppLogger.w(TAG, "扫码登录后补齐酷狗凭据失败", it)
                        auth
                    }
                    PlatformQrPollResult.Authorized(completed)
                }
            }
        }

    override suspend fun sendPhoneCaptcha(mobile: String): Result<Unit> =
        authService.sendPhoneCaptcha(mobile)

    override suspend fun loginByPhone(
        mobile: String,
        code: String,
        userid: String?
    ): Result<PlatformAuthResult> =
        authService.loginByPhone(mobile = mobile, code = code, userid = userid).mapCatching { cred ->
            toAuthResult(
                userid = cred.userid,
                nickname = cred.nickname,
                avatarUrl = cred.avatarUrl,
                credentials = cred.toCredentialMap(),
                vipLabel = if (cred.vipType > 0) "酷狗 VIP" else ""
            )
        }

    override suspend fun refreshSession(account: StoredAccount): Result<PlatformAuthResult> =
        authService.refreshToken(
            token = account.credentials["token"].orEmpty(),
            userid = account.effectivePlatformUid,
            t1Cookie = account.credentials["t1"].orEmpty()
        ).mapCatching { cred ->
            // 避免用空 token 覆盖仍有效的凭据
            if (cred.token.isBlank()) throw AppError.ParseError
            PlatformAuthResult(
                account.copy(
                    nickname = cred.nickname.ifBlank { account.nickname },
                    avatarUrl = cred.avatarUrl.ifBlank { account.avatarUrl },
                    // 响应可能不带 userid，沿用账号自身的
                    credentials = account.credentials + cred.toCredentialMap() +
                        ("userid" to account.effectivePlatformUid)
                )
            )
        }

    override suspend fun fetchUserDetail(account: StoredAccount): Result<PlatformUserDetail> =
        authService.fetchUserDetail(
            token = account.credentials["token"],
            userid = account.effectivePlatformUid
        ).map { detail ->
            val isVip = detail.isVip > 0 || detail.vipType > 0
            PlatformUserDetail(
                accountId = AccountId.kugou(detail.userid.takeIf { it > 0L }?.toString() ?: account.effectivePlatformUid),
                nickname = detail.nickname,
                avatarUrl = detail.pic,
                vipLabel = if (isVip) "酷狗 VIP" else "",
                isVip = isVip,
                extra = mapOf(
                    "vip_type" to detail.vipType.toString(),
                    "signature" to detail.signature
                )
            )
        }

    override fun isSessionInvalid(error: Throwable): Boolean = isExplicitKugouTokenInvalid(error)

    private fun toAuthResult(
        userid: String,
        nickname: String,
        avatarUrl: String,
        credentials: Map<String, String>,
        vipLabel: String = ""
    ): PlatformAuthResult {
        // 缺少用户 ID 时服务层会以 "0" 代替
        if (userid.isBlank() || userid == "0") throw AppError.ParseError
        val now = nowMs()
        return PlatformAuthResult(
            StoredAccount(
                uid = userid.toLongOrNull() ?: 0L,
                nickname = nickname,
                avatarUrl = avatarUrl,
                lastLoginRefreshAt = now,
                lastUsedAt = now,
                platform = MusicPlatform.KUGOU,
                platformUid = userid,
                credentials = credentials,
                vipLabel = vipLabel
            )
        )
    }
}

// 判定酷狗异常是否为“服务端明确拒绝 token / 登录态失效”；网络波动与风控挑战不在此列，避免误踢账号
internal fun isExplicitKugouTokenInvalid(error: Throwable?): Boolean {
    if (error == null) return false
    if (error is AppError.Unauthorized) return true
    if (error is KugouRiskException || error is AppError.NetworkError || error is AppError.RiskControl) return false
    if (error is AppError.BizError) {
        if (error.code in KUGOU_EXPLICIT_TOKEN_INVALID_CODES) return true
        val msg = error.rawMsg.orEmpty().lowercase()
        val hasTokenInvalidWord = msg.contains("token") &&
            (msg.contains("无效") || msg.contains("过期") || msg.contains("失效") ||
                msg.contains("invalid") || msg.contains("expired"))
        if (hasTokenInvalidWord) return true
        if (msg.contains("登录已失效") || msg.contains("登录过期") ||
            msg.contains("请重新登录") || msg.contains("请先登录")
        ) {
            return true
        }
    }
    return false
}
