package com.lin0721.linmusic.core.download

import com.lin0721.linmusic.core.decrypt.DecryptSession
import kotlinx.coroutines.test.runTest
import okhttp3.OkHttpClient
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import okio.Buffer
import org.junit.After
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Test
import java.io.File

class DownloadAudioStreamDecryptTest {

    private lateinit var server: MockWebServer

    @Before
    fun setUp() {
        server = MockWebServer()
        server.start()
    }

    @After
    fun tearDown() {
        server.shutdown()
    }

    private fun fakeSession(key: Byte): DecryptSession = object : DecryptSession {
        override fun decrypt(offset: Long, buf: ByteArray, off: Int, len: Int) {
            for (i in 0 until len) {
                val shift = (key.toInt() + (offset + i).toInt()) and 0xFF
                buf[off + i] = (buf[off + i].toInt() xor shift).toByte()
            }
        }

        override fun audioLength(fileSize: Long, tail: ByteArray): Long = fileSize
        override fun close() {}
    }

    private fun encrypt(plain: ByteArray, key: Byte): ByteArray =
        ByteArray(plain.size) { i -> (plain[i].toInt() xor ((key.toInt() + i) and 0xFF)).toByte() }

    @Test
    fun `downloads encrypted stream, decrypts in place and truncates tail`() = runTest {
        val plain = ByteArray(100) { (it + 1).toByte() }
        val cipher = encrypt(plain, 0x2A) + ByteArray(20) { 0x7F }
        server.enqueue(
            MockResponse()
                .setResponseCode(200)
                .setBody(Buffer().write(cipher))
        )

        val file = File.createTempFile("dl_enc_", ".part")
        try {
            val written = downloadAudioStream(
                client = OkHttpClient(),
                file = file,
                url = server.url("/song.mflac").toString(),
                expectedSize = plain.size.toLong(),
                headers = emptyMap(),
                decryptSession = fakeSession(0x2A)
            )
            val req = server.takeRequest()
            assertEquals("bytes=0-99", req.getHeader("Range"))
            assertEquals(plain.size.toLong(), written)
            assertArrayEquals(plain, file.readBytes())
        } finally {
            file.delete()
        }
    }

    @Test
    fun `resumes encrypted download from existing byte offset`() = runTest {
        val plain = ByteArray(100) { (it * 5 + 3).toByte() }
        val cipher = encrypt(plain, 0x41)
        val resumeOffset = 40
        server.enqueue(
            MockResponse()
                .setResponseCode(206)
                .setHeader("Content-Range", "bytes $resumeOffset-99/${cipher.size}")
                .setBody(Buffer().write(cipher, resumeOffset, cipher.size - resumeOffset))
        )

        val file = File.createTempFile("dl_enc_resume_", ".part")
        try {
            file.writeBytes(plain.copyOfRange(0, resumeOffset))
            val written = downloadAudioStream(
                client = OkHttpClient(),
                file = file,
                url = server.url("/song.mgg").toString(),
                expectedSize = plain.size.toLong(),
                headers = emptyMap(),
                decryptSession = fakeSession(0x41)
            )
            val req = server.takeRequest()
            assertEquals("bytes=40-99", req.getHeader("Range"))
            assertEquals(plain.size.toLong(), written)
            assertArrayEquals(plain, file.readBytes())
        } finally {
            file.delete()
        }
    }
}
