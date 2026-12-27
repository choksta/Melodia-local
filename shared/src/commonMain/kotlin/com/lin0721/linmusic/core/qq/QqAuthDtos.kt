package com.lin0721.linmusic.core.qq

import com.lin0721.linmusic.core.auth.QrLoginMethod
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.longOrNull

// QQ 音乐二维码创建结果
data class QqQrCreateResult(
    val method: QrLoginMethod,
    val key: String,
    val qrImageBase64: String,
    val qrUrl: String = ""
)

// QQ 音乐二维码轮询结果
data class QqQrPollResult(
    val state: State,
    val credential: QqCredential? = null,
    val rawCode: Int = 0,
    val message: String = ""
) {
    enum class State {
        WAITING,
        CONFIRMING,
        EXPIRED,
        REJECTED,
        AUTHORIZED,
        FAILED
    }
}

// QQ 音乐登录凭证（对应 StoredAccount.credentials）
data class QqCredential(
    val musicid: Long = 0L,
    val strMusicid: String = "",
    val musickey: String = "",
    val refreshKey: String = "",
    val refreshToken: String = "",
    val accessToken: String = "",
    val openid: String = "",
    val unionid: String = "",
    val expiredAt: Long = 0L,
    val loginType: Int = 0,
    val keyExpiresIn: Long = 0L,
    val musickeyCreateTime: Long = 0L,
    val needRefreshKeyIn: Long = 0L,
    val encryptUin: String = "",
    val nick: String = "",
    val logo: String = "",
    val firstLogin: Int = 0
) {
    val effectiveMusicId: String
        get() = strMusicid.ifBlank { if (musicid > 0L) musicid.toString() else "" }

    val isValid: Boolean
        get() = (musicid > 0L || strMusicid.isNotBlank()) && musickey.isNotBlank()

    // 微信登录凭据未验证安卓标识，仍用网页标识
    val usesAndroidClient: Boolean
        get() = loginType != QqConfig.LOGIN_TYPE_WECHAT

    fun toCredentialMap(): Map<String, String> = linkedMapOf(
        "musicid" to musicid.toString(),
        "str_musicid" to effectiveMusicId,
        "musickey" to musickey,
        "refresh_key" to refreshKey,
        "refresh_token" to refreshToken,
        "access_token" to accessToken,
        "openid" to openid,
        "unionid" to unionid,
        "expired_at" to expiredAt.toString(),
        "loginType" to loginType.toString(),
        "keyExpiresIn" to keyExpiresIn.toString(),
        "musickeyCreateTime" to musickeyCreateTime.toString(),
        "needRefreshKeyIn" to needRefreshKeyIn.toString(),
        "encryptUin" to encryptUin,
        "nick" to nick,
        "logo" to logo,
        "first_login" to firstLogin.toString()
    )

    companion object {
        fun fromJson(obj: JsonObject): QqCredential {
            val musicid = obj.qqLong("musicid")
            val strMusicid = obj.qqString("str_musicid").ifBlank { if (musicid > 0L) musicid.toString() else "" }
            val musickey = obj.qqString("musickey")
            val rawLoginType = obj.qqInt("loginType").takeIf { it != 0 } ?: obj.qqInt("login_type")
            val inferredLoginType = when {
                rawLoginType != 0 -> rawLoginType
                musickey.startsWith("W_X") -> QqConfig.LOGIN_TYPE_WECHAT
                musickey.isNotBlank() -> QqConfig.LOGIN_TYPE_QQ
                else -> 0
            }
            return QqCredential(
                musicid = musicid.takeIf { it > 0L } ?: strMusicid.toLongOrNull() ?: 0L,
                strMusicid = strMusicid,
                musickey = musickey,
                refreshKey = obj.qqString("refresh_key"),
                refreshToken = obj.qqString("refresh_token"),
                accessToken = obj.qqString("access_token"),
                openid = obj.qqString("openid"),
                unionid = obj.qqString("unionid"),
                expiredAt = obj.qqLong("expired_at"),
                loginType = inferredLoginType,
                keyExpiresIn = obj.qqLong("keyExpiresIn"),
                musickeyCreateTime = obj.qqLong("musickeyCreateTime"),
                needRefreshKeyIn = obj.qqLong("needRefreshKeyIn"),
                encryptUin = obj.qqString("encryptUin"),
                nick = obj.qqString("nick"),
                logo = obj.qqString("logo"),
                firstLogin = obj.qqInt("first_login")
            )
        }

        fun fromCredentialMap(map: Map<String, String>, fallbackUid: String = ""): QqCredential {
            val musicid = map["musicid"]?.toLongOrNull() ?: fallbackUid.toLongOrNull() ?: 0L
            val strMusicid = map["str_musicid"].orEmpty()
                .ifBlank { fallbackUid }
                .ifBlank { if (musicid > 0L) musicid.toString() else "" }
            val musickey = map["musickey"].orEmpty()
            val rawLoginType = map["loginType"]?.toIntOrNull()
                ?: map["login_type"]?.toIntOrNull()
                ?: 0
            val loginType = when {
                rawLoginType != 0 -> rawLoginType
                musickey.startsWith("W_X") -> QqConfig.LOGIN_TYPE_WECHAT
                musickey.isNotBlank() -> QqConfig.LOGIN_TYPE_QQ
                else -> 0
            }
            return QqCredential(
                musicid = musicid,
                strMusicid = strMusicid,
                musickey = musickey,
                refreshKey = map["refresh_key"].orEmpty(),
                refreshToken = map["refresh_token"].orEmpty(),
                accessToken = map["access_token"].orEmpty(),
                openid = map["openid"].orEmpty(),
                unionid = map["unionid"].orEmpty(),
                expiredAt = map["expired_at"]?.toLongOrNull() ?: 0L,
                loginType = loginType,
                keyExpiresIn = map["keyExpiresIn"]?.toLongOrNull() ?: 0L,
                musickeyCreateTime = map["musickeyCreateTime"]?.toLongOrNull() ?: 0L,
                needRefreshKeyIn = map["needRefreshKeyIn"]?.toLongOrNull() ?: 0L,
                encryptUin = map["encryptUin"].orEmpty(),
                nick = map["nick"].orEmpty(),
                logo = map["logo"].orEmpty(),
                firstLogin = map["first_login"]?.toIntOrNull() ?: 0
            )
        }
    }
}

// QQ 音乐用户资料与会员状态
data class QqUserDetailDto(
    val uid: String,
    val nickname: String,
    val avatarUrl: String,
    val vipLevel: Int,
    val isVip: Boolean
)

internal fun JsonObject.qqString(key: String): String =
    (this[key] as? JsonPrimitive)?.contentOrNull.orEmpty()

internal fun JsonObject.qqInt(key: String, defaultValue: Int = 0): Int =
    (this[key] as? JsonPrimitive)?.intOrNull ?: defaultValue

internal fun JsonObject.qqLong(key: String, defaultValue: Long = 0L): Long =
    (this[key] as? JsonPrimitive)?.longOrNull ?: defaultValue
