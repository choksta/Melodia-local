package com.lin0721.linmusic.desktop.data

import com.lin0721.linmusic.core.preferences.PreferencesStores
import com.lin0721.linmusic.desktop.platform.HotkeyAction
import com.lin0721.linmusic.desktop.platform.HotkeyCombo
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Before
import org.junit.Test
import java.io.File
import java.nio.file.Files

class DesktopPreferencesHotkeysTest {

    private lateinit var dir: File
    private lateinit var preferences: DesktopPreferences

    @Before
    fun setUp() {
        dir = Files.createTempDirectory("melodia-hotkey-prefs-test").toFile()
        preferences = DesktopPreferences(PreferencesStores.get(File(dir, "desktop.preferences_pb")))
    }

    @After
    fun tearDown() {
        dir.deleteRecursively()
    }

    @Test
    fun defaultsAreDistinct() = runBlocking {
        val hotkeys = preferences.hotkeys.first()

        assertEquals(HotkeyCombo.defaults, hotkeys)
        assertEquals(HotkeyAction.entries.size, hotkeys.values.toSet().size)
    }

    @Test
    fun actionMissingFromSavedConfigUsesDefault() = runBlocking {
        preferences.saveHotkeys(HotkeyCombo.defaults - HotkeyAction.ToggleMainWindow)

        assertEquals("Ctrl+Alt+M", preferences.hotkeys.first()[HotkeyAction.ToggleMainWindow]?.label)
    }

    @Test
    fun missingActionStaysUnsetWhenItsDefaultIsTaken() = runBlocking {
        val taken = HotkeyCombo.defaults.getValue(HotkeyAction.ToggleMainWindow)
        preferences.saveHotkeys(HotkeyCombo.defaults - HotkeyAction.ToggleMainWindow + (HotkeyAction.PlayPause to taken))

        val hotkeys = preferences.hotkeys.first()

        assertEquals(taken, hotkeys[HotkeyAction.PlayPause])
        assertNull(hotkeys[HotkeyAction.ToggleMainWindow])
    }

    @Test
    fun clearedActionStaysUnset() = runBlocking {
        preferences.saveHotkeys(HotkeyCombo.defaults + (HotkeyAction.ToggleMainWindow to null))

        assertNull(preferences.hotkeys.first()[HotkeyAction.ToggleMainWindow])
    }
}
