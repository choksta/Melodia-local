package com.lin0721.linmusic.core.player.decrypt

import com.lin0721.linmusic.core.component.ENCRYPTED_AUDIO_ABI_VERSION
import com.lin0721.linmusic.core.decrypt.DecryptException
import com.lin0721.linmusic.core.decrypt.DecryptSession
import com.lin0721.linmusic.core.decrypt.EncryptedAudioDecryptor
import com.lin0721.linmusic.core.log.AppLogger
import java.util.concurrent.locks.ReentrantReadWriteLock
import kotlin.concurrent.read
import kotlin.concurrent.write

private const val TAG = "AndroidAudioDecryptor"

internal interface DecryptNativeOps {
    fun abiVersion(): Int
    fun open(ekey: ByteArray): Long
    fun lastOpenError(): Int
    fun decrypt(handle: Long, offset: Long, buf: ByteArray, off: Int, len: Int): Int
    fun audioLength(handle: Long, fileSize: Long, tail: ByteArray): Long
    fun close(handle: Long)
}

internal object JniDecryptNativeOps : DecryptNativeOps {
    override fun abiVersion(): Int = NativeDecryptBridge.abiVersion()
    override fun open(ekey: ByteArray): Long = NativeDecryptBridge.open(ekey)
    override fun lastOpenError(): Int = NativeDecryptBridge.lastOpenError()
    override fun decrypt(handle: Long, offset: Long, buf: ByteArray, off: Int, len: Int): Int =
        NativeDecryptBridge.decrypt(handle, offset, buf, off, len)
    override fun audioLength(handle: Long, fileSize: Long, tail: ByteArray): Long =
        NativeDecryptBridge.audioLength(handle, fileSize, tail)
    override fun close(handle: Long) = NativeDecryptBridge.close(handle)
}

class AndroidEncryptedAudioDecryptor internal constructor(
    private val availabilityProvider: () -> Boolean,
    private val nativeOps: DecryptNativeOps
) : EncryptedAudioDecryptor {

    constructor(componentManager: DecryptComponentManager) : this(
        availabilityProvider = { componentManager.isUsable },
        nativeOps = JniDecryptNativeOps
    )

    override val isAvailable: Boolean
        get() = availabilityProvider() && runCatching {
            nativeOps.abiVersion() == ENCRYPTED_AUDIO_ABI_VERSION
        }.getOrDefault(false)

    override fun open(ekey: String): DecryptSession? {
        if (ekey.isEmpty() || !isAvailable) return null
        val keyBytes = ekey.toByteArray(Charsets.US_ASCII)
        // open 与 lastOpenError 必须同一线程连续调用，避免错误码串线
        val handle = try {
            nativeOps.open(keyBytes)
        } catch (e: UnsatisfiedLinkError) {
            AppLogger.w(TAG, "调用解密组件 open 失败", e)
            return null
        }
        if (handle == 0L) {
            val code = runCatching { nativeOps.lastOpenError() }.getOrDefault(-1)
            AppLogger.w(TAG, "创建解密会话失败 errorCode=$code")
            return null
        }
        return NativeDecryptSession(handle, nativeOps)
    }
}

private class NativeDecryptSession(
    private val handle: Long,
    private val nativeOps: DecryptNativeOps
) : DecryptSession {
    private val lock = ReentrantReadWriteLock()
    private var closed = false

    override fun decrypt(offset: Long, buf: ByteArray, off: Int, len: Int) {
        if (offset < 0L || off < 0 || len < 0 || off > buf.size || len > buf.size - off) {
            throw DecryptException("解密参数越界: offset=$offset off=$off len=$len size=${buf.size}")
        }
        if (len == 0) return
        lock.read {
            if (closed) throw DecryptException("解密会话已关闭")
            val code = nativeOps.decrypt(handle, offset, buf, off, len)
            if (code != 0) throw DecryptException("解密失败 errorCode=$code")
        }
    }

    override fun audioLength(fileSize: Long, tail: ByteArray): Long {
        if (fileSize < 0L) throw DecryptException("非法文件大小: $fileSize")
        return lock.read {
            if (closed) throw DecryptException("解密会话已关闭")
            val length = nativeOps.audioLength(handle, fileSize, tail)
            if (length < 0L || length > fileSize) {
                throw DecryptException("计算音频长度失败 length=$length fileSize=$fileSize")
            }
            length
        }
    }

    override fun close() {
        lock.write {
            if (closed) return
            closed = true
            nativeOps.close(handle)
        }
    }
}
