package com.lin0721.linmusic.core.comment.domain

import com.lin0721.linmusic.core.model.Artist
import com.lin0721.linmusic.core.model.Track
import com.lin0721.linmusic.core.platform.KugouTrackMeta
import com.lin0721.linmusic.core.platform.TrackId
import com.lin0721.linmusic.core.platform.UnifiedArtist
import com.lin0721.linmusic.core.platform.UnifiedTrack
import com.lin0721.linmusic.core.player.QueueItem
import com.lin0721.linmusic.core.source.ExternalTrack
import com.lin0721.linmusic.core.source.MusicPlatform
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class SongCommentTargetTest {

    @Test
    fun `fromTrack网易云正数ID构造Netease请求`() {
        val track = Track(
            id = 10086L,
            name = "晴天",
            ar = listOf(Artist(id = 1L, name = "周杰伦"))
        )

        val request = SongCommentRequests.fromTrack(track)

        assertEquals("晴天", request?.title)
        assertEquals("周杰伦", request?.artist)
        assertEquals(SongCommentTarget.Netease(10086L), request?.target)
    }

    @Test
    fun `fromTrack占位负数ID且无上下文元数据返回null`() {
        val track = Track(id = -123L, name = "本地未匹配")

        assertNull(SongCommentRequests.fromTrack(track))
        assertNull(SongCommentRequests.fromTrack(Track(id = 0L, name = "空ID")))
    }

    @Test
    fun `fromTrack优先使用unified并在track缺失信息时兜底`() {
        val track = Track(id = -1L, name = "")
        val unified = UnifiedTrack(
            id = TrackId.kugou("KG_HASH_1"),
            name = "七里香",
            artists = listOf(UnifiedArtist(name = "周杰伦")),
            artistNames = "周杰伦",
            kugouMeta = KugouTrackMeta(hash = "KG_HASH_1", mixSongId = 999L)
        )
        val external = ExternalTrack(
            id = "ext_1",
            name = "fallback",
            artists = "other",
            platform = MusicPlatform.KUWO
        )

        val request = SongCommentRequests.fromTrack(track, unified = unified, external = external)

        assertEquals("七里香", request?.title)
        assertEquals("周杰伦", request?.artist)
        assertTrue(request?.target is SongCommentTarget.Unified)
        assertEquals(999L, (request?.target as SongCommentTarget.Unified).track.kugouMeta?.mixSongId)
    }

    @Test
    fun `fromTrack无unified时使用external`() {
        val track = Track(id = -2L, name = "稻香", ar = listOf(Artist(name = "周杰伦")))
        val external = ExternalTrack(
            id = "kuwo_1",
            name = "稻香",
            artists = "周杰伦",
            platform = MusicPlatform.KUWO
        )

        val request = SongCommentRequests.fromTrack(track, external = external)

        assertEquals("稻香", request?.title)
        assertEquals("周杰伦", request?.artist)
        assertEquals(SongCommentTarget.External(external), request?.target)
    }

    @Test
    fun `fromExternal艺术家字符串为空时用artistList拼接`() {
        val external = ExternalTrack(
            id = "migu_1",
            name = "合唱",
            artists = "",
            artistList = listOf("甲", "乙"),
            platform = MusicPlatform.MIGU
        )

        val request = SongCommentRequests.fromExternal(external)

        assertEquals("合唱", request.title)
        assertEquals("甲 / 乙", request.artist)
        assertEquals(SongCommentTarget.External(external), request.target)
    }

    @Test
    fun `fromQueueItem过滤播客与未匹配本地曲目`() {
        val podcast = QueueItem(songId = 100L, title = "播客", artist = "主播", coverUrl = "", radioId = 42L)
        val local = QueueItem(songId = 0L, title = "本地录音", artist = "", coverUrl = "", localUri = "file:///a.mp3")

        assertNull(SongCommentRequests.fromQueueItem(podcast))
        assertNull(SongCommentRequests.fromQueueItem(local))
    }

    @Test
    fun `fromQueueItem酷狗与QQ返回Unified`() {
        val kugouItem = QueueItem(
            songId = -10L,
            title = "酷狗歌",
            artist = "歌手A",
            coverUrl = "",
            trackId = TrackId.kugou("HASH_A"),
            kugouMeta = KugouTrackMeta(hash = "HASH_A", mixSongId = 555L)
        )
        val qqItem = QueueItem(
            songId = -11L,
            title = "QQ歌",
            artist = "歌手B",
            coverUrl = "",
            external = ExternalTrack(
                id = "mid_b",
                name = "QQ歌",
                artists = "歌手B",
                platform = MusicPlatform.QQ,
                qqSongId = 888L
            )
        )

        val kgReq = SongCommentRequests.fromQueueItem(kugouItem)
        val qqReq = SongCommentRequests.fromQueueItem(qqItem)

        assertTrue(kgReq?.target is SongCommentTarget.Unified)
        assertEquals(MusicPlatform.KUGOU, (kgReq?.target as SongCommentTarget.Unified).track.platform)
        assertEquals(555L, kgReq.target.track.kugouMeta?.mixSongId)

        assertTrue(qqReq?.target is SongCommentTarget.Unified)
        assertEquals(MusicPlatform.QQ, (qqReq?.target as SongCommentTarget.Unified).track.platform)
        assertEquals(888L, qqReq.target.track.qqSongId)
    }

    @Test
    fun `fromQueueItem其他外部曲目返回External而网易云正数ID返回Netease`() {
        val external = ExternalTrack(id = "kw_1", name = "酷我歌", artists = "歌手C", platform = MusicPlatform.KUWO)
        val kwItem = QueueItem(songId = -12L, title = "酷我歌", artist = "歌手C", coverUrl = "", external = external)
        val neItem = QueueItem(songId = 200L, title = "网易歌", artist = "歌手D", coverUrl = "")

        assertEquals(SongCommentTarget.External(external), SongCommentRequests.fromQueueItem(kwItem)?.target)
        assertEquals(SongCommentTarget.Netease(200L), SongCommentRequests.fromQueueItem(neItem)?.target)
    }
}
