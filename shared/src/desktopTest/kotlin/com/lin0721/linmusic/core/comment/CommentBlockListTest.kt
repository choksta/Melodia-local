package com.lin0721.linmusic.core.comment

import com.lin0721.linmusic.core.comment.domain.CommentFloorState
import com.lin0721.linmusic.core.comment.ui.CommentsState
import com.lin0721.linmusic.core.model.BeRepliedComment
import com.lin0721.linmusic.core.model.CommentItem
import com.lin0721.linmusic.core.model.CommentUser
import com.lin0721.linmusic.core.source.MusicPlatform
import com.lin0721.linmusic.feature.podcast.ui.InMemoryPreferencesStore
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class CommentBlockListTest {

    private val blockedUser = CommentUser(42L, "同名")
    private val blocked = CommentItem(1L, blockedUser, "你好")
    // 平台不同、id 相同
    private val other = CommentItem(2L, blockedUser.copy(platform = MusicPlatform.KUGOU), "你好")
    private val list = CommentBlockList(listOf(BlockedCommenter(MusicPlatform.NETEASE, 42L, "同名")))

    @Test
    fun `隐藏被屏蔽者的评论与引用，保留分页游标`() {
        val quoting = other.copy(beReplied = listOf(BeRepliedComment(blockedUser, "你好")))
        val state = CommentsState.Success(listOf(blocked), listOf(blocked, quoting), 200, cursor = "next", hasMore = true)

        val visible = list.visible(state) as CommentsState.Success

        assertTrue(visible.hotComments.isEmpty())
        assertEquals(listOf(quoting.copy(beReplied = emptyList())), visible.comments)
        assertEquals("next", visible.cursor)
        assertTrue(visible.hasMore)
    }

    @Test
    fun `楼主被屏蔽时整层不可见，否则只隐藏对应回复`() {
        val floor = CommentFloorState.Success(blocked, listOf(other, blocked), hasMore = false)

        assertEquals(CommentFloorState.Idle, list.visible(floor))
        assertEquals(listOf(other), (list.visible(floor.copy(ownerComment = other)) as CommentFloorState.Success).replies)
    }

    @Test
    fun `没有用户 id 时按昵称识别`() {
        val anonymous = BlockedCommenter(MusicPlatform.QQ, 0L, "甲")

        assertTrue(anonymous.matches(CommentUser(0L, "甲", platform = MusicPlatform.QQ)))
        assertFalse(anonymous.matches(CommentUser(0L, "乙", platform = MusicPlatform.QQ)))
        assertFalse(anonymous.matches(CommentUser(0L, "甲", platform = MusicPlatform.NETEASE)))
        assertFalse(anonymous.matches(CommentUser(7L, "甲", platform = MusicPlatform.QQ)))
    }

    @Test
    fun `屏蔽去重并可解除，无法识别的用户不写入`() = runTest {
        val store = CommentBlockStore(InMemoryPreferencesStore())

        assertTrue(store.block(blockedUser))
        assertTrue(store.block(blockedUser.copy(nickname = "改名后")))
        assertFalse(store.block(CommentUser()))
        assertEquals(list, store.blockList.first())

        assertTrue(store.unblock(list.users.single()))
        assertEquals(CommentBlockList(), store.blockList.first())
    }

    @Test
    fun `本人评论按平台规则识别`() {
        val netease = CommentsState.Success(emptyList(), emptyList(), 0)
        assertTrue(netease.isOwnComment(blocked, 42L))
        assertFalse(netease.isOwnComment(blocked, 43L))
        assertFalse(netease.isOwnComment(blocked, null))

        val qq = netease.copy(platform = MusicPlatform.QQ)
        assertTrue(qq.isOwnComment(blocked.copy(isSelf = true), null))
        assertFalse(qq.isOwnComment(blocked, 42L))
    }
}
