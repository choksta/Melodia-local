package com.lin0721.linmusic.desktop.player.decrypt

import com.lin0721.linmusic.core.component.ENCRYPTED_AUDIO_ABI_VERSION
import com.lin0721.linmusic.core.decrypt.DecryptException
import com.lin0721.linmusic.core.decrypt.DecryptSession
import com.lin0721.linmusic.core.decrypt.EncryptedAudioDecryptor
import com.lin0721.linmusic.core.i18n.AppI18n
import com.lin0721.linmusic.core.log.AppLogger
import java.util.concurrent.locks.ReentrantReadWriteLock
import kotlin.concurrent.read
import kotlin.concurrent.write

private const val TAG = "DesktopDecryptor"

// 桌面端解密器实现：持有当前已加载且 ABI 校验通过的动态库句柄
class DesktopEncryptedAudioDecryptor : EncryptedAudioDecryptor {

    @Volatile
    private var loadedLibrary: EncryptedAudioLibrary? = null

    @Volatile
    var lastLoadError: String? = null
        private set

    override val isAvailable: Boolean
        get() = loadedLibrary != null

    internal fun attach(library: EncryptedAudioLibrary): String? {
        val abi = try {
            library.abiVersion()
        } catch (e: LinkageError) {
            val reason = AppI18n.current.desktop.encryptedAudioAbiReadFailed(e.message ?: e.javaClass.simpleName)
            unload(reason)
            return reason
        } catch (e: Exception) {
            val reason = AppI18n.current.desktop.encryptedAudioAbiReadException(e.message ?: e.javaClass.simpleName)
            unload(reason)
            return reason
        }
        if (abi != ENCRYPTED_AUDIO_ABI_VERSION) {
            val reason = AppI18n.current.desktop.encryptedAudioAbiMismatch(ENCRYPTED_AUDIO_ABI_VERSION, abi)
            unload(reason)
            return reason
        }
        lastLoadError = null
        loadedLibrary = library
        return null
    }

    internal fun unload(reason: String? = null) {
        loadedLibrary = null
        lastLoadError = reason
    }

    override fun open(ekey: String): DecryptSession? {
        val lib = loadedLibrary ?: return null
        if (ekey.isEmpty()) return null
        val keyBytes = ekey.toByteArray(Charsets.US_ASCII)
        val errOut = IntArray(1)
        val handle = try {
            lib.openSession(keyBytes, errOut)
        } catch (e: LinkageError) {
            AppLogger.w(TAG, "创建解密会话链接失败: ${e.javaClass.simpleName}")
            return null
        } catch (e: Exception) {
            AppLogger.w(TAG, "创建解密会话异常: ${e.javaClass.simpleName}")
            return null
        }
        if (handle == 0L) {
            AppLogger.w(TAG, "创建解密会话失败 err=${errOut[0]}")
            return null
        }
        return NativeDecryptSession(lib, handle)
    }
}

// 读写锁保证并发解密不与 close 竞态，close 幂等
private class NativeDecryptSession(
    private val lib: EncryptedAudioLibrary,
    private val handle: Long
) : DecryptSession {
    private val lock = ReentrantReadWriteLock()
    private var closed = false

    override fun decrypt(offset: Long, buf: ByteArray, off: Int, len: Int) {
        if (offset < 0L || off < 0 || len < 0 || off > buf.size || len > buf.size - off) {
            throw DecryptException(AppI18n.current.desktop.encryptedAudioDecryptInvalidArgs)
        }
        if (len == 0) return
        lock.read {
            if (closed) throw DecryptException(AppI18n.current.desktop.encryptedAudioDecryptSessionClosed)
            val rc = if (off == 0) {
                lib.decrypt(handle, offset, buf, len)
            } else {
                val slice = buf.copyOfRange(off, off + len)
                val code = lib.decrypt(handle, offset, slice, len)
                if (code == 0) slice.copyInto(buf, off)
                code
            }
            if (rc != 0) throw DecryptException(AppI18n.current.desktop.encryptedAudioDecryptFailed(rc))
        }
    }

    override fun audioLength(fileSize: Long, tail: ByteArray): Long {
        if (fileSize <= 0L) throw DecryptException(AppI18n.current.desktop.encryptedAudioDecryptInvalidFileSize)
        return lock.read {
            if (closed) throw DecryptException(AppI18n.current.desktop.encryptedAudioDecryptSessionClosed)
            val length = lib.audioLength(handle, fileSize, tail)
            if (length < 0L || length > fileSize) throw DecryptException(AppI18n.current.desktop.encryptedAudioDecryptInvalidAudioLength(length))
            length
        }
    }

    override fun close() {
        lock.write {
            if (closed) return
            closed = true
            runCatching { lib.closeSession(handle) }
        }
    }
}
