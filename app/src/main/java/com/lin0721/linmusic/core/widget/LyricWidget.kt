package com.lin0721.linmusic.core.widget

import android.content.Context
import android.graphics.Bitmap
import androidx.compose.runtime.Composable
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import androidx.datastore.preferences.core.Preferences
import androidx.glance.GlanceId
import androidx.glance.GlanceModifier
import androidx.glance.LocalContext
import androidx.glance.LocalSize
import androidx.glance.appwidget.GlanceAppWidget
import androidx.glance.appwidget.SizeMode
import androidx.glance.appwidget.provideContent
import androidx.glance.background
import androidx.glance.currentState
import androidx.glance.layout.Alignment
import androidx.glance.layout.Box
import androidx.glance.layout.Column
import androidx.glance.layout.Row
import androidx.glance.layout.Spacer
import androidx.glance.layout.fillMaxSize
import androidx.glance.layout.fillMaxWidth
import androidx.glance.layout.height
import androidx.glance.layout.padding
import androidx.glance.layout.width
import androidx.glance.unit.ColorProvider
import com.lin0721.linmusic.core.i18n.AppI18n
import org.koin.core.component.KoinComponent
import org.koin.core.component.inject

private val SmallSize = DpSize(250.dp, 40.dp)
private val MediumSize = DpSize(250.dp, 110.dp)
private val LargeSize = DpSize(250.dp, 180.dp)
private const val LYRIC_WATERMARK_ALPHA = 0.24f

class LyricWidget : GlanceAppWidget(), KoinComponent {

    private val coordinator: WidgetUpdateCoordinator by inject()
    private val covers: WidgetCoverStore by inject()

    override val sizeMode = SizeMode.Responsive(setOf(SmallSize, MediumSize, LargeSize))
    override val previewSizeMode = SizeMode.Responsive(setOf(MediumSize))

    override suspend fun provideGlance(context: Context, id: GlanceId) {
        val initial = coordinator.seedLyric(context, id)
        provideContent {
            val snapshot = currentState<Preferences>().snapshot<LyricSnapshot>() ?: initial
            LyricContent(snapshot, covers.bitmap(snapshot.coverPath))
        }
    }

    override suspend fun providePreview(context: Context, widgetCategory: Int) {
        val snapshot = coordinator.previewLyric()
        provideContent { LyricContent(snapshot, covers.bitmap(snapshot.coverPath)) }
    }
}

class LyricWidgetReceiver : CoordinatedWidgetReceiver() {
    override val glanceAppWidget: GlanceAppWidget = LyricWidget()
}

@Composable
private fun LyricContent(snapshot: LyricSnapshot, cover: Bitmap?) {
    val size = LocalSize.current
    WidgetSurface(
        tone = snapshot.tone,
        onClick = openAppAction(LocalContext.current, snapshot.hasTrack),
        watermark = cover,
        watermarkKey = snapshot.coverPath,
        watermarkAlpha = LYRIC_WATERMARK_ALPHA
    ) {
        when {
            size.height >= LargeSize.height -> LargeLyric(snapshot, cover)
            size.height >= MediumSize.height -> MediumLyric(snapshot, cover)
            else -> SmallLyric(snapshot, cover)
        }
    }
}

@Composable
private fun SmallLyric(snapshot: LyricSnapshot, cover: Bitmap?) {
    Row(modifier = GlanceModifier.fillMaxSize(), verticalAlignment = Alignment.CenterVertically) {
        WidgetCover(cover, 38.dp)
        Spacer(GlanceModifier.width(10.dp))
        Column(modifier = GlanceModifier.defaultWeight()) {
            WidgetText(currentLine(snapshot), GlanceModifier.fillMaxWidth(), size = 13, bold = true, maxLines = 1)
            WidgetText(songLineDot(snapshot), GlanceModifier.fillMaxWidth(), size = 11, color = WidgetColors.Secondary)
        }
        Spacer(GlanceModifier.width(8.dp))
        PlayPauseButton(snapshot.isPlaying, snapshot.tone, 34.dp)
    }
}

@Composable
private fun MediumLyric(snapshot: LyricSnapshot, cover: Bitmap?) {
    Box(modifier = GlanceModifier.fillMaxSize()) {
        Column(modifier = GlanceModifier.fillMaxSize()) {
            Column(modifier = GlanceModifier.fillMaxWidth().padding(end = 30.dp)) {
                WidgetText(currentLine(snapshot), GlanceModifier.fillMaxWidth(), size = 15, bold = true, maxLines = 2)
                if (snapshot.next.isNotBlank()) {
                    Spacer(GlanceModifier.height(4.dp))
                    WidgetText(snapshot.next, GlanceModifier.fillMaxWidth(), size = 13, color = WidgetColors.Secondary)
                }
            }
            Spacer(GlanceModifier.defaultWeight())
            Box(
                modifier = GlanceModifier.fillMaxWidth().height(1.dp).background(ColorProvider(WidgetColors.Divider))
            ) {}
            Spacer(GlanceModifier.height(8.dp))
            Row(modifier = GlanceModifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                WidgetCover(cover, 24.dp)
                Spacer(GlanceModifier.width(8.dp))
                WidgetText(songLineDash(snapshot), GlanceModifier.defaultWeight(), size = 12, color = WidgetColors.Secondary)
            }
        }
        Box(modifier = GlanceModifier.fillMaxSize(), contentAlignment = Alignment.TopEnd) {
            WidgetBrandBadge()
        }
    }
}

@Composable
private fun LargeLyric(snapshot: LyricSnapshot, cover: Bitmap?) {
    Box(modifier = GlanceModifier.fillMaxSize()) {
        Column(modifier = GlanceModifier.fillMaxSize()) {
            Column(modifier = GlanceModifier.fillMaxWidth().padding(end = 30.dp)) {
                if (snapshot.previous.isNotBlank()) {
                    WidgetText(snapshot.previous, GlanceModifier.fillMaxWidth(), size = 12, color = WidgetColors.Faint)
                    Spacer(GlanceModifier.height(4.dp))
                }
                WidgetText(currentLine(snapshot), GlanceModifier.fillMaxWidth(), size = 17, bold = true, maxLines = 2)
                if (snapshot.next.isNotBlank()) {
                    Spacer(GlanceModifier.height(4.dp))
                    WidgetText(snapshot.next, GlanceModifier.fillMaxWidth(), size = 13, color = WidgetColors.Secondary)
                }
                if (snapshot.afterNext.isNotBlank()) {
                    Spacer(GlanceModifier.height(4.dp))
                    WidgetText(snapshot.afterNext, GlanceModifier.fillMaxWidth(), size = 12, color = WidgetColors.Faint)
                }
            }
            Spacer(GlanceModifier.defaultWeight())
            Box(
                modifier = GlanceModifier.fillMaxWidth().height(1.dp).background(ColorProvider(WidgetColors.Divider))
            ) {}
            Spacer(GlanceModifier.height(8.dp))
            Row(modifier = GlanceModifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                WidgetCover(cover, 28.dp)
                Spacer(GlanceModifier.width(8.dp))
                WidgetText(songLineDash(snapshot), GlanceModifier.defaultWeight(), size = 12, color = WidgetColors.Secondary)
            }
        }
        Box(modifier = GlanceModifier.fillMaxSize(), contentAlignment = Alignment.TopEnd) {
            WidgetBrandBadge()
        }
    }
}

private fun currentLine(snapshot: LyricSnapshot): String = snapshot.current.ifBlank { AppI18n.current.system.widgetNotPlaying }

private fun songLineDot(snapshot: LyricSnapshot): String = when {
    !snapshot.hasTrack -> AppI18n.current.common.appName
    snapshot.artist.isBlank() -> snapshot.title
    else -> "${snapshot.title} · ${snapshot.artist}"
}

private fun songLineDash(snapshot: LyricSnapshot): String = when {
    !snapshot.hasTrack -> AppI18n.current.common.appName
    snapshot.artist.isBlank() -> snapshot.title
    else -> "${snapshot.title} - ${snapshot.artist}"
}
