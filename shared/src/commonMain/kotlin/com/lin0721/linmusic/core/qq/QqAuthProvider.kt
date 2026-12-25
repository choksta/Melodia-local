package com.lin0721.linmusic.core.qq

import com.lin0721.linmusic.core.auth.PlatformAuthProvider
import com.lin0721.linmusic.core.auth.PlatformAuthResult
import com.lin0721.linmusic.core.auth.PlatformQrKey
import com.lin0721.linmusic.core.auth.PlatformQrPollResult
import com.lin0721.linmusic.core.auth.PlatformUserDetail
import com.lin0721.linmusic.core.auth.QrLoginMethod
import com.lin0721.linmusic.core.auth.StoredAccount
import com.lin0721.linmusic.core.network.AppError
import com.lin0721.linmusic.core.platform.AccountId
import com.lin0721.linmusic.core.source.MusicPlatform

private const val QQ_VIP_LABEL = "QQ音乐会员"

// QQ 音乐平台鉴权提供方
class QqAuthProvider(
    private val authService: QqAuthService,
    private val nowMs: () -> Long = { System.currentTimeMillis() }
) : PlatformAuthProvider {

    override val platform: MusicPlatform = MusicPlatform.QQ

    override suspend fun createQrLogin(method: QrLoginMethod): Result<PlatformQrKey> =
        authService.createQrLogin(method).map { qr ->
            PlatformQrKey(
                platform = MusicPlatform.QQ,
                key = qr.key,
                qrUrl = qr.qrUrl,
                qrImageBase64 = qr.qrImageBase64
            )
        }

    override suspend fun sendPhoneCaptcha(mobile: String): Result<Unit> =
        authService.sendPhoneCaptcha(mobile)

    override suspend fun loginByPhone(mobile: String, code: String, userid: String?): Result<PlatformAuthResult> =
        authService.loginByPhone(mobile, code).mapCatching(::toAuthResult)

    override suspend fun pollQrLogin(key: String): Result<PlatformQrPollResult> =
        authService.pollQrLogin(key).mapCatching { poll ->
            when (poll.state) {
                QqQrPollResult.State.WAITING -> PlatformQrPollResult.Waiting
                QqQrPollResult.State.CONFIRMING -> PlatformQrPollResult.Confirming()
                QqQrPollResult.State.EXPIRED -> PlatformQrPollResult.Expired
                QqQrPollResult.State.REJECTED -> PlatformQrPollResult.Failed(
                    message = poll.message.ifBlank { "已拒绝登录" },
                    errorCode = poll.rawCode
                )
                QqQrPollResult.State.FAILED -> PlatformQrPollResult.Failed(
                    message = poll.message.ifBlank { "QQ 音乐二维码登录失败" },
                    errorCode = poll.rawCode
                )
                QqQrPollResult.State.AUTHORIZED -> {
                    val credential = poll.credential
                        ?: return@mapCatching PlatformQrPollResult.Failed("获取 QQ 登录凭证失败", poll.rawCode)
                    PlatformQrPollResult.Authorized(toAuthResult(credential))
                }
            }
        }

    override suspend fun refreshSession(account: StoredAccount): Result<PlatformAuthResult> {
        val currentCredential = QqCredential.fromCredentialMap(
            account.credentials,
            fallbackUid = account.effectivePlatformUid
        )
        return authService.refreshToken(currentCredential).map { refreshed ->
            val merged = mergeCredential(currentCredential, refreshed)
            PlatformAuthResult(
                account.copy(
                    nickname = merged.nick.ifBlank { account.nickname },
                    avatarUrl = merged.logo.ifBlank { account.avatarUrl },
                    credentials = account.credentials + merged.toCredentialMap()
                )
            )
        }
    }

    override suspend fun fetchUserDetail(account: StoredAccount): Result<PlatformUserDetail> {
        val credential = QqCredential.fromCredentialMap(
            account.credentials,
            fallbackUid = account.effectivePlatformUid
        )
        return authService.fetchUserDetail(credential).map { detail ->
            val uid = detail.uid.ifBlank { account.effectivePlatformUid }
            PlatformUserDetail(
                accountId = AccountId.qq(uid),
                nickname = detail.nickname.ifBlank { account.nickname },
                avatarUrl = detail.avatarUrl.ifBlank { account.avatarUrl },
                vipLabel = if (detail.isVip) QQ_VIP_LABEL else "",
                isVip = detail.isVip,
                extra = mapOf("vip_level" to detail.vipLevel.toString())
            )
        }
    }

    override suspend fun logout(account: StoredAccount): Result<Unit> {
        val credential = QqCredential.fromCredentialMap(
            account.credentials,
            fallbackUid = account.effectivePlatformUid
        )
        return authService.logout(credential)
    }

    override fun isSessionInvalid(error: Throwable): Boolean = isExplicitQqTokenInvalid(error)

    private fun toAuthResult(credential: QqCredential): PlatformAuthResult {
        val uid = credential.effectiveMusicId
        if (uid.isBlank()) throw AppError.ParseError
        val now = nowMs()
        return PlatformAuthResult(
            StoredAccount(
                uid = uid.toLongOrNull() ?: 0L,
                nickname = credential.nick,
                avatarUrl = credential.logo,
                lastLoginRefreshAt = now,
                lastUsedAt = now,
                platform = MusicPlatform.QQ,
                platformUid = uid,
                credentials = credential.toCredentialMap()
            )
        )
    }

    private fun mergeCredential(previous: QqCredential, refreshed: QqCredential): QqCredential =
        refreshed.copy(
            musicid = refreshed.musicid.takeIf { it > 0L } ?: previous.musicid,
            strMusicid = refreshed.strMusicid.ifBlank { previous.strMusicid },
            refreshKey = refreshed.refreshKey.ifBlank { previous.refreshKey },
            refreshToken = refreshed.refreshToken.ifBlank { previous.refreshToken },
            accessToken = refreshed.accessToken.ifBlank { previous.accessToken },
            openid = refreshed.openid.ifBlank { previous.openid },
            unionid = refreshed.unionid.ifBlank { previous.unionid },
            loginType = refreshed.loginType.takeIf { it != 0 } ?: previous.loginType,
            encryptUin = refreshed.encryptUin.ifBlank { previous.encryptUin },
            nick = refreshed.nick.ifBlank { previous.nick },
            logo = refreshed.logo.ifBlank { previous.logo }
        )
}
