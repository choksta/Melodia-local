package com.lin0721.linmusic.feature.player.ui

import androidx.compose.animation.AnimatedVisibility
import com.lin0721.linmusic.core.ui.components.verticalEdgeFade
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.LocalTextStyle
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.lin0721.linmusic.core.aiguide.AiGuideError
import com.lin0721.linmusic.core.aiguide.AiGuideRevealPage
import com.lin0721.linmusic.core.aiguide.AiGuideRevealText
import com.lin0721.linmusic.core.aiguide.AiGuideState
import com.lin0721.linmusic.core.aiguide.AiGuideTrack
import com.lin0721.linmusic.core.aiguide.AiGuideWaiting
import com.lin0721.linmusic.core.aiguide.rememberAiGuideReveal
import com.lin0721.linmusic.core.i18n.S
import com.lin0721.linmusic.core.ui.components.MelodiaButton
import com.lin0721.linmusic.core.ui.components.MelodiaOutlinedButton
import com.lin0721.linmusic.core.ui.icons.Error
import com.lin0721.linmusic.core.ui.icons.MelodiaIcons
import com.lin0721.linmusic.core.ui.icons.Refresh
import com.lin0721.linmusic.core.ui.icons.Sparkle
import com.lin0721.linmusic.core.ui.theme.LocalUiMotion
import com.lin0721.linmusic.core.ui.theme.MelodiaSpacing
import com.lin0721.linmusic.core.ui.theme.uiEnter
import com.lin0721.linmusic.core.ui.theme.uiExit
import com.lin0721.linmusic.core.ui.theme.uiTween
import org.koin.androidx.compose.koinViewModel

private const val FADE_MS = 320

@Composable
fun AiGuideContent(
    track: AiGuideTrack?,
    highlightColor: Color,
    onOpenSettings: () -> Unit,
    modifier: Modifier = Modifier,
    maxContentWidth: Dp = 760.dp,
    viewModel: AiGuideViewModel = koinViewModel()
) {
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()
    val strings = S.player.aiGuide
    val common = S.common

    DisposableEffect(viewModel) {
        viewModel.setSurfaceVisible(AiGuideSurface.FULLSCREEN, true)
        onDispose {
            viewModel.setSurfaceVisible(AiGuideSurface.FULLSCREEN, false)
        }
    }

    Box(
        modifier = modifier,
        contentAlignment = Alignment.Center
    ) {
        Box(
            modifier = Modifier
                .fillMaxHeight()
                .fillMaxWidth()
                .widthIn(max = maxContentWidth)
                .padding(horizontal = MelodiaSpacing.lg)
        ) {
            when (val state = uiState.state) {
                AiGuideState.Idle -> if (!uiState.resolving) {
                    AiGuideIdleView(
                        hasTrack = track != null,
                        trackChanged = uiState.trackChanged,
                        highlightColor = highlightColor,
                        onGenerate = { viewModel.generate(force = false) },
                        modifier = Modifier.align(Alignment.Center)
                    )
                }

                AiGuideState.NotConfigured -> {
                    AiGuideCenteredMessage(
                        title = strings.notConfiguredTitle,
                        description = strings.notConfiguredHint,
                        actionLabel = strings.goToSettingsAction,
                        onAction = onOpenSettings,
                        modifier = Modifier.align(Alignment.Center)
                    )
                }

                // 生成中与完成态共用一处调用，出字进度和滚动位置得以延续
                is AiGuideState.Streaming, is AiGuideState.Done -> {
                    AiGuideArticleView(
                        text = (state as? AiGuideState.Streaming)?.text ?: (state as AiGuideState.Done).text,
                        completed = state is AiGuideState.Done,
                        fromCache = state is AiGuideState.Done && state.fromCache,
                        highlightColor = highlightColor,
                        onRegenerate = { viewModel.generate(force = true) }
                    )
                }

                is AiGuideState.Error -> {
                    val isNotConfigured = state.error is AiGuideError.NotConfigured
                    AiGuideCenteredMessage(
                        title = strings.sheetTitle,
                        description = state.error.toLocalizedMessage(strings),
                        actionLabel = if (isNotConfigured) strings.goToSettingsAction else common.retry,
                        isError = !isNotConfigured,
                        onAction = {
                            if (isNotConfigured) onOpenSettings() else viewModel.generate(force = false)
                        },
                        modifier = Modifier.align(Alignment.Center)
                    )
                }
            }
        }
    }
}

@Composable
private fun AiGuideIdleView(
    hasTrack: Boolean,
    trackChanged: Boolean,
    highlightColor: Color,
    onGenerate: () -> Unit,
    modifier: Modifier = Modifier
) {
    val strings = S.player.aiGuide
    Column(
        modifier = modifier.padding(horizontal = MelodiaSpacing.md),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(MelodiaSpacing.md)
    ) {
        Icon(
            imageVector = MelodiaIcons.Sparkle,
            contentDescription = null,
            tint = highlightColor,
            modifier = Modifier.size(36.dp)
        )
        Text(
            text = strings.sheetTitle,
            color = MaterialTheme.colorScheme.onSurface,
            fontSize = 18.sp,
            fontWeight = FontWeight.Bold,
            textAlign = TextAlign.Center
        )
        if (trackChanged) {
            Text(
                text = strings.trackChangedHint,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                fontSize = 14.sp,
                textAlign = TextAlign.Center,
                lineHeight = 20.sp
            )
        }
        if (hasTrack) {
            MelodiaButton(
                onClick = onGenerate,
                colors = ButtonDefaults.buttonColors(
                    containerColor = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.18f),
                    contentColor = MaterialTheme.colorScheme.onSurface
                )
            ) {
                Text(
                    text = strings.generateAction,
                    fontSize = 14.sp,
                    fontWeight = FontWeight.Medium
                )
            }
        } else {
            Text(
                text = strings.errorParse,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                fontSize = 14.sp,
                textAlign = TextAlign.Center
            )
        }
    }
}

@Composable
private fun AiGuideCenteredMessage(
    title: String,
    description: String,
    actionLabel: String,
    onAction: () -> Unit,
    isError: Boolean = false,
    modifier: Modifier = Modifier
) {
    Column(
        modifier = modifier.padding(horizontal = MelodiaSpacing.md),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(MelodiaSpacing.md)
    ) {
        Icon(
            imageVector = if (isError) MelodiaIcons.Error else MelodiaIcons.Sparkle,
            contentDescription = null,
            tint = if (isError) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.size(36.dp)
        )
        Text(
            text = title,
            color = MaterialTheme.colorScheme.onSurface,
            fontSize = 17.sp,
            fontWeight = FontWeight.Bold,
            textAlign = TextAlign.Center
        )
        Text(
            text = description,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            fontSize = 14.sp,
            lineHeight = 21.sp,
            textAlign = TextAlign.Center
        )
        MelodiaButton(
            onClick = onAction,
            colors = ButtonDefaults.buttonColors(
                containerColor = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.18f),
                contentColor = MaterialTheme.colorScheme.onSurface
            )
        ) {
            Text(
                text = actionLabel,
                fontSize = 14.sp,
                fontWeight = FontWeight.Medium
            )
        }
    }
}

@Composable
private fun AiGuideArticleView(
    text: String,
    completed: Boolean,
    fromCache: Boolean,
    highlightColor: Color,
    onRegenerate: () -> Unit
) {
    val strings = S.player.aiGuide
    val motion = LocalUiMotion.current
    val reveal = rememberAiGuideReveal(text, completed, fromCache, animate = motion.enabled)
    val scrollState = rememberScrollState()
    val textStyle = LocalTextStyle.current
    val titleStyle = textStyle.merge(
        TextStyle(color = highlightColor, fontSize = 16.sp, fontWeight = FontWeight.Bold, lineHeight = 22.sp)
    )
    val bodyStyle = textStyle.merge(
        TextStyle(
            color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.88f),
            fontSize = 15.sp,
            lineHeight = 24.sp
        )
    )

    AiGuideRevealPage(
        state = reveal,
        scrollState = scrollState,
        completed = completed,
        verticalPadding = MelodiaSpacing.lg,
        footerSpacing = MelodiaSpacing.lg,
        modifier = Modifier.fillMaxSize().verticalEdgeFade(top = 24.dp, bottom = 24.dp),
        footer = { visible ->
            AnimatedVisibility(
                visible = visible,
                enter = uiEnter(fadeIn(uiTween(FADE_MS))),
                exit = ExitTransition.None
            ) {
                AiGuideArticleFooter(onRegenerate)
            }
        }
    ) {
        AiGuideRevealText(
            state = reveal,
            titleStyle = titleStyle,
            bodyStyle = bodyStyle,
            sectionSpacing = MelodiaSpacing.lg,
            titleSpacing = MelodiaSpacing.xs
        )
    }

    AnimatedVisibility(
        visible = !completed && reveal.segments.isEmpty(),
        modifier = Modifier.fillMaxSize(),
        enter = uiEnter(fadeIn(uiTween(FADE_MS))),
        exit = uiExit(fadeOut(uiTween(FADE_MS)))
    ) {
        Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
            AiGuideWaiting(
                text = strings.generating,
                iconTint = highlightColor,
                textStyle = textStyle.merge(
                    TextStyle(color = MaterialTheme.colorScheme.onSurfaceVariant, fontSize = 14.sp)
                ),
                iconSize = 36.dp,
                spacing = MelodiaSpacing.md
            )
        }
    }
}

@Composable
private fun AiGuideArticleFooter(onRegenerate: () -> Unit) {
    val strings = S.player.aiGuide
    Column(verticalArrangement = Arrangement.spacedBy(MelodiaSpacing.lg)) {
        HorizontalDivider(
            color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.12f)
        )
        Column(verticalArrangement = Arrangement.spacedBy(MelodiaSpacing.sm)) {
            MelodiaOutlinedButton(
                onClick = onRegenerate,
                colors = ButtonDefaults.outlinedButtonColors(
                    contentColor = MaterialTheme.colorScheme.onSurface
                )
            ) {
                Icon(
                    imageVector = MelodiaIcons.Refresh,
                    contentDescription = null,
                    modifier = Modifier.size(16.dp)
                )
                Spacer(modifier = Modifier.width(MelodiaSpacing.xs))
                Text(
                    text = strings.regenerateAction,
                    fontSize = 13.sp
                )
            }
            Text(
                text = strings.disclaimer,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                fontSize = 12.sp,
                lineHeight = 16.sp
            )
        }
    }
}
