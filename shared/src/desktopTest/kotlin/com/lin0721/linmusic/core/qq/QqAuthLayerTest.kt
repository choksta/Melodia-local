package com.lin0721.linmusic.core.qq

import com.lin0721.linmusic.core.auth.FakeAuthRepository
import com.lin0721.linmusic.core.auth.PlatformAuthProvider
import com.lin0721.linmusic.core.auth.PlatformAuthResult
import com.lin0721.linmusic.core.auth.PlatformExpiredAccountNotice
import com.lin0721.linmusic.core.auth.PlatformQrKey
import com.lin0721.linmusic.core.auth.PlatformQrPollResult
import com.lin0721.linmusic.core.auth.PlatformSessionRegistry
import com.lin0721.linmusic.core.auth.PlatformUserDetail
import com.lin0721.linmusic.core.auth.QrLoginMethod
import com.lin0721.linmusic.core.auth.SessionMonitor
import com.lin0721.linmusic.core.auth.StoredAccount
import com.lin0721.linmusic.core.auth.UserPreferences
import com.lin0721.linmusic.core.kugou.isExplicitKugouTokenInvalid
import com.lin0721.linmusic.core.network.AppError
import com.lin0721.linmusic.core.platform.AccountId
import com.lin0721.linmusic.core.source.MusicPlatform
import com.lin0721.linmusic.feature.podcast.ui.InMemoryPreferencesStore
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import okhttp3.OkHttpClient
import okhttp3.mockwebserver.Dispatcher
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import okhttp3.mockwebserver.RecordedRequest
import okio.Buffer
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.util.Base64
import java.util.concurrent.TimeUnit

@OptIn(ExperimentalCoroutinesApi::class)
class QqAuthLayerTest {

    private lateinit var server: MockWebServer
    private lateinit var store: InMemoryPreferencesStore
    private lateinit var userPreferences: UserPreferences
    private lateinit var config: QqConfig
    private lateinit var cgiClient: QqCgiClient
    private lateinit var authService: QqAuthService
    private lateinit var authProvider: QqAuthProvider
    private var clockMs = 1_700_000_000_123L
    private val json = Json { ignoreUnknownKeys = true }

    @Before
    fun setUp() {
        server = MockWebServer()
        server.start()
        val baseUrl = server.url("/").toString().trimEnd('/')
        config = QqConfig(
            cgiUrl = "$baseUrl/cgi-bin/musicu.fcg",
            urlRewriter = { raw ->
                if (raw.startsWith(baseUrl)) {
                    raw
                } else {
                    val path = raw.substringAfter("://").substringAfter("/", "")
                    "$baseUrl/$path"
                }
            }
        )
        store = InMemoryPreferencesStore()
        userPreferences = UserPreferences(store, nowMs = { clockMs })
        cgiClient = QqCgiClient(
            config = config,
            userPreferences = userPreferences,
            okHttpClient = OkHttpClient.Builder()
                .connectTimeout(5, TimeUnit.SECONDS)
                .readTimeout(5, TimeUnit.SECONDS)
                .build()
        )
        authService = QqAuthService(cgiClient = cgiClient, nowMs = { clockMs })
        authProvider = QqAuthProvider(
            authService = authService,
            nowMs = { clockMs }
        )
    }

    @After
    fun tearDown() {
        server.shutdown()
    }

    @Test
    fun `hash33 与 zzcSign 对照 Python 参考实现固定向量`() {
        assertEquals(108966, QqSigner.hash33("abc"))
        assertEquals(193485963, QqSigner.hash33("abc", 5381))
        assertEquals(0, QqSigner.hash33(""))
        assertEquals(5381, QqSigner.hash33("", 5381))
        assertEquals(1623843515, QqSigner.hash33("qrsig_sample_123456"))
        assertEquals(939504742, QqSigner.hash33("M_K_sample_abcdef123456", 5381))
        assertEquals(687460441, QqSigner.hash33("中文测试", 5381))

        assertEquals(
            "zzcf0e03e5gx4qeiq5cfgdyqwu7sdqfsb5fro3aa45053",
            QqSigner.zzcSign("")
        )
        assertEquals(
            "zzcfa14dde89n1iwax0l5rimr0qwjexceiov4daaee8d6",
            QqSigner.zzcSign("hello")
        )
        assertEquals(
            "zzc5d4ca6c5wmq0e72fycwwke70zijwzsi0ac12cc99",
            QqSigner.zzcSign("""{"comm":{"ct":24,"cv":4747474},"req_0":{"module":"music.login.LoginServer","method":"Login","param":{}}}""")
        )
    }

    @Test
    fun `ptuiCB 与 wx_errcode 响应解析正确`() {
        val qqArgs = QqAuthService.parsePtuiCb("ptuiCB('66','0','','0','二维码未失效。','')")
        assertEquals(listOf("66", "0", "", "0", "二维码未失效。", ""), qqArgs)

        val redirect = "https://ptlogin2.graph.qq.com/check_sig?pttype=1&uin=123456&service=ptqrlogin&ptsigx=SIG_XYZ&s_url=https://graph.qq.com/"
        assertEquals("123456" to "SIG_XYZ", QqAuthService.extractQqRedirectParams(redirect))

        assertEquals("AUTH_CODE_99", QqAuthService.extractOAuthCode("https://y.qq.com/portal/wx_redirect.html?code=AUTH_CODE_99&state=state"))
        assertEquals("WX_UUID_01", QqAuthService.extractWxUuid("""<img src="/connect/qrcode/abc" /> uuid=WX_UUID_01""""))
        assertEquals(405 to "WX_CODE_OK", QqAuthService.parseWxQrResponse("window.wx_errcode=405;window.wx_code='WX_CODE_OK';"))
        assertEquals(408 to "", QqAuthService.parseWxQrResponse("window.wx_errcode=408;window.wx_code='';"))
    }

    @Test
    fun `QQ 扫码完整链路与凭证落盘字段正确`() = runTest {
        val pngBytes = byteArrayOf(0x89.toByte(), 0x50, 0x4E, 0x47)
        val pollResponses = ArrayDeque(
            listOf(
                "ptuiCB('66','0','','0','二维码未失效。','')",
                "ptuiCB('67','0','','0','二维码认证中。','')",
                "ptuiCB('0','0','https://ssl.ptlogin2.graph.qq.com/check_sig?uin=10086&service=ptqrlogin&ptsigx=SIGX_01&s_url=https://graph.qq.com/oauth2.0/login_jump','0','登录成功！','QQ用户')"
            )
        )
        var capturedLoginBody = ""
        var capturedAuthorizeCookie = ""
        var capturedAuthorizeGtk = ""

        server.dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse {
                val path = request.requestUrl!!.encodedPath
                return when (path) {
                    "/ptqrshow" -> MockResponse()
                        .setResponseCode(200)
                        .addHeader("Set-Cookie", "qrsig=QRSIG_TEST; Path=/; HttpOnly")
                        .setBody(Buffer().write(pngBytes))
                    "/ptqrlogin" -> {
                        assertEquals(QqSigner.hash33("QRSIG_TEST").toString(), request.requestUrl!!.queryParameter("ptqrtoken"))
                        assertEquals("qrsig=QRSIG_TEST", request.getHeader("Cookie"))
                        MockResponse().setResponseCode(200).setBody(pollResponses.removeFirst())
                    }
                    "/check_sig" -> {
                        assertEquals("10086", request.requestUrl!!.queryParameter("uin"))
                        assertEquals("SIGX_01", request.requestUrl!!.queryParameter("ptsigx"))
                        MockResponse()
                            .setResponseCode(302)
                            .addHeader("Location", "https://graph.qq.com/oauth2.0/login_jump")
                            .addHeader("Set-Cookie", "p_skey=PSKEY_TEST; Path=/")
                            .addHeader("Set-Cookie", "p_uin=o010086; Path=/")
                    }
                    "/oauth2.0/authorize" -> {
                        capturedAuthorizeCookie = request.getHeader("Cookie").orEmpty()
                        val body = request.body.readUtf8()
                        capturedAuthorizeGtk = body.split("&").first { it.startsWith("g_tk=") }.substringAfter("=")
                        MockResponse()
                            .setResponseCode(302)
                            .addHeader("Location", "https://y.qq.com/portal/wx_redirect.html?code=OAUTH_CODE_123&state=state")
                    }
                    "/cgi-bin/musicu.fcg" -> {
                        capturedLoginBody = request.body.readUtf8()
                        MockResponse().setResponseCode(200).setBody(
                            """
                            {
                              "code": 0,
                              "req_0": {
                                "code": 0,
                                "data": {
                                  "musicid": 987654321,
                                  "str_musicid": "987654321",
                                  "musickey": "Q_H_L_TEST_KEY",
                                  "refresh_key": "REF_KEY_1",
                                  "refresh_token": "REF_TOK_1",
                                  "access_token": "ACC_TOK_1",
                                  "openid": "OPEN_1",
                                  "unionid": "UNION_1",
                                  "expired_at": 1700999999,
                                  "loginType": 2,
                                  "keyExpiresIn": 86400,
                                  "musickeyCreateTime": 1700000000,
                                  "needRefreshKeyIn": 43200,
                                  "encryptUin": "ENC_UIN_1",
                                  "nick": "QQ测试用户",
                                  "logo": "https://y.qq.com/avatar.jpg",
                                  "first_login": 0
                                }
                              }
                            }
                            """.trimIndent()
                        )
                    }
                    else -> MockResponse().setResponseCode(404)
                }
            }
        }

        val qrKey = authProvider.createQrLogin(QrLoginMethod.QQ).getOrThrow()
        assertEquals(MusicPlatform.QQ, qrKey.platform)
        assertEquals(Base64.getEncoder().encodeToString(pngBytes), qrKey.qrImageBase64)

        assertEquals(PlatformQrPollResult.Waiting, authProvider.pollQrLogin(qrKey.key).getOrThrow())
        assertEquals(PlatformQrPollResult.Confirming(), authProvider.pollQrLogin(qrKey.key).getOrThrow())
        val authorized = authProvider.pollQrLogin(qrKey.key).getOrThrow() as PlatformQrPollResult.Authorized
        assertEquals(AccountId.qq("987654321"), authorized.auth.account.accountId)

        assertTrue(capturedAuthorizeCookie.contains("p_skey=PSKEY_TEST"))
        assertTrue(capturedAuthorizeCookie.contains("p_uin=o010086"))
        assertEquals(QqSigner.hash33("PSKEY_TEST", 5381).toString(), capturedAuthorizeGtk)

        val cgiJson = json.parseToJsonElement(capturedLoginBody).jsonObject
        val comm = cgiJson["comm"]!!.jsonObject
        val req0 = cgiJson["req_0"]!!.jsonObject
        assertEquals("2", comm["tmeLoginType"]!!.jsonPrimitive.content)
        assertEquals("QQConnectLogin.LoginServer", req0["module"]!!.jsonPrimitive.content)
        assertEquals("QQLogin", req0["method"]!!.jsonPrimitive.content)
        assertEquals("OAUTH_CODE_123", req0["param"]!!.jsonObject["code"]!!.jsonPrimitive.content)

        val account = authorized.auth.account
        assertEquals(MusicPlatform.QQ, account.platform)
        assertEquals("987654321", account.effectivePlatformUid)
        assertEquals("QQ测试用户", account.nickname)
        assertEquals("https://y.qq.com/avatar.jpg", account.avatarUrl)
        assertEquals("Q_H_L_TEST_KEY", account.credentials["musickey"])
        assertEquals("REF_KEY_1", account.credentials["refresh_key"])
        assertEquals("2", account.credentials["loginType"])
        assertTrue(userPreferences.accountsOf(MusicPlatform.QQ).first().isEmpty())
    }

    @Test
    fun `微信扫码链路支持长轮询超时视为等待并正确交换凭证`() = runTest {
        val jpegBytes = byteArrayOf(0xFF.toByte(), 0xD8.toByte(), 0xFF.toByte())
        var pollStep = 0
        var capturedWxCgi = ""

        server.dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse {
                val path = request.requestUrl!!.encodedPath
                return when (path) {
                    "/connect/qrconnect" -> MockResponse()
                        .setResponseCode(200)
                        .setBody("""<html><script>var u = "https://open.weixin.qq.com?uuid=WX_UUID_777";</script></html>""")
                    "/connect/qrcode/WX_UUID_777" -> MockResponse()
                        .setResponseCode(200)
                        .setBody(Buffer().write(jpegBytes))
                    "/connect/l/qrconnect" -> {
                        pollStep++
                        when (pollStep) {
                            1 -> MockResponse()
                                .setResponseCode(200)
                                .setBody("window.wx_errcode=408;window.wx_code='';")
                            2 -> MockResponse()
                                .setResponseCode(200)
                                .setBody("window.wx_errcode=404;window.wx_code='';")
                            else -> MockResponse()
                                .setResponseCode(200)
                                .setBody("window.wx_errcode=405;window.wx_code='WX_AUTH_CODE_88';")
                        }
                    }
                    "/cgi-bin/musicu.fcg" -> {
                        capturedWxCgi = request.body.readUtf8()
                        MockResponse().setResponseCode(200).setBody(
                            """
                            {
                              "code": 0,
                              "req_0": {
                                "code": 0,
                                "data": {
                                  "musicid": 11223344,
                                  "str_musicid": "11223344",
                                  "musickey": "W_X_TOKEN_VALUE",
                                  "refresh_key": "WX_REF_KEY",
                                  "refresh_token": "WX_REF_TOK",
                                  "openid": "WX_OPEN",
                                  "unionid": "WX_UNION",
                                  "loginType": 1,
                                  "nick": "微信用户"
                                }
                              }
                            }
                            """.trimIndent()
                        )
                    }
                    else -> MockResponse().setResponseCode(404)
                }
            }
        }

        val qrKey = authProvider.createQrLogin(QrLoginMethod.WECHAT).getOrThrow()
        assertEquals(Base64.getEncoder().encodeToString(jpegBytes), qrKey.qrImageBase64)
        assertEquals(PlatformQrPollResult.Waiting, authProvider.pollQrLogin(qrKey.key).getOrThrow())
        assertEquals(PlatformQrPollResult.Confirming(), authProvider.pollQrLogin(qrKey.key).getOrThrow())
        val authorized = authProvider.pollQrLogin(qrKey.key).getOrThrow() as PlatformQrPollResult.Authorized
        assertEquals(AccountId.qq("11223344"), authorized.auth.account.accountId)

        val cgiJson = json.parseToJsonElement(capturedWxCgi).jsonObject
        assertEquals("1", cgiJson["comm"]!!.jsonObject["tmeLoginType"]!!.jsonPrimitive.content)
        assertEquals("music.login.LoginServer", cgiJson["req_0"]!!.jsonObject["module"]!!.jsonPrimitive.content)
        assertEquals("Login", cgiJson["req_0"]!!.jsonObject["method"]!!.jsonPrimitive.content)
        val param = cgiJson["req_0"]!!.jsonObject["param"]!!.jsonObject
        assertEquals("WX_AUTH_CODE_88", param["code"]!!.jsonPrimitive.content)
        assertEquals(QqConfig.WX_APP_ID, param["strAppid"]!!.jsonPrimitive.content)
    }

    @Test
    fun `扫码成功但缺少用户 ID 时按登录失败处理`() = runTest {
        server.enqueue(MockResponse().setBody("window.wx_errcode=405;window.wx_code='CODE';"))
        server.enqueue(MockResponse().setBody("""{"code":0,"req_0":{"code":0,"data":{"musickey":"W_X_KEY"}}}"""))
        assertEquals(AppError.ParseError, authProvider.pollQrLogin("wx:UUID").exceptionOrNull())
    }

    @Test
    fun `微信长轮询 SocketTimeoutException 视为 Waiting`() = runTest {
        val timeoutClient = QqCgiClient(
            config = config,
            userPreferences = userPreferences,
            okHttpClient = OkHttpClient.Builder()
                .connectTimeout(2, TimeUnit.SECONDS)
                .readTimeout(200, TimeUnit.MILLISECONDS)
                .build()
        )
        val timeoutService = QqAuthService(cgiClient = timeoutClient, nowMs = { clockMs })
        server.enqueue(
            MockResponse()
                .setBodyDelay(1500, TimeUnit.MILLISECONDS)
                .setBody("window.wx_errcode=408;window.wx_code='';")
        )
        val result = timeoutService.pollQrLogin("wx:UUID_TIMEOUT").getOrThrow()
        assertEquals(QqQrPollResult.State.WAITING, result.state)
        assertEquals(408, result.rawCode)
    }

    @Test
    fun `QQ 登录以安卓标识续期，微信登录仍用网页标识`() = runTest {
        val body = """{"code":0,"req_0":{"code":0,"data":{"musicid":123,"musickey":"NEW"}}}"""
        repeat(2) { server.enqueue(MockResponse().setBody(body)) }
        val credential = QqCredential(musicid = 123L, strMusicid = "123", musickey = "MK", refreshKey = "RK")

        authService.refreshToken(credential.copy(loginType = QqConfig.LOGIN_TYPE_QQ)).getOrThrow()
        authService.refreshToken(credential.copy(loginType = QqConfig.LOGIN_TYPE_WECHAT)).getOrThrow()

        val qqRequest = server.takeRequest()
        val qqComm = Json.parseToJsonElement(qqRequest.body.readUtf8()).jsonObject["comm"]!!.jsonObject
        assertEquals(QqConfig.ANDROID_USER_AGENT, qqRequest.getHeader("User-Agent"))
        assertEquals("11", qqComm["ct"]!!.jsonPrimitive.content)
        assertEquals("2", qqComm["tmeLoginType"]!!.jsonPrimitive.content)

        val wxComm = Json.parseToJsonElement(server.takeRequest().body.readUtf8()).jsonObject["comm"]!!.jsonObject
        assertEquals("24", wxComm["ct"]!!.jsonPrimitive.content)
        assertEquals("1", wxComm["tmeLoginType"]!!.jsonPrimitive.content)
    }

    @Test
    fun `续期三种 loginType 的 param 字段精确匹配`() {
        val base = QqCredential(
            musicid = 123L,
            strMusicid = "123",
            musickey = "MK",
            refreshKey = "RK",
            refreshToken = "RT",
            accessToken = "AT",
            openid = "OID",
            unionid = "UID",
            expiredAt = 99999L
        )

        val wxParam = QqAuthService.buildRefreshParam(base.copy(loginType = 1))
        assertEquals(setOf("openid", "refresh_token", "str_musicid", "musickey", "unionid", "refresh_key", "loginMode"), wxParam.keys)
        assertEquals("2", wxParam["loginMode"]!!.jsonPrimitive.content)

        val qqParam = QqAuthService.buildRefreshParam(base.copy(loginType = 2))
        assertEquals(setOf("openid", "access_token", "refresh_token", "expired_in", "musicid", "musickey", "refresh_key", "loginMode"), qqParam.keys)
        assertEquals("99999", qqParam["expired_in"]!!.jsonPrimitive.content)

        val otherParam = QqAuthService.buildRefreshParam(base.copy(loginType = 6))
        assertEquals(
            setOf("openid", "access_token", "refresh_token", "expired_in", "str_musicid", "musicid", "musickey", "unionid", "refresh_key", "loginMode"),
            otherParam.keys
        )
    }

    @Test
    fun `业务码映射正确且区分凭证失效与普通业务错误`() {
        assertEquals(AppError.Unauthorized, QqCgiClient.mapQqBizError(1000, notifyUnauthorized = false))
        assertEquals(AppError.Unauthorized, QqCgiClient.mapQqBizError(104400, notifyUnauthorized = false))
        assertEquals(AppError.Unauthorized, QqCgiClient.mapQqBizError(104401, notifyUnauthorized = false))
        assertEquals(AppError.PlaylistWriteDenied, QqCgiClient.mapQqBizError(80105, notifyUnauthorized = false))
        assertFalse(isExplicitQqTokenInvalid(AppError.PlaylistWriteDenied))
        assertTrue(isExplicitQqTokenInvalid(AppError.BizError(1000, "expired")))
        assertTrue(isExplicitQqTokenInvalid(AppError.Unauthorized))
        assertFalse(isExplicitQqTokenInvalid(AppError.NetworkError()))

        assertEquals("验证码错误", (QqCgiClient.mapQqBizError(20271, notifyUnauthorized = false) as AppError.BizError).rawMsg)
        assertEquals("账号状态受限", (QqCgiClient.mapQqBizError(20277, notifyUnauthorized = false) as AppError.BizError).rawMsg)
        assertEquals("账号状态受限", (QqCgiClient.mapQqBizError(20278, notifyUnauthorized = false) as AppError.BizError).rawMsg)
        assertEquals("账号已被封禁", (QqCgiClient.mapQqBizError(20450, notifyUnauthorized = false) as AppError.BizError).rawMsg)
        assertEquals("登录设备数已达上限", (QqCgiClient.mapQqBizError(20279, notifyUnauthorized = false) as AppError.BizError).rawMsg)
        assertEquals("操作过于频繁，请稍后再试", (QqCgiClient.mapQqBizError(104604, notifyUnauthorized = false) as AppError.BizError).rawMsg)
    }

    @Test
    fun `fetchUserDetail 正确识别会员标识并映射为 QQ音乐会员`() = runTest {
        val account = StoredAccount(
            uid = 10001L,
            platform = MusicPlatform.QQ,
            platformUid = "10001",
            nickname = "旧昵称",
            cookies = "",
            credentials = mapOf("musicid" to "10001", "str_musicid" to "10001", "musickey" to "MK")
        )
        server.enqueue(
            MockResponse().setBody(
                """{"code":0,"req_0":{"code":0,"data":{"info":{"nick":"VIP用户","logo":"https://img/u.jpg"}}}}"""
            )
        )
        server.enqueue(
            MockResponse().setBody(
                """{"code":0,"req_0":{"code":0,"data":{"identity":{"vip":1}}}}"""
            )
        )

        val detail = authProvider.fetchUserDetail(account).getOrThrow()
        assertTrue(detail.isVip)
        assertEquals("QQ音乐会员", detail.vipLabel)
        assertEquals("VIP用户", detail.nickname)
        assertEquals("https://img/u.jpg", detail.avatarUrl)
    }

    @Test
    fun `SessionMonitor 泛化后可分别处理酷狗与 QQ 的失效事件`() = runTest {
        val kugouAccount = StoredAccount(
            platform = MusicPlatform.KUGOU,
            uid = 2001L,
            platformUid = "2001",
            nickname = "酷狗号",
            cookies = "",
            credentials = mapOf("userid" to "2001", "token" to "expired")
        )
        val qqAccount = StoredAccount(
            platform = MusicPlatform.QQ,
            uid = 3001L,
            platformUid = "3001",
            nickname = "QQ号",
            cookies = "",
            credentials = mapOf("musicid" to "3001", "str_musicid" to "3001", "musickey" to "expired")
        )
        userPreferences.upsertPlatformAccount(kugouAccount, activate = true)
        userPreferences.upsertPlatformAccount(qqAccount, activate = true)

        val kugouProvider = StubPlatformAuthProvider(
            platform = MusicPlatform.KUGOU,
            refreshResult = Result.failure(AppError.BizError(20018, "token invalid")),
            invalidChecker = ::isExplicitKugouTokenInvalid
        )
        val qqProvider = StubPlatformAuthProvider(
            platform = MusicPlatform.QQ,
            refreshResult = Result.failure(AppError.Unauthorized),
            invalidChecker = ::isExplicitQqTokenInvalid
        )

        val monitor = SessionMonitor(
            userPreferences = userPreferences,
            authRepository = FakeAuthRepository(userPreferences),
            nowMs = { clockMs },
            platformSessionRegistry = PlatformSessionRegistry(listOf(kugouProvider, qqProvider))
        )

        val notices = mutableListOf<PlatformExpiredAccountNotice>()
        val job = launch(UnconfinedTestDispatcher(testScheduler)) {
            monitor.platformExpiredNotices.collect { notices.add(it) }
        }

        monitor.handlePlatformUnauthorized(MusicPlatform.KUGOU)
        monitor.handlePlatformUnauthorized(MusicPlatform.QQ)
        job.cancel()

        assertNull(userPreferences.activeAccountOf(MusicPlatform.KUGOU).first())
        assertNull(userPreferences.activeAccountOf(MusicPlatform.QQ).first())
        assertEquals(listOf(MusicPlatform.KUGOU, MusicPlatform.QQ), notices.map { it.platform })
    }

    private class StubPlatformAuthProvider(
        override val platform: MusicPlatform,
        private val refreshResult: Result<PlatformAuthResult>,
        private val invalidChecker: (Throwable) -> Boolean
    ) : PlatformAuthProvider {
        override suspend fun createQrLogin(method: QrLoginMethod): Result<PlatformQrKey> =
            Result.failure(UnsupportedOperationException())

        override suspend fun pollQrLogin(key: String): Result<PlatformQrPollResult> =
            Result.failure(UnsupportedOperationException())

        override suspend fun refreshSession(account: StoredAccount): Result<PlatformAuthResult> = refreshResult

        override suspend fun fetchUserDetail(account: StoredAccount): Result<PlatformUserDetail> =
            Result.failure(UnsupportedOperationException())

        override fun isSessionInvalid(error: Throwable): Boolean = invalidChecker(error)
    }
}
