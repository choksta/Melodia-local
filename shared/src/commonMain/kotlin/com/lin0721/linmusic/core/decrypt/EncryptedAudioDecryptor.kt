package com.lin0721.linmusic.core.decrypt

import java.io.IOException

// 识别尾部附加数据时，最多读取的文件末尾字节数
const val DECRYPT_TAIL_PROBE_BYTES = 8192

class DecryptException(message: String, cause: Throwable? = null) : IOException(message, cause)

// 加密音频解密组件，由平台模块按组件安装状态实现
interface EncryptedAudioDecryptor {
    val isAvailable: Boolean

    // 组件不可用或 ekey 无效时返回 null
    fun open(ekey: String): DecryptSession?
}

// 实现需支持多个读取方并发调用
interface DecryptSession : AutoCloseable {
    // 原地解密 buf 中 [off, off + len)，offset 为这段数据在文件中的绝对偏移
    @Throws(DecryptException::class)
    fun decrypt(offset: Long, buf: ByteArray, off: Int, len: Int)

    // 返回去掉尾部附加数据后的音频长度，tail 为文件末尾字节
    @Throws(DecryptException::class)
    fun audioLength(fileSize: Long, tail: ByteArray): Long

    override fun close()
}

object UnavailableAudioDecryptor : EncryptedAudioDecryptor {
    override val isAvailable: Boolean = false

    override fun open(ekey: String): DecryptSession? = null
}
