package com.lin0721.linmusic.core.qq

import com.lin0721.linmusic.core.auth.AuthEvents
import com.lin0721.linmusic.core.auth.UserPreferences
import com.lin0721.linmusic.core.captcha.CAPTCHA_ERROR_NO_BROWSER
import com.lin0721.linmusic.core.captcha.PlatformCaptchaBroker
import com.lin0721.linmusic.core.captcha.PlatformCaptchaOutcome
import com.lin0721.linmusic.core.captcha.PlatformCaptchaRequest
import com.lin0721.linmusic.core.source.MusicPlatform
import com.lin0721.linmusic.feature.podcast.ui.InMemoryPreferencesStore
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.async
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.int
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import okhttp3.OkHttpClient
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger

@OptIn(ExperimentalCoroutinesApi::class)
class QqPhoneAuthTest {

    private lateinit var server: MockWebServer
    private lateinit var userPreferences: UserPreferences
    private lateinit var cgiClient: QqCgiClient
    private val json = Json { ignoreUnknownKeys = true }
    private var clockMs = 1_700_000_000_000L

    @Before
    fun setUp() {
        server = MockWebServer()
        server.start()
        val baseUrl = server.url("/").toString().trimEnd('/')
        val config = QqConfig(cgiUrl = "$baseUrl/cgi-bin/musicu.fcg")
        userPreferences = UserPreferences(InMemoryPreferencesStore(), nowMs = { clockMs })
        cgiClient = QqCgiClient(
            config = config,
            userPreferences = userPreferences,
            okHttpClient = OkHttpClient.Builder()
                .connectTimeout(5, TimeUnit.SECONDS)
                .readTimeout(5, TimeUnit.SECONDS)
                .build()
        )
    }

    @After
    fun tearDown() {
        server.shutdown()
    }

    @Test
    fun `isAllowedQqVerificationUrl 严格限制 https 与 qq 域名且拒绝 userinfo`() {
        assertTrue(isAllowedQqVerificationUrl("https://qq.com/verify"))
        assertTrue(isAllowedQqVerificationUrl("https://y.qq.com/portal/verify.html?phone=13800138000"))
        assertTrue(isAllowedQqVerificationUrl("https://ssl.ptlogin2.qq.com/check"))

        assertFalse(isAllowedQqVerificationUrl(""))
        assertFalse(isAllowedQqVerificationUrl("http://y.qq.com/verify"))
        assertFalse(isAllowedQqVerificationUrl("https://evilqq.com/verify"))
        assertFalse(isAllowedQqVerificationUrl("https://qq.com.evil.com/verify"))
        assertFalse(isAllowedQqVerificationUrl("https://user@y.qq.com/verify"))
        assertFalse(isAllowedQqVerificationUrl("https://user:pass@y.qq.com/verify"))
        assertFalse(isAllowedQqVerificationUrl("javascript:alert(1)"))
        assertFalse(isAllowedQqVerificationUrl("file:///etc/passwd"))
        assertFalse(isAllowedQqVerificationUrl("not-a-url"))
    }

    @Test
    fun `WebVerification toString 不泄漏 url`() {
        val secretUrl = "https://y.qq.com/verify?phone=13800138000"
        val req = PlatformCaptchaRequest.WebVerification(id = 42L, url = secretUrl)
        assertFalse(req.toString().contains(secretUrl))
        assertFalse(req.toString().contains("13800138000"))
    }

    @Test
    fun `buildQqWebVerificationScript 包含幂等保护与目标方法拦截`() {
        val script = buildQqWebVerificationScript("MelodiaCaptcha")
        assertTrue(script.contains("window.MelodiaCaptcha"))
        assertTrue(script.contains("setSecureVerificationStatus"))
        assertTrue(script.contains("origOpen.apply(this, arguments)"))
        assertTrue(script.contains("__melodiaVerifyWrapped"))
        assertTrue(script.contains("__melodiaVerifyPollTimer"))
        assertTrue(script.contains("onPassed"))
        assertTrue(script.contains("onCancel"))
        assertTrue(script.contains("onError"))
    }

    @Test
    fun `发送与登录使用安卓端精确 comm 和 UA 且复用同一随机设备 ID`() = runTest {
        val authService = QqAuthService(cgiClient = cgiClient, nowMs = { clockMs })
        val authProvider = QqAuthProvider(authService = authService, userPreferences = userPreferences, nowMs = { clockMs })

        server.enqueue(MockResponse().setBody("""{"code":0,"req_0":{"code":0,"data":{}}}"""))
        assertTrue(authProvider.sendPhoneCaptcha("13800138000").isSuccess)

        server.enqueue(
            MockResponse().setBody(
                """
                {
                  "code": 0,
                  "req_0": {
                    "code": 0,
                    "data": {
                      "musicid": 55667788,
                      "str_musicid": "55667788",
                      "musickey": "Q_H_L_PHONE_KEY",
                      "refresh_key": "RK_PHONE",
                      "loginType": 2,
                      "nick": "手机用户",
                      "logo": "https://y.qq.com/phone.jpg"
                    }
                  }
                }
                """.trimIndent()
            )
        )
        val loginRes = authProvider.loginByPhone("13800138000", "123456").getOrThrow()
        assertEquals("55667788", loginRes.accountId.rawId)

        val stored = userPreferences.activeAccountOf(MusicPlatform.QQ).first()
        assertNotNull(stored)
        assertEquals("55667788", stored?.effectivePlatformUid)
        assertEquals("Q_H_L_PHONE_KEY", stored?.credentials?.get("musickey"))

        val sendReq = server.takeRequest()
        assertEquals(QqConfig.ANDROID_USER_AGENT, sendReq.getHeader("User-Agent"))
        assertNull(sendReq.getHeader("Cookie"))
        assertNull(sendReq.getHeader("Referer"))
        val sendJson = json.parseToJsonElement(sendReq.body.readUtf8()).jsonObject
        val sendComm = sendJson["comm"]!!.jsonObject
        assertEquals(
            setOf("ct", "cv", "v", "chid", "tmeAppID", "OpenUDID", "udid", "os_ver", "phonetype", "tmeLoginMethod"),
            sendComm.keys
        )
        assertEquals(11, sendComm["ct"]!!.jsonPrimitive.int)
        assertEquals(20090008, sendComm["cv"]!!.jsonPrimitive.int)
        assertEquals(20090008, sendComm["v"]!!.jsonPrimitive.int)
        assertEquals("10003505", sendComm["chid"]!!.jsonPrimitive.content)
        assertEquals("qqmusic", sendComm["tmeAppID"]!!.jsonPrimitive.content)
        assertEquals("14", sendComm["os_ver"]!!.jsonPrimitive.content)
        assertEquals("Android", sendComm["phonetype"]!!.jsonPrimitive.content)
        assertEquals(3, sendComm["tmeLoginMethod"]!!.jsonPrimitive.int)
        val sendUdid = sendComm["udid"]!!.jsonPrimitive.content
        assertEquals(sendUdid, sendComm["OpenUDID"]!!.jsonPrimitive.content)
        assertTrue(sendUdid.isNotBlank())
        val sendParam = sendJson["req_0"]!!.jsonObject["param"]!!.jsonObject
        assertEquals("qqmusic", sendParam["tmeAppid"]!!.jsonPrimitive.content)
        assertEquals("86", sendParam["areaCode"]!!.jsonPrimitive.content)
        assertEquals("13800138000", sendParam["phoneNo"]!!.jsonPrimitive.content)

        val loginReq = server.takeRequest()
        assertEquals(QqConfig.ANDROID_USER_AGENT, loginReq.getHeader("User-Agent"))
        assertNull(loginReq.getHeader("Cookie"))
        val loginJson = json.parseToJsonElement(loginReq.body.readUtf8()).jsonObject
        val loginComm = loginJson["comm"]!!.jsonObject
        assertEquals(
            setOf("ct", "cv", "v", "chid", "tmeAppID", "OpenUDID", "udid", "os_ver", "phonetype", "tmeLoginMethod", "tmeLoginType"),
            loginComm.keys
        )
        assertEquals(0, loginComm["tmeLoginType"]!!.jsonPrimitive.int)
        assertEquals(sendUdid, loginComm["udid"]!!.jsonPrimitive.content)
        assertEquals(sendUdid, loginComm["OpenUDID"]!!.jsonPrimitive.content)
        val loginParam = loginJson["req_0"]!!.jsonObject["param"]!!.jsonObject
        assertEquals("123456", loginParam["code"]!!.jsonPrimitive.content)
        assertEquals(1, loginParam["loginMode"]!!.jsonPrimitive.int)
        assertEquals("13800138000", loginParam["phoneNo"]!!.jsonPrimitive.content)
    }

    @Test
    fun `20276 网页验证通过后重发一次成功，仍返回 20276 则报风控`() = runTest {
        val broker = PlatformCaptchaBroker(timeoutMs = 5_000L)
        val authService = QqAuthService(cgiClient = cgiClient, nowMs = { clockMs }, captchaBroker = broker)
        val popupCount = AtomicInteger(0)

        val subscriber = launch {
            broker.requests.collect { req ->
                popupCount.incrementAndGet()
                assertTrue(req is PlatformCaptchaRequest.WebVerification)
                broker.submitWebPassed(req.id)
            }
        }
        runCurrent()

        server.enqueue(
            MockResponse().setBody("""{"code":0,"req_0":{"code":20276,"data":{"securityURL":"https://y.qq.com/verify?t=1"}}}""")
        )
        server.enqueue(MockResponse().setBody("""{"code":0,"req_0":{"code":0,"data":{}}}"""))
        assertTrue(authService.sendPhoneCaptcha("13800138000").isSuccess)
        assertEquals(1, popupCount.get())

        server.enqueue(
            MockResponse().setBody("""{"code":0,"req_0":{"code":20276,"data":{"securityURL":"https://y.qq.com/verify?t=2"}}}""")
        )
        server.enqueue(
            MockResponse().setBody("""{"code":0,"req_0":{"code":20276,"data":{"securityURL":"https://y.qq.com/verify?t=3"}}}""")
        )
        val err = authService.sendPhoneCaptcha("13800138000").exceptionOrNull() as? QqPhoneAuthException
        assertEquals(QqPhoneAuthFailure.RISK_CONTROL, err?.reason)
        assertEquals(2, popupCount.get())

        subscriber.cancel()
    }

    @Test
    fun `20276 验证取消超时不支持无浏览器及非法 URL 分支`() = runTest {
        val broker = PlatformCaptchaBroker(timeoutMs = 150L)
        val authService = QqAuthService(cgiClient = cgiClient, nowMs = { clockMs }, captchaBroker = broker)

        // 无订阅者 -> UNSUPPORTED
        server.enqueue(
            MockResponse().setBody("""{"code":0,"req_0":{"code":20276,"data":{"securityURL":"https://y.qq.com/verify"}}}""")
        )
        val unsupported = authService.sendPhoneCaptcha("13800138000").exceptionOrNull() as? QqPhoneAuthException
        assertEquals(QqPhoneAuthFailure.VERIFICATION_UNSUPPORTED, unsupported?.reason)

        // 非法 securityURL -> VERIFICATION_FAILED 且不泄漏 URL
        server.enqueue(
            MockResponse().setBody("""{"code":0,"req_0":{"code":20276,"data":{"securityURL":"http://evil.example/?phone=13800138000"}}}""")
        )
        val illegal = authService.sendPhoneCaptcha("13800138000").exceptionOrNull() as? QqPhoneAuthException
        assertEquals(QqPhoneAuthFailure.VERIFICATION_FAILED, illegal?.reason)
        assertFalse(illegal!!.message.orEmpty().contains("13800138000"))

        var mode = 0
        val subscriber = launch {
            broker.requests.collect { req ->
                when (mode) {
                    0 -> broker.cancel(req.id)
                    1 -> broker.fail(req.id, CAPTCHA_ERROR_NO_BROWSER)
                    else -> Unit
                }
            }
        }
        runCurrent()

        mode = 0
        server.enqueue(
            MockResponse().setBody("""{"code":0,"req_0":{"code":20276,"data":{"securityURL":"https://y.qq.com/verify"}}}""")
        )
        assertEquals(
            QqPhoneAuthFailure.VERIFICATION_CANCELLED,
            (authService.sendPhoneCaptcha("13800138000").exceptionOrNull() as? QqPhoneAuthException)?.reason
        )

        mode = 1
        server.enqueue(
            MockResponse().setBody("""{"code":0,"req_0":{"code":20276,"data":{"securityURL":"https://y.qq.com/verify"}}}""")
        )
        assertEquals(
            QqPhoneAuthFailure.BROWSER_UNAVAILABLE,
            (authService.sendPhoneCaptcha("13800138000").exceptionOrNull() as? QqPhoneAuthException)?.reason
        )

        mode = 2
        server.enqueue(
            MockResponse().setBody("""{"code":0,"req_0":{"code":20276,"data":{"securityURL":"https://y.qq.com/verify"}}}""")
        )
        assertEquals(
            QqPhoneAuthFailure.VERIFICATION_TIMEOUT,
            (authService.sendPhoneCaptcha("13800138000").exceptionOrNull() as? QqPhoneAuthException)?.reason
        )

        subscriber.cancel()
    }

    @Test
    fun `业务码映射正确且 104400 不触发登录失效通知`() = runTest {
        val authService = QqAuthService(cgiClient = cgiClient, nowMs = { clockMs })
        val unauthorizedPlatforms = mutableListOf<MusicPlatform>()
        val collectJob = launch(UnconfinedTestDispatcher(testScheduler)) {
            AuthEvents.platformUnauthorized.collect { unauthorizedPlatforms.add(it) }
        }

        val cases = listOf(
            20274 to QqPhoneAuthFailure.ACCOUNT_NOT_BOUND,
            20271 to QqPhoneAuthFailure.INVALID_SMS_CODE,
            100001 to QqPhoneAuthFailure.TOO_FREQUENT,
            104604 to QqPhoneAuthFailure.TOO_FREQUENT,
            20279 to QqPhoneAuthFailure.DEVICE_LIMIT,
            104400 to QqPhoneAuthFailure.INVALID_PHONE
        )
        cases.forEach { (code, expected) ->
            server.enqueue(MockResponse().setBody("""{"code":0,"req_0":{"code":$code,"data":{}}}"""))
            val err = authService.sendPhoneCaptcha("13800138000").exceptionOrNull() as? QqPhoneAuthException
            assertEquals("code=$code", expected, err?.reason)
        }
        assertTrue(unauthorizedPlatforms.isEmpty())
        collectJob.cancel()
    }

    @Test
    fun `验证桥跨平台排队且冷却互不影响`() = runTest {
        var now = 0L
        val broker = PlatformCaptchaBroker(timeoutMs = 5_000L, cancelCooldownMs = 60_000L, nowMs = { now })
        val seen = mutableListOf<PlatformCaptchaRequest>()
        val dismissed = mutableListOf<Long>()

        val reqJob = launch {
            broker.requests.collect { req -> seen.add(req) }
        }
        val dismissJob = launch(UnconfinedTestDispatcher(testScheduler)) {
            broker.dismissEvents.collect { dismissed.add(it) }
        }
        runCurrent()

        // QQ 取消不触发酷狗冷却
        val qqFirst = async { broker.requestWebVerification("https://y.qq.com/v1") }
        runCurrent()
        assertEquals(1, seen.size)
        broker.cancel(seen.last().id)
        assertEquals(PlatformCaptchaOutcome.Cancelled, qqFirst.await())
        assertFalse(broker.isInCancelCooldown)

        // 酷狗取消触发冷却，但 QQ 不受该冷却影响
        val kgFirst = async { broker.requestVerification("evt_kg", "app_kg") }
        runCurrent()
        assertEquals(2, seen.size)
        broker.cancel(seen.last().id)
        assertEquals(PlatformCaptchaOutcome.Cancelled, kgFirst.await())
        assertTrue(broker.isInCancelCooldown)
        assertEquals(PlatformCaptchaOutcome.Cancelled, broker.requestVerification("evt_kg2", "app_kg"))

        val qqDuringCooldown = async { broker.requestWebVerification("https://y.qq.com/v2") }
        runCurrent()
        assertEquals(3, seen.size)
        broker.submitWebPassed(seen.last().id)
        assertEquals(PlatformCaptchaOutcome.WebPassed, qqDuringCooldown.await())

        // 冷却结束后测试跨平台排队：第二个请求在前一个结束前不会弹出
        now = 61_000L
        val first = async { broker.requestVerification("evt_q1", "app_q1") }
        runCurrent()
        val second = async { broker.requestWebVerification("https://y.qq.com/q2") }
        runCurrent()
        assertEquals(4, seen.size)
        assertTrue(seen.last() is PlatformCaptchaRequest.TencentSlider)

        // 取消第一个等待方协程，触发 dismissEvent 并让第二个请求立即弹出
        first.cancel()
        runCurrent()
        assertEquals(listOf(seen[3].id), dismissed)
        assertEquals(5, seen.size)
        assertTrue(seen.last() is PlatformCaptchaRequest.WebVerification)

        broker.submitWebPassed(seen.last().id)
        assertEquals(PlatformCaptchaOutcome.WebPassed, second.await())

        reqJob.cancel()
        dismissJob.cancel()
    }
}
