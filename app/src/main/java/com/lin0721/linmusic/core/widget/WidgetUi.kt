package com.lin0721.linmusic.core.widget

import android.appwidget.AppWidgetManager
import android.content.Context
import android.content.Intent
import android.content.res.Configuration
import android.graphics.Bitmap
import android.os.Build
import androidx.annotation.DrawableRes
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.glance.ColorFilter
import androidx.glance.GlanceModifier
import androidx.glance.Image
import androidx.glance.ImageProvider
import androidx.glance.LocalContext
import androidx.glance.LocalSize
import androidx.glance.action.Action
import androidx.glance.action.clickable
import androidx.glance.appwidget.LocalAppWidgetOptions
import androidx.glance.appwidget.action.actionStartActivity
import androidx.glance.appwidget.appWidgetBackground
import androidx.glance.appwidget.cornerRadius
import androidx.glance.background
import androidx.glance.layout.Alignment
import androidx.glance.layout.Box
import androidx.glance.layout.ContentScale
import androidx.glance.layout.Row
import androidx.glance.layout.Spacer
import androidx.glance.layout.fillMaxSize
import androidx.glance.layout.height
import androidx.glance.layout.padding
import androidx.glance.layout.size
import androidx.glance.layout.width
import androidx.glance.text.FontWeight
import androidx.glance.text.Text
import androidx.glance.text.TextStyle
import androidx.glance.unit.ColorProvider
import com.lin0721.linmusic.MainActivity
import com.lin0721.linmusic.R
import com.lin0721.linmusic.core.i18n.AppI18n
import com.lin0721.linmusic.core.player.ACTION_OPEN_DAILY_RECOMMEND
import com.lin0721.linmusic.core.player.ACTION_OPEN_PLAYER_PAGE
import com.lin0721.linmusic.core.ui.theme.CornerLarge
import com.lin0721.linmusic.core.ui.theme.CornerSmall
import com.lin0721.linmusic.feature.recognition.service.ACTION_OPEN_RECOGNITION_PAGE
import com.lin0721.linmusic.feature.recognition.service.ACTION_OPEN_RECOGNITION_RESULT
import com.lin0721.linmusic.feature.recognition.service.ACTION_START_MIC_RECOGNITION
import com.lin0721.linmusic.feature.recognition.service.ProjectionConsentActivity

internal val WidgetPadding = 12.dp
private val PillButtonRadius = 17.dp
// 渐变位图放大显示无损观感，限制倍率以控制传输体积
private const val BACKGROUND_MAX_DENSITY = 2f
private const val PLAY_PAUSE_ICON_RATIO = 0.50f

internal fun openAppAction(context: Context, openPlayer: Boolean): Action {
    val intent = Intent(context, MainActivity::class.java).apply {
        if (openPlayer) action = ACTION_OPEN_PLAYER_PAGE
        flags = Intent.FLAG_ACTIVITY_NEW_TASK or
            Intent.FLAG_ACTIVITY_SINGLE_TOP or
            Intent.FLAG_ACTIVITY_REORDER_TO_FRONT
    }
    return actionStartActivity(intent)
}

internal fun openDailyRecommendAction(context: Context): Action {
    val intent = Intent(context, MainActivity::class.java).apply {
        action = ACTION_OPEN_DAILY_RECOMMEND
        flags = Intent.FLAG_ACTIVITY_NEW_TASK or
            Intent.FLAG_ACTIVITY_SINGLE_TOP or
            Intent.FLAG_ACTIVITY_REORDER_TO_FRONT
    }
    return actionStartActivity(intent)
}

internal fun openRecognitionAction(
    context: Context,
    startMic: Boolean = false,
    openResult: Boolean = false
): Action {
    val intent = Intent(context, MainActivity::class.java).apply {
        action = when {
            startMic -> ACTION_START_MIC_RECOGNITION
            openResult -> ACTION_OPEN_RECOGNITION_RESULT
            else -> ACTION_OPEN_RECOGNITION_PAGE
        }
        flags = Intent.FLAG_ACTIVITY_NEW_TASK or
            Intent.FLAG_ACTIVITY_SINGLE_TOP or
            Intent.FLAG_ACTIVITY_REORDER_TO_FRONT
    }
    return actionStartActivity(intent)
}

internal fun startCaptureRecognitionAction(context: Context): Action {
    return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
        val intent = Intent(context, ProjectionConsentActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK
        }
        actionStartActivity(intent)
    } else {
        openRecognitionAction(context, startMic = true)
    }
}

// 点击事件挂在内层铺满的 Row 上，避免 Glance 给外层 Box 套 TopStart 包裹容器导致文字偏角
@Composable
internal fun WidgetPillButton(
    text: String,
    @DrawableRes icon: Int,
    @DrawableRes background: Int,
    contentColor: ColorProvider,
    onClick: Action,
    modifier: GlanceModifier = GlanceModifier
) {
    Box(
        modifier = modifier
            .height(34.dp)
            .cornerRadius(PillButtonRadius),
        contentAlignment = Alignment.Center
    ) {
        Image(
            provider = ImageProvider(background),
            contentDescription = null,
            contentScale = ContentScale.FillBounds,
            modifier = GlanceModifier.fillMaxSize()
        )
        Row(
            modifier = GlanceModifier
                .fillMaxSize()
                .cornerRadius(PillButtonRadius)
                .clickable(onClick),
            verticalAlignment = Alignment.CenterVertically,
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Image(
                provider = ImageProvider(icon),
                contentDescription = null,
                contentScale = ContentScale.Fit,
                colorFilter = ColorFilter.tint(contentColor),
                modifier = GlanceModifier.size(14.dp)
            )
            Spacer(GlanceModifier.width(5.dp))
            WidgetText(text, color = contentColor, size = 12, bold = true)
        }
    }
}

// LocalSize 只是断点尺寸，实际尺寸从桌面下发的参数读取
@Composable
internal fun widgetSize(): DpSize {
    val fallback = LocalSize.current
    val options = LocalAppWidgetOptions.current
    val portrait = LocalContext.current.resources.configuration.orientation != Configuration.ORIENTATION_LANDSCAPE
    val width = options.getInt(
        if (portrait) AppWidgetManager.OPTION_APPWIDGET_MIN_WIDTH else AppWidgetManager.OPTION_APPWIDGET_MAX_WIDTH
    )
    val height = options.getInt(
        if (portrait) AppWidgetManager.OPTION_APPWIDGET_MAX_HEIGHT else AppWidgetManager.OPTION_APPWIDGET_MIN_HEIGHT
    )
    return if (width > 0 && height > 0) DpSize(width.dp, height.dp) else fallback
}

@Composable
internal fun WidgetSurface(
    tone: WidgetTone,
    onClick: Action,
    watermark: Bitmap? = null,
    watermarkKey: String? = null,
    watermarkAlpha: Float = 0.24f,
    padding: Dp = WidgetPadding,
    content: @Composable () -> Unit
) {
    val size = widgetSize()
    val density = LocalContext.current.resources.displayMetrics.density.coerceAtMost(BACKGROUND_MAX_DENSITY)
    val background = WidgetBitmaps.background(
        tone = tone,
        width = (size.width.value * density).toInt(),
        height = (size.height.value * density).toInt(),
        radius = CornerLarge.value * density,
        watermark = watermark,
        watermarkKey = watermarkKey,
        watermarkAlpha = watermarkAlpha
    )
    Box(
        modifier = GlanceModifier
            .fillMaxSize()
            .appWidgetBackground()
            .cornerRadius(CornerLarge)
            .clickable(onClick)
    ) {
        Image(
            provider = ImageProvider(background),
            contentDescription = null,
            contentScale = ContentScale.FillBounds,
            modifier = GlanceModifier.fillMaxSize()
        )
        Box(
            modifier = GlanceModifier.fillMaxSize().padding(padding),
            contentAlignment = Alignment.Center,
            content = { content() }
        )
    }
}

// 日推与识曲待机卡片随系统深浅色切换背景资源
@Composable
internal fun DailySurface(
    onClick: Action,
    padding: Dp = WidgetPadding,
    content: @Composable () -> Unit
) {
    Box(
        modifier = GlanceModifier
            .fillMaxSize()
            .appWidgetBackground()
            .cornerRadius(CornerLarge)
            .clickable(onClick)
    ) {
        Image(
            provider = ImageProvider(R.drawable.widget_daily_surface),
            contentDescription = null,
            contentScale = ContentScale.FillBounds,
            modifier = GlanceModifier.fillMaxSize()
        )
        Box(
            modifier = GlanceModifier.fillMaxSize().padding(padding),
            contentAlignment = Alignment.Center,
            content = { content() }
        )
    }
}

@Composable
internal fun WidgetBrandBadge(
    size: Dp = 22.dp,
    iconSize: Dp = 12.dp,
    accent: Boolean = false
) {
    val context = LocalContext.current
    val bgProvider = if (accent) ColorProvider(R.color.widget_daily_accent) else ColorProvider(WidgetColors.Chip)
    val iconPadding = ((size - iconSize) / 2).coerceAtLeast(0.dp)
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
        Image(
            provider = ImageProvider(R.drawable.ic_notification),
            contentDescription = null,
            contentScale = ContentScale.Fit,
            colorFilter = ColorFilter.tint(ColorProvider(WidgetColors.Primary)),
            modifier = GlanceModifier
                .size(size)
                .background(bgProvider)
                .cornerRadius(size / 2)
                .padding(iconPadding)
        )
    } else {
        val density = context.resources.displayMetrics.density
        val circle = WidgetBitmaps.circle(bgProvider.getColor(context).toArgb(), (size.value * density).toInt())
        Box(modifier = GlanceModifier.size(size), contentAlignment = Alignment.Center) {
            Image(
                provider = ImageProvider(circle),
                contentDescription = null,
                modifier = GlanceModifier.fillMaxSize()
            )
            Image(
                provider = ImageProvider(R.drawable.ic_notification),
                contentDescription = null,
                contentScale = ContentScale.Fit,
                colorFilter = ColorFilter.tint(ColorProvider(WidgetColors.Primary)),
                modifier = GlanceModifier.size(iconSize)
            )
        }
    }
}

@Composable
internal fun WidgetCover(
    bitmap: Bitmap?,
    size: Dp,
    @DrawableRes placeholder: Int = R.drawable.ic_music_note,
    placeholderBg: ColorProvider = ColorProvider(WidgetColors.Chip),
    placeholderTint: ColorProvider = ColorProvider(WidgetColors.Secondary)
) {
    if (bitmap != null) {
        Image(
            provider = ImageProvider(bitmap),
            contentDescription = null,
            contentScale = ContentScale.Crop,
            modifier = GlanceModifier.size(size).cornerRadius(CornerSmall)
        )
    } else {
        Box(
            modifier = GlanceModifier.size(size).background(placeholderBg).cornerRadius(CornerSmall),
            contentAlignment = Alignment.Center
        ) {
            Image(
                provider = ImageProvider(placeholder),
                contentDescription = null,
                colorFilter = ColorFilter.tint(placeholderTint),
                modifier = GlanceModifier.size(size / 2)
            )
        }
    }
}

@Composable
internal fun WidgetIconButton(
    @DrawableRes icon: Int,
    description: String,
    onClick: Action,
    size: Dp,
    tint: Color = WidgetColors.Primary,
    background: Color? = null,
    iconSize: Dp = (size.value * 0.62f).toInt().dp
) {
    val iconPadding = ((size - iconSize) / 2).coerceAtLeast(0.dp)
    if (background == null) {
        Image(
            provider = ImageProvider(icon),
            contentDescription = description,
            contentScale = ContentScale.Fit,
            colorFilter = ColorFilter.tint(ColorProvider(tint)),
            modifier = GlanceModifier
                .size(size)
                .padding(iconPadding)
                .cornerRadius(size / 2)
                .clickable(onClick)
        )
        return
    }
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
        Image(
            provider = ImageProvider(icon),
            contentDescription = description,
            contentScale = ContentScale.Fit,
            colorFilter = ColorFilter.tint(ColorProvider(tint)),
            modifier = GlanceModifier
                .size(size)
                .background(ColorProvider(background))
                .cornerRadius(size / 2)
                .padding(iconPadding)
                .clickable(onClick)
        )
    } else {
        val density = LocalContext.current.resources.displayMetrics.density
        val circle = WidgetBitmaps.circle(background.toArgb(), (size.value * density).toInt())
        Box(modifier = GlanceModifier.size(size), contentAlignment = Alignment.Center) {
            Image(
                provider = ImageProvider(circle),
                contentDescription = null,
                modifier = GlanceModifier.fillMaxSize()
            )
            Image(
                provider = ImageProvider(icon),
                contentDescription = description,
                contentScale = ContentScale.Fit,
                colorFilter = ColorFilter.tint(ColorProvider(tint)),
                modifier = GlanceModifier
                    .size(size)
                    .padding(iconPadding)
                    .clickable(onClick)
            )
        }
    }
}

@Composable
internal fun PlayPauseButton(isPlaying: Boolean, tone: WidgetTone, size: Dp = 36.dp) {
    val system = AppI18n.current.system
    val iconSize = (size.value * PLAY_PAUSE_ICON_RATIO).toInt().dp
    WidgetIconButton(
        icon = if (isPlaying) R.drawable.ic_media_pause else R.drawable.ic_media_play,
        description = if (isPlaying) system.widgetPauseDesc else system.widgetPlayDesc,
        onClick = togglePlayAction(),
        size = size,
        tint = Color(tone.shade),
        background = WidgetColors.Primary,
        iconSize = iconSize
    )
}

@Composable
internal fun PreviousButton(size: Dp = 32.dp) {
    WidgetIconButton(R.drawable.ic_media_previous, AppI18n.current.system.widgetPreviousDesc, previousAction(), size)
}

@Composable
internal fun NextButton(size: Dp = 32.dp) {
    WidgetIconButton(R.drawable.ic_media_next, AppI18n.current.system.widgetNextDesc, nextAction(), size)
}

@Composable
internal fun WidgetText(
    text: String,
    modifier: GlanceModifier = GlanceModifier,
    size: Int = 14,
    color: Color = WidgetColors.Primary,
    bold: Boolean = false,
    maxLines: Int = 1
) {
    WidgetText(
        text = text,
        color = ColorProvider(color),
        modifier = modifier,
        size = size,
        bold = bold,
        maxLines = maxLines
    )
}

@Composable
internal fun WidgetText(
    text: String,
    color: ColorProvider,
    modifier: GlanceModifier = GlanceModifier,
    size: Int = 14,
    bold: Boolean = false,
    maxLines: Int = 1
) {
    Text(
        text = text,
        modifier = modifier,
        maxLines = maxLines,
        style = TextStyle(
            color = color,
            fontSize = size.sp,
            fontWeight = if (bold) FontWeight.Bold else FontWeight.Normal
        )
    )
}
