package com.lin0721.linmusic.feature.player.ui

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class DefaultActionRowLayoutTest {

    @Test
    fun `常规宽度下音质保持整行居中且设备名只用到音质左侧`() {
        val placement = calculateDefaultActionRowLayout(
            totalWidth = 360,
            buttonsWidth = 84,
            centerWidth = 60,
            gapPx = 8,
            minQualityWidthPx = 36,
            minDeviceIconWidthPx = 40
        )
        assertTrue(placement.showCenter)
        assertEquals(150, placement.centerX)
        assertEquals(142, placement.deviceMaxWidth)
        assertEquals(276, placement.buttonsX)
    }

    @Test
    fun `无音质时设备名可用到右侧按钮之前`() {
        val placement = calculateDefaultActionRowLayout(
            totalWidth = 360,
            buttonsWidth = 84,
            centerWidth = 0,
            gapPx = 8,
            minQualityWidthPx = 36,
            minDeviceIconWidthPx = 40
        )
        assertFalse(placement.showCenter)
        assertEquals(268, placement.deviceMaxWidth)
        assertEquals(276, placement.buttonsX)
    }

    @Test
    fun `极窄宽度下空间不足时隐藏音质并保留设备槽位`() {
        val placement = calculateDefaultActionRowLayout(
            totalWidth = 150,
            buttonsWidth = 84,
            centerWidth = 40,
            gapPx = 8,
            minQualityWidthPx = 36,
            minDeviceIconWidthPx = 40
        )
        assertFalse(placement.showCenter)
        assertEquals(58, placement.deviceMaxWidth)
        assertEquals(66, placement.buttonsX)
    }

    @Test
    fun `零宽度边界下不产生负值`() {
        val placement = calculateDefaultActionRowLayout(
            totalWidth = 0,
            buttonsWidth = 84,
            centerWidth = 40,
            gapPx = 8,
            minQualityWidthPx = 36,
            minDeviceIconWidthPx = 40
        )
        assertFalse(placement.showCenter)
        assertEquals(0, placement.deviceMaxWidth)
        assertEquals(0, placement.buttonsX)
    }

    @Test
    fun `靠右按钮组一行放不下时均分换行`() {
        assertEquals(5, actionsPerLine(List(5) { 40 }, maxWidth = 200))
        assertEquals(3, actionsPerLine(List(5) { 40 }, maxWidth = 199))
        assertEquals(5, actionsPerLine(List(9) { 40 }, maxWidth = 270))
        assertEquals(2, actionsPerLine(listOf(40, 120, 40, 40), maxWidth = 200))
        assertEquals(1, actionsPerLine(listOf(40, 40), maxWidth = 30))
        assertEquals(0, actionsPerLine(emptyList(), maxWidth = 200))
    }
}
