package com.lin0721.linmusic.desktop.platform.linux

import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.nio.file.Files

class TransparencyRiskTest {

    private val dir: File = Files.createTempDirectory("transparency-risk").toFile()
    private val markerFile = File(dir, "transparent_window.marker")

    @After
    fun cleanup() {
        dir.deleteRecursively()
    }

    private fun risk(
        osName: String = "Linux",
        effectiveApi: String = "OPENGL",
        env: Map<String, String?> = mapOf("WAYLAND_DISPLAY" to "wayland-1"),
        nvidiaPresent: Boolean = true
    ) = isTransparentWindowHighRisk(
        osName = osName,
        effectiveApi = effectiveApi,
        env = env::get,
        fileExists = { path -> path == "/proc/driver/nvidia/version" && nvidiaPresent }
    )

    @Test
    fun highRiskOnlyWhenLinuxNvidiaWaylandAndOpenGl() {
        assertTrue(risk())
        assertTrue(risk(effectiveApi = "opengl"))
        assertFalse(risk(osName = "Windows 11"))
        assertFalse(risk(osName = "Mac OS X"))
        assertFalse(risk(nvidiaPresent = false))
        assertFalse(risk(env = emptyMap()))
        assertFalse(risk(env = mapOf("WAYLAND_DISPLAY" to "   ")))
        assertFalse(risk(effectiveApi = "SOFTWARE"))
        assertFalse(risk(effectiveApi = "DIRECT3D"))
        assertFalse(risk(effectiveApi = "AUTO"))
    }

    @Test
    fun mesaGlxVendorExemptsRisk() {
        assertFalse(risk(env = mapOf("WAYLAND_DISPLAY" to "wayland-1", "__GLX_VENDOR_LIBRARY_NAME" to "mesa")))
        assertFalse(risk(env = mapOf("WAYLAND_DISPLAY" to "wayland-1", "__GLX_VENDOR_LIBRARY_NAME" to " MESA ")))
        assertTrue(risk(env = mapOf("WAYLAND_DISPLAY" to "wayland-1", "__GLX_VENDOR_LIBRARY_NAME" to "nvidia")))
    }

    @Test
    fun shouldUseTransparentWindowFollowsRiskAndOverride() {
        assertTrue(shouldUseTransparentWindow(isHighRisk = false, forceTransparent = false))
        assertTrue(shouldUseTransparentWindow(isHighRisk = false, forceTransparent = true))
        assertFalse(shouldUseTransparentWindow(isHighRisk = true, forceTransparent = false))
        assertTrue(shouldUseTransparentWindow(isHighRisk = true, forceTransparent = true))
    }

    @Test
    fun markerTracksMultipleWindowsUntilAllComplete() {
        val tracker = TransparentWindowMarker(markerFile)
        val first = Any()
        val second = Any()

        assertFalse(tracker.hasStale())
        tracker.markOpening(first)
        assertTrue(markerFile.isFile)
        assertTrue(tracker.hasStale())

        tracker.markOpening(second)
        tracker.completeWindow(first)
        assertTrue(markerFile.isFile)

        tracker.completeWindow(second)
        assertFalse(markerFile.exists())
    }

    @Test
    fun clearAllRemovesMarkerImmediately() {
        val tracker = TransparentWindowMarker(markerFile)
        tracker.markOpening(Any())
        assertTrue(markerFile.isFile)

        tracker.clearAll()

        assertFalse(markerFile.exists())
    }

    @Test
    fun consumeAutoDisableDisablesOnlyWhenHighRiskAndEnabled() {
        var persisted = 0
        markerFile.writeText("123")
        val tracker = TransparentWindowMarker(markerFile)

        val disabled = tracker.consumeAutoDisable(
            isHighRisk = true,
            forceTransparent = true,
            persistDisable = { persisted++ }
        )

        assertTrue(disabled)
        assertEquals(1, persisted)
        assertFalse(markerFile.exists())
    }

    @Test
    fun consumeAutoDisableClearsStaleMarkerWithoutPersistingWhenNotApplicable() {
        var persisted = 0
        val tracker = TransparentWindowMarker(markerFile)

        markerFile.writeText("123")
        assertFalse(tracker.consumeAutoDisable(isHighRisk = false, forceTransparent = true) { persisted++ })
        assertFalse(markerFile.exists())
        assertEquals(0, persisted)

        markerFile.writeText("456")
        assertFalse(tracker.consumeAutoDisable(isHighRisk = true, forceTransparent = false) { persisted++ })
        assertFalse(markerFile.exists())
        assertEquals(0, persisted)
    }

    @Test
    fun consumeAutoDisableWithoutMarkerDoesNothing() {
        var persisted = 0
        val tracker = TransparentWindowMarker(markerFile)

        val disabled = tracker.consumeAutoDisable(isHighRisk = true, forceTransparent = true) { persisted++ }

        assertFalse(disabled)
        assertEquals(0, persisted)
    }

    @Test
    fun consumeAutoDisableSurvivesPersistFailure() {
        val tracker = TransparentWindowMarker(markerFile)
        markerFile.writeText("123")

        val disabled = tracker.consumeAutoDisable(
            isHighRisk = true,
            forceTransparent = true,
            persistDisable = { error("disk full") }
        )

        assertTrue(disabled)
        assertFalse(markerFile.exists())
    }
}
