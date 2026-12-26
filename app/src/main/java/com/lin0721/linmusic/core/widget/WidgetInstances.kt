package com.lin0721.linmusic.core.widget

import android.appwidget.AppWidgetManager
import android.content.ComponentName
import android.content.Context
import com.lin0721.linmusic.core.log.AppLogger

private const val TAG = "WidgetInstances"

internal fun widgetIdsFor(context: Context, receiver: Class<*>): IntArray = runCatching {
    AppWidgetManager.getInstance(context)?.getAppWidgetIds(ComponentName(context, receiver)) ?: IntArray(0)
}.onFailure { AppLogger.w(TAG, "查询小组件实例失败 ${receiver.simpleName}", it) }
    .getOrDefault(IntArray(0))

internal fun isWidgetPlaced(context: Context, receiver: Class<*>): Boolean =
    widgetIdsFor(context, receiver).isNotEmpty()
