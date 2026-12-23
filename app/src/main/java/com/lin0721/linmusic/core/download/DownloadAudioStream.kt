package com.lin0721.linmusic.core.download

import com.lin0721.linmusic.core.decrypt.DecryptSession
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.File
import java.io.FileOutputStream

private const val STREAM_BUFFER_SIZE = 64 * 1024

// 流式下载音频到断点文件；传入 decryptSession 时按绝对偏移原地解密并截断到 expectedSize
internal suspend fun downloadAudioStream(
    client: OkHttpClient,
    file: File,
    url: String,
    expectedSize: Long,
    headers: Map<String, String>,
    decryptSession: DecryptSession? = null,
    onProgress: (Int) -> Unit = {},
    onLog: (String) -> Unit = {},
    onHttpError: (Int) -> Unit = {}
): Long? {
    val existing = if (file.exists()) file.length() else 0L
    if (expectedSize > 0 && existing == expectedSize) {
        return existing
    }
    val resumeFrom = if (expectedSize > 0 && existing in 1 until expectedSize) existing else 0L
    val request = Request.Builder()
        .url(url)
        .apply {
            headers.forEach { (name, value) -> header(name, value) }
            if (decryptSession != null && expectedSize > 0) {
                header("Range", "bytes=$resumeFrom-${expectedSize - 1}")
            } else if (resumeFrom > 0) {
                header("Range", "bytes=$resumeFrom-")
            }
        }
        .build()
    return client.newCall(request).execute().use { response ->
        if (!response.isSuccessful) {
            onHttpError(response.code)
            return@use null
        }
        val body = response.body ?: return@use null
        val append = resumeFrom > 0 && response.code == 206 &&
            contentRangeStart(response.header("Content-Range")) == resumeFrom
        if (resumeFrom > 0) {
            onLog(if (append) "断点续传 from=$resumeFrom" else "服务端未按断点返回，从头下载")
        }
        val start = if (append) resumeFrom else 0L
        val bodyLength = body.contentLength()
        val total = if (decryptSession != null && expectedSize > 0) {
            expectedSize
        } else if (bodyLength > 0) {
            start + bodyLength
        } else {
            expectedSize
        }
        var written = start
        var lastProgress = -1
        FileOutputStream(file, append).use { out ->
            body.byteStream().use { input ->
                val buffer = ByteArray(STREAM_BUFFER_SIZE)
                while (true) {
                    currentCoroutineContext().ensureActive()
                    val remaining = if (decryptSession != null && expectedSize > 0) {
                        expectedSize - written
                    } else {
                        Long.MAX_VALUE
                    }
                    if (remaining <= 0L) break
                    val maxRead = minOf(buffer.size.toLong(), remaining).toInt()
                    val read = input.read(buffer, 0, maxRead)
                    if (read == -1) break
                    if (decryptSession != null) {
                        decryptSession.decrypt(written, buffer, 0, read)
                    }
                    out.write(buffer, 0, read)
                    written += read
                    if (total > 0) {
                        val progress = (written * 100 / total).toInt()
                        if (progress != lastProgress) {
                            lastProgress = progress
                            onProgress(progress)
                        }
                    }
                }
            }
        }
        if (written == 0L || (total > 0 && written != total)) null else written
    }
}

// 解析 "bytes 100-199/200" 的起始偏移
private fun contentRangeStart(header: String?): Long? =
    header?.removePrefix("bytes")?.trim()?.substringBefore('-')?.toLongOrNull()
