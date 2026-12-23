package com.lin0721.linmusic.desktop.platform

import com.lin0721.linmusic.core.i18n.AppI18n
import com.lin0721.linmusic.core.log.AppLogger
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger

private const val TAG = "DesktopWebViewLoginManager"
private const val LOG_EVERY_POLLS = 5
private const val NETEASE_DOMAIN = "163.com"
private const val LOGIN_URL = "https://music.163.com/m/login"
private const val MOBILE_USER_AGENT = "Mozilla/5.0 (Linux; Android 13; Pixel 7 Pro) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/112.0.0.0 Mobile Safari/537.36"

/**
 * 桌面端原生 WebView 登录管理器
 * 以独立 App 模式调起系统 Chromium 内核浏览器（Windows 上为 Edge）的小尺寸窗口，
 * 通过本地全局 CDP 协议监听 Storage.getCookies，检测到 MUSIC_U 后自动关闭并同步凭据。
 */
class DesktopWebViewLoginManager(
    private val browserLocator: BrowserLocator,
    private val onLoginSuccess: (String) -> Unit,
    private val onClosed: () -> Unit = {},
    private val onError: (String) -> Unit = {}
) {
    private val scope = CoroutineScope(Dispatchers.IO + Job())
    private val json = Json { ignoreUnknownKeys = true }
    private val isFinished = AtomicBoolean(false)
    private val pollCounter = AtomicInteger(0)
    private val cdpSession = ChromiumCdpSession(
        logTag = TAG,
        browserLocator = browserLocator,
        scope = scope,
        isFinished = { isFinished.get() }
    )

    fun start(): Boolean {
        val d = AppI18n.current.desktop
        val failure = cdpSession.start(
            config = ChromiumCdpConfig(
                appUrl = LOGIN_URL,
                windowSize = "520,800",
                tempDirPrefix = "melodia_login_",
                userAgent = MOBILE_USER_AGENT,
                target = ChromiumCdpTarget.BROWSER
            ),
            callbacks = ChromiumCdpCallbacks(
                onOpen = { session ->
                    AppLogger.i(TAG, "CDP 全局通道已连接，开始轮询登录凭据")
                    scope.launch {
                        while (isActive && !isFinished.get()) {
                            session.sendCommand("Storage.getCookies")
                            delay(1200)
                        }
                    }
                },
                onMessage = { session, text -> handleCdpMessage(session, text) },
                onTimeout = {
                    AppLogger.e(TAG, "未能连接至登录窗口通信通道")
                    if (!isFinished.get()) {
                        onError(AppI18n.current.desktop.webLoginCommTimeout)
                    }
                },
                onClosed = { handleWindowClosed() },
                onFailure = { t ->
                    AppLogger.w(TAG, "CDP 通信连接中断: ${t::class.simpleName} ${t.message}")
                    handleWindowClosed()
                }
            )
        )
        if (failure == null) {
            AppLogger.i(TAG, "已启动原生独立登录窗口，端口: ${cdpSession.debugPort}")
            return true
        }
        when (failure) {
            ChromiumLaunchFailure.BrowserNotFound -> {
                val err = d.webLoginBrowserNotFound
                AppLogger.e(TAG, err)
                onError(err)
            }
            is ChromiumLaunchFailure.PortAllocFailed -> {
                val err = d.webLoginPortAllocFailed
                AppLogger.e(TAG, err, failure.cause)
                onError(err)
            }
            is ChromiumLaunchFailure.TempDirFailed -> {
                val err = d.webLoginTempDirFailed
                AppLogger.e(TAG, err, failure.cause)
                onError(err)
            }
            is ChromiumLaunchFailure.ProcessStartFailed -> {
                AppLogger.e(TAG, "启动 Edge 独立窗口失败", failure.cause)
                onError(d.webLoginLaunchFailed(failure.cause.message.orEmpty()))
            }
        }
        return false
    }

    fun cancel() {
        if (isFinished.compareAndSet(false, true)) {
            AppLogger.i(TAG, "用户取消或关闭登录弹窗，销毁登录窗口与临时数据")
            cdpSession.cleanUp()
            onClosed()
        }
    }

    private fun handleWindowClosed() {
        if (isFinished.compareAndSet(false, true)) {
            AppLogger.i(TAG, "登录窗口已关闭")
            cdpSession.cleanUp()
            onClosed()
        }
    }

    private fun handleCdpMessage(session: ChromiumCdpSession, text: String) {
        if (isFinished.get()) return
        try {
            val root = json.parseToJsonElement(text).jsonObject
            root["error"]?.let {
                AppLogger.w(TAG, "CDP 命令返回错误: $it")
                return
            }
            val result = root["result"]?.jsonObject ?: return
            val cookiesArray = result["cookies"]?.jsonArray ?: return
            val cookieMap = neteaseCookiesOf(cookiesArray)
            if (pollCounter.incrementAndGet() % LOG_EVERY_POLLS == 1) {
                AppLogger.i(TAG, "已读取 ${cookiesArray.size} 个 Cookie，网易域名 ${cookieMap.size} 个：${cookieMap.keys.joinToString()}")
            }

            if (cookieMap.containsKey("MUSIC_U")) {
                if (isFinished.compareAndSet(false, true)) {
                    val cookieStr = cookieMap.entries.joinToString("; ") { "${it.key}=${it.value}" }
                    AppLogger.i(TAG, "成功拦截到 MUSIC_U 登录凭据")
                    session.sendBrowserClose()
                    onLoginSuccess(cookieStr)
                    cdpSession.cleanUp()
                }
            }
        } catch (e: Exception) {
            AppLogger.w(TAG, "解析 CDP 消息失败", e)
        }
    }
}

// 只取网易域名的 Cookie：浏览器里还可能有 Edge 自身或第三方域名的条目，混进请求头没有意义；
// 按域名后缀匹配时要求以点分隔，避免 xx163.com 这类域名混入
internal fun neteaseCookiesOf(cookies: JsonArray): LinkedHashMap<String, String> {
    val result = LinkedHashMap<String, String>()
    for (element in cookies) {
        val obj = element as? JsonObject ?: continue
        val domain = (obj["domain"] as? JsonPrimitive)?.contentOrNull?.trimStart('.').orEmpty()
        if (domain != NETEASE_DOMAIN && !domain.endsWith(".$NETEASE_DOMAIN")) continue
        val name = (obj["name"] as? JsonPrimitive)?.contentOrNull?.takeIf { it.isNotBlank() } ?: continue
        val value = (obj["value"] as? JsonPrimitive)?.contentOrNull ?: continue
        result[name] = value
    }
    return result
}
