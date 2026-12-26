package com.lin0721.linmusic.core.player

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.getAndUpdate

const val ACTION_OPEN_PLAYER_PAGE = "com.lin0721.linmusic.action.OPEN_PLAYER_PAGE"
const val ACTION_OPEN_DAILY_RECOMMEND = "com.lin0721.linmusic.action.OPEN_DAILY_RECOMMEND"

// 桌面小组件拉起 App 后，由主界面消费一次并展开对应页面
class PlayerPageRequests {

    private val _pendingOpenPlayer = MutableStateFlow(false)
    val pendingOpenPlayer: StateFlow<Boolean> = _pendingOpenPlayer.asStateFlow()

    private val _pendingOpenDailyRecommend = MutableStateFlow(false)
    val pendingOpenDailyRecommend: StateFlow<Boolean> = _pendingOpenDailyRecommend.asStateFlow()

    fun requestOpenPlayer() {
        _pendingOpenPlayer.value = true
    }

    fun consumeOpenPlayer(): Boolean = _pendingOpenPlayer.getAndUpdate { false }

    fun requestOpenDailyRecommend() {
        _pendingOpenDailyRecommend.value = true
    }

    fun consumeOpenDailyRecommend(): Boolean = _pendingOpenDailyRecommend.getAndUpdate { false }
}
