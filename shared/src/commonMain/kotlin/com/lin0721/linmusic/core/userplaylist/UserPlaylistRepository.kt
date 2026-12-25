package com.lin0721.linmusic.core.userplaylist

import com.lin0721.linmusic.core.network.AppError
import kotlinx.coroutines.flow.Flow

// 服务端对置顶超额只给通用的 400，靠文案区分
private const val TOP_LIMIT_MESSAGE = "最多置顶"

fun Throwable.isPlaylistTopLimitReached(): Boolean =
    this is AppError.BizError && rawMsg?.contains(TOP_LIMIT_MESSAGE) == true

// 当前用户歌单列表仓储（core 共享能力，被 library/artist/playlist 的"收藏到歌单"等入口复用）
interface UserPlaylistRepository {

    fun getUserPlaylists(uid: Long, limit: Int = Int.MAX_VALUE): Flow<Result<List<UserPlaylist>>>

    // 更新用户歌单顺序并同步至云端
    fun updatePlaylistOrder(playlistIds: List<Long>): Flow<Result<Unit>>

    // 置顶或取消置顶自建歌单并同步至云端
    fun setPlaylistTop(playlistId: Long, top: Boolean): Flow<Result<Unit>>
}
