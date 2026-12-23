package com.lin0721.linmusic.desktop.ui.nowplaying

import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.BasicText
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.LocalTextStyle
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.lin0721.linmusic.core.aiguide.AiGuideFollowEffect
import com.lin0721.linmusic.core.aiguide.AiGuideRevealText
import com.lin0721.linmusic.core.aiguide.AiGuideSection
import com.lin0721.linmusic.core.aiguide.AiGuideSectionParser
import com.lin0721.linmusic.core.aiguide.AiGuideState
import com.lin0721.linmusic.core.aiguide.AiGuideWaiting
import com.lin0721.linmusic.core.aiguide.aiGuidePressTracker
import com.lin0721.linmusic.core.aiguide.rememberAiGuideReveal
import com.lin0721.linmusic.core.i18n.S
import com.lin0721.linmusic.core.ui.font.LocalMelodiaFonts
import com.lin0721.linmusic.core.ui.icons.MelodiaIcons
import com.lin0721.linmusic.core.ui.icons.Sparkle
import com.lin0721.linmusic.desktop.ui.components.LocalUiMotion
import com.lin0721.linmusic.desktop.ui.lyricsview.AiGuideViewModel
import com.lin0721.linmusic.desktop.ui.lyricsview.formatAiGuideError
import com.lin0721.linmusic.desktop.ui.theme.DesktopColors

private const val CARD_ANIM_MS = 260
private val StreamMaxHeight = 220.dp
private val FadeHeight = 20.dp

@Composable
internal fun AiGuideCard(
    viewModel: AiGuideViewModel,
    base: Color,
    isPlaying: Boolean,
    hasLyrics: Boolean,
    onShowLyrics: () -> Unit,
    onViewFull: () -> Unit,
    modifier: Modifier = Modifier
) {
    ImmersiveMeshCard(
        title = S.player.aiGuide.sheetTitle,
        base = base,
        isPlaying = isPlaying,
        modifier = modifier,
        headerTrailing = if (hasLyrics) {
            {
                CardHeaderIconButton(
                    icon = MelodiaIcons.Sparkle,
                    description = S.player.aiGuide.showLyricsAction,
                    revealed = true,
                    onClick = onShowLyrics,
                    tint = DesktopColors.Accent
                )
            }
        } else {
            null
        }
    ) { immersive ->
        // 单独订阅 uiState，流式增量更新时只重组卡片正文而非整个 NowPlayingPanel
        AiGuideCardBody(
            viewModel = viewModel,
            contentColor = immersive.content,
            onViewFull = onViewFull
        )
    }
}

@Composable
private fun AiGuideCardBody(
    viewModel: AiGuideViewModel,
    contentColor: Color,
    onViewFull: () -> Unit
) {
    val uiState by viewModel.uiState.collectAsState()
    val fontFamily = LocalMelodiaFonts.current.lyrics

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(top = 8.dp)
            .animateContentSize(tween(CARD_ANIM_MS, easing = FastOutSlowInEasing)),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        when (val state = uiState.state) {
            AiGuideState.Idle,
            AiGuideState.NotConfigured -> if (!uiState.resolving) {
                Text(
                    text = S.player.aiGuide.cardHint,
                    color = contentColor.copy(alpha = 0.8f),
                    fontSize = 14.sp,
                    lineHeight = 21.sp,
                    fontFamily = fontFamily
                )
                CardPrimaryButton(
                    text = S.player.aiGuide.generateAction,
                    onClick = { viewModel.generate(force = false) }
                )
            }

            is AiGuideState.Streaming, is AiGuideState.Done -> AiGuideCardArticle(
                text = (state as? AiGuideState.Streaming)?.text ?: (state as AiGuideState.Done).text,
                completed = state is AiGuideState.Done,
                fromCache = state is AiGuideState.Done && state.fromCache,
                contentColor = contentColor,
                onViewFull = onViewFull
            )

            is AiGuideState.Error -> {
                Text(
                    text = formatAiGuideError(state.error),
                    color = contentColor.copy(alpha = 0.85f),
                    fontSize = 13.sp,
                    lineHeight = 20.sp
                )
                CardPrimaryButton(
                    text = S.common.retry,
                    onClick = { viewModel.generate(force = false) }
                )
            }
        }
    }
}

@Composable
private fun AiGuideCardArticle(
    text: String,
    completed: Boolean,
    fromCache: Boolean,
    contentColor: Color,
    onViewFull: () -> Unit
) {
    val motion = LocalUiMotion.current
    val reveal = rememberAiGuideReveal(
        text = text,
        completed = completed,
        fromCache = fromCache,
        animate = motion.enabled,
        transform = ::toPreviewSections
    )
    val textStyle = LocalTextStyle.current.merge(TextStyle(fontFamily = LocalMelodiaFonts.current.lyrics))
    val bodyStyle = textStyle.merge(
        TextStyle(color = contentColor.copy(alpha = 0.88f), fontSize = 14.sp, lineHeight = 22.sp)
    )

    // 收到完成状态后仍把剩余文字按节奏显示完，再换成摘要
    if (completed && reveal.settled) {
        val preview = remember(text) { formatGuidePreview(AiGuideSectionParser.parse(text)) }
        BasicText(
            text = preview,
            style = bodyStyle,
            maxLines = 6,
            overflow = TextOverflow.Ellipsis
        )
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            CardPrimaryButton(
                text = S.player.aiGuide.viewFullAction,
                onClick = onViewFull
            )
            Text(
                text = S.player.aiGuide.disclaimer,
                color = contentColor.copy(alpha = 0.55f),
                fontSize = 11.sp,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f)
            )
        }
    } else if (reveal.segments.isEmpty()) {
        AiGuideWaiting(
            text = S.player.aiGuide.generating,
            iconTint = contentColor.copy(alpha = 0.85f),
            textStyle = textStyle.merge(TextStyle(color = contentColor.copy(alpha = 0.7f), fontSize = 12.sp)),
            iconSize = 22.dp,
            spacing = 10.dp,
            modifier = Modifier.fillMaxWidth().padding(vertical = 12.dp)
        )
    } else {
        val scrollState = rememberScrollState()
        var articleHeight by remember { mutableIntStateOf(0) }
        val scrolled by remember(scrollState) { derivedStateOf { scrollState.value > 0 } }
        AiGuideFollowEffect(
            state = reveal,
            scrollState = scrollState,
            completed = completed,
            animate = motion.enabled,
            anchorFraction = 1f,
            contentEnd = { articleHeight }
        )
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(max = StreamMaxHeight)
                .aiGuidePressTracker(reveal)
                .verticalEdgeFade(top = if (scrolled) FadeHeight else 0.dp, bottom = 0.dp)
                .verticalScroll(scrollState)
        ) {
            AiGuideRevealText(
                state = reveal,
                titleStyle = bodyStyle,
                bodyStyle = bodyStyle,
                sectionSpacing = 0.dp,
                titleSpacing = 0.dp,
                modifier = Modifier.onSizeChanged { articleHeight = it.height }
            )
        }
    }
}

@Composable
private fun CardPrimaryButton(text: String, onClick: () -> Unit) {
    Button(
        onClick = onClick,
        colors = ButtonDefaults.buttonColors(
            containerColor = DesktopColors.TextPrimary,
            contentColor = DesktopColors.InverseText
        ),
        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 0.dp),
        modifier = Modifier.height(32.dp)
    ) {
        Text(text, fontSize = 13.sp, fontWeight = FontWeight.Bold)
    }
}

// 卡片里标题与正文连排
private fun toPreviewSections(sections: List<AiGuideSection>): List<AiGuideSection> =
    listOf(AiGuideSection(title = null, body = formatGuidePreview(sections)))

private fun formatGuidePreview(sections: List<AiGuideSection>): String =
    sections.joinToString("\n\n") { section ->
        val title = section.title?.trim().orEmpty()
        val body = section.body.trim()
        when {
            title.isNotEmpty() && body.isNotEmpty() -> "$title：$body"
            title.isNotEmpty() -> title
            else -> body
        }
    }
