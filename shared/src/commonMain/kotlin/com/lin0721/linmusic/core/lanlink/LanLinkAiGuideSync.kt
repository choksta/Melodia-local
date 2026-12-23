package com.lin0721.linmusic.core.lanlink

import com.lin0721.linmusic.core.aiguide.AiGuideRepository
import com.lin0721.linmusic.core.aiguide.AiGuideSyncEntry
import com.lin0721.linmusic.core.aiguide.MAX_MANIFEST_ENTRIES
import com.lin0721.linmusic.core.log.AppLogger
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.launch
import kotlinx.serialization.encodeToString

private const val MAX_BATCH_BYTES = 256 * 1024

// 单个会话内的导听同步：交换清单后互补缺漏，此后推送本机新生成的条目
internal class LanLinkAiGuideSync(
    private val repository: AiGuideRepository,
    private val send: suspend (LanLinkMessage) -> Unit
) {
    private sealed interface Task {
        data object Announce : Task
        class Reply(val peerManifest: Map<String, Long>) : Task
        class Push(val key: String) : Task
    }

    // 发送与读循环分离，两端同时大量发送时读循环不被写阻塞
    private val tasks = Channel<Task>(Channel.UNLIMITED)

    @Volatile
    private var peerSupported = false

    fun start(scope: CoroutineScope): List<Job> = listOf(
        // 立即订阅，避免漏掉清单生成期间的新条目
        scope.launch(Dispatchers.IO, start = CoroutineStart.UNDISPATCHED) {
            repository.generatedKeys.collect { key ->
                if (peerSupported) tasks.trySend(Task.Push(key))
            }
        },
        scope.launch(Dispatchers.IO) {
            for (task in tasks) {
                try {
                    handle(task)
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    AppLogger.w(TAG, "导听同步发送失败", e)
                }
            }
        }
    )

    fun onPeerSupported() {
        if (peerSupported) return
        peerSupported = true
        tasks.trySend(Task.Announce)
    }

    fun onPeerManifest(manifest: Map<String, Long>) {
        if (peerSupported) tasks.trySend(Task.Reply(manifest))
    }

    suspend fun onPeerEntries(entries: List<AiGuideSyncEntry>) {
        entries.forEach { repository.applySynced(it) }
    }

    private suspend fun handle(task: Task) {
        when (task) {
            Task.Announce -> send(LanLinkMessage.AiGuideManifest(repository.syncManifest()))
            is Task.Reply -> {
                val peer = task.peerManifest.entries.take(MAX_MANIFEST_ENTRIES).associate { it.key to it.value }
                val outdated = repository.syncManifest().filter { (key, updatedAt) ->
                    val peerUpdatedAt = peer[key]
                    peerUpdatedAt == null || peerUpdatedAt / 1000 < updatedAt / 1000
                }
                sendBatches(outdated.keys)
            }
            is Task.Push -> sendBatches(listOf(task.key))
        }
    }

    // 按编码后字节数分批，批间释放发送锁让心跳与遥控插入
    private suspend fun sendBatches(keys: Collection<String>) {
        val batch = ArrayList<AiGuideSyncEntry>()
        var batchBytes = 0
        for (key in keys) {
            val entry = repository.syncEntry(key) ?: continue
            val bytes = LanLinkJson.encodeToString(entry).encodeToByteArray().size + 1
            if (batch.isNotEmpty() && batchBytes + bytes > MAX_BATCH_BYTES - ENVELOPE_BYTES) {
                send(LanLinkMessage.AiGuideEntries(batch.toList()))
                batch.clear()
                batchBytes = 0
            }
            batch.add(entry)
            batchBytes += bytes
        }
        if (batch.isNotEmpty()) send(LanLinkMessage.AiGuideEntries(batch))
    }

    private companion object {
        const val TAG = "LanLinkAiGuideSync"
        const val ENVELOPE_BYTES = 128
    }
}
