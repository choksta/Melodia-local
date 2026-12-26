package com.lin0721.linmusic.feature.listendata.ui

import org.junit.Assert.assertEquals
import org.junit.Test

class ListenDailyChartGeometryTest {

    private val eps = 1e-3f

    @Test
    fun `空列表返回无效索引`() {
        assertEquals(-1, nearestChartIndex(0f, 0, 300f, 10f))
        assertEquals(-1, nearestChartIndex(150f, 0, 300f, 0f))
    }

    @Test
    fun `单点居中且任意位置均命中索引零`() {
        assertEquals(150f, chartPointX(0, 1, 300f, 10f), eps)
        assertEquals(0, nearestChartIndex(-50f, 1, 300f, 10f))
        assertEquals(0, nearestChartIndex(150f, 1, 300f, 10f))
        assertEquals(0, nearestChartIndex(500f, 1, 300f, 10f))
    }

    @Test
    fun `周视图按内边距均匀分布并支持往返映射`() {
        val count = 7
        val width = 620f
        val inset = 10f

        assertEquals(10f, chartPointX(0, count, width, inset), eps)
        assertEquals(310f, chartPointX(3, count, width, inset), eps)
        assertEquals(610f, chartPointX(6, count, width, inset), eps)

        for (i in 0 until count) {
            val x = chartPointX(i, count, width, inset)
            assertEquals(i, nearestChartIndex(x, count, width, inset))
        }
    }

    @Test
    fun `月视图首末与中间点映射及越界钳制`() {
        val count = 30
        val width = 310f
        val inset = 10f

        assertEquals(10f, chartPointX(0, count, width, inset), eps)
        assertEquals(300f, chartPointX(29, count, width, inset), eps)
        assertEquals(10f, chartPointX(-5, count, width, inset), eps)
        assertEquals(300f, chartPointX(99, count, width, inset), eps)

        assertEquals(0, nearestChartIndex(-100f, count, width, inset))
        assertEquals(0, nearestChartIndex(10f, count, width, inset))
        assertEquals(29, nearestChartIndex(300f, count, width, inset))
        assertEquals(29, nearestChartIndex(999f, count, width, inset))

        for (i in 0 until count) {
            val x = chartPointX(i, count, width, inset)
            assertEquals(i, nearestChartIndex(x, count, width, inset))
        }
    }

    @Test
    fun `内边距过大或可用宽度为零时安全兜底`() {
        assertEquals(50f, chartPointX(0, 7, 100f, 80f), eps)
        assertEquals(50f, chartPointX(6, 7, 100f, 80f), eps)
        assertEquals(0, nearestChartIndex(50f, 7, 100f, 80f))
        assertEquals(0, nearestChartIndex(10f, 7, 0f, 10f))
    }

    @Test
    fun `悬浮标签居中与左右边界钳制`() {
        assertEquals(120f, clampFloatingLabelX(150f, 60f, 300f), eps)
        assertEquals(0f, clampFloatingLabelX(0f, 60f, 300f), eps)
        assertEquals(0f, clampFloatingLabelX(15f, 60f, 300f), eps)
        assertEquals(240f, clampFloatingLabelX(300f, 60f, 300f), eps)
        assertEquals(240f, clampFloatingLabelX(285f, 60f, 300f), eps)
    }

    @Test
    fun `标签宽于容器时钳制在左侧零位`() {
        assertEquals(0f, clampFloatingLabelX(150f, 400f, 300f), eps)
        assertEquals(0f, clampFloatingLabelX(0f, 400f, 300f), eps)
        assertEquals(0f, clampFloatingLabelX(300f, 400f, 300f), eps)
    }
}
