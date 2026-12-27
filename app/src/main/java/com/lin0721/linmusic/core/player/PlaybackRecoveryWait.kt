package com.lin0721.linmusic.core.player

import java.util.concurrent.atomic.AtomicReference

// 网络回调和主线程之间只传递本次等待的凭证，真正续播前再确认它没有被切歌或取消替换。
internal class PlaybackRecoveryWait {
    private class Request(val resume: () -> Unit)

    private val pending = AtomicReference<Request?>()

    fun await(onRecovered: () -> Unit) {
        pending.set(Request(onRecovered))
    }

    fun cancel() {
        pending.set(null)
    }

    fun onValidated(postToMain: (() -> Unit) -> Unit) {
        val request = pending.get() ?: return
        postToMain {
            if (pending.compareAndSet(request, null)) request.resume()
        }
    }
}
