package com.lin0721.linmusic.core.auth

import com.lin0721.linmusic.core.api.AccountInfoResponse
import com.lin0721.linmusic.core.api.LoginRefreshResponse
import com.lin0721.linmusic.core.api.LogoutApiResponse
import com.lin0721.linmusic.core.api.NeteaseApiService
import com.lin0721.linmusic.core.api.QrCheckRequest
import com.lin0721.linmusic.core.api.QrCheckResponse
import com.lin0721.linmusic.core.api.QrKeyRequest
import com.lin0721.linmusic.core.api.QrKeyResponse
import com.lin0721.linmusic.core.model.EmptyBody
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import retrofit2.Response

class AuthRepositoryImplTest {

    @Test
    fun `校验、续期、注销都使用指定账号的 Cookie`() = runTest {
        val api = RecordingApiService()
        val repository = AuthRepositoryImpl(api)

        assertTrue(repository.getAccountInfo("MUSIC_U=a").first().isSuccess)
        assertTrue(repository.refreshLogin("MUSIC_U=b").first().isSuccess)
        assertTrue(repository.logout("MUSIC_U=c").first().isSuccess)

        assertEquals(listOf("MUSIC_U=a", "MUSIC_U=b", "MUSIC_U=c"), api.cookies)
    }
}

private class RecordingApiService : NeteaseApiService {
    val cookies = mutableListOf<String>()

    override suspend fun getAccountInfo(body: EmptyBody, overrideCookie: String): AccountInfoResponse {
        cookies += overrideCookie
        return AccountInfoResponse(code = 200)
    }

    override suspend fun logoutApi(body: EmptyBody, overrideCookie: String): LogoutApiResponse {
        cookies += overrideCookie
        return LogoutApiResponse(code = 200)
    }

    override suspend fun refreshLogin(body: EmptyBody, overrideCookie: String): Response<LoginRefreshResponse> {
        cookies += overrideCookie
        return Response.success(LoginRefreshResponse(code = 200))
    }

    override suspend fun getQrKey(body: QrKeyRequest): QrKeyResponse = error("不应调用")

    override suspend fun checkQrStatus(body: QrCheckRequest): Response<QrCheckResponse> = error("不应调用")
}
