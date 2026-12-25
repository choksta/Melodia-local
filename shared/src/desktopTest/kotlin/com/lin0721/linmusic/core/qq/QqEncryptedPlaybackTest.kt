package com.lin0721.linmusic.core.qq

import com.lin0721.linmusic.core.auth.StoredAccount
import com.lin0721.linmusic.core.auth.UserPreferences
import com.lin0721.linmusic.core.decrypt.DECRYPT_TAIL_PROBE_BYTES
import com.lin0721.linmusic.core.decrypt.DecryptException
import com.lin0721.linmusic.core.decrypt.DecryptSession
import com.lin0721.linmusic.core.decrypt.EncryptedAudioDecryptor
import com.lin0721.linmusic.core.network.AppError
import com.lin0721.linmusic.core.platform.TrackId
import com.lin0721.linmusic.core.platform.UnifiedAudioQuality
import com.lin0721.linmusic.core.player.PlaybackTrackMeta
import com.lin0721.linmusic.core.source.MusicPlatform
import com.lin0721.linmusic.feature.podcast.ui.InMemoryPreferencesStore
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.int
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import okhttp3.OkHttpClient
import okhttp3.mockwebserver.Dispatcher
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import okhttp3.mockwebserver.RecordedRequest
import okio.Buffer
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.io.ByteArrayOutputStream
import java.io.PrintStream

class QqEncryptedPlaybackTest {

    // 异或变换模拟解密，尾部固定附加 TRAILER_BYTES 字节
    private class FakeDecryptor(override var isAvailable: Boolean = true) : EncryptedAudioDecryptor {
        var opened = 0
        var closed = 0
        var tailSize = 0
        var openFails = false
        var lengthOverride: Long? = null
        var lengthError: Exception? = null

        override fun open(ekey: String): DecryptSession? {
            if (openFails) return null
            opened++
            return object : DecryptSession {
                override fun decrypt(offset: Long, buf: ByteArray, off: Int, len: Int) {
                    for (i in off until off + len) buf[i] = (buf[i].toInt() xor XOR_KEY).toByte()
                }

                override fun audioLength(fileSize: Long, tail: ByteArray): Long {
                    tailSize = tail.size
                    lengthError?.let { throw it }
                    return lengthOverride ?: (fileSize - TRAILER_BYTES)
                }

                override fun close() {
                    closed++
                }
            }
        }
    }

    private lateinit var server: MockWebServer
    private lateinit var userPreferences: UserPreferences
    private lateinit var service: QqPlaybackService
    private val decryptor = FakeDecryptor()
    private val json = Json { ignoreUnknownKeys = true }
    private val requests = mutableListOf<Pair<String, JsonObject>>()

    // 文件名到 midurlinfo 条目其余字段
    private var plainGrants = emptyMap<String, String>()
    private var encryptedGrants = emptyMap<String, String>()
    private var encryptedCode = 0

    private var streamStatus = 206
    private var streamMagic: String? = null
    private var fileSize = 20_000
    private val streamRequests = mutableListOf<RecordedRequest>()

    @Before
    fun setUp() {
        server = MockWebServer()
        server.dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse {
                if (request.method == "GET") return stream(request)
                val req0 = json.parseToJsonElement(request.body.readUtf8()).jsonObject["req_0"]!!.jsonObject
                val method = req0["method"]!!.jsonPrimitive.content
                val param = req0["param"]!!.jsonObject
                requests += method to param
                return when (method) {
                    "get_song_detail_yqq" -> reply(
                        0,
                        """{"track_info":{"mid":"SONG","file":{"media_mid":"MEDIA"},"vs":${vsJson()}}}"""
                    )
                    "UrlGetVkey" -> reply(0, grants(param, plainGrants))
                    "CgiGetEVkey" -> reply(encryptedCode, grants(param, encryptedGrants))
                    else -> MockResponse().setResponseCode(404)
                }
            }
        }
        server.start()
        val baseUrl = server.url("/").toString().trimEnd('/')
        userPreferences = UserPreferences(InMemoryPreferencesStore(), nowMs = { 1_700_000_000_000L })
        val cgiClient = QqCgiClient(
            config = QqConfig(cgiUrl = "$baseUrl/cgi-bin/musicu.fcg"),
            userPreferences = userPreferences,
            okHttpClient = OkHttpClient()
        )
        service = QqPlaybackService(cgiClient, userPreferences, decryptor, guidProvider = { "1234567890" })
    }

    @After
    fun tearDown() {
        server.shutdown()
    }

    private fun stream(request: RecordedRequest): MockResponse {
        streamRequests += request
        val magic = streamMagic ?: if (request.requestUrl!!.encodedPath.endsWith(".mgg")) "OggS" else "fLaC"
        val content = ByteArray(fileSize)
        magic.toByteArray().copyInto(content)
        for (i in content.indices) content[i] = (content[i].toInt() xor XOR_KEY).toByte()
        val (start, end) = request.getHeader("Range")!!.removePrefix("bytes=").split("-").map { it.toInt() }
        val last = minOf(end, fileSize - 1)
        return MockResponse()
            .setResponseCode(streamStatus)
            .setHeader("Content-Range", "bytes $start-$last/$fileSize")
            .setBody(Buffer().write(content, start, last - start + 1))
    }

    private fun vsJson(): String {
        val vs = MutableList(31) { "" }
        vs[3] = "VS_MASTER"
        vs[29] = "VS_ATMOS"
        return vs.joinToString(prefix = "[", postfix = "]") { "\"$it\"" }
    }

    private fun reply(code: Int, data: String) =
        MockResponse().setBody("""{"code":0,"req_0":{"code":$code,"data":$data}}""")

    private fun grants(param: JsonObject, granted: Map<String, String>): String {
        val items = param["filename"]!!.jsonArray.map { it.jsonPrimitive.content }.joinToString(",") { name ->
            """{"filename":"$name",${granted[name] ?: "\"purl\":\"\",\"result\":104003"}}"""
        }
        return """{"sip":["${server.url("/cdn/")}"],"midurlinfo":[$items]}"""
    }

    private fun plain(name: String) = name to """"purl":"$name?vkey=V","result":0"""

    private fun encrypted(name: String, ekey: String = "SECRET_EKEY", result: Int = 0) =
        name to """"purl":"$name?vkey=E","result":$result,"ekey":"$ekey""""

    private suspend fun login() {
        userPreferences.upsertPlatformAccount(
            StoredAccount(
                uid = 10001L,
                platform = MusicPlatform.QQ,
                platformUid = "10001",
                nickname = "QQ测试账号",
                cookies = "",
                credentials = mapOf("musicid" to "10001", "musickey" to "TEST_KEY_VALUE")
            ),
            activate = true
        )
    }

    private fun methods() = requests.map { it.first }

    private fun filenames(method: String, key: String = "filename") =
        requests.first { it.first == method }.second[key]!!.jsonArray.map { it.jsonPrimitive.content }

    private suspend fun songUrl(quality: UnifiedAudioQuality) =
        service.getSongUrl("SONG", quality, mediaMid = "MEDIA")

    @Test
    fun `首档明文命中时不请求加密链接`() = runTest {
        login()
        plainGrants = mapOf(plain("F000MEDIA.flac"))

        val result = songUrl(UnifiedAudioQuality.LOSSLESS).getOrThrow()

        assertEquals(QqFileType.FLAC, result.fileType)
        assertFalse(result.encrypted)
        assertNull(result.ekey)
        assertEquals(listOf("UrlGetVkey"), methods())
    }

    @Test
    fun `明文全空且组件可用时走加密链接`() = runTest {
        login()
        encryptedGrants = mapOf(encrypted("O8M0MEDIA.mgg"), encrypted("O6M0MEDIA.mgg"))

        val result = songUrl(UnifiedAudioQuality.LOSSLESS).getOrThrow()

        assertEquals(QqFileType.OGG_320_ENCRYPTED, result.fileType)
        assertTrue(result.encrypted)
        assertEquals("SECRET_EKEY", result.ekey)
        assertEquals(server.url("/cdn/O8M0MEDIA.mgg?vkey=E").toString(), result.url)
        assertEquals(listOf("UrlGetVkey", "CgiGetEVkey"), methods())
        assertEquals(
            listOf("F0M0MEDIA.mflac", "O8M0MEDIA.mgg", "O6M0MEDIA.mgg", "O4M0MEDIA.mgg"),
            filenames("CgiGetEVkey")
        )
        val param = requests.last().second
        assertEquals(1, param["ctx"]!!.jsonPrimitive.int)
        assertEquals("10001", param["uin"]!!.jsonPrimitive.content)
    }

    @Test
    fun `同档加密优先于下一档明文`() = runTest {
        login()
        plainGrants = mapOf(plain("M800MEDIA.mp3"))
        encryptedGrants = mapOf(encrypted("F0M0MEDIA.mflac"))

        val result = songUrl(UnifiedAudioQuality.LOSSLESS).getOrThrow()

        assertEquals(QqFileType.FLAC_ENCRYPTED, result.fileType)
        assertEquals(listOf("F0M0MEDIA.mflac"), filenames("CgiGetEVkey"))
    }

    @Test
    fun `母带与全景声使用 vs 专用 ID 并以 media_mid 填写 musicfile`() = runTest {
        login()
        encryptedGrants = mapOf(encrypted("AIM0VS_MASTER.mflac"))

        val result = songUrl(UnifiedAudioQuality.MASTER).getOrThrow()

        assertEquals(QqFileType.MASTER_ENCRYPTED, result.fileType)
        assertEquals("AIM0VS_MASTER.mflac", filenames("CgiGetEVkey").first())
        assertEquals("AIM0MEDIA.mflac", filenames("CgiGetEVkey", "musicfile").first())
        assertEquals(listOf("UrlGetVkey", "get_song_detail_yqq", "CgiGetEVkey"), methods())
    }

    @Test
    fun `环绕声拿不到专用文件时尝试明文与加密母带`() = runTest {
        login()
        encryptedGrants = mapOf(encrypted("AIM0VS_MASTER.mflac"))

        val result = songUrl(UnifiedAudioQuality.SURROUND).getOrThrow()

        assertEquals(QqFileType.MASTER_ENCRYPTED, result.fileType)
    }

    @Test
    fun `沉浸环绕声依次尝试 Q0M1 与 Q0M0`() = runTest {
        login()
        plainGrants = mapOf(plain("RS01MEDIA.flac"))
        encryptedGrants = mapOf(encrypted("Q0M0VS_ATMOS.mflac"))

        val result = songUrl(UnifiedAudioQuality.IMMERSIVE).getOrThrow()

        assertEquals(QqFileType.SURROUND_ENCRYPTED, result.fileType)
        assertEquals(listOf("Q0M1MEDIA.mflac", "Q0M0VS_ATMOS.mflac"), filenames("CgiGetEVkey").take(2))
    }

    @Test
    fun `组件不可用时不请求加密链接`() = runTest {
        login()
        decryptor.isAvailable = false
        plainGrants = mapOf(plain("RS01MEDIA.flac"))
        encryptedGrants = mapOf(encrypted("AIM0VS_MASTER.mflac"))

        val result = songUrl(UnifiedAudioQuality.MASTER).getOrThrow()

        assertEquals(QqFileType.HIRES, result.fileType)
        assertEquals(listOf("UrlGetVkey"), methods())
        assertEquals(
            listOf("AI00", "RS01", "F000", "M800", "O800", "M500", "C400"),
            filenames("UrlGetVkey").map { it.substringBefore("MEDIA") }
        )
    }

    @Test
    fun `未登录不发起任何请求`() = runTest {
        val result = songUrl(UnifiedAudioQuality.MASTER)

        assertEquals(AppError.Unauthorized, result.exceptionOrNull())
        assertEquals(0, server.requestCount)
    }

    @Test
    fun `ekey 为空或 result 非零的加密链接视为不可用`() = runTest {
        login()
        plainGrants = mapOf(plain("M500MEDIA.mp3"))
        encryptedGrants = mapOf(
            encrypted("F0M0MEDIA.mflac", ekey = ""),
            encrypted("O8M0MEDIA.mgg", result = 104003)
        )

        val result = songUrl(UnifiedAudioQuality.LOSSLESS).getOrThrow()

        assertEquals(QqFileType.MP3_128, result.fileType)
        assertFalse(result.encrypted)
    }

    @Test
    fun `加密接口报错时回退已取得的明文链接`() = runTest {
        login()
        plainGrants = mapOf(plain("M500MEDIA.mp3"))
        encryptedCode = 500

        val result = songUrl(UnifiedAudioQuality.LOSSLESS).getOrThrow()

        assertEquals(QqFileType.MP3_128, result.fileType)
    }

    @Test
    fun `明文与加密均无链接时返回失败`() = runTest {
        login()

        val result = songUrl(UnifiedAudioQuality.STANDARD)

        assertTrue(result.exceptionOrNull() is AppError.BizError)
    }

    @Test
    fun `播放信息透传 ekey 且 toString 脱敏`() = runTest {
        login()
        encryptedGrants = mapOf(encrypted("F0M0MEDIA.mflac"))

        val urlResult = service.getSongUrl("SONG", UnifiedAudioQuality.LOSSLESS).getOrThrow()
        val info = QqPlaybackProvider(service)
            .resolvePlayback(TrackId.qq("SONG"), UnifiedAudioQuality.LOSSLESS, null)
            .getOrThrow()

        assertTrue(info.encrypted)
        assertEquals("SECRET_EKEY", info.ekey)
        assertEquals("lossless", info.level)
        assertEquals(20_000L, info.encryptedFileSize)
        assertEquals(20_000L - TRAILER_BYTES, info.audioLength)
        assertFalse(urlResult.toString().contains("SECRET_EKEY"))
        assertFalse(info.toString().contains("SECRET_EKEY"))
    }

    @Test
    fun `校验通过时带出文件大小与音频长度`() = runTest {
        login()
        encryptedGrants = mapOf(encrypted("F0M0MEDIA.mflac"))

        val result = songUrl(UnifiedAudioQuality.LOSSLESS).getOrThrow()

        assertEquals(20_000L, result.encryptedFileSize)
        assertEquals(20_000L - TRAILER_BYTES, result.audioLength)
        assertEquals(listOf("bytes=0-15", "bytes=11808-19999"), streamRequests.map { it.getHeader("Range") })
        assertEquals(QqConfig.DEFAULT_REFERER, streamRequests.first().getHeader("Referer"))
        assertEquals(DECRYPT_TAIL_PROBE_BYTES, decryptor.tailSize)
        assertEquals(1, decryptor.opened)
        assertEquals(1, decryptor.closed)
    }

    @Test
    fun `小文件的尾部请求覆盖整个文件`() = runTest {
        login()
        fileSize = 100
        encryptedGrants = mapOf(encrypted("F0M0MEDIA.mflac"))

        val result = songUrl(UnifiedAudioQuality.LOSSLESS).getOrThrow()

        assertEquals(100L - TRAILER_BYTES, result.audioLength)
        assertEquals("bytes=0-99", streamRequests.last().getHeader("Range"))
    }

    private suspend fun assertFallsBackToPlain() {
        login()
        plainGrants = mapOf(plain("M500MEDIA.mp3"))
        encryptedGrants = mapOf(encrypted("F0M0MEDIA.mflac"))

        val result = songUrl(UnifiedAudioQuality.LOSSLESS).getOrThrow()

        assertEquals(QqFileType.MP3_128, result.fileType)
        assertNull(result.encryptedFileSize)
        assertNull(result.audioLength)
        assertEquals(decryptor.opened, decryptor.closed)
    }

    @Test
    fun `魔数不符时回退明文`() = runTest {
        streamMagic = "JUNK"
        assertFallsBackToPlain()
        assertEquals(1, decryptor.closed)
    }

    @Test
    fun `非 206 响应时回退明文`() = runTest {
        streamStatus = 200
        assertFallsBackToPlain()
        assertEquals(1, decryptor.closed)
    }

    @Test
    fun `音频长度越界时回退明文`() = runTest {
        decryptor.lengthOverride = 20_001L
        assertFallsBackToPlain()
        assertEquals(1, decryptor.closed)
    }

    @Test
    fun `解密组件抛错时回退明文`() = runTest {
        decryptor.lengthError = DecryptException("尾部无法识别")
        assertFallsBackToPlain()
        assertEquals(1, decryptor.closed)
    }

    @Test
    fun `会话创建失败时回退明文且不请求文件`() = runTest {
        decryptor.openFails = true
        assertFallsBackToPlain()
        assertTrue(streamRequests.isEmpty())
    }

    @Test
    fun `校验失败且无明文时返回失败`() = runTest {
        login()
        streamStatus = 404
        encryptedGrants = mapOf(encrypted("F0M0MEDIA.mflac"))

        val result = songUrl(UnifiedAudioQuality.LOSSLESS)

        assertTrue(result.exceptionOrNull() is AppError.BizError)
        assertEquals(1, decryptor.closed)
    }

    @Test
    fun `校验失败的日志不含 ekey 与链接查询串`() = runTest {
        decryptor.lengthError = IllegalStateException("bad key SECRET_EKEY")
        val captured = ByteArrayOutputStream()
        val originalErr = System.err
        System.setErr(PrintStream(captured, true))
        try {
            assertFallsBackToPlain()
        } finally {
            System.setErr(originalErr)
        }

        val log = captured.toString()
        assertTrue(log.contains("IllegalStateException"))
        assertFalse(log.contains("SECRET_EKEY"))
        assertFalse(log.contains("vkey="))
    }

    @Test
    fun `allowEncrypted 为 false 时跳过加密取链直接返回明文`() = runTest {
        login()
        plainGrants = mapOf(plain("M800MEDIA.mp3"))
        encryptedGrants = mapOf(encrypted("F0M0MEDIA.mflac"))

        val result = service.getSongUrl(
            songMid = "SONG",
            quality = UnifiedAudioQuality.LOSSLESS,
            mediaMid = "MEDIA",
            allowEncrypted = false
        ).getOrThrow()

        assertFalse(result.encrypted)
        assertEquals(QqFileType.MP3_320, result.fileType)
        assertTrue(methods().none { it.contains("CgiGetEVkey") })
    }

    @Test
    fun encryptedStreamHeaders_fillsDefaultsAndKeepsCallerValues() {
        val filled = QqConfig.encryptedStreamHeaders(mapOf("Cookie" to "a=1"))
        assertEquals("a=1", filled["Cookie"])
        assertEquals(QqConfig.DEFAULT_REFERER, filled["Referer"])
        assertEquals(QqConfig.DEFAULT_USER_AGENT, filled["User-Agent"])

        val kept = QqConfig.encryptedStreamHeaders(mapOf("referer" to "https://x/", "user-agent" to "ua"))
        assertEquals(mapOf("referer" to "https://x/", "user-agent" to "ua"), kept)
    }

    private companion object {
        const val XOR_KEY = 0x5A
        const val TRAILER_BYTES = 32
    }
}
