package com.lin0721.linmusic.core.ui.theme

import android.content.res.Configuration
import androidx.compose.material3.LocalContentColor
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.test.junit4.createComposeRule
import com.lin0721.linmusic.core.preferences.ThemeMode
import com.lin0721.linmusic.core.preferences.ThemeSettings
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test

class AndroidThemeTest {
    @get:Rule val compose = createComposeRule()

    @Test
    fun scaledWindowFollowsNightModeAndExplicitSelectionWins() {
        val day = Configuration().apply {
            uiMode = Configuration.UI_MODE_NIGHT_NO
            densityDpi = 320
            screenWidthDp = 400
        }
        val scale = day.scaledBy(1.25f)
        assertEquals(Configuration.UI_MODE_NIGHT_UNDEFINED, scale.uiMode and Configuration.UI_MODE_NIGHT_MASK)
        assertEquals(400, scale.densityDpi)
        assertEquals(320, scale.screenWidthDp)
        val night = mutableStateOf(false)
        val mode = mutableStateOf(ThemeMode.SYSTEM)
        var foreground = Color.Unspecified
        var immersive = Color.Unspecified
        compose.setContent {
            val config = Configuration(LocalConfiguration.current).apply {
                uiMode = if (night.value) Configuration.UI_MODE_NIGHT_YES else Configuration.UI_MODE_NIGHT_NO
                updateFrom(scale)
            }
            CompositionLocalProvider(LocalConfiguration provides config) {
                MelodiaTheme(ThemeSettings(mode = mode.value)) {
                    foreground = LocalContentColor.current
                    ImmersiveTheme(base = null) { immersive = LocalContentColor.current }
                }
            }
        }
        compose.runOnIdle {
            assertEquals(MelodiaPalettes.light.textPrimary, foreground)
            assertEquals(MelodiaPalettes.dark.textPrimary, immersive)
            night.value = true
        }
        compose.runOnIdle {
            assertEquals(MelodiaPalettes.dark.textPrimary, foreground)
            mode.value = ThemeMode.LIGHT
        }
        compose.runOnIdle {
            assertEquals(MelodiaPalettes.light.textPrimary, foreground)
            night.value = false
            mode.value = ThemeMode.DARK
        }
        compose.runOnIdle { assertEquals(MelodiaPalettes.dark.textPrimary, foreground) }
    }

    @Test
    fun closingOneImmersiveLayerKeepsTheOtherRequest() {
        val requests = mutableIntStateOf(0)
        val player = mutableStateOf(true)
        val lyrics = mutableStateOf(true)
        compose.setContent {
            CompositionLocalProvider(LocalLightStatusBarRequests provides requests) {
                LightStatusBarIconsWhile(player.value)
                LightStatusBarIconsWhile(lyrics.value)
            }
        }
        compose.runOnIdle {
            assertEquals(2, requests.intValue)
            lyrics.value = false
        }
        compose.runOnIdle {
            assertEquals(1, requests.intValue)
            player.value = false
        }
        compose.runOnIdle { assertEquals(0, requests.intValue) }
    }
}
