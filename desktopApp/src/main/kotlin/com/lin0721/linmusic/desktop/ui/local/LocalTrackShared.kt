package com.lin0721.linmusic.desktop.ui.local

import androidx.compose.foundation.layout.size
import androidx.compose.material3.Icon
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.lin0721.linmusic.core.comment.domain.SongCommentRequest
import com.lin0721.linmusic.core.comment.domain.SongCommentTarget
import com.lin0721.linmusic.core.i18n.AppI18n
import com.lin0721.linmusic.core.i18n.S
import com.lin0721.linmusic.core.model.Album
import com.lin0721.linmusic.core.model.Artist
import com.lin0721.linmusic.core.model.Track
import com.lin0721.linmusic.core.ui.icons.Check
import com.lin0721.linmusic.core.ui.icons.CloudSync
import com.lin0721.linmusic.core.ui.icons.Comment
import com.lin0721.linmusic.core.ui.icons.Copy
import com.lin0721.linmusic.core.ui.icons.Delete
import com.lin0721.linmusic.core.ui.icons.Edit
import com.lin0721.linmusic.core.ui.icons.Favorite
import com.lin0721.linmusic.core.ui.icons.FavoriteFilled
import com.lin0721.linmusic.core.ui.icons.FolderOpen
import com.lin0721.linmusic.core.ui.icons.Info
import com.lin0721.linmusic.core.ui.icons.MelodiaIcons
import com.lin0721.linmusic.core.ui.icons.Play
import com.lin0721.linmusic.core.ui.icons.PlaylistAdd
import com.lin0721.linmusic.core.ui.icons.Queue
import com.lin0721.linmusic.core.ui.icons.Share
import com.lin0721.linmusic.core.ui.icons.Upload
import com.lin0721.linmusic.desktop.data.local.LocalTrack
import com.lin0721.linmusic.desktop.data.local.trackAt
import com.lin0721.linmusic.desktop.platform.revealInFileManager
import com.lin0721.linmusic.desktop.ui.components.MenuDivider
import com.lin0721.linmusic.desktop.ui.components.MenuItem
import com.lin0721.linmusic.desktop.ui.components.MenuScope
import com.lin0721.linmusic.desktop.ui.components.SimpleMenuItem
import com.lin0721.linmusic.desktop.ui.components.SubMenuItem
import com.lin0721.linmusic.desktop.ui.components.copyTextToClipboard
import com.lin0721.linmusic.desktop.ui.components.songInfoText
import com.lin0721.linmusic.desktop.ui.shell.LocalDesktopNavigator
import com.lin0721.linmusic.desktop.ui.theme.DesktopColors
import com.lin0721.linmusic.desktop.ui.track.CollectSubmenuContent
import com.lin0721.linmusic.desktop.ui.track.SubmenuList
import com.lin0721.linmusic.desktop.ui.track.TrackActions
import com.lin0721.linmusic.feature.playlist.presentation.PlaylistSortOrder
import com.lin0721.linmusic.feature.playlist.presentation.filterTracks
import com.lin0721.linmusic.feature.playlist.presentation.sortTracks
import java.io.File

// 本地歌曲列表行模型：id 恒为路径占位 id，避免多首歌曲匹配到同一网易歌曲时 key 冲突
internal class LocalTrackRowModel(val display: Track, val track: LocalTrack)

internal fun LocalTrack.toDisplayTrack(coverUri: String?): Track = Track(
    id = placeholderId,
    name = title,
    ar = listOf(Artist(name = artist)),
    al = Album(name = album, picUrl = coverUri.orEmpty()),
    dt = durationMs
)

internal fun filterAndSortLocalRows(
    rows: List<LocalTrackRowModel>,
    query: String,
    order: PlaylistSortOrder
): List<LocalTrackRowModel> {
    val byId = rows.associateBy { it.display.id }
    return sortTracks(filterTracks(rows.map { it.display }, query), order, emptyMap())
        .mapNotNull { byId[it.id] }
}

@Composable
internal fun MenuScope.LocalTrackMenuItems(
    track: LocalTrack,
    isLiked: Boolean,
    dismiss: () -> Unit,
    onPlay: () -> Unit,
    onPlayNext: () -> Unit,
    actions: LocalTrackActions,
    onToggleLike: (() -> Unit)?,
    onEditTags: () -> Unit,
    onUpload: (() -> Unit)? = null,
    onMatch: (() -> Unit)? = null,
    onlineCollect: TrackActions? = null,
    onRemove: (() -> Unit)? = null
) {
    val navigator = LocalDesktopNavigator.current
    MenuItem(S.playlist.playDesc, icon = MelodiaIcons.Play, onClick = {
        dismiss()
        onPlay()
    })
    MenuItem(S.common.clipboardPlayNext, icon = MelodiaIcons.Queue, onClick = {
        dismiss()
        onPlayNext()
    })
    onToggleLike?.let { toggle ->
        MenuItem(
            if (isLiked) S.playlist.unlikeAction else S.playlist.likeAction,
            icon = if (isLiked) MelodiaIcons.FavoriteFilled else MelodiaIcons.Favorite,
            onClick = {
                dismiss()
                toggle()
            }
        )
    }
    val playlists by actions.playlists.collectAsState()
    SubMenuItem(S.localMusic.optionAddToLocalPlaylist, icon = MelodiaIcons.PlaylistAdd) {
        SimpleMenuItem(S.localMusic.newPlaylistAction, icon = MelodiaIcons.Plus, onClick = {
            dismiss()
            actions.creatingFor = track
        })
        val targets = playlists.filterNot { it.isSystem }
        if (targets.isNotEmpty()) {
            MenuDivider()
            SubmenuList {
                targets.forEach { playlist ->
                    val contained = playlist.trackAt(track.path) != null
                    SimpleMenuItem(
                        playlist.name,
                        trailing = if (contained) {
                            { Icon(MelodiaIcons.Check, null, tint = DesktopColors.Accent, modifier = Modifier.size(16.dp)) }
                        } else {
                            null
                        },
                        onClick = {
                            dismiss()
                            actions.togglePlaylist(playlist, track)
                        }
                    )
                }
            }
        }
    }
    if (onlineCollect != null) {
        val songId = track.songId
        // 占位与其他平台的 id 为负，只有网易云歌曲能收藏
        if (songId != null && songId > 0L) {
            val onlineTrack = remember(track) { track.toDisplayTrack(null).copy(id = songId) }
            SubMenuItem(S.playlist.collectToPlaylist, icon = MelodiaIcons.PlaylistAdd, onOpen = { onlineCollect.onPrepareCollect(onlineTrack) }) {
                CollectSubmenuContent(onlineTrack, onlineCollect, dismiss)
            }
        } else {
            MenuItem(S.playlist.collectToPlaylist, icon = MelodiaIcons.PlaylistAdd, onClick = {
                dismiss()
                navigator.showMessage(AppI18n.current.desktop.collectNeedsMatchToast)
            })
        }
    }
    val commentSongId = track.songId?.takeIf { it > 0L }
    if (commentSongId != null) {
        MenuItem(S.playlist.commentsDesc, icon = MelodiaIcons.Comment, onClick = {
            dismiss()
            navigator.openSongComments(
                SongCommentRequest(
                    title = track.title,
                    artist = track.artist,
                    target = SongCommentTarget.Netease(commentSongId)
                )
            )
        })
    }
    MenuDivider()
    MenuItem(S.desktop.editSongInfo, icon = MelodiaIcons.Edit, onClick = {
        dismiss()
        onEditTags()
    })
    onMatch?.let { match ->
        MenuItem(if (track.songId != null) S.desktop.localMatchChangeAction else S.desktop.localMatchTitle, icon = MelodiaIcons.CloudSync, onClick = {
            dismiss()
            match()
        })
    }
    onUpload?.let { upload ->
        MenuItem(S.cloud.uploadToCloudDesc, icon = MelodiaIcons.Upload, onClick = {
            dismiss()
            upload()
        })
    }
    MenuItem(S.desktop.revealInFileManager, icon = MelodiaIcons.FolderOpen, onClick = {
        dismiss()
        if (!revealInFileManager(File(track.path))) navigator.showMessage(AppI18n.current.desktop.fileNotFoundOrCannotOpen)
    })
    MenuItem(S.desktop.copySongInfo, icon = MelodiaIcons.Copy, onClick = {
        dismiss()
        val ok = copyTextToClipboard(songInfoText(track.title, track.artist))
        navigator.showMessage(if (ok) AppI18n.current.desktop.copiedSongInfoToast else AppI18n.current.desktop.copyFailedToast)
    })
    MenuItem(S.localMusic.optionShareFile, icon = MelodiaIcons.Share, onClick = {
        dismiss()
        actions.shareFile(track)
    })
    MenuItem(S.localMusic.optionViewDetails, icon = MelodiaIcons.Info, onClick = {
        dismiss()
        actions.detailOf = track
    })
    MenuDivider()
    onRemove?.let { remove ->
        MenuItem(S.desktop.removeFromPlaylist, icon = MelodiaIcons.Delete, danger = true, onClick = {
            dismiss()
            remove()
        })
    }
    MenuItem(S.localMusic.optionDeleteLocalFile, icon = MelodiaIcons.Delete, danger = true, onClick = {
        dismiss()
        actions.deleting = track
    })
}
