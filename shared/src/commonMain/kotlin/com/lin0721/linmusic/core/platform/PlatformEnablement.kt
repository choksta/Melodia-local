package com.lin0721.linmusic.core.platform

import com.lin0721.linmusic.core.preferences.SettingsPreferences
import com.lin0721.linmusic.core.source.MusicPlatform
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map

// 统一判断各音乐平台是否启用，新增平台开关时只改此处
class PlatformEnablement(
    private val checker: suspend (MusicPlatform) -> Boolean
) {
    private var observer: (MusicPlatform) -> Flow<Boolean> = { platform ->
        flow { emit(checker(platform)) }
    }

    constructor(
        checker: suspend (MusicPlatform) -> Boolean,
        observer: (MusicPlatform) -> Flow<Boolean>
    ) : this(checker) {
        this.observer = observer
    }

    constructor(settingsPreferences: SettingsPreferences?) : this(
        checker = { platform ->
            when (platform) {
                MusicPlatform.KUGOU -> settingsPreferences?.kugouPlatformEnabled?.first() ?: true
                MusicPlatform.QQ -> settingsPreferences?.qqPlatformEnabled?.first() ?: true
                else -> true
            }
        },
        observer = { platform ->
            when (platform) {
                MusicPlatform.KUGOU -> settingsPreferences?.kugouPlatformEnabled ?: flowOf(true)
                MusicPlatform.QQ -> settingsPreferences?.qqPlatformEnabled ?: flowOf(true)
                else -> flowOf(true)
            }
        }
    )

    suspend fun isEnabled(platform: MusicPlatform): Boolean =
        platform == MusicPlatform.NETEASE || checker(platform)

    // 曲目是否按平台仓库处理：有公开兜底的平台关闭后走外部曲目链路，其余平台关闭时由路由统一报错
    suspend fun routesToRepository(platform: MusicPlatform): Boolean =
        platform.usesPlatformRepository && (!platform.hasPublicFallback || isEnabled(platform))

    fun observe(platform: MusicPlatform): Flow<Boolean> =
        if (platform == MusicPlatform.NETEASE) {
            flowOf(true)
        } else {
            observer(platform).distinctUntilChanged()
        }

    // 监听可浏览平台清单内全部平台的启用状态变化
    fun observeAllBrowsable(): Flow<Map<MusicPlatform, Boolean>> =
        combine(
            BrowsablePlatforms.map { platform ->
                observe(platform).map { platform to it }
            }
        ) { pairs ->
            pairs.toMap()
        }.distinctUntilChanged()

    fun observeEnabledPlatforms(): Flow<Set<MusicPlatform>> =
        observeAllBrowsable()
            .map { map -> map.filterValues { it }.keys }
            .distinctUntilChanged()

    // 解析当前生效平台：LOCAL 原样保留，非网易云平台若未在清单内或已关闭则回退 NETEASE
    suspend fun resolveEffectivePlatform(platform: MusicPlatform): MusicPlatform {
        if (platform == MusicPlatform.LOCAL) return MusicPlatform.LOCAL
        return if (platform in BrowsablePlatforms && isEnabled(platform)) {
            platform
        } else {
            MusicPlatform.NETEASE
        }
    }

    fun observeEffectivePlatform(platformFlow: Flow<MusicPlatform>): Flow<MusicPlatform> =
        combine(platformFlow, observeEnabledPlatforms()) { platform, enabled ->
            if (platform == MusicPlatform.LOCAL) {
                MusicPlatform.LOCAL
            } else if (platform in enabled) {
                platform
            } else {
                MusicPlatform.NETEASE
            }
        }.distinctUntilChanged()

    companion object {
        val AlwaysEnabled = PlatformEnablement(
            checker = { true },
            observer = { flowOf(true) }
        )
    }
}
