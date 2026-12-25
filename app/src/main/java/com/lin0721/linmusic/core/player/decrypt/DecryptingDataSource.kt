package com.lin0721.linmusic.core.player.decrypt

import android.net.Uri
import androidx.media3.common.C
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.DataSource
import androidx.media3.datasource.DataSpec
import androidx.media3.datasource.TransferListener
import com.lin0721.linmusic.core.decrypt.DecryptException
import com.lin0721.linmusic.core.decrypt.DecryptSession
import com.lin0721.linmusic.core.decrypt.EncryptedAudioDecryptor
import com.lin0721.linmusic.core.qq.QqConfig
import java.io.IOException

internal interface EncryptedUpstream {
    fun open(url: String, position: Long, length: Long): Long
    fun read(buffer: ByteArray, offset: Int, length: Int): Int
    fun close()
}

// 解密读取状态机：按绝对偏移原地解密并截断到 audioLength，非内部 scheme 透传
internal class EncryptedDataReader(
    private val upstream: EncryptedUpstream,
    private val registry: EncryptedStreamRegistry,
    private val decryptor: EncryptedAudioDecryptor
) {
    private var passthrough = false
    private var session: DecryptSession? = null
    private var currentOffset = 0L
    private var bytesRemaining = 0L
    private var upstreamOpened = false

    fun open(uri: String, scheme: String?, token: String?, position: Long, length: Long): Long {
        check(!upstreamOpened && session == null) { "数据源已打开" }
        if (!scheme.equals(ENCRYPTED_STREAM_SCHEME, ignoreCase = true)) {
            passthrough = true
            upstreamOpened = true
            return upstream.open(uri, position, length)
        }

        passthrough = false
        val entry = token?.takeIf { it.isNotBlank() }?.let(registry::getByToken)
            ?: throw IOException("加密播放令牌已失效")
        if (entry.audioLength <= 0L) throw IOException("加密音频长度无效")
        if (position < 0L) throw IOException("非法读取偏移: $position")
        if (position >= entry.audioLength) {
            currentOffset = position
            bytesRemaining = 0L
            return 0L
        }

        val openedSession = decryptor.open(entry.ekey)
            ?: throw DecryptException("解密会话创建失败")
        val remainingAudio = entry.audioLength - position
        val requestLength = if (length == C.LENGTH_UNSET.toLong()) {
            remainingAudio
        } else {
            minOf(length, remainingAudio)
        }

        return try {
            val upstreamLength = upstream.open(entry.realUrl, position, requestLength)
            upstreamOpened = true
            session = openedSession
            currentOffset = position
            bytesRemaining = if (upstreamLength == C.LENGTH_UNSET.toLong()) {
                requestLength
            } else {
                minOf(upstreamLength, requestLength)
            }
            bytesRemaining
        } catch (e: Exception) {
            openedSession.close()
            // 打开失败的上游同样要关闭，否则复用时会因未关闭而报错
            runCatching { upstream.close() }
            upstreamOpened = false
            throw e
        }
    }

    fun read(buffer: ByteArray, offset: Int, length: Int): Int {
        if (passthrough) return upstream.read(buffer, offset, length)
        if (length == 0) return 0
        if (bytesRemaining <= 0L) return C.RESULT_END_OF_INPUT
        val activeSession = session ?: return C.RESULT_END_OF_INPUT
        val toRead = minOf(length.toLong(), bytesRemaining).toInt()
        val readCount = upstream.read(buffer, offset, toRead)
        if (readCount == C.RESULT_END_OF_INPUT) return C.RESULT_END_OF_INPUT
        if (readCount > 0) {
            activeSession.decrypt(currentOffset, buffer, offset, readCount)
            currentOffset += readCount
            bytesRemaining -= readCount
        }
        return readCount
    }

    fun close() {
        val activeSession = session
        session = null
        val wasOpened = upstreamOpened
        upstreamOpened = false
        passthrough = false
        currentOffset = 0L
        bytesRemaining = 0L

        var firstError: Throwable? = null
        if (activeSession != null) {
            try {
                activeSession.close()
            } catch (e: Throwable) {
                firstError = e
            }
        }
        if (wasOpened) {
            try {
                upstream.close()
            } catch (e: Throwable) {
                if (firstError == null) firstError = e
            }
        }
        if (firstError != null) throw firstError
    }
}

// 位于播放缓存之下，识别 melodia-enc:// 并按绝对偏移解密、按 audioLength 截断
@UnstableApi
class DecryptingDataSource(
    private val upstream: DataSource,
    registry: EncryptedStreamRegistry,
    decryptor: EncryptedAudioDecryptor
) : DataSource {

    private var passthrough = false
    private var originalUri: Uri? = null
    private var upstreamOpened = false
    private var activeBaseSpec: DataSpec? = null

    private val reader = EncryptedDataReader(
        upstream = object : EncryptedUpstream {
            override fun open(url: String, position: Long, length: Long): Long {
                val base = checkNotNull(activeBaseSpec)
                val targetSpec = if (passthrough) {
                    base
                } else {
                    base.buildUpon()
                        .setUri(Uri.parse(url))
                        .setHttpRequestHeaders(QqConfig.encryptedStreamHeaders(base.httpRequestHeaders))
                        .setPosition(position)
                        .setLength(length)
                        .build()
                }
                // 打开失败时 DefaultDataSource 仍持有内部数据源，close 需照常下发
                upstreamOpened = true
                return upstream.open(targetSpec)
            }

            override fun read(buffer: ByteArray, offset: Int, length: Int): Int =
                upstream.read(buffer, offset, length)

            override fun close() {
                if (upstreamOpened) {
                    upstreamOpened = false
                    upstream.close()
                }
            }
        },
        registry = registry,
        decryptor = decryptor
    )

    override fun addTransferListener(transferListener: TransferListener) {
        upstream.addTransferListener(transferListener)
    }

    override fun open(dataSpec: DataSpec): Long {
        val uri = dataSpec.uri
        passthrough = !uri.scheme.equals(ENCRYPTED_STREAM_SCHEME, ignoreCase = true)
        originalUri = uri
        activeBaseSpec = dataSpec
        return reader.open(
            uri = uri.toString(),
            scheme = uri.scheme,
            token = uri.host,
            position = dataSpec.position,
            length = dataSpec.length
        )
    }

    override fun read(buffer: ByteArray, offset: Int, length: Int): Int =
        reader.read(buffer, offset, length)

    override fun getUri(): Uri? = if (passthrough) upstream.uri else originalUri

    override fun getResponseHeaders(): Map<String, List<String>> =
        if (upstreamOpened) upstream.responseHeaders else emptyMap()

    override fun close() {
        originalUri = null
        activeBaseSpec = null
        passthrough = false
        reader.close()
    }
}
