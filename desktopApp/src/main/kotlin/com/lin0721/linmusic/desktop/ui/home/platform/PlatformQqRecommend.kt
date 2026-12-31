package com.lin0721.linmusic.desktop.ui.home.platform

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.lin0721.linmusic.core.i18n.S
import com.lin0721.linmusic.core.platform.repository.UnifiedDailySong
import com.lin0721.linmusic.core.ui.icons.MelodiaIcons
import com.lin0721.linmusic.core.ui.icons.Play
import com.lin0721.linmusic.desktop.ui.components.Cover
import com.lin0721.linmusic.desktop.ui.components.LocalUiMotion
import com.lin0721.linmusic.desktop.ui.theme.DesktopColors
import kotlinx.coroutines.launch
import java.time.LocalDate

private const val QQ_DAILY_COLLAPSED = 12

@Composable
internal fun QqDailySection(
    isLoggedIn: Boolean,
    dailySongs: List<UnifiedDailySong>,
    isWide: Boolean,
    onLoginClick: () -> Unit,
    onRetry: () -> Unit,
    onOpenDaily: () -> Unit,
    onPlayDaily: (Int) -> Unit,
    modifier: Modifier = Modifier,
    listState: LazyListState? = null
) {
    var expanded by remember { mutableStateOf(false) }
    val expandState = rememberExpandState(expanded)
    val scope = rememberCoroutineScope()
    val motion = LocalUiMotion.current
    val today = remember(dailySongs) { LocalDate.now() }
    val columns = if (isWide) 6 else 4

    val dateBlock: @Composable (Modifier) -> Unit = { m ->
        Column(
            m.clickable(enabled = isLoggedIn, onClick = onOpenDaily),
            verticalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            NumericBadgeText(
                text = today.dayOfMonth.toString(),
                color = DesktopColors.Accent,
                fontSize = if (isWide) 150.sp else 92.sp,
                fontWeight = FontWeight.ExtraBold
            )
            Text(
                text = S.home.dailyRecommendTitle,
                color = DesktopColors.TextPrimary,
                fontSize = if (isWide) 32.sp else 24.sp,
                lineHeight = if (isWide) 38.sp else 29.sp,
                fontWeight = FontWeight.ExtraBold
            )
            Text(
                text = if (!isLoggedIn) {
                    S.home.qqDailyLoginPrompt
                } else {
                    S.home.dailyDateWeekdayCount(
                        today.monthValue,
                        today.dayOfMonth,
                        S.home.weekdayShort(today.dayOfWeek.value),
                        dailySongs.size
                    )
                },
                color = DesktopColors.TextGray,
                fontSize = 14.sp,
                lineHeight = 19.sp
            )
            Spacer(Modifier.height(4.dp))
            if (!isLoggedIn) {
                PlatformActionPillButton(text = S.home.goToLogin, onClick = onLoginClick)
            } else {
                PlatformActionPillButton(
                    text = S.home.playAll,
                    leadingIcon = MelodiaIcons.Play,
                    onClick = { onPlayDaily(0) }
                )
            }
        }
    }

    val wallContent: @Composable (Modifier) -> Unit = { m ->
        when {
            !isLoggedIn -> {
                Row(m, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    repeat(columns) {
                        Box(
                            Modifier
                                .weight(1f)
                                .aspectRatio(1f)
                                .clip(RoundedCornerShape(PlatformInnerRadius))
                                .background(DesktopColors.CardSurface.copy(alpha = 0.65f))
                        )
                    }
                }
            }
            dailySongs.isEmpty() -> {
                PlatformInlineEmpty(S.home.emptyContent, onRetry = onRetry, modifier = m)
            }
            else -> {
                val head = dailySongs.take(QQ_DAILY_COLLAPSED)
                val extra = dailySongs.drop(QQ_DAILY_COLLAPSED)
                Column(m) {
                    QqDailyWallRows(head, columns, indexOffset = 0, onPlayDaily = onPlayDaily)
                    if (extra.isNotEmpty()) {
                        PlatformExpandable(expandState) {
                            Column {
                                Spacer(Modifier.height(10.dp))
                                QqDailyWallRows(extra, columns, indexOffset = QQ_DAILY_COLLAPSED, onPlayDaily = onPlayDaily)
                            }
                        }
                        Box(Modifier.fillMaxWidth().padding(top = 10.dp), contentAlignment = Alignment.Center) {
                            TextButton(onClick = {
                                val next = !expanded
                                expanded = next
                                if (!next && listState != null && (listState.firstVisibleItemIndex > 0 || listState.firstVisibleItemScrollOffset > 0)) {
                                    scope.launch { motion.scrollToItem(listState, 0) }
                                }
                            }) {
                                PlatformContentSwitch(targetState = expanded) { isExp ->
                                    Text(
                                        text = if (isExp) S.home.collapse else S.home.expandAllSongs(dailySongs.size),
                                        color = DesktopColors.TextGray,
                                        fontSize = 12.sp
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    if (isWide) {
        Row(
            modifier = modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(24.dp),
            verticalAlignment = Alignment.Top
        ) {
            dateBlock(Modifier.width(210.dp))
            wallContent(Modifier.weight(1f))
        }
    } else {
        Column(modifier = modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(14.dp)) {
            dateBlock(Modifier.fillMaxWidth())
            wallContent(Modifier.fillMaxWidth())
        }
    }
}

@Composable
private fun QqDailyWallRows(
    songs: List<UnifiedDailySong>,
    columns: Int,
    indexOffset: Int,
    onPlayDaily: (Int) -> Unit
) {
    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        songs.chunked(columns).forEachIndexed { rowIdx, row ->
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                row.forEachIndexed { colIdx, item ->
                    val idx = indexOffset + rowIdx * columns + colIdx
                    Column(
                        modifier = Modifier
                            .weight(1f)
                            .clip(RoundedCornerShape(PlatformInnerRadius))
                            .clickable { onPlayDaily(idx) },
                        verticalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        Cover(
                            url = item.track.coverUrl,
                            size = 120.dp,
                            shape = RoundedCornerShape(PlatformInnerRadius),
                            modifier = Modifier.fillMaxWidth().aspectRatio(1f)
                        )
                        Text(
                            text = item.track.name,
                            color = DesktopColors.TextPrimary,
                            fontSize = 12.sp,
                            fontWeight = FontWeight.Medium,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        Text(
                            text = item.track.artistNames,
                            color = DesktopColors.TextGray,
                            fontSize = 11.sp,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
                repeat(columns - row.size) { Spacer(Modifier.weight(1f)) }
            }
        }
    }
}
