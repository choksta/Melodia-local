package com.lin0721.linmusic.core.kugou

import com.lin0721.linmusic.core.auth.StoredAccount
import com.lin0721.linmusic.core.auth.UserPreferences
import com.lin0721.linmusic.core.captcha.PlatformCaptchaBroker
import com.lin0721.linmusic.core.captcha.PlatformCaptchaOutcome
import com.lin0721.linmusic.core.captcha.PlatformCaptchaRequest
import com.lin0721.linmusic.core.source.MusicPlatform
import com.lin0721.linmusic.feature.podcast.ui.InMemoryPreferencesStore
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.int
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import okhttp3.mockwebserver.Dispatcher
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import okhttp3.mockwebserver.RecordedRequest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.math.BigInteger
import java.security.KeyPairGenerator
import java.security.interfaces.RSAPrivateKey
import java.util.Base64
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger

class KugouCaptchaVerifyTest {

    private lateinit var server: MockWebServer
    private lateinit var userPreferences: UserPreferences
    private lateinit var deviceStore: KugouDeviceStore
    private lateinit var testPrivateKey: RSAPrivateKey
    private lateinit var config: KugouConfig
    private val json = Json { ignoreUnknownKeys = true }
    private var clockMs = 1_700_000_000_000L

    @Before
    fun setUp() = runTest {
        server = MockWebServer()
        server.start()

        val keyPair = KeyPairGenerator.getInstance("RSA").apply { initialize(1024) }.generateKeyPair()
        testPrivateKey = keyPair.private as RSAPrivateKey
        val publicKeyPem = "-----BEGIN PUBLIC KEY-----\n" +
            Base64.getEncoder().encodeToString(keyPair.public.encoded) +
            "\n-----END PUBLIC KEY-----"

        val baseUrl = server.url("/").toString().trimEnd('/')
        config = KugouConfig(
            initialMode = KugouClientMode.LITE,
            gatewayBaseUrl = baseUrl,
            baseUrlRewriter = { baseUrl },
            overridePublicKeyPem = publicKeyPem
        )
        val store = InMemoryPreferencesStore()
        userPreferences = UserPreferences(store, nowMs = { clockMs })
        userPreferences.upsertPlatformAccount(
            StoredAccount(
                uid = 889900L,
                nickname = "酷狗测试账号",
                platform = MusicPlatform.KUGOU,
                platformUid = "889900",
                credentials = mapOf(
                    "userid" to "889900",
                    "token" to "kg_token_xyz"
                )
            ),
            activate = true
        )
        deviceStore = KugouDeviceStore(store)
        deviceStore.getOrCreateDeviceIdentity()
        deviceStore.updateDfid("dfid_captcha_test")
    }

    @After
    fun tearDown() {
        server.shutdown()
    }

    @Test
    fun `并发触发验证时只弹出一次并共享结果`() = runTest {
        val broker = PlatformCaptchaBroker(timeoutMs = 5_000L)
        val popupCount = AtomicInteger(0)
        val subscriber = launch {
            broker.requests.collect { req ->
                popupCount.incrementAndGet()
                delay(50)
                broker.submitVerified(req.id, "tkt_1", "rnd_1")
            }
        }
        testScheduler.runCurrent()

        val verifyRuns = AtomicInteger(0)
        val results = (1..3).map {
            async {
                broker.runExclusive {
                    verifyRuns.incrementAndGet()
                    val outcome = broker.requestVerification("evt_1", "tx_app_1")
                    outcome is PlatformCaptchaOutcome.Verified
                }
            }
        }.awaitAll()

        subscriber.cancel()
        assertEquals(listOf(true, true, true), results)
        assertEquals(1, verifyRuns.get())
        assertEquals(1, popupCount.get())
    }

    @Test
    fun `过期请求的迟到取消不触发冷却`() = runTest {
        val broker = PlatformCaptchaBroker(timeoutMs = 1_000L, cancelCooldownMs = 60_000L, nowMs = { 0L })
        var staleId = -1L
        val subscriber = launch {
            broker.requests.collect { req -> staleId = req.id }
        }
        testScheduler.runCurrent()

        assertEquals(PlatformCaptchaOutcome.Timeout, broker.requestVerification("evt_1", "tx_app_1"))
        broker.cancel(staleId)
        subscriber.cancel()

        assertFalse(broker.isInCancelCooldown)
    }

    @Test
    fun `用户关闭弹窗后冷却期内不再弹出`() = runTest {
        var now = 0L
        val broker = PlatformCaptchaBroker(timeoutMs = 5_000L, cancelCooldownMs = 60_000L, nowMs = { now })
        val popupCount = AtomicInteger(0)
        val subscriber = launch {
            broker.requests.collect { req ->
                popupCount.incrementAndGet()
                broker.cancel(req.id)
            }
        }
        testScheduler.runCurrent()

        assertEquals(PlatformCaptchaOutcome.Cancelled, broker.requestVerification("evt_1", "tx_app_1"))
        now = 30_000L
        assertTrue(broker.isInCancelCooldown)
        assertEquals(PlatformCaptchaOutcome.Cancelled, broker.requestVerification("evt_2", "tx_app_1"))
        assertEquals(1, popupCount.get())

        now = 61_000L
        assertFalse(broker.isInCancelCooldown)
        broker.requestVerification("evt_3", "tx_app_1")
        subscriber.cancel()
        assertEquals(2, popupCount.get())
    }

    @Test
    fun `验证成功后仅重放原请求一次`() = runTest {
        val broker = PlatformCaptchaBroker(timeoutMs = 5_000L)
        val followCalls = AtomicInteger(0)
        val popupCount = AtomicInteger(0)
        var capturedVerifyBody: String? = null
        var capturedVerifyClientVer: String? = null

        lateinit var authService: KugouAuthService
        val gatewayClient = KugouGatewayClient(
            config = config,
            deviceStore = deviceStore,
            userPreferences = userPreferences,
            nowMs = { clockMs },
            riskVerifier = { challenge ->
                verifyKugouChallenge(challenge, authService, broker)
            }
        )
        authService = KugouAuthService(config, deviceStore, gatewayClient, userPreferences, nowMs = { clockMs })
        val artistService = KugouArtistService(config, deviceStore, gatewayClient, userPreferences, nowMs = { clockMs })

        server.dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse = when (request.requestUrl?.encodedPath) {
                "/followservice/v3/follow_singer" -> {
                    if (followCalls.incrementAndGet() == 1) {
                        MockResponse()
                            .addHeader("ssa-code", "evt_20028")
                            .setBody("""{"data":{"msg":""},"status":0,"error_code":20028}""")
                    } else {
                        MockResponse().setBody("""{"status":1,"error_code":0,"data":{}}""")
                    }
                }
                "/verifyservice/v3/get_verify_info" -> MockResponse().setBody(
                    """{"status":1,"error_code":0,"data":{"v_type":23,"txappid":"190001","sessionid":"sess_1"}}"""
                )
                "/v4/verify_user_info" -> {
                    capturedVerifyClientVer = request.requestUrl?.queryParameter("clientver")
                    capturedVerifyBody = request.body.readUtf8()
                    MockResponse().setBody("""{"status":1,"error_code":0,"data":{}}""")
                }
                else -> MockResponse().setResponseCode(404)
            }
        }

        val subscriber = launch {
            broker.requests.collect { req ->
                popupCount.incrementAndGet()
                val slider = req as PlatformCaptchaRequest.TencentSlider
                assertEquals("evt_20028", slider.eventId)
                assertEquals("190001", slider.txAppId)
                broker.submitVerified(req.id, "ticket_abc", "rand_xyz")
            }
        }
        testScheduler.runCurrent()

        val result = artistService.followArtist("12345")
        subscriber.cancel()

        assertTrue(result.isSuccess)
        assertEquals(2, followCalls.get())
        assertEquals(1, popupCount.get())
        assertEquals("11510", capturedVerifyClientVer)

        val verifyJson = json.parseToJsonElement(capturedVerifyBody!!).jsonObject
        assertEquals("evt_20028", verifyJson["eventid"]?.jsonPrimitive?.content)
        assertEquals(23, verifyJson["v_type"]?.jsonPrimitive?.int)
        assertEquals(2, verifyJson["platid"]?.jsonPrimitive?.int)
        assertEquals(1, verifyJson["wasm"]?.jsonPrimitive?.int)
        assertTrue(verifyJson["sid"]?.jsonPrimitive?.content.orEmpty().isNotBlank())
        assertTrue(verifyJson["edt"]?.jsonPrimitive?.content.orEmpty().isNotBlank())
        val verifyCode = verifyJson["verifycode"]?.jsonPrimitive?.content.orEmpty()
        assertTrue(verifyCode.startsWith("KGCodeTX|"))
        val codePayload = json.parseToJsonElement(verifyCode.removePrefix("KGCodeTX|")).jsonObject
        assertEquals("ticket_abc", codePayload["ticket"]?.jsonPrimitive?.content)
        assertEquals("rand_xyz", codePayload["randstr"]?.jsonPrimitive?.content)
        assertEquals("190001", codePayload["txappid"]?.jsonPrimitive?.content)

        val pkHex = verifyJson["pk"]?.jsonPrimitive?.content.orEmpty()
        val pkPlain = decryptRawRsaHex(pkHex)
        val pkObj = json.parseToJsonElement(pkPlain).jsonObject
        assertTrue(pkObj["key"]?.jsonPrimitive?.content.orEmpty().isNotBlank())
        assertTrue(verifyJson["params"]?.jsonPrimitive?.content.orEmpty().isNotBlank())
    }

    @Test
    fun `重放后仍返回 ssa-code 时不再弹窗并抛 KugouRiskException`() = runTest {
        val broker = PlatformCaptchaBroker(timeoutMs = 5_000L)
        val followCalls = AtomicInteger(0)
        val popupCount = AtomicInteger(0)

        lateinit var authService: KugouAuthService
        val gatewayClient = KugouGatewayClient(
            config = config,
            deviceStore = deviceStore,
            userPreferences = userPreferences,
            nowMs = { clockMs },
            riskVerifier = { challenge ->
                verifyKugouChallenge(challenge, authService, broker)
            }
        )
        authService = KugouAuthService(config, deviceStore, gatewayClient, userPreferences, nowMs = { clockMs })
        val artistService = KugouArtistService(config, deviceStore, gatewayClient, userPreferences, nowMs = { clockMs })

        server.dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse = when (request.requestUrl?.encodedPath) {
                "/followservice/v3/follow_singer" -> {
                    followCalls.incrementAndGet()
                    MockResponse()
                        .addHeader("ssa-code", "evt_still_risk")
                        .setBody("""{"data":{"msg":""},"status":0,"error_code":20028}""")
                }
                "/verifyservice/v3/get_verify_info" -> MockResponse().setBody(
                    """{"status":1,"error_code":0,"data":{"v_type":23,"txappid":"190001"}}"""
                )
                "/v4/verify_user_info" -> MockResponse().setBody("""{"status":1,"error_code":0,"data":{}}""")
                else -> MockResponse().setResponseCode(404)
            }
        }

        val subscriber = launch {
            broker.requests.collect { req ->
                popupCount.incrementAndGet()
                broker.submitVerified(req.id, "tkt", "rnd")
            }
        }
        testScheduler.runCurrent()

        val err = artistService.followArtist("12345").exceptionOrNull()
        subscriber.cancel()

        assertTrue(err is KugouRiskException)
        assertEquals(2, followCalls.get())
        assertEquals(1, popupCount.get())
    }

    @Test
    fun `无订阅者时直接降级抛 KugouRiskException`() = runTest {
        val broker = PlatformCaptchaBroker(timeoutMs = 5_000L)
        val verifyInfoCalled = AtomicBoolean(false)

        lateinit var authService: KugouAuthService
        val gatewayClient = KugouGatewayClient(
            config = config,
            deviceStore = deviceStore,
            userPreferences = userPreferences,
            nowMs = { clockMs },
            riskVerifier = { challenge ->
                verifyKugouChallenge(challenge, authService, broker)
            }
        )
        authService = KugouAuthService(config, deviceStore, gatewayClient, userPreferences, nowMs = { clockMs })
        val artistService = KugouArtistService(config, deviceStore, gatewayClient, userPreferences, nowMs = { clockMs })

        server.dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse = when (request.requestUrl?.encodedPath) {
                "/followservice/v3/follow_singer" -> MockResponse()
                    .addHeader("ssa-code", "evt_desktop")
                    .setBody("""{"data":{"msg":""},"status":0,"error_code":20028}""")
                "/verifyservice/v3/get_verify_info" -> {
                    verifyInfoCalled.set(true)
                    MockResponse().setBody("""{"status":1,"error_code":0,"data":{"v_type":23,"txappid":"190001"}}""")
                }
                else -> MockResponse().setResponseCode(404)
            }
        }

        val err = artistService.followArtist("12345").exceptionOrNull()
        assertTrue(err is KugouRiskException)
        assertFalse(verifyInfoCalled.get())
    }

    @Test
    fun `skipRiskVerify 请求不触发拦截`() = runTest {
        val verifierCalled = AtomicBoolean(false)
        val gatewayClient = KugouGatewayClient(
            config = config,
            deviceStore = deviceStore,
            userPreferences = userPreferences,
            nowMs = { clockMs },
            riskVerifier = {
                verifierCalled.set(true)
                true
            }
        )
        server.enqueue(
            MockResponse()
                .addHeader("ssa-code", "evt_skip")
                .setBody("""{"status":0,"error_code":20028}""")
        )

        val response = gatewayClient.executeRequest(
            KugouRequestOptions(
                method = "GET",
                url = "/v2/qrcode",
                skipRiskVerify = true
            )
        )
        assertEquals(20028, response.errorCode)
        assertFalse(verifierCalled.get())
    }

    @Test
    fun `verifyUserInfo 发送完整参数并拒绝不支持的验证类型`() = runTest {
        val gatewayClient = KugouGatewayClient(
            config = config,
            deviceStore = deviceStore,
            userPreferences = userPreferences,
            nowMs = { clockMs }
        )
        val authService = KugouAuthService(config, deviceStore, gatewayClient, userPreferences, nowMs = { clockMs })

        val unsupported = authService.verifyUserInfo(
            eventId = "evt_sms",
            vType = 32,
            verifyCode = "123456"
        )
        assertTrue(unsupported.exceptionOrNull() is UnsupportedOperationException)

        server.enqueue(MockResponse().setBody("""{"status":1,"error_code":0,"data":{}}"""))
        val ok = authService.verifyUserInfo(
            eventId = "evt_ok",
            vType = 23,
            verifyCode = """KGCodeTX|{"ticket":"t","randstr":"r","txappid":"app"}""",
            sid = "sid_1",
            edt = "edt_1"
        )
        assertTrue(ok.isSuccess)
        val req = server.takeRequest()
        assertEquals("/v4/verify_user_info", req.requestUrl?.encodedPath)
        assertEquals("11510", req.requestUrl?.queryParameter("clientver"))
        val body = json.parseToJsonElement(req.body.readUtf8()).jsonObject
        assertEquals("evt_ok", body["eventid"]?.jsonPrimitive?.content)
        assertEquals(889900L, body["userid"]?.jsonPrimitive?.content?.toLong())
        assertEquals("sid_1", body["sid"]?.jsonPrimitive?.content)
        assertEquals("edt_1", body["edt"]?.jsonPrimitive?.content)
        assertEquals(
            """KGCodeTX|{"ticket":"t","randstr":"r","txappid":"app"}""",
            body["verifycode"]?.jsonPrimitive?.content
        )
        assertTrue(body["pk"]?.jsonPrimitive?.content.orEmpty().isNotBlank())
        assertTrue(body["params"]?.jsonPrimitive?.content.orEmpty().isNotBlank())
    }

    private fun decryptRawRsaHex(hex: String): String {
        val keyLen = (testPrivateKey.modulus.bitLength() + 7) / 8
        val cipherInt = BigInteger(hex, 16)
        val plainInt = cipherInt.modPow(testPrivateKey.privateExponent, testPrivateKey.modulus)
        val raw = plainInt.toByteArray()
        val padded = ByteArray(keyLen)
        val srcPos = if (raw.size > keyLen) raw.size - keyLen else 0
        val dstPos = if (raw.size < keyLen) keyLen - raw.size else 0
        val copyLen = minOf(raw.size, keyLen)
        System.arraycopy(raw, srcPos, padded, dstPos, copyLen)
        val trimmedLen = padded.indexOfFirst { it == 0.toByte() }.let { if (it < 0) padded.size else it }
        return String(padded, 0, trimmedLen, Charsets.UTF_8)
    }
}
