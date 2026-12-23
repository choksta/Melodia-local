package com.lin0721.linmusic.core.platform

import com.lin0721.linmusic.core.auth.StoredAccount
import com.lin0721.linmusic.core.source.MusicPlatform

fun StoredAccount.ownsPlaylistOf(creatorEntityId: String?, legacyCreatorId: Long?): Boolean {
    if (creatorEntityId != null) {
        if (creatorEntityId == accountId.canonical) return true
        // QQ 歌单创建者是加密 uin，与账号 ID 不同
        val encryptUin = credentials["encryptUin"].orEmpty()
        if (platform == MusicPlatform.QQ && encryptUin.isNotBlank() &&
            creatorEntityId == AccountId.qq(encryptUin).canonical
        ) return true
    }
    // 微信登录等非数字账号 uid 为 0，不能与缺省创建者 0 视为同一人
    return uid > 0L && legacyCreatorId == uid
}
