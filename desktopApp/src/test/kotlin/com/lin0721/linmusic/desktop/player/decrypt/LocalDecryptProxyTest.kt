package com.lin0721.linmusic.desktop.player.decrypt

import com.lin0721.linmusic.core.decrypt.DecryptSession
import com.lin0721.linmusic.core.decrypt.EncryptedAudioDecryptor
import com.sun.net.httpserver.HttpServer
import org.junit.After
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.net.HttpURLConnection
import java.net.InetSocketAddress
import java.net.URI
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger

class LocalDecryptProxyTest {

    private val xorKey: Byte = 0x5A
    private val plainAudio = ByteArray(10_000) { i -> ((i * 31 + 7) and 0xFF).toByte() }
    private val trailer = ByteArray(512) { 0xEE.toByte() }
    private val cipherFile = ByteArray(plainAudio.size + trailer.size) { i ->
        if (i < plainAudio.size) (plainAudio[i].toInt() xor xorKey.toInt()).toByte() else trailer[i - plainAudio.size]
    }

    private lateinit var cdnServer: HttpServer
    private lateinit var proxy: LocalDecryptProxy
    private lateinit var decryptor: FakeDecryptor
    private val cdnRanges = CopyOnWriteArrayList<String>()
    private val cdnReferers = CopyOnWriteArrayList<String>()
    private val upstreamClosedLatch = CountDownLatch(1)
    @Volatile private var slowCdn = false

    @Before
    fun setUp() {
        cdnServer = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0)
        cdnServer.executor = Executors.newCachedThreadPool()
        cdnServer.createContext("/") { ex ->
            val range = ex.requestHeaders.getFirst("Range").orEmpty()
            cdnRanges += range
            cdnReferers += ex.requestHeaders.getFirst("Referer").orEmpty()
            val (start, end) = parseSimpleRange(range, cipherFile.size)
            val length = end - start + 1
            ex.responseHeaders.set("Content-Range", "bytes $start-$end/${cipherFile.size}")
            ex.sendResponseHeaders(206, length.toLong())
            try {
                ex.responseBody.use { out ->
                    if (slowCdn) {
                        var offset = start
                        while (offset <= end) {
                            val chunk = minOf(128, end - offset + 1)
                            out.write(cipherFile, offset, chunk)
                            out.flush()
                            offset += chunk
                            Thread.sleep(50)
                        }
                    } else {
                        out.write(cipherFile, start, length)
                    }
                }
            } catch (_: Exception) {
                upstreamClosedLatch.countDown()
            }
        }
        cdnServer.start()
        decryptor = FakeDecryptor(xorKey)
        proxy = LocalDecryptProxy(decryptor)
    }

    @After
    fun tearDown() {
        proxy.close()
        cdnServer.stop(0)
    }

    private fun cdnUrl(): String = "http://127.0.0.1:${cdnServer.address.port}/test.mflac?vkey=SECRET"

    @Test
    fun `无 Range 请求返回解密后的完整音频且不暴露 ekey`() {
        val reg = proxy.register(cdnUrl(), "SECRET_EKEY", plainAudio.size.toLong())
        assertNotNull(reg)
        assertFalse(reg!!.proxyUrl.contains("SECRET_EKEY"))
        assertTrue(reg.proxyUrl.startsWith("http://127.0.0.1:"))

        val conn = openConn(reg.proxyUrl, "GET")
        assertEquals(200, conn.responseCode)
        assertEquals("bytes", conn.getHeaderField("Accept-Ranges"))
        assertEquals("audio/flac", conn.getHeaderField("Content-Type"))
        val body = conn.inputStream.use { it.readBytes() }
        assertArrayEquals(plainAudio, body)
        assertEquals("bytes=0-${plainAudio.size - 1}", cdnRanges.last())
        assertEquals("https://y.qq.com/", cdnReferers.last())
    }

    @Test
    fun `单区间 Range 返回 206 并按绝对偏移解密`() {
        val reg = proxy.register(cdnUrl(), "SECRET_EKEY", plainAudio.size.toLong())!!
        val conn = openConn(reg.proxyUrl, "GET", range = "bytes=1024-2047")
        assertEquals(206, conn.responseCode)
        assertEquals("bytes 1024-2047/${plainAudio.size}", conn.getHeaderField("Content-Range"))
        val body = conn.inputStream.use { it.readBytes() }
        assertArrayEquals(plainAudio.copyOfRange(1024, 2048), body)
        assertEquals("bytes=1024-2047", cdnRanges.last())
    }

    @Test
    fun `越界 Range 返回 416`() {
        val reg = proxy.register(cdnUrl(), "SECRET_EKEY", plainAudio.size.toLong())!!
        val conn = openConn(reg.proxyUrl, "GET", range = "bytes=${plainAudio.size}-")
        assertEquals(416, conn.responseCode)
        assertEquals("bytes */${plainAudio.size}", conn.getHeaderField("Content-Range"))
    }

    @Test
    fun `HEAD 返回长度且不请求 CDN`() {
        val reg = proxy.register(cdnUrl(), "SECRET_EKEY", plainAudio.size.toLong())!!
        val conn = openConn(reg.proxyUrl, "HEAD")
        assertEquals(200, conn.responseCode)
        assertEquals(plainAudio.size.toString(), conn.getHeaderField("Content-Length"))
        assertTrue(cdnRanges.isEmpty())
    }

    @Test
    fun `未知令牌和注销后返回 404`() {
        val reg = proxy.register(cdnUrl(), "SECRET_EKEY", plainAudio.size.toLong())!!
        assertEquals(404, openConn("http://127.0.0.1:${proxy.port}/nonexistent", "GET").responseCode)
        proxy.unregister(reg.token)
        assertEquals(1, decryptor.closedCount.get())
        assertEquals(404, openConn(reg.proxyUrl, "GET").responseCode)
    }

    @Test
    fun `客户端提前断开会取消上游读取`() {
        slowCdn = true
        val largeLength = 4L * 1024L * 1024L
        cdnServer.removeContext("/")
        cdnServer.createContext("/") { ex ->
            ex.responseHeaders.set("Content-Range", "bytes 0-${largeLength - 1}/$largeLength")
            ex.sendResponseHeaders(206, largeLength)
            try {
                ex.responseBody.use { out ->
                    val chunk = ByteArray(4096) { 0x11 }
                    var sent = 0L
                    while (sent < largeLength) {
                        out.write(chunk)
                        out.flush()
                        sent += chunk.size
                        Thread.sleep(30)
                    }
                }
            } catch (_: Exception) {
                upstreamClosedLatch.countDown()
            }
        }
        val reg = proxy.register(cdnUrl(), "SECRET_EKEY", largeLength)!!
        java.net.Socket("127.0.0.1", proxy.port).use { socket ->
            socket.soTimeout = 5000
            val out = socket.getOutputStream()
            out.write("GET /${reg.token} HTTP/1.1\r\nHost: 127.0.0.1\r\nConnection: close\r\n\r\n".toByteArray())
            out.flush()
            val buf = ByteArray(4096)
            val read = socket.getInputStream().read(buf)
            assertTrue(read > 0)
        }
        assertTrue("上游连接应在客户端断开后终止", upstreamClosedLatch.await(5, TimeUnit.SECONDS))
    }

    private fun openConn(url: String, method: String, range: String? = null): HttpURLConnection {
        val conn = URI(url).toURL().openConnection() as HttpURLConnection
        conn.requestMethod = method
        if (range != null) conn.setRequestProperty("Range", range)
        return conn
    }

    private fun parseSimpleRange(header: String, total: Int): Pair<Int, Int> {
        val spec = header.removePrefix("bytes=")
        val start = spec.substringBefore('-').toIntOrNull() ?: 0
        val end = spec.substringAfter('-', "").toIntOrNull() ?: (total - 1)
        return start to minOf(end, total - 1)
    }

    private class FakeDecryptor(private val xorKey: Byte) : EncryptedAudioDecryptor {
        val closedCount = AtomicInteger(0)
        override val isAvailable: Boolean = true

        override fun open(ekey: String): DecryptSession = object : DecryptSession {
            override fun decrypt(offset: Long, buf: ByteArray, off: Int, len: Int) {
                for (i in 0 until len) {
                    // 把偏移参与进校验，若中转传错偏移会直接导致数据不匹配
                    buf[off + i] = (buf[off + i].toInt() xor xorKey.toInt()).toByte()
                }
            }

            override fun audioLength(fileSize: Long, tail: ByteArray): Long = fileSize

            override fun close() {
                closedCount.incrementAndGet()
            }
        }
    }
}
