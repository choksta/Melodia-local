package com.lin0721.linmusic.desktop.player.mpv

import com.lin0721.linmusic.core.log.AppLogger
import com.lin0721.linmusic.core.player.equalizer.EqualizerProfile
import com.lin0721.linmusic.desktop.player.AUTO_AUDIO_DEVICE
import com.lin0721.linmusic.desktop.player.AudioDevice
import com.lin0721.linmusic.desktop.player.parseAudioDevices
import com.sun.jna.Pointer
import java.io.File
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.math.roundToLong

private const val TAG = "MpvEngine"

private const val OBSERVE_TIME_POS = 1L
private const val OBSERVE_DURATION = 2L
private const val OBSERVE_PAUSE = 3L
private const val OBSERVE_AUDIO_CODEC = 4L
private const val OBSERVE_AUDIO_PARAMS = 5L
private const val OBSERVE_AUDIO_OUT_PARAMS = 6L
private const val OBSERVE_AUDIO_BITRATE = 7L
private const val OBSERVE_CURRENT_AO = 8L
private const val OBSERVE_AUDIO_DEVICE = 9L
private const val OBSERVE_TRACK_LIST = 10L
private const val OBSERVE_PAUSED_FOR_CACHE = 11L

private const val CACHE_STALL_WARN_MS = 10_000L

// 0.37 起改名，AppImage 内置的 0.36 与部分发行版仍用旧名
private val DISK_CACHE_DIR_OPTIONS = listOf("demuxer-cache-dir", "cache-dir")
private const val DISK_CACHE_READAHEAD_SECS = "900"

// 纯音频播放内核：只负责“播这个地址/暂停/跳转/音量”，队列与取地址由上层决定
// 仅测试用：初始化前写入的额外选项
class MpvEngine private constructor(
    private val listener: Listener,
    extraOptions: Map<String, String>,
    private val mpv: LibMpv,
    diskCacheDir: File? = null
) {

    constructor(listener: Listener, extraOptions: Map<String, String> = emptyMap()) : this(
        listener,
        extraOptions,
        LibMpv.load()
    )

    internal companion object {
        internal fun createWith(
            listener: Listener,
            extraOptions: Map<String, String>,
            mpv: LibMpv,
            diskCacheDir: File? = null
        ): MpvEngine = MpvEngine(listener, extraOptions, mpv, diskCacheDir)
    }

    interface Listener {
        fun onPositionChanged(positionMs: Long)
        fun onDurationChanged(durationMs: Long)
        fun onPauseChanged(paused: Boolean)
        fun onFileLoaded()
        fun onAudioInfoChanged(info: MpvAudioInfo) = Unit

        // 自然播完或解码失败；主动 stop/替换文件不回调
        fun onEnded(isError: Boolean)

        // 打不开输出设备（独占被占用、设备不支持等），文件随之结束
        fun onAudioOutputFailed() = onEnded(isError = true)
    }

    private val ctx: Pointer = mpv.mpv_create() ?: throw IllegalStateException("mpv_create 返回空句柄")
    private val running = AtomicBoolean(true)
    // 收到 SHUTDOWN 只表示事件循环结束，句柄仍需由 release 回收一次。
    private val released = AtomicBoolean(false)
    private val eventThread: Thread
    @Volatile private var lastAudioInfo: MpvAudioInfo? = null
    @Volatile private var cachedDeviceListJson: String? = null
    @Volatile private var afCommandUsable = true
    @Volatile private var currentHost: String = ""
    @Volatile private var fileLoaded: Boolean = false
    private val filterLock = Any()
    private var trackGainDb: Double? = null
    private var eqEnabled: Boolean = false
    private var eqProfile: EqualizerProfile? = null
    private var cacheStallStartMs = 0L
    private var cacheStallWarned = false

    init {
        setOption("vid", "no")
        setOption("video", "no")
        setOption("terminal", "no")
        setOption("idle", "yes")
        setOption("audio-display", "no")
        setOption("keep-open", "no")
        // 在线播放的读取缓存默认前向 150MiB、后向 50MiB，两个实例并存时占用可观；单曲文件通常远小于此
        setOption("demuxer-max-bytes", "32MiB")
        setOption("demuxer-max-back-bytes", "16MiB")
        diskCacheDir?.let(::enableDiskCache)
        extraOptions.forEach { (name, value) -> setOption(name, value) }
        if (mpv.mpv_initialize(ctx) < 0) {
            // 构造失败时调用方拿不到引擎，无法再通过 release 回收句柄。
            mpv.mpv_destroy(ctx)
            error("mpv_initialize 失败")
        }
        mpv.mpv_observe_property(ctx, OBSERVE_TIME_POS, "time-pos", MpvConst.FORMAT_DOUBLE)
        mpv.mpv_observe_property(ctx, OBSERVE_DURATION, "duration", MpvConst.FORMAT_DOUBLE)
        mpv.mpv_observe_property(ctx, OBSERVE_PAUSE, "pause", MpvConst.FORMAT_FLAG)
        mpv.mpv_observe_property(ctx, OBSERVE_AUDIO_CODEC, "audio-codec-name", MpvConst.FORMAT_NONE)
        mpv.mpv_observe_property(ctx, OBSERVE_AUDIO_PARAMS, "audio-params", MpvConst.FORMAT_NONE)
        mpv.mpv_observe_property(ctx, OBSERVE_AUDIO_OUT_PARAMS, "audio-out-params", MpvConst.FORMAT_NONE)
        mpv.mpv_observe_property(ctx, OBSERVE_AUDIO_BITRATE, "audio-bitrate", MpvConst.FORMAT_NONE)
        mpv.mpv_observe_property(ctx, OBSERVE_CURRENT_AO, "current-ao", MpvConst.FORMAT_NONE)
        mpv.mpv_observe_property(ctx, OBSERVE_AUDIO_DEVICE, "audio-device", MpvConst.FORMAT_NONE)
        mpv.mpv_observe_property(ctx, OBSERVE_TRACK_LIST, "track-list", MpvConst.FORMAT_NONE)
        mpv.mpv_observe_property(ctx, OBSERVE_PAUSED_FOR_CACHE, "paused-for-cache", MpvConst.FORMAT_FLAG)
        eventThread = Thread(::eventLoop, "mpv-events").apply {
            isDaemon = true
            start()
        }
    }

    // 在线播放的读取缓存写入磁盘，内存里只留索引；建文件或写入失败时 mpv 自动退回内存
    private fun enableDiskCache(dir: File) {
        if (DISK_CACHE_DIR_OPTIONS.none { mpv.mpv_set_option_string(ctx, it, dir.absolutePath) >= 0 }) {
            AppLogger.w(TAG, "当前 mpv 不支持磁盘缓存，读取缓存留在内存")
            return
        }
        setOption("cache-on-disk", "yes")
        // 此时 demuxer-max-bytes 只统计索引，需另按时长限制，避免长播客一开播就整段下载
        setOption("cache-secs", DISK_CACHE_READAHEAD_SECS)
    }

    // paused 为真时载入后停在开头，用于预载
    // recordPath 非空时把读到的流录成该文件（容器由扩展名决定），空串关闭录制
    fun load(url: String, startMs: Long, paused: Boolean = false, recordPath: String? = null) {
        lastAudioInfo = null
        fileLoaded = false
        currentHost = hostOf(url)
        setProperty("stream-record", recordPath.orEmpty())
        // start 为全局选项，对下一个载入的文件生效
        setProperty("start", if (startMs > 0) "+${startMs / 1000.0}" else "none")
        setProperty("pause", if (paused) "yes" else "no")
        command("loadfile", url, "replace")
    }

    // 分析用：start 按 mpv 语法给出，如 "+12.5" 或 "25%"
    fun loadSegment(url: String, start: String) {
        lastAudioInfo = null
        fileLoaded = false
        currentHost = hostOf(url)
        setProperty("stream-record", "")
        setProperty("start", start)
        setProperty("pause", "no")
        command("loadfile", url, "replace")
    }

    // 已载入文件的标签值，mpv 按键名不区分大小写匹配
    fun metadataValue(key: String): String? = getProperty("metadata/by-key/$key")

    fun currentAudioInfo(): MpvAudioInfo? = lastAudioInfo

    fun setPaused(paused: Boolean) = setProperty("pause", if (paused) "yes" else "no")

    fun seekTo(positionMs: Long) = command("seek", (positionMs.coerceAtLeast(0) / 1000.0).toString(), "absolute")

    fun setVolume(percent: Int) = setVolume(percent.toDouble())

    // 淡入淡出需要小数步进，整数档位在低音量下有台阶感
    fun setVolume(percent: Double) = setProperty("volume", "%.3f".format(java.util.Locale.ROOT, percent.coerceIn(0.0, 100.0)))

    // 仅测试用
    internal fun volume(): Double? = getProperty("volume")?.toDoubleOrNull()

    // 仅测试用
    internal fun audioFilter(): String? = getProperty("af")

    // gainDb 为空且 EQ 未生效时移除滤镜
    fun setTrackGainFilter(gainDb: Double?) {
        synchronized(filterLock) {
            trackGainDb = gainDb
            afCommandUsable = true
            applyAudioFilterLocked()
        }
    }

    fun setEqualizer(enabled: Boolean, profile: EqualizerProfile?) {
        synchronized(filterLock) {
            val normalized = profile?.normalized()
            if (eqEnabled == enabled && eqProfile == normalized) return
            eqEnabled = enabled
            eqProfile = normalized
            applyAudioFilterLocked()
        }
    }

    // 实测 lavfi 滤镜不接受 af-command，失败后不再重试；启用 EQ 时存在前置滤镜，无法用 af-command 精确定位曲目增益，直接回退整体替换
    fun tryLiveTrackGain(gainDb: Double): Boolean {
        if (!running.get() || !afCommandUsable) return false
        synchronized(filterLock) {
            if (MpvGainFilter.isEqActive(eqProfile, eqEnabled)) return false
            val arg = MpvGainFilter.formatVolumeArg(gainDb)
            val code = mpv.mpv_command(ctx, arrayOf("af-command", MpvGainFilter.LABEL, MpvGainFilter.COMMAND_VOLUME, arg, null))
            if (code >= 0) {
                trackGainDb = gainDb
                return true
            }
            afCommandUsable = false
            AppLogger.d(TAG, "af-command 不可用，改为整体替换 af：${mpv.mpv_error_string(code)}")
            return false
        }
    }

    // 会重建滤镜链，同时保留当前均衡器配置
    fun replaceTrackGain(gainDb: Double) {
        if (!running.get()) return
        synchronized(filterLock) {
            trackGainDb = gainDb
            applyAudioFilterLocked()
        }
    }

    private fun applyAudioFilterLocked() {
        setProperty("af", MpvGainFilter.buildAfSpec(trackGainDb, eqProfile, eqEnabled))
    }

    // 播放中切换会由 mpv 自动重开输出，进度不中断
    fun setExclusive(enabled: Boolean) = setProperty("audio-exclusive", if (enabled) "yes" else "no")

    // node 类型属性按字符串读取得到 JSON；读不到返回 null
    fun audioDevices(): List<AudioDevice> = getProperty("audio-device-list")?.also { cachedDeviceListJson = it }
        ?.let(::parseAudioDevices).orEmpty()

    // 切换失败（设备不存在等）返回 false，原设备保持不变
    fun setAudioDevice(name: String): Boolean {
        if (!running.get()) return false
        val code = mpv.mpv_set_property_string(ctx, "audio-device", name)
        if (code < 0) AppLogger.w(TAG, "切换输出设备失败 $name：${mpv.mpv_error_string(code)}")
        return code >= 0
    }

    fun stop() {
        lastAudioInfo = null
        fileLoaded = false
        command("stop")
    }

    fun release() {
        if (!released.compareAndSet(false, true)) return
        val wasRunning = running.getAndSet(false)
        if (wasRunning) mpv.mpv_wakeup(ctx)
        eventThread.join(1000)
        if (wasRunning) mpv.mpv_terminate_destroy(ctx) else mpv.mpv_destroy(ctx)
    }

    private fun eventLoop() {
        while (running.get()) {
            // 平时阻塞等原生事件，release() 通过 mpv_wakeup 唤醒。缓冲期间保留超时告警。
            val timeout = if (cacheStallStartMs != 0L && !cacheStallWarned) 0.5 else -1.0
            val event = mpv.mpv_wait_event(ctx, timeout) ?: continue
            try {
                when (event.getInt(MpvConst.EVENT_OFFSET_ID)) {
                    MpvConst.EVENT_NONE -> Unit
                    MpvConst.EVENT_SHUTDOWN -> running.set(false)
                    MpvConst.EVENT_FILE_LOADED -> {
                        fileLoaded = true
                        publishAudioInfo(refreshDevices = true)
                        listener.onFileLoaded()
                    }
                    MpvConst.EVENT_END_FILE -> handleEndFile(event)
                    MpvConst.EVENT_PROPERTY_CHANGE -> handlePropertyChange(event)
                }
            } catch (e: Exception) {
                AppLogger.w(TAG, "处理 mpv 事件异常", e)
            }
            checkCacheStall()
        }
    }

    private fun onPausedForCacheChanged(stalled: Boolean) {
        if (stalled) {
            if (cacheStallStartMs == 0L) {
                cacheStallStartMs = System.currentTimeMillis()
                cacheStallWarned = false
            }
            return
        }
        if (cacheStallStartMs == 0L) return
        if (cacheStallWarned) {
            AppLogger.w(
                TAG,
                "缓冲结束 耗时=${System.currentTimeMillis() - cacheStallStartMs}ms host=$currentHost timePos=${getProperty("time-pos")}"
            )
        }
        cacheStallStartMs = 0L
        cacheStallWarned = false
    }

    // 正式版只落 W 级日志，网络卡住不报错时靠这里留痕
    private fun checkCacheStall() {
        if (cacheStallStartMs == 0L || cacheStallWarned) return
        if (System.currentTimeMillis() - cacheStallStartMs < CACHE_STALL_WARN_MS) return
        cacheStallWarned = true
        AppLogger.w(
            TAG,
            "缓冲超过 ${CACHE_STALL_WARN_MS}ms 仍未恢复 host=$currentHost timePos=${getProperty("time-pos")} " +
                "cacheDuration=${getProperty("demuxer-cache-duration")} cacheSpeed=${getProperty("cache-speed")}"
        )
    }

    // 地址带鉴权参数，日志只留主机名
    private fun hostOf(url: String): String =
        runCatching { java.net.URI(url).host }.getOrNull() ?: if (url.contains("://")) "unknown" else "local"

    private fun handleEndFile(event: Pointer) {
        val wasLoaded = fileLoaded
        lastAudioInfo = null
        fileLoaded = false
        val data = event.getPointer(MpvConst.EVENT_OFFSET_DATA) ?: return
        when (data.getInt(0)) {
            MpvConst.END_FILE_REASON_EOF -> listener.onEnded(isError = false)
            MpvConst.END_FILE_REASON_ERROR -> {
                val error = data.getInt(MpvConst.END_FILE_OFFSET_ERROR)
                if (error == MpvConst.ERROR_AO_INIT_FAILED) {
                    AppLogger.w(TAG, "音频输出初始化失败 exclusive=${getProperty("audio-exclusive")}")
                    listener.onAudioOutputFailed()
                } else {
                    val reason = mpv.mpv_error_string(error)
                    AppLogger.w(TAG, "播放出错 error=$error($reason) host=$currentHost fileLoaded=$wasLoaded")
                    listener.onEnded(isError = true)
                }
            }
        }
    }

    private fun handlePropertyChange(event: Pointer) {
        val property = event.getPointer(MpvConst.EVENT_OFFSET_DATA) ?: return
        val value = property.getPointer(MpvConst.PROPERTY_OFFSET_DATA)
        val format = property.getInt(MpvConst.PROPERTY_OFFSET_FORMAT)
        when (event.getLong(MpvConst.EVENT_OFFSET_USERDATA)) {
            OBSERVE_TIME_POS -> if (format == MpvConst.FORMAT_DOUBLE && value != null) {
                listener.onPositionChanged((value.getDouble(0) * 1000).roundToLong())
            }
            OBSERVE_DURATION -> if (format == MpvConst.FORMAT_DOUBLE && value != null) {
                listener.onDurationChanged((value.getDouble(0) * 1000).roundToLong())
            }
            OBSERVE_PAUSE -> if (format == MpvConst.FORMAT_FLAG && value != null) {
                listener.onPauseChanged(value.getInt(0) != 0)
            }
            // 文件结束后属性变为不可用（FORMAT_NONE），按未卡住处理以复位计时
            OBSERVE_PAUSED_FOR_CACHE -> onPausedForCacheChanged(
                format == MpvConst.FORMAT_FLAG && value != null && value.getInt(0) != 0
            )
            OBSERVE_AUDIO_BITRATE -> publishBitrate()
            OBSERVE_AUDIO_CODEC,
            OBSERVE_AUDIO_PARAMS,
            OBSERVE_AUDIO_OUT_PARAMS,
            OBSERVE_TRACK_LIST -> publishAudioInfo(refreshDevices = false)
            OBSERVE_CURRENT_AO,
            OBSERVE_AUDIO_DEVICE -> publishAudioInfo(refreshDevices = true)
        }
    }

    // VBR 码率几乎持续变化，只替换码率字段，免得每次重读属性并重新解析 track-list 等 JSON
    private fun publishBitrate() {
        val last = lastAudioInfo
        val stream = last?.stream ?: return publishAudioInfo(refreshDevices = false)
        val bitrate = parseAudioBitrate(getProperty("audio-bitrate")) ?: return
        if (bitrate == stream.bitrateBps) return
        val info = last.copy(stream = stream.copy(bitrateBps = bitrate))
        lastAudioInfo = info
        listener.onAudioInfoChanged(info)
    }

    private fun publishAudioInfo(refreshDevices: Boolean) {
        val audioDevice = getProperty("audio-device")
        if (refreshDevices || (cachedDeviceListJson == null && !audioDevice.isNullOrBlank() && audioDevice != AUTO_AUDIO_DEVICE)) {
            cachedDeviceListJson = getProperty("audio-device-list")
        }
        val info = parseMpvAudioInfo(
            audioCodecName = getProperty("audio-codec-name"),
            audioParamsJson = getProperty("audio-params"),
            audioOutParamsJson = getProperty("audio-out-params"),
            audioBitrateRaw = getProperty("audio-bitrate"),
            trackListJson = getProperty("track-list"),
            currentAo = getProperty("current-ao"),
            audioDevice = audioDevice,
            audioDeviceListJson = cachedDeviceListJson
        )
        if (info.stream == null && info.output == null) return
        if (info != lastAudioInfo) {
            lastAudioInfo = info
            listener.onAudioInfoChanged(info)
        }
    }

    private fun setOption(name: String, value: String) {
        val code = mpv.mpv_set_option_string(ctx, name, value)
        if (code < 0) AppLogger.w(TAG, "设置选项失败 $name=$value：${mpv.mpv_error_string(code)}")
    }

    private fun setProperty(name: String, value: String) {
        if (!running.get()) return
        val code = mpv.mpv_set_property_string(ctx, name, value)
        if (code < 0) AppLogger.w(TAG, "设置属性失败 $name=$value：${mpv.mpv_error_string(code)}")
    }

    private fun getProperty(name: String): String? {
        if (!running.get()) return null
        val pointer = mpv.mpv_get_property_string(ctx, name) ?: return null
        return try {
            pointer.getString(0, "UTF-8")
        } finally {
            mpv.mpv_free(pointer)
        }
    }

    private fun command(vararg args: String) {
        if (!running.get()) return
        val code = mpv.mpv_command(ctx, arrayOf(*args, null))
        if (code < 0) AppLogger.w(TAG, "命令失败 ${args.joinToString(" ")}：${mpv.mpv_error_string(code)}")
    }
}
