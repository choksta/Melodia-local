package com.lin0721.linmusic.core.auth

import com.lin0721.linmusic.core.api.AccountInfoResponse
import com.lin0721.linmusic.core.api.QrCheckResponse
import com.lin0721.linmusic.core.api.QrKeyResponse
import kotlinx.coroutines.flow.Flow

// 校验、续期、注销均作用于 cookies 所属账号
interface AuthRepository {

    fun getAccountInfo(cookies: String): Flow<Result<AccountInfoResponse>>

    fun logout(cookies: String): Flow<Result<Unit>>

    // 获取二维码登录 key
    fun getQrKey(): Flow<Result<QrKeyResponse>>

    // 轮询二维码扫码状态，803 成功时 QrCheckResponse.cookies 携带解析好的登录 Cookie
    fun checkQrStatus(key: String): Flow<Result<QrCheckResponse>>

    // 成功时返回响应里的原始 Set-Cookie，由调用方并入已存 Cookie
    fun refreshLogin(cookies: String): Flow<Result<List<String>>>
}
