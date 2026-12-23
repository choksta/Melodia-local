package com.lin0721.linmusic.desktop.player.decrypt

import com.lin0721.linmusic.core.decrypt.DecryptSession
import com.lin0721.linmusic.core.decrypt.EncryptedAudioDecryptor
import com.lin0721.linmusic.core.log.AppLogger
import com.lin0721.linmusic.core.qq.QqConfig
import com.lin0721.linmusic.core.source.SourceHttpClient
import com.sun.net.httpserver.HttpExchange
import com.sun.net.httpserver.HttpServer
import okhttp3.Call
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.Closeable
import java.io.IOException
import java.net.InetSocketAddress
import java.security.SecureRandom
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit

private const val TAG = "LocalDecryptProxy"
private const val STREAM_BUFFER_SIZE = 64 * 1024
private const val TOKEN_BYTE_LENGTH = 16
private val RANGE_REGEX = Regex("""^bytes=(\d*)-(\d*)$""")

data class RegisteredProxyTrack(val token: String, val proxyUrl: String)

private data class ByteRange(val start: Long, val end: Long, val isPartial: Boolean)

private sealed interface RangeParseResult {
    data object Full : RangeParseResult
    data class Single(val start: Long, val end: Long) : RangeParseResult
    data object Unsatisfiable : RangeParseResult
}

private class ProxyEntry(
    val url: String,
    val session: DecryptSession,
    val audioLength: Long,
    val mimeType: String?
) {
    val activeCalls: MutableSet<Call> = ConcurrentHashMap.newKeySet()

    fun dispose() {
        activeCalls.forEach { runCatching { it.cancel() } }
        activeCalls.clear()
        runCatching { session.close() }
    }
}

// 仅监听 127.0.0.1 随机端口的解密中转：按 Range 从 CDN 拉密文，流式按绝对偏移解密写回
class LocalDecryptProxy(
    private val decryptor: EncryptedAudioDecryptor,
    httpClient: OkHttpClient = defaultHttpClient()
) : Closeable {

    companion object {
        private fun defaultHttpClient(): OkHttpClient =
            SourceHttpClient.client.newBuilder()
                .connectTimeout(15, TimeUnit.SECONDS)
                .readTimeout(30, TimeUnit.SECONDS)
                .build()

        internal fun guessMimeType(url: String): String? {
            val ext = url.substringBefore('?').substringBefore('#').substringAfterLast('.', "").lowercase()
            return when (ext) {
                "mflac", "flac" -> "audio/flac"
                "mgg", "ogg" -> "audio/ogg"
                else -> null
            }
        }
    }

    private val client = httpClient
    private val random = SecureRandom()
    private val entries = ConcurrentHashMap<String, ProxyEntry>()
    private val serverLock = Any()

    @Volatile
    private var server: HttpServer? = null

    @Volatile
    private var executor: ExecutorService? = null

    @Volatile
    private var closed = false

    val port: Int
        get() = server?.address?.port ?: -1

    fun isProxyUrl(url: String?): Boolean {
        val currentPort = port
        if (currentPort <= 0 || url.isNullOrBlank()) return false
        return url.startsWith("http://127.0.0.1:$currentPort/")
    }

    fun register(url: String, ekey: String, audioLength: Long, mimeType: String? = guessMimeType(url)): RegisteredProxyTrack? {
        if (closed || url.isBlank() || ekey.isEmpty() || audioLength <= 0L) return null
        val session = decryptor.open(ekey) ?: return null
        val activeServer = ensureStarted()
        if (activeServer == null) {
            runCatching { session.close() }
            return null
        }
        val token = generateToken()
        entries[token] = ProxyEntry(url = url, session = session, audioLength = audioLength, mimeType = mimeType)
        return RegisteredProxyTrack(
            token = token,
            proxyUrl = "http://127.0.0.1:${activeServer.address.port}/$token"
        )
    }

    fun unregister(token: String?) {
        if (token.isNullOrEmpty()) return
        entries.remove(token)?.dispose()
    }

    fun clear() {
        val snapshot = entries.keys.toList()
        snapshot.forEach { unregister(it) }
    }

    override fun close() {
        synchronized(serverLock) {
            if (closed) return
            closed = true
            clear()
            runCatching { server?.stop(0) }
            server = null
            executor?.shutdownNow()
            executor = null
        }
    }

    private fun ensureStarted(): HttpServer? = synchronized(serverLock) {
        if (closed) return null
        server?.let { return it }
        try {
            val httpServer = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0)
            val pool = Executors.newCachedThreadPool { runnable ->
                Thread(runnable, "melodia-decrypt-proxy").apply { isDaemon = true }
            }
            httpServer.executor = pool
            httpServer.createContext("/") { exchange -> handleExchange(exchange) }
            httpServer.start()
            executor = pool
            server = httpServer
            httpServer
        } catch (e: IOException) {
            AppLogger.e(TAG, "启动本地解密中转失败", e)
            null
        }
    }

    private fun handleExchange(exchange: HttpExchange) {
        exchange.use { ex ->
            val method = ex.requestMethod.uppercase()
            if (method != "GET" && method != "HEAD") {
                sendEmptyResponse(ex, 405)
                return
            }

            val token = ex.requestURI?.rawPath?.trimStart('/').orEmpty()
            val entry = if (token.isEmpty() || '/' in token) null else entries[token]
            if (entry == null) {
                sendEmptyResponse(ex, 404)
                return
            }

            val range = when (val parsed = parseRange(ex.requestHeaders.getFirst("Range"), entry.audioLength)) {
                RangeParseResult.Full -> ByteRange(0L, entry.audioLength - 1, isPartial = false)
                is RangeParseResult.Single -> ByteRange(parsed.start, parsed.end, isPartial = true)
                RangeParseResult.Unsatisfiable -> {
                    ex.responseHeaders.set("Accept-Ranges", "bytes")
                    ex.responseHeaders.set("Content-Range", "bytes */${entry.audioLength}")
                    sendEmptyResponse(ex, 416)
                    return
                }
            }

            val contentLength = range.end - range.start + 1
            ex.responseHeaders.set("Accept-Ranges", "bytes")
            entry.mimeType?.let { ex.responseHeaders.set("Content-Type", it) }
            val statusCode = if (range.isPartial) {
                ex.responseHeaders.set("Content-Range", "bytes ${range.start}-${range.end}/${entry.audioLength}")
                206
            } else {
                200
            }

            if (method == "HEAD") {
                ex.responseHeaders.set("Content-Length", contentLength.toString())
                ex.sendResponseHeaders(statusCode, -1)
                return
            }

            streamDecrypted(ex, entry, statusCode, range, contentLength)
        }
    }

    private fun streamDecrypted(
        exchange: HttpExchange,
        entry: ProxyEntry,
        statusCode: Int,
        range: ByteRange,
        contentLength: Long
    ) {
        val request = try {
            Request.Builder()
                .url(entry.url)
                .header("Referer", QqConfig.DEFAULT_REFERER)
                .header("User-Agent", QqConfig.DEFAULT_USER_AGENT)
                .header("Range", "bytes=${range.start}-${range.end}")
                .build()
        } catch (e: IllegalArgumentException) {
            AppLogger.w(TAG, "上游地址无效: ${e.javaClass.simpleName}")
            sendEmptyResponse(exchange, 502)
            return
        }

        val call = client.newCall(request)
        entry.activeCalls.add(call)
        var headersSent = false
        try {
            call.execute().use { response ->
                val upstreamOk = response.code == 206 || (response.code == 200 && range.start == 0L)
                if (!upstreamOk) {
                    AppLogger.w(TAG, "上游加密流返回 HTTP ${response.code}")
                    sendEmptyResponse(exchange, 502)
                    return
                }
                val body = response.body ?: run {
                    sendEmptyResponse(exchange, 502)
                    return
                }
                exchange.sendResponseHeaders(statusCode, contentLength)
                headersSent = true

                val buffer = ByteArray(STREAM_BUFFER_SIZE)
                var absOffset = range.start
                var remaining = contentLength
                val input = body.byteStream()
                val output = exchange.responseBody
                while (remaining > 0L) {
                    val toRead = minOf(buffer.size.toLong(), remaining).toInt()
                    val read = input.read(buffer, 0, toRead)
                    if (read < 0) break
                    entry.session.decrypt(absOffset, buffer, 0, read)
                    output.write(buffer, 0, read)
                    output.flush()
                    absOffset += read
                    remaining -= read
                }
            }
        } catch (e: IOException) {
            // 客户端断开或主动 cancel 时取消上游请求，避免浪费连接
            call.cancel()
            if (!headersSent) {
                runCatching { sendEmptyResponse(exchange, 502) }
            }
        } catch (e: Exception) {
            call.cancel()
            AppLogger.w(TAG, "解密中转处理异常: ${e.javaClass.simpleName}")
            if (!headersSent) {
                runCatching { sendEmptyResponse(exchange, 502) }
            }
        } finally {
            entry.activeCalls.remove(call)
            call.cancel()
        }
    }

    private fun parseRange(header: String?, totalLength: Long): RangeParseResult {
        if (header.isNullOrBlank()) return RangeParseResult.Full
        val trimmed = header.trim()
        if (',' in trimmed) return RangeParseResult.Full
        val match = RANGE_REGEX.matchEntire(trimmed) ?: return RangeParseResult.Full
        val (startStr, endStr) = match.destructured
        if (startStr.isEmpty() && endStr.isEmpty()) return RangeParseResult.Unsatisfiable
        return if (startStr.isEmpty()) {
            val suffix = endStr.toLongOrNull() ?: return RangeParseResult.Unsatisfiable
            if (suffix <= 0L) return RangeParseResult.Unsatisfiable
            val start = (totalLength - suffix).coerceAtLeast(0L)
            RangeParseResult.Single(start, totalLength - 1)
        } else {
            val start = startStr.toLongOrNull() ?: return RangeParseResult.Unsatisfiable
            if (start < 0L || start >= totalLength) return RangeParseResult.Unsatisfiable
            val end = if (endStr.isEmpty()) {
                totalLength - 1
            } else {
                val parsedEnd = endStr.toLongOrNull() ?: return RangeParseResult.Unsatisfiable
                if (parsedEnd < start) return RangeParseResult.Unsatisfiable
                minOf(parsedEnd, totalLength - 1)
            }
            RangeParseResult.Single(start, end)
        }
    }

    private fun sendEmptyResponse(exchange: HttpExchange, statusCode: Int) {
        exchange.sendResponseHeaders(statusCode, -1)
    }

    private fun generateToken(): String {
        val bytes = ByteArray(TOKEN_BYTE_LENGTH)
        random.nextBytes(bytes)
        return bytes.joinToString("") { "%02x".format(it) }
    }
}
