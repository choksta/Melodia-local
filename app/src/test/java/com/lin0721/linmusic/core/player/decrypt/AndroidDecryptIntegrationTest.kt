package com.lin0721.linmusic.core.player.decrypt

import com.lin0721.linmusic.core.component.ComponentCatalogResult
import com.lin0721.linmusic.core.component.ENCRYPTED_AUDIO_ABI_VERSION
import com.lin0721.linmusic.core.component.ENCRYPTED_AUDIO_COMPONENT_ID
import com.lin0721.linmusic.core.component.ENCRYPTED_AUDIO_REQUIREMENT
import com.lin0721.linmusic.core.component.parseComponentCatalog
import com.lin0721.linmusic.core.decrypt.DecryptException
import com.lin0721.linmusic.core.decrypt.EncryptedAudioDecryptor
import com.lin0721.linmusic.core.decrypt.UnavailableAudioDecryptor
import com.lin0721.linmusic.di.qqModule
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.koin.dsl.koinApplication
import org.koin.dsl.module

class AndroidDecryptIntegrationTest {

    @Test
    fun `parses encrypted audio component catalog by abi priority`() {
        val sha = "a".repeat(64)
        val json = """
            {
              "format": 1,
              "components": [
                {
                  "id": "$ENCRYPTED_AUDIO_COMPONENT_ID",
                  "version": "1.2.0",
                  "abi": $ENCRYPTED_AUDIO_ABI_VERSION,
                  "minAppVersion": "2.4.0",
                  "files": {
                    "armeabi-v7a": { "url": "https://example.com/v7.so", "sha256": "$sha", "size": 1024 },
                    "arm64-v8a": { "url": "https://example.com/v8.so", "sha256": "$sha", "size": 2048 }
                  }
                }
              ]
            }
        """.trimIndent()

        val result = parseComponentCatalog(
            jsonText = json,
            requirement = ENCRYPTED_AUDIO_REQUIREMENT,
            platformKeys = listOf("arm64-v8a", "armeabi-v7a"),
            appVersion = "2.5.0"
        )
        assertTrue(result is ComponentCatalogResult.Success)
        val manifest = (result as ComponentCatalogResult.Success).manifest
        assertEquals("1.2.0", manifest.version)
        assertEquals("arm64-v8a", manifest.file.abi)
        assertEquals(2048L, manifest.file.sizeBytes)
    }

    @Test
    fun `rejects encrypted audio component with mismatched abi`() {
        val sha = "b".repeat(64)
        val json = """
            {
              "format": 1,
              "components": [
                {
                  "id": "$ENCRYPTED_AUDIO_COMPONENT_ID",
                  "version": "1.0.0",
                  "abi": 99,
                  "files": {
                    "arm64-v8a": { "url": "https://example.com/v8.so", "sha256": "$sha", "size": 1024 }
                  }
                }
              ]
            }
        """.trimIndent()

        val result = parseComponentCatalog(json, ENCRYPTED_AUDIO_REQUIREMENT, listOf("arm64-v8a"), "2.5.0")
        assertTrue(result is ComponentCatalogResult.Failure)
    }

    @Test
    fun `koin module after qqModule overrides EncryptedAudioDecryptor`() {
        val fakeOps = object : DecryptNativeOps {
            override fun abiVersion(): Int = ENCRYPTED_AUDIO_ABI_VERSION
            override fun open(ekey: ByteArray): Long = 10L
            override fun lastOpenError(): Int = 0
            override fun decrypt(handle: Long, offset: Long, buf: ByteArray, off: Int, len: Int): Int = 0
            override fun audioLength(handle: Long, fileSize: Long, tail: ByteArray): Long = fileSize
            override fun close(handle: Long) {}
        }
        val overrideModule = module {
            single<EncryptedAudioDecryptor> {
                AndroidEncryptedAudioDecryptor(availabilityProvider = { true }, nativeOps = fakeOps)
            }
        }
        val koin = koinApplication {
            modules(qqModule, overrideModule)
        }.koin

        val resolved = koin.get<EncryptedAudioDecryptor>()
        assertTrue(resolved is AndroidEncryptedAudioDecryptor)
        assertFalse(resolved is UnavailableAudioDecryptor)
        assertTrue(resolved.isAvailable)
        koin.close()
    }

    @Test
    fun `android decryptor handles abi mismatch and idempotent close`() {
        var closeCalls = 0
        var lastError = 4
        val badAbiOps = object : DecryptNativeOps {
            override fun abiVersion(): Int = 2
            override fun open(ekey: ByteArray): Long = 1L
            override fun lastOpenError(): Int = lastError
            override fun decrypt(handle: Long, offset: Long, buf: ByteArray, off: Int, len: Int): Int = 0
            override fun audioLength(handle: Long, fileSize: Long, tail: ByteArray): Long = fileSize
            override fun close(handle: Long) {}
        }
        val badDecryptor = AndroidEncryptedAudioDecryptor({ true }, badAbiOps)
        assertFalse(badDecryptor.isAvailable)
        assertNull(badDecryptor.open("key"))

        val goodOps = object : DecryptNativeOps {
            override fun abiVersion(): Int = ENCRYPTED_AUDIO_ABI_VERSION
            override fun open(ekey: ByteArray): Long = if (String(ekey) == "fail") 0L else 7L
            override fun lastOpenError(): Int = lastError
            override fun decrypt(handle: Long, offset: Long, buf: ByteArray, off: Int, len: Int): Int = 0
            override fun audioLength(handle: Long, fileSize: Long, tail: ByteArray): Long = fileSize
            override fun close(handle: Long) {
                closeCalls++
            }
        }
        val decryptor = AndroidEncryptedAudioDecryptor({ true }, goodOps)
        assertNull(decryptor.open("fail"))
        val session = decryptor.open("ok")
        assertNotNull(session)
        session!!.close()
        session.close()
        assertEquals(1, closeCalls)
        try {
            session.decrypt(0L, ByteArray(4), 0, 4)
            assertTrue("Should throw after close", false)
        } catch (_: DecryptException) {
            // 预期抛错
        }
    }
}
