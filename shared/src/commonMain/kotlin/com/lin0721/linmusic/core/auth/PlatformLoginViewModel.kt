package com.lin0721.linmusic.core.auth

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.google.zxing.BarcodeFormat
import com.google.zxing.MultiFormatWriter
import com.google.zxing.common.BitMatrix
import com.lin0721.linmusic.core.i18n.AppI18n
import com.lin0721.linmusic.core.i18n.strings.AuthUiStrings
import com.lin0721.linmusic.core.kugou.KugouRiskException
import com.lin0721.linmusic.core.log.AppLogger
import com.lin0721.linmusic.core.network.AppError
import com.lin0721.linmusic.core.platform.PlatformCapabilities
import com.lin0721.linmusic.core.qq.QqAuthService
import com.lin0721.linmusic.core.qq.QqPhoneAuthException
import com.lin0721.linmusic.core.qq.QqPhoneAuthFailure
import com.lin0721.linmusic.core.source.MusicPlatform
import java.util.Base64
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

private const val TAG = "PlatformLoginViewModel"
private const val QR_SIZE_PX = 480
private const val MAX_CONSECUTIVE_POLL_FAILURES = 5
private const val CAPTCHA_COUNTDOWN_SECONDS = 60

// 平台登录方式标签，供双端共用与单测验证
enum class PlatformLoginTab {
    QR,
    PHONE,
    QQ_QR,
    WECHAT_QR;

    val qrLoginMethod: QrLoginMethod
        get() = when (this) {
            QQ_QR -> QrLoginMethod.QQ
            WECHAT_QR -> QrLoginMethod.WECHAT
            QR, PHONE -> QrLoginMethod.DEFAULT
        }

    val isQrTab: Boolean
        get() = this != PHONE
}

fun platformLoginTabs(platform: MusicPlatform): List<PlatformLoginTab> =
    if (PlatformCapabilities.of(platform).supportsPhoneLogin) {
        listOf(PlatformLoginTab.QR, PlatformLoginTab.PHONE)
    } else {
        listOf(PlatformLoginTab.QR)
    }

fun platformQrSubTabs(platform: MusicPlatform): List<PlatformLoginTab> = when (platform) {
    MusicPlatform.QQ -> listOf(PlatformLoginTab.QQ_QR, PlatformLoginTab.WECHAT_QR)
    else -> emptyList()
}

private val DEFAULT_PHONE_REGEX = Regex("^\\d{6,15}$")

fun isValidPhoneForPlatform(platform: MusicPlatform, mobile: String): Boolean {
    val clean = mobile.trim()
    return when (platform) {
        MusicPlatform.QQ -> QqAuthService.QQ_PHONE_REGEX.matches(clean)
        else -> DEFAULT_PHONE_REGEX.matches(clean)
    }
}

// 平台二维码登录状态机
sealed interface PlatformQrState {
    data object Idle : PlatformQrState
    data object Loading : PlatformQrState
    data class WaitingScan(
        val qrMatrix: BitMatrix? = null,
        val qrImageBytes: ByteArray? = null
    ) : PlatformQrState
    data class Confirming(
        val qrMatrix: BitMatrix? = null,
        val nickname: String? = null,
        val avatarUrl: String? = null,
        val qrImageBytes: ByteArray? = null
    ) : PlatformQrState
    data object Expired : PlatformQrState
    data class Success(val account: StoredAccount) : PlatformQrState
    data class Error(val message: String, val suggestQrFallback: Boolean = false) : PlatformQrState
}

// 平台手机号验证码登录状态机
sealed interface PlatformPhoneLoginState {
    data object Idle : PlatformPhoneLoginState
    data object SendingCaptcha : PlatformPhoneLoginState
    data object CaptchaSent : PlatformPhoneLoginState
    data object Submitting : PlatformPhoneLoginState
    data class Success(val account: StoredAccount) : PlatformPhoneLoginState
    data class Error(val message: String, val suggestQrFallback: Boolean = false) : PlatformPhoneLoginState
}

// 通用平台登录状态机（双端共用）：支持二维码扫码轮询与手机验证码登录，并在触发风控时引导切换扫码登录
class PlatformLoginViewModel(
    private val authProvider: PlatformAuthProvider,
    private val userPreferences: UserPreferences,
    private val accountSwitcher: AccountSwitcher,
    val platform: MusicPlatform = authProvider.platform,
    private val pollIntervalMs: Long = 2500L,
    private val qrDispatcher: CoroutineDispatcher = Dispatchers.Default
) : ViewModel() {

    private val _qrState = MutableStateFlow<PlatformQrState>(PlatformQrState.Idle)
    val qrState: StateFlow<PlatformQrState> = _qrState.asStateFlow()

    private val _phoneState = MutableStateFlow<PlatformPhoneLoginState>(PlatformPhoneLoginState.Idle)
    val phoneState: StateFlow<PlatformPhoneLoginState> = _phoneState.asStateFlow()

    private val _captchaCountdownSec = MutableStateFlow(0)
    val captchaCountdownSec: StateFlow<Int> = _captchaCountdownSec.asStateFlow()

    private var qrStartJob: Job? = null
    private var pollJob: Job? = null
    private var phoneJob: Job? = null
    private var countdownJob: Job? = null
    private var qrErrorBuilder: ((AuthUiStrings) -> String)? = null
    private var phoneErrorBuilder: ((AuthUiStrings) -> String)? = null

    init {
        viewModelScope.launch(Dispatchers.Unconfined) {
            AppI18n.stringsFlow.drop(1).collect { strings ->
                val qrCurrent = _qrState.value
                val qrBuilder = qrErrorBuilder
                if (qrCurrent is PlatformQrState.Error && qrBuilder != null) {
                    _qrState.value = qrCurrent.copy(message = qrBuilder(strings.auth))
                }
                val phoneCurrent = _phoneState.value
                val phoneBuilder = phoneErrorBuilder
                if (phoneCurrent is PlatformPhoneLoginState.Error && phoneBuilder != null) {
                    _phoneState.value = phoneCurrent.copy(message = phoneBuilder(strings.auth))
                }
            }
        }
    }

    private fun setQrError(suggestQrFallback: Boolean = false, builder: (AuthUiStrings) -> String) {
        qrErrorBuilder = builder
        _qrState.value = PlatformQrState.Error(builder(AppI18n.current.auth), suggestQrFallback = suggestQrFallback)
    }

    private fun setPhoneError(suggestQrFallback: Boolean = false, builder: (AuthUiStrings) -> String) {
        phoneErrorBuilder = builder
        _phoneState.value = PlatformPhoneLoginState.Error(builder(AppI18n.current.auth), suggestQrFallback = suggestQrFallback)
    }

    // 启动/重试平台二维码登录：获取 key/url -> 生成点阵 -> 轮询扫码状态
    fun startQrLogin(
        method: QrLoginMethod = QrLoginMethod.DEFAULT,
        onLoginSuccess: (StoredAccount) -> Unit = {}
    ) {
        stopQrPolling()
        qrErrorBuilder = null
        _qrState.value = PlatformQrState.Loading
        qrStartJob = viewModelScope.launch {
            val qrResult = authProvider.createQrLogin(method)
            val qr = qrResult.getOrElse { err ->
                AppLogger.w(TAG, "获取${platform.shortName}登录二维码失败", err)
                if (isRiskError(err)) {
                    setQrError(suggestQrFallback = true) { qrRiskRetryMessage(it) }
                } else {
                    setQrError { formatFriendlyError(err, it.qrGenerateFailedRetry, it) }
                }
                return@launch
            }

            // 有链接时本地生成点阵，仅返回图片的平台（QQ/微信）直接展示原图
            val rawBase64 = qr.qrImageBase64?.takeIf { qr.qrUrl.isBlank() && it.isNotBlank() }
            val imageBytes: ByteArray?
            val matrix: BitMatrix?
            if (rawBase64 != null) {
                imageBytes = try {
                    withContext(qrDispatcher) { decodeQrBase64(rawBase64) }
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    AppLogger.e(TAG, "解码${platform.shortName}二维码图片失败", e)
                    setQrError { it.qrGenerateFailedRetry }
                    return@launch
                }
                matrix = null
            } else {
                val content = qr.qrUrl.ifBlank { qr.key }
                if (content.isBlank()) {
                    setQrError { it.kugouQrEmptyRetry }
                    return@launch
                }
                matrix = try {
                    withContext(qrDispatcher) { generateQrMatrix(content) }
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    AppLogger.e(TAG, "生成${platform.shortName}二维码点阵失败", e)
                    setQrError { it.qrGenerateFailedRetry }
                    return@launch
                }
                imageBytes = null
            }

            _qrState.value = PlatformQrState.WaitingScan(qrMatrix = matrix, qrImageBytes = imageBytes)
            pollQrStatus(qr.key, matrix, imageBytes, onLoginSuccess)
        }
    }

    private fun pollQrStatus(
        key: String,
        matrix: BitMatrix?,
        imageBytes: ByteArray?,
        onLoginSuccess: (StoredAccount) -> Unit
    ) {
        pollJob = viewModelScope.launch {
            var consecutiveFailures = 0
            while (true) {
                delay(pollIntervalMs)
                val previousAccountId = userPreferences.activeAccountOf(platform).first()?.accountId
                val pollResult = authProvider.pollQrLogin(key)
                val err = pollResult.exceptionOrNull()
                if (err != null) {
                    if (isRiskError(err)) {
                        AppLogger.w(TAG, "${platform.shortName}二维码轮询触发风控", err)
                        setQrError(suggestQrFallback = true) { riskUseQrMessage(it) }
                        return@launch
                    }
                    consecutiveFailures++
                    if (consecutiveFailures >= MAX_CONSECUTIVE_POLL_FAILURES) {
                        AppLogger.w(TAG, "${platform.shortName}二维码轮询连续失败次数超限", err)
                        setQrError { it.networkErrorRetry }
                        return@launch
                    }
                    continue
                }
                consecutiveFailures = 0
                when (val status = pollResult.getOrThrow()) {
                    PlatformQrPollResult.Waiting -> {
                        _qrState.value = PlatformQrState.WaitingScan(qrMatrix = matrix, qrImageBytes = imageBytes)
                    }
                    is PlatformQrPollResult.Confirming -> {
                        _qrState.value = PlatformQrState.Confirming(
                            qrMatrix = matrix,
                            nickname = status.nickname,
                            avatarUrl = status.avatarUrl,
                            qrImageBytes = imageBytes
                        )
                    }
                    PlatformQrPollResult.Expired -> {
                        _qrState.value = PlatformQrState.Expired
                        return@launch
                    }
                    is PlatformQrPollResult.Failed -> {
                        val rawMessage = status.message.takeIf { it.isNotBlank() }
                        if (rawMessage != null) {
                            qrErrorBuilder = null
                            _qrState.value = PlatformQrState.Error(rawMessage)
                        } else {
                            setQrError { qrLoginFailedRetryMessage(it) }
                        }
                        return@launch
                    }
                    is PlatformQrPollResult.Authorized -> {
                        val account = resolveSavedAccount(status.auth)
                        accountSwitcher.onPlatformAccountLoggedIn(account, previousAccountId)
                        _qrState.value = PlatformQrState.Success(account)
                        onLoginSuccess(account)
                        return@launch
                    }
                }
            }
        }
    }

    // 发送短信验证码
    fun sendPhoneCaptcha(mobile: String) {
        val cleanMobile = mobile.trim()
        if (!isValidPhoneForPlatform(platform, cleanMobile)) {
            setPhoneError { invalidMobileMessage(it) }
            return
        }
        if (_captchaCountdownSec.value > 0) return

        phoneJob?.cancel()
        phoneErrorBuilder = null
        _phoneState.value = PlatformPhoneLoginState.SendingCaptcha
        phoneJob = viewModelScope.launch {
            val result = authProvider.sendPhoneCaptcha(cleanMobile)
            val err = result.exceptionOrNull()
            if (err != null) {
                AppLogger.w(TAG, "发送${platform.shortName}短信验证码失败", err)
                applyPhoneError(err) { sendCaptchaFailedRetryMessage(it) }
                return@launch
            }
            _phoneState.value = PlatformPhoneLoginState.CaptchaSent
            startCountdown()
        }
    }

    // 提交手机号和验证码登录
    fun loginByPhone(
        mobile: String,
        code: String,
        onLoginSuccess: (StoredAccount) -> Unit = {}
    ) {
        val cleanMobile = mobile.trim()
        val cleanCode = code.trim()
        if (!isValidPhoneForPlatform(platform, cleanMobile) || cleanCode.isBlank()) {
            setPhoneError { invalidMobileOrCodeMessage(it) }
            return
        }

        phoneJob?.cancel()
        phoneErrorBuilder = null
        _phoneState.value = PlatformPhoneLoginState.Submitting
        phoneJob = viewModelScope.launch {
            val previousAccountId = userPreferences.activeAccountOf(platform).first()?.accountId
            val result = authProvider.loginByPhone(cleanMobile, cleanCode)
            val err = result.exceptionOrNull()
            if (err != null) {
                AppLogger.w(TAG, "${platform.shortName}手机验证码登录失败", err)
                applyPhoneError(err) { phoneLoginFailedRetryMessage(it) }
                return@launch
            }
            val authResult = result.getOrThrow()
            val account = resolveSavedAccount(authResult)
            accountSwitcher.onPlatformAccountLoggedIn(account, previousAccountId)
            countdownJob?.cancel()
            countdownJob = null
            _captchaCountdownSec.value = 0
            _phoneState.value = PlatformPhoneLoginState.Success(account)
            onLoginSuccess(account)
        }
    }

    fun stopQrPolling() {
        qrStartJob?.cancel()
        qrStartJob = null
        pollJob?.cancel()
        pollJob = null
    }

    // 取消全部协程并复位全部状态，供关闭弹窗/退出登录页调用
    fun reset() {
        stopQrPolling()
        phoneJob?.cancel()
        phoneJob = null
        countdownJob?.cancel()
        countdownJob = null
        qrErrorBuilder = null
        phoneErrorBuilder = null
        _captchaCountdownSec.value = 0
        _qrState.value = PlatformQrState.Idle
        _phoneState.value = PlatformPhoneLoginState.Idle
    }

    fun resetPhoneState() {
        phoneJob?.cancel()
        phoneJob = null
        phoneErrorBuilder = null
        _phoneState.value = PlatformPhoneLoginState.Idle
    }

    private fun startCountdown() {
        countdownJob?.cancel()
        _captchaCountdownSec.value = CAPTCHA_COUNTDOWN_SECONDS
        countdownJob = viewModelScope.launch {
            for (sec in (CAPTCHA_COUNTDOWN_SECONDS - 1) downTo 0) {
                delay(1000L)
                _captchaCountdownSec.value = sec
            }
        }
    }

    private suspend fun resolveSavedAccount(authResult: PlatformAuthResult): StoredAccount {
        authResult.account?.let { return it }
        val active = userPreferences.activeAccountOf(platform).first()
        if (active != null && active.accountId == authResult.accountId) return active
        val fallback = StoredAccount(
            uid = authResult.accountId.rawId.toLongOrNull() ?: 0L,
            nickname = authResult.nickname,
            avatarUrl = authResult.avatarUrl,
            cookies = authResult.cookies,
            platform = platform,
            platformUid = authResult.accountId.rawId,
            credentials = authResult.credentials,
            vipLabel = authResult.vipLabel
        )
        userPreferences.upsertPlatformAccount(fallback, activate = true)
        return fallback
    }

    private fun qrRiskRetryMessage(auth: AuthUiStrings): String = when (platform) {
        MusicPlatform.QQ -> auth.qqQrRiskRetry
        else -> auth.kugouQrRiskRetry
    }

    private fun riskUseQrMessage(auth: AuthUiStrings): String = when (platform) {
        MusicPlatform.QQ -> auth.qqRiskUseQr
        else -> auth.kugouRiskUseQr
    }

    private fun qrLoginFailedRetryMessage(auth: AuthUiStrings): String = when (platform) {
        MusicPlatform.QQ -> auth.qqQrLoginFailedRetry
        else -> auth.kugouQrLoginFailedRetry
    }

    private fun sendCaptchaFailedRetryMessage(auth: AuthUiStrings): String = when (platform) {
        MusicPlatform.QQ -> auth.qqSendCaptchaFailedRetry
        else -> auth.kugouSendCaptchaFailedRetry
    }

    private fun applyPhoneError(err: Throwable, fallback: (AuthUiStrings) -> String) {
        when {
            err is QqPhoneAuthException -> when (err.reason) {
                QqPhoneAuthFailure.INVALID_PHONE -> setPhoneError { it.qqInvalidMobileError }
                QqPhoneAuthFailure.ACCOUNT_NOT_BOUND -> setPhoneError { it.qqAccountNotBoundError }
                QqPhoneAuthFailure.INVALID_SMS_CODE -> setPhoneError { it.qqInvalidSmsCodeError }
                QqPhoneAuthFailure.TOO_FREQUENT -> setPhoneError { it.qqTooFrequentError }
                QqPhoneAuthFailure.DEVICE_LIMIT -> setPhoneError { it.qqDeviceLimitError }
                QqPhoneAuthFailure.RISK_CONTROL -> setPhoneError(suggestQrFallback = true) { it.qqRiskUseQr }
                QqPhoneAuthFailure.VERIFICATION_CANCELLED -> setPhoneError { it.qqVerifyCancelled }
                QqPhoneAuthFailure.VERIFICATION_TIMEOUT -> setPhoneError { it.qqVerifyTimeout }
                QqPhoneAuthFailure.VERIFICATION_UNSUPPORTED ->
                    setPhoneError(suggestQrFallback = true) { it.qqVerifyUnsupported }
                QqPhoneAuthFailure.BROWSER_UNAVAILABLE ->
                    setPhoneError(suggestQrFallback = true) { it.qqVerifyBrowserNotFound }
                QqPhoneAuthFailure.VERIFICATION_FAILED -> setPhoneError { it.qqVerifyFailed }
            }
            isRiskError(err) -> setPhoneError(suggestQrFallback = true) { riskUseQrMessage(it) }
            else -> setPhoneError { formatFriendlyError(err, fallback(it), it) }
        }
    }

    private fun invalidMobileMessage(auth: AuthUiStrings): String = when (platform) {
        MusicPlatform.QQ -> auth.qqInvalidMobileError
        else -> auth.kugouInvalidMobileError
    }

    private fun invalidMobileOrCodeMessage(auth: AuthUiStrings): String = when (platform) {
        MusicPlatform.QQ -> auth.qqInvalidMobileOrCodeError
        else -> auth.kugouInvalidMobileOrCodeError
    }

    private fun phoneLoginFailedRetryMessage(auth: AuthUiStrings): String = when (platform) {
        MusicPlatform.QQ -> auth.qqPhoneLoginFailedRetry
        else -> auth.kugouPhoneLoginFailedRetry
    }

    private fun isRiskError(error: Throwable): Boolean =
        error is KugouRiskException || error is AppError.RiskControl

    private fun formatFriendlyError(error: Throwable, fallback: String, auth: AuthUiStrings): String = when (error) {
        is AppError.NetworkError -> auth.networkCheckAndRetry
        is AppError.BizError -> error.rawMsg?.takeIf { it.isNotBlank() } ?: fallback
        else -> error.message?.takeIf { it.isNotBlank() } ?: fallback
    }

    private fun generateQrMatrix(content: String): BitMatrix =
        MultiFormatWriter().encode(content, BarcodeFormat.QR_CODE, QR_SIZE_PX, QR_SIZE_PX)

    private fun decodeQrBase64(raw: String): ByteArray {
        val payload = raw.substringAfter("base64,", missingDelimiterValue = raw).trim()
        return Base64.getDecoder().decode(payload)
    }

    override fun onCleared() {
        reset()
        super.onCleared()
    }
}
