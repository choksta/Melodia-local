package com.lin0721.linmusic.desktop.ui.home.platform

import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import com.lin0721.linmusic.core.comment.domain.SongCommentRequests
import com.lin0721.linmusic.core.i18n.AppI18n
import com.lin0721.linmusic.core.i18n.S
import com.lin0721.linmusic.core.platform.UnifiedTrack
import com.lin0721.linmusic.core.platform.toDisplayTrack
import com.lin0721.linmusic.core.ui.icons.Album
import com.lin0721.linmusic.core.ui.icons.Comment
import com.lin0721.linmusic.core.ui.icons.Copy
import com.lin0721.linmusic.core.ui.icons.MelodiaIcons
import com.lin0721.linmusic.core.ui.icons.Play
import com.lin0721.linmusic.core.ui.icons.PlaylistAdd
import com.lin0721.linmusic.core.ui.icons.Queue
import com.lin0721.linmusic.desktop.ui.components.MenuDivider
import com.lin0721.linmusic.desktop.ui.components.MenuItem
import com.lin0721.linmusic.desktop.ui.components.MenuScope
import com.lin0721.linmusic.desktop.ui.components.SubMenuItem
import com.lin0721.linmusic.desktop.ui.components.copyTextToClipboard
import com.lin0721.linmusic.desktop.ui.components.songInfoText
import com.lin0721.linmusic.desktop.ui.shell.LocalDesktopNavigator
import com.lin0721.linmusic.desktop.ui.shell.SongActionSources
import com.lin0721.linmusic.desktop.ui.track.CollectSubmenuContent
import com.lin0721.linmusic.desktop.ui.track.TrackActions
import com.lin0721.linmusic.desktop.ui.track.rememberTrackActions
import kotlinx.coroutines.launch

internal val LocalPlatformSongMenuActions = compositionLocalOf<PlatformSongMenuActions?> { null }

@Immutable
internal class PlatformSongMenuActions(
    val collect: TrackActions,
    val onPrepareCollect: (UnifiedTrack) -> Unit,
    val onPlayNext: (UnifiedTrack) -> Unit
)

@Composable
internal fun rememberPlatformSongMenuActions(
    songActions: SongActionSources,
    onPlayNext: (UnifiedTrack) -> Unit
): PlatformSongMenuActions {
    val navigator = LocalDesktopNavigator.current
    val scope = rememberCoroutineScope()
    val delegate = songActions.collect
    val likes = songActions.likes
    val collectState by delegate.state.collectAsState()
    // 收藏菜单只回传换算后的临时编号，这里记住原歌曲
    var target by remember { mutableStateOf<UnifiedTrack?>(null) }

    // 红心与下一首播放用不到，只借用收藏二级菜单与新建歌单对话框
    val collect = rememberTrackActions(
        likedSongIds = emptySet(),
        collectState = collectState,
        onQuickLike = {},
        onToggleLike = { _, _ -> },
        onPlayNext = {},
        onPrepareCollect = {},
        onSaveCollect = { _, items ->
            target?.let { track ->
                scope.launch {
                    delegate.saveUnified(
                        track = track,
                        items = items,
                        likedSongIds = likes.likedSongIds.value,
                        onToast = { navigator.showMessage(it) },
                        onLikedChanged = { likes.syncLikedSongIds(it) }
                    )
                }
            }
        },
        onCreateAndAdd = { name, _ ->
            target?.let { track ->
                scope.launch {
                    delegate.createAndAddUnified(
                        name = name,
                        track = track,
                        likedSongIds = likes.likedSongIds.value,
                        onToast = { navigator.showMessage(it) }
                    )
                }
            }
        }
    )
    return PlatformSongMenuActions(
        collect = collect,
        onPrepareCollect = { track ->
            target = track
            scope.launch {
                delegate.prepareUnified(track, likes.likedSongIds.value) { navigator.showMessage(it) }
            }
        },
        onPlayNext = onPlayNext
    )
}

@Composable
internal fun MenuScope.PlatformTrackMenuItems(
    track: UnifiedTrack,
    onPlay: () -> Unit,
    dismiss: () -> Unit
) {
    val navigator = LocalDesktopNavigator.current
    val actions = LocalPlatformSongMenuActions.current
    MenuItem(S.playlist.playDesc, icon = MelodiaIcons.Play, onClick = {
        dismiss()
        onPlay()
    })
    if (actions != null) {
        MenuItem(S.playlist.playNext, icon = MelodiaIcons.Queue, onClick = {
            dismiss()
            actions.onPlayNext(track)
        })
        if (navigator.hasCloudAccount) {
            val displayTrack = remember(track) { track.toDisplayTrack() }
            SubMenuItem(
                S.playlist.collectToPlaylist,
                icon = MelodiaIcons.PlaylistAdd,
                onOpen = { actions.onPrepareCollect(track) }
            ) {
                CollectSubmenuContent(displayTrack, actions.collect, dismiss)
            }
        } else {
            MenuItem(S.playlist.collectToPlaylist, icon = MelodiaIcons.PlaylistAdd, onClick = {
                dismiss()
                navigator.showMessage(AppI18n.current.playlist.toastLoginRequired)
            })
        }
    }
    val commentRequest = remember(track) {
        SongCommentRequests.fromTrack(track.toDisplayTrack(), unified = track)
    }
    commentRequest?.let { req ->
        MenuItem(S.playlist.commentsDesc, icon = MelodiaIcons.Comment, onClick = {
            dismiss()
            navigator.openSongComments(req)
        })
    }
    val album = track.album
    val albumId = album?.id
    if (album != null && albumId != null) {
        MenuDivider()
        MenuItem(S.desktop.viewAlbumAction, icon = MelodiaIcons.Album, onClick = {
            dismiss()
            navigator.openPlaylistEntity(albumId.canonical, album.name, true)
        })
    } else {
        MenuDivider()
    }
    MenuItem(S.desktop.copySongInfo, icon = MelodiaIcons.Copy, onClick = {
        dismiss()
        val ok = copyTextToClipboard(songInfoText(track.name, track.artistNames))
        navigator.showMessage(
            if (ok) AppI18n.current.desktop.copiedSongInfoToast else AppI18n.current.desktop.copyFailedToast
        )
    })
}
