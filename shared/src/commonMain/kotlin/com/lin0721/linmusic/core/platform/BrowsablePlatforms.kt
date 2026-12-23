package com.lin0721.linmusic.core.platform

import com.lin0721.linmusic.core.auth.StoredAccount
import com.lin0721.linmusic.core.auth.UserPreferences
import com.lin0721.linmusic.core.source.MusicPlatform
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.map

// 可浏览平台清单（保持现有界面顺序）
val BrowsablePlatforms: List<MusicPlatform> = listOf(
    MusicPlatform.NETEASE,
    MusicPlatform.KUGOU,
    MusicPlatform.QQ
)

// 走通用平台仓库的非网易云可浏览平台清单
val ExternalBrowsablePlatforms: List<MusicPlatform> =
    BrowsablePlatforms.filter { it != MusicPlatform.NETEASE }

val MusicPlatform.usesPlatformRepository: Boolean
    get() = this in ExternalBrowsablePlatforms

// 开关关闭后仍可搜索、只读评论并由插件播放的平台
val MusicPlatform.hasPublicFallback: Boolean
    get() = this == MusicPlatform.QQ

// 监听指定平台清单的当前活跃账号（直接组合原始偏好流，避免 stateIn 初值导致误清空）
fun UserPreferences.observeActiveAccounts(
    platforms: List<MusicPlatform> = BrowsablePlatforms
): Flow<Map<MusicPlatform, StoredAccount?>> = combine(
    platforms.map { platform ->
        activeAccountOf(platform).map { platform to it }
    }
) { pairs ->
    pairs.toMap()
}

// 特殊歌单实体标识映射（保持历史持久化前缀与导航参数兼容）
object PlatformSpecialIds {
    const val KUGOU_DAILY_RECOMMEND_ID: String = "kugou_daily"
    const val QQ_DAILY_RECOMMEND_ID: String = "qq_daily"
    const val KUGOU_RECENT_PLAYLIST_ID: String = "kugou_recent"
    const val KUGOU_RANK_ENTITY_PREFIX: String = "kugou_rank:"
    const val QQ_RANK_ENTITY_PREFIX: String = "qq_rank:"

    fun dailyRecommendId(platform: MusicPlatform): String? = when (platform) {
        MusicPlatform.KUGOU -> KUGOU_DAILY_RECOMMEND_ID
        MusicPlatform.QQ -> QQ_DAILY_RECOMMEND_ID
        else -> null
    }

    fun dailyRecommendPlatformOf(entityId: String): MusicPlatform? = when (entityId) {
        KUGOU_DAILY_RECOMMEND_ID -> MusicPlatform.KUGOU
        QQ_DAILY_RECOMMEND_ID -> MusicPlatform.QQ
        else -> null
    }

    fun recentPlaylistId(platform: MusicPlatform): String? = when (platform) {
        MusicPlatform.KUGOU -> KUGOU_RECENT_PLAYLIST_ID
        else -> null
    }

    fun recentPlaylistPlatformOf(entityId: String): MusicPlatform? = when (entityId) {
        KUGOU_RECENT_PLAYLIST_ID -> MusicPlatform.KUGOU
        else -> null
    }

    fun rankEntityPrefix(platform: MusicPlatform): String? = when (platform) {
        MusicPlatform.KUGOU -> KUGOU_RANK_ENTITY_PREFIX
        MusicPlatform.QQ -> QQ_RANK_ENTITY_PREFIX
        else -> null
    }

    fun rankEntityId(platform: MusicPlatform, rankId: String): String? =
        rankEntityPrefix(platform)?.let { "$it$rankId" }

    fun parseRankEntityId(entityId: String): Pair<MusicPlatform, String>? = when {
        entityId.startsWith(KUGOU_RANK_ENTITY_PREFIX) -> {
            val rankId = entityId.removePrefix(KUGOU_RANK_ENTITY_PREFIX)
            if (rankId.isBlank()) null else MusicPlatform.KUGOU to rankId
        }
        entityId.startsWith(QQ_RANK_ENTITY_PREFIX) -> {
            val rankId = entityId.removePrefix(QQ_RANK_ENTITY_PREFIX)
            if (rankId.isBlank()) null else MusicPlatform.QQ to rankId
        }
        else -> null
    }
}
