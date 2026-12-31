package com.lin0721.linmusic.feature.music.ui

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.lin0721.linmusic.core.i18n.S
import com.lin0721.linmusic.core.ui.components.AntiFlickerCoverImage
import com.lin0721.linmusic.core.ui.components.MelodiaIconButton
import com.lin0721.linmusic.core.ui.icons.ArrowBack
import com.lin0721.linmusic.core.ui.icons.MelodiaIcons
import com.lin0721.linmusic.core.ui.icons.Shuffle
import com.lin0721.linmusic.core.ui.interaction.pressable
import com.lin0721.linmusic.core.ui.theme.MelodiaColors
import com.lin0721.linmusic.core.ui.theme.MelodiaPress
import com.lin0721.linmusic.core.ui.theme.MelodiaSpacing
import com.lin0721.linmusic.core.ui.theme.extractBaseColorFromUrl
import com.lin0721.linmusic.core.ui.theme.headerCoverBase
import com.lin0721.linmusic.core.ui.theme.smoothVerticalGradient
import com.lin0721.linmusic.core.ui.theme.themedShadow
import com.lin0721.linmusic.core.ui.theme.uiTween
import com.lin0721.linmusic.feature.home.ui.platform.PlatformCirclePlayButton
import com.lin0721.linmusic.feature.home.ui.platform.PlatformHomeDensity
import com.lin0721.linmusic.feature.home.ui.platform.rememberPlatformHomeDensity
import com.lin0721.linmusic.feature.home.ui.withCoverParam

private const val HERO_FADE_MS = 240
private val HeroPlayButtonSize = 48.dp

// 分类歌单页和场景详情页共用：顶栏，加一层取自封面的淡底
@Composable
internal fun CategoryDetailScaffold(
    title: String,
    coverUrl: String,
    onBack: () -> Unit,
    content: @Composable () -> Unit
) {
    val context = LocalContext.current
    // 换封面时从上一张的颜色过渡过去，不先回到默认色
    var coverColor by remember { mutableStateOf<Color?>(null) }
    LaunchedEffect(coverUrl) {
        if (coverUrl.isNotBlank()) coverColor = extractBaseColorFromUrl(context, coverUrl.withCoverParam("200y200"))
    }
    val heroColor by animateColorAsState(
        targetValue = coverColor?.let { headerCoverBase(it, 0.35f) } ?: MelodiaColors.PageFill,
        animationSpec = uiTween(500),
        label = "category_hero_color"
    )
    Box(modifier = Modifier.fillMaxSize().background(MelodiaColors.PageFill)) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(340.dp)
                .background(Brush.smoothVerticalGradient(from = heroColor, to = MelodiaColors.PageFill))
        )
        Column(modifier = Modifier.fillMaxSize().statusBarsPadding()) {
            Box(modifier = Modifier.fillMaxWidth().height(52.dp).padding(horizontal = MelodiaSpacing.xs)) {
                MelodiaIconButton(onClick = onBack, modifier = Modifier.align(Alignment.CenterStart)) {
                    Icon(
                        imageVector = MelodiaIcons.ArrowBack,
                        contentDescription = S.common.back,
                        tint = MelodiaColors.TextPrimary
                    )
                }
                Text(
                    text = title,
                    color = MelodiaColors.TextPrimary,
                    fontSize = 17.sp,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.align(Alignment.Center).padding(horizontal = 56.dp)
                )
            }
            content()
        }
    }
}

internal data class CategoryHero(
    val key: String,
    val coverUrl: String,
    val title: String,
    val subtitle: String
)

// 大封面头部；横屏平板标题更大，并带上随机键
@Composable
internal fun CategoryDetailHero(
    hero: CategoryHero,
    isPlaying: Boolean,
    onPlay: () -> Unit,
    onShuffle: () -> Unit,
    modifier: Modifier = Modifier,
    isLoading: Boolean = false,
    onOpen: (() -> Unit)? = null
) {
    val density = rememberPlatformHomeDensity()
    val wide = density == PlatformHomeDensity.ExpandedLandscape
    val coverSize = when (density) {
        PlatformHomeDensity.Compact, PlatformHomeDensity.ShortLandscape -> 148.dp
        PlatformHomeDensity.ExpandedPortrait -> 176.dp
        PlatformHomeDensity.ExpandedLandscape -> 200.dp
    }
    val openModifier = if (onOpen != null) Modifier.pressable(MelodiaPress.Card, onClick = onOpen) else Modifier
    val fade = uiTween<Float>(HERO_FADE_MS)
    AnimatedContent(
        targetState = hero,
        contentKey = { it.key },
        transitionSpec = { fadeIn(fade) togetherWith fadeOut(fade) },
        label = "category_hero",
        modifier = modifier.fillMaxWidth()
    ) { shown ->
        Row(horizontalArrangement = Arrangement.spacedBy(if (wide) 24.dp else 16.dp)) {
            AntiFlickerCoverImage(
                url = shown.coverUrl.withCoverParam("400y400"),
                modifier = openModifier
                    .size(coverSize)
                    .themedShadow(elevation = 8.dp, shape = RoundedCornerShape(8.dp), clip = false)
                    .clip(RoundedCornerShape(8.dp))
            )
            // 标题占两行时简介只留一行，免得挤到播放键
            var titleLines by remember(shown.title) { mutableIntStateOf(1) }
            Column(modifier = Modifier.weight(1f).height(coverSize)) {
                if (wide) Spacer(modifier = Modifier.weight(1f))
                Text(
                    text = shown.title,
                    color = MelodiaColors.TextPrimary,
                    fontSize = if (wide) 32.sp else 18.sp,
                    lineHeight = if (wide) 38.sp else 24.sp,
                    fontWeight = FontWeight.Bold,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                    onTextLayout = { titleLines = it.lineCount },
                    modifier = openModifier
                )
                if (shown.subtitle.isNotBlank()) {
                    Text(
                        text = shown.subtitle,
                        color = MelodiaColors.TextSecondary,
                        fontSize = 13.sp,
                        lineHeight = 18.sp,
                        maxLines = if (wide || titleLines > 1) 1 else 2,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.padding(top = 6.dp)
                    )
                }
                Spacer(modifier = if (wide) Modifier.height(MelodiaSpacing.md) else Modifier.weight(1f))
                Row(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
                    if (isLoading) {
                        Box(
                            modifier = Modifier.size(HeroPlayButtonSize).clip(CircleShape).background(MelodiaColors.Accent),
                            contentAlignment = Alignment.Center
                        ) {
                            CircularProgressIndicator(
                                color = MelodiaColors.OnAccent,
                                strokeWidth = 2.dp,
                                modifier = Modifier.size(20.dp)
                            )
                        }
                    } else {
                        PlatformCirclePlayButton(
                            isPlaying = isPlaying,
                            contentDescription = if (isPlaying) S.playlist.pauseDesc else S.playlist.playDesc,
                            onClick = onPlay,
                            size = HeroPlayButtonSize,
                            iconSize = 24.dp
                        )
                    }
                    if (wide) {
                        MelodiaIconButton(onClick = onShuffle) {
                            Icon(
                                imageVector = MelodiaIcons.Shuffle,
                                contentDescription = S.playlist.shufflePlay,
                                tint = MelodiaColors.TextPrimary,
                                modifier = Modifier.size(24.dp)
                            )
                        }
                    }
                }
                if (wide) Spacer(modifier = Modifier.weight(1f))
            }
        }
    }
}

@Composable
internal fun LoadingMoreIndicator() {
    Box(modifier = Modifier.fillMaxWidth().padding(MelodiaSpacing.md), contentAlignment = Alignment.Center) {
        CircularProgressIndicator(
            color = MelodiaColors.Accent,
            strokeWidth = 2.dp,
            modifier = Modifier.size(24.dp)
        )
    }
}
