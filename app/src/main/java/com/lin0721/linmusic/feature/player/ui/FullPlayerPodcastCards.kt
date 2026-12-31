package com.lin0721.linmusic.feature.player.ui

import androidx.compose.animation.animateContentSize
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.lin0721.linmusic.core.i18n.S
import com.lin0721.linmusic.core.ui.icons.ChevronRight
import com.lin0721.linmusic.core.ui.icons.MelodiaIcons
import com.lin0721.linmusic.core.ui.theme.InfoCardRadius
import com.lin0721.linmusic.core.ui.theme.LocalUiMotion
import com.lin0721.linmusic.core.ui.theme.MelodiaColors
import com.lin0721.linmusic.core.ui.theme.MelodiaSpacing
import com.lin0721.linmusic.feature.podcast.domain.PodcastProgram
import com.lin0721.linmusic.feature.podcast.domain.PodcastProgressEntry
import com.lin0721.linmusic.feature.podcast.domain.formatListenerCount
import com.lin0721.linmusic.feature.podcast.domain.formatProgramDate
import com.lin0721.linmusic.feature.podcast.domain.formatProgramDuration
import com.lin0721.linmusic.feature.podcast.domain.selectRelatedPrograms
import com.lin0721.linmusic.feature.podcast.ui.PodcastEpisodeCard
import com.lin0721.linmusic.feature.podcast.ui.PodcastRadioContentState

private const val PODCAST_INTRO_CARD_KEY = "podcast_intro"
private const val PODCAST_MORE_EPISODES_CARD_KEY = "podcast_more_episodes"
private const val INTRO_COLLAPSED_MAX_LINES = 6
private const val MORE_EPISODES_LIMIT = 6

// 平板与手机横屏播放页的播客信息卡片：「节目简介/电台介绍」和「更多节目」
fun LazyListScope.fullPlayerPodcastCards(
    content: PodcastRadioContentState,
    currentSongId: Long,
    progressMap: Map<Long, PodcastProgressEntry>,
    cardColor: Color?,
    onSeeAll: (() -> Unit)?,
    onProgramClick: (PodcastProgram) -> Unit
) {
    val currentProgram = content.programs.firstOrNull { it.songId == currentSongId }
    val episodeDesc = currentProgram?.description?.trim().orEmpty()
    val radioDesc = content.radioDesc.trim()
    val hasIntro = episodeDesc.isNotEmpty() || radioDesc.isNotEmpty()

    if (hasIntro) {
        item(key = PODCAST_INTRO_CARD_KEY) {
            FullPlayerItemEnterAnimation {
                val useEpisodeIntro = episodeDesc.isNotEmpty()
                PodcastIntroCard(
                    currentSongId = currentSongId,
                    program = if (useEpisodeIntro) currentProgram else null,
                    body = if (useEpisodeIntro) episodeDesc else radioDesc,
                    cardColor = cardColor ?: MaterialTheme.colorScheme.surface
                )
            }
        }
    }

    val related = selectRelatedPrograms(content.programs, currentSongId, MORE_EPISODES_LIMIT)
    if (related.isNotEmpty()) {
        item(key = PODCAST_MORE_EPISODES_CARD_KEY) {
            FullPlayerItemEnterAnimation {
                PodcastMoreEpisodesCard(
                    programs = related,
                    progressMap = progressMap,
                    cardColor = cardColor ?: MaterialTheme.colorScheme.surface,
                    onSeeAll = onSeeAll,
                    onProgramClick = onProgramClick
                )
            }
        }
    }
}

@Composable
private fun PodcastIntroCard(
    currentSongId: Long,
    program: PodcastProgram?,
    body: String,
    cardColor: Color
) {
    val p = S.podcast
    val motion = LocalUiMotion.current
    var expanded by remember(currentSongId, body) { mutableStateOf(false) }
    var hasOverflow by remember(currentSongId, body) { mutableStateOf(false) }

    Surface(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = MelodiaSpacing.md, vertical = MelodiaSpacing.sm),
        shape = RoundedCornerShape(InfoCardRadius),
        color = cardColor
    ) {
        Column(
            modifier = Modifier
                .padding(20.dp)
                .animateContentSize(animationSpec = motion.tween(220))
        ) {
            Text(
                text = if (program != null) p.episodeIntroTitle else p.radioIntroTitle,
                color = MelodiaColors.TextPrimary,
                fontSize = 18.sp,
                fontWeight = FontWeight.Bold
            )
            if (program != null) {
                val meta = listOfNotNull(
                    formatProgramDate(program.createTimeMs).takeIf { it.isNotBlank() },
                    formatProgramDuration(program.durationMs).takeIf { it.isNotBlank() },
                    formatListenerCount(program.listenerCount, p).takeIf { it.isNotBlank() }
                ).joinToString(" · ")
                if (meta.isNotBlank()) {
                    Spacer(modifier = Modifier.height(6.dp))
                    Text(
                        text = meta,
                        color = MelodiaColors.TextSecondary,
                        fontSize = 12.sp,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
            Spacer(modifier = Modifier.height(12.dp))
            Text(
                text = body,
                color = MelodiaColors.TextPrimary.copy(alpha = 0.85f),
                fontSize = 14.sp,
                lineHeight = 22.sp,
                maxLines = if (expanded) Int.MAX_VALUE else INTRO_COLLAPSED_MAX_LINES,
                overflow = TextOverflow.Ellipsis,
                onTextLayout = { result ->
                    if (!expanded && result.hasVisualOverflow) {
                        hasOverflow = true
                    }
                }
            )
            if (hasOverflow) {
                Spacer(modifier = Modifier.height(4.dp))
                Text(
                    text = if (expanded) p.collapseLabel else p.expandLabel,
                    color = MelodiaColors.TextSecondary,
                    fontSize = 13.sp,
                    fontWeight = FontWeight.Medium,
                    modifier = Modifier
                        .clickable { expanded = !expanded }
                        .padding(vertical = 4.dp)
                )
            }
        }
    }
}

@Composable
private fun PodcastMoreEpisodesCard(
    programs: List<PodcastProgram>,
    progressMap: Map<Long, PodcastProgressEntry>,
    cardColor: Color,
    onSeeAll: (() -> Unit)?,
    onProgramClick: (PodcastProgram) -> Unit
) {
    val p = S.podcast
    val accent = MelodiaColors.TextPrimary

    Surface(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = MelodiaSpacing.md, vertical = MelodiaSpacing.sm),
        shape = RoundedCornerShape(InfoCardRadius),
        color = cardColor
    ) {
        Column(modifier = Modifier.padding(20.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = p.moreEpisodesTitle,
                    color = MelodiaColors.TextPrimary,
                    fontSize = 18.sp,
                    fontWeight = FontWeight.Bold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f, fill = false)
                )
                if (onSeeAll != null) {
                    Row(
                        modifier = Modifier
                            .padding(start = 8.dp)
                            .clickable(onClick = onSeeAll),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(text = p.seeAll, color = MelodiaColors.TextSecondary, fontSize = 13.sp)
                        Icon(
                            imageVector = MelodiaIcons.ChevronRight,
                            contentDescription = null,
                            tint = MelodiaColors.TextSecondary,
                            modifier = Modifier.size(16.dp)
                        )
                    }
                }
            }
            Spacer(modifier = Modifier.height(8.dp))
            programs.forEach { program ->
                key(program.songId) {
                    PodcastEpisodeCard(
                        program = program,
                        progress = progressMap[program.songId],
                        onClick = { onProgramClick(program) },
                        horizontalPadding = 0.dp,
                        verticalPadding = 8.dp,
                        coverSize = 56.dp,
                        showSource = false,
                        showDescription = false,
                        showListenerCount = false,
                        titleColor = MelodiaColors.TextPrimary,
                        accentColor = accent,
                        // 一列实心播放键会抢过主播放键，这里用浅底
                        playContainerColor = accent.copy(alpha = 0.1f),
                        playIconColor = accent,
                        trackColor = accent.copy(alpha = 0.2f)
                    )
                }
            }
        }
    }
}
