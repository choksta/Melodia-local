package com.lin0721.linmusic.core.comment

import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import com.lin0721.linmusic.core.comment.domain.CommentFloorState
import com.lin0721.linmusic.core.comment.ui.CommentsState
import com.lin0721.linmusic.core.log.AppLogger
import com.lin0721.linmusic.core.model.CommentItem
import com.lin0721.linmusic.core.model.CommentUser
import com.lin0721.linmusic.core.source.MusicPlatform
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import java.io.IOException

private const val TAG = "CommentBlockStore"

// userId 为 0 时（QQ 评论不返回）按昵称识别
@Serializable
data class BlockedCommenter(
    val platform: MusicPlatform,
    val userId: Long,
    val nickname: String
) {
    fun matches(user: CommentUser): Boolean = platform == user.platform &&
        if (userId != 0L) userId == user.userId else user.userId == 0L && nickname == user.nickname
}

data class CommentBlockList(val users: List<BlockedCommenter> = emptyList()) {

    private fun isBlocked(user: CommentUser?): Boolean = user != null && users.any { it.matches(user) }

    fun visible(comments: List<CommentItem>): List<CommentItem> {
        if (users.isEmpty()) return comments
        return comments.filterNot { isBlocked(it.user) }.map { comment ->
            val quotes = comment.beReplied
            if (quotes == null || quotes.none { isBlocked(it.user) }) comment
            else comment.copy(beReplied = quotes.filterNot { isBlocked(it.user) })
        }
    }

    // 只改展示结果，分页游标保持原样
    fun visible(state: CommentsState): CommentsState = when (state) {
        is CommentsState.Success -> state.copy(
            hotComments = visible(state.hotComments),
            comments = visible(state.comments)
        )
        else -> state
    }

    // 楼主被屏蔽时整层不可见
    fun visible(state: CommentFloorState): CommentFloorState {
        if (state !is CommentFloorState.Success) return state
        val owner = visible(listOf(state.ownerComment)).firstOrNull() ?: return CommentFloorState.Idle
        return state.copy(ownerComment = owner, replies = visible(state.replies))
    }
}

class CommentBlockStore(private val dataStore: DataStore<Preferences>) {

    companion object {
        private val KEY_BLOCKED = stringPreferencesKey("comment_blocked_users")
        private val json = Json { ignoreUnknownKeys = true }
    }

    val blockList: Flow<CommentBlockList> = dataStore.data
        .map { prefs -> CommentBlockList(decode(prefs[KEY_BLOCKED])) }
        .distinctUntilChanged()

    // 返回是否已保存
    suspend fun block(user: CommentUser): Boolean {
        if (user.userId == 0L && user.nickname.isBlank()) return false
        return update { users ->
            if (users.any { it.matches(user) }) users
            else users + BlockedCommenter(user.platform, user.userId, user.nickname)
        }
    }

    suspend fun unblock(user: BlockedCommenter): Boolean = update { it - user }

    private suspend fun update(transform: (List<BlockedCommenter>) -> List<BlockedCommenter>): Boolean = try {
        dataStore.edit { prefs -> prefs[KEY_BLOCKED] = json.encodeToString(transform(decode(prefs[KEY_BLOCKED]))) }
        true
    } catch (e: IOException) {
        AppLogger.w(TAG, "评论屏蔽名单写入失败", e)
        false
    }

    private fun decode(raw: String?): List<BlockedCommenter> {
        if (raw.isNullOrBlank()) return emptyList()
        return runCatching { json.decodeFromString<List<BlockedCommenter>>(raw) }
            .onFailure { AppLogger.w(TAG, "评论屏蔽名单反序列化失败", it) }
            .getOrDefault(emptyList())
    }
}

@Composable
fun CommentBlockStore.visible(state: CommentsState): CommentsState {
    val current by blockList.collectAsState(CommentBlockList())
    return remember(state, current) { current.visible(state) }
}

@Composable
fun CommentBlockStore.visible(state: CommentFloorState): CommentFloorState {
    val current by blockList.collectAsState(CommentBlockList())
    return remember(state, current) { current.visible(state) }
}
