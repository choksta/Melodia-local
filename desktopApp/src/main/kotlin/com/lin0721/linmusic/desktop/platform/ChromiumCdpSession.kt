package com.lin0721.linmusic.desktop.platform

import com.lin0721.linmusic.core.log.AppLogger
import com.lin0721.linmusic.desktop.app.DesktopPaths
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import okhttp3.WebSocket
import okhttp3.WebSocketListener
import java.io.File
import java.net.ServerSocket
import java.nio.file.Files
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger

internal enum class ChromiumCdpTarget {
    BROWSER,
    FIRST_PAGE
}

internal sealed interface ChromiumLaunchFailure {
    data object BrowserNotFound : ChromiumLaunchFailure
    data class PortAllocFailed(val cause: Throwable) : ChromiumLaunchFailure
    data class TempDirFailed(val cause: Throwable) : ChromiumLaunchFailure
    data class ProcessStartFailed(val cause: Throwable) : ChromiumLaunchFailure
}

internal data class ChromiumCdpConfig(
    val appUrl: String,
    val windowSize: String,
    val tempDirPrefix: String,
    val userAgent: String? = null,
    val target: ChromiumCdpTarget = ChromiumCdpTarget.BROWSER
)

internal data class ChromiumCdpCallbacks(
    val onOpen: (ChromiumCdpSession) -> Unit,
    val onMessage: (ChromiumCdpSession, String) -> Unit,
    val onTimeout: () -> Unit,
    val onClosed: () -> Unit,
    val onFailure: (Throwable) -> Unit
)

// 桌面端 Chromium 独立窗口与 CDP 连接基础设施，供网页登录与安全验证共用
internal class ChromiumCdpSession(
    private val logTag: String,
    private val browserLocator: BrowserLocator,
    private val scope: CoroutineScope,
    private val isFinished: () -> Boolean
) {
    private val json = Json { ignoreUnknownKeys = true }
    private val httpClient = OkHttpClient.Builder()
        .connectTimeout(5, TimeUnit.SECONDS)
        .readTimeout(10, TimeUnit.SECONDS)
        .build()

    private var process: Process? = null
    private var tempUserDataDir: File? = null
    private var webSocket: WebSocket? = null
    private val messageIdCounter = AtomicInteger(1)

    @Volatile
    var debugPort: Int? = null
        private set

    fun start(
        config: ChromiumCdpConfig,
        callbacks: ChromiumCdpCallbacks
    ): ChromiumLaunchFailure? {
        val browserExe = browserLocator.findChromiumBrowser()
            ?: return ChromiumLaunchFailure.BrowserNotFound

        val port = try {
            allocateAvailablePort()
        } catch (e: Exception) {
            return ChromiumLaunchFailure.PortAllocFailed(e)
        }
        debugPort = port

        val tempDir = try {
            createTempProfileDir(config.tempDirPrefix)
        } catch (e: Exception) {
            return ChromiumLaunchFailure.TempDirFailed(e)
        }
        tempUserDataDir = tempDir

        val command = buildList {
            add(browserExe.absolutePath)
            add("--app=${config.appUrl}")
            add("--user-data-dir=${tempDir.absolutePath}")
            add("--remote-debugging-port=$port")
            add("--window-size=${config.windowSize}")
            config.userAgent?.takeIf { it.isNotBlank() }?.let { add("--user-agent=$it") }
            add("--disable-extensions")
            add("--no-first-run")
            add("--no-default-browser-check")
        }

        return try {
            // 丢弃子进程输出，防止缓冲区写满导致浏览器卡死
            process = ProcessBuilder(command)
                .redirectOutput(ProcessBuilder.Redirect.DISCARD)
                .redirectError(ProcessBuilder.Redirect.DISCARD)
                .start()
            scope.launch {
                pollAndConnectCdp(port, config.target, callbacks)
            }
            null
        } catch (e: Exception) {
            cleanUp()
            ChromiumLaunchFailure.ProcessStartFailed(e)
        }
    }

    fun sendCommand(method: String, params: JsonObject? = null): Int {
        val id = messageIdCounter.getAndIncrement()
        val payload = buildJsonObject {
            put("id", id)
            put("method", method)
            if (params != null) {
                put("params", params)
            }
        }.toString()
        webSocket?.send(payload)
        return id
    }

    fun sendBrowserClose() {
        try {
            webSocket?.send("""{"id":9999,"method":"Browser.close"}""")
        } catch (e: Exception) {
            AppLogger.w(logTag, "发送 Browser.close 指令异常", e)
        }
    }

    fun cleanUp() {
        try {
            webSocket?.close(1000, "Done")
        } catch (e: Exception) {
            AppLogger.w(logTag, "关闭 WebSocket 异常", e)
        }
        webSocket = null

        process?.let { p ->
            try {
                if (p.isAlive) {
                    p.destroyForcibly()
                }
            } catch (e: Exception) {
                AppLogger.w(logTag, "终止浏览器进程异常", e)
            }
        }
        process = null

        tempUserDataDir?.let { dir ->
            scope.launch {
                delay(1200)
                deleteDirectoryRecursively(dir)
            }
        }
        tempUserDataDir = null
    }

    private suspend fun pollAndConnectCdp(
        port: Int,
        target: ChromiumCdpTarget,
        callbacks: ChromiumCdpCallbacks
    ) {
        var wsUrl: String? = null
        for (i in 0 until 60) {
            if (!scope.isActive || isFinished()) return
            delay(500)
            wsUrl = when (target) {
                ChromiumCdpTarget.BROWSER -> fetchBrowserWebSocketUrl(port)
                ChromiumCdpTarget.FIRST_PAGE -> fetchFirstPageWebSocketUrl(port)
            }
            if (wsUrl != null) break
        }

        if (wsUrl == null) {
            if (!isFinished()) {
                callbacks.onTimeout()
            }
            return
        }

        connectWebSocket(wsUrl, port, callbacks)
    }

    private fun fetchBrowserWebSocketUrl(port: Int): String? {
        val request = Request.Builder()
            .url("http://127.0.0.1:$port/json/version")
            .build()
        return try {
            httpClient.newCall(request).execute().use { response ->
                if (!response.isSuccessful) return null
                val bodyStr = response.body?.string().orEmpty()
                val obj = json.parseToJsonElement(bodyStr).jsonObject
                obj["webSocketDebuggerUrl"]?.jsonPrimitive?.contentOrNull
            }
        } catch (_: Exception) {
            null
        }
    }

    private fun fetchFirstPageWebSocketUrl(port: Int): String? {
        val request = Request.Builder()
            .url("http://127.0.0.1:$port/json/list")
            .build()
        return try {
            httpClient.newCall(request).execute().use { response ->
                if (!response.isSuccessful) return null
                val bodyStr = response.body?.string().orEmpty()
                val targets = json.parseToJsonElement(bodyStr).jsonArray
                targets.firstOrNull { element ->
                    val obj = element as? JsonObject ?: return@firstOrNull false
                    obj["type"]?.jsonPrimitive?.contentOrNull == "page" &&
                        !obj["webSocketDebuggerUrl"]?.jsonPrimitive?.contentOrNull.isNullOrBlank()
                }?.let { (it as JsonObject)["webSocketDebuggerUrl"]?.jsonPrimitive?.contentOrNull }
            }
        } catch (_: Exception) {
            null
        }
    }

    private fun connectWebSocket(
        wsUrl: String,
        port: Int,
        callbacks: ChromiumCdpCallbacks
    ) {
        val request = Request.Builder().url(wsUrl).build()
        val ws = httpClient.newWebSocket(request, object : WebSocketListener() {
            override fun onOpen(webSocket: WebSocket, response: Response) {
                callbacks.onOpen(this@ChromiumCdpSession)
            }

            override fun onMessage(webSocket: WebSocket, text: String) {
                callbacks.onMessage(this@ChromiumCdpSession, text)
            }

            override fun onClosing(webSocket: WebSocket, code: Int, reason: String) {
                callbacks.onClosed()
            }

            override fun onClosed(webSocket: WebSocket, code: Int, reason: String) {
                callbacks.onClosed()
            }

            override fun onFailure(webSocket: WebSocket, t: Throwable, response: Response?) {
                callbacks.onFailure(t)
            }
        })
        webSocket = ws

        scope.launch {
            delay(3000)
            var failCount = 0
            while (isActive && !isFinished()) {
                delay(2000)
                if (!isPortAlive(port)) {
                    failCount++
                    if (failCount >= 2) {
                        callbacks.onClosed()
                        break
                    }
                } else {
                    failCount = 0
                }
            }
        }
    }

    private fun isPortAlive(port: Int): Boolean {
        val request = Request.Builder()
            .url("http://127.0.0.1:$port/json/version")
            .build()
        return try {
            httpClient.newCall(request).execute().use { it.isSuccessful }
        } catch (_: Exception) {
            false
        }
    }

    private fun deleteDirectoryRecursively(dir: File) {
        try {
            if (dir.exists()) {
                dir.walkBottomUp().forEach { it.delete() }
            }
        } catch (e: Exception) {
            AppLogger.w(logTag, "清理临时用户目录失败: ${dir.absolutePath}", e)
        }
    }

    private fun allocateAvailablePort(): Int =
        ServerSocket(0).use { it.localPort }

    // Linux 上 Snap/Flatpak 浏览器可能无法访问 /tmp，改用 XDG_CACHE_HOME 下的应用缓存目录
    private fun createTempProfileDir(prefix: String): File {
        val isLinux = System.getProperty("os.name").orEmpty().startsWith("Linux", ignoreCase = true)
        return if (isLinux) {
            val baseDir = DesktopPaths.defaultCacheRoot.apply { mkdirs() }
            Files.createTempDirectory(baseDir.toPath(), prefix).toFile()
        } else {
            Files.createTempDirectory(prefix).toFile()
        }
    }
}
