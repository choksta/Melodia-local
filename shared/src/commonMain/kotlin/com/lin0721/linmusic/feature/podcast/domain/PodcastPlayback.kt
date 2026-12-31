package com.lin0721.linmusic.feature.podcast.domain

import com.lin0721.linmusic.core.download.DownloadTrackInfo
import com.lin0721.linmusic.core.download.yearFromEpochMillis
import com.lin0721.linmusic.core.i18n.AppI18n
import com.lin0721.linmusic.core.player.PlaySource
import com.lin0721.linmusic.core.player.PlaybackController
import com.lin0721.linmusic.core.player.QueueItem

// 队列项的副标题：电台名 · 主播名
fun podcastSubtitle(radioName: String, djName: String): String = listOfNotNull(
    radioName.takeIf { it.isNotBlank() },
    djName.takeIf { it.isNotBlank() }
).joinToString(" · ")

// 节目的播放 id 是 mainSong，不是节目自身 id
fun PodcastProgram.toQueueItem(): QueueItem = QueueItem(
    songId = songId,
    title = name,
    artist = podcastSubtitle(radioName, djName),
    coverUrl = coverUrl,
    radioId = radioId,
    durationMs = durationMs
)

fun PodcastProgressEntry.toQueueItem(): QueueItem = QueueItem(
    songId = songId,
    title = title,
    artist = subtitle,
    coverUrl = coverUrl,
    radioId = radioId,
    durationMs = durationMs
)

// 听完或没有记录从头播，否则从上次进度续播
fun resumePositionOf(songId: Long, progress: Map<Long, PodcastProgressEntry>): Long {
    val entry = progress[songId] ?: return 0L
    return if (entry.isFinished) 0L else entry.positionMs
}

fun PodcastProgram.toDownloadTrackInfo(): DownloadTrackInfo = DownloadTrackInfo(
    songId = songId,
    songName = name,
    artistName = podcastSubtitle(radioName, djName),
    albumName = radioName,
    coverUrl = coverUrl.takeIf { it.isNotBlank() },
    albumYear = yearFromEpochMillis(createTimeMs),
    durationMs = durationMs,
    isPodcast = true,
    radioId = radioId
)

// 从指定一期起播，整段节目列表作为队列；起播那期有未听完的进度则续播
// reverseQueue 为真时（例如电台详情页处于「最新 · 倒序」展示），队列反转为从旧到新排列，
// 并同步映射起播下标，使下一集指向更新的一期而非更早的一期
fun PlaybackController.playPodcastPrograms(
    programs: List<PodcastProgram>,
    index: Int,
    progress: Map<Long, PodcastProgressEntry>,
    reverseQueue: Boolean = false
) {
    if (programs.isEmpty()) return
    val safeIndex = index.coerceIn(programs.indices)
    val startProgram = programs[safeIndex]
    val queuePrograms = if (reverseQueue) programs.asReversed() else programs
    val startIndex = if (reverseQueue) programs.lastIndex - safeIndex else safeIndex
    val source = startProgram.radioId.takeIf { it > 0L }?.let { rid ->
        PlaySource(
            kind = PlaySource.Kind.RADIO,
            id = rid,
            name = startProgram.radioName.ifBlank { AppI18n.current.podcast.podcastFallbackName },
            coverUrl = startProgram.coverUrl
        )
    }
    playQueue(
        items = queuePrograms.map { it.toQueueItem() },
        startIndex = startIndex,
        playContext = PlaybackController.CONTEXT_PODCAST,
        source = source,
        startPositionMs = resumePositionOf(startProgram.songId, progress)
    )
}

// 「更多节目」取当前这期附近的几期，这期不在列表里时取最新的
fun selectRelatedPrograms(
    programs: List<PodcastProgram>,
    currentSongId: Long,
    limit: Int
): List<PodcastProgram> {
    if (limit <= 0 || programs.isEmpty()) return emptyList()
    val unique = programs.distinctBy { it.songId }
    val currentIndex = unique.indexOfFirst { it.songId == currentSongId }
    if (currentIndex < 0) return unique.take(limit)

    // 窗口多留一个位置给当前这期，取出后再剔除
    val windowSize = limit + 1
    val end = (currentIndex - minOf(2, currentIndex, limit) + windowSize).coerceAtMost(unique.size)
    val start = (end - windowSize).coerceAtLeast(0)
    return unique.subList(start, end).filter { it.songId != currentSongId }
}

// 继续收听：单曲队列，从上次进度起播
fun PlaybackController.resumePodcast(entry: PodcastProgressEntry) {
    val source = entry.radioId.takeIf { it > 0L }?.let { rid ->
        PlaySource(
            kind = PlaySource.Kind.RADIO,
            id = rid,
            name = entry.subtitle.substringBefore(" · ").ifBlank { AppI18n.current.podcast.podcastFallbackName },
            coverUrl = entry.coverUrl
        )
    }
    playQueue(
        items = listOf(entry.toQueueItem()),
        startIndex = 0,
        playContext = PlaybackController.CONTEXT_PODCAST,
        source = source,
        startPositionMs = if (entry.isFinished) 0L else entry.positionMs
    )
}
