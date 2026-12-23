package com.lin0721.linmusic.desktop.player.decrypt

import com.sun.jna.IntegerType
import com.sun.jna.Library
import com.sun.jna.Native
import com.sun.jna.NativeLibrary
import com.sun.jna.Pointer
import com.sun.jna.ptr.IntByReference
import java.io.File

// 适配不同平台与位宽下的 C size_t，避免 Windows x64 上 long 只有 32 位
class NativeSizeT @JvmOverloads constructor(value: Long = 0L) :
    IntegerType(Native.SIZE_T_SIZE, value, true) {
    override fun toByte(): Byte = toLong().toByte()
    override fun toShort(): Short = toLong().toShort()
}

// 加密音频解密组件的最小抽象，便于单测注入假实现
interface EncryptedAudioLibrary {
    fun abiVersion(): Int
    fun openSession(ekey: ByteArray, errorOut: IntArray): Long
    fun decrypt(handle: Long, offset: Long, buf: ByteArray, len: Int): Int
    fun audioLength(handle: Long, fileSize: Long, tail: ByteArray): Long
    fun closeSession(handle: Long)
    fun dispose() {}
}

@Suppress("FunctionName")
internal interface RawEncryptedAudioLib : Library {
    fun mdc_abi_version(): Int
    fun mdc_session_open(ekey: ByteArray, ekeyLen: NativeSizeT, err: IntByReference): Pointer?
    fun mdc_session_decrypt(s: Pointer, offset: Long, buf: ByteArray, len: NativeSizeT): Int
    fun mdc_audio_length(s: Pointer, fileSize: Long, tail: ByteArray, tailLen: NativeSizeT): Long
    fun mdc_session_close(s: Pointer)
}

// 通过 JNA 直接按绝对路径加载组件动态库并绑定 C ABI v1
internal class JnaEncryptedAudioLibrary(
    private val native: RawEncryptedAudioLib,
    private val libraryPath: String? = null
) : EncryptedAudioLibrary {

    override fun abiVersion(): Int = native.mdc_abi_version()

    override fun openSession(ekey: ByteArray, errorOut: IntArray): Long {
        val errRef = IntByReference(0)
        val ptr = native.mdc_session_open(ekey, NativeSizeT(ekey.size.toLong()), errRef)
        if (errorOut.isNotEmpty()) {
            errorOut[0] = errRef.value
        }
        return if (ptr == null) 0L else Pointer.nativeValue(ptr)
    }

    override fun decrypt(handle: Long, offset: Long, buf: ByteArray, len: Int): Int {
        if (handle == 0L || len <= 0) return -1
        return native.mdc_session_decrypt(Pointer(handle), offset, buf, NativeSizeT(len.toLong()))
    }

    override fun audioLength(handle: Long, fileSize: Long, tail: ByteArray): Long {
        if (handle == 0L) return -1L
        return native.mdc_audio_length(Pointer(handle), fileSize, tail, NativeSizeT(tail.size.toLong()))
    }

    override fun closeSession(handle: Long) {
        if (handle == 0L) return
        native.mdc_session_close(Pointer(handle))
    }

    override fun dispose() {
        val path = libraryPath ?: return
        // 探测加载后尝试释放原生模块句柄，避免 Windows 锁住临时 DLL
        runCatching { NativeLibrary.getInstance(path).dispose() }
    }

    companion object {
        fun load(libraryFile: File): EncryptedAudioLibrary {
            val path = libraryFile.absolutePath
            val lib = Native.load(path, RawEncryptedAudioLib::class.java)
            return JnaEncryptedAudioLibrary(lib, path)
        }
    }
}
