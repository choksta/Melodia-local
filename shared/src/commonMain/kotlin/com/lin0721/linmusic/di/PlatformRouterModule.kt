package com.lin0721.linmusic.di

import com.lin0721.linmusic.core.auth.NeteaseAuthProvider
import com.lin0721.linmusic.core.auth.PlatformSessionRegistry
import com.lin0721.linmusic.core.kugou.KugouAuthProvider
import com.lin0721.linmusic.core.qq.QqAuthProvider
import com.lin0721.linmusic.core.qq.QqPlaybackProvider
import com.lin0721.linmusic.core.librarystore.RecentStore
import com.lin0721.linmusic.core.platform.PlatformEnablement
import com.lin0721.linmusic.core.platform.repository.ArtistAvatarResolver
import com.lin0721.linmusic.core.platform.repository.KugouPlatformAlbumRepository
import com.lin0721.linmusic.core.platform.repository.KugouPlatformArtistRepository
import com.lin0721.linmusic.core.platform.repository.KugouPlatformCloudRepository
import com.lin0721.linmusic.core.platform.repository.KugouPlatformCommentRepository
import com.lin0721.linmusic.core.platform.repository.KugouPlatformDiscoverRepository
import com.lin0721.linmusic.core.platform.repository.KugouPlatformLibraryRepository
import com.lin0721.linmusic.core.platform.repository.KugouPlatformPlaylistRepository
import com.lin0721.linmusic.core.platform.repository.KugouPlatformSearchRepository
import com.lin0721.linmusic.core.platform.repository.NeteasePlatformAlbumRepository
import com.lin0721.linmusic.core.platform.repository.NeteasePlatformArtistRepository
import com.lin0721.linmusic.core.platform.repository.NeteasePlatformCloudRepository
import com.lin0721.linmusic.core.platform.repository.NeteasePlatformCommentRepository
import com.lin0721.linmusic.core.platform.repository.NeteasePlatformDiscoverRepository
import com.lin0721.linmusic.core.platform.repository.NeteasePlatformLibraryRepository
import com.lin0721.linmusic.core.platform.repository.NeteasePlatformPlaylistRepository
import com.lin0721.linmusic.core.platform.repository.NeteasePlatformSearchRepository
import com.lin0721.linmusic.core.platform.repository.PlatformAlbumRepository
import com.lin0721.linmusic.core.platform.repository.PlatformAlbumRouter
import com.lin0721.linmusic.core.platform.repository.PlatformArtistRepository
import com.lin0721.linmusic.core.platform.repository.PlatformArtistRouter
import com.lin0721.linmusic.core.platform.repository.PlatformCloudRepository
import com.lin0721.linmusic.core.platform.repository.PlatformCloudRouter
import com.lin0721.linmusic.core.platform.repository.PlatformCommentRepository
import com.lin0721.linmusic.core.platform.repository.PlatformCommentRouter
import com.lin0721.linmusic.core.platform.repository.PlatformDiscoverRepository
import com.lin0721.linmusic.core.platform.repository.PlatformDiscoverRouter
import com.lin0721.linmusic.core.platform.repository.PlatformLibraryRepository
import com.lin0721.linmusic.core.platform.repository.PlatformLibraryRouter
import com.lin0721.linmusic.core.platform.repository.PlatformPlaylistRepository
import com.lin0721.linmusic.core.platform.repository.PlatformPlaylistRouter
import com.lin0721.linmusic.core.platform.repository.PlatformSearchRepository
import com.lin0721.linmusic.core.platform.repository.PlatformSearchRouter
import com.lin0721.linmusic.core.platform.repository.QqPlatformAlbumRepository
import com.lin0721.linmusic.core.platform.repository.QqPlatformArtistRepository
import com.lin0721.linmusic.core.platform.repository.QqPlatformCommentRepository
import com.lin0721.linmusic.core.platform.repository.QqPlatformDiscoverRepository
import com.lin0721.linmusic.core.platform.repository.QqPlatformLibraryRepository
import com.lin0721.linmusic.core.platform.repository.QqPlatformPlaylistRepository
import com.lin0721.linmusic.core.platform.repository.QqPlatformSearchRepository
import com.lin0721.linmusic.core.player.KugouPlaybackProvider
import com.lin0721.linmusic.core.player.PlatformPlaybackRouter
import com.lin0721.linmusic.core.player.data.PlaybackRepository
import com.lin0721.linmusic.core.player.data.PlaybackRepositoryImpl
import com.lin0721.linmusic.core.preferences.SettingsPreferences
import com.lin0721.linmusic.core.source.MusicPlatform
import com.lin0721.linmusic.feature.playlist.domain.UpdatePlaylistCoverUseCase
import org.koin.dsl.module

// 跨平台启用态、会话/播放路由与八大业务路由注册表
val platformRouterModule = module {
    single { PlatformEnablement(getOrNull<SettingsPreferences>()) }

    single {
        PlatformPlaybackRouter(
            providers = listOfNotNull(
                getOrNull<KugouPlaybackProvider>(),
                getOrNull<QqPlaybackProvider>()
            ),
            playbackPreferences = getOrNull(),
            userPreferences = getOrNull(),
            recentStoreProvider = { getOrNull<RecentStore>() },
            enablement = get()
        )
    }

    single { NeteaseAuthProvider(get()) }
    single {
        PlatformSessionRegistry(
            providers = listOfNotNull(
                get<NeteaseAuthProvider>(),
                getOrNull<KugouAuthProvider>(),
                getOrNull<QqAuthProvider>()
            )
        )
    }

    single { NeteasePlatformLibraryRepository(get(), get(), get()) }
    single {
        PlatformLibraryRouter(
            repositories = buildMap {
                put(MusicPlatform.NETEASE, get<NeteasePlatformLibraryRepository>())
                getOrNull<KugouPlatformLibraryRepository>()?.let { put(MusicPlatform.KUGOU, it) }
                getOrNull<QqPlatformLibraryRepository>()?.let { put(MusicPlatform.QQ, it) }
            },
            enablement = get()
        )
    }
    single<PlatformLibraryRepository> { get<PlatformLibraryRouter>() }

    single {
        NeteasePlatformPlaylistRepository(
            playlistRepository = get(),
            createRepository = get(),
            playerRepository = get(),
            coverUploader = { playlistId, imageBytes ->
                getOrNull<UpdatePlaylistCoverUseCase>()?.invoke(playlistId, imageBytes)
                    ?: Result.failure(IllegalStateException("未注册网易云封面上传用例"))
            }
        )
    }
    single {
        PlatformPlaylistRouter(
            repositories = buildMap {
                put(MusicPlatform.NETEASE, get<NeteasePlatformPlaylistRepository>())
                getOrNull<KugouPlatformPlaylistRepository>()?.let { put(MusicPlatform.KUGOU, it) }
                getOrNull<QqPlatformPlaylistRepository>()?.let { put(MusicPlatform.QQ, it) }
            },
            externalStore = get(),
            enablement = get()
        )
    }
    single<PlatformPlaylistRepository> { get<PlatformPlaylistRouter>() }

    single { NeteasePlatformSearchRepository(get()) }
    single {
        PlatformSearchRouter(
            repositories = buildMap {
                put(MusicPlatform.NETEASE, get<NeteasePlatformSearchRepository>())
                getOrNull<KugouPlatformSearchRepository>()?.let { put(MusicPlatform.KUGOU, it) }
                getOrNull<QqPlatformSearchRepository>()?.let { put(MusicPlatform.QQ, it) }
            },
            enablement = get()
        )
    }
    single<PlatformSearchRepository> { get<PlatformSearchRouter>() }

    single { NeteasePlatformArtistRepository(get()) }
    single {
        PlatformArtistRouter(
            repositories = buildMap {
                put(MusicPlatform.NETEASE, get<NeteasePlatformArtistRepository>())
                getOrNull<KugouPlatformArtistRepository>()?.let { put(MusicPlatform.KUGOU, it) }
                getOrNull<QqPlatformArtistRepository>()?.let { put(MusicPlatform.QQ, it) }
            },
            enablement = get()
        )
    }
    single<PlatformArtistRepository> { get<PlatformArtistRouter>() }
    single { ArtistAvatarResolver(get()) }

    single { NeteasePlatformAlbumRepository(get()) }
    single {
        PlatformAlbumRouter(
            repositories = buildMap {
                put(MusicPlatform.NETEASE, get<NeteasePlatformAlbumRepository>())
                getOrNull<KugouPlatformAlbumRepository>()?.let { put(MusicPlatform.KUGOU, it) }
                getOrNull<QqPlatformAlbumRepository>()?.let { put(MusicPlatform.QQ, it) }
            },
            enablement = get()
        )
    }
    single<PlatformAlbumRepository> { get<PlatformAlbumRouter>() }

    single { NeteasePlatformCommentRepository(get()) }
    single {
        val qqComments = get<QqPlatformCommentRepository>()
        PlatformCommentRouter(
            repositories = buildMap {
                put(MusicPlatform.NETEASE, get<NeteasePlatformCommentRepository>())
                getOrNull<KugouPlatformCommentRepository>()?.let { put(MusicPlatform.KUGOU, it) }
                put(MusicPlatform.QQ, qqComments)
                put(MusicPlatform.KUWO, qqComments)
                put(MusicPlatform.MIGU, qqComments)
                put(MusicPlatform.LX, qqComments)
            },
            enablement = get()
        )
    }
    single<PlatformCommentRepository> { get<PlatformCommentRouter>() }

    single {
        NeteasePlatformDiscoverRepository(
            homeRepository = get(),
            playbackRepository = getOrNull<PlaybackRepository>() ?: get<PlaybackRepositoryImpl>(),
            playlistRepository = get(),
            searchApi = get()
        )
    }
    single {
        PlatformDiscoverRouter(
            repositories = buildMap {
                put(MusicPlatform.NETEASE, get<NeteasePlatformDiscoverRepository>())
                getOrNull<KugouPlatformDiscoverRepository>()?.let { put(MusicPlatform.KUGOU, it) }
                getOrNull<QqPlatformDiscoverRepository>()?.let { put(MusicPlatform.QQ, it) }
            },
            enablement = get()
        )
    }
    single<PlatformDiscoverRepository> { get<PlatformDiscoverRouter>() }

    single { NeteasePlatformCloudRepository(get()) }
    single {
        PlatformCloudRouter(
            repositories = buildMap {
                put(MusicPlatform.NETEASE, get<NeteasePlatformCloudRepository>())
                getOrNull<KugouPlatformCloudRepository>()?.let { put(MusicPlatform.KUGOU, it) }
            },
            enablement = get()
        )
    }
    single<PlatformCloudRepository> { get<PlatformCloudRouter>() }
}
