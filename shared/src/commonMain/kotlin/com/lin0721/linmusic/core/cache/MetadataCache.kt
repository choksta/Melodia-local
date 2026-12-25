package com.lin0721.linmusic.core.cache

import com.lin0721.linmusic.core.log.AppLogger
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.KSerializer
import kotlinx.serialization.json.Json
import java.io.File
import java.nio.file.AtomicMoveNotSupportedException
import java.nio.file.Files
import java.nio.file.StandardCopyOption

private const val TAG = "MetadataCache"
private const val FILE_SUFFIX = ".json"
private val UNSAFE_NAME_CHARS = Regex("[^A-Za-z0-9_.-]")

data class CacheFileInfo(val key: String, val modifiedAtMs: Long)

// 歌单、专辑等元数据的离线缓存，按账号（或平台+账号命名空间）分目录，一个 key 对应一个 JSON 文件
class MetadataCache private constructor(
    private val rootDir: File,
    private val currentUid: (suspend () -> Long)?,
    private val accountScopeKey: (suspend () -> String)?
) {
    // 保留原 2 参构造签名，确保所有 MetadataCache(dir) { uid } 尾随 Lambda 调用完全向后兼容
    constructor(
        rootDir: File,
        currentUid: suspend () -> Long
    ) : this(rootDir = rootDir, currentUid = currentUid, accountScopeKey = null)

    private val json = Json { ignoreUnknownKeys = true }
    private val writeLock = Mutex()

    // scope 指定所属账号的目录，为空时用当前账号
    suspend fun <T> read(key: String, serializer: KSerializer<T>, scope: String? = null): T? =
        withContext(Dispatchers.IO) {
            try {
                val file = fileFor(key, scope)
                if (!file.isFile) return@withContext null
                json.decodeFromString(serializer, file.readText())
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                AppLogger.w(TAG, "读取缓存失败 key=$key", e)
                null
            }
        }

    suspend fun <T> write(
        key: String,
        serializer: KSerializer<T>,
        value: T,
        modifiedAtMs: Long? = null,
        scope: String? = null
    ) {
        withContext(Dispatchers.IO) {
            writeLock.withLock { writeLocked(key, serializer, value, modifiedAtMs, scope) }
        }
    }

    // 仅当本地没有或早于给定时间时写入；按秒比较，兼容低精度文件系统
    suspend fun <T> writeIfNewer(key: String, serializer: KSerializer<T>, value: T, modifiedAtMs: Long): Boolean =
        withContext(Dispatchers.IO) {
            writeLock.withLock {
                val file = fileFor(key)
                if (file.isFile && file.lastModified() / 1000 >= modifiedAtMs / 1000) return@withLock false
                writeLocked(key, serializer, value, modifiedAtMs, scope = null)
            }
        }

    suspend fun modifiedAt(key: String): Long? = withContext(Dispatchers.IO) {
        fileFor(key).takeIf { it.isFile }?.lastModified()
    }

    // 当前作用域内的条目；key 中被替换过的字符无法还原
    suspend fun list(): List<CacheFileInfo> = withContext(Dispatchers.IO) {
        scopeDir().listFiles()
            ?.filter { it.isFile && it.name.endsWith(FILE_SUFFIX) }
            ?.map { CacheFileInfo(it.name.removeSuffix(FILE_SUFFIX), it.lastModified()) }
            .orEmpty()
    }

    private suspend fun <T> writeLocked(
        key: String,
        serializer: KSerializer<T>,
        value: T,
        modifiedAtMs: Long?,
        scope: String?
    ): Boolean {
        var temp: File? = null
        return try {
            val target = fileFor(key, scope)
            target.parentFile?.mkdirs()
            val pending = File(target.parentFile, "${target.name}.tmp").also { temp = it }
            pending.writeText(json.encodeToString(serializer, value))
            if (modifiedAtMs != null && !pending.setLastModified(modifiedAtMs)) {
                AppLogger.w(TAG, "设置缓存修改时间失败 key=$key")
            }
            replace(pending, target)
            true
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            AppLogger.w(TAG, "写入缓存失败 key=$key", e)
            temp?.delete()
            false
        }
    }

    suspend fun sizeBytes(): Long = withContext(Dispatchers.IO) {
        rootDir.walkTopDown().filter { it.isFile }.sumOf { it.length() }
    }

    // 清空指定命名空间的缓存（如单独退出某一平台账号时调用）
    suspend fun clearScope(scopeKey: String) {
        withContext(Dispatchers.IO) {
            writeLock.withLock {
                try {
                    val safeScope = UNSAFE_NAME_CHARS.replace(scopeKey.trim().ifEmpty { "0" }, "_")
                    File(rootDir, safeScope).deleteRecursively()
                } catch (e: Exception) {
                    AppLogger.w(TAG, "清空指定作用域缓存失败 scopeKey=$scopeKey", e)
                }
            }
        }
    }

    // 清空所有账号的缓存
    suspend fun clearAll() {
        withContext(Dispatchers.IO) {
            writeLock.withLock {
                try {
                    rootDir.deleteRecursively()
                } catch (e: Exception) {
                    AppLogger.w(TAG, "清空缓存失败", e)
                }
            }
        }
    }

    private suspend fun fileFor(key: String, scope: String? = null): File =
        File(scopeDir(scope), UNSAFE_NAME_CHARS.replace(key, "_") + FILE_SUFFIX)

    private suspend fun scopeDir(scope: String? = null): File {
        val rawScope = scope
            ?: accountScopeKey?.invoke()?.trim()?.takeIf { it.isNotEmpty() }
            ?: (currentUid?.invoke() ?: 0L).toString()
        return File(rootDir, UNSAFE_NAME_CHARS.replace(rawScope, "_"))
    }

    // 优先原子替换，文件系统不支持时退化为覆盖式移动
    private fun replace(temp: File, target: File) {
        try {
            Files.move(temp.toPath(), target.toPath(), StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING)
        } catch (e: AtomicMoveNotSupportedException) {
            Files.move(temp.toPath(), target.toPath(), StandardCopyOption.REPLACE_EXISTING)
        }
    }

    companion object {
        fun scoped(rootDir: File, accountScopeKey: suspend () -> String): MetadataCache =
            MetadataCache(rootDir = rootDir, currentUid = null, accountScopeKey = accountScopeKey)
    }
}
