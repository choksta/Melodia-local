package com.lin0721.linmusic.feature.player.ui

import com.lin0721.linmusic.core.comment.ui.CommentsState
import com.lin0721.linmusic.core.player.domain.LyricLine
import com.lin0721.linmusic.core.preferences.FullPlayerCard
import com.lin0721.linmusic.core.preferences.FullPlayerCardSetting
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class VisibleInfoCardsAiGuideTest {

    private val layout = listOf(FullPlayerCardSetting(FullPlayerCard.LYRICS, visible = true))
    private val emptyComments = CommentsState.Success(emptyList(), emptyList(), 0)

    @Test
    fun `导听不可用时无歌词与纯音乐均隐藏歌词卡`() {
        val emptyState = PlayerSongDetailState(isLyricsLoading = false, lyrics = emptyList())
        val pureMusicState = PlayerSongDetailState(
            isLyricsLoading = false,
            lyrics = listOf(LyricLine(timeMs = 0L, text = "纯音乐"))
        )

        assertTrue(visibleInfoCards(emptyState, emptyComments, layout, aiGuideAvailable = false).cards.isEmpty())
        assertTrue(visibleInfoCards(pureMusicState, emptyComments, layout, aiGuideAvailable = false).cards.isEmpty())
    }

    @Test
    fun `导听可用时无歌词与纯音乐均展示歌词卡位置_但需等待歌词加载完成`() {
        val loadingState = PlayerSongDetailState(isLyricsLoading = true, lyrics = emptyList())
        val loadingResult = visibleInfoCards(loadingState, emptyComments, layout, aiGuideAvailable = true)
        assertFalse(loadingResult.allSettled)
        assertTrue(loadingResult.cards.isEmpty())

        // 切歌后歌词尚未开始加载，或仍有来源未返回
        val pendingState = PlayerSongDetailState(isLyricsLoading = false, isMiniLyricLoading = true)
        val pendingResult = visibleInfoCards(pendingState, emptyComments, layout, aiGuideAvailable = true)
        assertFalse(pendingResult.allSettled)
        assertTrue(pendingResult.cards.isEmpty())

        val emptyState = PlayerSongDetailState(isMiniLyricLoading = false, lyrics = emptyList())
        val emptyResult = visibleInfoCards(emptyState, emptyComments, layout, aiGuideAvailable = true)
        assertTrue(emptyResult.allSettled)
        assertEquals(listOf(FullPlayerCard.LYRICS), emptyResult.cards)

        val pureMusicState = PlayerSongDetailState(
            isMiniLyricLoading = false,
            lyrics = listOf(LyricLine(timeMs = 0L, text = "纯音乐"))
        )
        val pureResult = visibleInfoCards(pureMusicState, emptyComments, layout, aiGuideAvailable = true)
        assertTrue(pureResult.allSettled)
        assertEquals(listOf(FullPlayerCard.LYRICS), pureResult.cards)
    }
}
