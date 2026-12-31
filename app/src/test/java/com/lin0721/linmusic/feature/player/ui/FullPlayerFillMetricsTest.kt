package com.lin0721.linmusic.feature.player.ui

import org.junit.Assert.assertEquals
import org.junit.Test

class FullPlayerFillMetricsTest {

    @Test
    fun `信息卡片起始下标按实际插入的留白项计算`() {
        assertEquals(6, fullPlayerInfoStartIndex(hasFillGap = false, hasItemGap = false))
        assertEquals(10, fullPlayerInfoStartIndex(hasFillGap = false, hasItemGap = true))
        assertEquals(11, fullPlayerInfoStartIndex(hasFillGap = true, hasItemGap = false))
        assertEquals(11, fullPlayerInfoStartIndex(hasFillGap = true, hasItemGap = true))
    }

    @Test
    fun `仅统计锚点之前的留白项且不含 tail`() {
        val items = listOf(
            "cover" to 800,
            "${FullPlayerFillGapKeyPrefix}1" to 40,
            "song_info" to 120,
            "mini_lyric" to 60,
            "${FullPlayerFillGapKeyPrefix}2" to 40,
            "progress" to 100,
            "${FullPlayerFillGapKeyPrefix}3" to 40,
            "controls" to 140,
            "${FullPlayerFillGapKeyPrefix}4" to 40,
            "actions" to 80,
            FullPlayerFillGapTailKey to 90,
            "lyrics" to 400
        )
        assertEquals(160, sumFillGapHeightBeforeAnchor(items, anchorKey = "actions"))
    }

    @Test
    fun `无留白项时扣除高度为零`() {
        val items = listOf(
            "cover" to 800,
            "song_info" to 120,
            "actions" to 80
        )
        assertEquals(0, sumFillGapHeightBeforeAnchor(items, anchorKey = "actions"))
    }
}
