package com.lin0721.linmusic.core.qq

import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonPrimitive

// QQ 音乐 Web 协议配置与常量（参数对照 L-1124/QQMusicApi）
class QqConfig(
    val cgiUrl: String = DEFAULT_CGI_URL,
    val signedCgiUrl: String = DEFAULT_SIGNED_CGI_URL,
    // 仅供测试将多域名请求重定向到 MockWebServer，默认原样返回
    internal val urlRewriter: (String) -> String = { it }
) {
    fun resolveUrl(rawUrl: String): String = urlRewriter(rawUrl)

    companion object {
        const val DEFAULT_CGI_URL = "https://u.y.qq.com/cgi-bin/musicu.fcg"
        const val DEFAULT_SIGNED_CGI_URL = "https://u.y.qq.com/cgi-bin/musics.fcg"
        const val DEFAULT_REFERER = "https://y.qq.com/"
        const val DEFAULT_USER_AGENT =
            "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 " +
                "(KHTML, like Gecko) Chrome/120.0.0.0 Safari/537.36"

        // 加密流 CDN 请求头，调用方已带同名头时保留原值
        fun encryptedStreamHeaders(base: Map<String, String> = emptyMap()): Map<String, String> = buildMap {
            putAll(base)
            if (keys.none { it.equals("Referer", ignoreCase = true) }) put("Referer", DEFAULT_REFERER)
            if (keys.none { it.equals("User-Agent", ignoreCase = true) }) put("User-Agent", DEFAULT_USER_AGENT)
        }

        // Web 端 comm 版本参数
        const val WEB_CT = 24
        const val WEB_CV = 4747474
        const val WEB_PLATFORM = "yqq.json"
        const val WEB_CHID = "0"
        const val DEFAULT_G_TK = 5381

        // 桌面端 comm 参数（vkey 接口专用，ct=19 可返回 320/OGG）
        const val DESKTOP_CT = 19
        const val DESKTOP_CV = 2201

        // vkey 响应 sip 为空时的缺省 CDN 域名
        const val DEFAULT_STREAM_DOMAIN = "https://isure.stream.qqmusic.qq.com/"

        // QQ 互联扫码常量
        const val QQ_PTQR_SHOW_URL = "https://ssl.ptlogin2.qq.com/ptqrshow"
        const val QQ_PTQR_LOGIN_URL = "https://ssl.ptlogin2.qq.com/ptqrlogin"
        const val QQ_CHECK_SIG_URL = "https://ssl.ptlogin2.graph.qq.com/check_sig"
        const val QQ_OAUTH_AUTHORIZE_URL = "https://graph.qq.com/oauth2.0/authorize"
        const val QQ_PTLOGIN_REFERER = "https://xui.ptlogin2.qq.com/"
        const val QQ_LOGIN_JUMP_URL = "https://graph.qq.com/oauth2.0/login_jump"
        const val QQ_REDIRECT_URI = "https://y.qq.com/portal/wx_redirect.html?login_type=1&surl=https://y.qq.com/"
        const val QQ_PT_APP_ID = "716027609"
        const val QQ_DAID = "383"
        const val QQ_PT_3RD_AID = "100497308"
        const val QQ_JS_VER = "20102616"

        // 微信扫码常量
        const val WX_QR_CONNECT_URL = "https://open.weixin.qq.com/connect/qrconnect"
        const val WX_QR_IMAGE_BASE_URL = "https://open.weixin.qq.com/connect/qrcode"
        const val WX_QR_POLL_URL = "https://lp.open.weixin.qq.com/connect/l/qrconnect"
        const val WX_QR_REFERER = "https://open.weixin.qq.com/"
        const val WX_QR_CONNECT_REFERER = "https://open.weixin.qq.com/connect/qrconnect"
        const val WX_REDIRECT_URI = "https://y.qq.com/portal/wx_redirect.html?login_type=2&surl=https://y.qq.com/"
        const val WX_APP_ID = "wx48db31d50e334801"
        const val WX_POPUP_CSS = "https://y.qq.com/mediastyle/music_v17/src/css/popup_wechat.css#wechat_redirect"
        const val WX_POLL_READ_TIMEOUT_MS = 35_000L

        const val LOGIN_TYPE_WECHAT = 1
        const val LOGIN_TYPE_QQ = 2

        // 安卓端手机验证码登录常量
        const val ANDROID_CT = 11
        const val ANDROID_CV = 20090008
        const val ANDROID_CHID = "10003505"
        const val ANDROID_TME_APP_ID = "qqmusic"
        const val ANDROID_OS_VER = "14"
        const val ANDROID_PHONE_TYPE = "Android"
        const val ANDROID_USER_AGENT = "QQMusic 20090008(android 14)"
        const val ANDROID_LOGIN_METHOD_PHONE = 3
        const val ANDROID_LOGIN_TYPE_PHONE = 0
        const val DEFAULT_PHONE_AREA_CODE = "86"

        // 安卓端 comm 公共字段
        fun androidComm(): Map<String, JsonElement> = mapOf(
            "ct" to JsonPrimitive(ANDROID_CT),
            "cv" to JsonPrimitive(ANDROID_CV),
            "v" to JsonPrimitive(ANDROID_CV),
            "chid" to JsonPrimitive(ANDROID_CHID),
            "tmeAppID" to JsonPrimitive(ANDROID_TME_APP_ID),
            "os_ver" to JsonPrimitive(ANDROID_OS_VER),
            "phonetype" to JsonPrimitive(ANDROID_PHONE_TYPE)
        )
    }
}
