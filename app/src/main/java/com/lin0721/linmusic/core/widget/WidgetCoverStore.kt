package com.lin0721.linmusic.core.widget

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import android.os.Build
import android.util.LruCache
import androidx.compose.ui.graphics.toArgb
import coil3.SingletonImageLoader
import coil3.request.ImageRequest
import coil3.request.allowHardware
import coil3.toBitmap
import com.lin0721.linmusic.core.log.AppLogger
import com.lin0721.linmusic.core.player.normalizeFullPlayerCoverUrl
import java.io.File
import java.security.MessageDigest
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull

private const val TAG = "WidgetCoverStore"
private const val MAX_FILES = 40
private const val MEMORY_ENTRIES = 12
private const val LOAD_TIMEOUT_MS = 10_000L
private const val SMALL_THUMB_THRESHOLD_PX = 320
// 低版本不支持组件圆角，按边长比例直接裁到图里
private const val LEGACY_CORNER_RATIO = 0.12f
private val PARAM_QUERY_REGEX = Regex("""([?&])param=[^&]*&?""")

// 小组件无法加载网络图，封面缩放后落盘供组件读取
class WidgetCoverStore(context: Context) {

    private val appContext = context.applicationContext
    private val directory = File(appContext.cacheDir, "widget_covers")
    // 日推封面独立持久化，避免被通用缓存上限或系统清缓存误删
    private val dailyDirectory = File(appContext.filesDir, "widget_daily_covers")
    private val memory = LruCache<String, Bitmap>(MEMORY_ENTRIES)

    fun cachedPath(url: String?, sizePx: Int): String? = cachedPathIn(directory, url, sizePx)

    fun cachedDailyPath(url: String?, sizePx: Int): String? = cachedPathIn(dailyDirectory, url, sizePx)

    suspend fun load(url: String?, sizePx: Int): String? = loadInto(directory, url, sizePx, pruneCache = true)

    suspend fun loadDaily(url: String?, sizePx: Int): String? = loadInto(dailyDirectory, url, sizePx, pruneCache = false)

    fun pruneDaily(keepPaths: Set<String>) {
        val files = dailyDirectory.listFiles() ?: return
        val normalizedKeep = keepPaths.map { File(it).absolutePath }.toSet()
        files.forEach { file ->
            if (file.absolutePath !in normalizedKeep) file.delete()
        }
    }

    private fun cachedPathIn(dir: File, url: String?, sizePx: Int): String? {
        if (url.isNullOrBlank()) return null
        return fileFor(dir, url, sizePx).takeIf { it.isFile && it.length() > 0L }?.absolutePath
    }

    private suspend fun loadInto(dir: File, url: String?, sizePx: Int, pruneCache: Boolean): String? {
        if (url.isNullOrBlank()) return null
        cachedPathIn(dir, url, sizePx)?.let { return it }
        return withContext(Dispatchers.IO) {
            try {
                withTimeoutOrNull(LOAD_TIMEOUT_MS) { fetch(dir, url, sizePx, pruneCache) }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                AppLogger.w(TAG, "小组件封面加载失败 url=$url", e)
                null
            }
        }
    }

    fun bitmap(path: String?): Bitmap? {
        if (path.isNullOrBlank()) return null
        memory.get(path)?.let { return it }
        return runCatching { BitmapFactory.decodeFile(path) }
            .onFailure { AppLogger.w(TAG, "小组件封面解码失败", it) }
            .getOrNull()
            ?.also { memory.put(path, it) }
    }

    // 全部缺图时返回 null，由组件显示占位图标；存在解码失败时不写入内存缓存
    fun collage(
        paths: List<String?>,
        size: Int,
        radius: Float,
        gap: Int,
        placeholderColor: Int = WidgetColors.Chip.toArgb()
    ): Bitmap? {
        if (size <= gap || paths.all { it == null }) return null
        val key = "collage_${size}_${placeholderColor}_${paths.joinToString()}"
        memory.get(key)?.let { return it }
        val bitmaps = paths.map(::bitmap)
        if (bitmaps.all { it == null }) return null
        val hasMissing = paths.indices.any { index -> paths[index] != null && bitmaps[index] == null }
        val result = WidgetBitmaps.collage(bitmaps, size, radius, gap, placeholderColor)
        if (!hasMissing) memory.put(key, result)
        return result
    }

    private suspend fun fetch(dir: File, url: String, sizePx: Int, pruneCache: Boolean): String? {
        val isHttp = url.startsWith("http://") || url.startsWith("https://")
        val data: Any = if (isHttp) normalizeWidgetCoverUrl(url, sizePx) else Uri.parse(url)
        val request = ImageRequest.Builder(appContext)
            .data(data)
            .size(sizePx, sizePx)
            .allowHardware(false)
            .build()
        val source = SingletonImageLoader.get(appContext).execute(request).image?.toBitmap() ?: return null
        val side = minOf(source.width, source.height)
        if (side <= 0) return null
        val square = Bitmap.createBitmap(source, (source.width - side) / 2, (source.height - side) / 2, side, side)
        val scaled = Bitmap.createScaledBitmap(square, sizePx, sizePx, true)
        val result = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            scaled
        } else {
            WidgetBitmaps.rounded(scaled, sizePx * LEGACY_CORNER_RATIO)
        }

        if (!dir.isDirectory && !dir.mkdirs()) return null
        val target = fileFor(dir, url, sizePx)
        val temp = File.createTempFile("cover", ".tmp", dir)
        try {
            temp.outputStream().use { result.compress(Bitmap.CompressFormat.PNG, 100, it) }
            if (!temp.renameTo(target)) return null
        } finally {
            if (temp.exists()) temp.delete()
        }
        if (pruneCache) prune()
        return target.absolutePath
    }

    private fun fileFor(dir: File, url: String, sizePx: Int): File {
        val digest = MessageDigest.getInstance("MD5").digest(url.toByteArray())
        val name = digest.joinToString("") { "%02x".format(it) }
        return File(dir, "${name}_$sizePx.png")
    }

    private fun prune() {
        val files = directory.listFiles() ?: return
        if (files.size <= MAX_FILES) return
        files.sortedBy { it.lastModified() }.take(files.size - MAX_FILES).forEach { it.delete() }
    }
}

// 日推小缩略图按目标尺寸请求；网易云域名保留已有查询参数并追加 param，非网易云带签名参数链接保持原样
internal fun normalizeWidgetCoverUrl(url: String, sizePx: Int): String {
    if (sizePx >= SMALL_THUMB_THRESHOLD_PX) return normalizeFullPlayerCoverUrl(url)
    val stripped = PARAM_QUERY_REGEX.replace(url) { match ->
        val sep = match.groupValues[1]
        if (match.value.endsWith("&")) sep else ""
    }.trimEnd('?', '&')
    val isNeteaseCdn = stripped.contains("music.126.net", ignoreCase = true)
    if ('?' in stripped && !isNeteaseCdn) return stripped
    val sep = if ('?' in stripped) "&" else "?"
    return "$stripped${sep}param=${sizePx}y${sizePx}"
}
