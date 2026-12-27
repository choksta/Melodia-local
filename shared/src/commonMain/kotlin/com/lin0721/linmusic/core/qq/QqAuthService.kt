package com.lin0721.linmusic.core.qq

import com.lin0721.linmusic.core.auth.QrLoginMethod
import com.lin0721.linmusic.core.captcha.CAPTCHA_ERROR_NO_BROWSER
import com.lin0721.linmusic.core.captcha.PlatformCaptchaBroker
import com.lin0721.linmusic.core.captcha.PlatformCaptchaOutcome
import com.lin0721.linmusic.core.kugou.runCatchingCancellable
import com.lin0721.linmusic.core.network.AppError
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonObjectBuilder
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.put
import java.net.SocketTimeoutException
import java.util.Base64
import java.util.UUID
import kotlin.random.Random

enum class QqPhoneAuthFailure {
    INVALID_PHONE,
    ACCOUNT_NOT_BOUND,
    INVALID_SMS_CODE,
    TOO_FREQUENT,
    DEVICE_LIMIT,
    RISK_CONTROL,
    VERIFICATION_CANCELLED,
    VERIFICATION_TIMEOUT,
    VERIFICATION_UNSUPPORTED,
    BROWSER_UNAVAILABLE,
    VERIFICATION_FAILED
}

class QqPhoneAuthException(val reason: QqPhoneAuthFailure) : Exception(reason.name)

// QQ 音乐鉴权服务：QQ/微信扫码（Web 协议）与手机验证码（Android 协议）
class QqAuthService(
    private val cgiClient: QqCgiClient,
    private val nowMs: () -> Long = { System.currentTimeMillis() },
    private val captchaBroker: PlatformCaptchaBroker? = null
) {
    // 同一实例内发送与登录须复用同一随机设备 ID
    private val androidDeviceId: String = UUID.randomUUID().toString().replace("-", "")

    suspend fun sendPhoneCaptcha(phoneNo: String): Result<Unit> = runCatchingCancellable {
        val cleanPhone = phoneNo.trim()
        if (!QQ_PHONE_REGEX.matches(cleanPhone)) {
            throw QqPhoneAuthException(QqPhoneAuthFailure.INVALID_PHONE)
        }
        val firstResp = requestSendPhoneCode(cleanPhone)
        when (firstResp.code) {
            0 -> return@runCatchingCancellable
            QQ_CODE_NEED_VERIFY -> {
                val securityUrl = firstResp.data.qqString("securityURL")
                if (!isAllowedQqVerificationUrl(securityUrl)) {
                    throw QqPhoneAuthException(QqPhoneAuthFailure.VERIFICATION_FAILED)
                }
                val broker = captchaBroker
                    ?: throw QqPhoneAuthException(QqPhoneAuthFailure.VERIFICATION_UNSUPPORTED)
                when (val outcome = broker.requestWebVerification(securityUrl)) {
                    PlatformCaptchaOutcome.WebPassed -> {
                        val retryResp = requestSendPhoneCode(cleanPhone)
                        when (retryResp.code) {
                            0 -> return@runCatchingCancellable
                            QQ_CODE_NEED_VERIFY -> throw QqPhoneAuthException(QqPhoneAuthFailure.RISK_CONTROL)
                            else -> throw mapPhoneAuthError(retryResp.code)
                        }
                    }
                    PlatformCaptchaOutcome.Cancelled ->
                        throw QqPhoneAuthException(QqPhoneAuthFailure.VERIFICATION_CANCELLED)
                    PlatformCaptchaOutcome.Timeout ->
                        throw QqPhoneAuthException(QqPhoneAuthFailure.VERIFICATION_TIMEOUT)
                    PlatformCaptchaOutcome.Unsupported ->
                        throw QqPhoneAuthException(QqPhoneAuthFailure.VERIFICATION_UNSUPPORTED)
                    is PlatformCaptchaOutcome.Failed -> {
                        val failure = if (outcome.message == CAPTCHA_ERROR_NO_BROWSER) {
                            QqPhoneAuthFailure.BROWSER_UNAVAILABLE
                        } else {
                            QqPhoneAuthFailure.VERIFICATION_FAILED
                        }
                        throw QqPhoneAuthException(failure)
                    }
                    is PlatformCaptchaOutcome.Verified ->
                        throw QqPhoneAuthException(QqPhoneAuthFailure.VERIFICATION_FAILED)
                }
            }
            else -> throw mapPhoneAuthError(firstResp.code)
        }
    }

    suspend fun loginByPhone(phoneNo: String, code: String): Result<QqCredential> = runCatchingCancellable {
        val cleanPhone = phoneNo.trim()
        val cleanCode = code.trim()
        if (!QQ_PHONE_REGEX.matches(cleanPhone)) {
            throw QqPhoneAuthException(QqPhoneAuthFailure.INVALID_PHONE)
        }
        if (cleanCode.isEmpty()) {
            throw QqPhoneAuthException(QqPhoneAuthFailure.INVALID_SMS_CODE)
        }
        val resp = cgiClient.executeCgi(
            module = "music.login.LoginServer",
            method = "Login",
            param = buildJsonObject {
                put("code", cleanCode)
                put("loginMode", 1)
                put("phoneNo", cleanPhone)
            },
            commReplacement = buildAndroidPhoneComm(includeLoginType = true),
            userAgentOverride = QqConfig.ANDROID_USER_AGENT,
            includeReferer = false,
            skipActiveAccountCookies = true,
            allowErrorCodes = PHONE_LOGIN_HANDLED_CODES,
            notifyUnauthorized = false
        )
        when (resp.code) {
            0 -> QqCredential.fromJson(resp.data).takeIf { it.isValid } ?: throw AppError.ParseError
            QQ_CODE_NEED_VERIFY -> throw QqPhoneAuthException(QqPhoneAuthFailure.RISK_CONTROL)
            else -> throw mapPhoneAuthError(resp.code)
        }
    }

    private suspend fun requestSendPhoneCode(cleanPhone: String): QqCgiResponse =
        cgiClient.executeCgi(
            module = "music.login.LoginServer",
            method = "SendPhoneAuthCode",
            param = buildJsonObject {
                put("tmeAppid", QqConfig.ANDROID_TME_APP_ID)
                put("areaCode", QqConfig.DEFAULT_PHONE_AREA_CODE)
                put("phoneNo", cleanPhone)
            },
            commReplacement = buildAndroidPhoneComm(includeLoginType = false),
            userAgentOverride = QqConfig.ANDROID_USER_AGENT,
            includeReferer = false,
            skipActiveAccountCookies = true,
            allowErrorCodes = PHONE_LOGIN_HANDLED_CODES,
            notifyUnauthorized = false
        )

    private fun buildAndroidPhoneComm(includeLoginType: Boolean): JsonObject = buildJsonObject {
        putAndroidDeviceComm()
        put("tmeLoginMethod", QqConfig.ANDROID_LOGIN_METHOD_PHONE)
        if (includeLoginType) {
            put("tmeLoginType", QqConfig.ANDROID_LOGIN_TYPE_PHONE)
        }
    }

    // 以网页标识续期换来的凭据没有歌单写权限
    private fun buildAndroidRefreshComm(credential: QqCredential): JsonObject = buildJsonObject {
        putAndroidDeviceComm()
        put("tmeLoginType", credential.loginType)
    }

    private fun JsonObjectBuilder.putAndroidDeviceComm() {
        QqConfig.androidComm().forEach { (k, v) -> put(k, v) }
        put("OpenUDID", androidDeviceId)
        put("udid", androidDeviceId)
    }

    suspend fun createQrLogin(method: QrLoginMethod = QrLoginMethod.DEFAULT): Result<QqQrCreateResult> =
        runCatchingCancellable {
            when (method) {
                QrLoginMethod.WECHAT -> createWechatQr()
                QrLoginMethod.DEFAULT, QrLoginMethod.QQ -> createQqQr()
            }
        }

    suspend fun pollQrLogin(key: String): Result<QqQrPollResult> = runCatchingCancellable {
        when {
            key.startsWith(WX_KEY_PREFIX) -> pollWechatQr(key.removePrefix(WX_KEY_PREFIX))
            key.startsWith(QQ_KEY_PREFIX) -> pollQqQr(key.removePrefix(QQ_KEY_PREFIX))
            else -> pollQqQr(key)
        }
    }

    suspend fun refreshToken(credential: QqCredential): Result<QqCredential> = runCatchingCancellable {
        val param = buildRefreshParam(credential)
        val response = cgiClient.executeCgi(
            module = "music.login.LoginServer",
            method = "Login",
            param = param,
            commOverrides = mapOf("tmeLoginType" to JsonPrimitive(credential.loginType)),
            commReplacement = if (credential.usesAndroidClient) buildAndroidRefreshComm(credential) else null,
            userAgentOverride = if (credential.usesAndroidClient) QqConfig.ANDROID_USER_AGENT else null,
            credentialOverride = credential,
            skipActiveAccountCookies = true,
            notifyUnauthorized = false
        )
        QqCredential.fromJson(response.data)
    }

    suspend fun checkExpired(credential: QqCredential): Result<Boolean> = runCatchingCancellable {
        val response = cgiClient.executeCgi(
            module = "music.UserInfo.userInfoServer",
            method = "GetLoginUserInfo",
            credentialOverride = credential,
            allowErrorCodes = QQ_EXPLICIT_TOKEN_INVALID_CODES,
            notifyUnauthorized = false
        )
        response.code != 0
    }

    suspend fun logout(credential: QqCredential): Result<Unit> = runCatchingCancellable {
        cgiClient.executeCgi(
            module = "music.login.LoginServer",
            method = "Logout",
            credentialOverride = credential,
            notifyUnauthorized = false
        )
    }

    suspend fun fetchUserDetail(credential: QqCredential): Result<QqUserDetailDto> = runCatchingCancellable {
        val infoResp = cgiClient.executeCgi(
            module = "music.UserInfo.userInfoServer",
            method = "GetLoginUserInfo",
            credentialOverride = credential,
            notifyUnauthorized = true
        )
        val userInfo = infoResp.data
        val nickname = userInfo.qqString("nick")
            .ifBlank { (userInfo["info"] as? JsonObject)?.qqString("nick").orEmpty() }
            .ifBlank { credential.nick }
        val avatar = userInfo.qqString("headurl")
            .ifBlank { userInfo.qqString("logo") }
            .ifBlank { (userInfo["info"] as? JsonObject)?.qqString("logo").orEmpty() }
            .ifBlank { credential.logo }
        val uid = userInfo.qqString("uin")
            .ifBlank { userInfo.qqString("str_musicid") }
            .ifBlank { credential.effectiveMusicId }

        val vipLevel = runCatchingCancellable {
            val vipResp = cgiClient.executeCgi(
                module = "VipLogin.VipLoginInter",
                method = "vip_login_base",
                credentialOverride = credential,
                notifyUnauthorized = false
            )
            (vipResp.data["identity"] as? JsonObject)?.get("vip")?.let { elem ->
                (elem as? JsonPrimitive)?.intOrNull
            } ?: 0
        }.getOrDefault(0)

        QqUserDetailDto(
            uid = uid,
            nickname = nickname,
            avatarUrl = avatar,
            vipLevel = vipLevel,
            isVip = vipLevel > 0
        )
    }

    private suspend fun createQqQr(): QqQrCreateResult {
        val response = cgiClient.executeRawHttp(
            method = "GET",
            url = QqConfig.QQ_PTQR_SHOW_URL,
            params = mapOf(
                "appid" to QqConfig.QQ_PT_APP_ID,
                "e" to "2",
                "l" to "M",
                "s" to "3",
                "d" to "72",
                "v" to "4",
                "t" to Random.nextDouble().toString(),
                "daid" to QqConfig.QQ_DAID,
                "pt_3rd_aid" to QqConfig.QQ_PT_3RD_AID
            ),
            headers = mapOf("Referer" to QqConfig.QQ_PTLOGIN_REFERER),
            binaryResponse = true
        )
        if (response.httpCode !in 200..299 || response.bodyBytes.isEmpty()) {
            throw AppError.NetworkError()
        }
        val qrsig = response.cookies["qrsig"]?.takeIf { it.isNotBlank() }
            ?: throw AppError.ParseError
        val imageBase64 = Base64.getEncoder().encodeToString(response.bodyBytes)
        return QqQrCreateResult(
            method = QrLoginMethod.QQ,
            key = "$QQ_KEY_PREFIX$qrsig",
            qrImageBase64 = imageBase64
        )
    }

    private suspend fun createWechatQr(): QqQrCreateResult {
        val connectResp = cgiClient.executeRawHttp(
            method = "GET",
            url = QqConfig.WX_QR_CONNECT_URL,
            params = mapOf(
                "appid" to QqConfig.WX_APP_ID,
                "redirect_uri" to QqConfig.WX_REDIRECT_URI,
                "response_type" to "code",
                "scope" to "snsapi_login",
                "state" to "STATE",
                "href" to QqConfig.WX_POPUP_CSS
            )
        )
        if (connectResp.httpCode !in 200..299 || connectResp.bodyText.isBlank()) {
            throw AppError.NetworkError()
        }
        val uuid = extractWxUuid(connectResp.bodyText) ?: throw AppError.ParseError
        val imageResp = cgiClient.executeRawHttp(
            method = "GET",
            url = "${QqConfig.WX_QR_IMAGE_BASE_URL}/$uuid",
            headers = mapOf("Referer" to QqConfig.WX_QR_CONNECT_REFERER),
            binaryResponse = true
        )
        if (imageResp.httpCode !in 200..299 || imageResp.bodyBytes.isEmpty()) {
            throw AppError.NetworkError()
        }
        val imageBase64 = Base64.getEncoder().encodeToString(imageResp.bodyBytes)
        return QqQrCreateResult(
            method = QrLoginMethod.WECHAT,
            key = "$WX_KEY_PREFIX$uuid",
            qrImageBase64 = imageBase64
        )
    }

    private suspend fun pollQqQr(qrsig: String): QqQrPollResult {
        val response = cgiClient.executeRawHttp(
            method = "GET",
            url = QqConfig.QQ_PTQR_LOGIN_URL,
            params = mapOf(
                "u1" to QqConfig.QQ_LOGIN_JUMP_URL,
                "ptqrtoken" to QqSigner.hash33(qrsig).toString(),
                "ptredirect" to "0",
                "h" to "1",
                "t" to "1",
                "g" to "1",
                "from_ui" to "1",
                "ptlang" to "2052",
                "action" to "0-0-${nowMs()}",
                "js_ver" to QqConfig.QQ_JS_VER,
                "js_type" to "1",
                "pt_uistyle" to "40",
                "aid" to QqConfig.QQ_PT_APP_ID,
                "daid" to QqConfig.QQ_DAID,
                "pt_3rd_aid" to QqConfig.QQ_PT_3RD_AID,
                "has_onekey" to "1"
            ),
            headers = mapOf("Referer" to QqConfig.QQ_PTLOGIN_REFERER),
            cookies = mapOf("qrsig" to qrsig)
        )
        if (response.httpCode !in 200..299) {
            throw AppError.NetworkError()
        }
        val args = parsePtuiCb(response.bodyText) ?: throw AppError.ParseError
        val code = args.firstOrNull()?.toIntOrNull() ?: throw AppError.ParseError
        val message = args.getOrNull(4).orEmpty()
        return when (code) {
            66 -> QqQrPollResult(state = QqQrPollResult.State.WAITING, rawCode = code, message = message)
            67 -> QqQrPollResult(state = QqQrPollResult.State.CONFIRMING, rawCode = code, message = message)
            68 -> QqQrPollResult(state = QqQrPollResult.State.REJECTED, rawCode = code, message = message)
            65 -> QqQrPollResult(state = QqQrPollResult.State.EXPIRED, rawCode = code, message = message)
            0 -> {
                val redirectUrl = args.getOrNull(2).orEmpty()
                val (uin, ptsigx) = extractQqRedirectParams(redirectUrl) ?: throw AppError.ParseError
                val credential = authorizeQqQr(uin = uin, ptsigx = ptsigx)
                QqQrPollResult(state = QqQrPollResult.State.AUTHORIZED, credential = credential, rawCode = code)
            }
            else -> QqQrPollResult(state = QqQrPollResult.State.FAILED, rawCode = code, message = message)
        }
    }

    private suspend fun authorizeQqQr(uin: String, ptsigx: String): QqCredential {
        val checkSigResp = cgiClient.executeRawHttp(
            method = "GET",
            url = QqConfig.QQ_CHECK_SIG_URL,
            params = mapOf(
                "uin" to uin,
                "pttype" to "1",
                "service" to "ptqrlogin",
                "nodirect" to "0",
                "ptsigx" to ptsigx,
                "s_url" to QqConfig.QQ_LOGIN_JUMP_URL,
                "ptlang" to "2052",
                "ptredirect" to "100",
                "aid" to QqConfig.QQ_PT_APP_ID,
                "daid" to QqConfig.QQ_DAID,
                "j_later" to "0",
                "low_login_hour" to "0",
                "regmaster" to "0",
                "pt_login_type" to "3",
                "pt_aid" to "0",
                "pt_aaid" to "16",
                "pt_light" to "0",
                "pt_3rd_aid" to QqConfig.QQ_PT_3RD_AID
            ),
            headers = mapOf("Referer" to QqConfig.QQ_PTLOGIN_REFERER),
            followRedirects = false
        )
        val pSkey = checkSigResp.cookies["p_skey"]?.takeIf { it.isNotBlank() }
            ?: throw AppError.ParseError

        val authResp = cgiClient.executeRawHttp(
            method = "POST",
            url = QqConfig.QQ_OAUTH_AUTHORIZE_URL,
            formBody = mapOf(
                "response_type" to "code",
                "client_id" to QqConfig.QQ_PT_3RD_AID,
                "redirect_uri" to QqConfig.QQ_REDIRECT_URI,
                "scope" to "get_user_info,get_app_friends",
                "state" to "state",
                "switch" to "",
                "from_ptlogin" to "1",
                "src" to "1",
                "update_auth" to "1",
                "openapi" to "1010_1030",
                "g_tk" to QqSigner.hash33(pSkey, QqConfig.DEFAULT_G_TK).toString(),
                "auth_time" to ((nowMs() / 1000L) * 1000L).toString(),
                "ui" to UUID.randomUUID().toString()
            ),
            cookies = checkSigResp.cookies,
            followRedirects = false
        )
        val location = authResp.header("Location").orEmpty()
        val code = extractOAuthCode(location) ?: throw AppError.ParseError

        val cgiResp = cgiClient.executeCgi(
            module = "QQConnectLogin.LoginServer",
            method = "QQLogin",
            param = buildJsonObject { put("code", code) },
            commOverrides = mapOf("tmeLoginType" to JsonPrimitive(QqConfig.LOGIN_TYPE_QQ)),
            skipActiveAccountCookies = true,
            notifyUnauthorized = false
        )
        return QqCredential.fromJson(cgiResp.data)
    }

    private suspend fun pollWechatQr(uuid: String): QqQrPollResult {
        val response = try {
            cgiClient.executeRawHttp(
                method = "GET",
                url = QqConfig.WX_QR_POLL_URL,
                params = mapOf(
                    "uuid" to uuid,
                    "_" to ((nowMs() / 1000L) * 1000L).toString()
                ),
                headers = mapOf("Referer" to QqConfig.WX_QR_REFERER),
                readTimeoutMs = QqConfig.WX_POLL_READ_TIMEOUT_MS
            )
        } catch (err: AppError.NetworkError) {
            if (err.cause is SocketTimeoutException) {
                return QqQrPollResult(state = QqQrPollResult.State.WAITING, rawCode = 408)
            }
            throw err
        }
        if (response.httpCode !in 200..299) {
            throw AppError.NetworkError()
        }
        val (errCode, wxCode) = parseWxQrResponse(response.bodyText) ?: throw AppError.ParseError
        return when (errCode) {
            408 -> QqQrPollResult(state = QqQrPollResult.State.WAITING, rawCode = errCode)
            404 -> QqQrPollResult(state = QqQrPollResult.State.CONFIRMING, rawCode = errCode)
            403 -> QqQrPollResult(state = QqQrPollResult.State.REJECTED, rawCode = errCode)
            402 -> QqQrPollResult(state = QqQrPollResult.State.EXPIRED, rawCode = errCode)
            405 -> {
                if (wxCode.isBlank()) throw AppError.ParseError
                val credential = authorizeWechatQr(wxCode)
                QqQrPollResult(state = QqQrPollResult.State.AUTHORIZED, credential = credential, rawCode = errCode)
            }
            else -> QqQrPollResult(state = QqQrPollResult.State.FAILED, rawCode = errCode)
        }
    }

    private suspend fun authorizeWechatQr(code: String): QqCredential {
        val cgiResp = cgiClient.executeCgi(
            module = "music.login.LoginServer",
            method = "Login",
            param = buildJsonObject {
                put("code", code)
                put("strAppid", QqConfig.WX_APP_ID)
            },
            commOverrides = mapOf("tmeLoginType" to JsonPrimitive(QqConfig.LOGIN_TYPE_WECHAT)),
            skipActiveAccountCookies = true,
            notifyUnauthorized = false
        )
        return QqCredential.fromJson(cgiResp.data)
    }

    companion object {
        internal const val QQ_KEY_PREFIX = "qq:"
        internal const val WX_KEY_PREFIX = "wx:"
        internal const val QQ_CODE_NEED_VERIFY = 20276
        internal const val QQ_CODE_INVALID_PHONE = 104400
        internal const val QQ_CODE_ACCOUNT_NOT_BOUND = 20274
        internal const val QQ_CODE_INVALID_SMS_CODE = 20271
        internal const val QQ_CODE_DEVICE_LIMIT = 20279
        internal const val QQ_CODE_TOO_FREQUENT_ALT = 100001
        internal const val QQ_CODE_TOO_FREQUENT = 104604

        private val PHONE_LOGIN_HANDLED_CODES = setOf(
            QQ_CODE_NEED_VERIFY,
            QQ_CODE_INVALID_PHONE,
            QQ_CODE_ACCOUNT_NOT_BOUND,
            QQ_CODE_INVALID_SMS_CODE,
            QQ_CODE_DEVICE_LIMIT,
            QQ_CODE_TOO_FREQUENT_ALT,
            QQ_CODE_TOO_FREQUENT
        )

        internal val QQ_PHONE_REGEX = Regex("^1\\d{10}$")

        private val QQ_STATUS_REGEX = Regex("""ptuiCB\((.*?)\)""")
        private val QQ_ARGS_REGEX = Regex("""'((?:\\.|[^'])*)'""")
        private val QQ_SIGX_REGEX = Regex("""(?:\?|&)ptsigx=(.+?)&s_url""")
        private val QQ_UIN_REGEX = Regex("""(?:\?|&)uin=(.+?)&service""")
        private val OAUTH_CODE_REGEX = Regex("""(?<=code=)(.+?)(?=&)""")
        private val WX_UUID_REGEX = Regex("""uuid=(.+?)"""")
        private val WX_STATUS_REGEX = Regex("""window\.wx_errcode=(\d+);window\.wx_code='([^']*)'""")

        internal fun mapPhoneAuthError(code: Int): Throwable = when (code) {
            QQ_CODE_INVALID_PHONE -> QqPhoneAuthException(QqPhoneAuthFailure.INVALID_PHONE)
            QQ_CODE_ACCOUNT_NOT_BOUND -> QqPhoneAuthException(QqPhoneAuthFailure.ACCOUNT_NOT_BOUND)
            QQ_CODE_INVALID_SMS_CODE -> QqPhoneAuthException(QqPhoneAuthFailure.INVALID_SMS_CODE)
            QQ_CODE_DEVICE_LIMIT -> QqPhoneAuthException(QqPhoneAuthFailure.DEVICE_LIMIT)
            QQ_CODE_TOO_FREQUENT_ALT, QQ_CODE_TOO_FREQUENT -> QqPhoneAuthException(QqPhoneAuthFailure.TOO_FREQUENT)
            QQ_CODE_NEED_VERIFY -> QqPhoneAuthException(QqPhoneAuthFailure.RISK_CONTROL)
            else -> QqCgiClient.mapQqBizError(code, notifyUnauthorized = false)
        }

        internal fun parsePtuiCb(body: String): List<String>? {
            val match = QQ_STATUS_REGEX.find(body) ?: return null
            val args = QQ_ARGS_REGEX.findAll(match.groupValues[1]).map { it.groupValues[1] }.toList()
            return args.takeIf { it.isNotEmpty() }
        }

        internal fun extractQqRedirectParams(redirectUrl: String): Pair<String, String>? {
            val uin = QQ_UIN_REGEX.find(redirectUrl)?.groupValues?.get(1)?.takeIf { it.isNotBlank() } ?: return null
            val ptsigx = QQ_SIGX_REGEX.find(redirectUrl)?.groupValues?.get(1)?.takeIf { it.isNotBlank() } ?: return null
            return uin to ptsigx
        }

        internal fun extractOAuthCode(location: String): String? =
            OAUTH_CODE_REGEX.find(location)?.value?.takeIf { it.isNotBlank() }

        internal fun extractWxUuid(html: String): String? =
            WX_UUID_REGEX.find(html)?.groupValues?.get(1)?.takeIf { it.isNotBlank() }

        internal fun parseWxQrResponse(body: String): Pair<Int, String>? {
            val match = WX_STATUS_REGEX.find(body) ?: return null
            val code = match.groupValues[1].toIntOrNull() ?: return null
            return code to match.groupValues[2]
        }

        internal fun buildRefreshParam(credential: QqCredential): JsonObject = when (credential.loginType) {
            QqConfig.LOGIN_TYPE_WECHAT -> buildJsonObject {
                put("openid", credential.openid)
                put("refresh_token", credential.refreshToken)
                put("str_musicid", credential.effectiveMusicId)
                put("musickey", credential.musickey)
                put("unionid", credential.unionid)
                put("refresh_key", credential.refreshKey)
                put("loginMode", 2)
            }
            QqConfig.LOGIN_TYPE_QQ -> buildJsonObject {
                put("openid", credential.openid)
                put("access_token", credential.accessToken)
                put("refresh_token", credential.refreshToken)
                put("expired_in", credential.expiredAt)
                put("musicid", credential.musicid)
                put("musickey", credential.musickey)
                put("refresh_key", credential.refreshKey)
                put("loginMode", 2)
            }
            else -> buildJsonObject {
                put("openid", credential.openid)
                put("access_token", credential.accessToken)
                put("refresh_token", credential.refreshToken)
                put("expired_in", credential.expiredAt)
                put("str_musicid", credential.effectiveMusicId)
                put("musicid", credential.musicid)
                put("musickey", credential.musickey)
                put("unionid", credential.unionid)
                put("refresh_key", credential.refreshKey)
                put("loginMode", 2)
            }
        }
    }
}
