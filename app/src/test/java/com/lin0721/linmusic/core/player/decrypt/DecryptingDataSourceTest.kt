package com.lin0721.linmusic.core.player.decrypt

import androidx.media3.common.C
import com.lin0721.linmusic.core.decrypt.DecryptSession
import com.lin0721.linmusic.core.decrypt.EncryptedAudioDecryptor
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.net.URI

class DecryptingDataSourceTest {

    private fun xorBytes(data: ByteArray, offset: Long, key: Byte): ByteArray =
        ByteArray(data.size) { i -> (data[i].toInt() xor (key.toInt() + (offset + i).toInt() and 0xFF)).toByte() }

    private fun fakeDecryptor(key: Byte): EncryptedAudioDecryptor = object : EncryptedAudioDecryptor {
        override val isAvailable: Boolean = true
        override fun open(ekey: String): DecryptSession? = if (ekey == "bad") null else object : DecryptSession {
            var closed = false
            override fun decrypt(offset: Long, buf: ByteArray, off: Int, len: Int) {
                for (i in 0 until len) {
                    val shift = (key.toInt() + (offset + i).toInt()) and 0xFF
                    buf[off + i] = (buf[off + i].toInt() xor shift).toByte()
                }
            }

            override fun audioLength(fileSize: Long, tail: ByteArray): Long = fileSize
            override fun close() {
                closed = true
            }
        }
    }

    private class MemoryUpstream(private val data: ByteArray) : EncryptedUpstream {
        var lastUrl: String? = null
        var lastPosition: Long = -1L
        var lastLength: Long = -1L
        var closed: Boolean = false
        private var cursor = 0
        private var end = data.size

        override fun open(url: String, position: Long, length: Long): Long {
            lastUrl = url
            lastPosition = position
            lastLength = length
            cursor = position.toInt()
            end = if (length == C.LENGTH_UNSET.toLong()) data.size else minOf(data.size, cursor + length.toInt())
            return (end - cursor).toLong()
        }

        override fun read(buffer: ByteArray, offset: Int, length: Int): Int {
            if (cursor >= end) return C.RESULT_END_OF_INPUT
            val count = minOf(length, end - cursor)
            System.arraycopy(data, cursor, buffer, offset, count)
            cursor += count
            return count
        }

        override fun close() {
            closed = true
        }
    }

    // 首次打开抛错，之后正常打开；未关闭就再次打开时与 DefaultDataSource 一样报错
    private class FlakyUpstream(private val data: ByteArray) : EncryptedUpstream {
        private val delegate = MemoryUpstream(data)
        private var failNext = true
        private var opened = false
        var closeCount = 0

        override fun open(url: String, position: Long, length: Long): Long {
            check(!opened) { "上游未关闭" }
            opened = true
            if (failNext) {
                failNext = false
                throw IOException("HTTP 403")
            }
            return delegate.open(url, position, length)
        }

        override fun read(buffer: ByteArray, offset: Int, length: Int): Int = delegate.read(buffer, offset, length)

        override fun close() {
            closeCount++
            opened = false
        }
    }

    private fun readAll(reader: EncryptedDataReader, chunkSize: Int): ByteArray {
        val out = ByteArrayOutputStream()
        val buf = ByteArray(chunkSize)
        while (true) {
            val n = reader.read(buf, 0, buf.size)
            if (n == C.RESULT_END_OF_INPUT) break
            out.write(buf, 0, n)
        }
        return out.toByteArray()
    }

    @Test
    fun `reads across multiple chunks and truncates trailing bytes`() {
        val plain = ByteArray(100) { (it * 3 + 7).toByte() }
        val tail = ByteArray(25) { 0x5A }
        val encryptedWithTail = xorBytes(plain, 0L, 0x33) + tail

        val registry = EncryptedStreamRegistry()
        val uriStr = registry.register(
            realUrl = "https://cdn.example.com/song.mflac",
            ekey = "valid-key",
            audioLength = plain.size.toLong(),
            songId = 42L,
            level = "lossless"
        )
        val uri = URI(uriStr)
        val upstream = MemoryUpstream(encryptedWithTail)
        val reader = EncryptedDataReader(upstream, registry, fakeDecryptor(0x33))

        val length = reader.open(uriStr, uri.scheme, uri.host, 0L, C.LENGTH_UNSET.toLong())
        assertEquals(plain.size.toLong(), length)
        assertEquals("https://cdn.example.com/song.mflac", upstream.lastUrl)
        assertEquals(0L, upstream.lastPosition)
        assertEquals(plain.size.toLong(), upstream.lastLength)

        val actual = readAll(reader, chunkSize = 13)
        reader.close()

        assertArrayEquals(plain, actual)
        assertTrue(upstream.closed)
    }

    @Test
    fun `opens at arbitrary position and decrypts with absolute offset`() {
        val plain = ByteArray(128) { it.toByte() }
        val encrypted = xorBytes(plain, 0L, 0x55)

        val registry = EncryptedStreamRegistry()
        val uriStr = registry.register("https://cdn.example.com/a.mgg", "ok", 100L, 1L, "exhigh")
        val uri = URI(uriStr)
        val upstream = MemoryUpstream(encrypted)
        val reader = EncryptedDataReader(upstream, registry, fakeDecryptor(0x55))

        val length = reader.open(uriStr, uri.scheme, uri.host, 37L, C.LENGTH_UNSET.toLong())
        assertEquals(63L, length)
        assertEquals(37L, upstream.lastPosition)
        assertEquals(63L, upstream.lastLength)

        val actual = readAll(reader, chunkSize = 11)
        reader.close()

        assertArrayEquals(plain.copyOfRange(37, 100), actual)
    }

    @Test
    fun `non-internal scheme passes through untouched`() {
        val raw = "plain-audio-bytes".toByteArray()
        val upstream = MemoryUpstream(raw)
        val reader = EncryptedDataReader(upstream, EncryptedStreamRegistry(), fakeDecryptor(0x11))

        val length = reader.open("https://cdn.example.com/p.flac", "https", "cdn.example.com", 0L, C.LENGTH_UNSET.toLong())
        assertEquals(raw.size.toLong(), length)
        assertArrayEquals(raw, readAll(reader, chunkSize = 4))
        reader.close()
    }

    @Test
    fun `passthrough open failure still closes upstream so retry can reopen`() {
        val raw = "plain-audio-bytes".toByteArray()
        val upstream = FlakyUpstream(raw)
        val reader = EncryptedDataReader(upstream, EncryptedStreamRegistry(), fakeDecryptor(0x11))
        val url = "https://cdn.example.com/p.flac"

        try {
            reader.open(url, "https", "cdn.example.com", 0L, C.LENGTH_UNSET.toLong())
            fail("Expected IOException")
        } catch (_: IOException) {
            // 预期抛错
        }
        reader.close()
        assertEquals(1, upstream.closeCount)

        assertEquals(raw.size.toLong(), reader.open(url, "https", "cdn.example.com", 0L, C.LENGTH_UNSET.toLong()))
        assertArrayEquals(raw, readAll(reader, chunkSize = 5))
        reader.close()
    }

    @Test
    fun `encrypted open failure closes upstream and session so retry can reopen`() {
        val plain = ByteArray(64) { (it * 5).toByte() }
        val encrypted = xorBytes(plain, 0L, 0x21)

        val registry = EncryptedStreamRegistry()
        val uriStr = registry.register("https://cdn.example.com/b.mflac", "ok", plain.size.toLong(), 2L, "lossless")
        val uri = URI(uriStr)
        val upstream = FlakyUpstream(encrypted)
        val reader = EncryptedDataReader(upstream, registry, fakeDecryptor(0x21))

        try {
            reader.open(uriStr, uri.scheme, uri.host, 0L, C.LENGTH_UNSET.toLong())
            fail("Expected IOException")
        } catch (_: IOException) {
            // 预期抛错
        }
        reader.close()
        assertEquals(1, upstream.closeCount)

        assertEquals(plain.size.toLong(), reader.open(uriStr, uri.scheme, uri.host, 0L, C.LENGTH_UNSET.toLong()))
        assertArrayEquals(plain, readAll(reader, chunkSize = 9))
        reader.close()
    }

    @Test
    fun `missing token fails fast`() {
        val upstream = MemoryUpstream(ByteArray(16))
        val reader = EncryptedDataReader(upstream, EncryptedStreamRegistry(), fakeDecryptor(0x11))
        try {
            reader.open("melodia-enc://missing", "melodia-enc", "missing", 0L, C.LENGTH_UNSET.toLong())
            fail("Expected IOException")
        } catch (_: IOException) {
            // 预期抛错
        }
    }
}
