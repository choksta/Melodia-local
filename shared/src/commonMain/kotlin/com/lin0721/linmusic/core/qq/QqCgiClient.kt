package com.lin0721.linmusic.core.qq

import com.lin0721.linmusic.core.auth.AuthEvents
import com.lin0721.linmusic.core.auth.UserPreferences
import com.lin0721.linmusic.core.kugou.runCatchingCancellable
import com.lin0721.linmusic.core.log.AppLogger
import com.lin0721.linmusic.core.network.AppError
import com.lin0721.linmusic.core.network.platformHttpLoggingInterceptor
import com.lin0721.linmusic.core.source.MusicPlatform
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import okhttp3.Call
import okhttp3.Callback
import okhttp3.FormBody
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import okhttp3.Response
import java.io.IOException
import java.net.Proxy
import java.util.concurrent.TimeUnit
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

// QQ 音乐显式凭证失效业务码
internal val QQ_EXPLICIT_TOKEN_INVALID_CODES = setOf(1000, 104400, 104401)

// 凭据与请求的客户端标识不符，或凭据没有歌单写权限
private const val QQ_PLAYLIST_WRITE_DENIED_CODE = 80105

data class QqCgiResponse(
    val code: Int,
    val data: JsonObject,
    val rawItem: JsonObject
)

data class QqRawHttpResponse(
    val httpCode: Int,
    val bodyBytes: ByteArray,
    val bodyText: String,
    val headers: Map<String, String>,
    val cookies: Map<String, String>
) {
    fun header(name: String): String? =
        headers.entries.firstOrNull { it.key.equals(name, ignoreCase = true) }?.value
}

// 服务端多数接口的布尔参数要求 0/1
private fun JsonElement.boolToInt(): JsonElement = when (this) {
    is JsonObject -> JsonObject(mapValues { it.value.boolToInt() })
    is JsonArray -> JsonArray(map { it.boolToInt() })
    is JsonPrimitive -> if (isString) this else booleanOrNull?.let { JsonPrimitive(if (it) 1 else 0) } ?: this
}

// 判定 QQ 异常是否为服务端明确拒绝凭证
internal fun isExplicitQqTokenInvalid(error: Throwable?): Boolean {
    if (error == null) return false
    if (error is AppError.Unauthorized) return true
    if (error is AppError.NetworkError || error is AppError.RiskControl) return false
    return error is AppError.BizError && error.code in QQ_EXPLICIT_TOKEN_INVALID_CODES
}

// QQ 音乐独立 Web 协议 CGI 与扫码 HTTP 客户端
class QqCgiClient(
    private val config: QqConfig,
    private val userPreferences: UserPreferences,
    okHttpClient: OkHttpClient? = null
) {
    private val json = Json {
        ignoreUnknownKeys = true
        isLenient = true
        coerceInputValues = true
    }

    private val client: OkHttpClient = okHttpClient ?: OkHttpClient.Builder()
        .proxy(Proxy.NO_PROXY)
        .addInterceptor(platformHttpLoggingInterceptor("QqHttp"))
        .connectTimeout(30, TimeUnit.SECONDS)
        .readTimeout(30, TimeUnit.SECONDS)
        .writeTimeout(30, TimeUnit.SECONDS)
        .build()

    // 发送单个 CGI 请求并解包 req_0；signed 走签名网关，歌单增删歌曲不签名会返回 80105
    suspend fun executeCgi(
        module: String,
        method: String,
        param: JsonObject = buildJsonObject {},
        commOverrides: Map<String, JsonElement> = emptyMap(),
        commReplacement: JsonObject? = null,
        userAgentOverride: String? = null,
        includeReferer: Boolean = true,
        credentialOverride: QqCredential? = null,
        skipActiveAccountCookies: Boolean = false,
        allowErrorCodes: Set<Int> = emptySet(),
        notifyUnauthorized: Boolean = true,
        preserveBool: Boolean = false,
        signed: Boolean = false
    ): QqCgiResponse {
        val requests = mapOf(
            "req_0" to buildJsonObject {
                put("module", module)
                put("method", method)
                put("param", if (preserveBool) param else param.boolToInt())
            }
        )
        val payload = sendCgiPayload(
            requests = requests,
            logLabel = "$module.$method",
            commOverrides = commOverrides,
            commReplacement = commReplacement,
            userAgentOverride = userAgentOverride,
            includeReferer = includeReferer,
            credentialOverride = credentialOverride,
            skipActiveAccountCookies = skipActiveAccountCookies,
            notifyUnauthorized = notifyUnauthorized,
            signed = signed
        )
        val req0 = payload["req_0"]?.jsonObject ?: throw AppError.ParseError
        val code = req0["code"]?.jsonPrimitive?.intOrNull ?: 0
        val data = (req0["data"] as? JsonObject) ?: buildJsonObject {}
        if (code != 0 && code !in allowErrorCodes) {
            val msg = data["msg"]?.jsonPrimitive?.contentOrNull
                ?: data["err_msg"]?.jsonPrimitive?.contentOrNull
            AppLogger.w(TAG, "$module.$method 请求失败 code=$code")
            throw mapQqBizError(code, msg, notifyUnauthorized)
        }
        return QqCgiResponse(code = code, data = data, rawItem = req0)
    }

    // 批量发送同一 module/method 的 CGI 请求；单项失败或缺失返回 null，不影响其他项
    suspend fun executeCgiBatch(
        module: String,
        method: String,
        params: List<JsonObject>,
        commOverrides: Map<String, JsonElement> = emptyMap(),
        credentialOverride: QqCredential? = null,
        skipActiveAccountCookies: Boolean = false,
        notifyUnauthorized: Boolean = true,
        preserveBool: Boolean = false
    ): List<QqCgiResponse?> {
        if (params.isEmpty()) return emptyList()
        val requests = LinkedHashMap<String, JsonObject>(params.size)
        params.forEachIndexed { index, param ->
            requests["req_$index"] = buildJsonObject {
                put("module", module)
                put("method", method)
                put("param", if (preserveBool) param else param.boolToInt())
            }
        }
        val payload = sendCgiPayload(
            requests = requests,
            logLabel = "$module.$method[batch=${params.size}]",
            commOverrides = commOverrides,
            commReplacement = null,
            userAgentOverride = null,
            includeReferer = true,
            credentialOverride = credentialOverride,
            skipActiveAccountCookies = skipActiveAccountCookies,
            notifyUnauthorized = notifyUnauthorized,
            signed = false
        )
        return params.indices.map { index ->
            val item = payload["req_$index"]?.jsonObject ?: return@map null
            val code = item["code"]?.jsonPrimitive?.intOrNull ?: return@map null
            if (code != 0) return@map null
            val data = (item["data"] as? JsonObject) ?: buildJsonObject {}
            QqCgiResponse(code = code, data = data, rawItem = item)
        }
    }

    private suspend fun sendCgiPayload(
        requests: Map<String, JsonObject>,
        logLabel: String,
        commOverrides: Map<String, JsonElement>,
        commReplacement: JsonObject?,
        userAgentOverride: String?,
        includeReferer: Boolean,
        credentialOverride: QqCredential?,
        skipActiveAccountCookies: Boolean,
        notifyUnauthorized: Boolean,
        signed: Boolean
    ): JsonObject {
        val credential = credentialOverride ?: if (skipActiveAccountCookies) {
            null
        } else {
            userPreferences.activeAccountOf(MusicPlatform.QQ).first()?.let {
                QqCredential.fromCredentialMap(it.credentials, fallbackUid = it.effectivePlatformUid)
            }
        }
        val musickey = credential?.musickey.orEmpty()
        val gTk = if (musickey.isNotBlank()) {
            QqSigner.hash33(musickey, QqConfig.DEFAULT_G_TK)
        } else {
            QqConfig.DEFAULT_G_TK
        }
        val uin = credential?.musicid ?: 0L
        val comm = commReplacement ?: buildJsonObject {
            put("ct", QqConfig.WEB_CT)
            put("cv", QqConfig.WEB_CV)
            put("platform", QqConfig.WEB_PLATFORM)
            put("chid", QqConfig.WEB_CHID)
            put("uin", uin)
            put("g_tk", gTk)
            put("g_tk_new_20200303", gTk)
            put("format", "json")
            put("inCharset", "utf-8")
            put("outCharset", "utf-8")
            put("notice", 0)
            put("need_new_code", 1)
            commOverrides.forEach { (k, v) -> put(k, v) }
        }
        val body = buildJsonObject {
            put("comm", comm)
            requests.forEach { (k, v) -> put(k, v) }
        }.toString()
        val url = if (signed) {
            config.resolveUrl(config.signedCgiUrl).toHttpUrl().newBuilder()
                .addQueryParameter("sign", QqSigner.zzcSign(body))
                .build()
        } else {
            config.resolveUrl(config.cgiUrl).toHttpUrl()
        }

        val requestBuilder = Request.Builder()
            .url(url)
            .post(body.toRequestBody("application/json; charset=utf-8".toMediaType()))
            .header("User-Agent", userAgentOverride ?: QqConfig.DEFAULT_USER_AGENT)
        if (includeReferer) {
            requestBuilder.header("Referer", QqConfig.DEFAULT_REFERER)
        }

        if (!skipActiveAccountCookies && credential != null && credential.isValid) {
            val uidStr = credential.effectiveMusicId
            val cookieHeader = buildString {
                append("uin=").append(uidStr)
                append("; qqmusic_uin=").append(uidStr)
                append("; qm_keyst=").append(musickey)
                append("; qqmusic_key=").append(musickey)
            }
            requestBuilder.header("Cookie", cookieHeader)
        }

        val raw = executeCall(client, requestBuilder.build(), binaryResponse = false)
        if (raw.httpCode !in 200..299) {
            throw AppError.NetworkError()
        }
        val payload = runCatchingCancellable {
            json.parseToJsonElement(raw.bodyText).jsonObject
        }.getOrElse { throw AppError.ParseError }

        val outerCode = payload["code"]?.jsonPrimitive?.intOrNull ?: 0
        if (outerCode != 0) {
            AppLogger.w(TAG, "$logLabel 请求失败 outerCode=$outerCode")
            throw mapQqBizError(outerCode, null, notifyUnauthorized)
        }
        return payload
    }

    // 扫码流程专用 HTTP 请求，支持关闭重定向、自定义 Cookie 与独立读超时
    suspend fun executeRawHttp(
        method: String,
        url: String,
        params: Map<String, String> = emptyMap(),
        formBody: Map<String, String> = emptyMap(),
        headers: Map<String, String> = emptyMap(),
        cookies: Map<String, String> = emptyMap(),
        followRedirects: Boolean = true,
        readTimeoutMs: Long? = null,
        binaryResponse: Boolean = false
    ): QqRawHttpResponse {
        val urlBuilder = config.resolveUrl(url).toHttpUrl().newBuilder()
        params.forEach { (k, v) -> urlBuilder.addQueryParameter(k, v) }

        val methodUpper = method.uppercase()
        val body = if (methodUpper == "POST") {
            FormBody.Builder().apply {
                formBody.forEach { (k, v) -> add(k, v) }
            }.build()
        } else {
            null
        }

        val requestBuilder = Request.Builder()
            .url(urlBuilder.build())
            .method(methodUpper, body)
            .header("User-Agent", QqConfig.DEFAULT_USER_AGENT)
        headers.forEach { (k, v) -> requestBuilder.header(k, v) }
        if (cookies.isNotEmpty()) {
            requestBuilder.header(
                "Cookie",
                cookies.entries.joinToString("; ") { (k, v) -> "$k=$v" }
            )
        }

        val callClient = if (!followRedirects || readTimeoutMs != null) {
            client.newBuilder().apply {
                if (!followRedirects) {
                    followRedirects(false)
                    followSslRedirects(false)
                }
                if (readTimeoutMs != null) {
                    readTimeout(readTimeoutMs, TimeUnit.MILLISECONDS)
                }
            }.build()
        } else {
            client
        }

        return executeCall(callClient, requestBuilder.build(), binaryResponse = binaryResponse)
    }

    private suspend fun executeCall(
        callClient: OkHttpClient,
        request: Request,
        binaryResponse: Boolean
    ): QqRawHttpResponse = suspendCancellableCoroutine { continuation ->
        val call = callClient.newCall(request)
        continuation.invokeOnCancellation { call.cancel() }
        call.enqueue(object : Callback {
            override fun onFailure(call: Call, e: IOException) {
                if (continuation.isActive) {
                    continuation.resumeWithException(AppError.NetworkError(e))
                }
            }

            override fun onResponse(call: Call, response: Response) {
                response.use { resp ->
                    val bytes = resp.body?.bytes() ?: ByteArray(0)
                    val headersMap = LinkedHashMap<String, String>()
                    for (i in 0 until resp.headers.size) {
                        headersMap[resp.headers.name(i)] = resp.headers.value(i)
                    }
                    val cookiesMap = parseSetCookieHeaders(resp.headers("Set-Cookie"))
                    val bodyText = if (binaryResponse) "" else bytes.toString(Charsets.UTF_8)
                    if (continuation.isActive) {
                        continuation.resume(
                            QqRawHttpResponse(
                                httpCode = resp.code,
                                bodyBytes = bytes,
                                bodyText = bodyText,
                                headers = headersMap,
                                cookies = cookiesMap
                            )
                        )
                    }
                }
            }
        })
    }

    companion object {
        private const val TAG = "QqCgiClient"

        internal fun parseSetCookieHeaders(setCookieHeaders: List<String>): Map<String, String> {
            val result = LinkedHashMap<String, String>()
            for (raw in setCookieHeaders) {
                val firstPart = raw.substringBefore(';').trim()
                val eqIndex = firstPart.indexOf('=')
                if (eqIndex <= 0) continue
                val name = firstPart.substring(0, eqIndex).trim()
                val value = firstPart.substring(eqIndex + 1).trim()
                if (name.isNotEmpty() && value.isNotEmpty()) {
                    result[name] = value
                }
            }
            return result
        }

        internal fun mapQqBizError(
            code: Int,
            rawMessage: String? = null,
            notifyUnauthorized: Boolean = true
        ): AppError {
            if (code in QQ_EXPLICIT_TOKEN_INVALID_CODES) {
                if (notifyUnauthorized) {
                    AuthEvents.notifyPlatformUnauthorized(MusicPlatform.QQ)
                }
                return AppError.Unauthorized
            }
            if (code == QQ_PLAYLIST_WRITE_DENIED_CODE) return AppError.PlaylistWriteDenied
            val message = rawMessage?.takeIf { it.isNotBlank() } ?: when (code) {
                20261 -> "登录参数错误"
                20271 -> "验证码错误"
                20272 -> "账号绑定异常"
                20274 -> "账号绑定缺失"
                20277, 20278 -> "账号状态受限"
                20279 -> "登录设备数已达上限"
                20450 -> "账号已被封禁"
                104604 -> "操作过于频繁，请稍后再试"
                else -> "QQ 音乐请求失败 ($code)"
            }
            return AppError.BizError(code, message)
        }
    }
}
