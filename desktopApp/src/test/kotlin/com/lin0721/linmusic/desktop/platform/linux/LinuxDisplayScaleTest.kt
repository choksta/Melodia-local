package com.lin0721.linmusic.desktop.platform.linux

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayInputStream
import java.io.EOFException

class LinuxDisplayScaleTest {

    @Test
    fun parsesHyprlandMonitorsJsonWithTransformAndDisabled() {
        val raw = """
            [
              {
                "name": "HDMI-A-1",
                "width": 1920,
                "height": 1080,
                "x": 0,
                "y": 0,
                "scale": 1.0,
                "transform": 0,
                "disabled": false
              },
              {
                "name": "eDP-1",
                "width": 1920,
                "height": 1080,
                "x": 1920,
                "y": 0,
                "scale": 1.25,
                "transform": 1,
                "disabled": false
              },
              {
                "name": "DP-2",
                "width": 2560,
                "height": 1440,
                "x": 3840,
                "y": 0,
                "scale": 1.5,
                "transform": 0,
                "disabled": true
              }
            ]
        """.trimIndent()

        val monitors = parseHyprlandMonitorsJson(raw)
        assertNotNull(monitors)
        assertEquals(3, monitors!!.size)

        assertEquals("HDMI-A-1", monitors[0].name)
        assertEquals(1920, monitors[0].effectivePhysicalWidth)
        assertEquals(1080, monitors[0].effectivePhysicalHeight)
        assertFalse(monitors[0].disabled)

        assertEquals("eDP-1", monitors[1].name)
        assertEquals(1, monitors[1].transform)
        assertEquals(1080, monitors[1].effectivePhysicalWidth)
        assertEquals(1920, monitors[1].effectivePhysicalHeight)
        assertEquals(1.25f, monitors[1].scale, 0.001f)

        assertTrue(monitors[2].disabled)
    }

    @Test
    fun parsesHyprlandForceZeroScalingOption() {
        assertEquals(true, parseHyprlandForceZeroScaling("""{"option":"xwayland:force_zero_scaling","int":1}"""))
        assertEquals(false, parseHyprlandForceZeroScaling("""{"option":"xwayland:force_zero_scaling","int":0}"""))
        assertEquals(true, parseHyprlandForceZeroScaling("""{"option":"xwayland:force_zero_scaling","bool":true}"""))
        assertNull(parseHyprlandForceZeroScaling("invalid json"))
    }

    @Test
    fun parsesSwayOutputsJson() {
        val raw = """
            [
              {
                "name": "DP-1",
                "active": true,
                "scale": 1.5,
                "transform": "90",
                "rect": { "x": 0, "y": 0, "width": 720, "height": 1280 },
                "current_mode": { "width": 1920, "height": 1080 }
              },
              {
                "name": "HDMI-A-1",
                "active": false,
                "scale": 1.0,
                "transform": "normal",
                "rect": { "x": 720, "y": 0, "width": 1920, "height": 1080 }
              }
            ]
        """.trimIndent()

        val monitors = parseSwayOutputsJson(raw)
        assertNotNull(monitors)
        assertEquals(2, monitors!!.size)

        val dp = monitors[0]
        assertEquals("DP-1", dp.name)
        assertFalse(dp.disabled)
        assertEquals(1.5f, dp.scale, 0.001f)
        assertEquals(1, dp.transform)
        assertEquals(1920, dp.physicalWidth)
        assertEquals(1080, dp.physicalHeight)
        assertEquals(1080, dp.effectivePhysicalWidth)
        assertEquals(1920, dp.effectivePhysicalHeight)

        val hdmi = monitors[1]
        assertTrue(hdmi.disabled)
        assertEquals(1920, hdmi.physicalWidth)
        assertEquals(1080, hdmi.physicalHeight)
    }

    @Test
    fun roundTripsI3IpcPacket() {
        val payload = """["output"]"""
        val encoded = encodeI3IpcPacket(I3_IPC_SUBSCRIBE, payload)
        val decoded = readI3IpcPacket(ByteArrayInputStream(encoded))
        assertEquals(I3_IPC_SUBSCRIBE, decoded.type)
        assertEquals(payload, decoded.payload)

        val emptyEncoded = encodeI3IpcPacket(I3_IPC_GET_OUTPUTS)
        val emptyDecoded = readI3IpcPacket(ByteArrayInputStream(emptyEncoded))
        assertEquals(I3_IPC_GET_OUTPUTS, emptyDecoded.type)
        assertEquals("", emptyDecoded.payload)
    }

    @Test(expected = IllegalStateException::class)
    fun rejectsInvalidI3IpcMagic() {
        val bad = "bad-ip\u0000\u0000\u0000\u0000\u0003\u0000\u0000\u0000".toByteArray()
        readI3IpcPacket(ByteArrayInputStream(bad))
    }

    @Test(expected = EOFException::class)
    fun rejectsTruncatedI3IpcStream() {
        readI3IpcPacket(ByteArrayInputStream("i3-ipc".toByteArray()))
    }

    @Test
    fun compensatesMixedScalingWhenForceZeroScalingEnabled() {
        for (targetScale in listOf(1.25f, 1.5f, 2.0f)) {
            val monitors = listOf(
                WaylandMonitor("HDMI-A-1", 0, 0, 1920, 1080, 1.0f),
                WaylandMonitor("eDP-1", 1920, 0, 1920, 1080, targetScale)
            )
            val compPrimary = computeDisplayScaleCompensation(
                xScreen = MonitorRect(0, 0, 1920, 1080),
                awtScale = 1.0f,
                monitors = monitors,
                forceZeroScaling = true
            )
            val compScaled = computeDisplayScaleCompensation(
                xScreen = MonitorRect(1920, 0, 1920, 1080),
                awtScale = 1.0f,
                monitors = monitors,
                forceZeroScaling = true
            )
            assertEquals(1.0f, compPrimary, 0.001f)
            assertEquals(targetScale, compScaled, 0.001f)
        }
    }

    @Test
    fun returnsOneWhenForceZeroScalingDisabled() {
        val monitors = listOf(
            WaylandMonitor("eDP-1", 0, 0, 1920, 1080, 1.25f)
        )
        val comp = computeDisplayScaleCompensation(
            xScreen = MonitorRect(0, 0, 1536, 864),
            awtScale = 1.0f,
            monitors = monitors,
            forceZeroScaling = false
        )
        assertEquals(1.0f, comp, 0.001f)
    }

    @Test
    fun dividesMonitorScaleByAwtScale() {
        val monitors = listOf(
            WaylandMonitor("eDP-1", 0, 0, 3840, 2160, 2.5f)
        )
        // awtScale=2.0 时 AWT bounds 为物理分辨率除以 2
        val comp = computeDisplayScaleCompensation(
            xScreen = MonitorRect(0, 0, 1920, 1080),
            awtScale = 2.0f,
            monitors = monitors,
            forceZeroScaling = true
        )
        assertEquals(1.25f, comp, 0.001f)

        val sameScale = computeDisplayScaleCompensation(
            xScreen = MonitorRect(0, 0, 1920, 1080),
            awtScale = 2.0f,
            monitors = listOf(WaylandMonitor("eDP-1", 0, 0, 3840, 2160, 2.0f)),
            forceZeroScaling = true
        )
        assertEquals(1.0f, sameScale, 0.001f)
    }

    @Test
    fun handlesPortraitTransform() {
        val monitors = listOf(
            WaylandMonitor("DP-1", 0, 0, 1920, 1080, 1.25f, transform = 1)
        )
        val comp = computeDisplayScaleCompensation(
            xScreen = MonitorRect(0, 0, 1080, 1920),
            awtScale = 1.0f,
            monitors = monitors,
            forceZeroScaling = true
        )
        assertEquals(1.25f, comp, 0.001f)
    }

    @Test
    fun returnsOneWhenNoMonitorMatches() {
        val monitors = listOf(
            WaylandMonitor("eDP-1", 0, 0, 1920, 1080, 1.5f)
        )
        val comp = computeDisplayScaleCompensation(
            xScreen = MonitorRect(5000, 5000, 800, 600),
            awtScale = 1.0f,
            monitors = monitors,
            forceZeroScaling = true
        )
        assertEquals(1.0f, comp, 0.001f)
    }
}
