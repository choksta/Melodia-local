package com.lin0721.linmusic.di

import com.lin0721.linmusic.core.source.MusicPlatform
import com.lin0721.linmusic.core.auth.PlatformLoginViewModel
import com.lin0721.linmusic.core.auth.LoginViewModel
import com.lin0721.linmusic.core.kugou.KugouAuthProvider
import com.lin0721.linmusic.feature.settings.ui.AiGuideSettingsViewModel
import com.lin0721.linmusic.core.qq.QqAuthProvider
import com.lin0721.linmusic.core.platform.BrowsablePlatforms
import com.lin0721.linmusic.core.platform.ExternalBrowsablePlatforms
import com.lin0721.linmusic.core.platform.repository.PlatformLibraryRouter
import com.lin0721.linmusic.feature.settings.ui.EqualizerViewModel
import com.lin0721.linmusic.feature.settings.ui.SettingsViewModel
import com.lin0721.linmusic.core.onboarding.OnboardingCoverSource
import com.lin0721.linmusic.feature.onboarding.OnboardingViewModel
import java.io.File
import org.koin.android.ext.koin.androidContext
import com.lin0721.linmusic.feature.home.ui.DailyRecommendViewModel
import com.lin0721.linmusic.feature.home.ui.HomeViewModel
import com.lin0721.linmusic.feature.home.ui.PlatformPersonalFmViewModel
import com.lin0721.linmusic.feature.music.ui.PlatformArtistLibraryViewModel
import com.lin0721.linmusic.feature.music.ui.PlatformCategoryPlaylistsViewModel
import com.lin0721.linmusic.feature.music.ui.PlatformSceneDetailViewModel
import com.lin0721.linmusic.feature.music.ui.PlatformFollowNewViewModel
import com.lin0721.linmusic.feature.music.ui.PlatformMusicViewModel
import com.lin0721.linmusic.feature.music.ui.PlatformNewReleaseViewModel
import com.lin0721.linmusic.feature.music.ui.PlatformRadioViewModel
import com.lin0721.linmusic.feature.music.ui.PlatformRankViewModel
import com.lin0721.linmusic.feature.music.ui.PlatformSceneViewModel
import com.lin0721.linmusic.feature.music.ui.PlatformStyleRecommendViewModel
import com.lin0721.linmusic.feature.music.ui.MusicViewModel
import com.lin0721.linmusic.feature.music.ui.StyleDetailViewModel
import com.lin0721.linmusic.feature.podcast.ui.PodcastCategoryViewModel
import com.lin0721.linmusic.feature.podcast.ui.PodcastHomeViewModel
import com.lin0721.linmusic.feature.podcast.ui.PodcastSubscribedViewModel
import com.lin0721.linmusic.feature.podcast.ui.PodcastToplistViewModel
import com.lin0721.linmusic.feature.podcast.ui.RadioDetailViewModel
import com.lin0721.linmusic.feature.library.ui.LibraryViewModel
import com.lin0721.linmusic.feature.listendata.ui.ListenDataViewModel
import com.lin0721.linmusic.feature.localmusic.ui.LocalMusicViewModel
import com.lin0721.linmusic.feature.localmusic.ui.settings.LocalMusicSettingsViewModel
import com.lin0721.linmusic.feature.localmusic.ui.tageditor.LocalTagEditorViewModel
import com.lin0721.linmusic.feature.newworks.ui.NewWorksViewModel
import com.lin0721.linmusic.feature.player.ui.AiGuideViewModel
import com.lin0721.linmusic.feature.player.ui.PlayerViewModel
import com.lin0721.linmusic.feature.playlist.ui.PlaylistViewModel
import com.lin0721.linmusic.feature.profile.ui.FollowListViewModel
import com.lin0721.linmusic.feature.listentogether.ui.ListenTogetherViewModel
import com.lin0721.linmusic.feature.listentogether.ui.RoomSongPickerViewModel
import com.lin0721.linmusic.feature.message.ui.MessageViewModel
import com.lin0721.linmusic.feature.message.ui.PrivateChatViewModel
import com.lin0721.linmusic.feature.message.ui.ShareToFriendViewModel
import com.lin0721.linmusic.feature.profile.ui.PlatformProfileViewModel
import com.lin0721.linmusic.feature.profile.ui.ProfileViewModel
import com.lin0721.linmusic.feature.recent.ui.RecentPlayViewModel
import com.lin0721.linmusic.feature.cloud.ui.CloudViewModel
import com.lin0721.linmusic.feature.downloads.ui.DownloadsViewModel
import com.lin0721.linmusic.feature.artist.ui.ArtistViewModel
import com.lin0721.linmusic.core.source.PlatformSearchProvider
import com.lin0721.linmusic.feature.search.ui.SearchViewModel
import org.koin.core.module.dsl.viewModel
import org.koin.core.module.dsl.viewModelOf
import org.koin.core.qualifier.named
import org.koin.dsl.module

/**
 * Koin ViewModel 层依赖注入模块
 *
 * 使用 [viewModelOf] 委托自动解析 ViewModel 的构造参数。
 */
val viewModelModule = module {

    viewModel {
        HomeViewModel(
            syncProfileAfterLoginUseCase = get(),
            accountSwitcher = get(),
            playbackRepository = get(),
            homeRepository = get(),
            recentRepository = get(),
            playerManager = get(),
            userPreferences = get(),
            authRepository = get(),
            resourceProvider = get(),
            loadLikedSongIdsUseCase = get(),
            songLikeRepository = get(),
            songCollectDelegate = get(),
            podcastPlayer = get(),
            playlistRepository = get(),
            onlineState = get(),
            userPlaylistRepository = get(),
            songDownloadManager = get(),
            playlistMutationBus = get(),
            settingsPreferences = get(),
            playbackPreferences = get(),
            platformDiscoverRouter = getOrNull(),
            platformPlaylistRouter = getOrNull(),
            platformAlbumRouter = getOrNull(),
            platformLibraryRepository = getOrNull(),
            externalStore = getOrNull(),
            recentStore = getOrNull(),
            libraryListStore = getOrNull()
        )
    }
    viewModelOf(::MusicViewModel)
    BrowsablePlatforms.forEach { platform ->
        viewModel(qualifier = named(platform.name)) {
            PlatformCategoryPlaylistsViewModel(get(), get(), get(), get(), get(), platform = platform, settingsPreferences = getOrNull(), enablement = getOrNull())
        }
    }
    ExternalBrowsablePlatforms.forEach { platform ->
        viewModel(qualifier = named(platform.name)) {
            PlatformMusicViewModel(get(), get(), get(), platform = platform, settingsPreferences = getOrNull(), enablement = getOrNull(), coverCache = get(named(platform.name)))
        }
        viewModel(qualifier = named(platform.name)) {
            PlatformFollowNewViewModel(get(), get(), get(), get(), get(), get(), get(), platform = platform, settingsPreferences = getOrNull(), enablement = getOrNull())
        }
        viewModel(qualifier = named(platform.name)) {
            PlatformRankViewModel(get(), get(), get(), get(), platform = platform, settingsPreferences = getOrNull(), enablement = getOrNull())
        }
        viewModel(qualifier = named(platform.name)) {
            PlatformNewReleaseViewModel(get(), get(), get(), get(), get(), platform = platform, settingsPreferences = getOrNull(), enablement = getOrNull())
        }
        viewModel(qualifier = named(platform.name)) {
            PlatformStyleRecommendViewModel(get(), get(), get(), get(), platform = platform, settingsPreferences = getOrNull(), enablement = getOrNull())
        }
        viewModel(qualifier = named(platform.name)) {
            PlatformPersonalFmViewModel(get(), get(), get(), get(), get(), platform = platform)
        }
        viewModel(qualifier = named(platform.name)) {
            PlatformRadioViewModel(get(), get(), get(), get(), platform = platform, settingsPreferences = getOrNull(), enablement = getOrNull())
        }
        if (platform == MusicPlatform.KUGOU) {
            viewModel(qualifier = named(platform.name)) {
                PlatformSceneViewModel(get(), get(), get(), platform = platform, settingsPreferences = getOrNull(), enablement = getOrNull())
            }
        }
        if (platform == MusicPlatform.QQ) {
            viewModel(qualifier = named(platform.name)) {
                PlatformArtistLibraryViewModel(get(), get(), get(), platform = platform, settingsPreferences = getOrNull(), enablement = getOrNull())
            }
        }
    }
    viewModel { params ->
        PlatformSceneDetailViewModel(
            scene = params.get(),
            discoverRepository = get(),
            playbackController = get(),
            resourceProvider = get(),
            settingsPreferences = getOrNull(),
            enablement = getOrNull()
        )
    }
    viewModel { DailyRecommendViewModel(get(), get(), get(), get(), get(), getOrNull(), artistAvatarResolver = getOrNull()) }
    viewModelOf(::StyleDetailViewModel)
    viewModelOf(::PodcastHomeViewModel)
    viewModelOf(::PodcastSubscribedViewModel)
    viewModelOf(::PodcastCategoryViewModel)
    viewModelOf(::PodcastToplistViewModel)
    viewModelOf(::RadioDetailViewModel)
    // 参数超过 Koin 构造引用的 22 个上限，*Of(::) 会把后面带默认值的参数静默置空，必须显式列出
    viewModel {
        PlaylistViewModel(
            songCollectDelegate = get(),
            syncProfileAfterLoginUseCase = get(),
            loadLikedSongIdsUseCase = get(),
            homeRepository = get(),
            libraryRepository = get(),
            commentRepository = get(),
            playlistRepository = get(),
            songLikeRepository = get(),
            playbackRepository = get(),
            createPlaylistAndAddSongUseCase = get(),
            updatePlaylistCoverUseCase = get(),
            playerManager = get(),
            userPreferences = get(),
            resourceProvider = get(),
            playlistMutationBus = get(),
            searchRepository = get(),
            songDownloadManager = get(),
            offlinePlayability = get(),
            trackBatchActions = get(),
            externalStore = get(),
            pluginContent = get(),
            downloadRecognizer = get(),
            songQualityCache = getOrNull(),
            platformPlaylistRouter = getOrNull(),
            platformAlbumRouter = getOrNull(),
            platformCommentRouter = getOrNull(),
            platformLibraryRouter = getOrNull(),
            platformSearchRouter = getOrNull(),
            settingsPreferences = getOrNull(),
            platformDiscoverRouter = getOrNull(),
            playlistContentStore = getOrNull(),
            libraryListStore = getOrNull(),
            artistAvatarResolver = getOrNull(),
            albumWorkRepository = getOrNull()
        )
    }
    viewModelOf(::ArtistViewModel)
    viewModel {
        SearchViewModel(
            repository = get(),
            historyPreferences = get(),
            playerManager = get(),
            userPreferences = get(),
            resourceProvider = get(),
            songCollectDelegate = get(),
            loadLikedSongIdsUseCase = get(),
            songLikeRepository = get(),
            syncProfileAfterLoginUseCase = get(),
            externalResolver = get(),
            searchProviders = getAll<PlatformSearchProvider>(),
            settingsPreferences = getOrNull(),
            sourcePreferences = getOrNull(),
            linkPreviewResolver = getOrNull(),
            songQualityCache = getOrNull(),
            platformSearchRouter = getOrNull(),
            platformArtistRouter = getOrNull(),
            libraryListStore = getOrNull(),
            artistAvatarResolver = getOrNull(),
            platformAlbumRepository = getOrNull()
        )
    }
    viewModel {
        LibraryViewModel(
            syncProfileAfterLoginUseCase = get(),
            createRepository = get(),
            libraryRepository = get(),
            playlistRepository = get(),
            artistRepository = get(),
            userPlaylistRepository = get(),
            userArtistRepository = get(),
            userPreferences = get(),
            playerManager = get(),
            libraryPreferences = get(),
            resourceProvider = get(),
            playlistMutationBus = get(),
            songDownloadManager = get(),
            recentRepository = get(),
            playbackRepository = get(),
            onlineState = get(),
            updatePlaylistCoverUseCase = get(),
            externalStore = get(),
            platformLibraryRouter = getOrNull(),
            platformPlaylistRouter = getOrNull(),
            settingsPreferences = getOrNull(),
            platformArtistRouter = getOrNull(),
            libraryListStore = getOrNull()
        )
    }
    viewModel {
        RecentPlayViewModel(
            recentRepository = get(),
            playerManager = get(),
            resourceProvider = get(),
            songQualityCache = getOrNull(),
            userPreferences = get(),
            playbackPreferences = get(),
            platformLibraryRepository = getOrNull(),
            externalStore = getOrNull(),
            userPlaylistRepository = getOrNull(),
            recentStore = getOrNull()
        )
    }
    viewModelOf(::CloudViewModel)
    viewModelOf(::DownloadsViewModel)
    viewModel { ListenDataViewModel(get(), get(), get(), getOrNull()) }
    viewModelOf(::LocalMusicViewModel)
    viewModelOf(::LocalMusicSettingsViewModel)
    viewModelOf(::LocalTagEditorViewModel)
    viewModelOf(::NewWorksViewModel)
    // 参数达到 Koin 构造引用的 22 个上限，显式列出避免后续新增参数静默置空
    viewModel {
        PlayerViewModel(
            loadLikedSongIdsUseCase = get(),
            networkStateProvider = get(),
            playerRepository = get(),
            playbackRepository = get(),
            artistRepository = get(),
            commentRepository = get(),
            songLikeRepository = get(),
            songCollectDelegate = get(),
            playerManager = get(),
            userPreferences = get(),
            settingsPreferences = get(),
            resourceProvider = get(),
            songDownloadManager = get(),
            lyricsResolver = get(),
            podcastPlayer = get(),
            qqSongIdResolver = get(),
            platformCommentRouter = getOrNull(),
            platformDiscoverRouter = getOrNull(),
            kugouArtistService = getOrNull(),
            kugouTrackLinkResolver = getOrNull(),
            libraryListStore = getOrNull(),
            artistAvatarResolver = getOrNull(),
            platformArtistRouter = getOrNull(),
            qqPlaybackService = getOrNull(),
            trackWorkSource = getOrNull()
        )
    }
    viewModelOf(::SettingsViewModel)
    viewModel { AiGuideSettingsViewModel(get(), get()) }
    viewModel { AiGuideViewModel(get(), get()) }
    viewModelOf(::EqualizerViewModel)
    viewModelOf(::LoginViewModel)
    single { OnboardingCoverSource.fromRepository(get(), File(androidContext().cacheDir, "onboarding_covers.json")) }
    viewModelOf(::OnboardingViewModel)
    viewModel { (platform: MusicPlatform) ->
        val authProvider = when (platform) {
            MusicPlatform.QQ -> get<QqAuthProvider>()
            else -> get<KugouAuthProvider>()
        }
        PlatformLoginViewModel(authProvider, get(), get())
    }

    viewModelOf(::MessageViewModel)
    viewModelOf(::PrivateChatViewModel)
    viewModelOf(::ShareToFriendViewModel)
    viewModelOf(::ListenTogetherViewModel)
    viewModelOf(::RoomSongPickerViewModel)
    viewModelOf(::ProfileViewModel)
    viewModel { (platform: MusicPlatform) ->
        val authProvider = when (platform) {
            MusicPlatform.QQ -> get<QqAuthProvider>()
            else -> get<KugouAuthProvider>()
        }
        PlatformProfileViewModel(get(), authProvider, get<PlatformLibraryRouter>(), get())
    }
    viewModelOf(::FollowListViewModel)

}
