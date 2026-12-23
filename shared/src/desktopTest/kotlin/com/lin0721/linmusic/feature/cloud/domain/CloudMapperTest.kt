package com.lin0721.linmusic.feature.cloud.domain

import com.lin0721.linmusic.core.download.toDownloadTrackInfo
import com.lin0721.linmusic.core.model.Album
import com.lin0721.linmusic.core.model.Artist
import com.lin0721.linmusic.feature.cloud.data.CloudSimpleSong
import com.lin0721.linmusic.feature.cloud.data.CloudSongItem
import org.junit.Assert.assertEquals
import org.junit.Test

class CloudMapperTest {

    @Test
    fun matchedSongPlaysOfficialId() {
        val item = CloudSongItem(songId = 900, matchType = "matched", simpleSong = CloudSimpleSong(id = 186016))
        val song = item.toDomain(0)
        assertEquals(900L, song.songId)
        assertEquals(186016L, song.playSongId)
    }

    @Test
    fun unmatchedOrMissingIdFallsBackToCloudId() {
        assertEquals(900L, CloudSongItem(songId = 900, matchType = "unmatched", simpleSong = CloudSimpleSong(id = 5)).toDomain(0).playSongId)
        assertEquals(900L, CloudSongItem(songId = 900, matchType = "matched").toDomain(0).playSongId)
    }

    @Test
    fun matchedQueueItemFetchesUrlByCloudId() {
        val item = CloudSongItem(songId = 900, matchType = "matched", simpleSong = CloudSimpleSong(id = 186016)).toDomain(0).toQueueItem()
        assertEquals(186016L, item.songId)
        assertEquals(900L, item.playbackUrlSongId)
    }

    @Test
    fun matchedDownloadFetchesUrlByCloudId() {
        val info = CloudSongItem(songId = 900, matchType = "matched", simpleSong = CloudSimpleSong(id = 186016)).toDomain(0).toDownloadTrackInfo()
        assertEquals(186016L, info.songId)
        assertEquals(900L, info.downloadUrlSongId)
    }

    @Test
    fun unmatchedQueueItemFetchesUrlByCloudId() {
        val item = CloudSongItem(songId = 900, matchType = "unmatched").toDomain(0).toQueueItem()
        assertEquals(900L, item.cloudFileId)
        assertEquals(900L, item.playbackUrlSongId)
    }

    @Test
    fun matchedSongParsesArtistAndAlbumIds() {
        val item = CloudSongItem(
            songId = 900,
            songName = "稻香",
            matchType = "matched",
            simpleSong = CloudSimpleSong(
                id = 186016,
                ar = listOf(Artist(id = 6452, name = "周杰伦"), Artist(id = 2116, name = "陈奕迅")),
                al = Album(id = 18908, name = "魔杰座", picUrl = "https://img/cover.jpg"),
                dt = 223000
            )
        )
        val song = item.toDomain(0)
        assertEquals(listOf(6452L, 2116L), song.artistIds)
        assertEquals(18908L, song.albumId)

        val track = song.toTrack()
        assertEquals(186016L, track.id)
        assertEquals("稻香", track.name)
        assertEquals(listOf(Artist(id = 6452L, name = "周杰伦"), Artist(id = 2116L, name = "陈奕迅")), track.ar)
        assertEquals(Album(id = 18908L, name = "魔杰座", picUrl = "https://img/cover.jpg"), track.al)
        assertEquals(223000L, track.dt)
    }

    @Test
    fun unmatchedSongLeavesArtistAndAlbumIdsEmpty() {
        val item = CloudSongItem(
            songId = 900,
            songName = "自传",
            artist = "未知歌手",
            album = "未知专辑",
            matchType = "unmatched",
            simpleSong = CloudSimpleSong(
                id = 186016,
                ar = listOf(Artist(id = 6452, name = "周杰伦")),
                al = Album(id = 18908, name = "魔杰座", picUrl = "https://img/placeholder.jpg")
            )
        )
        val song = item.toDomain(0)
        assertEquals(emptyList<Long>(), song.artistIds)
        assertEquals(0L, song.albumId)

        val track = song.toTrack()
        assertEquals(900L, track.id)
        assertEquals(listOf(Artist(id = 0L, name = "未知歌手")), track.ar)
        assertEquals(Album(id = 0L, name = "未知专辑", picUrl = ""), track.al)
    }

    @Test
    fun toTrackClearsArtistIdsWhenCountMismatches() {
        val song = CloudSong(
            songId = 900,
            name = "合唱",
            artist = "歌手A / 歌手B",
            album = "专辑",
            bitrate = 320000,
            fileSizeBytes = 1024,
            fileSizeText = "1 KB",
            addedAtText = "刚刚",
            coverUrl = null,
            isUnmatched = false,
            playSongId = 1001,
            artistIds = listOf(10L),
            albumId = 20L
        )
        val track = song.toTrack()
        assertEquals(listOf(Artist(id = 0L, name = "歌手A"), Artist(id = 0L, name = "歌手B")), track.ar)
        assertEquals(20L, track.al.id)
    }
}
