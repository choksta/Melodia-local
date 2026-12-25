package com.lin0721.linmusic.core.auth

import com.lin0721.linmusic.core.i18n.EnStrings
import com.lin0721.linmusic.core.i18n.ZhCnStrings
import com.lin0721.linmusic.core.kugou.KugouRiskException
import com.lin0721.linmusic.core.network.AppError
import com.lin0721.linmusic.core.platform.AccountId
import com.lin0721.linmusic.core.platform.PlatformMessages
import com.lin0721.linmusic.core.qq.QqPhoneAuthException
import com.lin0721.linmusic.core.qq.QqPhoneAuthFailure
import com.lin0721.linmusic.core.source.MusicPlatform
import java.util.Base64
import com.lin0721.linmusic.feature.podcast.ui.InMemoryPreferencesStore
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.take
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class PlatformLoginViewModelTest {

    private val testDispatcher = StandardTestDispatcher()

    @Before
    fun setUp() {
        Dispatchers.setMain(testDispatcher)
    }

    @After
    fun tearDown() {
        Dispatchers.resetMain()
    }

    private fun createEnv(provider: FakeKugouAuthProvider): Triple<UserPreferences, AccountSwitcher, PlatformLoginViewModel> {
        val prefs = UserPreferences(InMemoryPreferencesStore())
        val repo = FakeAuthRepository(prefs)
        val registry = PlatformSessionRegistry(listOf(provider))
        val switcher = AccountSwitcher(
            userPreferences = prefs,
            authRepository = repo,
            platformSessionRegistry = registry
        )
        val vm = PlatformLoginViewModel(
            authProvider = provider,
            userPreferences = prefs,
            accountSwitcher = switcher,
            pollIntervalMs = 1_000L,
            qrDispatcher = testDispatcher
        )
        return Triple(prefs, switcher, vm)
    }

    @Test
    fun qrLoginTransitionsThroughWaitingConfirmingSuccessAndEmitsAddedEvent() = runTest(testDispatcher) {
        val kugouAccount = StoredAccount(
            uid = 10086L,
            nickname = "酷狗测试用户",
            avatarUrl = "https://example.com/kg.png",
            platform = MusicPlatform.KUGOU,
            platformUid = "10086",
            credentials = mapOf("token" to "tok_abc", "userid" to "10086"),
            vipLabel = "酷狗 VIP"
        )
        val provider = FakeKugouAuthProvider().apply {
            pollResults = ArrayDeque(
                listOf(
                    Result.success(PlatformQrPollResult.Waiting),
                    Result.success(PlatformQrPollResult.Confirming(nickname = "酷狗测试用户")),
                    Result.success(PlatformQrPollResult.Authorized(PlatformAuthResult(kugouAccount)))
                )
            )
        }
        val (prefs, _, vm) = createEnv(provider)

        val events = mutableListOf<PlatformAccountChangeEvent>()
        val eventJob = backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) {
            AccountEvents.platformSwitched.take(1).toList(events)
        }

        var callbackAccount: StoredAccount? = null
        vm.startQrLogin { callbackAccount = it }
        runCurrent()
        assertTrue(vm.qrState.value is PlatformQrState.WaitingScan)

        advanceTimeBy(1_000L)
        runCurrent()
        assertTrue(vm.qrState.value is PlatformQrState.WaitingScan)

        advanceTimeBy(1_000L)
        runCurrent()
        val confirming = vm.qrState.value
        assertTrue(confirming is PlatformQrState.Confirming)
        assertEquals("酷狗测试用户", (confirming as PlatformQrState.Confirming).nickname)

        advanceTimeBy(1_000L)
        runCurrent()
        val success = vm.qrState.value
        assertTrue(success is PlatformQrState.Success)
        assertEquals(AccountId.kugou("10086"), (success as PlatformQrState.Success).account.accountId)
        assertEquals(AccountId.kugou("10086"), callbackAccount?.accountId)
        assertEquals(AccountId.kugou("10086"), prefs.activeAccountOf(MusicPlatform.KUGOU).first()?.accountId)

        eventJob.join()
        assertEquals(MusicPlatform.KUGOU, events.single().platform)
        assertEquals(AccountSwitchReason.ADDED, events.single().reason)
        vm.reset()
    }

    @Test
    fun qrExpiredStopsPollingAndCanRetry() = runTest(testDispatcher) {
        val provider = FakeKugouAuthProvider().apply {
            pollResults = ArrayDeque(listOf(Result.success(PlatformQrPollResult.Expired)))
        }
        val (_, _, vm) = createEnv(provider)

        vm.startQrLogin()
        runCurrent()
        assertTrue(vm.qrState.value is PlatformQrState.WaitingScan)

        advanceTimeBy(1_000L)
        runCurrent()
        assertEquals(PlatformQrState.Expired, vm.qrState.value)
        assertEquals(1, provider.pollCalls)

        // 过期后不再继续轮询
        advanceTimeBy(5_000L)
        runCurrent()
        assertEquals(1, provider.pollCalls)

        // 重试重新生成二维码并进入 WaitingScan
        provider.pollResults = ArrayDeque(listOf(Result.success(PlatformQrPollResult.Waiting)))
        vm.startQrLogin()
        runCurrent()
        assertTrue(vm.qrState.value is PlatformQrState.WaitingScan)
        vm.reset()
    }

    @Test
    fun phoneCaptchaCountdownAndLoginSuccess() = runTest(testDispatcher) {
        val account = StoredAccount(
            uid = 20001L,
            nickname = "手机用户",
            platform = MusicPlatform.KUGOU,
            platformUid = "20001",
            credentials = mapOf("token" to "tok_phone", "userid" to "20001")
        )
        val provider = FakeKugouAuthProvider().apply {
            phoneLoginResult = Result.success(PlatformAuthResult(account))
        }
        val (_, _, vm) = createEnv(provider)

        vm.sendPhoneCaptcha("13800138000")
        runCurrent()
        assertEquals(PlatformPhoneLoginState.CaptchaSent, vm.phoneState.value)
        assertEquals(60, vm.captchaCountdownSec.value)

        advanceTimeBy(3_000L)
        runCurrent()
        assertEquals(57, vm.captchaCountdownSec.value)

        // 倒计时期间再次点击发送被忽略
        vm.sendPhoneCaptcha("13800138000")
        runCurrent()
        assertEquals(1, provider.sendCaptchaCalls)

        var successAccount: StoredAccount? = null
        vm.loginByPhone("13800138000", "123456") { successAccount = it }
        runCurrent()
        assertTrue(vm.phoneState.value is PlatformPhoneLoginState.Success)
        assertEquals(0, vm.captchaCountdownSec.value)
        assertEquals(account.accountId, successAccount?.accountId)
        vm.reset()
    }

    @Test
    fun riskErrorSuggestsQrFallbackInPhoneLogin() = runTest(testDispatcher) {
        val provider = FakeKugouAuthProvider().apply {
            sendCaptchaResult = Result.failure(
                KugouRiskException(
                    PlatformRiskChallenge(
                        platform = MusicPlatform.KUGOU,
                        ssaCode = "verify",
                        message = "触发风控"
                    )
                )
            )
            phoneLoginResult = Result.failure(AppError.RiskControl)
        }
        val (_, _, vm) = createEnv(provider)

        vm.sendPhoneCaptcha("13800138000")
        runCurrent()
        val captchaErr = vm.phoneState.value as PlatformPhoneLoginState.Error
        assertTrue(captchaErr.suggestQrFallback)

        vm.loginByPhone("13800138000", "654321")
        runCurrent()
        val loginErr = vm.phoneState.value as PlatformPhoneLoginState.Error
        assertTrue(loginErr.suggestQrFallback)

        vm.reset()
        assertEquals(PlatformQrState.Idle, vm.qrState.value)
        assertEquals(PlatformPhoneLoginState.Idle, vm.phoneState.value)
        assertFalse(vm.captchaCountdownSec.value > 0)
    }

    @Test
    fun resetCancelsQrPollingAndCountdownJobs() = runTest(testDispatcher) {
        val provider = FakeKugouAuthProvider().apply {
            pollResults = ArrayDeque(listOf(Result.success(PlatformQrPollResult.Waiting)))
        }
        val (_, _, vm) = createEnv(provider)

        vm.startQrLogin()
        vm.sendPhoneCaptcha("13800138000")
        runCurrent()
        assertTrue(vm.qrState.value is PlatformQrState.WaitingScan)
        assertEquals(60, vm.captchaCountdownSec.value)

        vm.reset()
        assertEquals(PlatformQrState.Idle, vm.qrState.value)
        assertEquals(PlatformPhoneLoginState.Idle, vm.phoneState.value)
        assertEquals(0, vm.captchaCountdownSec.value)

        advanceTimeBy(10_000L)
        runCurrent()
        assertEquals(0, provider.pollCalls)
        assertEquals(0, vm.captchaCountdownSec.value)
    }

    @Test
    fun qqLoginPassesQrMethodAndDoesNotUseKugouCopy() = runTest(testDispatcher) {
        val provider = FakeQqAuthProvider()
        val prefs = UserPreferences(InMemoryPreferencesStore())
        val switcher = AccountSwitcher(
            userPreferences = prefs,
            authRepository = FakeAuthRepository(prefs),
            platformSessionRegistry = PlatformSessionRegistry(listOf(provider))
        )
        val vm = PlatformLoginViewModel(
            authProvider = provider,
            userPreferences = prefs,
            accountSwitcher = switcher,
            pollIntervalMs = 1_000L,
            qrDispatcher = testDispatcher
        )

        vm.startQrLogin(method = QrLoginMethod.QQ)
        runCurrent()
        assertEquals(listOf(QrLoginMethod.QQ), provider.qrMethods)

        vm.startQrLogin(method = QrLoginMethod.WECHAT)
        runCurrent()
        assertEquals(listOf(QrLoginMethod.QQ, QrLoginMethod.WECHAT), provider.qrMethods)

        provider.createQrResult = Result.failure(AppError.RiskControl)
        vm.startQrLogin(method = QrLoginMethod.QQ)
        runCurrent()
        val riskState = vm.qrState.value as PlatformQrState.Error
        assertTrue(riskState.suggestQrFallback)
        assertFalse(riskState.message.contains("酷狗"))
        assertFalse(riskState.message.contains("Kugou", ignoreCase = true))

        provider.createQrResult = Result.success(
            PlatformQrKey(platform = MusicPlatform.QQ, key = "q1", qrUrl = "https://qq.test/qr?k=q1")
        )
        provider.pollResults = ArrayDeque(listOf(Result.success(PlatformQrPollResult.Failed(""))))
        vm.startQrLogin(method = QrLoginMethod.WECHAT)
        runCurrent()
        advanceTimeBy(1_000L)
        runCurrent()
        val failedState = vm.qrState.value as PlatformQrState.Error
        assertFalse(failedState.message.contains("酷狗"))
        assertFalse(failedState.message.contains("Kugou", ignoreCase = true))
    }

    @Test
    fun platformLoginTabsMatchCapabilitiesAndQqSupportsImageQr() = runTest(testDispatcher) {
        assertEquals(listOf(PlatformLoginTab.QR, PlatformLoginTab.PHONE), platformLoginTabs(MusicPlatform.QQ))
        assertEquals(listOf(PlatformLoginTab.QQ_QR, PlatformLoginTab.WECHAT_QR), platformQrSubTabs(MusicPlatform.QQ))
        assertEquals(listOf(PlatformLoginTab.QR, PlatformLoginTab.PHONE), platformLoginTabs(MusicPlatform.KUGOU))
        assertEquals(emptyList<PlatformLoginTab>(), platformQrSubTabs(MusicPlatform.KUGOU))
        assertEquals(listOf(PlatformLoginTab.QR), platformLoginTabs(MusicPlatform.KUWO))

        val sampleBytes = byteArrayOf(1, 2, 3, 4)
        val encoded = Base64.getEncoder().encodeToString(sampleBytes)
        val provider = FakeQqAuthProvider().apply {
            createQrResult = Result.success(
                PlatformQrKey(platform = MusicPlatform.QQ, key = "wx:u1", qrImageBase64 = encoded)
            )
        }
        val prefs = UserPreferences(InMemoryPreferencesStore())
        val switcher = AccountSwitcher(
            userPreferences = prefs,
            authRepository = FakeAuthRepository(prefs),
            platformSessionRegistry = PlatformSessionRegistry(listOf(provider))
        )
        val vm = PlatformLoginViewModel(
            authProvider = provider,
            userPreferences = prefs,
            accountSwitcher = switcher,
            pollIntervalMs = 1_000L,
            qrDispatcher = testDispatcher
        )

        vm.startQrLogin(method = QrLoginMethod.QQ)
        runCurrent()
        val qqWaiting = vm.qrState.value as PlatformQrState.WaitingScan
        assertTrue(qqWaiting.qrImageBytes.contentEquals(sampleBytes))

        vm.startQrLogin(method = QrLoginMethod.WECHAT)
        runCurrent()
        assertEquals(listOf(QrLoginMethod.QQ, QrLoginMethod.WECHAT), provider.qrMethods)
        advanceTimeBy(1_000L)
        runCurrent()
        assertEquals(1, provider.pollCalls)

        // 同时返回链接与图片时沿用本地点阵
        provider.createQrResult = Result.success(
            PlatformQrKey(platform = MusicPlatform.QQ, key = "k", qrUrl = "https://example.com/qr", qrImageBase64 = encoded)
        )
        vm.startQrLogin()
        runCurrent()
        val linkWaiting = vm.qrState.value as PlatformQrState.WaitingScan
        assertNotNull(linkWaiting.qrMatrix)
        assertNull(linkWaiting.qrImageBytes)
        vm.reset()
    }

    @Test
    fun qqPhoneValidationAndErrorMappingWorkAsExpected() = runTest(testDispatcher) {
        assertTrue(isValidPhoneForPlatform(MusicPlatform.QQ, "13800138000"))
        assertFalse(isValidPhoneForPlatform(MusicPlatform.QQ, "23800138000"))
        assertFalse(isValidPhoneForPlatform(MusicPlatform.QQ, "1380013800"))
        assertTrue(isValidPhoneForPlatform(MusicPlatform.KUGOU, "123456"))

        val provider = FakeQqAuthProvider()
        val prefs = UserPreferences(InMemoryPreferencesStore())
        val switcher = AccountSwitcher(
            userPreferences = prefs,
            authRepository = FakeAuthRepository(prefs),
            platformSessionRegistry = PlatformSessionRegistry(listOf(provider))
        )
        val vm = PlatformLoginViewModel(
            authProvider = provider,
            userPreferences = prefs,
            accountSwitcher = switcher,
            pollIntervalMs = 1_000L,
            qrDispatcher = testDispatcher
        )

        provider.sendCaptchaResult = Result.failure(
            QqPhoneAuthException(
                QqPhoneAuthFailure.VERIFICATION_CANCELLED
            )
        )
        vm.sendPhoneCaptcha("13800138000")
        runCurrent()
        val cancelErr = vm.phoneState.value as PlatformPhoneLoginState.Error
        assertFalse(cancelErr.suggestQrFallback)
        assertEquals(ZhCnStrings.auth.qqVerifyCancelled, cancelErr.message)

        provider.sendCaptchaResult = Result.failure(
            QqPhoneAuthException(
                QqPhoneAuthFailure.BROWSER_UNAVAILABLE
            )
        )
        vm.sendPhoneCaptcha("13800138000")
        runCurrent()
        val browserErr = vm.phoneState.value as PlatformPhoneLoginState.Error
        assertTrue(browserErr.suggestQrFallback)
        assertEquals(ZhCnStrings.auth.qqVerifyBrowserNotFound, browserErr.message)
        vm.reset()
    }

    @Test
    fun qqMessagesInZhAndEnDoNotMentionKugou() {
        listOf(ZhCnStrings, EnStrings).forEach { s ->
            val samples = listOf(
                PlatformMessages.sessionExpiredSwitchedToast(MusicPlatform.QQ, "Alice", s),
                PlatformMessages.sessionExpiredReloginToast(MusicPlatform.QQ, s),
                PlatformMessages.platformLoggedInToast(MusicPlatform.QQ, "Alice", s),
                PlatformMessages.platformNoAccountTitle(MusicPlatform.QQ, s),
                s.desktop.accountQqLoggedOutToast("Alice"),
                s.auth.qqLoginTitle,
                s.auth.qqAddAccountTitle,
                s.auth.qqSessionIsolationHint,
                s.auth.qqQrCodeDesc,
                s.auth.qqQrGenerating,
                s.auth.qqQrWaitingScanQq,
                s.auth.qqQrWaitingScanWechat,
                s.nav.onboardingLoginQq
            )
            samples.forEach { text ->
                assertFalse("Unexpected Kugou in: $text", text.contains("酷狗"))
                assertFalse("Unexpected Kugou in: $text", text.contains("Kugou", ignoreCase = true))
            }
        }
    }

    @Test
    fun sixthAccountShowsLimitErrorForQrAndPhoneLogin() = runTest(testDispatcher) {
        fun account(uid: Long) = StoredAccount(
            uid = uid,
            nickname = "酷狗$uid",
            platform = MusicPlatform.KUGOU,
            platformUid = uid.toString(),
            credentials = mapOf("token" to "tok_$uid")
        )
        val provider = FakeKugouAuthProvider().apply {
            pollResults = ArrayDeque(
                listOf(Result.success(PlatformQrPollResult.Authorized(PlatformAuthResult(account(6L)))))
            )
            phoneLoginResult = Result.success(PlatformAuthResult(account(6L)))
        }
        val (prefs, _, vm) = createEnv(provider)
        for (uid in 1L..5L) prefs.upsertPlatformAccount(account(uid))
        val expected = ZhCnStrings.common.onboardingAccountLimitReached(UserPreferences.MAX_ACCOUNTS)
        var successCalls = 0

        vm.startQrLogin { successCalls++ }
        runCurrent()
        advanceTimeBy(1_000L)
        runCurrent()
        assertEquals(expected, (vm.qrState.value as PlatformQrState.Error).message)

        vm.loginByPhone("13800138000", "123456") { successCalls++ }
        runCurrent()
        assertEquals(expected, (vm.phoneState.value as PlatformPhoneLoginState.Error).message)

        assertEquals(0, successCalls)
        assertEquals(
            setOf(1L, 2L, 3L, 4L, 5L),
            prefs.accountsOf(MusicPlatform.KUGOU).first().map { it.uid }.toSet()
        )
        vm.reset()
    }
}

private class FakeKugouAuthProvider : PlatformAuthProvider {
    override val platform: MusicPlatform = MusicPlatform.KUGOU

    var createQrResult: Result<PlatformQrKey> = Result.success(
        PlatformQrKey(platform = MusicPlatform.KUGOU, key = "k1", qrUrl = "https://kugou.test/qr?k=k1")
    )
    var pollResults: ArrayDeque<Result<PlatformQrPollResult>> = ArrayDeque()
    var sendCaptchaResult: Result<Unit> = Result.success(Unit)
    var phoneLoginResult: Result<PlatformAuthResult> = Result.failure(AppError.NetworkError)

    var pollCalls = 0
    var sendCaptchaCalls = 0

    override suspend fun createQrLogin(method: QrLoginMethod): Result<PlatformQrKey> = createQrResult

    override suspend fun pollQrLogin(key: String): Result<PlatformQrPollResult> {
        pollCalls++
        return if (pollResults.isEmpty()) {
            Result.success(PlatformQrPollResult.Waiting)
        } else {
            pollResults.removeFirst()
        }
    }

    override suspend fun sendPhoneCaptcha(mobile: String): Result<Unit> {
        sendCaptchaCalls++
        return sendCaptchaResult
    }

    override suspend fun loginByPhone(mobile: String, code: String, userid: String?): Result<PlatformAuthResult> =
        phoneLoginResult

    override suspend fun refreshSession(account: StoredAccount): Result<PlatformAuthResult> =
        Result.failure(UnsupportedOperationException())

    override suspend fun fetchUserDetail(account: StoredAccount): Result<PlatformUserDetail> =
        Result.failure(UnsupportedOperationException())
}

private class FakeQqAuthProvider : PlatformAuthProvider {
    override val platform: MusicPlatform = MusicPlatform.QQ

    val qrMethods = mutableListOf<QrLoginMethod>()
    var pollCalls = 0
    var createQrResult: Result<PlatformQrKey> = Result.success(
        PlatformQrKey(platform = MusicPlatform.QQ, key = "q1", qrUrl = "https://qq.test/qr?k=q1")
    )
    var pollResults: ArrayDeque<Result<PlatformQrPollResult>> = ArrayDeque()

    override suspend fun createQrLogin(method: QrLoginMethod): Result<PlatformQrKey> {
        qrMethods.add(method)
        return createQrResult
    }

    override suspend fun pollQrLogin(key: String): Result<PlatformQrPollResult> {
        pollCalls++
        return if (pollResults.isEmpty()) Result.success(PlatformQrPollResult.Waiting) else pollResults.removeFirst()
    }

    var sendCaptchaResult: Result<Unit> = Result.success(Unit)

    override suspend fun sendPhoneCaptcha(mobile: String): Result<Unit> = sendCaptchaResult

    override suspend fun loginByPhone(mobile: String, code: String, userid: String?): Result<PlatformAuthResult> =
        Result.failure(UnsupportedOperationException())

    override suspend fun refreshSession(account: StoredAccount): Result<PlatformAuthResult> =
        Result.failure(UnsupportedOperationException())

    override suspend fun fetchUserDetail(account: StoredAccount): Result<PlatformUserDetail> =
        Result.failure(UnsupportedOperationException())
}
