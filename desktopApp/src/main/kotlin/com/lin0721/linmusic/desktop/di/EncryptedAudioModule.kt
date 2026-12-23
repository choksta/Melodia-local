package com.lin0721.linmusic.desktop.di

import com.lin0721.linmusic.core.decrypt.EncryptedAudioDecryptor
import com.lin0721.linmusic.desktop.player.decrypt.DesktopEncryptedAudioComponentManager
import com.lin0721.linmusic.desktop.player.decrypt.LocalDecryptProxy
import org.koin.dsl.module

// 须排在 qqModule 之后，以覆盖共享层默认的 UnavailableAudioDecryptor
val desktopEncryptedAudioModule = module {
    single { DesktopEncryptedAudioComponentManager() }
    single<EncryptedAudioDecryptor> { get<DesktopEncryptedAudioComponentManager>().decryptor }
    single { LocalDecryptProxy(get()) }
}
