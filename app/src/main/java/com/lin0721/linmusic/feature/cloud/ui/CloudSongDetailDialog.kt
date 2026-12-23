package com.lin0721.linmusic.feature.cloud.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.sp
import com.lin0721.linmusic.core.format.formatDuration
import com.lin0721.linmusic.core.i18n.S
import com.lin0721.linmusic.core.ui.components.MelodiaTextButton
import com.lin0721.linmusic.core.ui.theme.MelodiaSpacing
import com.lin0721.linmusic.feature.cloud.domain.CloudSong
import com.lin0721.linmusic.feature.cloud.domain.formatCloudBitrate

@Composable
fun CloudSongDetailDialog(song: CloudSong, onDismiss: () -> Unit) {
    val strings = S.cloud
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = MaterialTheme.colorScheme.surface,
        shape = MaterialTheme.shapes.medium,
        title = { Text(song.name, fontWeight = FontWeight.Bold) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(MelodiaSpacing.sm)) {
                DetailRow(strings.detailArtistLabel, song.artist.ifBlank { strings.unknownValue })
                DetailRow(strings.detailAlbumLabel, song.album.ifBlank { strings.unknownValue })
                DetailRow(strings.detailDurationLabel, if (song.durationMs > 0) formatDuration(song.durationMs) else "--")
                DetailRow(strings.detailBitrateLabel, formatCloudBitrate(song.bitrate))
                DetailRow(strings.detailSizeLabel, song.fileSizeText)
                DetailRow(strings.detailUploadedAtLabel, song.addedAtText.ifBlank { "--" })
                DetailRow(
                    strings.detailMatchStatusLabel,
                    if (song.isUnmatched) strings.matchStatusUnmatched else strings.matchStatusMatched
                )
            }
        },
        confirmButton = {
            MelodiaTextButton(onClick = onDismiss) {
                Text(S.common.close, color = MaterialTheme.colorScheme.onSurface)
            }
        }
    )
}

@Composable
private fun DetailRow(label: String, value: String) {
    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
        Text(
            text = label,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            fontSize = 13.sp
        )
        Text(
            text = value,
            color = MaterialTheme.colorScheme.onSurface,
            fontSize = 13.sp,
            textAlign = TextAlign.End,
            modifier = Modifier
                .weight(1f, fill = false)
                .padding(start = MelodiaSpacing.md)
        )
    }
}
