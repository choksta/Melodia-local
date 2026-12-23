package com.lin0721.linmusic.feature.listendata.ui

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.lin0721.linmusic.LocalBottomOverlayInset
import com.lin0721.linmusic.core.i18n.AppI18n
import com.lin0721.linmusic.core.i18n.S
import com.lin0721.linmusic.core.ui.components.EmptyState
import com.lin0721.linmusic.core.ui.components.ErrorState
import com.lin0721.linmusic.core.ui.components.SearchResultRowSkeleton
import com.lin0721.linmusic.core.ui.components.SecondaryScreenScaffold
import com.lin0721.linmusic.core.ui.components.SongRow
import com.lin0721.linmusic.core.ui.components.SongRowData
import com.lin0721.linmusic.core.ui.components.ToastManager
import com.lin0721.linmusic.core.ui.icons.ChevronDown
import com.lin0721.linmusic.core.ui.icons.Insights
import com.lin0721.linmusic.core.ui.icons.MelodiaIcons
import com.lin0721.linmusic.core.ui.icons.Play
import com.lin0721.linmusic.core.ui.interaction.pressable
import com.lin0721.linmusic.core.ui.theme.DataEnterSpec
import com.lin0721.linmusic.core.ui.theme.HeroDarkColors
import com.lin0721.linmusic.core.ui.theme.LightStatusBarIconsWhile
import com.lin0721.linmusic.core.ui.theme.LocalUiMotion
import com.lin0721.linmusic.core.ui.theme.MelodiaColors
import com.lin0721.linmusic.core.ui.theme.MelodiaPress
import com.lin0721.linmusic.core.ui.theme.MelodiaSpacing
import com.lin0721.linmusic.core.ui.theme.PillRadius
import com.lin0721.linmusic.feature.listendata.domain.RankSong
import com.lin0721.linmusic.feature.listendata.domain.TodaySong
import org.koin.androidx.compose.koinViewModel

private const val SKELETON_ROW_COUNT = 6
private const val COLLAPSED_RANK_COUNT = 5
private val TOP_BAR_FADE_DISTANCE = 140.dp
private val TOP_BAR_CLEARANCE = 104.dp

// Tab 与周期翻页共用的横向过渡规格
private val TabSwitchSpec = tween<Float>(220, easing = FastOutSlowInEasing)
private val TabSwitchOffsetSpec = tween<IntOffset>(220, easing = FastOutSlowInEasing)

@Composable
fun ListenDataScreen(
    viewModel: ListenDataViewModel = koinViewModel(),
    onBack: () -> Unit,
    onArtistClick: (Long) -> Unit
) {
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()
    val currentTrack by viewModel.playerManager.nowPlaying.collectAsStateWithLifecycle()
    val isPlaying by viewModel.playerManager.playWhenReady.collectAsStateWithLifecycle()
    val ld = S.social.listenData
    val motion = LocalUiMotion.current
    val tabLabels = remember(ld) { ListenTab.entries.map { it.localizedLabel(ld) } }

    var heroScrollProgress by remember { mutableFloatStateOf(0f) }
    val showHero = when (val content = uiState.content) {
        is ListenDataContent.Period -> true
        is ListenDataContent.Today -> content.songs.isNotEmpty()
        is ListenDataContent.Year -> content.stats.isNotEmpty()
        ListenDataContent.Loading, is ListenDataContent.Error -> false
    }
    val topBarProgress = if (showHero) heroScrollProgress else 1f
    val tabActiveColor = if (showHero) {
        lerp(HeroDarkColors.content, MelodiaColors.TextPrimary, topBarProgress)
    } else {
        MelodiaColors.TextPrimary
    }
    val tabInactiveColor = if (showHero) {
        lerp(HeroDarkColors.contentMuted, MelodiaColors.TextSecondary, topBarProgress)
    } else {
        MelodiaColors.TextSecondary
    }
    val tabIndicatorColor = if (showHero) {
        lerp(HeroDarkColors.content, MelodiaColors.TextPrimary, topBarProgress)
    } else {
        MelodiaColors.TextPrimary
    }

    LightStatusBarIconsWhile(active = showHero && topBarProgress < 0.6f)

    SecondaryScreenScaffold(
        title = ld.title,
        onBack = onBack,
        transparentTopBar = true,
        topBarScrollProgress = topBarProgress,
        topBarContentColor = if (showHero) HeroDarkColors.content else null,
        topBarBottomContent = {
            ListenDataTabBar(
                labels = tabLabels,
                selectedIndex = uiState.selectedTab.ordinal,
                activeColor = tabActiveColor,
                inactiveColor = tabInactiveColor,
                indicatorColor = tabIndicatorColor,
                onSelected = { index -> viewModel.selectTab(ListenTab.entries[index]) }
            )
        }
    ) {
        Box(modifier = Modifier.fillMaxSize()) {
            AnimatedContent(
                targetState = uiState,
                transitionSpec = {
                    val forward = when {
                        targetState.selectedTab != initialState.selectedTab ->
                            targetState.selectedTab.ordinal >= initialState.selectedTab.ordinal
                        targetState.content is ListenDataContent.Period &&
                            initialState.content is ListenDataContent.Period ->
                            (targetState.content as ListenDataContent.Period).offset >=
                                (initialState.content as ListenDataContent.Period).offset
                        else -> true
                    }
                    val dir = if (forward) 1 else -1
                    motion.transform(
                        (slideInHorizontally(TabSwitchOffsetSpec) { it / 6 * dir } + fadeIn(TabSwitchSpec))
                            .togetherWith(
                                slideOutHorizontally(TabSwitchOffsetSpec) { -it / 6 * dir } +
                                    fadeOut(TabSwitchSpec)
                            )
                    )
                },
                // 仅按 Tab 与内容变化触发过渡，避免累计时长后到时重播
                contentKey = { it.selectedTab to it.content },
                label = "listen_data_content"
            ) { state ->
                when (val content = state.content) {
                    ListenDataContent.Loading -> {
                        Column(
                            modifier = Modifier
                                .fillMaxSize()
                                .statusBarsPadding()
                                .padding(top = TOP_BAR_CLEARANCE + MelodiaSpacing.sm)
                        ) {
                            repeat(SKELETON_ROW_COUNT) { SearchResultRowSkeleton() }
                        }
                    }

                    is ListenDataContent.Error -> {
                        Box(
                            modifier = Modifier
                                .fillMaxSize()
                                .statusBarsPadding()
                                .padding(top = TOP_BAR_CLEARANCE),
                            contentAlignment = Alignment.Center
                        ) {
                            ErrorState(message = content.message, onRetry = { viewModel.retry() })
                        }
                    }

                    is ListenDataContent.Today -> TodayList(
                        content = content,
                        currentTrackId = currentTrack?.mediaId,
                        isPlaying = isPlaying,
                        onScrollProgress = { heroScrollProgress = it },
                        onSongClick = { viewModel.playSongAt(it) },
                        onSongSwipeToQueue = { song ->
                            viewModel.addToPlayNext(song.id, song.name, song.artistName, song.coverUrl)
                            ToastManager.showToast(AppI18n.current.playlist.toastAddedToPlayNext)
                        }
                    )

                    is ListenDataContent.Period -> PeriodList(
                        content = content,
                        totalSeconds = state.totalSeconds,
                        selectedTab = state.selectedTab,
                        periodLabel = content.periodLabel.ifBlank { state.selectedTab.localizedLabel(ld) },
                        canPrev = state.canPrev,
                        canNext = state.canNext,
                        onPrevPeriod = { viewModel.prevPeriod() },
                        onNextPeriod = { viewModel.nextPeriod() },
                        currentTrackId = currentTrack?.mediaId,
                        isPlaying = isPlaying,
                        onScrollProgress = { heroScrollProgress = it },
                        onSongClick = { viewModel.playSongAt(it) },
                        onSongSwipeToQueue = { song ->
                            viewModel.addToPlayNext(song.id, song.name, song.artistName, song.coverUrl)
                            ToastManager.showToast(AppI18n.current.playlist.toastAddedToPlayNext)
                        },
                        onHighlightClick = { viewModel.playHighlight(it) },
                        onArtistClick = onArtistClick
                    )

                    is ListenDataContent.Year -> YearList(
                        content = content,
                        totalSeconds = state.totalSeconds,
                        onScrollProgress = { heroScrollProgress = it }
                    )
                }
            }
        }
    }
}

// 滚动偏移转为 0..1 进度驱动顶栏变实
@Composable
private fun ReportScrollProgress(listState: LazyListState, onProgress: (Float) -> Unit) {
    val fadePx = with(LocalDensity.current) { TOP_BAR_FADE_DISTANCE.toPx().coerceAtLeast(1f) }
    val progress by remember(listState, fadePx) {
        derivedStateOf {
            if (listState.firstVisibleItemIndex > 0) 1f
            else (listState.firstVisibleItemScrollOffset / fadePx).coerceIn(0f, 1f)
        }
    }
    LaunchedEffect(progress) { onProgress(progress) }
}

// 入场进度：在列表外层持有，避免 LazyColumn 回收 item 后动画重播
@Composable
private fun rememberDataEnterProgress(key: Any?): Float {
    val motion = LocalUiMotion.current
    val progress = remember(key) { Animatable(if (motion.enabled) 0f else 1f) }
    LaunchedEffect(key, motion.enabled) {
        if (!motion.enabled) {
            progress.snapTo(1f)
        } else if (progress.value < 1f) {
            progress.animateTo(1f, motion.spec(DataEnterSpec))
        }
    }
    return progress.value
}

// ======================= 今日 =======================

@Composable
private fun TodayList(
    content: ListenDataContent.Today,
    currentTrackId: String?,
    isPlaying: Boolean,
    onScrollProgress: (Float) -> Unit,
    onSongClick: (Int) -> Unit,
    onSongSwipeToQueue: (TodaySong) -> Unit
) {
    val ld = S.social.listenData
    if (content.songs.isEmpty()) {
        LaunchedEffect(Unit) { onScrollProgress(1f) }
        Box(
            modifier = Modifier
                .fillMaxSize()
                .statusBarsPadding()
                .padding(top = TOP_BAR_CLEARANCE),
            contentAlignment = Alignment.Center
        ) {
            EmptyState(
                icon = MelodiaIcons.Insights,
                title = ld.todayEmptyTitle,
                subtitle = ld.todayEmptySubtitle
            )
        }
        return
    }

    val listState = rememberLazyListState()
    ReportScrollProgress(listState, onScrollProgress)
    val enterProgress = rememberDataEnterProgress(content)

    LazyColumn(
        state = listState,
        contentPadding = bottomInsetPadding()
    ) {
        item(key = "today_hero") {
            TodayHero(songs = content.songs, progress = enterProgress)
        }
        item(key = "today_header") {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(
                        start = MelodiaSpacing.md,
                        end = MelodiaSpacing.md,
                        top = MelodiaSpacing.sm,
                        bottom = MelodiaSpacing.xs
                    ),
                horizontalArrangement = Arrangement.End,
                verticalAlignment = Alignment.CenterVertically
            ) {
                PlayAllAction(onClick = { onSongClick(0) })
            }
        }
        items(count = content.songs.size, key = { "today_${content.songs[it].id}_$it" }) { index ->
            val song = content.songs[index]
            SongRow(
                data = SongRowData(
                    id = song.id,
                    title = song.name,
                    artist = song.artistName,
                    coverUrl = song.coverUrl,
                    qualitySongId = song.id
                ),
                isActive = currentTrackId == song.id.toString(),
                isPlaying = isPlaying,
                index = index + 1,
                onClick = { onSongClick(index) },
                onSwipeToQueue = { onSongSwipeToQueue(song) }
            )
        }
    }
}

// ======================= 周 / 月 =======================

@Composable
private fun PeriodList(
    content: ListenDataContent.Period,
    totalSeconds: Long,
    selectedTab: ListenTab,
    periodLabel: String,
    canPrev: Boolean,
    canNext: Boolean,
    onPrevPeriod: () -> Unit,
    onNextPeriod: () -> Unit,
    currentTrackId: String?,
    isPlaying: Boolean,
    onScrollProgress: (Float) -> Unit,
    onSongClick: (Int) -> Unit,
    onSongSwipeToQueue: (RankSong) -> Unit,
    onHighlightClick: (Long) -> Unit,
    onArtistClick: (Long) -> Unit
) {
    val ld = S.social.listenData
    val motion = LocalUiMotion.current
    val report = content.report
    val rank = content.rank
    val rankSongs = rank?.songs.orEmpty()
    val periodKey = selectedTab to content.offset
    var expanded by rememberSaveable(selectedTab, content.offset) { mutableStateOf(false) }
    var selectedDay by rememberSaveable(selectedTab, content.offset) { mutableStateOf<Int?>(null) }
    var selectedPeriod by rememberSaveable(selectedTab, content.offset) { mutableStateOf<Int?>(null) }

    val listState = rememberLazyListState()
    ReportScrollProgress(listState, onScrollProgress)
    val enterProgress = rememberDataEnterProgress(periodKey)

    val isCompletelyEmpty = (report == null || report.isEmpty) && rankSongs.isEmpty()

    LazyColumn(
        state = listState,
        contentPadding = bottomInsetPadding()
    ) {
        item(key = "period_hero") {
            PeriodHero(
                report = report,
                periodLabel = periodLabel,
                canPrev = canPrev,
                canNext = canNext,
                onPrevPeriod = onPrevPeriod,
                onNextPeriod = onNextPeriod,
                progress = enterProgress
            )
        }

        if (isCompletelyEmpty) {
            item(key = "period_empty") {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(vertical = MelodiaSpacing.xl),
                    contentAlignment = Alignment.Center
                ) {
                    EmptyState(
                        icon = MelodiaIcons.Insights,
                        title = ld.periodEmptyTitle,
                        subtitle = ld.periodEmptySubtitle
                    )
                }
            }
            paddedItem("footer") {
                ListenTotalFooter(totalSeconds = totalSeconds)
            }
            return@LazyColumn
        }

        if (report != null && !report.isEmpty) {
            paddedItem("daily") {
                ListenDailyChartSection(
                    days = report.dailyDurations,
                    listenDays = report.listenDays,
                    peakDayIndex = report.peakDayIndex,
                    dailyAverageMinutes = content.dailyAverageMinutes,
                    vsPreviousPercent = content.vsPreviousPercent,
                    songCount = report.songCount,
                    progress = enterProgress,
                    selectedIndex = selectedDay,
                    onSelect = { selectedDay = it }
                )
            }

            if (report.highlights.isNotEmpty()) {
                item(key = "highlights") {
                    ListenHighlightsSection(
                        highlights = report.highlights,
                        periodLabel = periodLabel,
                        onSongClick = onHighlightClick
                    )
                }
            }

            paddedItem("period_ring") {
                ListenPeriodRingSection(
                    periods = report.timePeriods,
                    progress = enterProgress,
                    selectedIndex = selectedPeriod,
                    onSelect = { selectedPeriod = it }
                )
            }
        }

        if (rankSongs.isNotEmpty()) {
            val headSongs = rankSongs.take(COLLAPSED_RANK_COUNT)
            val extraSongs = rankSongs.drop(COLLAPSED_RANK_COUNT)

            paddedItem("rank_title") {
                Box(modifier = Modifier.padding(top = MelodiaSpacing.lg)) {
                    SectionEyebrow(
                        text = ld.mostPlayedTitle,
                        trailing = { PlayAllAction(onClick = { onSongClick(0) }) }
                    )
                }
            }

            items(count = headSongs.size, key = { "rank_head_${headSongs[it].id}_$it" }) { index ->
                val song = headSongs[index]
                SongRow(
                    data = SongRowData(
                        id = song.id,
                        title = song.name,
                        artist = song.artistName,
                        coverUrl = song.coverUrl,
                        durationText = ld.playCountText(song.playCount),
                        qualitySongId = song.id
                    ),
                    isActive = currentTrackId == song.id.toString(),
                    isPlaying = isPlaying,
                    index = index + 1,
                    onClick = { onSongClick(index) },
                    onSwipeToQueue = { onSongSwipeToQueue(song) }
                )
            }

            if (extraSongs.isNotEmpty()) {
                item(key = "rank_extra") {
                    AnimatedVisibility(
                        visible = expanded,
                        enter = motion.enter(expandVertically() + fadeIn()),
                        exit = motion.exit(shrinkVertically() + fadeOut())
                    ) {
                        Column(modifier = Modifier.fillMaxWidth()) {
                            extraSongs.forEachIndexed { idx, song ->
                                val actualIndex = COLLAPSED_RANK_COUNT + idx
                                SongRow(
                                    data = SongRowData(
                                        id = song.id,
                                        title = song.name,
                                        artist = song.artistName,
                                        coverUrl = song.coverUrl,
                                        durationText = ld.playCountText(song.playCount),
                                        qualitySongId = song.id
                                    ),
                                    isActive = currentTrackId == song.id.toString(),
                                    isPlaying = isPlaying,
                                    index = actualIndex + 1,
                                    onClick = { onSongClick(actualIndex) },
                                    onSwipeToQueue = { onSongSwipeToQueue(song) }
                                )
                            }
                        }
                    }
                }

                item(key = "rank_expand") {
                    val chevronRotation by animateFloatAsState(
                        targetValue = if (expanded) 180f else 0f,
                        animationSpec = motion.tween(240),
                        label = "rank_expand_chevron"
                    )
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = MelodiaSpacing.md, vertical = MelodiaSpacing.xs)
                            .clip(RoundedCornerShape(PillRadius))
                            .pressable(MelodiaPress.Row) { expanded = !expanded }
                            .padding(vertical = MelodiaSpacing.sm + MelodiaSpacing.xxs),
                        horizontalArrangement = Arrangement.Center,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = if (expanded) ld.collapseAction else ld.expandAllSongs(rankSongs.size),
                            color = MelodiaColors.TextSecondary,
                            fontSize = 13.sp,
                            fontWeight = FontWeight.Medium
                        )
                        Spacer(Modifier.width(MelodiaSpacing.xs))
                        Icon(
                            imageVector = MelodiaIcons.ChevronDown,
                            contentDescription = null,
                            tint = MelodiaColors.TextSecondary,
                            modifier = Modifier.size(16.dp).rotate(chevronRotation)
                        )
                    }
                }
            }
        }

        if (report != null && !report.isEmpty) {
            if (report.topArtists.isNotEmpty()) {
                item(key = "artists") {
                    ListenTopArtistsSection(
                        artists = report.topArtists,
                        onArtistClick = onArtistClick
                    )
                }
            }
            paddedItem("taste") {
                val vip = report.vipItems.firstOrNull()
                ListenTasteSection(
                    genreName = report.genreName,
                    genrePercent = report.genrePercent,
                    ageLabel = report.ageLabel,
                    languageName = report.languageName,
                    languagePercent = report.languagePercent,
                    podcastMinutes = report.podcastMinutes,
                    podcastEpisodes = report.podcastEpisodes,
                    vipMainText = vip?.mainText.orEmpty(),
                    vipSubText = vip?.subText.orEmpty(),
                    progress = enterProgress
                )
            }
            paddedItem("friends") {
                ListenFriendsSection(
                    friends = report.friendsListening,
                    keywords = report.friendKeywords
                )
            }
        }

        paddedItem("footer") {
            ListenTotalFooter(totalSeconds = totalSeconds)
        }
    }
}

// ======================= 年度 =======================

@Composable
private fun YearList(
    content: ListenDataContent.Year,
    totalSeconds: Long,
    onScrollProgress: (Float) -> Unit
) {
    val ld = S.social.listenData
    if (content.stats.isEmpty()) {
        LaunchedEffect(Unit) { onScrollProgress(1f) }
        Box(
            modifier = Modifier
                .fillMaxSize()
                .statusBarsPadding()
                .padding(top = TOP_BAR_CLEARANCE),
            contentAlignment = Alignment.Center
        ) {
            EmptyState(icon = MelodiaIcons.Insights, title = ld.yearEmptyTitle)
        }
        return
    }

    val listState = rememberLazyListState()
    ReportScrollProgress(listState, onScrollProgress)
    val enterProgress = rememberDataEnterProgress(content)

    LazyColumn(
        state = listState,
        contentPadding = bottomInsetPadding()
    ) {
        item(key = "year_hero") {
            YearHero(
                displayYear = content.displayYear,
                currentStat = content.currentYearStat,
                previousStat = content.previousYearStat,
                vsPreviousPercent = content.vsPreviousPercent,
                progress = enterProgress
            )
        }
        paddedItem("year_bars") {
            ListenYearBarsSection(
                stats = content.stats,
                displayYear = content.displayYear,
                progress = enterProgress
            )
        }
        paddedItem("footer") {
            ListenTotalFooter(totalSeconds = totalSeconds)
        }
    }
}

// ======================= 公共小件 =======================

// 对齐项目 ProfileTabBar 的极简文字 + 底部 2dp 指示条风格
@Composable
private fun ListenDataTabBar(
    labels: List<String>,
    selectedIndex: Int,
    activeColor: Color,
    inactiveColor: Color,
    indicatorColor: Color,
    onSelected: (Int) -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = MelodiaSpacing.md + MelodiaSpacing.xs, vertical = MelodiaSpacing.xs),
        horizontalArrangement = Arrangement.spacedBy(26.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        labels.forEachIndexed { index, title ->
            val isSelected = index == selectedIndex
            Column(
                horizontalAlignment = Alignment.CenterHorizontally,
                modifier = Modifier
                    .pressable(MelodiaPress.Tab) { onSelected(index) }
                    .padding(vertical = MelodiaSpacing.xs)
            ) {
                Text(
                    text = title,
                    color = if (isSelected) activeColor else inactiveColor,
                    fontSize = 15.sp,
                    fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Medium,
                    maxLines = 1
                )
                Spacer(Modifier.height(5.dp))
                Box(
                    modifier = Modifier
                        .height(2.dp)
                        .width(22.dp)
                        .background(
                            if (isSelected) indicatorColor else Color.Transparent,
                            shape = RoundedCornerShape(1.dp)
                        )
                )
            }
        }
    }
}

@Composable
private fun PlayAllAction(onClick: () -> Unit) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier
            .clip(RoundedCornerShape(PillRadius))
            .background(MelodiaColors.CardSurface)
            .pressable(MelodiaPress.Pill, onClick = onClick)
            .padding(horizontal = 10.dp, vertical = 5.dp)
    ) {
        Icon(
            imageVector = MelodiaIcons.Play,
            contentDescription = null,
            tint = MelodiaColors.TextSecondary,
            modifier = Modifier.size(13.dp)
        )
        Spacer(Modifier.width(MelodiaSpacing.xs))
        Text(
            text = S.download.playAll,
            color = MelodiaColors.TextSecondary,
            fontSize = 12.sp,
            fontWeight = FontWeight.Medium
        )
    }
}

@Composable
private fun bottomInsetPadding(): PaddingValues = PaddingValues(
    bottom = LocalBottomOverlayInset.current + MelodiaSpacing.lg
)

private fun LazyListScope.paddedItem(key: String, content: @Composable () -> Unit) {
    item(key = key) {
        Column(modifier = Modifier.padding(horizontal = MelodiaSpacing.md)) { content() }
    }
}
