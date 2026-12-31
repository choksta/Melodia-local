package com.lin0721.linmusic.feature.player.ui

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.basicMarquee
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.lin0721.linmusic.core.i18n.S
import com.lin0721.linmusic.core.player.PersonalFmMode
import com.lin0721.linmusic.core.ui.components.LocalShowSongTranslation
import com.lin0721.linmusic.core.ui.components.MelodiaIconButton
import com.lin0721.linmusic.core.ui.components.CollectToggleIcon
import com.lin0721.linmusic.core.ui.components.PersonalFmModeOrb
import com.lin0721.linmusic.core.ui.interaction.copyOnLongClick
import com.lin0721.linmusic.core.ui.interaction.pressable
import com.lin0721.linmusic.core.ui.theme.InfoCardRadius
import com.lin0721.linmusic.core.ui.theme.LocalUiMotion
import com.lin0721.linmusic.core.ui.theme.MelodiaColors
import com.lin0721.linmusic.core.ui.theme.MelodiaPress
import com.lin0721.linmusic.core.ui.theme.MelodiaSpacing
import com.lin0721.linmusic.feature.podcast.ui.PodcastPlayerState
import com.lin0721.linmusic.core.ui.icons.MelodiaIcons
import com.lin0721.linmusic.core.ui.icons.Favorite
import com.lin0721.linmusic.core.ui.icons.FavoriteFilled
import com.lin0721.linmusic.core.ui.icons.ChevronDown

// 歌名/歌手切歌过渡：进比出略长，新内容落定感更稳；两者叠在一起就是 220ms 的交叉
private const val SongInfoTextEnterMs = 220
private const val SongInfoTextExitMs = 160
// 作品名、译名随歌手字号缩放
private const val WORK_TEXT_SCALE = 13f / 15f

// 切歌过渡的整组文字快照：歌名、歌手、译名、作品名一起换，保证绝对同步
private data class SongInfoTextState(
    val title: String,
    val artist: String,
    val workName: String?,
    val translatedName: String?,
    val copyTitle: String
)

// 私人FM 模式胶囊入口：左侧展示当前模式极光圆点，点击打开模式选择弹层
@Composable
fun PersonalFmModePill(
    mode: PersonalFmMode,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val coreStrings = S.player.core
    val queueStrings = S.player.queue
    val pillBackground = MelodiaColors.TextPrimary.copy(
        alpha = if (MelodiaColors.IsDark) 0.12f else 0.08f
    )
    Row(
        modifier = modifier
            .pressable(MelodiaPress.Pill, shape = CircleShape) { onClick() }
            .clip(CircleShape)
            .background(pillBackground)
            .padding(start = 5.dp, end = 10.dp, top = 4.dp, bottom = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        PersonalFmModeOrb(mode = mode)
        Text(
            text = coreStrings.fmModeChipLabel(queueStrings.fmModeName(mode)),
            color = MelodiaColors.TextPrimary,
            fontSize = 11.5.sp,
            fontWeight = FontWeight.Bold,
            maxLines = 1
        )
        Icon(
            imageVector = MelodiaIcons.ChevronDown,
            contentDescription = coreStrings.switchFmModeDesc,
            tint = MelodiaColors.TextPrimary.copy(alpha = 0.75f),
            modifier = Modifier.size(14.dp)
        )
    }
}

// 封面下方的歌名歌手行，右侧带收藏按钮；私人FM 上下文时在歌名上方展示模式胶囊
// 封面下方的歌名歌手行，右侧带收藏按钮
@Composable
fun SongInfo(
    title: String,
    artist: String,
    isLiked: Boolean,
    onToggleLike: () -> Unit,
    onArtistClick: (() -> Unit)? = null,
    onAlbumClick: (() -> Unit)? = null,
    // 播客节目：♡ 直接订阅所属电台
    podcast: PodcastPlayerState = PodcastPlayerState(),
    onToggleSubscribe: () -> Unit = {},
    isPersonalFm: Boolean = false,
    personalFmMode: PersonalFmMode = PersonalFmMode.DEFAULT,
    onPersonalFmModeClick: (() -> Unit)? = null,
    workName: String? = null,
    translatedName: String? = null,
    copyTitle: String = title,
    topPadding: Dp = 12.dp,
    horizontalPadding: Dp = MelodiaSpacing.lg,
    titleFontSize: TextUnit = 22.sp,
    artistFontSize: TextUnit = 15.sp,
    likeIconSize: Dp = 28.dp,
    collectedTint: Color = MelodiaColors.OnCoverAccent,
    header: (@Composable () -> Unit)? = null,
    likeNextToTitle: Boolean = false,
    likeGap: Dp = 20.dp
) {
    val motion = LocalUiMotion.current
    val workFontSize = artistFontSize * WORK_TEXT_SCALE
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = horizontalPadding)
            .padding(top = topPadding),
        horizontalArrangement = if (likeNextToTitle) Arrangement.Start else Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(
            modifier = if (likeNextToTitle) {
                Modifier.weight(1f, fill = false).padding(end = likeGap)
            } else {
                Modifier.weight(1f).padding(end = MelodiaSpacing.md)
            }
        ) {
            if (header != null) {
                header()
                Spacer(modifier = Modifier.height(10.dp))
            }
            // FM 模式胶囊不参与切歌过渡：它是上下文状态，不是曲目信息
            if (isPersonalFm && onPersonalFmModeClick != null) {
                PersonalFmModePill(
                    mode = personalFmMode,
                    onClick = onPersonalFmModeClick,
                    modifier = Modifier.padding(bottom = 6.dp)
                )
            }
            // 歌名、歌手、作品名、译名整体做一次过渡：封面是左右推入的，文字如果直接换，会抢在封面滑完之前
            // 就变成下一首，视觉上像"封面还在滑、字已经换了"。整组绑在同一个 targetState 上，
            // 保证它们绝对同步，不会一个先到一个后到
            AnimatedContent(
                targetState = SongInfoTextState(title, artist, workName, translatedName, copyTitle),
                transitionSpec = {
                    (fadeIn(motion.tween(SongInfoTextEnterMs)) +
                            slideInVertically(motion.tween(SongInfoTextEnterMs)) { height -> height / 4 })
                        .togetherWith(
                            fadeOut(motion.tween(SongInfoTextExitMs)) +
                                    slideOutVertically(motion.tween(SongInfoTextExitMs)) { height -> -height / 4 }
                        )
                },
                label = "song_info_text",
                modifier = Modifier.fillMaxWidth()
            ) { info ->
                Column {
                    SongTitleText(info.title, onAlbumClick, fontSize = titleFontSize, copyText = info.copyTitle)
                    if (LocalShowSongTranslation.current && !info.translatedName.isNullOrBlank()) {
                        Spacer(modifier = Modifier.height(2.dp))
                        SongWorkText(info.translatedName, fontSize = workFontSize)
                    }
                    if (!info.workName.isNullOrBlank()) {
                        Spacer(modifier = Modifier.height(2.dp))
                        SongWorkText(info.workName, fontSize = workFontSize)
                    }
                    Spacer(modifier = Modifier.height(4.dp))
                    SongArtistText(info.artist, onArtistClick, fontSize = artistFontSize)
                }
            }
        }
        SongLikeButton(
            isLiked = isLiked,
            onToggleLike = onToggleLike,
            podcast = podcast,
            onToggleSubscribe = onToggleSubscribe,
            modifier = if (likeNextToTitle) Modifier else Modifier.offset(x = 10.dp),
            iconSize = likeIconSize,
            collectedTint = collectedTint
        )
    }
}

// 单行时过长滚动显示，多行时按行数截断
@Composable
fun SongTitleText(
    title: String,
    onClick: (() -> Unit)?,
    modifier: Modifier = Modifier,
    fontSize: TextUnit = 22.sp,
    lines: Int = 1,
    copyText: String = title
) {
    Text(
        text = title,
        color = MelodiaColors.TextPrimary,
        fontSize = fontSize,
        fontWeight = FontWeight.ExtraBold,
        maxLines = lines,
        overflow = if (lines > 1) TextOverflow.Ellipsis else TextOverflow.Clip,
        modifier = modifier
            .then(if (lines == 1) Modifier.basicMarquee() else Modifier)
            .copyOnLongClick(copyText, S.player.lyrics.songCopyLabel, onClick = { onClick?.invoke() })
    )
}

@Composable
fun SongWorkText(
    workName: String,
    modifier: Modifier = Modifier,
    fontSize: TextUnit = 13.sp
) {
    Text(
        text = workName,
        color = MelodiaColors.TextPrimary.copy(alpha = 0.6f),
        fontSize = fontSize,
        maxLines = 1,
        overflow = TextOverflow.Clip,
        modifier = modifier.basicMarquee()
    )
}

@Composable
fun SongArtistText(
    artist: String,
    onClick: (() -> Unit)?,
    modifier: Modifier = Modifier,
    fontSize: TextUnit = 15.sp
) {
    Text(
        text = artist,
        color = MelodiaColors.TextPrimary.copy(alpha = 0.75f),
        fontSize = fontSize,
        maxLines = 1,
        overflow = TextOverflow.Ellipsis,
        modifier = modifier.copyOnLongClick(artist, S.player.lyrics.artistCopyLabel, onClick = { onClick?.invoke() })
    )
}

@Composable
fun SongLikeButton(
    isLiked: Boolean,
    onToggleLike: () -> Unit,
    podcast: PodcastPlayerState,
    onToggleSubscribe: () -> Unit,
    modifier: Modifier = Modifier,
    iconSize: Dp = 28.dp,
    collectedTint: Color = MelodiaColors.OnCoverAccent
) {
    val coreStrings = S.player.core
    if (podcast.isPodcast) {
        if (podcast.canSubscribe) {
            MelodiaIconButton(onClick = onToggleSubscribe, modifier = modifier) {
                Icon(
                    if (podcast.subscribed) MelodiaIcons.FavoriteFilled else MelodiaIcons.Favorite,
                    contentDescription = if (podcast.subscribed) coreStrings.unsubscribeRadioDesc else coreStrings.subscribeRadioDesc,
                    tint = MelodiaColors.TextPrimary,
                    modifier = Modifier.size(iconSize)
                )
            }
        }
    } else MelodiaIconButton(onClick = onToggleLike, modifier = modifier) {
        CollectToggleIcon(
            collected = isLiked,
            size = iconSize,
            tint = MelodiaColors.TextPrimary,
            collectedTint = collectedTint
        )
    }
}
