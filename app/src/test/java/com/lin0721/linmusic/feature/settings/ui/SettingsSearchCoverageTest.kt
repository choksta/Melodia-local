package com.lin0721.linmusic.feature.settings.ui

import com.lin0721.linmusic.core.i18n.EnStrings
import com.lin0721.linmusic.core.i18n.MelodiaStrings
import com.lin0721.linmusic.core.i18n.ZhCnStrings
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

// 设置页新增行却忘了登记搜索索引时会失败
class SettingsSearchCoverageTest {

    // 标题带动态内容或位于下级页面的行，由对应条目代为收录
    private val coveredByEntryId = mapOf(
        "settingsStrings.playerPageModeTitle" to "appearance_player_mode",
        "settingsStrings.sidePlayerPositionTitle" to "appearance_side_position",
        "audio.eqSystemAudioEffectTitle" to "playback_equalizer"
    )

    // 标题来自运行时数据，无法登记
    private val dynamicTitleRefs = setOf("active.page", "credit.name", "item.title", "sheet.title")

    // 排除函数调用形式的标题
    private val rowTitleRegex = Regex("""Settings(?:Switch)?Row\(\s*title\s*=\s*(\w+\.\w+)\b(?!\()""")

    @Test
    fun allSettingsRowTitlesAreIndexed() {
        val refs = settingsSources().flatMap { file -> rowTitleRegex.findAll(file.readText()).map { it.groupValues[1] } }.toSet()
        assertTrue("未扫描到任何设置行", refs.isNotEmpty())

        listOf<MelodiaStrings>(ZhCnStrings, EnStrings).forEach { strings ->
            val entries = strings.settings.searchEntries
            assertTrue(entries.map { it.id }.containsAll(coveredByEntryId.values))

            val indexedTitles = entries.map { it.title }.toSet()
            val missing = (refs - dynamicTitleRefs - coveredByEntryId.keys)
                .associateWith { titleOf(it, strings) }
                .filterValues { it !in indexedTitles }
            assertEquals("设置行未登记到 searchEntries", emptyMap<String, String>(), missing)
        }
    }

    private fun settingsSources(): List<File> {
        val path = "src/main/java/com/lin0721/linmusic/feature/settings/ui"
        val dir = listOf(File(path), File("app/$path")).first { it.isDirectory }
        return dir.listFiles { file -> file.extension == "kt" }.orEmpty().toList()
    }

    private fun titleOf(ref: String, strings: MelodiaStrings): String {
        val (ownerName, property) = ref.split('.')
        val owner: Any = when (ownerName) {
            "settingsStrings" -> strings.settings
            "pd" -> strings.settingsDetail.playbackDownload
            "qs" -> strings.settingsDetail.qualitySources
            "ns" -> strings.settingsDetail.networkStorage
            "lyricsStrings" -> strings.settingsDetail.lyrics
            "accountAbout" -> strings.settingsDetail.accountAbout
            "strings" -> strings.settingsDetail.aiGuide
            "audio", "eqAudio" -> strings.player.audio
            else -> error("未知的文案来源：$ref")
        }
        return owner.javaClass.getMethod("get" + property.replaceFirstChar(Char::uppercase)).invoke(owner) as String
    }
}
