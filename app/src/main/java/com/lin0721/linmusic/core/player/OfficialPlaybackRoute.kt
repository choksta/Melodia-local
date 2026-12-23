package com.lin0721.linmusic.core.player

import com.lin0721.linmusic.core.platform.UnifiedAudioQuality
import com.lin0721.linmusic.core.player.data.SongPlaybackInfo
import com.lin0721.linmusic.core.source.MusicPlatform

internal sealed interface OfficialRouteDecision {
    data class PlayOfficial(
        val info: SongPlaybackInfo,
        val resolvedQuality: UnifiedAudioQuality?,
        val isTrialFallback: Boolean
    ) : OfficialRouteDecision

    data class PlayCommunity(val url: String) : OfficialRouteDecision
    data class Failed(val throwable: Throwable?) : OfficialRouteDecision
}

// 决定官方路由分支的最终播放目标：完整官方结果 > 换源插件 > 官方试听 > 失败
internal suspend fun decideOfficialRouteOutcome(
    platform: MusicPlatform,
    preferredQuality: UnifiedAudioQuality,
    officialResult: Result<SongPlaybackInfo>,
    resolveCommunityFallback: suspend () -> String?
): OfficialRouteDecision {
    val officialInfo = officialResult.getOrNull()
    if (officialInfo != null && officialInfo.url.isNotBlank() && !officialInfo.isFreeTrial) {
        return OfficialRouteDecision.PlayOfficial(
            info = officialInfo,
            resolvedQuality = UnifiedAudioQuality.fromCode(officialInfo.level, platform) ?: preferredQuality,
            isTrialFallback = false
        )
    }
    val fallbackUrl = resolveCommunityFallback()
    if (fallbackUrl != null) {
        return OfficialRouteDecision.PlayCommunity(fallbackUrl)
    }
    if (officialInfo != null && officialInfo.url.isNotBlank()) {
        return OfficialRouteDecision.PlayOfficial(
            info = officialInfo,
            resolvedQuality = UnifiedAudioQuality.fromCode(officialInfo.level, platform) ?: preferredQuality,
            isTrialFallback = true
        )
    }
    return OfficialRouteDecision.Failed(officialResult.exceptionOrNull())
}
