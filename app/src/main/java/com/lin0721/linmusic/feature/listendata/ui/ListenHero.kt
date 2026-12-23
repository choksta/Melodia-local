package com.lin0721.linmusic.feature.listendata.ui

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.LocalTextStyle
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.scale
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil3.compose.SubcomposeAsyncImage
import com.lin0721.linmusic.core.i18n.S
import com.lin0721.linmusic.core.ui.icons.ChevronLeft
import com.lin0721.linmusic.core.ui.icons.ChevronRight
import com.lin0721.linmusic.core.ui.icons.MelodiaIcons
import com.lin0721.linmusic.core.ui.icons.Trophy
import com.lin0721.linmusic.core.ui.interaction.pressable
import com.lin0721.linmusic.core.ui.theme.HeroDarkColors
import com.lin0721.linmusic.core.ui.theme.ImmersiveTheme
import com.lin0721.linmusic.core.ui.theme.LocalUiMotion
import com.lin0721.linmusic.core.ui.theme.MelodiaColors
import com.lin0721.linmusic.core.ui.theme.MelodiaPress
import com.lin0721.linmusic.core.ui.theme.MelodiaSpacing
import com.lin0721.linmusic.core.ui.theme.PillRadius
import com.lin0721.linmusic.core.ui.theme.melodiaNumberStyle
import com.lin0721.linmusic.feature.listendata.domain.ListenReport
import com.lin0721.linmusic.feature.listendata.domain.TodaySong
import com.lin0721.linmusic.feature.listendata.domain.YearStat
import com.lin0721.linmusic.feature.listendata.domain.toHours
import kotlin.math.roundToInt

private const val WALL_COLUMNS = 5
private const val WALL_ROWS = 5
private const val WALL_TILE_COUNT = WALL_COLUMNS * WALL_ROWS
private const val HERO_TOP_CLEARANCE_DP = 118
private const val HERO_MIN_HEIGHT_DP = 360
private const val NUMBER_ROLL_DURATION_MS = 850
private const val WALL_DRIFT_DURATION_MS = 38_000

// 数字从旧值平滑滚动到新值；关闭动效时直接落到目标值
@Composable
fun AnimatedCountText(
    target: Int,
    modifier: Modifier = Modifier,
    fontSize: androidx.compose.ui.unit.TextUnit,
    fontWeight: FontWeight = FontWeight.ExtraBold,
    color: Color = MaterialTheme.colorScheme.onSurface,
    letterSpacing: androidx.compose.ui.unit.TextUnit = (-2).sp,
    lineHeight: androidx.compose.ui.unit.TextUnit = fontSize
) {
    val motion = LocalUiMotion.current
    val animatable = remember { Animatable(if (motion.enabled) 0f else target.toFloat()) }

    LaunchedEffect(target, motion.enabled) {
        if (!motion.enabled) {
            animatable.snapTo(target.toFloat())
        } else {
            animatable.animateTo(
                targetValue = target.toFloat(),
                animationSpec = motion.tween(NUMBER_ROLL_DURATION_MS, easing = FastOutSlowInEasing)
            )
        }
    }

    Text(
        text = animatable.value.roundToInt().toString(),
        style = melodiaNumberStyle(
            LocalTextStyle.current.copy(
                fontSize = fontSize,
                fontWeight = fontWeight,
                color = color,
                letterSpacing = letterSpacing,
                lineHeight = lineHeight
            )
        ),
        maxLines = 1,
        modifier = modifier
    )
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun PeriodHero(
    report: ListenReport?,
    periodLabel: String,
    canPrev: Boolean,
    canNext: Boolean,
    onPrevPeriod: () -> Unit,
    onNextPeriod: () -> Unit,
    progress: Float,
    modifier: Modifier = Modifier
) {
    val ld = S.social.listenData
    val outerPageFill = MelodiaColors.PageFill
    val wallUrls = report?.wallpaperUrls.orEmpty().filter { it.isNotBlank() }

    ImmersiveTheme(base = HeroDarkColors.base) {
        val heroBg = HeroDarkColors.base
        val onHero = MelodiaColors.OnPlayer
        val onHeroSecondary = MelodiaColors.OnCoverSecondary
        val onHeroAccent = MelodiaColors.OnCoverAccent

        Box(
            modifier = modifier
                .fillMaxWidth()
                .heightIn(min = HERO_MIN_HEIGHT_DP.dp)
                .clipToBounds()
                .background(heroBg)
        ) {
            if (wallUrls.isNotEmpty()) {
                AnimatedCoverWall(urls = wallUrls, progress = progress)
            }
            HeroShadeOverlay(
                baseFill = heroBg,
                bottomPageFill = outerPageFill,
                hasWall = wallUrls.isNotEmpty()
            )

            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .statusBarsPadding()
                    .padding(
                        start = MelodiaSpacing.md + MelodiaSpacing.xs,
                        end = MelodiaSpacing.md + MelodiaSpacing.xs,
                        top = HERO_TOP_CLEARANCE_DP.dp,
                        bottom = MelodiaSpacing.lg
                    ),
                verticalArrangement = Arrangement.Bottom
            ) {
                PeriodNavRow(
                    periodLabel = periodLabel,
                    canPrev = canPrev,
                    canNext = canNext,
                    onPrevPeriod = onPrevPeriod,
                    onNextPeriod = onNextPeriod,
                    textColor = onHero
                )

                Spacer(Modifier.height(MelodiaSpacing.md))

                if (report != null && !report.isEmpty) {
                    val bigAlpha = itemProgress(progress, 0, 3)
                    val textAlpha = itemProgress(progress, 1, 3)
                    val badgeAlpha = itemProgress(progress, 2, 3)

                    Row(
                        verticalAlignment = Alignment.Bottom,
                        modifier = Modifier
                            .graphicsLayer {
                                alpha = bigAlpha
                                translationY = (1f - bigAlpha) * 18f
                            }
                    ) {
                        AnimatedCountText(
                            target = report.playMinutes,
                            fontSize = 68.sp,
                            color = onHero,
                            letterSpacing = (-3).sp
                        )
                        Text(
                            text = ld.unitMinutes,
                            color = onHeroSecondary,
                            fontSize = 16.sp,
                            fontWeight = FontWeight.Medium,
                            modifier = Modifier.padding(start = MelodiaSpacing.sm, bottom = 10.dp)
                        )
                    }

                    val peakMomentText = remember(report, ld) {
                        val peakDay = report.dailyDurations.getOrNull(report.peakDayIndex)?.fullLabel.orEmpty()
                        val topPeriod = report.timePeriods.maxByOrNull { it.minutes }?.label.orEmpty()
                        if (peakDay.isNotBlank() && topPeriod.isNotBlank()) {
                            ld.peakMoment(peakDay, topPeriod)
                        } else {
                            ""
                        }
                    }

                    if (peakMomentText.isNotBlank() || report.achievementTitle.isNotBlank()) {
                        val headline = remember(peakMomentText, report.achievementTitle, ld, onHero, onHeroAccent) {
                            buildAnnotatedString {
                                if (peakMomentText.isNotBlank()) {
                                    val full = ld.heroPeakSentence(peakMomentText)
                                    val start = full.indexOf(peakMomentText)
                                    if (start >= 0) {
                                        append(full.substring(0, start))
                                        withStyle(SpanStyle(color = onHeroAccent)) {
                                            append(peakMomentText)
                                        }
                                        append(full.substring(start + peakMomentText.length))
                                    } else {
                                        append(full)
                                    }
                                }
                                if (report.achievementTitle.isNotBlank()) {
                                    if (peakMomentText.isNotBlank()) append('\n')
                                    append(ld.heroAchievementSentence(report.achievementTitle))
                                }
                            }
                        }
                        Text(
                            text = headline,
                            color = onHero,
                            fontSize = 19.sp,
                            fontWeight = FontWeight.Bold,
                            lineHeight = 27.sp,
                            modifier = Modifier
                                .padding(top = MelodiaSpacing.md)
                                .graphicsLayer {
                                    alpha = textAlpha
                                    translationY = (1f - textAlpha) * 16f
                                }
                        )
                    }

                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(MelodiaSpacing.sm),
                        verticalArrangement = Arrangement.spacedBy(MelodiaSpacing.sm),
                        modifier = Modifier
                            .padding(top = MelodiaSpacing.md)
                            .graphicsLayer {
                                alpha = badgeAlpha
                                translationY = (1f - badgeAlpha) * 14f
                            }
                    ) {
                        if (report.achievementTitle.isNotBlank()) {
                            HeroBadge(
                                text = report.achievementTitle,
                                icon = MelodiaIcons.Trophy,
                                contentColor = onHero,
                                iconTint = onHeroAccent
                            )
                        }
                        if (report.beyondPercentText.isNotBlank()) {
                            HeroBadge(
                                text = report.beyondPercentText,
                                contentColor = onHero
                            )
                        }
                        if (report.songCount > 0) {
                            HeroBadge(
                                text = ld.songCount(report.songCount),
                                contentColor = onHero
                            )
                        }
                    }
                } else {
                    Text(
                        text = ld.periodEmptyTitle,
                        color = onHero,
                        fontSize = 24.sp,
                        fontWeight = FontWeight.Bold
                    )
                    Text(
                        text = ld.periodEmptySubtitle,
                        color = onHeroSecondary,
                        fontSize = 14.sp,
                        modifier = Modifier.padding(top = MelodiaSpacing.sm)
                    )
                }
            }
        }
    }
}

@Composable
fun TodayHero(
    songs: List<TodaySong>,
    progress: Float,
    modifier: Modifier = Modifier
) {
    val ld = S.social.listenData
    val outerPageFill = MelodiaColors.PageFill
    val latestSong = remember(songs) {
        songs.maxByOrNull { it.lastPlayTime }?.takeIf { it.lastPlayTime > 0L } ?: songs.firstOrNull()
    }
    val wallUrls = remember(songs) {
        songs.map { it.coverUrl }.filter { it.isNotBlank() }.distinct()
    }

    ImmersiveTheme(base = HeroDarkColors.base) {
        val heroBg = HeroDarkColors.base
        val onHero = MelodiaColors.OnPlayer
        val onHeroSecondary = MelodiaColors.OnCoverSecondary
        val onHeroAccent = MelodiaColors.OnCoverAccent

        Box(
            modifier = modifier
                .fillMaxWidth()
                .heightIn(min = 320.dp)
                .clipToBounds()
                .background(heroBg)
        ) {
            if (wallUrls.isNotEmpty()) {
                AnimatedCoverWall(urls = wallUrls, progress = progress)
            }
            HeroShadeOverlay(
                baseFill = heroBg,
                bottomPageFill = outerPageFill,
                hasWall = wallUrls.isNotEmpty()
            )

            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .statusBarsPadding()
                    .padding(
                        start = MelodiaSpacing.md + MelodiaSpacing.xs,
                        end = MelodiaSpacing.md + MelodiaSpacing.xs,
                        top = HERO_TOP_CLEARANCE_DP.dp,
                        bottom = MelodiaSpacing.lg
                    ),
                verticalArrangement = Arrangement.Bottom
            ) {
                Text(
                    text = ld.todayPlayLabel,
                    color = onHeroSecondary,
                    fontSize = 13.sp,
                    letterSpacing = 0.6.sp
                )
                Row(
                    verticalAlignment = Alignment.Bottom,
                    modifier = Modifier.padding(top = MelodiaSpacing.sm)
                ) {
                    AnimatedCountText(
                        target = songs.size,
                        fontSize = 68.sp,
                        color = onHero,
                        letterSpacing = (-3).sp
                    )
                    Text(
                        text = ld.unitSongsFallback,
                        color = onHeroSecondary,
                        fontSize = 16.sp,
                        fontWeight = FontWeight.Medium,
                        modifier = Modifier.padding(start = MelodiaSpacing.sm, bottom = 10.dp)
                    )
                }
                if (latestSong != null && latestSong.name.isNotBlank()) {
                    val headline = remember(latestSong.name, ld, onHeroAccent) {
                        val full = ld.todayLatestSong(latestSong.name)
                        val start = full.indexOf(latestSong.name)
                        buildAnnotatedString {
                            if (start >= 0) {
                                append(full.substring(0, start))
                                withStyle(SpanStyle(color = onHeroAccent)) {
                                    append(latestSong.name)
                                }
                                append(full.substring(start + latestSong.name.length))
                            } else {
                                append(full)
                            }
                        }
                    }
                    Text(
                        text = headline,
                        color = onHero,
                        fontSize = 18.sp,
                        fontWeight = FontWeight.Bold,
                        lineHeight = 25.sp,
                        modifier = Modifier.padding(top = MelodiaSpacing.md)
                    )
                }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun YearHero(
    displayYear: Int,
    currentStat: YearStat?,
    previousStat: YearStat?,
    vsPreviousPercent: Int?,
    progress: Float,
    modifier: Modifier = Modifier
) {
    val ld = S.social.listenData
    val outerPageFill = MelodiaColors.PageFill
    val hours = currentStat?.let { toHours(it.durationSeconds).toInt() } ?: 0

    // 年度接口无封面数据，采用暗黑沉浸铺底
    ImmersiveTheme(base = HeroDarkColors.base) {
        val heroBg = HeroDarkColors.base
        val onHero = MelodiaColors.OnPlayer
        val onHeroSecondary = MelodiaColors.OnCoverSecondary
        val onHeroAccent = MelodiaColors.OnCoverAccent

        Box(
            modifier = modifier
                .fillMaxWidth()
                .heightIn(min = 310.dp)
                .clipToBounds()
                .background(heroBg)
        ) {
            HeroShadeOverlay(
                baseFill = heroBg,
                bottomPageFill = outerPageFill,
                hasWall = false
            )

            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .statusBarsPadding()
                    .padding(
                        start = MelodiaSpacing.md + MelodiaSpacing.xs,
                        end = MelodiaSpacing.md + MelodiaSpacing.xs,
                        top = HERO_TOP_CLEARANCE_DP.dp,
                        bottom = MelodiaSpacing.lg
                    ),
                verticalArrangement = Arrangement.Bottom
            ) {
                val eyebrowAlpha = itemProgress(progress, 0, 3)
                val bigAlpha = itemProgress(progress, 1, 3)
                val badgeAlpha = itemProgress(progress, 2, 3)

                if (displayYear > 0) {
                    Text(
                        text = ld.yearHeroTitle(displayYear),
                        color = onHeroSecondary,
                        fontSize = 13.sp,
                        letterSpacing = 0.6.sp,
                        modifier = Modifier.graphicsLayer { alpha = eyebrowAlpha }
                    )
                }

                Row(
                    verticalAlignment = Alignment.Bottom,
                    modifier = Modifier
                        .padding(top = MelodiaSpacing.sm)
                        .graphicsLayer {
                            alpha = bigAlpha
                            translationY = (1f - bigAlpha) * 16f
                        }
                ) {
                    AnimatedCountText(
                        target = hours,
                        fontSize = 68.sp,
                        color = onHero,
                        letterSpacing = (-3).sp
                    )
                    Text(
                        text = ld.unitHours,
                        color = onHeroSecondary,
                        fontSize = 16.sp,
                        fontWeight = FontWeight.Medium,
                        modifier = Modifier.padding(start = MelodiaSpacing.sm, bottom = 10.dp)
                    )
                }

                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(MelodiaSpacing.sm),
                    verticalArrangement = Arrangement.spacedBy(MelodiaSpacing.sm),
                    modifier = Modifier
                        .padding(top = MelodiaSpacing.md)
                        .graphicsLayer {
                            alpha = badgeAlpha
                            translationY = (1f - badgeAlpha) * 12f
                        }
                ) {
                    if (currentStat != null && currentStat.playCount > 0) {
                        HeroBadge(
                            text = ld.playCountText(currentStat.playCount),
                            contentColor = onHero
                        )
                    }
                    if (previousStat != null && vsPreviousPercent != null) {
                        val sign = if (vsPreviousPercent >= 0) "+" else ""
                        HeroBadge(
                            text = "${ld.vsPreviousYear(previousStat.year)} $sign$vsPreviousPercent%",
                            contentColor = onHero
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun PeriodNavRow(
    periodLabel: String,
    canPrev: Boolean,
    canNext: Boolean,
    onPrevPeriod: () -> Unit,
    onNextPeriod: () -> Unit,
    textColor: Color
) {
    val ld = S.social.listenData
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(MelodiaSpacing.sm)
    ) {
        PeriodArrowButton(
            icon = MelodiaIcons.ChevronLeft,
            contentDescription = ld.prevPeriodDesc,
            enabled = canPrev,
            tint = textColor,
            onClick = onPrevPeriod
        )
        Text(
            text = periodLabel,
            style = melodiaNumberStyle(
                LocalTextStyle.current.copy(
                    color = textColor.copy(alpha = 0.88f),
                    fontSize = 13.sp,
                    fontWeight = FontWeight.Medium
                )
            ),
            maxLines = 1
        )
        PeriodArrowButton(
            icon = MelodiaIcons.ChevronRight,
            contentDescription = ld.nextPeriodDesc,
            enabled = canNext,
            tint = textColor,
            onClick = onNextPeriod
        )
    }
}

@Composable
private fun PeriodArrowButton(
    icon: ImageVector,
    contentDescription: String,
    enabled: Boolean,
    tint: Color,
    onClick: () -> Unit
) {
    Box(
        modifier = Modifier
            .size(32.dp)
            .alpha(if (enabled) 1f else 0.28f)
            .clip(CircleShape)
            .background(HeroDarkColors.control)
            .then(if (enabled) Modifier.pressable(MelodiaPress.Icon, onClick = onClick) else Modifier),
        contentAlignment = Alignment.Center
    ) {
        Icon(
            imageVector = icon,
            contentDescription = contentDescription,
            tint = tint,
            modifier = Modifier.size(18.dp)
        )
    }
}

@Composable
private fun HeroBadge(
    text: String,
    contentColor: Color,
    icon: ImageVector? = null,
    iconTint: Color = contentColor
) {
    val shape = RoundedCornerShape(PillRadius)

    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(MelodiaSpacing.xs + 2.dp),
        modifier = Modifier
            .clip(shape)
            .background(HeroDarkColors.control)
            .padding(horizontal = 12.dp, vertical = 6.dp)
    ) {
        if (icon != null) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = iconTint,
                modifier = Modifier.size(13.dp)
            )
        }
        Text(
            text = text,
            color = contentColor.copy(alpha = 0.9f),
            fontSize = 12.sp,
            fontWeight = FontWeight.Medium,
            maxLines = 1
        )
    }
}

@Composable
private fun BoxScope.AnimatedCoverWall(urls: List<String>, progress: Float) {
    val motion = LocalUiMotion.current
    val driftFraction = if (motion.enabled) {
        val transition = rememberInfiniteTransition(label = "listen_wall_drift")
        val value by transition.animateFloat(
            initialValue = 0f,
            targetValue = 1f,
            animationSpec = infiniteRepeatable(
                animation = tween(WALL_DRIFT_DURATION_MS, easing = LinearEasing),
                repeatMode = RepeatMode.Reverse
            ),
            label = "listen_wall_offset"
        )
        value
    } else {
        0f
    }

    Column(
        modifier = Modifier
            .matchParentSize()
            .scale(1.12f)
            .graphicsLayer {
                translationX = -driftFraction * 18f
                translationY = -driftFraction * 24f
            }
    ) {
        for (row in 0 until WALL_ROWS) {
            Row(modifier = Modifier.fillMaxWidth()) {
                for (col in 0 until WALL_COLUMNS) {
                    val index = row * WALL_COLUMNS + col
                    val tileProgress = itemProgress(progress, index, WALL_TILE_COUNT)
                    val url = urls[index % urls.size]
                    SubcomposeAsyncImage(
                        model = "$url?param=200y200",
                        contentDescription = null,
                        contentScale = ContentScale.Crop,
                        loading = {},
                        error = {},
                        modifier = Modifier
                            .weight(1f)
                            .aspectRatio(1f)
                            .graphicsLayer {
                                alpha = tileProgress * 0.62f
                                val s = 1f + (1f - tileProgress) * 0.14f
                                scaleX = s
                                scaleY = s
                            }
                    )
                }
            }
        }
    }
}

@Composable
private fun BoxScope.HeroShadeOverlay(
    baseFill: Color,
    bottomPageFill: Color,
    hasWall: Boolean
) {
    if (hasWall) {
        Box(
            modifier = Modifier
                .matchParentSize()
                .background(
                    Brush.verticalGradient(
                        0f to baseFill.copy(alpha = 0.56f),
                        0.45f to baseFill.copy(alpha = 0.72f),
                        0.82f to baseFill.copy(alpha = 0.94f),
                        1f to bottomPageFill
                    )
                )
        )
    } else {
        Box(
            modifier = Modifier
                .matchParentSize()
                .background(
                    Brush.verticalGradient(
                        0f to baseFill.copy(alpha = 0.92f),
                        0.65f to baseFill.copy(alpha = 0.96f),
                        1f to bottomPageFill
                    )
                )
        )
    }
}
