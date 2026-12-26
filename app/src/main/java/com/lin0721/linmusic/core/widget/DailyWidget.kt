package com.lin0721.linmusic.core.widget

import android.content.Context
import androidx.compose.runtime.Composable
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.datastore.preferences.core.Preferences
import androidx.glance.GlanceId
import androidx.glance.GlanceModifier
import androidx.glance.Image
import androidx.glance.ImageProvider
import androidx.glance.LocalContext
import androidx.glance.LocalSize
import androidx.glance.action.Action
import androidx.glance.action.clickable
import androidx.glance.appwidget.GlanceAppWidget
import androidx.glance.appwidget.GlanceAppWidgetReceiver
import androidx.glance.appwidget.SizeMode
import androidx.glance.appwidget.provideContent
import androidx.glance.currentState
import androidx.glance.layout.Alignment
import androidx.glance.layout.Column
import androidx.glance.layout.Row
import androidx.glance.layout.Spacer
import androidx.glance.layout.fillMaxSize
import androidx.glance.layout.fillMaxWidth
import androidx.glance.layout.height
import androidx.glance.layout.size
import androidx.glance.layout.width
import androidx.glance.unit.ColorProvider
import com.lin0721.linmusic.R
import com.lin0721.linmusic.core.i18n.AppI18n
import com.lin0721.linmusic.core.i18n.ResolvedLanguage
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.util.Locale
import org.koin.core.component.KoinComponent
import org.koin.core.component.inject

private val SmallSize = DpSize(110.dp, 110.dp)
private val MediumSize = DpSize(250.dp, 110.dp)
private val LargeSize = DpSize(250.dp, 250.dp)

private val CollageRadius = 10.dp
private val CollageGap = 2.dp

private const val COLLAGE_SONGS = 4
private const val MEDIUM_ROWS = 3
internal const val DAILY_WIDGET_SONGS = 6

internal data class DailyDateParts(
    val month: String,
    val dayAndWeekday: String,
    val dayNumber: String
)

internal fun formatDailyDateParts(day: String, language: ResolvedLanguage): DailyDateParts {
    val date = runCatching { LocalDate.parse(day.trim()) }.getOrNull() ?: return DailyDateParts("", "", "")
    val month = date.format(DateTimeFormatter.ofPattern("MMM.", Locale.ENGLISH))
    val dayNumber = date.dayOfMonth.toString()
    val dayAndWeekday = if (language == ResolvedLanguage.EN) {
        date.format(DateTimeFormatter.ofPattern("d EEE", Locale.ENGLISH))
    } else {
        date.format(DateTimeFormatter.ofPattern("d EEEE", Locale.SIMPLIFIED_CHINESE))
    }
    return DailyDateParts(month = month, dayAndWeekday = dayAndWeekday, dayNumber = dayNumber)
}

class DailyWidget : GlanceAppWidget(), KoinComponent {

    private val updater: DailyWidgetUpdater by inject()
    private val covers: WidgetCoverStore by inject()

    override val sizeMode = SizeMode.Responsive(setOf(SmallSize, MediumSize, LargeSize))
    override val previewSizeMode = SizeMode.Responsive(setOf(MediumSize))

    override suspend fun provideGlance(context: Context, id: GlanceId) {
        val initial = updater.seed(id)
        updater.refreshIfStale()
        provideContent {
            // 首次添加组件时 Glance 在 provideGlance 之前已读完空状态，此处用 initial 兜底首帧显示
            DailyContent(currentState<Preferences>().snapshot<DailySnapshot>() ?: initial, covers)
        }
    }

    override suspend fun providePreview(context: Context, widgetCategory: Int) {
        val snapshot = updater.preview()
        provideContent { DailyContent(snapshot, covers) }
    }
}

class DailyWidgetReceiver : GlanceAppWidgetReceiver() {
    override val glanceAppWidget: GlanceAppWidget = DailyWidget()
}

@Composable
private fun DailyContent(snapshot: DailySnapshot, covers: WidgetCoverStore) {
    val size = LocalSize.current
    val isSmall = size.width < MediumSize.width
    val onClick: Action = openDailyRecommendAction(LocalContext.current)
    DailySurface(onClick = onClick, padding = if (isSmall) 10.dp else WidgetPadding) {
        when {
            isSmall -> SmallDaily(snapshot, covers)
            size.height >= LargeSize.height -> LargeDaily(snapshot, covers)
            else -> MediumDaily(snapshot, covers)
        }
    }
}

@Composable
private fun SmallDaily(snapshot: DailySnapshot, covers: WidgetCoverStore) {
    val parts = formatDailyDateParts(snapshot.day, AppI18n.currentLanguage)
    val accent = ColorProvider(R.color.widget_daily_accent)
    val primary = ColorProvider(R.color.widget_daily_text_primary)
    val secondary = ColorProvider(R.color.widget_daily_text_secondary)
    val subtitle = listOf(parts.month, parts.dayAndWeekday).filter { it.isNotBlank() }.joinToString(" ")
    Column(modifier = GlanceModifier.fillMaxSize()) {
        Row(modifier = GlanceModifier.fillMaxWidth(), verticalAlignment = Alignment.Top) {
            CoverCollage(snapshot, covers, 52.dp)
            Spacer(GlanceModifier.defaultWeight())
            if (parts.dayNumber.isNotBlank()) {
                WidgetText(parts.dayNumber, color = accent, size = 22, bold = true)
            }
        }
        Spacer(GlanceModifier.defaultWeight())
        WidgetText(AppI18n.current.system.widgetDailyLabel, color = primary, size = 14, bold = true)
        if (subtitle.isNotBlank()) {
            WidgetText(subtitle, color = secondary, size = 11)
        }
    }
}

@Composable
private fun MediumDaily(snapshot: DailySnapshot, covers: WidgetCoverStore) {
    val system = AppI18n.current.system
    val parts = formatDailyDateParts(snapshot.day, AppI18n.currentLanguage)
    val accent = ColorProvider(R.color.widget_daily_accent)
    val primary = ColorProvider(R.color.widget_daily_text_primary)
    val secondary = ColorProvider(R.color.widget_daily_text_secondary)
    Column(modifier = GlanceModifier.fillMaxSize()) {
        Row(modifier = GlanceModifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            if (parts.month.isNotBlank()) {
                WidgetText(parts.month, color = accent, size = 15, bold = true)
                Spacer(GlanceModifier.width(4.dp))
                WidgetText(parts.dayAndWeekday, color = accent, size = 11)
            }
            Spacer(GlanceModifier.defaultWeight())
            WidgetText(system.widgetDailyLabel, color = secondary, size = 12, bold = true)
        }
        Spacer(GlanceModifier.height(4.dp))
        Row(modifier = GlanceModifier.fillMaxWidth().defaultWeight(), verticalAlignment = Alignment.CenterVertically) {
            CoverCollage(snapshot, covers, 48.dp)
            Spacer(GlanceModifier.width(10.dp))
            Column(modifier = GlanceModifier.defaultWeight()) {
                if (snapshot.songs.isEmpty()) {
                    WidgetText(system.widgetTapButtonsToPlay, color = secondary, size = 12)
                } else {
                    snapshot.songs.take(MEDIUM_ROWS).forEach { song ->
                        WidgetText(songLine(song), color = primary, modifier = GlanceModifier.fillMaxWidth(), size = 12)
                    }
                }
            }
        }
        Spacer(GlanceModifier.height(6.dp))
        DailyButtons()
    }
}

@Composable
private fun LargeDaily(snapshot: DailySnapshot, covers: WidgetCoverStore) {
    val system = AppI18n.current.system
    val parts = formatDailyDateParts(snapshot.day, AppI18n.currentLanguage)
    val accent = ColorProvider(R.color.widget_daily_accent)
    val primary = ColorProvider(R.color.widget_daily_text_primary)
    val secondary = ColorProvider(R.color.widget_daily_text_secondary)
    Column(modifier = GlanceModifier.fillMaxSize()) {
        Row(modifier = GlanceModifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            CoverCollage(snapshot, covers, 44.dp)
            Spacer(GlanceModifier.width(10.dp))
            Column(modifier = GlanceModifier.defaultWeight()) {
                if (parts.month.isNotBlank()) {
                    Row(verticalAlignment = Alignment.Bottom) {
                        WidgetText(parts.month, color = accent, size = 15, bold = true)
                        Spacer(GlanceModifier.width(4.dp))
                        WidgetText(parts.dayAndWeekday, color = accent, size = 11)
                    }
                }
                WidgetText(system.widgetDailyLabel, color = primary, size = 14, bold = true)
            }
            WidgetBrandBadge(accent = true)
        }
        Spacer(GlanceModifier.height(8.dp))
        Column(modifier = GlanceModifier.fillMaxWidth().defaultWeight(), verticalAlignment = Alignment.CenterVertically) {
            if (snapshot.songs.isEmpty()) {
                WidgetText(system.widgetTapButtonsToPlay, color = secondary, size = 12)
            }
            snapshot.songs.take(DAILY_WIDGET_SONGS).forEachIndexed { index, song ->
                Row(
                    modifier = GlanceModifier.fillMaxWidth().height(26.dp).clickable(playDailyAction(song.id)),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    WidgetText(
                        "%02d".format(index + 1),
                        color = accent,
                        modifier = GlanceModifier.width(22.dp),
                        size = 11,
                        bold = true
                    )
                    WidgetText(songLine(song), color = primary, modifier = GlanceModifier.defaultWeight(), size = 12)
                }
            }
        }
        Spacer(GlanceModifier.height(8.dp))
        DailyButtons()
    }
}

@Composable
private fun CoverCollage(snapshot: DailySnapshot, covers: WidgetCoverStore, size: Dp) {
    val context = LocalContext.current
    val paths = snapshot.songs.take(COLLAGE_SONGS).map { it.coverPath }
    val density = context.resources.displayMetrics.density
    val bitmap = covers.collage(
        paths = paths,
        size = (size.value * density).toInt(),
        radius = CollageRadius.value * density,
        gap = (CollageGap.value * density).toInt(),
        placeholderColor = ContextCompat.getColor(context, R.color.widget_daily_chip)
    )
    if (bitmap != null) {
        Image(provider = ImageProvider(bitmap), contentDescription = null, modifier = GlanceModifier.size(size))
    } else {
        WidgetCover(
            bitmap = null,
            size = size,
            placeholder = R.drawable.ic_calendar,
            placeholderBg = ColorProvider(R.color.widget_daily_chip),
            placeholderTint = ColorProvider(R.color.widget_daily_text_secondary)
        )
    }
}

@Composable
private fun DailyButtons() {
    val system = AppI18n.current.system
    Row(modifier = GlanceModifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        WidgetPillButton(
            text = system.widgetDailyPlay,
            icon = R.drawable.ic_media_play,
            background = R.drawable.widget_daily_btn_primary,
            contentColor = ColorProvider(R.color.widget_daily_accent),
            onClick = playDailyAction(),
            modifier = GlanceModifier.defaultWeight()
        )
        Spacer(GlanceModifier.width(8.dp))
        WidgetPillButton(
            text = system.widgetDailyHeart,
            icon = R.drawable.ic_heart_mode,
            background = R.drawable.widget_daily_btn_secondary,
            contentColor = ColorProvider(R.color.widget_daily_text_primary),
            onClick = heartModeAction(),
            modifier = GlanceModifier.defaultWeight()
        )
    }
}

private fun songLine(song: DailySongItem): String =
    if (song.artist.isBlank()) song.title else "${song.title} - ${song.artist}"
