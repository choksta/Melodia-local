package com.lin0721.linmusic.feature.music.ui

import androidx.compose.animation.core.Animatable
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil3.compose.SubcomposeAsyncImage
import com.lin0721.linmusic.core.i18n.S
import com.lin0721.linmusic.core.ui.components.CoverPlaceholder
import com.lin0721.linmusic.core.ui.icons.MelodiaIcons
import com.lin0721.linmusic.core.ui.icons.Play
import com.lin0721.linmusic.core.ui.interaction.pressable
import com.lin0721.linmusic.core.ui.theme.MelodiaPress
import com.lin0721.linmusic.core.ui.theme.MelodiaSpacing
import com.lin0721.linmusic.core.ui.theme.uiTween
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

private const val ENTRANCE_DURATION_MS = 220
private const val ENTRANCE_STAGGER_MS = 24L
private const val ENTRANCE_MAX_STAGGER_INDEX = 8

// 仅在首次入场时错峰渐显，滚动回看或分页追加不再重播
@Composable
internal fun rememberFirstAppearModifier(
    key: Any,
    index: Int,
    animatedKeys: MutableSet<Any>,
    initialBatchLimit: Int,
    offsetPx: Float = 18f
): Modifier {
    val shouldAnimate = remember(key) {
        key !in animatedKeys && index < initialBatchLimit
    }
    if (!shouldAnimate) return Modifier

    val alpha = remember(key) { Animatable(0f) }
    val translateY = remember(key) { Animatable(offsetPx) }
    val alphaSpec = uiTween<Float>(ENTRANCE_DURATION_MS)
    val slideSpec = uiTween<Float>(ENTRANCE_DURATION_MS)

    LaunchedEffect(key) {
        animatedKeys.add(key)
        val delayMs = (index.coerceAtMost(ENTRANCE_MAX_STAGGER_INDEX)) * ENTRANCE_STAGGER_MS
        if (delayMs > 0L) delay(delayMs)
        launch { alpha.animateTo(1f, alphaSpec) }
        launch { translateY.animateTo(0f, slideSpec) }
    }

    return Modifier.graphicsLayer {
        this.alpha = alpha.value
        this.translationY = translateY.value
    }
}

// 平台「音乐」页的封面卡片
@Composable
internal fun PlatformCoverCard(
    coverUrl: String,
    title: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    details: @Composable ColumnScope.() -> Unit
) {
    Column(modifier = modifier.pressable(MelodiaPress.Card, onClick = onClick)) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .aspectRatio(1f)
                .clip(RoundedCornerShape(8.dp))
                .background(MaterialTheme.colorScheme.surfaceVariant)
        ) {
            if (coverUrl.isNotBlank()) {
                SubcomposeAsyncImage(
                    model = coverUrl,
                    contentDescription = title,
                    contentScale = ContentScale.Crop,
                    loading = { CoverPlaceholder() },
                    error = { CoverPlaceholder() },
                    modifier = Modifier.fillMaxSize()
                )
            } else {
                CoverPlaceholder()
            }
        }
        Spacer(Modifier.height(MelodiaSpacing.xs))
        Text(
            text = title,
            color = MaterialTheme.colorScheme.onSurface,
            fontSize = 14.sp,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis
        )
        details()
    }
}

@Composable
internal fun PlayCount(playCount: Long) {
    Spacer(Modifier.height(2.dp))
    Row(verticalAlignment = Alignment.CenterVertically) {
        Icon(
            MelodiaIcons.Play,
            contentDescription = null,
            tint = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.size(12.dp)
        )
        Text(
            text = S.search.formatCompactCount(playCount),
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            style = TextStyle(fontSize = 12.sp, fontFeatureSettings = "tnum"),
            maxLines = 1
        )
    }
}
