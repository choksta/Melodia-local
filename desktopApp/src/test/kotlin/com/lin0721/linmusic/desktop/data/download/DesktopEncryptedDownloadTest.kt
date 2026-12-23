package com.lin0721.linmusic.desktop.data.download

import com.lin0721.linmusic.core.decrypt.DecryptSession
import com.lin0721.linmusic.core.decrypt.EncryptedAudioDecryptor
import com.lin0721.linmusic.core.decrypt.UnavailableAudioDecryptor
import com.lin0721.linmusic.core.download.DownloadTrackInfo
import com.lin0721.linmusic.core.download.data.DownloadApi
import com.lin0721.linmusic.core.download.data.DownloadUrlResolver
import com.lin0721.linmusic.core.download.data.SongDownloadUrlRequest
import com.lin0721.linmusic.core.download.data.SongDownloadUrlResponse
import com.lin0721.linmusic.core.platform.TrackId
import com.lin0721.linmusic.core.player.data.PlaybackRepository
import com.lin0721.linmusic.core.player.data.SongPlaybackInfo
import com.lin0721.linmusic.core.preferences.PreferencesStores
import com.lin0721.linmusic.core.preferences.SettingsPreferences
import com.lin0721.linmusic.core.source.MusicPlatform
import com.sun.net.httpserver.HttpServer
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.After
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.io.File
import java.lang.reflect.Proxy
import java.net.InetSocketAddress
import java.nio.file.Files
import java.util.concurrent.CopyOnWriteArrayList

class DesktopEncryptedDownloadTest {

    private lateinit var root: File
    private lateinit var server: HttpServer
    private val requests = CopyOnWriteArrayList<String>()

    private val plainAudio = ByteArray(16_384) { i -> ((i * 17 + 3) and 0xFF).toByte() }
    private val trailer = ByteArray(256) { 0xCC.toByte() }
    private val cipherFile = ByteArray(plainAudio.size + trailer.size) { i ->
        if (i < plainAudio.size) encryptByte(i.toLong(), plainAudio[i]) else trailer[i - plainAudio.size]
    }
    private val downloaders = mutableListOf<DesktopSongDownloader>()

    @Before
    fun setUp() {
        root = Files.createTempDirectory("melodia-enc-dl-test").toFile()
        server = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0)
        server.createContext("/") { ex ->
            val range = ex.requestHeaders.getFirst("Range").orEmpty()
            requests += "${ex.requestURI.path} range=$range referer=${ex.requestHeaders.getFirst("Referer")}"
            val spec = range.removePrefix("bytes=")
            val start = spec.substringBefore('-').toIntOrNull() ?: 0
            val end = spec.substringAfter('-', "").toIntOrNull()?.let { minOf(it, cipherFile.size - 1) } ?: (cipherFile.size - 1)
            val len = end - start + 1
            ex.responseHeaders.set("Content-Range", "bytes $start-$end/${cipherFile.size}")
            ex.sendResponseHeaders(206, len.toLong())
            ex.responseBody.use { it.write(cipherFile, start, len) }
        }
        server.start()
    }

    @After
    fun tearDown() {
        runBlocking { downloaders.toList().forEach { it.shutdown() } }
        downloaders.clear()
        server.stop(0)
        root.deleteRecursively()
    }

    @Test
    fun `加密 mflac 下载按偏移解密截断尾部并保存为 flac`() = runBlocking {
        val (downloader, records, outDir) = createDownloader(OffsetDecryptor)
        val track = qqTrack()
        val id = downloader.enqueueSingle(track, "lossless").toString()
        val finished = awaitTerminal(downloader, id)
        assertEquals(DownloadTaskStatus.SUCCEEDED, finished.status)

        val saved = File(outDir, "Artist - Song.flac")
        assertTrue(saved.isFile)
        assertArrayEquals(plainAudio, saved.readBytes())
        assertTrue(requests.first().contains("range=bytes=0-${plainAudio.size - 1}"))
        assertTrue(requests.first().contains("referer=https://y.qq.com/"))

        val record = records.records.first().single()
        assertEquals(saved.absolutePath, record.mediaStoreUri)
        assertEquals("lossless", record.quality)
    }

    @Test
    fun `断点续传从已写入长度请求区间并按绝对偏移解密`() = runBlocking {
        val tempDir = File(root, "tmp").apply { mkdirs() }
        val resumeOffset = 4_096
        File(tempDir, "dl_12345_lossless_${plainAudio.size}.part").writeBytes(plainAudio.copyOfRange(0, resumeOffset))

        val (downloader, _, outDir) = createDownloader(OffsetDecryptor, tempDir = tempDir)
        val id = downloader.enqueueSingle(qqTrack(), "lossless").toString()
        val finished = awaitTerminal(downloader, id)
        assertEquals(DownloadTaskStatus.SUCCEEDED, finished.status)

        assertTrue(requests.first().contains("range=bytes=$resumeOffset-${plainAudio.size - 1}"))
        val saved = File(outDir, "Artist - Song.flac")
        assertArrayEquals(plainAudio, saved.readBytes())
    }

    @Test
    fun `组件不可用时拒绝保存密文`() = runBlocking {
        val (downloader, _, outDir) = createDownloader(UnavailableAudioDecryptor)
        val id = downloader.enqueueSingle(qqTrack(), "lossless").toString()
        val finished = awaitTerminal(downloader, id)
        assertEquals(DownloadTaskStatus.FAILED, finished.status)
        assertTrue(outDir.listFiles().orEmpty().isEmpty())
    }

    private fun qqTrack() = DownloadTrackInfo(
        songId = 12345L,
        songName = "Song",
        artistName = "Artist",
        albumName = "Album",
        durationMs = 1000L,
        trackId = TrackId.of(MusicPlatform.QQ, "001SONG")
    )

    private suspend fun awaitTerminal(downloader: DesktopSongDownloader, taskId: String): DownloadTask =
        withTimeout(10_000L) {
            downloader.tasks.first { list ->
                val task = list.firstOrNull { it.id == taskId }
                task != null && (task.status == DownloadTaskStatus.SUCCEEDED || task.status == DownloadTaskStatus.FAILED)
            }.first { it.id == taskId }
        }

    private fun createDownloader(
        decryptor: EncryptedAudioDecryptor,
        tempDir: File = File(root, "tmp")
    ): Triple<DesktopSongDownloader, DesktopDownloadPreferences, File> {
        val api = object : DownloadApi {
            override suspend fun getSongDownloadUrl(body: SongDownloadUrlRequest) = SongDownloadUrlResponse(code = 200, data = null)
        }
        val repo = Proxy.newProxyInstance(
            PlaybackRepository::class.java.classLoader,
            arrayOf(PlaybackRepository::class.java)
        ) { _, method, _ ->
            if (method.name == "getRawLyrics") flowOf(Result.failure<String>(IllegalStateException("无歌词")))
            else throw UnsupportedOperationException(method.name)
        } as PlaybackRepository
        val settings = SettingsPreferences(PreferencesStores.get(File(root, "settings_${System.nanoTime()}.preferences_pb")))
        val records = DesktopDownloadPreferences(PreferencesStores.get(File(root, "download_${System.nanoTime()}.preferences_pb")))
        val outDir = File(root, "out_${System.nanoTime()}").apply { mkdirs() }
        runBlocking { settings.saveDownloadFolderUri(outDir.absolutePath) }

        val resolver = DownloadUrlResolver(
            official = { id, level -> api.getSongDownloadUrl(SongDownloadUrlRequest(id = id, level = level)) },
            platformResolver = { _, _, _, _ ->
                SongPlaybackInfo(
                    url = "http://127.0.0.1:${server.address.port}/F0M0MEDIA.mflac?vkey=ABC",
                    level = "lossless",
                    encrypted = true,
                    ekey = "SECRET_EKEY",
                    encryptedFileSize = cipherFile.size.toLong(),
                    audioLength = plainAudio.size.toLong()
                )
            }
        )
        val downloader = DesktopSongDownloader(
            downloadApi = api,
            playbackRepository = repo,
            settingsPreferences = settings,
            downloadPreferences = records,
            tempDir = tempDir,
            defaultDir = outDir,
            urlResolver = resolver,
            decryptorProvider = { decryptor }
        )
        downloaders += downloader
        return Triple(downloader, records, outDir)
    }

    private companion object {
        fun encryptByte(offset: Long, b: Byte): Byte =
            (b.toInt() xor ((offset * 13 + 0x5A).toInt() and 0xFF)).toByte()
    }

    private object OffsetDecryptor : EncryptedAudioDecryptor {
        override val isAvailable: Boolean = true
        override fun open(ekey: String): DecryptSession = object : DecryptSession {
            override fun decrypt(offset: Long, buf: ByteArray, off: Int, len: Int) {
                for (i in 0 until len) {
                    buf[off + i] = encryptByte(offset + i, buf[off + i])
                }
            }

            override fun audioLength(fileSize: Long, tail: ByteArray): Long = fileSize
            override fun close() {}
        }
    }
}
