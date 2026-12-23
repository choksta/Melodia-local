package com.lin0721.linmusic.desktop.ui.lyricsview

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.LocalTextStyle
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.PointerIcon
import androidx.compose.ui.input.pointer.pointerHoverIcon
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.lin0721.linmusic.core.aiguide.AiGuideError
import com.lin0721.linmusic.core.aiguide.AiGuideRevealPage
import com.lin0721.linmusic.core.aiguide.AiGuideRevealText
import com.lin0721.linmusic.core.aiguide.AiGuideState
import com.lin0721.linmusic.core.aiguide.AiGuideWaiting
import com.lin0721.linmusic.core.aiguide.rememberAiGuideReveal
import com.lin0721.linmusic.core.i18n.AppI18n
import com.lin0721.linmusic.core.i18n.S
import com.lin0721.linmusic.core.ui.font.LocalMelodiaFonts
import com.lin0721.linmusic.core.ui.icons.MelodiaIcons
import com.lin0721.linmusic.core.ui.icons.Refresh
import com.lin0721.linmusic.core.ui.icons.Sparkle
import com.lin0721.linmusic.desktop.ui.components.HoverScrollbarBox
import com.lin0721.linmusic.desktop.ui.components.LocalUiMotion
import com.lin0721.linmusic.desktop.ui.components.uiEnter
import com.lin0721.linmusic.desktop.ui.components.uiExit
import com.lin0721.linmusic.desktop.ui.components.uiTween
import com.lin0721.linmusic.desktop.ui.nowplaying.verticalEdgeFade
import com.lin0721.linmusic.desktop.ui.palette.LocalImmersiveColors

private const val GUIDE_COLUMN_WIDTH_FRACTION = 0.72f
private val GuideMaxWidth = 760.dp
private val GuideEdgeFade = 36.dp
private const val FADE_MS = 320

@Composable
internal fun AiGuideContent(
    uiState: AiGuideUiState,
    onGenerate: () -> Unit,
    onRegenerate: () -> Unit,
    onOpenSettings: () -> Unit,
    topInset: Dp,
    modifier: Modifier = Modifier
) {
    val contentColor = LocalImmersiveColors.current.content
    // 居中内容上下对称避让顶栏，落点仍在区域正中
    val centeredModifier = Modifier.fillMaxSize().padding(vertical = topInset)
    Box(modifier.fillMaxSize()) {
        when (val state = uiState.state) {
            AiGuideState.Idle -> if (!uiState.resolving) AiGuideCenteredPrompt(
                title = if (uiState.trackChanged) S.player.aiGuide.trackChangedHint else S.player.aiGuide.sheetTitle,
                subtitle = null,
                actionLabel = S.player.aiGuide.generateAction,
                onAction = onGenerate,
                contentColor = contentColor,
                modifier = centeredModifier
            )
            AiGuideState.NotConfigured -> AiGuideCenteredPrompt(
                title = S.player.aiGuide.notConfiguredTitle,
                subtitle = S.player.aiGuide.notConfiguredHint,
                actionLabel = S.player.aiGuide.goToSettingsAction,
                onAction = onOpenSettings,
                contentColor = contentColor,
                modifier = centeredModifier
            )
            is AiGuideState.Error -> AiGuideCenteredPrompt(
                title = formatAiGuideError(state.error),
                subtitle = null,
                actionLabel = S.common.retry,
                onAction = onGenerate,
                contentColor = contentColor,
                modifier = centeredModifier
            )
            // 生成中与完成态共用一处调用，出字进度和滚动位置得以延续
            is AiGuideState.Streaming, is AiGuideState.Done -> AiGuideArticle(
                text = (state as? AiGuideState.Streaming)?.text ?: (state as AiGuideState.Done).text,
                completed = state is AiGuideState.Done,
                fromCache = state is AiGuideState.Done && state.fromCache,
                onRegenerate = onRegenerate,
                contentColor = contentColor,
                topInset = topInset
            )
        }
    }
}

@Composable
private fun AiGuideCenteredPrompt(
    title: String,
    subtitle: String?,
    actionLabel: String,
    onAction: () -> Unit,
    contentColor: Color,
    modifier: Modifier
) {
    Column(
        modifier = modifier.padding(horizontal = 32.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center
    ) {
        Icon(
            MelodiaIcons.Sparkle,
            contentDescription = null,
            tint = contentColor.copy(alpha = 0.72f),
            modifier = Modifier.size(28.dp)
        )
        Spacer(Modifier.height(14.dp))
        Text(
            text = title,
            color = contentColor.copy(alpha = 0.92f),
            fontSize = 16.sp,
            fontWeight = FontWeight.Medium,
            textAlign = TextAlign.Center,
            modifier = Modifier.widthIn(max = 460.dp)
        )
        if (!subtitle.isNullOrBlank()) {
            Spacer(Modifier.height(8.dp))
            Text(
                text = subtitle,
                color = contentColor.copy(alpha = 0.65f),
                fontSize = 13.sp,
                lineHeight = 20.sp,
                textAlign = TextAlign.Center,
                modifier = Modifier.widthIn(max = 460.dp)
            )
        }
        Spacer(Modifier.height(20.dp))
        GuideActionButton(text = actionLabel, contentColor = contentColor, onClick = onAction)
    }
}

@Composable
private fun AiGuideArticle(
    text: String,
    completed: Boolean,
    fromCache: Boolean,
    onRegenerate: () -> Unit,
    contentColor: Color,
    topInset: Dp
) {
    val motion = LocalUiMotion.current
    val reveal = rememberAiGuideReveal(text, completed, fromCache, animate = motion.enabled)
    val scrollState = rememberScrollState()
    val textStyle = LocalTextStyle.current.merge(TextStyle(fontFamily = LocalMelodiaFonts.current.lyrics))
    val titleStyle = textStyle.merge(TextStyle(color = contentColor, fontSize = 17.sp, fontWeight = FontWeight.Bold))
    val bodyStyle = textStyle.merge(
        TextStyle(color = contentColor.copy(alpha = 0.84f), fontSize = 15.sp, lineHeight = 25.sp)
    )

    BoxWithConstraints(Modifier.fillMaxSize()) {
        val sidePadding = (maxWidth * ((1f - GUIDE_COLUMN_WIDTH_FRACTION) / 2f)).coerceAtLeast(24.dp)
        HoverScrollbarBox(scrollState, Modifier.fillMaxSize().padding(top = topInset)) {
            AiGuideRevealPage(
                state = reveal,
                scrollState = scrollState,
                completed = completed,
                animate = motion.enabled,
                verticalPadding = 32.dp,
                footerSpacing = 24.dp,
                horizontalPadding = sidePadding,
                maxContentWidth = GuideMaxWidth,
                modifier = Modifier.fillMaxSize().verticalEdgeFade(top = GuideEdgeFade, bottom = GuideEdgeFade),
                footer = { visible ->
                    AnimatedVisibility(
                        visible = visible,
                        enter = uiEnter(fadeIn(uiTween(FADE_MS))),
                        exit = ExitTransition.None
                    ) {
                        GuideFooter(contentColor, onRegenerate)
                    }
                }
            ) {
                AiGuideRevealText(
                    state = reveal,
                    titleStyle = titleStyle,
                    bodyStyle = bodyStyle,
                    sectionSpacing = 20.dp,
                    titleSpacing = 8.dp
                )
            }
        }
    }

    AnimatedVisibility(
        visible = !completed && reveal.segments.isEmpty(),
        modifier = Modifier.fillMaxSize(),
        enter = uiEnter(fadeIn(uiTween(FADE_MS))),
        exit = uiExit(fadeOut(uiTween(FADE_MS)))
    ) {
        Box(Modifier.fillMaxSize().padding(vertical = topInset), contentAlignment = Alignment.Center) {
            AiGuideWaiting(
                text = S.player.aiGuide.generating,
                iconTint = contentColor.copy(alpha = 0.85f),
                textStyle = textStyle.merge(TextStyle(color = contentColor.copy(alpha = 0.7f), fontSize = 14.sp)),
                iconSize = 32.dp,
                spacing = 14.dp
            )
        }
    }
}

@Composable
private fun GuideFooter(contentColor: Color, onRegenerate: () -> Unit) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween
    ) {
        GuideActionButton(
            text = S.player.aiGuide.regenerateAction,
            contentColor = contentColor,
            leadingIcon = {
                Icon(
                    MelodiaIcons.Refresh,
                    contentDescription = null,
                    tint = contentColor.copy(alpha = 0.9f),
                    modifier = Modifier.size(15.dp)
                )
            },
            onClick = onRegenerate
        )
        Text(
            text = S.player.aiGuide.disclaimer,
            color = contentColor.copy(alpha = 0.5f),
            fontSize = 12.sp
        )
    }
}

@Composable
private fun GuideActionButton(
    text: String,
    contentColor: Color,
    leadingIcon: (@Composable () -> Unit)? = null,
    onClick: () -> Unit
) {
    OutlinedButton(
        onClick = onClick,
        shape = RoundedCornerShape(18.dp),
        border = BorderStroke(1.dp, contentColor.copy(alpha = 0.35f)),
        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 6.dp),
        colors = ButtonDefaults.outlinedButtonColors(
            containerColor = contentColor.copy(alpha = 0.1f),
            contentColor = contentColor.copy(alpha = 0.95f)
        ),
        modifier = Modifier.height(34.dp).pointerHoverIcon(PointerIcon.Hand)
    ) {
        if (leadingIcon != null) {
            leadingIcon()
            Spacer(Modifier.size(6.dp))
        }
        Text(text, fontSize = 13.sp, fontWeight = FontWeight.Medium)
    }
}

internal fun formatAiGuideError(error: AiGuideError): String {
    val s = AppI18n.current.player.aiGuide
    return when (error) {
        AiGuideError.InvalidKey -> s.errorInvalidKey
        AiGuideError.NotFound -> s.errorNotFound
        AiGuideError.RateLimited -> s.errorRateLimited
        is AiGuideError.Server -> s.errorServer(error.code)
        is AiGuideError.Network -> s.errorNetwork
        AiGuideError.Parse -> s.errorParse
        AiGuideError.NotConfigured -> s.errorNotConfigured
        AiGuideError.WebSearchUnsupported -> s.errorWebSearchUnsupported
        AiGuideError.Incomplete -> s.errorIncomplete
    }
}
