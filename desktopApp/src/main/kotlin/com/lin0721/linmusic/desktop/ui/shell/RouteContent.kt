package com.lin0721.linmusic.desktop.ui.shell

import com.lin0721.linmusic.desktop.ui.plugin.PluginPageScreen
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.lifecycle.ViewModel
import com.lin0721.linmusic.desktop.ui.artist.ArtistPage
import com.lin0721.linmusic.desktop.ui.cloud.CloudPage
import com.lin0721.linmusic.desktop.ui.home.DailyRecommendPage
import com.lin0721.linmusic.desktop.ui.home.HomePage
import com.lin0721.linmusic.core.source.MusicPlatform
import com.lin0721.linmusic.desktop.ui.home.CategoryPlaylistsPage
import com.lin0721.linmusic.desktop.ui.home.PlatformSceneDetailPage
import com.lin0721.linmusic.desktop.ui.home.StyleDetailPage
import com.lin0721.linmusic.desktop.ui.local.LocalPlaylistPage
import com.lin0721.linmusic.desktop.ui.navigation.DesktopEntry
import com.lin0721.linmusic.desktop.ui.navigation.DesktopFrameHost
import com.lin0721.linmusic.desktop.ui.navigation.DesktopRoute
import com.lin0721.linmusic.desktop.ui.playlist.PlaylistPage
import com.lin0721.linmusic.desktop.ui.podcast.PodcastCategoryPage
import com.lin0721.linmusic.desktop.ui.podcast.PodcastSubscribedPage
import com.lin0721.linmusic.desktop.ui.podcast.PodcastToplistPage
import com.lin0721.linmusic.desktop.ui.podcast.RadioDetailPage
import com.lin0721.linmusic.desktop.ui.profile.FollowListPage
import com.lin0721.linmusic.desktop.ui.profile.PlatformProfilePage
import com.lin0721.linmusic.desktop.ui.profile.ProfilePage
import com.lin0721.linmusic.desktop.ui.profile.RecentPlayPage
import com.lin0721.linmusic.desktop.ui.search.BrowsePage
import com.lin0721.linmusic.desktop.ui.search.SearchPage
import com.lin0721.linmusic.desktop.ui.listendata.ListenDataPage
import com.lin0721.linmusic.desktop.ui.listentogether.ListenTogetherPage
import com.lin0721.linmusic.desktop.ui.message.MessagesPage
import com.lin0721.linmusic.core.platform.repository.UnifiedPlaylistTag
import com.lin0721.linmusic.core.ui.components.CollectPromptEvent
import com.lin0721.linmusic.desktop.ui.settings.SettingsPage
import com.lin0721.linmusic.feature.music.ui.PlatformCategoryPlaylistsViewModel
import com.lin0721.linmusic.feature.music.ui.PlatformSceneDetailViewModel
import com.lin0721.linmusic.feature.profile.ui.PlatformProfileViewModel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.emptyFlow

// 取该栈帧专属的页面 ViewModel；toasts 与 collectPrompts 为需要转发到全局提示的事件流
private inline fun <reified T : ViewModel> DesktopFrameHost.pageViewModel(
    entry: DesktopEntry,
    factory: PageViewModelFactory,
    noinline toasts: (T) -> Flow<String> = { emptyFlow() },
    noinline collectPrompts: (T) -> Flow<CollectPromptEvent> = { emptyFlow() }
): T = viewModelFor(entry.id, T::class, toasts, collectPrompts) { factory.create(T::class) }

// 路由到页面的映射；对密封的 DesktopRoute 穷尽匹配，新增路由漏写时编译报错
@Composable
internal fun RouteContent(
    entry: DesktopEntry,
    frameHost: DesktopFrameHost,
    deps: DesktopAppDependencies,
    state: DesktopAppState
) {
    val factory = deps.pageViewModels
    val controller = deps.playbackController
    when (val route = entry.route) {
        DesktopRoute.Home -> {
            if (state.showNewWorks) {
                LaunchedEffect(deps.newWorksViewModel) {
                    deps.newWorksViewModel.collectPromptEvent.collect(state::showCollectPrompt)
                }
            }
            HomePage(
                viewModel = deps.homeViewModel,
                musicViewModel = deps.musicViewModel,
                platformMusicViewModelFor = deps::platformMusicViewModel,
                platformFollowNewViewModelFor = deps::platformFollowNewViewModel,
                platformRankViewModelFor = deps::platformRankViewModel,
                platformNewReleaseViewModelFor = deps::platformNewReleaseViewModel,
                platformStyleRecommendViewModelFor = deps::platformStyleRecommendViewModel,
                platformPersonalFmViewModelFor = deps::platformPersonalFmViewModel,
                platformRadioViewModelFor = deps::platformRadioViewModel,
                platformSceneViewModelFor = deps::platformSceneViewModel,
                platformArtistLibraryViewModelFor = deps::platformArtistLibraryViewModel,
                playerViewModel = deps.playerViewModel,
                songActions = deps.songActions,
                podcastViewModel = deps.podcastViewModel,
                newWorksViewModel = deps.newWorksViewModel,
                selectedTab = state.homeTab,
                onTabSelected = state::selectHomeTab,
                newWorksSelected = state.showNewWorks,
                onNewWorksSelectedChange = state::selectNewWorks,
                onPlaylistClick = { id, title -> state.navigate(DesktopRoute.Playlist(id, title)) },
                onStyleClick = { id, name -> state.navigate(DesktopRoute.Style(id, name)) },
                onPlatformCategoryClick = { platform, category -> state.navigate(DesktopRoute.PlatformCategory(platform, category)) },
                onOpenScene = { scene -> state.navigate(DesktopRoute.PlatformScene(scene)) }
            )
        }
        is DesktopRoute.Style -> StyleDetailPage(
            tagId = route.id,
            name = route.name,
            viewModel = frameHost.pageViewModel(entry, factory, toasts = { it.toastEvent }),
            controller = controller
        )
        DesktopRoute.DailyRecommend -> DailyRecommendPage(
            viewModel = frameHost.pageViewModel(entry, factory, toasts = { it.toastEvent }),
            controller = controller,
            songActions = deps.songActions
        )
        is DesktopRoute.Playlist -> PlaylistPage(
            playlistId = route.id,
            isAlbum = route.isAlbum,
            entityId = route.entityId,
            viewModel = frameHost.pageViewModel(entry, factory, toasts = { it.toastEvent }, collectPrompts = { it.collectPromptEvent }),
            controller = controller
        )
        is DesktopRoute.LocalPlaylist -> LocalPlaylistPage(
            playlistId = route.id,
            actions = deps.localMusic,
            cloud = deps.cloudMusic,
            controller = controller,
            songActions = deps.songActions
        )
        DesktopRoute.Cloud -> CloudPage(
            actions = deps.cloudMusic,
            controller = controller,
            songActions = deps.songActions
        )
        DesktopRoute.Browse -> BrowsePage(
            viewModel = deps.searchViewModel,
            onHotSearchClick = { keyword ->
                state.navigate(DesktopRoute.Search)
                deps.searchViewModel.searchWithKeyword(keyword)
            },
            onCategoryClick = { name ->
                // 网易云分类按名字查，没有 id
                state.navigate(DesktopRoute.PlatformCategory(MusicPlatform.NETEASE, UnifiedPlaylistTag(id = 0, name = name)))
            }
        )
        is DesktopRoute.PlatformCategory -> CategoryPlaylistsPage(
            platform = route.platform,
            category = route.category,
            viewModel = frameHost.viewModelFor(
                entry.id,
                PlatformCategoryPlaylistsViewModel::class,
                { it.toastEvent }
            ) { deps.platformCategoryPlaylistsViewModel(route.platform) },
            onPlaylistClick = { state.openPlaylistEntity(it.id.canonical, it.name) }
        )
        is DesktopRoute.PlatformScene -> PlatformSceneDetailPage(
            viewModel = frameHost.viewModelFor(
                entry.id,
                PlatformSceneDetailViewModel::class,
                { emptyFlow() }
            ) { deps.platformSceneDetailViewModel(route.scene) },
            controller = controller
        )
        is DesktopRoute.Artist -> ArtistPage(
            artistId = route.id,
            entityId = route.entityId,
            viewModel = frameHost.pageViewModel(entry, factory, toasts = { it.toastEvent }, collectPrompts = { it.collectPromptEvent }),
            controller = controller
        )
        is DesktopRoute.Radio -> RadioDetailPage(
            radioId = route.id,
            viewModel = frameHost.pageViewModel(entry, factory, toasts = { it.toastEvent })
        )
        DesktopRoute.PodcastSubscribed -> PodcastSubscribedPage(viewModel = frameHost.pageViewModel(entry, factory))
        DesktopRoute.PodcastToplist -> PodcastToplistPage(viewModel = frameHost.pageViewModel(entry, factory))
        is DesktopRoute.PodcastCategory -> PodcastCategoryPage(
            categoryId = route.id,
            name = route.name,
            viewModel = frameHost.pageViewModel(entry, factory)
        )
        DesktopRoute.RecentPlay -> RecentPlayPage(
            viewModel = frameHost.pageViewModel(entry, factory),
            controller = controller
        )
        DesktopRoute.ListenData -> ListenDataPage(
            viewModel = frameHost.pageViewModel(entry, factory),
            controller = controller
        )
        is DesktopRoute.Profile -> ProfilePage(
            uid = route.uid,
            viewModel = frameHost.pageViewModel(entry, factory, toasts = { it.toastEvent }),
            controller = controller
        )
        is DesktopRoute.PlatformProfile -> PlatformProfilePage(
            viewModel = frameHost.viewModelFor(entry.id, PlatformProfileViewModel::class, { emptyFlow() }) {
                deps.platformProfileViewModel(route.platform)
            },
            controller = controller
        )
        is DesktopRoute.FollowList -> FollowListPage(
            uid = route.uid,
            mode = route.mode,
            viewModel = frameHost.pageViewModel(entry, factory, toasts = { it.toastEvent })
        )
        DesktopRoute.ListenTogether -> ListenTogetherPage(
            viewModel = deps.listenTogether,
            songPicker = frameHost.pageViewModel(entry, factory),
            pageViewModels = factory
        )
        is DesktopRoute.Messages -> MessagesPage(
            initialPeerUid = route.peerUid,
            initialPeerName = route.peerName,
            initialPeerAvatar = route.peerAvatar,
            messageViewModel = frameHost.pageViewModel(entry, factory),
            chatViewModel = frameHost.pageViewModel(entry, factory, toasts = { it.toastEvent }),
            unreadMonitor = deps.privateUnreadMonitor
        )
        is DesktopRoute.PluginPage -> PluginPageScreen(route.pluginId, route.pageId, deps.plugins, deps.pluginPages)
        DesktopRoute.Settings -> SettingsPage(
            common = deps.commonSettingsViewModel,
            desktop = deps.desktopSettingsViewModel,
            lxPlugins = deps.lxPluginSettingsViewModel,
            equalizer = deps.equalizerViewModel,
            plugins = deps.plugins,
            updateChecker = deps.updateChecker,
            localLibrary = deps.localMusic.repository,
            downloadScanner = deps.downloadScanner,
            lanLink = deps.lanLink,
            userPreferences = deps.userPreferences,
            accountSwitcher = deps.accountSwitcher,
            aiGuideConfigStore = deps.aiGuideConfigStore,
            aiGuideClient = deps.aiGuideClient,
            onOpenNeteaseLogin = { addAccount ->
                state.loginAddAccount = addAccount
                state.showLogin = true
            },
            onOpenPlatformLogin = { platform, addAccount ->
                state.platformLoginAddAccount = addAccount
                state.platformLoginDialog = platform
            },
            focusCategory = state.settingsFocus,
            onFocusConsumed = { state.settingsFocus = null }
        )
        DesktopRoute.Search -> {
            LaunchedEffect(deps.searchViewModel) {
                deps.searchViewModel.collectPromptEvent.collect(state::showCollectPrompt)
            }
            SearchPage(
                viewModel = deps.searchViewModel,
                controller = controller,
                onOpenPlaylist = { id, title, isAlbum -> state.navigate(DesktopRoute.Playlist(id, title, isAlbum)) }
            )
        }
    }
}
