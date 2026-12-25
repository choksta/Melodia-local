package com.lin0721.linmusic.di

import com.lin0721.linmusic.core.auth.UserPreferences
import com.lin0721.linmusic.core.captcha.PlatformCaptchaBroker
import com.lin0721.linmusic.core.kugou.KugouAlbumService
import com.lin0721.linmusic.core.kugou.KugouArtistLink
import com.lin0721.linmusic.core.kugou.KugouArtistService
import com.lin0721.linmusic.core.kugou.KugouAudioMeta
import com.lin0721.linmusic.core.kugou.KugouAuthProvider
import com.lin0721.linmusic.core.kugou.KugouAuthService
import com.lin0721.linmusic.core.kugou.KugouCloudService
import com.lin0721.linmusic.core.kugou.KugouCommentService
import com.lin0721.linmusic.core.kugou.KugouConfig
import com.lin0721.linmusic.core.kugou.KugouDeviceStore
import com.lin0721.linmusic.core.kugou.KugouDiscoverService
import com.lin0721.linmusic.core.kugou.KugouGatewayClient
import com.lin0721.linmusic.core.kugou.KugouHashLookup
import com.lin0721.linmusic.core.kugou.KugouLikeService
import com.lin0721.linmusic.core.kugou.KugouPlaybackService
import com.lin0721.linmusic.core.kugou.KugouPlaylistService
import com.lin0721.linmusic.core.kugou.KugouSearchService
import com.lin0721.linmusic.core.kugou.KugouTrackLinkResolver
import com.lin0721.linmusic.core.kugou.verifyKugouChallenge
import com.lin0721.linmusic.core.log.AppLogger
import com.lin0721.linmusic.core.platform.PlatformEnablement
import com.lin0721.linmusic.core.platform.repository.KugouPlatformAlbumRepository
import com.lin0721.linmusic.core.platform.repository.KugouPlatformArtistRepository
import com.lin0721.linmusic.core.platform.repository.KugouPlatformCloudRepository
import com.lin0721.linmusic.core.platform.repository.KugouPlatformCommentRepository
import com.lin0721.linmusic.core.platform.repository.KugouPlatformDiscoverRepository
import com.lin0721.linmusic.core.platform.repository.KugouPlatformLibraryRepository
import com.lin0721.linmusic.core.platform.repository.KugouPlatformPlaylistRepository
import com.lin0721.linmusic.core.platform.repository.KugouPlatformSearchRepository
import com.lin0721.linmusic.core.player.KugouPlaybackProvider
import com.lin0721.linmusic.core.preferences.SettingsPreferences
import com.lin0721.linmusic.core.source.MusicPlatform
import kotlinx.coroutines.flow.first
import org.koin.dsl.module

// 酷狗独立网络/加密/鉴权/播放/业务服务与平台仓库
val kugouModule = module {
    val isKugouEnabled: org.koin.core.scope.Scope.() -> (suspend () -> Boolean) = {
        { getOrNull<PlatformEnablement>()?.isEnabled(MusicPlatform.KUGOU) ?: true }
    }

    single {
        KugouConfig(
            modeSynchronizer = {
                getOrNull<SettingsPreferences>()?.kugouClientMode?.first() ?: KugouConfig().mode
            }
        )
    }
    single { KugouDeviceStore(get<UserPreferences>().preferencesDataStore) }
    single { PlatformCaptchaBroker() }
    single {
        KugouGatewayClient(
            config = get(),
            deviceStore = get(),
            userPreferences = get(),
            riskVerifier = { challenge ->
                verifyKugouChallenge(
                    challenge = challenge,
                    authService = get<KugouAuthService>(),
                    broker = get<PlatformCaptchaBroker>()
                )
            }
        )
    }
    single { KugouAuthService(get(), get(), get(), get()) }
    single { KugouAuthProvider(get()) }
    single {
        KugouPlaybackService(
            config = get(),
            deviceStore = get(),
            gatewayClient = get(),
            userPreferences = get(),
            verifyPlaybackAuth = { account -> get<KugouAuthService>().verifyPlaybackAuth(account) }
        )
    }
    single { KugouLikeService(get(), get()) }
    single { KugouPlaylistService(get(), get(), get()) }
    single { KugouSearchService(get(), get()) }
    single { KugouArtistService(get(), get(), get(), get()) }
    single { KugouAlbumService(get()) }
    single {
        val playback = get<KugouPlaybackService>()
        val album = get<KugouAlbumService>()
        KugouTrackLinkResolver(
            // /v1/audio/audio 不返回专辑信息（实测），专辑 id 取 privilege/lite
            lookupHash = { hash ->
                val result = playback.getPrivilegeLite(listOf(hash))
                val item = result.getOrNull()?.firstOrNull()
                AppLogger.d(
                    "KugouTrackLink",
                    "privilege hash=$hash album=${item?.albumId} mix=${item?.mixSongId} albumAudio=${item?.albumAudioId} 失败=${result.exceptionOrNull()?.message}"
                )
                item?.let {
                    KugouHashLookup(
                        albumId = it.albumId,
                        mixSongId = it.mixSongId.takeIf { id -> id > 0L } ?: it.albumAudioId,
                        albumName = it.albumName.takeIf { name -> name.isNotBlank() }
                    )
                }
            },
            authorsOfAlbum = { albumId ->
                album.getAlbumDetail(albumId).getOrNull()?.authors.orEmpty()
                    .map { KugouArtistLink(id = it.id, name = it.name) }
            },
            audioMetaOfMix = { mixSongId ->
                album.getAudioMeta(mixSongId).getOrNull()?.let { meta ->
                    KugouAudioMeta(
                        albumId = meta.albumId,
                        authors = meta.authors.map { KugouArtistLink(id = it.id, name = it.name) },
                        albumName = meta.albumName.takeIf { it.isNotBlank() }
                    )
                }
            }
        )
    }
    single { KugouCommentService(get(), get(), get(), get()) }
    single { KugouDiscoverService(get(), get(), get(), get()) }
    single { KugouCloudService(get(), get(), get(), get()) }
    single {
        KugouPlaybackProvider(
            playbackService = get(),
            lyricsCache = getOrNull(),
            isEnabled = isKugouEnabled(),
            cloudService = get()
        )
    }

    single { KugouPlatformLibraryRepository(get(), get(), get(), isKugouEnabled()) }
    single { KugouPlatformPlaylistRepository(get(), isKugouEnabled()) }
    single { KugouPlatformSearchRepository(searchService = get(), contentFilter = getOrNull(), isEnabled = isKugouEnabled()) }
    single { KugouPlatformArtistRepository(get(), isKugouEnabled()) }
    single { KugouPlatformAlbumRepository(get(), isKugouEnabled()) }
    single { KugouPlatformCommentRepository(get(), get(), isKugouEnabled()) }
    single { KugouPlatformDiscoverRepository(get(), isKugouEnabled()) }
    single { KugouPlatformCloudRepository(get(), isKugouEnabled()) }
}
