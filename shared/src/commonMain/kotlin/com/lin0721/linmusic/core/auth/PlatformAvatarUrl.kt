package com.lin0721.linmusic.core.auth

import com.lin0721.linmusic.core.source.MusicPlatform

// 当前平台无头像时返回 null，不回退到另一平台
fun resolveCurrentPlatformAvatarUrl(
    currentPlatform: MusicPlatform,
    neteaseAvatarUrl: String?,
    kugouAvatarUrl: String?,
    isKugouEnabled: Boolean = true,
    neteaseSizeParam: String? = null,
    qqAvatarUrl: String? = null,
    isQqEnabled: Boolean = false
): String? = when (currentPlatform) {
    MusicPlatform.NETEASE -> neteaseAvatarUrl
        ?.trim()
        ?.takeIf { it.isNotEmpty() }
        ?.let { url ->
            val param = neteaseSizeParam?.trim()?.takeIf { it.isNotEmpty() }
            if (param != null && '?' !in url) "$url?param=$param" else url
        }
    MusicPlatform.KUGOU -> if (isKugouEnabled) {
        kugouAvatarUrl?.trim()?.takeIf { it.isNotEmpty() }
    } else {
        null
    }
    MusicPlatform.QQ -> if (isQqEnabled) {
        qqAvatarUrl?.trim()?.takeIf { it.isNotEmpty() }
    } else {
        null
    }
    else -> null
}
