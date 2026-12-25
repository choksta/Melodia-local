package com.lin0721.linmusic.desktop.ui.local

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.width
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Stable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.lin0721.linmusic.core.i18n.AppI18n
import com.lin0721.linmusic.core.i18n.S
import com.lin0721.linmusic.core.localmusic.domain.LocalPlaylist
import com.lin0721.linmusic.core.source.MusicPlatform
import com.lin0721.linmusic.desktop.data.local.LocalLibraryRepository
import com.lin0721.linmusic.desktop.data.local.LocalTrack
import com.lin0721.linmusic.desktop.ui.components.DesktopDialog
import com.lin0721.linmusic.desktop.ui.components.DialogButton
import com.lin0721.linmusic.desktop.ui.components.copyFileToClipboard
import com.lin0721.linmusic.desktop.ui.shell.DesktopNavigator
import com.lin0721.linmusic.desktop.ui.shell.LocalDesktopNavigator
import com.lin0721.linmusic.desktop.ui.shell.SongActionSources
import com.lin0721.linmusic.desktop.ui.theme.DesktopColors
import com.lin0721.linmusic.desktop.ui.track.LocalCurrentAccountPlatform
import com.lin0721.linmusic.desktop.ui.track.TrackActions
import com.lin0721.linmusic.desktop.ui.track.rememberTrackActions
import com.lin0721.linmusic.feature.cloud.domain.formatFileSize
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch
import java.io.File

// 本地歌曲菜单的操作与弹窗状态，两个页面共用
@Stable
internal class LocalTrackActions(
    val repository: LocalLibraryRepository,
    private val scope: CoroutineScope,
    private val navigator: DesktopNavigator
) {
    val playlists = repository.playlists
    var creatingFor by mutableStateOf<LocalTrack?>(null)
    var detailOf by mutableStateOf<LocalTrack?>(null)
    var deleting by mutableStateOf<LocalTrack?>(null)

    fun togglePlaylist(playlist: LocalPlaylist, track: LocalTrack) {
        scope.launch {
            val result = repository.togglePlaylistMembership(playlist, track.path)
            val strings = AppI18n.current.localMusic
            navigator.showMessage(
                result.fold(
                    onSuccess = { removed -> strings.toastPlaylistTrackToggled(playlist.name, removed) },
                    onFailure = { strings.toastOperationFailed }
                )
            )
        }
    }

    fun createPlaylist(name: String, track: LocalTrack) {
        scope.launch {
            val result = repository.createPlaylistWithTrack(name, track.path)
            val strings = AppI18n.current.localMusic
            navigator.showMessage(
                if (result.isSuccess) strings.toastPlaylistCreated(name, true) else strings.toastCreatePlaylistFailed
            )
        }
    }

    fun shareFile(track: LocalTrack) {
        val file = File(track.path)
        val strings = AppI18n.current.desktop
        navigator.showMessage(
            when {
                !file.isFile -> strings.fileNotFoundOrCannotOpen
                copyFileToClipboard(file) -> strings.fileCopiedToast
                else -> strings.copyFailedToast
            }
        )
    }

    fun delete(track: LocalTrack) {
        scope.launch {
            val deleted = repository.deleteTrackFile(track.path)
            val strings = AppI18n.current.localMusic
            navigator.showMessage(if (deleted) strings.toastDeleted else strings.toastDeleteFailed)
        }
    }
}

@Composable
internal fun rememberLocalTrackActions(repository: LocalLibraryRepository): LocalTrackActions {
    val scope = rememberCoroutineScope()
    val navigator = LocalDesktopNavigator.current
    return remember(repository, navigator) { LocalTrackActions(repository, scope, navigator) }
}

// 本地歌曲收藏到在线歌单；本地模式或未登录时返回 null，菜单不显示
@Composable
internal fun rememberOnlineCollectActions(songActions: SongActionSources): TrackActions? {
    val navigator = LocalDesktopNavigator.current
    val scope = rememberCoroutineScope()
    val collectState by songActions.collect.state.collectAsState()
    val likedSongIds by songActions.likes.likedSongIds.collectAsState()
    val actions = rememberTrackActions(
        likedSongIds = likedSongIds,
        collectState = collectState,
        // 喜欢与下一首播放由本地菜单自行处理
        onQuickLike = {},
        onToggleLike = { _, _ -> },
        onPlayNext = {},
        onPrepareCollect = { songId ->
            scope.launch {
                songActions.collect.prepare(songId, songActions.likes.likedSongIds.value) { navigator.showMessage(it) }
            }
        },
        onSaveCollect = { songId, items ->
            scope.launch {
                songActions.collect.save(
                    songId = songId,
                    items = items,
                    likedSongIds = songActions.likes.likedSongIds.value,
                    onToast = { navigator.showMessage(it) },
                    onLikedChanged = { songActions.likes.syncLikedSongIds(it) }
                )
            }
        },
        onCreateAndAdd = { name, songId ->
            scope.launch {
                songActions.collect.createAndAdd(name, songId, songActions.likes.likedSongIds.value) { navigator.showMessage(it) }
            }
        }
    )
    val available = navigator.hasCloudAccount && LocalCurrentAccountPlatform.current != MusicPlatform.LOCAL
    return actions.takeIf { available }
}

@Composable
internal fun LocalTrackActionDialogs(actions: LocalTrackActions) {
    actions.creatingFor?.let { track ->
        LocalPlaylistNameDialog(
            title = S.localMusic.newLocalPlaylistDialogTitle,
            confirmText = S.localMusic.createAndAddAction,
            initialName = "",
            onDismiss = { actions.creatingFor = null }
        ) { name ->
            actions.creatingFor = null
            actions.createPlaylist(name, track)
        }
    }
    actions.detailOf?.let { track ->
        LocalTrackDetailDialog(track, actions.repository.isDownloadedFile(track.path)) { actions.detailOf = null }
    }
    actions.deleting?.let { track ->
        DeleteLocalFileDialog(track.title, onDismiss = { actions.deleting = null }) {
            actions.deleting = null
            actions.delete(track)
        }
    }
}

@Composable
private fun LocalTrackDetailDialog(track: LocalTrack, isDownloaded: Boolean, onDismiss: () -> Unit) {
    val strings = S.localMusic
    DesktopDialog(
        title = track.title,
        onDismiss = onDismiss,
        width = 440.dp,
        actions = { DialogButton(S.common.close, onDismiss) }
    ) {
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            DetailRow(strings.detailArtistLabel, strings.displayArtist(track.artist))
            DetailRow(strings.detailAlbumLabel, strings.displayAlbum(track.album))
            DetailRow(strings.detailFormatLabel, File(track.path).extension.uppercase().ifBlank { strings.unknownValue })
            DetailRow(strings.detailDurationLabel, formatTrackDuration(track.durationMs))
            DetailRow(strings.detailSizeLabel, formatFileSize(track.size))
            DetailRow(strings.detailSourceLabel, if (isDownloaded) strings.sourceMelodiaDownload else strings.sourceDeviceLocalFile)
            DetailRow(strings.detailPathLabel, track.path)
        }
    }
}

@Composable
private fun DetailRow(label: String, value: String) {
    Row(Modifier.fillMaxWidth()) {
        Text(label, color = DesktopColors.TextGray, fontSize = 13.sp, modifier = Modifier.width(72.dp))
        Text(value, color = DesktopColors.TextPrimary, fontSize = 13.sp, modifier = Modifier.weight(1f))
    }
}

private fun formatTrackDuration(durationMs: Long): String {
    if (durationMs <= 0) return "--:--"
    val totalSeconds = durationMs / 1000
    return "%d:%02d".format(totalSeconds / 60, totalSeconds % 60)
}

@Composable
private fun DeleteLocalFileDialog(title: String, onDismiss: () -> Unit, onConfirm: () -> Unit) {
    DesktopDialog(
        title = S.localMusic.deleteFileDialogTitle,
        onDismiss = onDismiss,
        width = 360.dp,
        actions = {
            DialogButton(S.common.cancel, onDismiss)
            DialogButton(S.localMusic.optionDelete, onConfirm, danger = true)
        }
    ) {
        Text(S.localMusic.deleteFileDialogMessage(title), color = DesktopColors.TextGray, fontSize = 13.sp)
    }
}
