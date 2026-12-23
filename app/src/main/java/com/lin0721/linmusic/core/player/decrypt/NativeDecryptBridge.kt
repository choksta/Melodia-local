package com.lin0721.linmusic.core.player.decrypt

import com.lin0721.linmusic.core.component.ENCRYPTED_AUDIO_ABI_VERSION

// 原生解密组件 JNI 桥接，类路径与方法签名需与组件保持一致
object NativeDecryptBridge {
    @Volatile
    private var nativeLoadedPath: String? = null

    @Volatile
    private var abiCompatible: Boolean = false

    @Volatile
    private var lastLoadError: String? = null

    val loadedPath: String?
        get() = nativeLoadedPath

    val isReady: Boolean
        get() = nativeLoadedPath != null && abiCompatible

    val loadError: String?
        get() = lastLoadError

    @Synchronized
    fun loadLibrary(absolutePath: String): Boolean {
        val existingPath = nativeLoadedPath
        if (existingPath != null) {
            // 同进程内 Java_ 符号已绑定到首次加载的 .so，新路径须重启后加载
            return if (existingPath == absolutePath) abiCompatible else false
        }
        return try {
            System.load(absolutePath)
            nativeLoadedPath = absolutePath
            val version = try {
                abiVersion()
            } catch (e: UnsatisfiedLinkError) {
                abiCompatible = false
                lastLoadError = "读取 ABI 版本失败: ${e.message ?: "UnsatisfiedLinkError"}"
                return false
            }
            if (version != ENCRYPTED_AUDIO_ABI_VERSION) {
                abiCompatible = false
                lastLoadError = "ABI 版本不匹配: 期望 $ENCRYPTED_AUDIO_ABI_VERSION，实际 $version"
                false
            } else {
                abiCompatible = true
                lastLoadError = null
                true
            }
        } catch (e: UnsatisfiedLinkError) {
            abiCompatible = false
            lastLoadError = e.message ?: "UnsatisfiedLinkError"
            false
        } catch (e: SecurityException) {
            abiCompatible = false
            lastLoadError = e.message ?: "SecurityException"
            false
        }
    }

    external fun abiVersion(): Int
    external fun open(ekey: ByteArray): Long
    external fun lastOpenError(): Int
    external fun decrypt(handle: Long, offset: Long, buf: ByteArray, off: Int, len: Int): Int
    external fun audioLength(handle: Long, fileSize: Long, tail: ByteArray): Long
    external fun close(handle: Long)
}
