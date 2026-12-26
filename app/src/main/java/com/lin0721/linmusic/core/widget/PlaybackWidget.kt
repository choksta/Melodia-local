package com.lin0721.linmusic.core.widget

import android.content.Context
import android.graphics.Bitmap
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import androidx.datastore.preferences.core.Preferences
import androidx.glance.GlanceId
import androidx.glance.GlanceModifier
import androidx.glance.LocalContext
import androidx.glance.LocalSize
import androidx.glance.appwidget.GlanceAppWidget
import androidx.glance.appwidget.LinearProgressIndicator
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
import androidx.glance.layout.width
import androidx.glance.unit.ColorProvider
import com.lin0721.linmusic.R
import com.lin0721.linmusic.core.i18n.AppI18n
import org.koin.core.component.KoinComponent
import org.koin.core.component.inject

private val SmallSize = DpSize(110.dp, 40.dp)
private val MediumSize = DpSize(250.dp, 40.dp)
private val PreviewSize = DpSize(250.dp, 72.dp)
private val LargeSize = DpSize(250.dp, 110.dp)
private const val PLAYBACK_WATERMARK_ALPHA = 0.16f

class PlaybackWidget : GlanceAppWidget(), KoinComponent {

    private val coordinator: WidgetUpdateCoordinator by inject()
    private val covers: WidgetCoverStore by inject()

    override val sizeMode = SizeMode.Responsive(setOf(SmallSize, MediumSize, LargeSize))
    override val previewSizeMode = SizeMode.Responsive(setOf(PreviewSize))

    override suspend fun provideGlance(context: Context, id: GlanceId) {
        val initial = coordinator.seedPlayback(context, id)
        provideContent {
            val snapshot = currentState<Preferences>().snapshot<PlaybackSnapshot>() ?: initial
            PlaybackContent(snapshot, covers.bitmap(snapshot.coverPath))
        }
    }

    override suspend fun providePreview(context: Context, widgetCategory: Int) {
        val snapshot = coordinator.previewPlayback()
        provideContent { PlaybackContent(snapshot, covers.bitmap(snapshot.coverPath)) }
    }
}

class PlaybackWidgetReceiver : CoordinatedWidgetReceiver() {
    override val glanceAppWidget: GlanceAppWidget = PlaybackWidget()
}

@Composable
private fun PlaybackContent(snapshot: PlaybackSnapshot, cover: Bitmap?) {
    val size = LocalSize.current
    WidgetSurface(
        tone = snapshot.tone,
        onClick = openAppAction(LocalContext.current, snapshot.hasTrack),
        watermark = cover,
        watermarkKey = snapshot.coverPath,
        watermarkAlpha = PLAYBACK_WATERMARK_ALPHA
    ) {
        when {
            size.height >= LargeSize.height -> LargePlayback(snapshot, cover)
            size.width >= MediumSize.width -> MediumPlayback(snapshot, cover)
            else -> SmallPlayback(snapshot, cover)
        }
    }
}

@Composable
private fun SmallPlayback(snapshot: PlaybackSnapshot, cover: Bitmap?) {
    Row(modifier = GlanceModifier.fillMaxSize(), verticalAlignment = Alignment.CenterVertically) {
        WidgetCover(cover, 42.dp)
        Spacer(GlanceModifier.defaultWeight())
        PlayPauseButton(snapshot.isPlaying, snapshot.tone, 36.dp)
    }
}

@Composable
private fun MediumPlayback(snapshot: PlaybackSnapshot, cover: Bitmap?) {
    Row(modifier = GlanceModifier.fillMaxSize(), verticalAlignment = Alignment.CenterVertically) {
        WidgetCover(cover, 44.dp)
        Spacer(GlanceModifier.width(10.dp))
        Column(modifier = GlanceModifier.defaultWeight()) { TrackTexts(snapshot) }
        Spacer(GlanceModifier.width(4.dp))
        PreviousButton(30.dp)
        Spacer(GlanceModifier.width(4.dp))
        PlayPauseButton(snapshot.isPlaying, snapshot.tone, 34.dp)
        Spacer(GlanceModifier.width(4.dp))
        NextButton(30.dp)
    }
}

@Composable
private fun LargePlayback(snapshot: PlaybackSnapshot, cover: Bitmap?) {
    Column(modifier = GlanceModifier.fillMaxSize()) {
        Row(modifier = GlanceModifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            WidgetCover(cover, 52.dp)
            Spacer(GlanceModifier.width(10.dp))
            Column(modifier = GlanceModifier.defaultWeight()) { TrackTexts(snapshot) }
            Spacer(GlanceModifier.width(4.dp))
            WidgetIconButton(
                icon = if (snapshot.liked) R.drawable.ic_favorite else R.drawable.ic_favorite_border,
                description = if (snapshot.liked) AppI18n.current.system.widgetUnlikeDesc else AppI18n.current.system.widgetLikeDesc,
                onClick = toggleLikeAction(),
                size = 32.dp,
                tint = if (snapshot.liked) Color(snapshot.tone.highlight) else WidgetColors.Primary
            )
        }
        Spacer(GlanceModifier.defaultWeight())
        LinearProgressIndicator(
            progress = progressOf(snapshot),
            modifier = GlanceModifier.fillMaxWidth().height(3.dp),
            color = ColorProvider(WidgetColors.Primary),
            backgroundColor = ColorProvider(WidgetColors.Track)
        )
        Spacer(GlanceModifier.height(10.dp))
        Row(
            modifier = GlanceModifier.fillMaxWidth(),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalAlignment = Alignment.CenterVertically
        ) {
            PreviousButton(32.dp)
            Spacer(GlanceModifier.width(18.dp))
            PlayPauseButton(snapshot.isPlaying, snapshot.tone, 36.dp)
            Spacer(GlanceModifier.width(18.dp))
            NextButton(32.dp)
        }
    }
}

@Composable
private fun TrackTexts(snapshot: PlaybackSnapshot) {
    val system = AppI18n.current.system
    WidgetText(snapshot.title.ifBlank { system.widgetNotPlaying }, size = 14, bold = true)
    WidgetText(
        if (snapshot.hasTrack) snapshot.artist else system.widgetTapToOpen,
        size = 12,
        color = WidgetColors.Secondary
    )
}

private fun progressOf(snapshot: PlaybackSnapshot): Float {
    if (snapshot.durationMs <= 0L) return 0f
    return (snapshot.positionMs.toFloat() / snapshot.durationMs).coerceIn(0f, 1f)
}
