package com.lin0721.linmusic.desktop.ui.home

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.input.pointer.PointerIcon
import androidx.compose.ui.input.pointer.pointerHoverIcon
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.lin0721.linmusic.core.i18n.S
import com.lin0721.linmusic.core.ui.icons.MelodiaIcons
import com.lin0721.linmusic.core.ui.icons.Shuffle
import com.lin0721.linmusic.desktop.ui.components.Cover
import com.lin0721.linmusic.desktop.ui.components.uiTween
import com.lin0721.linmusic.desktop.ui.playlist.ActionIcon
import com.lin0721.linmusic.desktop.ui.playlist.PlayCircleButton
import com.lin0721.linmusic.desktop.ui.profile.rememberHeroColor
import com.lin0721.linmusic.desktop.ui.theme.DesktopColors

private const val HERO_FADE_MS = 220
private val HeroPlayButtonSize = 48.dp

internal data class FeaturedHero(
    val key: String,
    val coverUrl: String,
    val overline: String,
    val title: String,
    val subtitle: String
)

// 分类歌单页与场景详情页共用的大封面头部
@Composable
internal fun FeaturedDetailHero(
    hero: FeaturedHero,
    isPlaying: Boolean,
    isLoading: Boolean,
    onPlay: () -> Unit,
    onShuffle: () -> Unit,
    onOpen: (() -> Unit)? = null
) {
    // 换歌单时底色从上一张平滑过渡，不回到默认色
    val heroColor by rememberHeroColor(Unit, hero.coverUrl)
    val fade = uiTween<Float>(HERO_FADE_MS)
    AnimatedContent(
        targetState = hero,
        contentKey = { it.key },
        transitionSpec = { fadeIn(fade) togetherWith fadeOut(fade) },
        label = "featuredDetailHero",
        modifier = Modifier.fillMaxWidth()
            .background(Brush.verticalGradient(listOf(heroColor, DesktopColors.PageFill)))
            .padding(24.dp)
    ) { shown ->
        val openModifier = if (onOpen != null) {
            Modifier.pointerHoverIcon(PointerIcon.Hand).clickable(onClick = onOpen)
        } else {
            Modifier
        }
        Row(verticalAlignment = Alignment.Bottom, horizontalArrangement = Arrangement.spacedBy(24.dp)) {
            Cover(shown.coverUrl, 200.dp, openModifier, shape = RoundedCornerShape(8.dp))
            Column(Modifier.weight(1f)) {
                Text(
                    shown.overline,
                    color = DesktopColors.TextPrimary,
                    fontSize = 13.sp,
                    fontWeight = FontWeight.Bold,
                    maxLines = 1
                )
                Text(
                    shown.title,
                    color = DesktopColors.TextPrimary,
                    fontSize = 36.sp,
                    lineHeight = 42.sp,
                    fontWeight = FontWeight.Bold,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                    modifier = openModifier.padding(top = 6.dp)
                )
                if (shown.subtitle.isNotBlank()) {
                    Text(
                        shown.subtitle,
                        color = DesktopColors.TextGray,
                        fontSize = 13.sp,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.padding(top = 8.dp)
                    )
                }
                Row(
                    Modifier.padding(top = 16.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    if (isLoading) {
                        Box(
                            Modifier.size(HeroPlayButtonSize).clip(CircleShape).background(DesktopColors.Accent),
                            contentAlignment = Alignment.Center
                        ) {
                            CircularProgressIndicator(
                                color = DesktopColors.OnAccent,
                                modifier = Modifier.size(22.dp),
                                strokeWidth = 2.dp
                            )
                        }
                    } else {
                        PlayCircleButton(HeroPlayButtonSize, 24.dp, isPlaying, onPlay)
                    }
                    ActionIcon(MelodiaIcons.Shuffle, S.player.core.shuffleDesc, iconSize = 24.dp, onClick = onShuffle)
                }
            }
        }
    }
}
