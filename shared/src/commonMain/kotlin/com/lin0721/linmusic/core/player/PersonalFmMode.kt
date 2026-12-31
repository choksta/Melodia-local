package com.lin0721.linmusic.core.player

import com.lin0721.linmusic.core.source.MusicPlatform
import kotlinx.serialization.Serializable

// 私人FM模式枚举；场景推荐共用 mode="SCENE_RCMD"，以 subMode 区分
// 三个配色为 ARGB：base 为卡片底色，light / dark 为极光光团的同色系深浅
@Serializable
enum class PersonalFmMode(
    val mode: String,
    val subMode: String?,
    val displayName: String,
    val description: String,
    val baseColor: Long,
    val lightColor: Long,
    val darkColor: Long,
    val platform: MusicPlatform = MusicPlatform.NETEASE
) {
    DEFAULT("DEFAULT", null, "默认", "按你的口味", 0xFFA54660, 0xFFD9768F, 0xFF7D3049),
    FAMILIAR("FAMILIAR", null, "熟悉", "多放喜欢过的", 0xFFA8523F, 0xFFE08B70, 0xFF6D2C1F),
    EXPLORE("EXPLORE", null, "探索", "发现新歌", 0xFF2F7D73, 0xFF5FB3A6, 0xFF1D5750),
    EXERCISE("SCENE_RCMD", "EXERCISE", "运动", "高能节奏", 0xFFB0632A, 0xFFE6A15C, 0xFF6E3510),
    FOCUS("SCENE_RCMD", "FOCUS", "专注", "安静不打扰", 0xFF3D6C96, 0xFF79A7CF, 0xFF1F4366),
    NIGHT_EMO("SCENE_RCMD", "NIGHT_EMO", "夜晚emo", "深夜情绪", 0xFF4E3F86, 0xFF8A72C9, 0xFF2A1F55),
    KUGOU_NORMAL("normal", null, "猜你喜欢", "按你的口味", 0xFF1F6FEB, 0xFF58A6FF, 0xFF0D419D, MusicPlatform.KUGOU),
    KUGOU_SMALL("small", null, "小众", "少有人听的歌", 0xFF1B4B72, 0xFF4A90C2, 0xFF0F2D4A, MusicPlatform.KUGOU),
    KUGOU_CLIMAX("peak", null, "只听高潮", "每首只放高潮部分", 0xFF155E75, 0xFF38BDF8, 0xFF0E3A4A, MusicPlatform.KUGOU);

    val key: String get() = subMode ?: mode

    val isScene: Boolean get() = subMode != null

    companion object {
        fun modesOf(platform: MusicPlatform): List<PersonalFmMode> = when (platform) {
            MusicPlatform.NETEASE -> entries.filter { it.platform == MusicPlatform.NETEASE }
            MusicPlatform.KUGOU -> entries.filter { it.platform == MusicPlatform.KUGOU }
            else -> emptyList()
        }

        fun defaultOf(platform: MusicPlatform): PersonalFmMode = when (platform) {
            MusicPlatform.KUGOU -> KUGOU_NORMAL
            else -> DEFAULT
        }

        fun fromKey(key: String?): PersonalFmMode =
            entries.firstOrNull { it.key == key } ?: DEFAULT

        fun fromKeyForPlatform(platform: MusicPlatform, key: String?): PersonalFmMode =
            modesOf(platform).firstOrNull { it.key == key } ?: defaultOf(platform)

        fun findByKey(key: String?): PersonalFmMode? =
            if (key.isNullOrBlank()) null else entries.firstOrNull { it.key == key }
    }
}
