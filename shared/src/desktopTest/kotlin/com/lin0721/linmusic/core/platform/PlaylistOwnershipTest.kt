package com.lin0721.linmusic.core.platform

import com.lin0721.linmusic.core.auth.StoredAccount
import com.lin0721.linmusic.core.source.MusicPlatform
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class PlaylistOwnershipTest {

    private fun qqAccount(uid: Long, platformUid: String) = StoredAccount(
        uid = uid,
        platform = MusicPlatform.QQ,
        platformUid = platformUid,
        credentials = mapOf("encryptUin" to "owvK")
    )

    @Test
    fun `非数字账号不把缺省创建者当成自己`() {
        val account = qqAccount(uid = 0L, platformUid = "wx_abc")
        assertFalse(account.ownsPlaylistOf("qq:other", 0L))
        assertFalse(account.ownsPlaylistOf(null, 0L))
    }

    @Test
    fun `QQ 歌单按加密 uin 或账号 ID 识别创建者`() {
        val account = qqAccount(uid = 10001L, platformUid = "10001")
        assertTrue(account.ownsPlaylistOf("qq:owvK", null))
        assertTrue(account.ownsPlaylistOf("qq:10001", null))
        assertFalse(account.ownsPlaylistOf("qq:other", null))
        assertFalse(account.copy(credentials = emptyMap()).ownsPlaylistOf("qq:owvK", null))
    }

    @Test
    fun `数字创建者按 uid 匹配`() {
        val account = StoredAccount(uid = 7L, platform = MusicPlatform.KUGOU, platformUid = "7")
        assertTrue(account.ownsPlaylistOf(null, 7L))
        assertFalse(account.ownsPlaylistOf(null, 8L))
    }
}
