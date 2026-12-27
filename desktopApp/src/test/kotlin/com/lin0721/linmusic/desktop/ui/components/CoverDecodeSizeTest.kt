package com.lin0721.linmusic.desktop.ui.components

import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import org.junit.Assert.assertEquals
import org.junit.Test

class CoverDecodeSizeTest {

    @Test
    fun followsDisplayDensity() {
        assertEquals(200, coverDecodePx(200.dp, 1f))
        assertEquals(300, coverDecodePx(200.dp, 1.5f))
        assertEquals(400, coverDecodePx(200.dp, 2f))
    }

    @Test
    fun keepsSizeStableWhileDensityChangesContinuously() {
        val sizes = (101..150).map { coverDecodePx(480.dp, it / 100f) }.distinct()
        assertEquals(listOf(720), sizes)
    }

    @Test
    fun neverExceedsTwiceTheRequestedSize() {
        assertEquals(960, coverDecodePx(480.dp, 20f))
    }

    @Test
    fun handlesUnspecifiedAndTinySizes() {
        assertEquals(160, coverDecodePx(Dp.Unspecified, 3f))
        assertEquals(1, coverDecodePx(0.dp, 1f))
    }
}
