package com.lin0721.linmusic.core.widget

import android.appwidget.AppWidgetManager
import android.content.Context
import android.graphics.Bitmap
import android.os.Build
import androidx.annotation.DrawableRes
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import androidx.datastore.preferences.core.Preferences
import androidx.glance.ColorFilter
import androidx.glance.GlanceId
import androidx.glance.GlanceModifier
import androidx.glance.Image
import androidx.glance.ImageProvider
import androidx.glance.LocalContext
import androidx.glance.LocalSize
import androidx.glance.appwidget.GlanceAppWidget
import androidx.glance.appwidget.GlanceAppWidgetReceiver
import androidx.glance.appwidget.SizeMode
import androidx.glance.appwidget.cornerRadius
import androidx.glance.appwidget.provideContent
import androidx.glance.background
import androidx.glance.currentState
import androidx.glance.layout.Alignment
import androidx.glance.layout.Box
import androidx.glance.layout.Column
import androidx.glance.layout.ContentScale
import androidx.glance.layout.Row
import androidx.glance.layout.Spacer
import androidx.glance.layout.fillMaxSize
import androidx.glance.layout.fillMaxWidth
import androidx.glance.layout.height
import androidx.glance.layout.padding
import androidx.glance.layout.size
import androidx.glance.layout.width
import androidx.glance.unit.ColorProvider
import com.lin0721.linmusic.R
import com.lin0721.linmusic.core.i18n.AppI18n
import org.koin.core.component.KoinComponent
import org.koin.core.component.inject

private val SmallSquareSize = DpSize(56.dp, 56.dp)
private val SmallWideSize = DpSize(110.dp, 40.dp)
private val LargeSize = DpSize(250.dp, 110.dp)
private const val FOUND_WATERMARK_ALPHA = 0.22f

class RecognitionWidget : GlanceAppWidget(), KoinComponent {

    private val updater: RecognitionWidgetUpdater by inject()
    private val covers: WidgetCoverStore by inject()

    override val sizeMode = SizeMode.Responsive(setOf(SmallSquareSize, SmallWideSize, LargeSize))
    override val previewSizeMode = SizeMode.Responsive(setOf(LargeSize))

    override suspend fun provideGlance(context: Context, id: GlanceId) {
        val initial = updater.seed(id)
        provideContent {
            val snapshot = currentState<Preferences>().snapshot<RecognitionWidgetSnapshot>() ?: initial
            RecognitionContent(snapshot, covers.bitmap(snapshot.coverPath))
        }
    }

    override suspend fun providePreview(context: Context, widgetCategory: Int) {
        val snapshot = updater.preview()
        provideContent { RecognitionContent(snapshot, null) }
    }
}

class RecognitionWidgetReceiver : GlanceAppWidgetReceiver(), KoinComponent {
    private val updater: RecognitionWidgetUpdater by inject()

    override val glanceAppWidget: GlanceAppWidget = RecognitionWidget()

    override fun onUpdate(context: Context, appWidgetManager: AppWidgetManager, appWidgetIds: IntArray) {
        super.onUpdate(context, appWidgetManager, appWidgetIds)
        updater.onWidgetsChanged()
    }

    override fun onDeleted(context: Context, appWidgetIds: IntArray) {
        super.onDeleted(context, appWidgetIds)
        updater.onWidgetsChanged()
    }
}

@Composable
private fun RecognitionContent(snapshot: RecognitionWidgetSnapshot, cover: Bitmap?) {
    val context = LocalContext.current
    val size = LocalSize.current
    val isSquare = size.width < SmallWideSize.width
    val isLarge = size.height >= LargeSize.height
    val isFound = snapshot.phase == RecognitionWidgetPhase.FOUND && snapshot.hasSong
    // 大尺寸监听态已有显式停止按钮，点击空白区进入识曲页查看进度；小尺寸直接停止
    val cardAction = when {
        snapshot.phase == RecognitionWidgetPhase.LISTENING && isLarge -> openRecognitionAction(context, openResult = true)
        snapshot.phase == RecognitionWidgetPhase.LISTENING -> stopRecognitionAction()
        isFound -> openRecognitionAction(context, openResult = true)
        !isLarge -> startCaptureRecognitionAction(context)
        else -> openRecognitionAction(context)
    }
    val surfacePadding = if (isSquare) 6.dp else WidgetPadding
    if (isFound) {
        WidgetSurface(
            tone = snapshot.tone,
            onClick = cardAction,
            watermark = cover,
            watermarkKey = snapshot.coverPath,
            watermarkAlpha = FOUND_WATERMARK_ALPHA,
            padding = surfacePadding
        ) {
            when {
                isLarge -> LargeFound(snapshot, cover)
                !isSquare -> WideRecognition(snapshot, cover)
                else -> SquareRecognition(snapshot)
            }
        }
    } else {
        DailySurface(onClick = cardAction, padding = surfacePadding) {
            when {
                isLarge -> LargeIdleOrListening(snapshot)
                !isSquare -> WideRecognition(snapshot, cover)
                else -> SquareRecognition(snapshot)
            }
        }
    }
}

@Composable
private fun SquareRecognition(snapshot: RecognitionWidgetSnapshot) {
    val (bg, tint) = when (snapshot.phase) {
        RecognitionWidgetPhase.IDLE -> ColorProvider(R.color.widget_daily_accent_soft) to ColorProvider(R.color.widget_daily_accent)
        RecognitionWidgetPhase.LISTENING -> ColorProvider(R.color.widget_daily_accent) to ColorProvider(WidgetColors.Primary)
        RecognitionWidgetPhase.FOUND -> ColorProvider(WidgetColors.Primary) to ColorProvider(Color(snapshot.tone.shade))
    }
    Box(modifier = GlanceModifier.fillMaxSize(), contentAlignment = Alignment.Center) {
        WaveCircleBadge(
            icon = if (snapshot.phase == RecognitionWidgetPhase.LISTENING) R.drawable.ic_media_stop else R.drawable.ic_audio_capture,
            size = 38.dp,
            iconSize = 20.dp,
            background = bg,
            tint = tint
        )
    }
}

@Composable
private fun WideRecognition(snapshot: RecognitionWidgetSnapshot, cover: Bitmap?) {
    val system = AppI18n.current.system
    val isFound = snapshot.phase == RecognitionWidgetPhase.FOUND && snapshot.hasSong
    Row(modifier = GlanceModifier.fillMaxSize(), verticalAlignment = Alignment.CenterVertically) {
        if (isFound) {
            WidgetCover(cover, 36.dp)
        } else {
            val isListening = snapshot.phase == RecognitionWidgetPhase.LISTENING
            WaveCircleBadge(
                icon = R.drawable.ic_audio_capture,
                size = 36.dp,
                iconSize = 18.dp,
                background = ColorProvider(if (isListening) R.color.widget_daily_accent else R.color.widget_daily_accent_soft),
                tint = if (isListening) ColorProvider(WidgetColors.Primary) else ColorProvider(R.color.widget_daily_accent)
            )
        }
        Spacer(GlanceModifier.width(10.dp))
        Column(modifier = GlanceModifier.defaultWeight()) {
            when (snapshot.phase) {
                RecognitionWidgetPhase.IDLE -> {
                    val idleHint = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                        system.widgetRecognitionTapCapture
                    } else {
                        system.widgetRecognitionMicBtn
                    }
                    WidgetText(system.widgetRecognitionLabel, color = ColorProvider(R.color.widget_daily_text_primary), size = 13, bold = true)
                    WidgetText(idleHint, color = ColorProvider(R.color.widget_daily_text_secondary), size = 11)
                }
                RecognitionWidgetPhase.LISTENING -> {
                    WidgetText(system.widgetRecognitionListening, color = ColorProvider(R.color.widget_daily_accent), size = 13, bold = true)
                    WidgetText(system.widgetRecognitionCapturing, color = ColorProvider(R.color.widget_daily_text_secondary), size = 11)
                }
                RecognitionWidgetPhase.FOUND -> {
                    WidgetText(snapshot.title, size = 13, bold = true)
                    if (snapshot.artist.isNotBlank()) {
                        WidgetText(snapshot.artist, size = 11, color = WidgetColors.Secondary)
                    }
                }
            }
        }
    }
}

@Composable
private fun LargeIdleOrListening(snapshot: RecognitionWidgetSnapshot) {
    val context = LocalContext.current
    val system = AppI18n.current.system
    val accent = ColorProvider(R.color.widget_daily_accent)
    val primary = ColorProvider(R.color.widget_daily_text_primary)
    val secondary = ColorProvider(R.color.widget_daily_text_secondary)
    val isListening = snapshot.phase == RecognitionWidgetPhase.LISTENING

    Column(modifier = GlanceModifier.fillMaxSize()) {
        Row(modifier = GlanceModifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Image(
                provider = ImageProvider(R.drawable.ic_audio_capture),
                contentDescription = null,
                contentScale = ContentScale.Fit,
                colorFilter = ColorFilter.tint(accent),
                modifier = GlanceModifier.size(16.dp)
            )
            Spacer(GlanceModifier.width(6.dp))
            WidgetText(
                if (isListening) system.widgetRecognitionListeningStatus else system.widgetRecognitionLabel,
                color = if (isListening) accent else primary,
                modifier = GlanceModifier.defaultWeight(),
                size = 13,
                bold = true
            )
            WidgetText(
                if (isListening) system.widgetRecognitionCapturing else AppI18n.current.common.appName,
                color = if (isListening) accent else secondary,
                size = 11
            )
        }
        Row(modifier = GlanceModifier.fillMaxWidth().defaultWeight(), verticalAlignment = Alignment.CenterVertically) {
            WaveCircleBadge(
                icon = R.drawable.ic_audio_capture,
                size = 42.dp,
                iconSize = 22.dp,
                background = ColorProvider(if (isListening) R.color.widget_daily_accent else R.color.widget_daily_accent_soft),
                tint = if (isListening) ColorProvider(WidgetColors.Primary) else accent
            )
            Spacer(GlanceModifier.width(10.dp))
            Column(modifier = GlanceModifier.defaultWeight()) {
                val mainText = if (isListening) system.widgetRecognitionListeningDetail else system.widgetRecognitionIdleSubtitle
                val subText = when {
                    isListening -> null
                    snapshot.title.isNotBlank() -> {
                        val song = if (snapshot.artist.isBlank()) snapshot.title else "${snapshot.title} - ${snapshot.artist}"
                        system.widgetRecognitionLast(song)
                    }
                    else -> system.widgetRecognitionDescription
                }
                WidgetText(mainText, color = primary, size = 13, bold = true)
                if (subText != null) {
                    Spacer(GlanceModifier.height(2.dp))
                    WidgetText(subText, color = secondary, size = 11)
                }
            }
        }
        if (isListening) {
            WidgetPillButton(
                text = system.widgetRecognitionStop,
                icon = R.drawable.ic_media_stop,
                background = R.drawable.widget_recognition_btn_danger,
                contentColor = ColorProvider(WidgetColors.Primary),
                onClick = stopRecognitionAction(),
                modifier = GlanceModifier.fillMaxWidth()
            )
        } else {
            Row(modifier = GlanceModifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                    WidgetPillButton(
                        text = system.widgetRecognitionCaptureBtn,
                        icon = R.drawable.ic_audio_capture,
                        background = R.drawable.widget_daily_btn_primary,
                        contentColor = accent,
                        onClick = startCaptureRecognitionAction(context),
                        modifier = GlanceModifier.defaultWeight()
                    )
                    Spacer(GlanceModifier.width(8.dp))
                }
                WidgetPillButton(
                    text = system.widgetRecognitionMicBtn,
                    icon = R.drawable.ic_mic,
                    background = R.drawable.widget_daily_btn_secondary,
                    contentColor = primary,
                    onClick = openRecognitionAction(context, startMic = true),
                    modifier = GlanceModifier.defaultWeight()
                )
            }
        }
    }
}

@Composable
private fun LargeFound(snapshot: RecognitionWidgetSnapshot, cover: Bitmap?) {
    val context = LocalContext.current
    val system = AppI18n.current.system
    Column(modifier = GlanceModifier.fillMaxSize()) {
        Row(modifier = GlanceModifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Box(
                modifier = GlanceModifier
                    .background(ColorProvider(WidgetColors.Chip))
                    .cornerRadius(10.dp)
                    .padding(horizontal = 8.dp, vertical = 2.dp)
            ) {
                WidgetText(system.widgetRecognitionFoundLabel, size = 10, bold = true)
            }
            Spacer(GlanceModifier.defaultWeight())
            WidgetBrandBadge(size = 20.dp, iconSize = 11.dp)
        }
        Row(modifier = GlanceModifier.fillMaxWidth().defaultWeight(), verticalAlignment = Alignment.CenterVertically) {
            WidgetCover(cover, 42.dp)
            Spacer(GlanceModifier.width(10.dp))
            Column(modifier = GlanceModifier.defaultWeight()) {
                WidgetText(snapshot.title, size = 14, bold = true)
                if (snapshot.artist.isNotBlank()) {
                    WidgetText(snapshot.artist, size = 12, color = WidgetColors.Secondary)
                }
            }
            Spacer(GlanceModifier.width(8.dp))
            WidgetIconButton(
                icon = R.drawable.ic_media_play,
                description = system.widgetPlayDesc,
                onClick = playRecognizedSongAction(snapshot.songId),
                size = 32.dp,
                tint = Color(snapshot.tone.shade),
                background = WidgetColors.Primary,
                iconSize = 16.dp
            )
        }
        Row(modifier = GlanceModifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                WidgetPillButton(
                    text = system.widgetRecognitionCaptureShort,
                    icon = R.drawable.ic_audio_capture,
                    background = R.drawable.widget_recognition_btn_glass_primary,
                    contentColor = ColorProvider(WidgetColors.Primary),
                    onClick = startCaptureRecognitionAction(context),
                    modifier = GlanceModifier.defaultWeight()
                )
                Spacer(GlanceModifier.width(8.dp))
            }
            WidgetPillButton(
                text = system.widgetRecognitionMicBtn,
                icon = R.drawable.ic_mic,
                background = R.drawable.widget_recognition_btn_glass_secondary,
                contentColor = ColorProvider(WidgetColors.Primary),
                onClick = openRecognitionAction(context, startMic = true),
                modifier = GlanceModifier.defaultWeight()
            )
        }
    }
}

@Composable
private fun WaveCircleBadge(
    @DrawableRes icon: Int,
    size: Dp,
    iconSize: Dp,
    background: ColorProvider,
    tint: ColorProvider
) {
    val context = LocalContext.current
    val iconPadding = ((size - iconSize) / 2).coerceAtLeast(0.dp)
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
        Image(
            provider = ImageProvider(icon),
            contentDescription = null,
            contentScale = ContentScale.Fit,
            colorFilter = ColorFilter.tint(tint),
            modifier = GlanceModifier
                .size(size)
                .background(background)
                .cornerRadius(size / 2)
                .padding(iconPadding)
        )
    } else {
        val density = context.resources.displayMetrics.density
        val circle = WidgetBitmaps.circle(background.getColor(context).toArgb(), (size.value * density).toInt())
        Box(modifier = GlanceModifier.size(size), contentAlignment = Alignment.Center) {
            Image(
                provider = ImageProvider(circle),
                contentDescription = null,
                modifier = GlanceModifier.fillMaxSize()
            )
            Image(
                provider = ImageProvider(icon),
                contentDescription = null,
                contentScale = ContentScale.Fit,
                colorFilter = ColorFilter.tint(tint),
                modifier = GlanceModifier.size(iconSize)
            )
        }
    }
}
