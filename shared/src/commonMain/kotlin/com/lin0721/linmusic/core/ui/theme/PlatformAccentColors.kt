package com.lin0721.linmusic.core.ui.theme

import androidx.compose.runtime.Immutable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import com.lin0721.linmusic.core.source.MusicPlatform

// 酷狗与 QQ 的默认主色，用户没有自选主色时替换默认红
@Immutable
data class PlatformAccentColors(
    val accent: Color,
    val onAccent: Color,
    val accentText: Color
) {
    // 皮肤可能换掉浅色面板底色，主色文字按实际底色校正
    fun applyTo(palette: MelodiaPalette): MelodiaPalette = palette.withAccent(accent).copy(
        onAccent = onAccent,
        accentText = if (palette.isDark) accentText else accentTextOn(accentText, palette.pane)
    )

    companion object {
        private val KUGOU_DARK = PlatformAccentColors(
            accent = Color(0xFF1F6BF2),
            onAccent = Color.White,
            accentText = Color(0xFF6BA4FF)
        )
        private val KUGOU_LIGHT = KUGOU_DARK.copy(accentText = Color(0xFF1561C2))
        private val QQ_DARK = PlatformAccentColors(
            accent = Color(0xFF31C27C),
            onAccent = Color(0xFF06281A),
            accentText = Color(0xFF31C27C)
        )
        // 品牌绿在白底上过浅，图标和进度条看不清
        private val QQ_LIGHT = PlatformAccentColors(
            accent = Color(0xFF118552),
            onAccent = Color.White,
            accentText = Color(0xFF0F7A4B)
        )

        // 其他平台沿用默认红，返回 null
        fun of(platform: MusicPlatform, isDark: Boolean): PlatformAccentColors? = when (platform) {
            MusicPlatform.KUGOU -> if (isDark) KUGOU_DARK else KUGOU_LIGHT
            MusicPlatform.QQ -> if (isDark) QQ_DARK else QQ_LIGHT
            else -> null
        }
    }
}

// 默认主色跟随的平台，供主题设置里的预览取色
val LocalAccentPlatform = staticCompositionLocalOf { MusicPlatform.NETEASE }
