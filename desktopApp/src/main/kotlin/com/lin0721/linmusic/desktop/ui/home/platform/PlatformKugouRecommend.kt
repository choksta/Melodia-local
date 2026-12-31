package com.lin0721.linmusic.desktop.ui.home.platform

import androidx.compose.animation.core.MutableTransitionState
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.Saver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.lin0721.linmusic.core.i18n.S
import com.lin0721.linmusic.core.platform.repository.UnifiedDailySong
import com.lin0721.linmusic.core.player.PersonalFmMode
import com.lin0721.linmusic.desktop.ui.components.LocalUiMotion
import com.lin0721.linmusic.desktop.ui.theme.DesktopColors
import com.lin0721.linmusic.feature.home.ui.PlatformPersonalFmUiState
import com.lin0721.linmusic.feature.music.ui.PlatformStyleRecommendUiState
import com.lin0721.linmusic.feature.music.ui.PlatformStyleSongsState
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import java.time.LocalDate

// 收起时单列 6 首、双列 10 首，两种排法都和右侧私人 FM 差不多高
private const val KUGOU_DAILY_COLLAPSED_SINGLE = 6
private const val KUGOU_DAILY_COLLAPSED_DOUBLE = 10

// 内容区达到此宽度时每日推荐排两列，扣掉右侧私人 FM 后每列仍有约 310dp
internal val KugouTwoColumnBreakpoint = 1000.dp
private val FmCardWidth = 300.dp
private val HeroGap = 28.dp

@Composable
internal fun KugouHeroSection(
    isWide: Boolean,
    dailyColumns: Int,
    dailySongs: List<UnifiedDailySong>,
    styleState: PlatformStyleRecommendUiState,
    fmState: PlatformPersonalFmUiState,
    isFmLiked: Boolean,
    positionFlow: StateFlow<Long>?,
    durationFlow: StateFlow<Long>?,
    onOpenDaily: () -> Unit,
    onPlayDaily: (Int) -> Unit,
    onSelectStyleTag: (String?) -> Unit,
    onRetryStyle: () -> Unit,
    onPlayStyleSong: (Int) -> Unit,
    onPlayOrToggleFm: () -> Unit,
    onDislikeFm: () -> Unit,
    onToggleLikeFm: () -> Unit,
    onNextFm: () -> Unit,
    onSkipFmTo: (Int) -> Unit,
    onSelectFmMode: (PersonalFmMode) -> Unit,
    modifier: Modifier = Modifier,
    listState: LazyListState? = null
) {
    var isDailyExpanded by rememberSaveable { mutableStateOf(false) }
    val expandState = rememberExpandState(isDailyExpanded)

    val scope = rememberCoroutineScope()
    val motion = LocalUiMotion.current
    val onToggleExpanded = {
        val next = !isDailyExpanded
        isDailyExpanded = next
        if (!next && listState != null && (listState.firstVisibleItemIndex > 0 || listState.firstVisibleItemScrollOffset > 0)) {
            scope.launch { motion.scrollToItem(listState, 0) }
        }
    }

    if (isWide) {
        KugouHeroLayout(
            expandState = expandState,
            modifier = modifier.fillMaxWidth(),
            daily = {
                KugouDailySection(
                    isWide = true,
                    columns = dailyColumns,
                    dailySongs = dailySongs,
                    styleState = styleState,
                    expanded = isDailyExpanded,
                    expandState = expandState,
                    onToggleExpanded = onToggleExpanded,
                    onOpenDaily = onOpenDaily,
                    onPlayDaily = onPlayDaily,
                    onSelectStyleTag = onSelectStyleTag,
                    onRetryStyle = onRetryStyle,
                    onPlayStyleSong = onPlayStyleSong
                )
            },
            fmCard = {
                PlatformFmVerticalCard(
                    state = fmState,
                    isLiked = isFmLiked,
                    positionFlow = positionFlow,
                    durationFlow = durationFlow,
                    onPlayOrToggle = onPlayOrToggleFm,
                    onDislike = onDislikeFm,
                    onToggleLike = onToggleLikeFm,
                    onNext = onNextFm,
                    onSkipTo = onSkipFmTo,
                    onSelectMode = onSelectFmMode
                )
            }
        )
    } else {
        Column(modifier = modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(PlatformSectionGap)) {
            KugouDailySection(
                isWide = false,
                columns = 1,
                dailySongs = dailySongs,
                styleState = styleState,
                expanded = isDailyExpanded,
                expandState = expandState,
                onToggleExpanded = onToggleExpanded,
                onOpenDaily = onOpenDaily,
                onPlayDaily = onPlayDaily,
                onSelectStyleTag = onSelectStyleTag,
                onRetryStyle = onRetryStyle,
                onPlayStyleSong = onPlayStyleSong,
                modifier = Modifier.fillMaxWidth()
            )
            PlatformFmCompactBanner(
                title = S.home.personalFmTitle,
                subtitle = S.home.guessYouLikeSubtitle,
                state = fmState,
                showModes = true,
                onPlayOrToggle = onPlayOrToggleFm,
                onNext = onNextFm,
                onSkipTo = onSkipFmTo,
                onSelectMode = onSelectFmMode
            )
        }
    }
}

// 竖卡与收起时的每日推荐等高，展开和收起途中保持不变
@Composable
internal fun KugouHeroLayout(
    expandState: MutableTransitionState<Boolean>,
    daily: @Composable () -> Unit,
    fmCard: @Composable () -> Unit,
    modifier: Modifier = Modifier
) {
    val collapsedHeight = rememberSaveable(saver = CollapsedHeightSaver) { CollapsedHeightHolder() }
    Layout(
        contents = listOf(daily, fmCard),
        modifier = modifier
    ) { (dailyMeasurables, fmMeasurables), constraints ->
        val gap = HeroGap.roundToPx()
        val fmWidth = FmCardWidth.roundToPx().coerceAtMost(constraints.maxWidth)
        val dailyWidth = (constraints.maxWidth - fmWidth - gap).coerceAtLeast(0)
        val dailyPlaceable = dailyMeasurables.first().measure(Constraints.fixedWidth(dailyWidth))
        if (expandState.isIdle && !expandState.currentState) collapsedHeight.value = dailyPlaceable.height

        val fmMeasurable = fmMeasurables.first()
        val fmHeight = maxOf(collapsedHeight.value, fmMeasurable.minIntrinsicHeight(fmWidth))
        val fmPlaceable = fmMeasurable.measure(Constraints.fixed(fmWidth, fmHeight))
        layout(constraints.maxWidth, maxOf(dailyPlaceable.height, fmHeight)) {
            dailyPlaceable.placeRelative(0, 0)
            fmPlaceable.placeRelative(dailyWidth + gap, 0)
        }
    }
}

private class CollapsedHeightHolder(var value: Int = 0)

private val CollapsedHeightSaver = Saver<CollapsedHeightHolder, Int>({ it.value }, { CollapsedHeightHolder(it) })

private data class DailyContentSnapshot(
    val tagId: String?,
    val isLoading: Boolean,
    val error: String?,
    val songs: List<UnifiedDailySong>,
    val isStyleMode: Boolean
)

@Composable
private fun KugouDailySection(
    isWide: Boolean,
    columns: Int,
    dailySongs: List<UnifiedDailySong>,
    styleState: PlatformStyleRecommendUiState,
    expanded: Boolean,
    expandState: MutableTransitionState<Boolean>,
    onToggleExpanded: () -> Unit,
    onOpenDaily: () -> Unit,
    onPlayDaily: (Int) -> Unit,
    onSelectStyleTag: (String?) -> Unit,
    onRetryStyle: () -> Unit,
    onPlayStyleSong: (Int) -> Unit,
    modifier: Modifier = Modifier
) {
    val today = remember(dailySongs) { LocalDate.now() }
    val successStyle = styleState as? PlatformStyleRecommendUiState.Success
    val selectedTagId = successStyle?.selectedTagId
    val styleSongsState = successStyle?.songsState
    val isStyleMode = selectedTagId != null
    val activeSongs = if (isStyleMode) {
        (styleSongsState as? PlatformStyleSongsState.Success)?.tracks.orEmpty().map { UnifiedDailySong(track = it) }
    } else {
        dailySongs
    }
    val collapsedCount = if (columns > 1) KUGOU_DAILY_COLLAPSED_DOUBLE else KUGOU_DAILY_COLLAPSED_SINGLE
    val subtitle = S.home.dailyDateWeekdayCount(
        today.monthValue,
        today.dayOfMonth,
        S.home.weekdayShort(today.dayOfWeek.value),
        dailySongs.size
    )

    val snapshot = DailyContentSnapshot(
        tagId = selectedTagId,
        isLoading = isStyleMode && styleSongsState is PlatformStyleSongsState.Loading,
        error = if (isStyleMode) (styleSongsState as? PlatformStyleSongsState.Error)?.message else null,
        songs = activeSongs,
        isStyleMode = isStyleMode
    )

    Column(
        modifier = modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Column(
                modifier = Modifier.weight(1f).clickable(onClick = onOpenDaily),
                verticalArrangement = Arrangement.spacedBy(3.dp)
            ) {
                Text(
                    text = S.home.dailyRecommendTitle,
                    color = DesktopColors.TextPrimary,
                    fontSize = 26.sp,
                    lineHeight = 32.sp,
                    fontWeight = FontWeight.Bold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Text(
                    text = subtitle,
                    color = DesktopColors.TextGray,
                    fontSize = 13.sp,
                    maxLines = 1
                )
            }
            PlatformAccentPlayButton(
                size = 48.dp,
                description = S.home.playDailyRecommendDesc,
                onClick = {
                    if (isStyleMode) onPlayStyleSong(0) else onPlayDaily(0)
                }
            )
        }

        val tags = successStyle?.tags.orEmpty()
        if (tags.isNotEmpty()) {
            Row(
                modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(20.dp)
            ) {
                PlatformTabHeading(
                    text = S.home.dailyForYouToday,
                    selected = selectedTagId == null,
                    onClick = { onSelectStyleTag(null) },
                    fontSize = 15.sp
                )
                tags.forEach { tag ->
                    PlatformTabHeading(
                        text = tag.name,
                        selected = selectedTagId == tag.id,
                        onClick = { onSelectStyleTag(tag.id) },
                        fontSize = 15.sp
                    )
                }
            }
        }

        Box(Modifier.fillMaxWidth().heightIn(min = 290.dp)) {
            PlatformContentSwitch(
                targetState = snapshot,
                contentKey = { Triple(it.tagId, it.isLoading, it.error != null) },
                isLoading = { it.isLoading }
            ) { snap ->
                when {
                    snap.isLoading -> {
                        Box(Modifier.fillMaxWidth().height(290.dp), contentAlignment = Alignment.Center) {
                            CircularProgressIndicator(color = DesktopColors.Accent)
                        }
                    }
                    snap.error != null -> {
                        PlatformInlineError(snap.error, onRetryStyle)
                    }
                    snap.songs.isEmpty() -> {
                        PlatformInlineEmpty(S.home.emptyContent)
                    }
                    else -> {
                        val headSongs = snap.songs.take(collapsedCount)
                        val extraSongs = snap.songs.drop(collapsedCount)
                        Column(modifier = Modifier.offset(x = -PlatformSongRowInset)) {
                            DailySongRows(
                                songs = headSongs,
                                columns = columns,
                                isWide = isWide,
                                indexOffset = 0,
                                isStyleMode = snap.isStyleMode,
                                onPlayDaily = onPlayDaily,
                                onPlayStyleSong = onPlayStyleSong
                            )
                            if (extraSongs.isNotEmpty()) {
                                PlatformExpandable(expandState) {
                                    Column {
                                        Spacer(Modifier.height(2.dp))
                                        DailySongRows(
                                            songs = extraSongs,
                                            columns = columns,
                                            isWide = isWide,
                                            indexOffset = collapsedCount,
                                            isStyleMode = snap.isStyleMode,
                                            onPlayDaily = onPlayDaily,
                                            onPlayStyleSong = onPlayStyleSong
                                        )
                                    }
                                }
                                TextButton(
                                    onClick = onToggleExpanded,
                                    // 压掉按钮默认最小宽度，否则「收起」会比「展开全部」往右偏
                                    modifier = Modifier.padding(top = 2.dp).widthIn(min = 1.dp),
                                    contentPadding = PaddingValues(horizontal = PlatformSongRowInset)
                                ) {
                                    PlatformContentSwitch(targetState = expanded) { isExp ->
                                        Text(
                                            text = if (isExp) S.home.collapse else S.home.expandAllSongs(snap.songs.size),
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
    }
}

@Composable
private fun DailySongRows(
    songs: List<UnifiedDailySong>,
    columns: Int,
    isWide: Boolean,
    indexOffset: Int,
    isStyleMode: Boolean,
    onPlayDaily: (Int) -> Unit,
    onPlayStyleSong: (Int) -> Unit
) {
    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
        songs.chunked(columns).forEachIndexed { rowIndex, rowSongs ->
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(16.dp)
            ) {
                rowSongs.forEachIndexed { columnIndex, song ->
                    val index = indexOffset + rowIndex * columns + columnIndex
                    PlatformSongRow(
                        coverUrl = song.track.coverUrl,
                        title = song.track.name,
                        artist = song.subtitle(withSubReason = isWide),
                        track = song.track,
                        onPlay = { if (isStyleMode) onPlayStyleSong(index) else onPlayDaily(index) },
                        modifier = Modifier.weight(1f)
                    )
                }
                repeat(columns - rowSongs.size) { Spacer(Modifier.weight(1f)) }
            }
        }
    }
}
