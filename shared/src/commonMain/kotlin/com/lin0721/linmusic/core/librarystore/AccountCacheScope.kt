package com.lin0721.linmusic.core.librarystore

import com.lin0721.linmusic.core.platform.AccountId
import com.lin0721.linmusic.core.source.MusicPlatform

// 网易沿用旧版的纯数字目录，已有离线缓存升级后仍可用；其他平台用平台标识开头的目录
internal fun accountCacheScope(platform: MusicPlatform, accountId: AccountId?): String = when {
    platform == MusicPlatform.NETEASE -> accountId?.rawId ?: "0"
    else -> accountId?.canonical ?: platform.key
}
