package com.lin0721.linmusic.feature.playlist.domain

import com.lin0721.linmusic.core.model.Artist
import com.lin0721.linmusic.core.model.Track
import com.lin0721.linmusic.feature.playlist.data.ShowreelDto
import kotlinx.serialization.Serializable

private const val ROLE_COMPOSER = "作曲家"
private const val ROLE_WORK = "作品集"

@Serializable
data class WorkCredit(
    val role: String,
    val name: String
)

@Serializable
data class AlbumMovement(
    val songId: Long,
    val name: String
)

@Serializable
data class AlbumWork(
    val name: String?,
    val composer: String?,
    val performers: List<WorkCredit>,
    val movements: List<AlbumMovement>
) {
    val hasWorkName: Boolean get() = !name.isNullOrBlank()

    // 组标题，没有作品名时用作曲家
    val heading: String? get() = name?.takeIf { it.isNotBlank() } ?: composer?.takeIf { it.isNotBlank() }
}

data class TrackWorkInfo(
    val songId: Long,
    val movementName: String,
    val workName: String,
    val composer: String?,
    val performers: List<WorkCredit>
)

private fun splitRoleValue(raw: String?): WorkCredit? {
    val text = raw?.trim().orEmpty()
    if (text.isEmpty()) return null
    val idx = text.indexOf(": ")
    if (idx < 0) return null
    val role = text.substring(0, idx).trim()
    val name = text.substring(idx + 2).trim()
    if (role.isEmpty() || name.isEmpty()) return null
    return WorkCredit(role = role, name = name)
}

private fun firstColonIndex(text: String): Int {
    val half = text.indexOf(':')
    val full = text.indexOf('：')
    return when {
        half < 0 -> full
        full < 0 -> half
        else -> minOf(half, full)
    }
}

private fun stripSharedMovementPrefix(movements: List<AlbumMovement>): List<AlbumMovement> {
    if (movements.size < 2) return movements
    val splitPairs = movements.map { movement ->
        val idx = firstColonIndex(movement.name)
        if (idx <= 0) return movements
        val prefix = movement.name.substring(0, idx).trim()
        val suffix = movement.name.substring(idx + 1).trim()
        if (prefix.isEmpty() || suffix.isEmpty()) return movements
        prefix to suffix
    }
    val commonPrefix = splitPairs.first().first
    if (splitPairs.any { it.first != commonPrefix }) return movements
    return movements.zip(splitPairs) { movement, (_, suffix) ->
        movement.copy(name = suffix)
    }
}

// 解析服务端原始 showreels，不做屏蔽歌手过滤
fun parseAlbumShowreels(showreels: List<ShowreelDto>?): List<AlbumWork> {
    if (showreels.isNullOrEmpty()) return emptyList()
    val result = ArrayList<AlbumWork>(showreels.size)
    for (dto in showreels) {
        val rawMovements = dto.songList.orEmpty().mapNotNull { song ->
            val id = song.songId?.trim()?.toLongOrNull() ?: return@mapNotNull null
            val name = song.songName?.trim().orEmpty()
            AlbumMovement(songId = id, name = name)
        }
        if (rawMovements.isEmpty()) continue

        val titleCredit = splitRoleValue(dto.showreelName)
        val isComposerOnlyGroup = titleCredit?.role == ROLE_COMPOSER
        val workName = when {
            isComposerOnlyGroup -> null
            titleCredit?.role == ROLE_WORK -> titleCredit.name
            else -> dto.showreelName?.trim()?.takeIf { it.isNotEmpty() }
        }

        val explicitComposer = splitRoleValue(dto.composerName)?.name
            ?: titleCredit?.takeIf { isComposerOnlyGroup }?.name

        val otherCredits = dto.otherArtists.orEmpty().mapNotNull(::splitRoleValue)
        val resolvedComposer: String?
        val performers: List<WorkCredit>
        if (explicitComposer != null) {
            resolvedComposer = explicitComposer
            performers = otherCredits
        } else {
            val composerIndex = otherCredits.indexOfFirst { it.role == ROLE_COMPOSER }
            if (composerIndex >= 0) {
                resolvedComposer = otherCredits[composerIndex].name
                performers = otherCredits.filterIndexed { index, _ -> index != composerIndex }
            } else {
                resolvedComposer = null
                performers = otherCredits
            }
        }

        result.add(
            AlbumWork(
                name = workName,
                composer = resolvedComposer,
                performers = performers,
                movements = stripSharedMovementPrefix(rawMovements)
            )
        )
    }
    return result
}

// 剔除不在可见 tracks 中的歌曲（如被屏蔽歌手过滤）；若有可见曲目未覆盖或顺序不一致则整张退回平铺
fun resolveVisibleAlbumWorks(
    rawWorks: List<AlbumWork>,
    visibleTrackIds: List<Long>
): List<AlbumWork> {
    if (rawWorks.isEmpty() || visibleTrackIds.isEmpty()) return emptyList()
    val visibleSet = visibleTrackIds.toHashSet()
    // 重复曲目会让列表 key 冲突
    if (visibleSet.size != visibleTrackIds.size) return emptyList()
    val filtered = ArrayList<AlbumWork>(rawWorks.size)
    val groupedIds = ArrayList<Long>(visibleTrackIds.size)
    for (work in rawWorks) {
        val visibleMovements = work.movements.filter { it.songId in visibleSet }
        if (visibleMovements.isEmpty()) continue
        filtered.add(work.copy(movements = visibleMovements))
        visibleMovements.forEach { groupedIds.add(it.songId) }
    }
    return if (groupedIds == visibleTrackIds && filtered.any { it.heading != null }) {
        filtered
    } else {
        emptyList()
    }
}

private val MOVEMENT_NUMBER_REGEX = Regex("第[0-9一二三四五六七八九十百零两〇]+乐章")
private val TRAILING_WORK_SEPARATORS = charArrayOf(' ', '\t', ':', '：', '-', '–', '—', ',', '，', '·', '/', ';', '；')

// 拆分作品译名与乐章译名：优先从“第N乐章”前切分，否则按首个中英文冒号切分
fun splitWorkTranslation(text: String): Pair<String, String>? {
    val trimmed = text.trim()
    if (trimmed.isEmpty()) return null
    val match = MOVEMENT_NUMBER_REGEX.find(trimmed)
    if (match != null) {
        val workPart = trimmed.substring(0, match.range.first).trimEnd(*TRAILING_WORK_SEPARATORS).trim()
        val movementPart = trimmed.substring(match.range.first).trim()
        return if (workPart.isNotEmpty() && movementPart.isNotEmpty()) workPart to movementPart else null
    }
    val idx = firstColonIndex(trimmed)
    if (idx <= 0) return null
    val workPart = trimmed.substring(0, idx).trim()
    val movementPart = trimmed.substring(idx + 1).trim()
    return if (workPart.isNotEmpty() && movementPart.isNotEmpty()) workPart to movementPart else null
}

// 正在播放曲目的译名；有作品信息时作品名已单独显示，只取乐章部分
fun playingTranslation(songDetail: Track?, songId: Long?, work: TrackWorkInfo?): String? {
    val translated = songDetail?.takeIf { it.id == songId }?.translatedName ?: return null
    return if (work == null) translated else splitWorkTranslation(translated)?.second ?: translated
}

fun findTrackWorkInfo(works: List<AlbumWork>, trackId: Long): TrackWorkInfo? {
    if (works.isEmpty()) return null
    for (work in works) {
        val workName = work.name?.takeIf { it.isNotBlank() } ?: continue
        val movement = work.movements.firstOrNull { it.songId == trackId && it.name.isNotBlank() } ?: continue
        return TrackWorkInfo(
            songId = trackId,
            movementName = movement.name,
            workName = workName,
            composer = work.composer,
            performers = work.performers
        )
    }
    return null
}

fun hasWorkTitleSeparator(title: String): Boolean = title.contains(':') || title.contains('：')

// 核对 songId，防止切歌期间残留上一首的作品信息
fun resolveTrackWork(work: TrackWorkInfo?, songId: Long?): TrackWorkInfo? =
    work?.takeIf { songId != null && it.songId == songId }

fun formatWorkPerformers(
    performers: List<WorkCredit>,
    roleLabel: (String) -> String
): String = performers.joinToString(" · ") { "${roleLabel(it.role)} ${it.name}" }

// 演出者只有姓名，按组内歌手同名匹配取得 id；匹配不到的 id 为 0
fun resolveCreditArtists(credit: WorkCredit, artists: List<Artist>): List<Artist> {
    fun find(name: String) = artists.firstOrNull { it.id > 0L && it.name.trim().equals(name, ignoreCase = true) }
    // 先整体匹配，姓名自身可能带斜杠
    find(credit.name)?.let { return listOf(it) }
    return credit.name.split('/').map { it.trim() }.filter { it.isNotEmpty() }
        .map { name -> find(name) ?: Artist(name = name) }
}

fun formatPlayerBarWorkSubtitle(work: TrackWorkInfo): String =
    listOfNotNull(work.workName, work.composer?.takeIf { it.isNotBlank() }).joinToString(" · ")
