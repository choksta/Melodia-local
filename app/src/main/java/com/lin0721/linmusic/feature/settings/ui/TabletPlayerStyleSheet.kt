package com.lin0721.linmusic.feature.settings.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Paint
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.lin0721.linmusic.core.i18n.S
import com.lin0721.linmusic.core.i18n.strings.SettingsStrings
import com.lin0721.linmusic.core.preferences.TabletLandscapeStyle
import com.lin0721.linmusic.core.preferences.TabletPortraitStyle
import com.lin0721.linmusic.core.ui.components.MelodiaDragHandle
import com.lin0721.linmusic.core.ui.theme.BottomSheetShape
import com.lin0721.linmusic.core.ui.theme.MelodiaColors
import com.lin0721.linmusic.core.ui.theme.MelodiaSpacing

private val ThumbnailShape = RoundedCornerShape(12.dp)
private val ThumbnailGap = 14.dp
private const val PORTRAIT_THUMBNAIL_WIDTH_FRACTION = 0.72f

internal fun TabletLandscapeStyle.localizedLabel(strings: SettingsStrings): String = when (this) {
    TabletLandscapeStyle.COVER -> strings.playerStyleCover
    TabletLandscapeStyle.SLEEVE -> strings.playerStyleSleeve
    TabletLandscapeStyle.LYRICS -> strings.playerStyleLyrics
}

internal fun TabletPortraitStyle.localizedLabel(strings: SettingsStrings): String = when (this) {
    TabletPortraitStyle.COVER -> strings.playerStyleCover
    TabletPortraitStyle.FADE -> strings.playerStyleFade
    TabletPortraitStyle.LYRICS -> strings.playerStyleLyrics
}

// 平板播放页样式选择面板：点击即保存，不自动关闭以便同时调整横竖屏
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun TabletPlayerStyleSheet(
    landscapeStyle: TabletLandscapeStyle,
    portraitStyle: TabletPortraitStyle,
    onSelectLandscape: (TabletLandscapeStyle) -> Unit,
    onSelectPortrait: (TabletPortraitStyle) -> Unit,
    onDismiss: () -> Unit
) {
    val settingsStrings = S.settings
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        containerColor = MaterialTheme.colorScheme.background,
        shape = BottomSheetShape,
        dragHandle = { MelodiaDragHandle() }
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .navigationBarsPadding()
                .padding(start = MelodiaSpacing.lg, end = MelodiaSpacing.lg, bottom = MelodiaSpacing.lg)
        ) {
            Text(
                text = settingsStrings.playerStyleTitle,
                color = MaterialTheme.colorScheme.onSurface,
                fontSize = 20.sp,
                fontWeight = FontWeight.ExtraBold
            )

            Spacer(modifier = Modifier.height(18.dp))
            StyleGroupHeader(settingsStrings.playerStyleLandscapeLabel)
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .selectableGroup(),
                horizontalArrangement = Arrangement.spacedBy(ThumbnailGap)
            ) {
                TabletLandscapeStyle.entries.forEach { style ->
                    StyleOptionItem(
                        label = style.localizedLabel(settingsStrings),
                        selected = landscapeStyle == style,
                        onClick = { onSelectLandscape(style) },
                        modifier = Modifier.weight(1f),
                        thumbnailModifier = Modifier
                            .fillMaxWidth()
                            .aspectRatio(16f / 10f)
                    ) { palette ->
                        drawLandscapeThumbnail(style, palette)
                    }
                }
            }

            Spacer(modifier = Modifier.height(18.dp))
            StyleGroupHeader(settingsStrings.playerStylePortraitLabel)
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .selectableGroup(),
                horizontalArrangement = Arrangement.spacedBy(ThumbnailGap)
            ) {
                TabletPortraitStyle.entries.forEach { style ->
                    StyleOptionItem(
                        label = style.localizedLabel(settingsStrings),
                        selected = portraitStyle == style,
                        onClick = { onSelectPortrait(style) },
                        modifier = Modifier.weight(1f),
                        thumbnailModifier = Modifier
                            .fillMaxWidth(PORTRAIT_THUMBNAIL_WIDTH_FRACTION)
                            .aspectRatio(10f / 16f)
                    ) { palette ->
                        drawPortraitThumbnail(style, palette)
                    }
                }
            }
        }
    }
}

@Composable
private fun StyleGroupHeader(text: String) {
    Text(
        text = text,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        fontSize = 14.sp,
        fontWeight = FontWeight.SemiBold,
        modifier = Modifier.padding(bottom = 12.dp)
    )
}

private data class ThumbnailPalette(
    val cover: Color,
    val line: Color,
    val highlight: Color,
    val playDot: Color
)

@Composable
private fun StyleOptionItem(
    label: String,
    selected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    thumbnailModifier: Modifier,
    drawContent: DrawScope.(ThumbnailPalette) -> Unit
) {
    val borderColor = if (selected) MaterialTheme.colorScheme.primary else Color.Transparent
    val palette = ThumbnailPalette(
        cover = MelodiaColors.TextSecondary.copy(alpha = 0.55f),
        line = MelodiaColors.TextPrimary.copy(alpha = 0.35f),
        highlight = MelodiaColors.TextPrimary.copy(alpha = 0.85f),
        playDot = MelodiaColors.TextPrimary
    )
    Column(
        modifier = modifier
            .clip(ThumbnailShape)
            .selectable(
                selected = selected,
                onClick = onClick,
                role = Role.RadioButton
            ),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Canvas(
            modifier = thumbnailModifier
                .clip(ThumbnailShape)
                .background(MelodiaColors.Surface)
                .border(width = 2.dp, color = borderColor, shape = ThumbnailShape)
        ) {
            drawContent(palette)
        }
        Spacer(modifier = Modifier.height(9.dp))
        Text(
            text = label,
            color = if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface,
            fontSize = 14.sp,
            fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
            textAlign = TextAlign.Center
        )
    }
}

private fun DrawScope.drawLandscapeThumbnail(style: TabletLandscapeStyle, p: ThumbnailPalette) {
    when (style) {
        TabletLandscapeStyle.COVER -> {
            drawFadingCover(wPct = 52f, hPct = 82f, color = p.cover, fadeRight = true)
            drawBar(5f, 68f, 20f, 4f, p.highlight)
            drawBar(5f, 79f, 38f, 1.6f, p.line)
            drawPlayDot(21f, 85f, 6f, p.playDot)
            drawBar(57f, 24f, 24f, 4f, p.line)
            drawBar(57f, 38f, 33f, 5f, p.highlight)
            drawBar(57f, 53f, 26f, 4f, p.line)
            drawBar(57f, 66f, 20f, 4f, p.line)
        }
        TabletLandscapeStyle.SLEEVE -> {
            drawCoverCard(6f, 12f, 38f, 61f, p.cover)
            drawBar(52f, 18f, 24f, 4f, p.line)
            drawBar(52f, 31f, 36f, 5f, p.highlight)
            drawBar(52f, 45f, 28f, 4f, p.line)
            drawBar(52f, 58f, 20f, 4f, p.line)
            drawBar(6f, 80f, 88f, 1.6f, p.line)
            drawBar(6f, 87f, 16f, 4f, p.highlight)
            drawPlayDot(47f, 85f, 6f, p.playDot)
        }
        TabletLandscapeStyle.LYRICS -> {
            drawBar(6f, 20f, 40f, 6f, p.line)
            drawBar(6f, 36f, 56f, 8f, p.highlight)
            drawBar(6f, 54f, 44f, 6f, p.line)
            drawBar(6f, 70f, 34f, 6f, p.line)
            drawCoverCard(74f, 14f, 21f, 34f, p.cover)
            drawBar(74f, 54f, 12f, 4f, p.highlight)
            drawBar(74f, 66f, 21f, 1.6f, p.line)
            drawPlayDot(81f, 75f, 7f, p.playDot)
        }
    }
}

private fun DrawScope.drawPortraitThumbnail(style: TabletPortraitStyle, p: ThumbnailPalette) {
    when (style) {
        TabletPortraitStyle.COVER -> {
            drawFadingCover(wPct = 100f, hPct = 62f, color = p.cover, fadeRight = false)
            drawBar(8f, 60f, 34f, 3f, p.highlight)
            drawBar(8f, 67f, 50f, 2f, p.line)
            drawBar(8f, 72f, 40f, 2f, p.line)
            drawBar(8f, 80f, 84f, 1f, p.line)
            drawPlayDot(42f, 85f, 16f, p.playDot)
        }
        TabletPortraitStyle.FADE -> {
            drawFadingCover(wPct = 100f, hPct = 42f, color = p.cover, fadeRight = false)
            drawBar(8f, 36f, 34f, 3f, p.highlight)
            drawBar(8f, 46f, 44f, 2.4f, p.line)
            drawBar(8f, 52f, 62f, 3f, p.highlight)
            drawBar(8f, 59f, 50f, 2.4f, p.line)
            drawBar(8f, 65f, 40f, 2.4f, p.line)
            drawBar(8f, 78f, 84f, 1f, p.line)
            drawPlayDot(42f, 83f, 16f, p.playDot)
        }
        TabletPortraitStyle.LYRICS -> {
            drawCoverCard(8f, 8f, 32f, 20f, p.cover)
            drawBar(46f, 20f, 26f, 3f, p.highlight)
            drawBar(8f, 36f, 54f, 3f, p.line)
            drawBar(8f, 43f, 74f, 4f, p.highlight)
            drawBar(8f, 52f, 60f, 3f, p.line)
            drawBar(8f, 60f, 46f, 3f, p.line)
            drawBar(8f, 78f, 84f, 1f, p.line)
            drawPlayDot(42f, 83f, 16f, p.playDot)
        }
    }
}

// 用独立离屏层做 DstIn 渐隐，避免透明渐变影响缩略图底色
private fun DrawScope.drawFadingCover(wPct: Float, hPct: Float, color: Color, fadeRight: Boolean) {
    val coverSize = Size(size.width * wPct / 100f, size.height * hPct / 100f)
    drawIntoCanvas { canvas ->
        canvas.saveLayer(Rect(Offset.Zero, coverSize), Paint())
        drawRect(color = color, topLeft = Offset.Zero, size = coverSize)
        drawRect(
            brush = Brush.verticalGradient(
                0.45f to Color.Black,
                1f to Color.Transparent,
                startY = 0f,
                endY = coverSize.height
            ),
            topLeft = Offset.Zero,
            size = coverSize,
            blendMode = BlendMode.DstIn
        )
        if (fadeRight) {
            drawRect(
                brush = Brush.horizontalGradient(
                    0.60f to Color.Black,
                    1f to Color.Transparent,
                    startX = 0f,
                    endX = coverSize.width
                ),
                topLeft = Offset.Zero,
                size = coverSize,
                blendMode = BlendMode.DstIn
            )
        }
        canvas.restore()
    }
}

private fun DrawScope.drawCoverCard(
    lPct: Float,
    tPct: Float,
    wPct: Float,
    hPct: Float,
    color: Color
) {
    val r = 4.dp.toPx()
    drawRoundRect(
        color = color,
        topLeft = Offset(size.width * lPct / 100f, size.height * tPct / 100f),
        size = Size(size.width * wPct / 100f, size.height * hPct / 100f),
        cornerRadius = CornerRadius(r, r)
    )
}

private fun DrawScope.drawBar(lPct: Float, tPct: Float, wPct: Float, hPct: Float, color: Color) {
    val r = 2.dp.toPx()
    drawRoundRect(
        color = color,
        topLeft = Offset(size.width * lPct / 100f, size.height * tPct / 100f),
        size = Size(size.width * wPct / 100f, size.height * hPct / 100f),
        cornerRadius = CornerRadius(r, r)
    )
}

private fun DrawScope.drawPlayDot(lPct: Float, tPct: Float, wPct: Float, color: Color) {
    val diameter = size.width * wPct / 100f
    val radius = diameter / 2f
    drawCircle(
        color = color,
        radius = radius,
        center = Offset(size.width * lPct / 100f + radius, size.height * tPct / 100f + radius)
    )
}
