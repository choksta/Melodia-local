package com.lin0721.linmusic.feature.playlist.domain

import com.lin0721.linmusic.core.model.Artist
import com.lin0721.linmusic.core.model.Track

sealed interface AlbumWorkListItem {
    val key: String

    data class Header(
        override val key: String,
        val workIndex: Int,
        val work: AlbumWork,
        val workTranslation: String? = null,
        val movementCount: Int = work.movements.size,
        val totalDurationMs: Long = 0L,
        val artists: List<Artist> = emptyList()
    ) : AlbumWorkListItem

    data class MovementRow(
        override val key: String,
        val track: Track,
        val trackIndex: Int,
        val movementName: String?,
        val workIndex: Int? = null,
        val startsPlainSection: Boolean = false,
        val movementTranslation: String? = null,
        val showArtist: Boolean = true
    ) : AlbumWorkListItem
}

fun albumWorkHeaderKey(workIndex: Int, work: AlbumWork): String =
    "work_${workIndex}_${work.movements.firstOrNull()?.songId ?: 0L}"

// 可折叠的作品，不含没有标题的组
fun collapsibleWorkKeys(works: List<AlbumWork>): Set<String> =
    works.mapIndexedNotNullTo(LinkedHashSet()) { index, work ->
        albumWorkHeaderKey(index, work).takeIf { work.heading != null }
    }

private fun extractGroupTranslation(groupTracks: List<Track>): Pair<String?, List<String?>> {
    val raw = groupTracks.map { it.translatedName }
    if (raw.isEmpty() || raw.any { it == null }) return null to raw
    val parts = raw.map { splitWorkTranslation(it!!) }
    if (parts.any { it == null }) return null to raw
    val commonWork = parts.first()!!.first
    return if (parts.all { it!!.first == commonWork }) {
        commonWork to parts.map { it!!.second }
    } else {
        null to raw
    }
}

private fun hasUniformArtists(groupTracks: List<Track>): Boolean {
    if (groupTracks.isEmpty()) return false
    val first = groupTracks.first().ar.map { it.id to it.name }
    return groupTracks.all { track -> track.ar.map { it.id to it.name } == first }
}

fun buildAlbumWorkList(
    tracks: List<Track>,
    works: List<AlbumWork>,
    collapsedKeys: Set<String>
): List<AlbumWorkListItem> {
    if (tracks.isEmpty()) return emptyList()
    val effectiveWorks = resolveVisibleAlbumWorks(works, tracks.map { it.id })
    if (effectiveWorks.isEmpty()) {
        return tracks.mapIndexed { index, track ->
            AlbumWorkListItem.MovementRow(
                key = "track_${track.id}",
                track = track,
                trackIndex = index,
                movementName = null,
                movementTranslation = track.translatedName,
                showArtist = true
            )
        }
    }

    val items = ArrayList<AlbumWorkListItem>(tracks.size + effectiveWorks.size)
    var trackIndex = 0
    var previousHadHeader = false
    effectiveWorks.forEachIndexed { workIndex, work ->
        val groupTracks = tracks.subList(trackIndex, trackIndex + work.movements.size)
        if (work.heading == null) {
            for (i in groupTracks.indices) {
                val track = groupTracks[i]
                items.add(
                    AlbumWorkListItem.MovementRow(
                        key = "track_${track.id}",
                        track = track,
                        trackIndex = trackIndex + i,
                        movementName = null,
                        workIndex = null,
                        startsPlainSection = previousHadHeader && i == 0,
                        movementTranslation = track.translatedName,
                        showArtist = true
                    )
                )
            }
            trackIndex += groupTracks.size
            previousHadHeader = false
            return@forEachIndexed
        }

        val headerKey = albumWorkHeaderKey(workIndex, work)
        // 作曲家分组的标题不含作品名，歌曲须用完整曲名与译名
        val (workTranslation, movementTranslations) = if (work.hasWorkName) {
            extractGroupTranslation(groupTracks)
        } else {
            null to groupTracks.map { it.translatedName }
        }
        // 组标题没有演出者时保留歌手，否则整组看不到是谁演奏
        val showArtist = !work.hasWorkName || work.performers.isEmpty() || !hasUniformArtists(groupTracks)
        items.add(
            AlbumWorkListItem.Header(
                key = headerKey,
                workIndex = workIndex,
                work = work,
                workTranslation = workTranslation,
                movementCount = work.movements.size,
                totalDurationMs = groupTracks.sumOf { it.dt },
                artists = groupTracks.flatMap { it.ar }.distinctBy { it.id }
            )
        )
        val isCollapsed = headerKey in collapsedKeys
        if (!isCollapsed) {
            for (i in work.movements.indices) {
                val track = groupTracks[i]
                items.add(
                    AlbumWorkListItem.MovementRow(
                        key = "track_${track.id}",
                        track = track,
                        trackIndex = trackIndex + i,
                        movementName = work.movements[i].name.takeIf { work.hasWorkName },
                        workIndex = workIndex,
                        startsPlainSection = false,
                        movementTranslation = movementTranslations[i],
                        showArtist = showArtist
                    )
                )
            }
        }
        trackIndex += groupTracks.size
        previousHadHeader = true
    }
    return items
}

fun findAlbumWorkItemIndex(items: List<AlbumWorkListItem>, songId: Long): Int =
    items.indexOfFirst { it is AlbumWorkListItem.MovementRow && it.track.id == songId }

fun findAlbumWorkHeaderKey(works: List<AlbumWork>, songId: Long): String? {
    works.forEachIndexed { workIndex, work ->
        if (work.heading == null) return@forEachIndexed
        if (work.movements.any { it.songId == songId }) {
            return albumWorkHeaderKey(workIndex, work)
        }
    }
    return null
}
