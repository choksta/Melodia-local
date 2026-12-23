package com.lin0721.linmusic.desktop.ui.listendata

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.EaseOutExpo
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.hoverable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsHoveredAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.PointerIcon
import androidx.compose.ui.input.pointer.pointerHoverIcon
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil3.compose.AsyncImage
import com.lin0721.linmusic.core.i18n.S
import com.lin0721.linmusic.core.ui.icons.ChevronLeft
import com.lin0721.linmusic.core.ui.icons.ChevronRight
import com.lin0721.linmusic.core.ui.icons.MelodiaIcons
import com.lin0721.linmusic.core.ui.icons.Trophy
import com.lin0721.linmusic.core.ui.theme.DataEnterDurationMs
import com.lin0721.linmusic.core.ui.theme.HeroDarkColors
import com.lin0721.linmusic.desktop.app.AppVisibility
import com.lin0721.linmusic.desktop.ui.components.LocalUiMotion
import com.lin0721.linmusic.desktop.ui.components.sizedCoverUrl
import com.lin0721.linmusic.desktop.ui.theme.DesktopColors
import com.lin0721.linmusic.desktop.ui.theme.ImmersiveTheme
import com.lin0721.linmusic.desktop.ui.theme.numericTextStyle
import com.lin0721.linmusic.feature.listendata.domain.TodaySong
import com.lin0721.linmusic.feature.listendata.domain.toHoursText
import com.lin0721.linmusic.feature.listendata.ui.ListenDataContent
import com.lin0721.linmusic.feature.listendata.ui.itemProgress
import kotlin.math.abs
import kotlin.math.roundToInt

private const val WALL_COLUMNS = 11
private const val WALL_ROWS = 5
private const val WALL_TILE_COUNT = WALL_COLUMNS * WALL_ROWS
private const val WALL_DRIFT_MS = 38_000
private const val WALL_ENTER_MS = 900
private const val COUNT_UP_MS = 1_000

internal val ListenDataHeroHeight = 360.dp
internal val ListenDataPagePadding = 32.dp
private val PillShape = RoundedCornerShape(999.dp)

@Composable
internal fun ListenDataPeriodHero(
    state: ListenDataContent.Period,
    canPrev: Boolean,
    canNext: Boolean,
    onPrev: () -> Unit,
    onNext: () -> Unit,
    onHeroHeightBottomColor: Color,
    modifier: Modifier = Modifier
) {
    val strings = S.social.listenData
    val report = state.report
    val isEmpty = report == null || report.isEmpty
    val coverUrls = report?.wallpaperUrls.orEmpty()

    HeroImmersiveShell(
        coverUrls = if (isEmpty) emptyList() else coverUrls,
        fadeToColor = onHeroHeightBottomColor,
        modifier = modifier
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.Bottom,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Column(modifier = Modifier.weight(1f).padding(end = 24.dp)) {
                if (isEmpty) {
                    Text(
                        text = strings.periodEmptyTitle,
                        color = DesktopColors.TextPrimary,
                        fontSize = 34.sp,
                        fontWeight = FontWeight.Bold
                    )
                    Spacer(Modifier.height(10.dp))
                    Text(
                        text = strings.periodEmptySubtitle,
                        color = DesktopColors.TextPrimary.copy(alpha = 0.72f),
                        fontSize = 15.sp
                    )
                } else {
                    Row(verticalAlignment = Alignment.Bottom) {
                        AnimatedCountText(
                            target = report.playMinutes,
                            style = numericTextStyle(
                                TextStyle(
                                    color = DesktopColors.TextPrimary,
                                    fontSize = 80.sp,
                                    fontWeight = FontWeight.ExtraBold,
                                    letterSpacing = (-3).sp,
                                    lineHeight = 80.sp
                                )
                            )
                        )
                        Spacer(Modifier.width(8.dp))
                        Text(
                            text = strings.unitMinutes,
                            color = DesktopColors.TextPrimary.copy(alpha = 0.8f),
                            fontSize = 16.sp,
                            fontWeight = FontWeight.Medium,
                            modifier = Modifier.padding(bottom = 12.dp)
                        )
                    }
                    Spacer(Modifier.height(14.dp))
                    HeroPeriodSummary(report)
                    Spacer(Modifier.height(16.dp))
                    HeroBadgesRow(report)
                }
            }
            PeriodNavRow(
                label = state.periodLabel,
                canPrev = canPrev,
                canNext = canNext,
                onPrev = onPrev,
                onNext = onNext
            )
        }
    }
}

@Composable
private fun HeroPeriodSummary(report: com.lin0721.linmusic.feature.listendata.domain.ListenReport) {
    val strings = S.social.listenData
    val peakDay = report.dailyDurations.getOrNull(report.peakDayIndex)?.fullLabel.orEmpty()
    val topPeriod = report.timePeriods.maxByOrNull { it.minutes }?.label.orEmpty()
    val moment = if (peakDay.isNotBlank() && topPeriod.isNotBlank()) {
        strings.peakMoment(peakDay, topPeriod)
    } else {
        ""
    }
    val peakPart = if (moment.isNotBlank()) strings.heroPeakSentence(moment) else ""
    val achievementPart = if (report.achievementTitle.isNotBlank()) {
        strings.heroAchievementSentence(report.achievementTitle)
    } else {
        ""
    }
    val fullLine = listOf(peakPart, achievementPart).filter { it.isNotBlank() }.joinToString("，")
    if (fullLine.isBlank()) return

    val accentText = DesktopColors.AccentText
    val text = buildAnnotatedString {
        append(fullLine)
        if (moment.isNotBlank()) {
            val idx = fullLine.indexOf(moment)
            if (idx >= 0) {
                addStyle(SpanStyle(color = accentText), idx, idx + moment.length)
            }
        }
    }
    Text(
        text = text,
        color = DesktopColors.TextPrimary,
        fontSize = 20.sp,
        fontWeight = FontWeight.Bold,
        lineHeight = 28.sp
    )
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun HeroBadgesRow(report: com.lin0721.linmusic.feature.listendata.domain.ListenReport) {
    val strings = S.social.listenData
    FlowRow(
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        if (report.achievementTitle.isNotBlank()) {
            HeroBadge(
                text = report.achievementTitle,
                leadingIcon = {
                    Icon(
                        imageVector = MelodiaIcons.Trophy,
                        contentDescription = null,
                        tint = DesktopColors.AccentText,
                        modifier = Modifier.size(14.dp)
                    )
                }
            )
        }
        if (report.beyondPercentText.isNotBlank()) {
            HeroBadge(text = report.beyondPercentText)
        }
        if (report.songCount > 0) {
            HeroBadge(text = strings.songCount(report.songCount))
        }
    }
}

@Composable
private fun HeroBadge(
    text: String,
    leadingIcon: (@Composable () -> Unit)? = null
) {
    Row(
        modifier = Modifier
            .clip(PillShape)
            .background(HeroDarkColors.control)
            .padding(horizontal = 12.dp, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        leadingIcon?.invoke()
        Text(
            text = text,
            color = DesktopColors.TextPrimary.copy(alpha = 0.9f),
            fontSize = 12.sp,
            fontWeight = FontWeight.Medium
        )
    }
}

@Composable
internal fun ListenDataTodayHero(
    songs: List<TodaySong>,
    fadeToColor: Color,
    modifier: Modifier = Modifier
) {
    val strings = S.social.listenData
    val isEmpty = songs.isEmpty()
    val coverUrls = remember(songs) { songs.map { it.coverUrl }.filter { it.isNotBlank() }.distinct() }
    val latestSong = remember(songs) {
        songs.maxByOrNull { it.lastPlayTime }?.takeIf { it.lastPlayTime > 0 } ?: songs.firstOrNull()
    }

    HeroImmersiveShell(
        coverUrls = coverUrls,
        fadeToColor = fadeToColor,
        modifier = modifier
    ) {
        Column {
            Text(
                text = strings.tabToday,
                color = DesktopColors.TextPrimary.copy(alpha = 0.78f),
                fontSize = 13.sp,
                letterSpacing = 0.8.sp
            )
            if (isEmpty) {
                Spacer(Modifier.height(12.dp))
                Text(
                    text = strings.todayEmptyTitle,
                    color = DesktopColors.TextPrimary,
                    fontSize = 34.sp,
                    fontWeight = FontWeight.Bold
                )
                Spacer(Modifier.height(10.dp))
                Text(
                    text = strings.todayEmptySubtitle,
                    color = DesktopColors.TextPrimary.copy(alpha = 0.72f),
                    fontSize = 15.sp
                )
            } else {
                Spacer(Modifier.height(8.dp))
                Row(verticalAlignment = Alignment.Bottom) {
                    AnimatedCountText(
                        target = songs.size,
                        style = numericTextStyle(
                            TextStyle(
                                color = DesktopColors.TextPrimary,
                                fontSize = 80.sp,
                                fontWeight = FontWeight.ExtraBold,
                                letterSpacing = (-3).sp,
                                lineHeight = 80.sp
                            )
                        )
                    )
                    Spacer(Modifier.width(8.dp))
                    Text(
                        text = strings.unitSongsFallback,
                        color = DesktopColors.TextPrimary.copy(alpha = 0.8f),
                        fontSize = 16.sp,
                        fontWeight = FontWeight.Medium,
                        modifier = Modifier.padding(bottom = 12.dp)
                    )
                }
                if (latestSong != null) {
                    Spacer(Modifier.height(14.dp))
                    val line = strings.todayLatestSong(latestSong.name)
                    val accentText = DesktopColors.AccentText
                    Text(
                        text = buildAnnotatedString {
                            append(line)
                            val idx = line.indexOf(latestSong.name)
                            if (idx >= 0) {
                                addStyle(SpanStyle(color = accentText), idx, idx + latestSong.name.length)
                            }
                        },
                        color = DesktopColors.TextPrimary,
                        fontSize = 20.sp,
                        fontWeight = FontWeight.Bold
                    )
                }
            }
        }
    }
}

@Composable
internal fun ListenDataYearHero(
    state: ListenDataContent.Year,
    fadeToColor: Color,
    modifier: Modifier = Modifier
) {
    val strings = S.social.listenData
    val current = state.currentYearStat
    val previous = state.previousYearStat
    val isEmpty = state.stats.isEmpty() || current == null

    // 年度接口不返回封面，仅使用暗黑沉浸底
    HeroImmersiveShell(
        coverUrls = emptyList(),
        fadeToColor = fadeToColor,
        modifier = modifier
    ) {
        Column {
            if (state.displayYear > 0) {
                Text(
                    text = strings.yearHeroTitle(state.displayYear),
                    color = DesktopColors.TextPrimary.copy(alpha = 0.78f),
                    fontSize = 13.sp,
                    letterSpacing = 0.8.sp
                )
            }
            if (isEmpty) {
                Spacer(Modifier.height(12.dp))
                Text(
                    text = strings.yearEmptyTitle,
                    color = DesktopColors.TextPrimary,
                    fontSize = 34.sp,
                    fontWeight = FontWeight.Bold
                )
            } else {
                Spacer(Modifier.height(8.dp))
                Row(verticalAlignment = Alignment.Bottom) {
                    AnimatedCountText(
                        target = (current.durationSeconds / 3600L).toInt(),
                        style = numericTextStyle(
                            TextStyle(
                                color = DesktopColors.TextPrimary,
                                fontSize = 80.sp,
                                fontWeight = FontWeight.ExtraBold,
                                letterSpacing = (-3).sp,
                                lineHeight = 80.sp
                            )
                        )
                    )
                    Spacer(Modifier.width(8.dp))
                    Text(
                        text = strings.unitHours,
                        color = DesktopColors.TextPrimary.copy(alpha = 0.8f),
                        fontSize = 16.sp,
                        fontWeight = FontWeight.Medium,
                        modifier = Modifier.padding(bottom = 12.dp)
                    )
                }
                Spacer(Modifier.height(14.dp))
                val summaryParts = buildList {
                    if (previous != null) {
                        val diffText = state.vsPreviousPercent?.let {
                            val sign = if (it >= 0) "+" else ""
                            "$sign$it%"
                        } ?: toHoursText(abs(current.durationSeconds - previous.durationSeconds)) + " ${strings.unitHours}"
                        add("${strings.vsPreviousYear(previous.year)} $diffText")
                    }
                    if (current.playCount > 0) {
                        add(strings.playCountText(current.playCount))
                    }
                }
                if (summaryParts.isNotEmpty()) {
                    Text(
                        text = summaryParts.joinToString(" · "),
                        color = DesktopColors.TextPrimary.copy(alpha = 0.9f),
                        fontSize = 19.sp,
                        fontWeight = FontWeight.Bold,
                        style = numericTextStyle()
                    )
                }
            }
        }
    }
}

@Composable
private fun HeroImmersiveShell(
    coverUrls: List<String>,
    fadeToColor: Color,
    modifier: Modifier = Modifier,
    content: @Composable () -> Unit
) {
    ImmersiveTheme {
        val baseFill = HeroDarkColors.base
        Box(
            modifier = modifier
                .fillMaxWidth()
                .height(ListenDataHeroHeight)
                .clipToBounds()
                .background(baseFill)
        ) {
            if (coverUrls.isNotEmpty()) {
                CoverWallBackdrop(coverUrls = coverUrls)
                Box(
                    Modifier
                        .fillMaxSize()
                        .background(
                            Brush.verticalGradient(
                                0f to baseFill.copy(alpha = 0.54f),
                                0.45f to baseFill.copy(alpha = 0.72f),
                                0.82f to fadeToColor.copy(alpha = 0.94f),
                                1f to fadeToColor
                            )
                        )
                )
            } else {
                Box(
                    Modifier
                        .fillMaxSize()
                        .background(
                            Brush.verticalGradient(
                                0f to baseFill.copy(alpha = 0.92f),
                                0.68f to fadeToColor.copy(alpha = 0.85f),
                                1f to fadeToColor
                            )
                        )
                )
            }
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(
                        start = ListenDataPagePadding,
                        end = ListenDataPagePadding,
                        top = 80.dp,
                        bottom = 32.dp
                    ),
                contentAlignment = Alignment.BottomStart
            ) {
                content()
            }
        }
    }
}

@Composable
private fun CoverWallBackdrop(coverUrls: List<String>) {
    val motion = LocalUiMotion.current
    val uiHidden by AppVisibility.uiHidden.collectAsState()
    val animateDrift = motion.enabled && !uiHidden

    val enterProgress = remember(coverUrls) { Animatable(if (motion.enabled) 0f else 1f) }
    LaunchedEffect(coverUrls, motion.enabled) {
        if (motion.enabled) {
            enterProgress.snapTo(0f)
            enterProgress.animateTo(1f, tween(WALL_ENTER_MS))
        } else {
            enterProgress.snapTo(1f)
        }
    }

    val driftFraction = if (animateDrift) {
        val transition = rememberInfiniteTransition(label = "coverWallDrift")
        transition.animateFloat(
            initialValue = 0f,
            targetValue = 1f,
            animationSpec = infiniteRepeatable(
                animation = tween(durationMillis = WALL_DRIFT_MS, easing = LinearEasing),
                repeatMode = RepeatMode.Reverse
            ),
            label = "coverWallOffset"
        ).value
    } else {
        0f
    }

    val tiled = remember(coverUrls) {
        List(WALL_TILE_COUNT) { idx -> coverUrls[idx % coverUrls.size] }
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .graphicsLayer {
                scaleX = 1.14f
                scaleY = 1.14f
                translationX = -driftFraction * size.width * 0.035f
                translationY = -driftFraction * size.height * 0.05f
            }
    ) {
        Column(modifier = Modifier.fillMaxSize()) {
            for (row in 0 until WALL_ROWS) {
                Row(modifier = Modifier.fillMaxWidth()) {
                    for (col in 0 until WALL_COLUMNS) {
                        val idx = row * WALL_COLUMNS + col
                        val p = itemProgress(enterProgress.value, (idx * 7) % WALL_TILE_COUNT, WALL_TILE_COUNT)
                        AsyncImage(
                            model = sizedCoverUrl(tiled[idx], 160),
                            contentDescription = null,
                            contentScale = ContentScale.Crop,
                            modifier = Modifier
                                .weight(1f)
                                .aspectRatio(1f)
                                .graphicsLayer {
                                    alpha = 0.62f * p
                                    val s = 1.16f - 0.16f * p
                                    scaleX = s
                                    scaleY = s
                                }
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun PeriodNavRow(
    label: String,
    canPrev: Boolean,
    canNext: Boolean,
    onPrev: () -> Unit,
    onNext: () -> Unit
) {
    val strings = S.social.listenData
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        HeroIconCircleButton(
            enabled = canPrev,
            contentDescription = strings.prevPeriodDesc,
            onClick = onPrev
        ) {
            Icon(MelodiaIcons.ChevronLeft, strings.prevPeriodDesc, tint = DesktopColors.TextPrimary, modifier = Modifier.size(18.dp))
        }
        Text(
            text = label,
            color = DesktopColors.TextPrimary.copy(alpha = 0.85f),
            fontSize = 13.sp,
            style = numericTextStyle()
        )
        HeroIconCircleButton(
            enabled = canNext,
            contentDescription = strings.nextPeriodDesc,
            onClick = onNext
        ) {
            Icon(MelodiaIcons.ChevronRight, strings.nextPeriodDesc, tint = DesktopColors.TextPrimary, modifier = Modifier.size(18.dp))
        }
    }
}

@Composable
private fun HeroIconCircleButton(
    enabled: Boolean,
    contentDescription: String,
    onClick: () -> Unit,
    content: @Composable () -> Unit
) {
    val interaction = remember { MutableInteractionSource() }
    val hovered by interaction.collectIsHoveredAsState()
    val bg = when {
        !enabled -> HeroDarkColors.control.copy(alpha = 0.45f)
        hovered -> HeroDarkColors.controlHover
        else -> HeroDarkColors.control
    }
    Box(
        modifier = Modifier
            .size(32.dp)
            .clip(CircleShape)
            .background(bg)
            .then(if (enabled) Modifier.hoverable(interaction).pointerHoverIcon(PointerIcon.Hand) else Modifier)
            .clickable(enabled = enabled, onClickLabel = contentDescription, onClick = onClick),
        contentAlignment = Alignment.Center
    ) {
        Box(Modifier.graphicsLayer { this.alpha = if (enabled) 1f else 0.4f }) {
            content()
        }
    }
}

@Composable
internal fun AnimatedCountText(
    target: Int,
    style: TextStyle,
    modifier: Modifier = Modifier,
    formatter: (Int) -> String = { it.toString() }
) {
    val motion = LocalUiMotion.current
    var previous by remember { mutableFloatStateOf(0f) }
    val anim = remember { Animatable(if (motion.enabled) 0f else target.toFloat()) }

    LaunchedEffect(target, motion.enabled) {
        if (!motion.enabled) {
            anim.snapTo(target.toFloat())
        } else {
            anim.snapTo(previous)
            anim.animateTo(target.toFloat(), tween(COUNT_UP_MS, easing = EaseOutExpo))
        }
        previous = target.toFloat()
    }

    Text(
        text = formatter(anim.value.roundToInt()),
        style = style,
        modifier = modifier
    )
}

@Composable
internal fun rememberSectionEnterProgress(key: Any): Float {
    val motion = LocalUiMotion.current
    val anim = remember(key) { Animatable(if (motion.enabled) 0f else 1f) }
    LaunchedEffect(key, motion.enabled) {
        if (motion.enabled && anim.value < 1f) {
            anim.animateTo(1f, motion.tween(DataEnterDurationMs))
        } else if (!motion.enabled) {
            anim.snapTo(1f)
        }
    }
    return anim.value
}
