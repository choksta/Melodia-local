package com.lin0721.linmusic.core.ui.theme

import androidx.compose.ui.graphics.Color
import com.lin0721.linmusic.core.source.MusicPlatform
import com.lin0721.linmusic.core.ui.skin.Skin
import com.lin0721.linmusic.core.ui.skin.SkinParseResult
import com.lin0721.linmusic.core.ui.skin.SkinParser
import com.lin0721.linmusic.core.ui.skin.resolveSkinPalette
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class PlatformAccentColorsTest {

    @Test
    fun `平台配色上的文字对比度达标`() {
        for (platform in listOf(MusicPlatform.KUGOU, MusicPlatform.QQ)) {
            for (base in listOf(MelodiaPalettes.dark, MelodiaPalettes.light)) {
                val palette = PlatformAccentColors.of(platform, base.isDark)!!.applyTo(base)
                val pairs = mapOf(
                    "onAccent" to (palette.onAccent to palette.accent),
                    "accentText/pane" to (palette.accentText to palette.pane),
                    "accentText/card" to (palette.accentText to palette.cardSurface)
                )
                pairs.forEach { (name, pair) ->
                    val ratio = contrastRatio(pair.first, pair.second)
                    assertTrue("$platform dark=${base.isDark} $name = $ratio", ratio >= 4.5f)
                }
            }
        }
    }

    @Test
    fun `只替换强调色且其他平台不受影响`() {
        val base = MelodiaPalettes.dark
        val palette = PlatformAccentColors.of(MusicPlatform.QQ, isDark = true)!!.applyTo(base)
        assertEquals(base.pane, palette.pane)
        assertEquals(base.textPrimary, palette.textPrimary)
        assertNull(PlatformAccentColors.of(MusicPlatform.NETEASE, isDark = true))
    }

    @Test
    fun `没有自选主色时默认色跟随平台`() {
        for (isDark in listOf(true, false)) {
            val base = MelodiaPalettes.of(isDark)
            for (platform in listOf(MusicPlatform.KUGOU, MusicPlatform.QQ)) {
                val expected = PlatformAccentColors.of(platform, isDark)!!.applyTo(base)
                assertEquals(expected, palette(isDark, ThemeAccents.DEFAULT_ID, platform))
                assertEquals(expected, palette(isDark, "unknown", platform))
                assertEquals(expected.accent, ThemeAccents.resolve(ThemeAccents.DEFAULT_ID, null, isDark, platform = platform))
            }
            for (platform in listOf(MusicPlatform.NETEASE, MusicPlatform.LOCAL)) {
                assertEquals(ThemeAccents.presets(isDark).first().color, palette(isDark, ThemeAccents.DEFAULT_ID, platform).accent)
            }
        }
    }

    @Test
    fun `自选主色与皮肤主色不随平台变化`() {
        assertEquals(Color(0xFF9B6BFF), palette(true, "violet", MusicPlatform.KUGOU).accent)
        assertEquals(Color(0xFF123456), palette(true, ThemeAccents.CUSTOM_ID, MusicPlatform.QQ, customHex = "#123456").accent)
        val skin = (SkinParser.parse("""{"format":1,"id":"a","name":"b","colors":{"dark":{"accent":"#1767CC"}}}""") as SkinParseResult.Success).skin
        assertEquals(Color(0xFF1767CC), palette(true, ThemeAccents.DEFAULT_ID, MusicPlatform.QQ, skin = skin).accent)
    }

    @Test
    fun `浅色皮肤换掉面板底色时主色文字仍可读`() {
        val base = MelodiaPalettes.light.copy(pane = Color(0xFFB8C4BC))
        val palette = PlatformAccentColors.of(MusicPlatform.QQ, isDark = false)!!.applyTo(base)
        assertTrue(contrastRatio(palette.accentText, palette.pane) >= 4.5f)
    }

    private fun palette(isDark: Boolean, accentId: String, platform: MusicPlatform, customHex: String? = null, skin: Skin? = null) =
        resolveSkinPalette(isDark, accentId, customHex, skin, platform = platform)
}
