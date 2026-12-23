package com.lin0721.linmusic.core.network

import com.lin0721.linmusic.core.AppEnvironment
import com.lin0721.linmusic.core.log.AppLogger
import okhttp3.logging.HttpLoggingInterceptor

// 酷狗 token/auth/扫码 key，QQ 扫码票据
private val CREDENTIAL_QUERY_REGEX =
    Regex("""([?&](?:token|auth|qrcode|ptsigx|ptqrtoken)=)[^&\s]+""", RegexOption.IGNORE_CASE)

internal fun redactCredentialQuery(message: String): String =
    message.replace(CREDENTIAL_QUERY_REGEX, "$1██")

// 酷狗与 QQ 的登录凭据会出现在 URL 中，redactHeader 覆盖不到
internal fun platformHttpLoggingInterceptor(
    tag: String,
    log: (String) -> Unit = { AppLogger.d(tag, it) }
): HttpLoggingInterceptor =
    HttpLoggingInterceptor { message -> log(redactCredentialQuery(message)) }.apply {
        level = if (AppEnvironment.isDebug) {
            HttpLoggingInterceptor.Level.BASIC
        } else {
            HttpLoggingInterceptor.Level.NONE
        }
        redactHeader("Cookie")
        redactHeader("Set-Cookie")
    }
