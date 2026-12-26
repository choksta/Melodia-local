package com.lin0721.linmusic.core.widget

import android.appwidget.AppWidgetManager
import android.content.ComponentName
import android.content.Context
import android.os.Build
import androidx.annotation.RequiresApi
import androidx.glance.appwidget.GlanceAppWidgetManager
import androidx.glance.appwidget.GlanceAppWidgetReceiver
import com.lin0721.linmusic.core.log.AppLogger
import kotlin.reflect.KClass
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay

private const val TAG = "WidgetPreviews"
private const val PREFERENCES = "widget_previews"
private const val PROVIDER_READY_MAX_ATTEMPTS = 10
private const val PROVIDER_READY_RETRY_DELAY_MS = 100L

// Android 15 起组件列表可展示实际渲染的预览；系统限频，每次安装更新只生成一次
internal suspend fun publishWidgetPreviews(context: Context, includeDaily: Boolean) {
    if (Build.VERSION.SDK_INT < Build.VERSION_CODES.VANILLA_ICE_CREAM) return
    val receivers = buildList {
        add(PlaybackWidgetReceiver::class)
        add(LyricWidgetReceiver::class)
        add(RecognitionWidgetReceiver::class)
        if (includeDaily) add(DailyWidgetReceiver::class)
    }
    receivers.forEach { publishPreview(context, it) }
}

@RequiresApi(Build.VERSION_CODES.VANILLA_ICE_CREAM)
private suspend fun publishPreview(context: Context, receiver: KClass<out GlanceAppWidgetReceiver>) {
    try {
        val name = receiver.java.name
        val preferences = context.getSharedPreferences(PREFERENCES, Context.MODE_PRIVATE)
        val installedAt = context.packageManager.getPackageInfo(context.packageName, 0).lastUpdateTime
        if (preferences.getLong(name, 0L) == installedAt) return
        val component = ComponentName(context, receiver.java)
        if (!awaitProviderInstalled(context, component)) {
            AppLogger.w(TAG, "小组件提供者尚未就绪，跳过预览注册 ${receiver.simpleName}")
            return
        }
        val result = GlanceAppWidgetManager(context).setWidgetPreviews(receiver)
        if (result == GlanceAppWidgetManager.SET_WIDGET_PREVIEWS_RESULT_SUCCESS) {
            preferences.edit().putLong(name, installedAt).apply()
        }
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        AppLogger.w(TAG, "生成小组件预览失败 ${receiver.simpleName}", e)
    }
}

private suspend fun awaitProviderInstalled(context: Context, component: ComponentName): Boolean {
    val appWidgetManager = AppWidgetManager.getInstance(context) ?: return false
    repeat(PROVIDER_READY_MAX_ATTEMPTS) { attempt ->
        val providers = appWidgetManager.getInstalledProvidersForPackage(context.packageName, null)
        if (providers.any { it.provider == component }) return true
        if (attempt < PROVIDER_READY_MAX_ATTEMPTS - 1) delay(PROVIDER_READY_RETRY_DELAY_MS)
    }
    return false
}
