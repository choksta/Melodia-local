package com.lin0721.linmusic.desktop.di

import com.lin0721.linmusic.core.auth.UserPreferences
import com.lin0721.linmusic.core.decrypt.EncryptedAudioDecryptor
import com.lin0721.linmusic.core.preferences.PreferencesStores
import com.lin0721.linmusic.core.qq.QqPlaybackService
import com.lin0721.linmusic.desktop.player.decrypt.DesktopEncryptedAudioComponentManager
import com.lin0721.linmusic.desktop.player.decrypt.DesktopEncryptedAudioDecryptor
import com.lin0721.linmusic.di.networkModule
import com.lin0721.linmusic.di.qqModule
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test
import org.koin.dsl.koinApplication
import org.koin.dsl.module
import java.io.File
import java.nio.file.Files

class EncryptedAudioKoinOverrideTest {

    @Test
    fun `desktopEncryptedAudioModule 排在 qqModule 之后可覆盖默认绑定`() {
        val tempDir = Files.createTempDirectory("melodia-koin-test").toFile()
        val app = koinApplication {
            modules(
                module {
                    single { UserPreferences(PreferencesStores.get(File(tempDir, "user.preferences_pb"))) }
                },
                networkModule,
                qqModule,
                desktopEncryptedAudioModule
            )
        }
        try {
            val resolved = app.koin.get<EncryptedAudioDecryptor>()
            val manager = app.koin.get<DesktopEncryptedAudioComponentManager>()
            assertTrue(resolved is DesktopEncryptedAudioDecryptor)
            assertSame(manager.decryptor, resolved)

            val service = app.koin.get<QqPlaybackService>()
            val field = QqPlaybackService::class.java.getDeclaredField("decryptor").apply { isAccessible = true }
            assertSame(resolved, field.get(service))
        } finally {
            app.close()
            tempDir.deleteRecursively()
        }
    }
}
