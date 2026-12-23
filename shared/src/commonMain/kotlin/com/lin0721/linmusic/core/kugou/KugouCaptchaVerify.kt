package com.lin0721.linmusic.core.kugou

import com.lin0721.linmusic.core.captcha.PlatformCaptchaBroker
import com.lin0721.linmusic.core.captcha.PlatformCaptchaOutcome
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put

// 执行酷狗 ssa-code 三步验证：仅支持腾讯验证码(v_type == 23)
internal suspend fun verifyKugouChallenge(
    challenge: KugouSsaChallenge,
    authService: KugouAuthService,
    broker: PlatformCaptchaBroker
): Boolean {
    if (!broker.hasSubscribers || broker.isInCancelCooldown) return false
    return broker.runExclusive {
        if (!broker.hasSubscribers || broker.isInCancelCooldown) return@runExclusive false
        val info = authService.getVerifyInfo(eventId = challenge.ssaCode).getOrNull()
            ?: return@runExclusive false
        if (info.vType != KUGOU_VERIFY_TYPE_TENCENT || info.txAppId.isBlank()) {
            return@runExclusive false
        }
        val outcome = broker.requestVerification(
            eventId = challenge.ssaCode,
            txAppId = info.txAppId
        )
        if (outcome !is PlatformCaptchaOutcome.Verified) {
            return@runExclusive false
        }
        val verifyCode = "KGCodeTX|" + buildJsonObject {
            put("ticket", outcome.ticket)
            put("randstr", outcome.randstr)
            put("txappid", info.txAppId)
        }.toString()
        authService.verifyUserInfo(
            eventId = challenge.ssaCode,
            vType = info.vType,
            verifyCode = verifyCode,
            sid = challenge.sid,
            edt = challenge.edt
        ).isSuccess
    }
}

internal const val KUGOU_VERIFY_TYPE_TENCENT = 23
