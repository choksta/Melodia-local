package com.lin0721.linmusic.di

import com.lin0721.linmusic.core.auth.SessionMonitor
import com.lin0721.linmusic.core.decrypt.EncryptedAudioDecryptor
import com.lin0721.linmusic.core.decrypt.UnavailableAudioDecryptor
import com.lin0721.linmusic.core.platform.PlatformEnablement
import com.lin0721.linmusic.core.platform.repository.QqPlatformAlbumRepository
import com.lin0721.linmusic.core.platform.repository.QqPlatformArtistRepository
import com.lin0721.linmusic.core.platform.repository.QqPlatformCommentRepository
import com.lin0721.linmusic.core.platform.repository.QqPlatformDiscoverRepository
import com.lin0721.linmusic.core.platform.repository.QqPlatformLibraryRepository
import com.lin0721.linmusic.core.platform.repository.QqPlatformPlaylistRepository
import com.lin0721.linmusic.core.platform.repository.QqPlatformSearchRepository
import com.lin0721.linmusic.core.player.data.QqLyricsClient
import com.lin0721.linmusic.core.qq.QqAlbumService
import com.lin0721.linmusic.core.qq.QqArtistService
import com.lin0721.linmusic.core.qq.QqAuthProvider
import com.lin0721.linmusic.core.qq.QqAuthService
import com.lin0721.linmusic.core.qq.QqCgiClient
import com.lin0721.linmusic.core.qq.QqCommentService
import com.lin0721.linmusic.core.qq.QqConfig
import com.lin0721.linmusic.core.qq.QqDiscoverService
import com.lin0721.linmusic.core.qq.QqLikeService
import com.lin0721.linmusic.core.qq.QqPlaybackProvider
import com.lin0721.linmusic.core.qq.QqPlaybackService
import com.lin0721.linmusic.core.qq.QqPlaylistService
import com.lin0721.linmusic.core.qq.QqSearchService
import com.lin0721.linmusic.core.source.MusicPlatform
import org.koin.dsl.module

// QQ 音乐独立 Web 协议网络、鉴权、播放与目录模块
val qqModule = module {
    val isQqEnabled: org.koin.core.scope.Scope.() -> (suspend () -> Boolean) = {
        { getOrNull<PlatformEnablement>()?.isEnabled(MusicPlatform.QQ) ?: true }
    }

    single { QqConfig() }
    single { QqCgiClient(get(), get()) }
    single { QqAuthService(cgiClient = get(), captchaBroker = getOrNull()) }
    single { QqAuthProvider(get()) }
    // 平台模块须排在 qqModule 之后才能覆盖
    single<EncryptedAudioDecryptor> { UnavailableAudioDecryptor }
    single { QqPlaybackService(get(), get(), get()) }
    single { QqSearchService(get()) }
    single { QqArtistService(get(), get()) }
    single { QqAlbumService(get(), get()) }
    single {
        QqPlaylistService(
            cgiClient = get(),
            userPreferences = get(),
            renewSession = { account -> getOrNull<SessionMonitor>()?.renewPlatformSession(account) }
        )
    }
    single { QqLikeService(get(), get(), get()) }
    single { QqDiscoverService(get(), get()) }
    single { QqCommentService(get(), get(), isQqEnabled()) }
    single {
        QqPlaybackProvider(
            playbackService = get(),
            lyricsClient = getOrNull<QqLyricsClient>() ?: QqLyricsClient(),
            isEnabled = isQqEnabled()
        )
    }
    single {
        QqPlatformSearchRepository(
            searchService = get(),
            contentFilter = getOrNull(),
            isEnabled = isQqEnabled()
        )
    }
    single {
        QqPlatformArtistRepository(
            artistService = get(),
            isEnabled = isQqEnabled()
        )
    }
    single {
        QqPlatformAlbumRepository(
            albumService = get(),
            isEnabled = isQqEnabled()
        )
    }
    single {
        QqPlatformLibraryRepository(
            playlistService = get(),
            isEnabled = isQqEnabled()
        )
    }
    single {
        QqPlatformDiscoverRepository(
            discoverService = get(),
            isEnabled = isQqEnabled()
        )
    }
    single {
        QqPlatformPlaylistRepository(
            playlistService = get(),
            playbackService = get(),
            isEnabled = isQqEnabled()
        )
    }
    single {
        QqPlatformCommentRepository(
            commentService = get(),
            albumService = get(),
            playbackService = get(),
            isEnabled = isQqEnabled()
        )
    }
}
