package com.lin0721.linmusic.desktop.ui.cloud

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.lin0721.linmusic.core.format.formatDuration
import com.lin0721.linmusic.core.i18n.S
import com.lin0721.linmusic.desktop.ui.components.DesktopDialog
import com.lin0721.linmusic.desktop.ui.components.DialogButton
import com.lin0721.linmusic.desktop.ui.theme.DesktopColors
import com.lin0721.linmusic.feature.cloud.domain.CloudSong
import com.lin0721.linmusic.feature.cloud.domain.formatCloudBitrate

@Composable
internal fun CloudSongDetailDialog(song: CloudSong, onDismiss: () -> Unit) {
    val strings = S.cloud
    DesktopDialog(
        title = song.name,
        onDismiss = onDismiss,
        width = 380.dp,
        actions = {
            DialogButton(S.common.close, onClick = onDismiss, primary = true)
        }
    ) {
        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
            CloudDetailRow(strings.detailArtistLabel, song.artist.ifBlank { strings.unknownValue })
            CloudDetailRow(strings.detailAlbumLabel, song.album.ifBlank { strings.unknownValue })
            CloudDetailRow(strings.detailDurationLabel, if (song.durationMs > 0) formatDuration(song.durationMs) else "--")
            CloudDetailRow(strings.detailBitrateLabel, formatCloudBitrate(song.bitrate))
            CloudDetailRow(strings.detailSizeLabel, song.fileSizeText)
            CloudDetailRow(strings.detailUploadedAtLabel, song.addedAtText.ifBlank { "--" })
            CloudDetailRow(
                strings.detailMatchStatusLabel,
                if (song.isUnmatched) strings.matchStatusUnmatched else strings.matchStatusMatched
            )
        }
    }
}

@Composable
private fun CloudDetailRow(label: String, value: String) {
    Row(
        Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(16.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(
            text = label,
            color = DesktopColors.TextGray,
            fontSize = 13.sp,
            maxLines = 1
        )
        Text(
            text = value,
            color = DesktopColors.TextPrimary,
            fontSize = 13.sp,
            fontWeight = FontWeight.Medium,
            textAlign = TextAlign.End,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f)
        )
    }
}
