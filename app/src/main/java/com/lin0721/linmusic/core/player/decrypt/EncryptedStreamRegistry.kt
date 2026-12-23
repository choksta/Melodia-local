package com.lin0721.linmusic.core.player.decrypt

import android.net.Uri
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap

const val ENCRYPTED_STREAM_SCHEME = "melodia-enc"

// 内存态加密流信息，ekey 不写日志也不持久化
data class EncryptedStreamEntry(
    val realUrl: String,
    val ekey: String,
    val audioLength: Long,
    val songId: Long,
    val level: String?
) {
    override fun toString(): String =
        "EncryptedStreamEntry(songId=$songId, level=$level, audioLength=$audioLength, ekey=***)"
}

fun encryptedStreamCacheKey(songId: Long, level: String?): String =
    "enc/$songId/${level?.takeIf { it.isNotBlank() } ?: "unknown"}"

class EncryptedStreamRegistry {
    private val entries = ConcurrentHashMap<String, EncryptedStreamEntry>()

    fun register(
        realUrl: String,
        ekey: String,
        audioLength: Long,
        songId: Long,
        level: String?
    ): String {
        val token = UUID.randomUUID().toString()
        entries[token] = EncryptedStreamEntry(
            realUrl = realUrl,
            ekey = ekey,
            audioLength = audioLength,
            songId = songId,
            level = level
        )
        return "$ENCRYPTED_STREAM_SCHEME://$token"
    }

    fun get(uri: Uri): EncryptedStreamEntry? {
        if (!uri.scheme.equals(ENCRYPTED_STREAM_SCHEME, ignoreCase = true)) return null
        val token = uri.host?.takeIf { it.isNotBlank() } ?: return null
        return entries[token]
    }

    fun getByToken(token: String): EncryptedStreamEntry? = entries[token]

    fun releaseByToken(token: String) {
        entries.remove(token)
    }

    fun releaseBySongId(songId: Long) {
        entries.entries.removeIf { it.value.songId == songId }
    }

    fun releaseAllExcept(activeSongIds: Set<Long>) {
        entries.entries.removeIf { it.value.songId !in activeSongIds }
    }
}
