package com.lin0721.linmusic.core.songavailability

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.staticCompositionLocalOf
import com.lin0721.linmusic.core.player.QueueItem
import com.lin0721.linmusic.core.songquality.qualitySongId
import com.lin0721.linmusic.core.source.MusicPlatform
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map

val LocalSongAvailabilityCache = staticCompositionLocalOf<SongAvailabilityCache?> { null }

// 云盘歌曲播放的是用户上传的文件，与曲库版权无关
fun QueueItem.availabilityLookupId(): Long? =
    qualitySongId()?.takeIf { cloudFileId == null && effectivePlatform == MusicPlatform.NETEASE }

// 仅用于视觉置灰，已下载的歌曲不置灰
@Composable
fun rememberSongUnavailable(
    cache: SongAvailabilityCache?,
    songId: Long?,
    knownSt: Int?,
    downloaded: Boolean = false
): Boolean {
    val lookupId = songId?.takeIf { it > 0L && knownSt == null && !downloaded }
    if (cache == null || lookupId == null) return resolveSongUnavailable(knownSt, null, downloaded)
    val cachedFlow = remember(cache, lookupId) {
        cache.unavailable.map { it[lookupId] }.distinctUntilChanged()
    }
    val cached by cachedFlow.collectAsState(initial = cache.unavailable.value[lookupId])
    val generation by cache.generation.collectAsState()
    LaunchedEffect(cache, lookupId, generation) { cache.request(lookupId) }
    return resolveSongUnavailable(knownSt, cached, downloaded)
}

internal fun resolveSongUnavailable(
    knownSt: Int?,
    cachedUnavailable: Boolean?,
    downloaded: Boolean
): Boolean {
    if (downloaded) return false
    if (knownSt != null) return knownSt < 0
    return cachedUnavailable == true
}
