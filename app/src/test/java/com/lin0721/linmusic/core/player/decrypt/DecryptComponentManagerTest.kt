package com.lin0721.linmusic.core.player.decrypt

import android.content.ContextWrapper
import com.lin0721.linmusic.core.component.ENCRYPTED_AUDIO_ABI_VERSION
import com.lin0721.linmusic.core.component.ENCRYPTED_AUDIO_COMPONENT_ID
import com.lin0721.linmusic.core.player.component.NativeComponentState
import com.lin0721.linmusic.core.plugin.PluginPackage
import kotlinx.coroutines.test.runTest
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.io.File
import java.nio.file.Files

class DecryptComponentManagerTest {

    private lateinit var tempDir: File

    @Before
    fun setUp() {
        tempDir = Files.createTempDirectory("mdc_mgr_test_").toFile()
    }

    @After
    fun tearDown() {
        tempDir.deleteRecursively()
    }

    private fun fakeContext(): ContextWrapper = object : ContextWrapper(null) {
        override fun getFilesDir(): File = tempDir
    }

    private fun catalogJson(version: String, url: String, payload: ByteArray): String {
        val tmp = File(tempDir, "hash_$version.bin").apply { writeBytes(payload) }
        val sha = PluginPackage.sha256(tmp)
        tmp.delete()
        return """
            {
              "format": 1,
              "components": [
                {
                  "id": "$ENCRYPTED_AUDIO_COMPONENT_ID",
                  "version": "$version",
                  "abi": $ENCRYPTED_AUDIO_ABI_VERSION,
                  "files": {
                    "arm64-v8a": {
                      "url": "$url",
                      "sha256": "$sha",
                      "size": ${payload.size}
                    }
                  }
                }
              ]
            }
        """.trimIndent()
    }

    private fun fakeHttpsClient(routes: Map<String, ByteArray>): OkHttpClient =
        OkHttpClient.Builder()
            .addInterceptor { chain ->
                val req = chain.request()
                val body = routes[req.url.toString()]
                    ?: return@addInterceptor Response.Builder()
                        .request(req)
                        .protocol(Protocol.HTTP_1_1)
                        .code(404)
                        .message("Not Found")
                        .body(ByteArray(0).toResponseBody(null))
                        .build()
                Response.Builder()
                    .request(req)
                    .protocol(Protocol.HTTP_1_1)
                    .code(200)
                    .message("OK")
                    .body(body.toResponseBody("application/octet-stream".toMediaType()))
                    .build()
            }
            .build()

    @Test
    fun `versioned library name sanitizes unsafe characters`() {
        assertEquals("libmdc-1.2.3.so", versionedDecryptLibraryName("1.2.3"))
        assertEquals("libmdc-1.2.3_beta_1.so", versionedDecryptLibraryName("1.2.3/beta:1"))
        assertEquals("libmdc-unknown.so", versionedDecryptLibraryName("  ...  "))
    }

    @Test
    fun `fresh install loads immediately and update requires restart`() = runTest {
        val catalogUrl = "https://catalog.test/index.json"
        val v1Url = "https://catalog.test/libmdc-1.0.0.so"
        val v2Url = "https://catalog.test/libmdc-1.1.0.so"
        val v1Bytes = "fake-so-v1".toByteArray()
        val v2Bytes = "fake-so-v2-longer".toByteArray()

        val routes = mutableMapOf(
            catalogUrl to catalogJson("1.0.0", v1Url, v1Bytes).toByteArray(),
            v1Url to v1Bytes,
            v2Url to v2Bytes
        )
        var loadedPath: String? = null
        val manager = DecryptComponentManager(
            context = fakeContext(),
            componentDir = tempDir,
            catalogUrl = catalogUrl,
            httpClient = fakeHttpsClient(routes),
            supportedAbisProvider = { listOf("arm64-v8a") },
            appVersionProvider = { "2.5.0" },
            libraryLoader = { path ->
                loadedPath = path
                true
            },
            loadErrorProvider = { null },
            loadedPathProvider = { loadedPath }
        )

        assertTrue(manager.installOrUpdate())
        val v1File = File(tempDir, "libmdc-1.0.0.so")
        assertTrue(v1File.isFile)
        assertEquals(v1File.absolutePath, loadedPath)
        assertTrue(manager.state.value is NativeComponentState.Installed)
        assertFalse(manager.restartRequired.value)
        assertTrue(manager.isUsable)

        routes[catalogUrl] = catalogJson("1.1.0", v2Url, v2Bytes).toByteArray()
        assertTrue(manager.installOrUpdate())
        val v2File = File(tempDir, "libmdc-1.1.0.so")
        assertTrue(v2File.isFile)
        assertTrue("运行中旧库文件不应立即删除", v1File.isFile)
        assertEquals(v1File.absolutePath, loadedPath)
        assertTrue(manager.restartRequired.value)
        val state = manager.state.value
        assertTrue(state is NativeComponentState.RestartRequired)
        assertEquals("1.1.0", (state as NativeComponentState.RestartRequired).version)
        assertNull(manager.loadFailureReason.value)
    }

    @Test
    fun `installing compatible version after abi mismatch clears error and marks restart required`() = runTest {
        val catalogUrl = "https://catalog.test/index.json"
        val v2Url = "https://catalog.test/libmdc-1.0.1.so"
        val v2Bytes = "compatible-so".toByteArray()

        val oldFile = File(tempDir, "libmdc-1.0.0.so").apply { writeBytes("bad-abi-so".toByteArray()) }
        File(tempDir, "active.txt").writeText("libmdc-1.0.0.so")
        File(tempDir, "version.txt").writeText("1.0.0")

        var loadedPath: String? = null
        var loadError: String? = null
        val routes = mapOf(
            catalogUrl to catalogJson("1.0.1", v2Url, v2Bytes).toByteArray(),
            v2Url to v2Bytes
        )

        val manager = DecryptComponentManager(
            context = fakeContext(),
            componentDir = tempDir,
            catalogUrl = catalogUrl,
            httpClient = fakeHttpsClient(routes),
            supportedAbisProvider = { listOf("arm64-v8a") },
            appVersionProvider = { "2.5.0" },
            libraryLoader = { path ->
                loadedPath = path
                loadError = "ABI 版本不匹配: 期望 1，实际 2"
                false
            },
            loadErrorProvider = { loadError },
            loadedPathProvider = { loadedPath }
        )

        assertEquals(oldFile.absolutePath, loadedPath)
        assertFalse(manager.isUsable)
        assertEquals("ABI 版本不匹配: 期望 1，实际 2", manager.loadFailureReason.value)

        assertTrue(manager.installOrUpdate())
        assertTrue(manager.restartRequired.value)
        assertNull(manager.loadFailureReason.value)
        assertFalse(manager.isUsable)
        val state = manager.state.value
        assertTrue(state is NativeComponentState.RestartRequired)
        assertEquals("1.0.1", (state as NativeComponentState.RestartRequired).version)
    }

    @Test
    fun `startup cleans up stale old library and temp files`() {
        val staleOld = File(tempDir, "libmdc-1.0.0.so").apply { writeBytes("old".toByteArray()) }
        val legacyFile = File(tempDir, "libmdc.so").apply { writeBytes("legacy".toByteArray()) }
        val staleTmp = File(tempDir, "libmdc-1.1.0.so.tmp").apply { writeBytes("tmp".toByteArray()) }
        val activeFile = File(tempDir, "libmdc-1.1.0.so").apply { writeBytes("active".toByteArray()) }
        File(tempDir, "active.txt").writeText("libmdc-1.1.0.so")
        File(tempDir, "version.txt").writeText("1.1.0")

        var loadedPath: String? = null
        val manager = DecryptComponentManager(
            context = fakeContext(),
            componentDir = tempDir,
            catalogUrl = "https://catalog.test/index.json",
            httpClient = fakeHttpsClient(emptyMap()),
            supportedAbisProvider = { listOf("arm64-v8a") },
            appVersionProvider = { "2.5.0" },
            libraryLoader = { path ->
                loadedPath = path
                true
            },
            loadErrorProvider = { null },
            loadedPathProvider = { loadedPath }
        )

        assertFalse(staleOld.exists())
        assertFalse(legacyFile.exists())
        assertFalse(staleTmp.exists())
        assertTrue(activeFile.exists())
        assertEquals(activeFile.absolutePath, loadedPath)
        assertTrue(manager.isUsable)
        assertTrue(manager.state.value is NativeComponentState.Installed)
    }
}
