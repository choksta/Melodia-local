package com.lin0721.linmusic.core.network

import com.lin0721.linmusic.core.kugou.KugouRiskException

// 将 AppError 类型解析为面向用户的提示文案
fun AppError.toMessage(resourceProvider: ResourceProvider): String = when (this) {
    is AppError.NetworkError -> resourceProvider.getString(AppString.ErrorNetwork)
    AppError.RiskControl -> resourceProvider.getString(AppString.ErrorRiskControl)
    AppError.Unauthorized -> resourceProvider.getString(AppString.ErrorUnauthorized)
    AppError.PlaylistWriteDenied -> resourceProvider.getString(AppString.ErrorPlaylistWriteDenied)
    AppError.ParseError -> resourceProvider.getString(AppString.ErrorParse)
    // 405/406 是网易的「操作频繁」限流码
    // 其余情况有可读原因时优先展示（如「该歌曲需要 VIP 或版权受限」），否则才退回收兜底文案
    is AppError.BizError -> if (code == 405 || code == 406) {
        resourceProvider.getString(AppString.ErrorRiskControl)
    } else {
        // 本地：有可读原因时优先展示；上游：无原因兜底时附带业务码便于排查
        rawMsg?.takeIf { it.isNotBlank() } ?: run {
            val message = resourceProvider.getString(AppString.ErrorBizDefault)
            // -1 与 0 是本地占位码，200 是成功码，展示出来只会误导
            if (code > 0 && code != 200) "$message ($code)" else message
        }
    }
}

// 统一取错误提示：Repository 出口应始终是 AppError，非 AppError 兜底走原始 message
fun Throwable.toUserMessage(resourceProvider: ResourceProvider): String = when (this) {
    is AppError -> toMessage(resourceProvider)
    is KugouRiskException -> resourceProvider.getString(AppString.ErrorKugouVerifyRequired)
    else -> message ?: resourceProvider.getString(AppString.ErrorBizDefault)
}
