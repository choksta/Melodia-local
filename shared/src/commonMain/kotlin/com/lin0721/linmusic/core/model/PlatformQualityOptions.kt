package com.lin0721.linmusic.core.model

import com.lin0721.linmusic.core.i18n.AppI18n
import com.lin0721.linmusic.core.source.MusicPlatform

// 音质设置按平台分套：可选档位表、归属归一化、降级换算与展示名称
object PlatformQualityOptions {

    const val DEFAULT_WIFI_QUALITY = "lossless"
    const val DEFAULT_MOBILE_QUALITY = "standard"
    const val DEFAULT_DOWNLOAD_QUALITY = "lossless"

    private val NETEASE_LEVELS = DOWNLOAD_QUALITY_LEVELS

    // 酷狗无独立较高档位，杜比与沉浸同属 viper_atmos
    private val KUGOU_LEVELS = listOf(
        "standard", "exhigh", "lossless", "hires", "jyeffect", "sky", "jymaster"
    )

    // QQ 无独立较高与杜比档位
    private val QQ_LEVELS = listOf(
        "standard", "exhigh", "lossless", "hires", "jyeffect", "sky", "jymaster"
    )

    val SUPPORTED_PLATFORMS: List<MusicPlatform> = listOf(
        MusicPlatform.NETEASE,
        MusicPlatform.KUGOU,
        MusicPlatform.QQ
    )

    // 非三大平台（本地、社区插件等）统一沿用网易云音质设置
    fun normalizePlatform(platform: MusicPlatform?): MusicPlatform = when (platform) {
        MusicPlatform.KUGOU -> MusicPlatform.KUGOU
        MusicPlatform.QQ -> MusicPlatform.QQ
        else -> MusicPlatform.NETEASE
    }

    fun optionsFor(platform: MusicPlatform?): List<String> = when (normalizePlatform(platform)) {
        MusicPlatform.KUGOU -> KUGOU_LEVELS
        MusicPlatform.QQ -> QQ_LEVELS
        else -> NETEASE_LEVELS
    }

    // 不在目标平台支持列表内时，向下取最接近的可用档位
    fun normalize(
        platform: MusicPlatform?,
        quality: String?,
        fallback: String = DEFAULT_WIFI_QUALITY
    ): String {
        val options = optionsFor(platform)
        val raw = quality?.trim()?.lowercase()?.takeIf { it.isNotEmpty() }
            ?: return normalizeKnown(options, fallback)
        if (raw in options) return raw
        val rank = qualityRank(raw)
        if (rank < 0) return normalizeKnown(options, fallback)
        return options.lastOrNull { qualityRank(it) <= rank } ?: options.first()
    }

    private fun normalizeKnown(options: List<String>, fallback: String): String {
        if (fallback in options) return fallback
        val rank = qualityRank(fallback)
        if (rank < 0) return options.first()
        return options.lastOrNull { qualityRank(it) <= rank } ?: options.first()
    }

    fun displayName(platform: MusicPlatform?, quality: String): String {
        val qs = AppI18n.current.settingsDetail.qualitySources
        if (normalizePlatform(platform) == MusicPlatform.KUGOU && quality == "sky") {
            return qs.qualityImmersiveDolby
        }
        return qs.qualityDisplayName(quality)
    }

    fun platformDisplayName(platform: MusicPlatform?): String {
        val common = AppI18n.current.common
        return when (normalizePlatform(platform)) {
            MusicPlatform.KUGOU -> common.platformKugouFull
            MusicPlatform.QQ -> common.platformQqFull
            else -> common.platformNeteaseFull
        }
    }
}
