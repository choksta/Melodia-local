package com.lin0721.linmusic.desktop.platform

import com.lin0721.linmusic.core.captcha.CAPTCHA_ERROR_NO_BROWSER
import com.lin0721.linmusic.core.captcha.PlatformCaptchaBroker
import com.lin0721.linmusic.core.captcha.PlatformCaptchaRequest
import com.lin0721.linmusic.core.kugou.KUGOU_CAPTCHA_BRIDGE_NAME
import com.lin0721.linmusic.core.kugou.buildKugouCaptchaHtml
import com.lin0721.linmusic.core.log.AppLogger
import com.lin0721.linmusic.core.qq.buildQqWebVerificationScript
import com.lin0721.linmusic.core.qq.isAllowedQqVerificationUrl
import com.sun.net.httpserver.HttpServer
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import java.net.InetSocketAddress
import java.util.concurrent.atomic.AtomicBoolean

private const val TAG = "DesktopPlatformCaptchaManager"
private const val CAPTCHA_BINDING_NAME = "melodiaCaptchaCallback"
private const val CAPTCHA_PATH = "/captcha"

internal sealed interface PlatformCaptchaBridgeEvent {
    data class SliderVerified(val ticket: String, val randstr: String) : PlatformCaptchaBridgeEvent
    data object WebPassed : PlatformCaptchaBridgeEvent
    data object Cancelled : PlatformCaptchaBridgeEvent
    data class Error(val message: String) : PlatformCaptchaBridgeEvent
}

internal interface DesktopCaptchaSession {
    fun start(): Boolean
    fun cancel()
}

// 桌面端通用安全验证管理器：支持腾讯滑块（本地回环 HTML）与网页验证（直连受限 URL）
class DesktopPlatformCaptchaManager(
    private val browserLocator: BrowserLocator,
    private val request: PlatformCaptchaRequest,
    private val title: String = "",
    private val onSliderVerified: (ticket: String, randstr: String) -> Unit = { _, _ -> },
    private val onWebPassed: () -> Unit = {},
    private val onCancel: () -> Unit = {},
    private val onError: (String) -> Unit = {}
) : DesktopCaptchaSession {
    private val scope = CoroutineScope(Dispatchers.IO + SupervisorJob())
    private val isFinished = AtomicBoolean(false)
    private var localServer: HttpServer? = null
    private val cdpSession = ChromiumCdpSession(
        logTag = TAG,
        browserLocator = browserLocator,
        scope = scope,
        isFinished = { isFinished.get() }
    )

    override fun start(): Boolean = when (request) {
        is PlatformCaptchaRequest.TencentSlider -> startTencentSlider(request)
        is PlatformCaptchaRequest.WebVerification -> startWebVerification(request)
    }

    private fun startTencentSlider(slider: PlatformCaptchaRequest.TencentSlider): Boolean {
        val htmlBytes = buildKugouCaptchaHtml(slider.txAppId, title).toByteArray(Charsets.UTF_8)
        val server = try {
            startLocalHtmlServer(htmlBytes)
        } catch (e: Exception) {
            AppLogger.e(TAG, "启动本地验证页面服务失败", e)
            onError("本地验证页面服务启动失败")
            return false
        }
        localServer = server
        val captchaUrl = "http://127.0.0.1:${server.address.port}$CAPTCHA_PATH"

        // 先打开空白页，等 CDP 绑定与预注入脚本就绪后再导航，避免 onload 早于桥接注入
        val failure = cdpSession.start(
            config = ChromiumCdpConfig(
                appUrl = "about:blank",
                windowSize = "480,520",
                tempDirPrefix = "melodia_kugou_captcha_",
                target = ChromiumCdpTarget.FIRST_PAGE
            ),
            callbacks = createCdpCallbacks(
                targetUrl = captchaUrl,
                bridgeScript = buildCdpBridgeScript(),
                restrictMainFrameToQq = false
            )
        )
        if (failure == null) {
            AppLogger.i(TAG, "已启动滑块安全验证窗口，端口: ${cdpSession.debugPort}")
            return true
        }
        stopLocalServer()
        handleLaunchFailure(failure, isWebVerify = false)
        return false
    }

    private fun startWebVerification(webVerify: PlatformCaptchaRequest.WebVerification): Boolean {
        if (!isAllowedQqVerificationUrl(webVerify.url)) {
            onError("验证链接不合法")
            return false
        }
        val script = buildCdpBridgeScript() + "\n" + buildQqWebVerificationScript(KUGOU_CAPTCHA_BRIDGE_NAME)
        val failure = cdpSession.start(
            config = ChromiumCdpConfig(
                appUrl = "about:blank",
                windowSize = "480,720",
                tempDirPrefix = "melodia_qq_verify_",
                target = ChromiumCdpTarget.FIRST_PAGE
            ),
            callbacks = createCdpCallbacks(
                targetUrl = webVerify.url,
                bridgeScript = script,
                restrictMainFrameToQq = true
            )
        )
        if (failure == null) {
            AppLogger.i(TAG, "已启动网页安全验证窗口，端口: ${cdpSession.debugPort}")
            return true
        }
        handleLaunchFailure(failure, isWebVerify = true)
        return false
    }

    private fun createCdpCallbacks(
        targetUrl: String,
        bridgeScript: String,
        restrictMainFrameToQq: Boolean
    ): ChromiumCdpCallbacks = ChromiumCdpCallbacks(
        onOpen = { session ->
            session.sendCommand("Page.enable")
            session.sendCommand("Runtime.enable")
            session.sendCommand(
                "Runtime.addBinding",
                buildJsonObject { put("name", CAPTCHA_BINDING_NAME) }
            )
            session.sendCommand(
                "Page.addScriptToEvaluateOnNewDocument",
                buildJsonObject { put("source", bridgeScript) }
            )
            session.sendCommand(
                "Page.navigate",
                buildJsonObject { put("url", targetUrl) }
            )
        },
        onMessage = { session, text ->
            handleCdpMessage(session, text, restrictMainFrameToQq = restrictMainFrameToQq)
        },
        onTimeout = {
            AppLogger.e(TAG, "未能连接至验证窗口通信通道")
            finishWithError("验证窗口通信超时")
        },
        onClosed = { finishWithCancel() },
        onFailure = { t ->
            AppLogger.w(TAG, "CDP 通信中断: ${t::class.simpleName} ${t.message}")
            finishWithCancel()
        }
    )

    private fun handleLaunchFailure(failure: ChromiumLaunchFailure, isWebVerify: Boolean) {
        val logMessage = when (failure) {
            ChromiumLaunchFailure.BrowserNotFound -> "未找到 Chromium 内核浏览器"
            is ChromiumLaunchFailure.PortAllocFailed -> "分配调试端口失败: ${failure.cause.message}"
            is ChromiumLaunchFailure.TempDirFailed -> "创建临时目录失败: ${failure.cause.message}"
            is ChromiumLaunchFailure.ProcessStartFailed -> "启动浏览器失败: ${failure.cause.message}"
        }
        AppLogger.e(TAG, logMessage)
        val callbackMessage = if (isWebVerify && failure is ChromiumLaunchFailure.BrowserNotFound) {
            CAPTCHA_ERROR_NO_BROWSER
        } else {
            logMessage
        }
        onError(callbackMessage)
    }

    override fun cancel() {
        finishWithCancel()
    }

    private fun handleCdpMessage(
        session: ChromiumCdpSession,
        text: String,
        restrictMainFrameToQq: Boolean
    ) {
        if (isFinished.get()) return
        if (restrictMainFrameToQq && isDisallowedMainFrameNavigation(text)) {
            if (isFinished.compareAndSet(false, true)) {
                session.sendBrowserClose()
                cleanUp()
                onError("验证页面跳转异常")
            }
            return
        }
        val event = parsePlatformCaptchaCdpMessage(text) ?: return
        when (event) {
            is PlatformCaptchaBridgeEvent.SliderVerified -> {
                if (isFinished.compareAndSet(false, true)) {
                    session.sendBrowserClose()
                    cleanUp()
                    onSliderVerified(event.ticket, event.randstr)
                }
            }
            PlatformCaptchaBridgeEvent.WebPassed -> {
                if (isFinished.compareAndSet(false, true)) {
                    session.sendBrowserClose()
                    cleanUp()
                    onWebPassed()
                }
            }
            PlatformCaptchaBridgeEvent.Cancelled -> {
                if (isFinished.compareAndSet(false, true)) {
                    session.sendBrowserClose()
                    cleanUp()
                    onCancel()
                }
            }
            is PlatformCaptchaBridgeEvent.Error -> {
                if (isFinished.compareAndSet(false, true)) {
                    session.sendBrowserClose()
                    cleanUp()
                    onError(event.message)
                }
            }
        }
    }

    private fun finishWithCancel() {
        if (isFinished.compareAndSet(false, true)) {
            cleanUp()
            onCancel()
        }
    }

    private fun finishWithError(message: String) {
        if (isFinished.compareAndSet(false, true)) {
            cleanUp()
            onError(message)
        }
    }

    private fun cleanUp() {
        stopLocalServer()
        // 不取消 scope：临时目录的延时删除运行在其上
        cdpSession.cleanUp()
    }

    private fun stopLocalServer() {
        try {
            localServer?.stop(0)
        } catch (e: Exception) {
            AppLogger.w(TAG, "关闭本地验证页面服务异常", e)
        }
        localServer = null
    }

    private fun startLocalHtmlServer(htmlBytes: ByteArray): HttpServer {
        val server = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0)
        server.createContext(CAPTCHA_PATH) { exchange ->
            exchange.responseHeaders.set("Content-Type", "text/html; charset=utf-8")
            exchange.responseHeaders.set("Cache-Control", "no-store")
            exchange.sendResponseHeaders(200, htmlBytes.size.toLong())
            exchange.responseBody.use { it.write(htmlBytes) }
        }
        server.start()
        return server
    }
}

// 桌面端验证请求宿主：保证同一时刻只开一个窗口，超时或等待方取消后自动关窗清理
internal class DesktopPlatformCaptchaHost(
    private val broker: PlatformCaptchaBroker,
    private val timeoutMs: Long = PlatformCaptchaBroker.DEFAULT_TIMEOUT_MS,
    private val sessionFactory: (
        request: PlatformCaptchaRequest,
        onSliderVerified: (ticket: String, randstr: String) -> Unit,
        onWebPassed: () -> Unit,
        onCancel: () -> Unit,
        onError: (String) -> Unit
    ) -> DesktopCaptchaSession
) {
    private val scope = CoroutineScope(Dispatchers.IO + SupervisorJob())
    private val lock = Any()
    private var collectJob: Job? = null
    private var dismissJob: Job? = null
    private var activeRequestId: Long? = null
    private var activeSession: DesktopCaptchaSession? = null
    private var timeoutJob: Job? = null

    fun start() {
        synchronized(lock) {
            if (collectJob != null) return
            collectJob = scope.launch {
                broker.requests.collect { request ->
                    handleRequest(request)
                }
            }
            dismissJob = scope.launch {
                broker.dismissEvents.collect { dismissedId ->
                    dismissIfActive(dismissedId)
                }
            }
        }
    }

    fun dispose() {
        val sessionToClose: DesktopCaptchaSession?
        synchronized(lock) {
            collectJob?.cancel()
            collectJob = null
            dismissJob?.cancel()
            dismissJob = null
            timeoutJob?.cancel()
            timeoutJob = null
            sessionToClose = activeSession
            activeSession = null
            activeRequestId = null
        }
        sessionToClose?.cancel()
        scope.cancel()
    }

    private fun handleRequest(request: PlatformCaptchaRequest) {
        val previous = synchronized(lock) {
            val old = activeSession
            timeoutJob?.cancel()
            timeoutJob = null
            activeSession = null
            activeRequestId = null
            old
        }
        previous?.cancel()

        val session = sessionFactory(
            request,
            { ticket, randstr ->
                if (clearIfActive(request.id)) {
                    broker.submitVerified(request.id, ticket, randstr)
                }
            },
            {
                if (clearIfActive(request.id)) {
                    broker.submitWebPassed(request.id)
                }
            },
            {
                if (clearIfActive(request.id)) {
                    broker.cancel(request.id)
                }
            },
            { message ->
                if (clearIfActive(request.id)) {
                    broker.fail(request.id, message)
                }
            }
        )

        synchronized(lock) {
            activeRequestId = request.id
            activeSession = session
            timeoutJob = scope.launch {
                delay(timeoutMs)
                dismissIfActive(request.id)
            }
        }

        val started = runCatching { session.start() }.getOrElse { error ->
            AppLogger.e(TAG, "启动验证会话异常", error)
            if (clearIfActive(request.id)) {
                broker.fail(request.id, error.message.orEmpty())
            }
            true
        }
        if (!started) {
            clearIfActive(request.id)
        }
    }

    private fun dismissIfActive(requestId: Long) {
        val target = synchronized(lock) {
            if (activeRequestId == requestId) {
                val session = activeSession
                activeSession = null
                activeRequestId = null
                timeoutJob?.cancel()
                timeoutJob = null
                session
            } else {
                null
            }
        }
        target?.cancel()
    }

    private fun clearIfActive(requestId: Long): Boolean = synchronized(lock) {
        if (activeRequestId != requestId) return false
        timeoutJob?.cancel()
        timeoutJob = null
        activeSession = null
        activeRequestId = null
        true
    }
}

private val captchaCdpJson = Json { ignoreUnknownKeys = true }

internal fun buildCdpBridgeScript(): String = """
    window.$KUGOU_CAPTCHA_BRIDGE_NAME = {
      onSuccess: function(ticket, randstr) {
        window.$CAPTCHA_BINDING_NAME(JSON.stringify({
          type: 'success',
          ticket: String(ticket || ''),
          randstr: String(randstr || '')
        }));
      },
      onPassed: function() {
        window.$CAPTCHA_BINDING_NAME(JSON.stringify({ type: 'web_passed' }));
      },
      onCancel: function() {
        window.$CAPTCHA_BINDING_NAME(JSON.stringify({ type: 'cancel' }));
      },
      onError: function(message) {
        window.$CAPTCHA_BINDING_NAME(JSON.stringify({
          type: 'error',
          message: String(message || '')
        }));
      }
    };
""".trimIndent()

internal fun isDisallowedMainFrameNavigation(rawMessage: String): Boolean {
    val root = runCatching { captchaCdpJson.parseToJsonElement(rawMessage).jsonObject }.getOrNull()
        ?: return false
    if (root["method"]?.jsonPrimitive?.contentOrNull != "Page.frameNavigated") {
        return false
    }
    val frame = root["params"]?.jsonObject?.get("frame") as? JsonObject ?: return false
    val parentId = frame["parentId"]?.jsonPrimitive?.contentOrNull
    if (!parentId.isNullOrBlank()) return false
    val url = frame["url"]?.jsonPrimitive?.contentOrNull.orEmpty()
    if (url.isBlank() || url == "about:blank") return false
    return !isAllowedQqVerificationUrl(url)
}

internal fun parsePlatformCaptchaCdpMessage(rawMessage: String): PlatformCaptchaBridgeEvent? {
    val root = runCatching { captchaCdpJson.parseToJsonElement(rawMessage).jsonObject }.getOrNull()
        ?: return null
    if (root["method"]?.jsonPrimitive?.contentOrNull != "Runtime.bindingCalled") {
        return null
    }
    val params = root["params"] as? JsonObject ?: return null
    if (params["name"]?.jsonPrimitive?.contentOrNull != CAPTCHA_BINDING_NAME) {
        return null
    }
    val payload = params["payload"]?.jsonPrimitive?.contentOrNull ?: return null
    return parsePlatformCaptchaBindingPayload(payload)
}

internal fun parsePlatformCaptchaBindingPayload(payload: String): PlatformCaptchaBridgeEvent? {
    val obj = runCatching { captchaCdpJson.parseToJsonElement(payload).jsonObject }.getOrNull()
        ?: return null
    return when (obj["type"]?.jsonPrimitive?.contentOrNull) {
        "success" -> {
            val ticket = obj["ticket"]?.jsonPrimitive?.contentOrNull.orEmpty()
            val randstr = obj["randstr"]?.jsonPrimitive?.contentOrNull.orEmpty()
            if (ticket.isNotBlank() && randstr.isNotBlank()) {
                PlatformCaptchaBridgeEvent.SliderVerified(ticket, randstr)
            } else {
                PlatformCaptchaBridgeEvent.Error("验证码票据为空")
            }
        }
        "web_passed" -> PlatformCaptchaBridgeEvent.WebPassed
        "cancel" -> PlatformCaptchaBridgeEvent.Cancelled
        "error" -> PlatformCaptchaBridgeEvent.Error(
            obj["message"]?.jsonPrimitive?.contentOrNull.orEmpty().ifBlank { "验证码加载失败" }
        )
        else -> null
    }
}
