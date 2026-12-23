package com.lin0721.linmusic.core.qq

import com.lin0721.linmusic.core.decrypt.DECRYPT_TAIL_PROBE_BYTES
import com.lin0721.linmusic.core.decrypt.DecryptSession
import com.lin0721.linmusic.core.decrypt.EncryptedAudioDecryptor
import kotlinx.coroutines.suspendCancellableCoroutine
import okhttp3.Call
import okhttp3.Callback
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import java.io.IOException
import java.util.concurrent.TimeUnit
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

private const val PROBE_TIMEOUT_SECONDS = 5L
private const val HEAD_PROBE_BYTES = 16L
private val CONTENT_RANGE_REGEX = Regex("""^bytes (\d+)-(\d+)/(\d+)$""")

// 消息会写入日志，不得带 ekey 与链接
internal class QqStreamCheckException(message: String) : IOException(message)

internal data class QqEncryptedStreamInfo(val fileSize: Long, val audioLength: Long)

private class RangeChunk(val bytes: ByteArray, val total: Long)

// 用解密组件试读加密直链首尾，确认可解密并算出音频长度
internal class QqEncryptedStreamVerifier(
    private val decryptor: EncryptedAudioDecryptor,
    httpClient: OkHttpClient
) {
    private val client = httpClient.newBuilder()
        .callTimeout(PROBE_TIMEOUT_SECONDS, TimeUnit.SECONDS)
        .build()

    suspend fun verify(url: String, ekey: String, fileType: QqFileType): QqEncryptedStreamInfo {
        val session = decryptor.open(ekey) ?: throw QqStreamCheckException("解密会话创建失败")
        return session.use { verify(url, it, fileType) }
    }

    private suspend fun verify(url: String, session: DecryptSession, fileType: QqFileType): QqEncryptedStreamInfo {
        val magic = when (fileType.ext) {
            "mflac" -> "fLaC"
            "mgg" -> "OggS"
            else -> throw QqStreamCheckException("未知的加密格式")
        }.toByteArray()

        val head = fetchRange(url, 0L, HEAD_PROBE_BYTES - 1)
        if (head.bytes.size < magic.size) throw QqStreamCheckException("文件头过短")
        session.decrypt(0L, head.bytes, 0, head.bytes.size)
        if (!head.bytes.copyOf(magic.size).contentEquals(magic)) throw QqStreamCheckException("文件头不匹配")

        val tailStart = (head.total - DECRYPT_TAIL_PROBE_BYTES).coerceAtLeast(0L)
        val tail = fetchRange(url, tailStart, head.total - 1)
        if (tail.total != head.total) throw QqStreamCheckException("文件大小前后不一致")

        val audioLength = session.audioLength(head.total, tail.bytes)
        if (audioLength < magic.size || audioLength > head.total) throw QqStreamCheckException("音频长度非法")
        return QqEncryptedStreamInfo(head.total, audioLength)
    }

    // end 超出文件末尾时以服务端返回的区间为准
    private suspend fun fetchRange(url: String, start: Long, end: Long): RangeChunk =
        suspendCancellableCoroutine { continuation ->
            val request = Request.Builder()
                .url(url)
                .header("Referer", QqConfig.DEFAULT_REFERER)
                .header("User-Agent", QqConfig.DEFAULT_USER_AGENT)
                .header("Range", "bytes=$start-$end")
                .build()
            val call = client.newCall(request)
            continuation.invokeOnCancellation { call.cancel() }
            call.enqueue(object : Callback {
                override fun onFailure(call: Call, e: IOException) {
                    continuation.resumeWithException(e)
                }

                override fun onResponse(call: Call, response: Response) {
                    val chunk = runCatching { response.use { readRange(it, start, end) } }
                    chunk.fold(continuation::resume, continuation::resumeWithException)
                }
            })
        }

    private fun readRange(response: Response, start: Long, end: Long): RangeChunk {
        if (response.code != 206) throw QqStreamCheckException("分段请求返回 HTTP ${response.code}")
        val match = CONTENT_RANGE_REGEX.matchEntire(response.header("Content-Range")?.trim().orEmpty())
        val (first, last, total) = match?.destructured?.toList()?.map { it.toLongOrNull() }
            ?: throw QqStreamCheckException("缺少有效的 Content-Range")
        if (total == null || total <= 0L || first != start || last != minOf(end, total - 1)) {
            throw QqStreamCheckException("返回区间与请求不符")
        }
        val source = response.body?.source() ?: throw QqStreamCheckException("响应体为空")
        return RangeChunk(source.readByteArray(last - first + 1), total)
    }
}
