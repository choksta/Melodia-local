package com.lin0721.linmusic.desktop.data

import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import com.lin0721.linmusic.core.preferences.PreferencesStores
import com.lin0721.linmusic.desktop.app.RenderBackend
import com.lin0721.linmusic.desktop.app.WindowBounds
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Before
import org.junit.Test
import java.io.File
import java.nio.file.Files

class DesktopPreferencesStartupSnapshotTest {

    private lateinit var dir: File
    private lateinit var preferences: DesktopPreferences

    @Before
    fun setUp() {
        dir = Files.createTempDirectory("melodia-startup-snapshot-test").toFile()
        preferences = DesktopPreferences(PreferencesStores.get(File(dir, "desktop.preferences_pb")))
    }

    @After
    fun tearDown() {
        dir.deleteRecursively()
    }

    @Test
    fun defaultsAreReturnedWhenEmpty() = runBlocking {
        val snapshot = preferences.loadStartupSnapshot()

        assertNull(snapshot.savedWindow.bounds)
        assertEquals(false, snapshot.savedWindow.maximized)
        assertEquals(RenderBackend.AUTO, snapshot.renderBackend)
        assertEquals(LibraryMode.DEFAULT, snapshot.libraryMode)
        assertEquals(LibraryViewMode.LIST, snapshot.libraryViewMode)
        assertEquals(LibraryViewMode.LIST, snapshot.libraryExpandedViewMode)
        assertNull(snapshot.libraryWidthDp)
        assertNull(snapshot.nowPlayingWidthDp)
        assertEquals(false, snapshot.useSystemTitleBar)
        assertEquals(false, snapshot.forceTransparentWindows)
    }

    @Test
    fun savedStartupFieldsAreReadInSingleSnapshot() = runBlocking {
        val bounds = WindowBounds(100, 80, 1400, 900)
        preferences.saveWindow(bounds, maximized = true)
        preferences.saveRenderBackend(RenderBackend.OPENGL)
        preferences.saveLibraryMode(LibraryMode.RAIL)
        preferences.saveLibraryViewMode(LibraryViewMode.LARGE_GRID)
        preferences.saveLibraryExpandedViewMode(LibraryViewMode.SMALL_GRID)
        preferences.saveLibraryWidth(280f)
        preferences.saveNowPlayingWidth(360f)
        preferences.saveUseSystemTitleBar(true)
        preferences.saveForceTransparentWindows(true)

        val snapshot = preferences.loadStartupSnapshot()

        assertEquals(bounds, snapshot.savedWindow.bounds)
        assertEquals(true, snapshot.savedWindow.maximized)
        assertEquals(RenderBackend.OPENGL, snapshot.renderBackend)
        assertEquals(LibraryMode.RAIL, snapshot.libraryMode)
        assertEquals(LibraryViewMode.LARGE_GRID, snapshot.libraryViewMode)
        assertEquals(LibraryViewMode.SMALL_GRID, snapshot.libraryExpandedViewMode)
        assertEquals(280f, snapshot.libraryWidthDp)
        assertEquals(360f, snapshot.nowPlayingWidthDp)
        assertEquals(true, snapshot.useSystemTitleBar)
        assertEquals(true, snapshot.forceTransparentWindows)
    }

    @Test
    fun expandedViewModeFallsBackToLegacyKeyAndSolidifiesOnDefaultSave() = runBlocking {
        val store = PreferencesStores.get(File(dir, "legacy.preferences_pb"))
        val legacyKey = stringPreferencesKey("library_view_mode")
        store.edit { it[legacyKey] = LibraryViewMode.LARGE_GRID.name }
        val legacyPrefs = DesktopPreferences(store)

        val before = legacyPrefs.loadStartupSnapshot()
        assertEquals(LibraryViewMode.LARGE_GRID, before.libraryViewMode)
        assertEquals(LibraryViewMode.LARGE_GRID, before.libraryExpandedViewMode)

        // 保存默认态前先把旧有效值固化到展开态 key
        legacyPrefs.saveLibraryViewMode(LibraryViewMode.COMPACT_LIST)

        val afterDefaultSave = legacyPrefs.loadStartupSnapshot()
        assertEquals(LibraryViewMode.COMPACT_LIST, afterDefaultSave.libraryViewMode)
        assertEquals(LibraryViewMode.LARGE_GRID, afterDefaultSave.libraryExpandedViewMode)

        legacyPrefs.saveLibraryExpandedViewMode(LibraryViewMode.SMALL_GRID)
        val afterExpandedSave = legacyPrefs.loadStartupSnapshot()
        assertEquals(LibraryViewMode.COMPACT_LIST, afterExpandedSave.libraryViewMode)
        assertEquals(LibraryViewMode.SMALL_GRID, afterExpandedSave.libraryExpandedViewMode)
    }
}
