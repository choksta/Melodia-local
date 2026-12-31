package com.lin0721.linmusic.desktop.ui.shell

import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.lin0721.linmusic.core.comment.domain.SongCommentController
import com.lin0721.linmusic.core.comment.domain.SongCommentRequest
import com.lin0721.linmusic.core.platform.AlbumId
import com.lin0721.linmusic.core.platform.ArtistId
import com.lin0721.linmusic.core.platform.PlatformEntityId
import com.lin0721.linmusic.core.platform.PlaylistId
import com.lin0721.linmusic.core.platform.toDeterministicLegacyId
import com.lin0721.linmusic.core.share.ShareCardKind
import com.lin0721.linmusic.core.ui.components.CollectPromptEvent
import com.lin0721.linmusic.core.ui.components.CoverPreviewRequest
import com.lin0721.linmusic.desktop.data.LibraryMode
import com.lin0721.linmusic.desktop.data.LibraryViewMode
import com.lin0721.linmusic.desktop.ui.comments.CommentsHost
import com.lin0721.linmusic.desktop.ui.comments.asCommentsHost
import com.lin0721.linmusic.desktop.ui.home.HOME_TAB_ALL
import com.lin0721.linmusic.desktop.ui.home.HOME_TAB_MUSIC
import com.lin0721.linmusic.desktop.ui.library.LibraryExtraFilter
import com.lin0721.linmusic.desktop.ui.lyricsview.LyricsViewState
import com.lin0721.linmusic.core.source.MusicPlatform
import com.lin0721.linmusic.core.platform.usesPlatformRepository
import com.lin0721.linmusic.desktop.ui.navigation.BackStack
import com.lin0721.linmusic.desktop.ui.navigation.DesktopRoute
import com.lin0721.linmusic.desktop.ui.nowplaying.DockOverlay
import com.lin0721.linmusic.desktop.ui.playlist.LISTEN_RANK_ID
import com.lin0721.linmusic.desktop.ui.share.CollectionShareInfo
import com.lin0721.linmusic.core.platform.PlatformSpecialIds
import com.lin0721.linmusic.feature.library.ui.LibraryFilter
import com.lin0721.linmusic.feature.library.ui.LibraryItem
import com.lin0721.linmusic.feature.library.ui.LibraryItemType
import com.lin0721.linmusic.feature.library.ui.LibrarySortOrder
import com.lin0721.linmusic.feature.music.ui.PlatformHomePage
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.asSharedFlow

// 应用壳的界面状态：快照历史、首页标签、音乐库与右侧栏、歌词界面、登录框与全局提示
@Stable
class DesktopAppState(
    val lyricsView: LyricsViewState,
    val pane: PaneLayoutState,
    private val library: LibraryViewControl,
    private val songCommentController: SongCommentController? = null,
    private val persistDockOpen: (Boolean) -> Unit
) {
    var homePlatform by mutableStateOf(MusicPlatform.NETEASE)
        private set
    var homeTab by mutableStateOf(HOME_TAB_ALL)
        private set
    var showNewWorks by mutableStateOf(false)
        private set
    var showLogin by mutableStateOf(false)
    // 登录弹窗以「添加帐号」模式打开
    var loginAddAccount by mutableStateOf(false)
    var platformLoginDialog by mutableStateOf<MusicPlatform?>(null)
    // 平台登录弹窗以「添加帐号」模式打开
    var platformLoginAddAccount by mutableStateOf(false)

    // 非空时显示分享卡片对话框；song 为 null 时分享当前正在播放的歌曲
    var shareCardTarget by mutableStateOf<ShareCardTarget?>(null)
    // 非空时显示歌单、专辑、歌手的分享卡片对话框
    var collectionShareTarget by mutableStateOf<CollectionShareInfo?>(null)
    var coverPreview by mutableStateOf<CoverPreviewRequest?>(null)
    var showRecognition by mutableStateOf(false)
    var titleBarEditMode by mutableStateOf(false)

    data class ShareCardTarget(val kind: ShareCardKind, val song: ShareSongInfo? = null)
    data class ShareSongInfo(
        val songId: Long,
        val title: String,
        val artist: String,
        val coverUrl: String?,
        val durationMs: Long = 0L,
        val songLink: String? = null,
        val qrUrl: String? = null
    )

    // 打开设置页后要滚动到的分区（SettingsCategory.name），滚动完即清空
    var settingsFocus by mutableStateOf<String?>(null)

    // 初值为关闭：读到已保存的开启状态后，侧栏随动画展开
    private var savedDockOpen by mutableStateOf(false)

    // 音乐库展开时右侧栏保持原状态，期间的开合只在本次展开内有效，不改保存的开关值
    private var expandedDockOpen by mutableStateOf(false)

    var dockOverlay by mutableStateOf<DockOverlay?>(null)
        private set
    var playlistComments by mutableStateOf<CommentsHost?>(null)
        private set
    val songCommentsHost: CommentsHost? = songCommentController?.asCommentsHost()

    // 歌单评论所属页面的栈帧，还原时只在同一栈帧上恢复该面板
    private var playlistCommentsEntryId: Long? = null

    // 每次鼠标界面动作记一步，前进/后退还原整个画面
    val backStack = BackStack(DesktopRoute.Home, liveUi())

    private val _messages = MutableSharedFlow<String>(extraBufferCapacity = 8)
    val messages: SharedFlow<String> = _messages.asSharedFlow()

    fun showMessage(text: String) {
        _messages.tryEmit(text)
    }

    private val _collectPromptEvents = MutableSharedFlow<CollectPromptEvent>(extraBufferCapacity = 8)
    val collectPromptEvents: SharedFlow<CollectPromptEvent> = _collectPromptEvents.asSharedFlow()

    fun showCollectPrompt(event: CollectPromptEvent) {
        _collectPromptEvents.tryEmit(event)
    }

    // ─── 历史 ───

    val canGoBack: Boolean get() = backStack.canGoBack
    val canGoForward: Boolean get() = backStack.canGoForward

    val isHomeAll: Boolean
        get() = backStack.current == DesktopRoute.Home && homeTab == HOME_TAB_ALL && !showNewWorks && !lyricsView.isOpen

    fun liveUi(): UiSnapshot = UiSnapshot(
        homeTab = homeTab,
        showNewWorks = showNewWorks,
        libraryMode = pane.libraryMode,
        libraryViewMode = pane.libraryViewMode,
        libraryExpandedViewMode = pane.libraryExpandedViewMode,
        libraryFilter = library.filter,
        libraryExtra = library.extra,
        librarySortOrder = library.sortOrder,
        dockOpen = dockOpen,
        dockOverlay = dockOverlay,
        lyricsOpen = lyricsView.isOpen
    )

    // 不经记录入口的界面变化（拖拽、Esc、自动收起、启动读取保存值等）并入当前步骤
    fun absorbUiChange() = backStack.replaceUi(liveUi())

    // 标题栏与鼠标侧键的后退/前进
    fun navigateBack() {
        absorbUiChange()
        backStack.back()?.let { restore(it.ui) }
    }

    fun navigateForward() {
        absorbUiChange()
        backStack.forward()?.let { restore(it.ui) }
    }

    // 页面内的返回（如删除歌单后）直接回到上一个页面
    fun popBack() {
        absorbUiChange()
        backStack.backToPreviousPage()?.let { restore(it.ui) }
    }

    // 先把未记录的变化并入当前步骤，再执行动作并记成新的一步；换页时收起属于原页面的歌单评论
    private inline fun record(route: DesktopRoute? = null, action: () -> Unit) {
        absorbUiChange()
        action()
        if (route != null && route != backStack.current && dockOverlay == DockOverlay.PlaylistComments) dockOverlay = null
        // 歌词界面盖住整个工作区，跳转页面时收起，返回时随快照恢复
        if (route != null) lyricsView.close()
        backStack.push(route, liveUi())
    }

    private fun restore(ui: UiSnapshot) {
        homeTab = normalizeHomeTab(ui.homeTab, homePlatform)
        showNewWorks = if (homePlatform.usesPlatformRepository || homePlatform == MusicPlatform.LOCAL) {
            false
        } else {
            ui.showNewWorks
        }
        applyLibraryMode(ui.libraryMode)
        pane.updateViewMode(ui.libraryViewMode, LibraryMode.DEFAULT)
        pane.updateViewMode(ui.libraryExpandedViewMode, LibraryMode.EXPANDED)
        if (library.filter != ui.libraryFilter) library.selectFilter(ui.libraryFilter)
        if (library.extra != ui.libraryExtra) library.selectExtra(ui.libraryExtra)
        if (library.sortOrder != ui.librarySortOrder) library.updateSortOrder(ui.librarySortOrder)
        applyDockOpen(ui.dockOpen)
        if (ui.dockOpen) {
            val ownsComments = playlistCommentsEntryId == backStack.currentEntry.id
            dockOverlay = ui.dockOverlay?.takeIf { it != DockOverlay.PlaylistComments || ownsComments }
        }
        // 前进重新打开歌词时不再带进窗口全屏
        if (ui.lyricsOpen) {
            if (!lyricsView.isOpen) lyricsView.open()
        } else {
            lyricsView.close()
        }
        absorbUiChange()
    }

    // ─── 导航与首页 ───

    fun navigate(route: DesktopRoute) = record(route) {}

    fun goHomeAll() = record(DesktopRoute.Home) {
        homeTab = HOME_TAB_ALL
        showNewWorks = false
    }

    private fun normalizeHomeTab(tab: Int, platform: MusicPlatform): Int = when {
        platform == MusicPlatform.LOCAL -> HOME_TAB_ALL
        platform.usesPlatformRepository -> if (tab in PlatformHomePage.entries.indices) tab else HOME_TAB_ALL
        else -> tab
    }

    // 切换浏览平台时回到首页默认页（推荐/全部），不额外增加历史步骤
    fun syncHomePlatform(platform: MusicPlatform) {
        if (homePlatform == platform) return
        homePlatform = platform
        homeTab = HOME_TAB_ALL
        showNewWorks = false
        absorbUiChange()
    }

    // 网易云再点「音乐」回到「全部」；外部平台四个胶囊平级，重复点击停留在当前页
    fun selectHomeTab(tab: Int) {
        val isExternal = homePlatform.usesPlatformRepository
        val normalized = normalizeHomeTab(tab, homePlatform)
        if (isExternal && normalized == homeTab && !showNewWorks) return
        record {
            homeTab = if (!isExternal && homePlatform == MusicPlatform.NETEASE && normalized == HOME_TAB_MUSIC && homeTab == HOME_TAB_MUSIC && !showNewWorks) {
                HOME_TAB_ALL
            } else {
                normalized
            }
            showNewWorks = false
        }
    }

    fun selectNewWorks(selected: Boolean) = record { showNewWorks = selected }

    fun openLibraryItem(item: LibraryItem) {
        val rawEntity = item.entityId.ifBlank { item.id }
        if (PlatformSpecialIds.recentPlaylistPlatformOf(rawEntity) != null) {
            navigate(DesktopRoute.RecentPlay)
            return
        }
        val route = when (item.type) {
            LibraryItemType.PLAYLIST -> playlistRouteForEntity(rawEntity, item.title, isAlbum = false)
            LibraryItemType.ALBUM -> playlistRouteForEntity(rawEntity, item.title, isAlbum = true)
            LibraryItemType.ARTIST -> artistRouteForEntity(rawEntity, item.title)
        } ?: return
        record(route) {
            if (pane.libraryMode == LibraryMode.EXPANDED) applyLibraryMode(LibraryMode.DEFAULT)
        }
    }

    fun openPlaylistEntity(entityId: String, title: String, isAlbum: Boolean = false) {
        if (PlatformSpecialIds.recentPlaylistPlatformOf(entityId) != null) {
            navigate(DesktopRoute.RecentPlay)
            return
        }
        playlistRouteForEntity(entityId, title, isAlbum)?.let { navigate(it) }
    }

    fun openArtistEntity(entityId: String, name: String) {
        artistRouteForEntity(entityId, name)?.let { navigate(it) }
    }

    private fun playlistRouteForEntity(entityId: String, title: String, isAlbum: Boolean): DesktopRoute.Playlist? {
        if (!isAlbum && (
                PlatformSpecialIds.dailyRecommendPlatformOf(entityId) != null ||
                    PlatformSpecialIds.parseRankEntityId(entityId) != null
                )
        ) {
            return DesktopRoute.Playlist(
                id = entityId.hashCode().toLong(),
                title = title,
                isAlbum = false,
                entityId = entityId
            )
        }
        // 听歌排行是负数虚拟 id，下方非负校验会把它丢掉
        if (!isAlbum && entityId == LISTEN_RANK_ID.toString()) {
            return DesktopRoute.Playlist(LISTEN_RANK_ID, title, isAlbum = false, entityId = null)
        }
        val parsed: PlatformEntityId? = if (isAlbum) AlbumId.parseOrNull(entityId) else PlaylistId.parseOrNull(entityId)
        parsed?.neteaseIdOrNull()?.let { neteaseId ->
            return DesktopRoute.Playlist(neteaseId, title, isAlbum = isAlbum, entityId = null)
        }
        if (parsed != null) {
            return DesktopRoute.Playlist(
                id = parsed.toDeterministicLegacyId(),
                title = title,
                isAlbum = isAlbum,
                entityId = parsed.canonical
            )
        }
        val numeric = entityId.toLongOrNull()
        if (numeric != null && numeric >= 0L) {
            return DesktopRoute.Playlist(numeric, title, isAlbum = isAlbum, entityId = null)
        }
        return null
    }

    private fun artistRouteForEntity(entityId: String, name: String): DesktopRoute.Artist? {
        val parsed = ArtistId.parseOrNull(entityId)
        parsed?.neteaseIdOrNull()?.let { neteaseId ->
            return DesktopRoute.Artist(neteaseId, name, entityId = null)
        }
        if (parsed != null) {
            return DesktopRoute.Artist(parsed.toDeterministicLegacyId(), name, entityId = parsed.canonical)
        }
        val numeric = entityId.toLongOrNull()
        if (numeric != null && numeric >= 0L) {
            return DesktopRoute.Artist(numeric, name, entityId = null)
        }
        return null
    }

    // ─── 歌词界面 ───

    fun toggleLyricsView() = record { if (lyricsView.isOpen) lyricsView.close() else lyricsView.open() }

    fun openLyricsView() = record { lyricsView.open() }

    fun openLyricsGuide() = record { lyricsView.openGuide() }

    fun openLyricsFullscreen() = record { lyricsView.openWithFullscreen() }

    fun closeLyricsView() = record { lyricsView.close() }

    // ─── 音乐库 ───

    fun setLibraryMode(mode: LibraryMode) = record { applyLibraryMode(mode) }

    // 拖动缝隙吸附形态不记步
    fun setLibraryModeByDrag(mode: LibraryMode) {
        applyLibraryMode(mode)
        absorbUiChange()
    }

    fun setLibraryViewMode(mode: LibraryViewMode, targetLibraryMode: LibraryMode = pane.libraryMode) {
        if (targetLibraryMode == LibraryMode.RAIL) return
        record { pane.updateViewMode(mode, targetLibraryMode) }
    }

    fun selectLibraryFilter(filter: LibraryFilter) {
        if (library.filter == filter) return
        record { library.selectFilter(filter) }
    }

    val libraryExtra: LibraryExtraFilter? get() = library.extra

    fun selectLibraryExtra(extra: LibraryExtraFilter) {
        if (library.extra == extra) return
        record { library.selectExtra(extra) }
    }

    fun openLocalPlaylist(id: Long, name: String) = record(DesktopRoute.LocalPlaylist(id, name)) {
        if (pane.libraryMode == LibraryMode.EXPANDED) applyLibraryMode(LibraryMode.DEFAULT)
    }

    fun openCloud() = record(DesktopRoute.Cloud) {
        if (pane.libraryMode == LibraryMode.EXPANDED) applyLibraryMode(LibraryMode.DEFAULT)
    }

    fun openDailyRecommend() = record(DesktopRoute.DailyRecommend) {
        if (pane.libraryMode == LibraryMode.EXPANDED) applyLibraryMode(LibraryMode.DEFAULT)
    }

    fun setLibrarySortOrder(order: LibrarySortOrder) = record { library.updateSortOrder(order) }

    private fun applyLibraryMode(mode: LibraryMode) {
        if (mode == LibraryMode.EXPANDED && pane.libraryMode != LibraryMode.EXPANDED) expandedDockOpen = savedDockOpen
        pane.applyLibraryMode(mode)
        afterDockChange()
    }

    // ─── 右侧栏 ───

    val dockOpen: Boolean
        get() = if (pane.libraryMode == LibraryMode.EXPANDED) expandedDockOpen else savedDockOpen

    fun syncSavedDockOpen(open: Boolean) {
        savedDockOpen = open
        afterDockChange()
        absorbUiChange()
    }

    fun setDockOpen(open: Boolean) = record { applyDockOpen(open) }

    // 拖窄收起不记步
    fun closeDockByDrag() {
        applyDockOpen(false)
        absorbUiChange()
    }

    private fun applyDockOpen(open: Boolean) {
        if (pane.libraryMode == LibraryMode.EXPANDED) {
            expandedDockOpen = open
        } else if (savedDockOpen != open) {
            savedDockOpen = open
            persistDockOpen(open)
        }
        afterDockChange()
    }

    fun isOverlayOpen(target: DockOverlay): Boolean = dockOpen && dockOverlay == target

    // 覆盖面板已显示则关掉它；否则展开右侧栏并把面板盖上去
    fun toggleOverlay(target: DockOverlay) = record {
        if (isOverlayOpen(target)) {
            dockOverlay = null
        } else {
            dockOverlay = target
            applyDockOpen(true)
        }
    }

    fun closeOverlay() = record { dockOverlay = null }

    // 盖着覆盖面板时点封面是撤掉面板露出正在播放页，而不是收起右侧栏
    fun toggleNowPlaying() = record {
        if (dockOpen && dockOverlay != null) dockOverlay = null else applyDockOpen(!dockOpen)
    }

    fun isCommentsPanelOpen(host: CommentsHost): Boolean =
        isOverlayOpen(DockOverlay.PlaylistComments) && playlistComments === host

    fun toggleCommentsPanel(host: CommentsHost) = record {
        if (isCommentsPanelOpen(host)) {
            dockOverlay = null
        } else {
            playlistComments = host
            playlistCommentsEntryId = backStack.currentEntry.id
            dockOverlay = DockOverlay.PlaylistComments
            applyDockOpen(true)
        }
    }

    // 单曲评论不绑定当前页面，换页时保持展开以支持边看评论边跳转用户主页
    fun openSongComments(request: SongCommentRequest) {
        songCommentController?.open(request)
        if (!isOverlayOpen(DockOverlay.SongComments)) {
            record {
                dockOverlay = DockOverlay.SongComments
                applyDockOpen(true)
            }
        }
    }

    // 右侧栏收起后覆盖面板一并撤掉，下次展开回到正在播放页
    private fun afterDockChange() {
        if (!dockOpen) dockOverlay = null
    }
}
