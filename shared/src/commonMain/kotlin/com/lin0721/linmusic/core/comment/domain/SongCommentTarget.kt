package com.lin0721.linmusic.core.comment.domain

import com.lin0721.linmusic.core.model.Track
import com.lin0721.linmusic.core.platform.UnifiedTrack
import com.lin0721.linmusic.core.player.QueueItem
import com.lin0721.linmusic.core.source.ExternalTrack
import com.lin0721.linmusic.core.source.MusicPlatform

sealed interface SongCommentTarget {
    data class Netease(val songId: Long) : SongCommentTarget
    data class Unified(val track: UnifiedTrack) : SongCommentTarget
    data class External(val track: ExternalTrack) : SongCommentTarget
}

data class SongCommentRequest(
    val title: String,
    val artist: String,
    val target: SongCommentTarget
)

object SongCommentRequests {

    fun fromTrack(
        track: Track,
        unified: UnifiedTrack? = null,
        external: ExternalTrack? = null
    ): SongCommentRequest? {
        val target = when {
            unified != null -> SongCommentTarget.Unified(unified)
            external != null -> SongCommentTarget.External(external)
            track.id > 0L -> SongCommentTarget.Netease(track.id)
            else -> return null
        }
        val title = track.name.ifBlank {
            unified?.name?.ifBlank { external?.name.orEmpty() } ?: external?.name.orEmpty()
        }
        val trackArtist = track.ar.joinToString(" / ") { it.name }
        val artist = trackArtist.ifBlank {
            unified?.artistNames?.ifBlank { unified.artists.joinToString(" / ") { it.name } }
                ?: external?.artists?.ifBlank { external.artistList.joinToString(" / ") }
                ?: ""
        }
        return SongCommentRequest(title = title, artist = artist, target = target)
    }

    fun fromExternal(track: ExternalTrack): SongCommentRequest = SongCommentRequest(
        title = track.name,
        artist = track.artists.ifBlank { track.artistList.joinToString(" / ") },
        target = SongCommentTarget.External(track)
    )

    fun fromQueueItem(item: QueueItem): SongCommentRequest? {
        if (item.radioId > 0L) return null
        return when {
            item.effectivePlatform == MusicPlatform.KUGOU || item.effectivePlatform == MusicPlatform.QQ -> {
                val unified = item.toUnifiedTrack()
                SongCommentRequest(
                    title = item.title.ifBlank { unified.name },
                    artist = item.artist.ifBlank { unified.artistNames },
                    target = SongCommentTarget.Unified(unified)
                )
            }
            item.external != null -> SongCommentRequest(
                title = item.title.ifBlank { item.external.name },
                artist = item.artist.ifBlank {
                    item.external.artists.ifBlank { item.external.artistList.joinToString(" / ") }
                },
                target = SongCommentTarget.External(item.external)
            )
            item.songId > 0L -> SongCommentRequest(
                title = item.title,
                artist = item.artist,
                target = SongCommentTarget.Netease(item.songId)
            )
            else -> null
        }
    }
}
