package com.lin0721.linmusic.feature.listendata.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.lin0721.linmusic.core.ui.components.SearchResultRowSkeleton
import com.lin0721.linmusic.core.ui.components.shimmerBackground
import com.lin0721.linmusic.core.ui.theme.InfoCardRadius
import com.lin0721.linmusic.core.ui.theme.MelodiaColors
import com.lin0721.linmusic.core.ui.theme.MelodiaSpacing
import com.lin0721.linmusic.core.ui.theme.PillRadius
import com.lin0721.linmusic.core.ui.theme.RadiusCompact

private const val TODAY_SKELETON_ROW_COUNT = 6
private const val CHART_TICK_COUNT = 7
private val YEAR_BAR_RATIOS = listOf(0.92f, 0.74f, 0.56f, 0.42f, 0.28f)
private val TextBarShape = RoundedCornerShape(4.dp)

// 按当前 Tab 1:1 匹配真实版式的首屏骨架屏
@Composable
fun ListenDataSkeleton(
    selectedTab: ListenTab,
    topClearance: Dp,
    modifier: Modifier = Modifier
) {
    Column(
        modifier = modifier
            .fillMaxSize()
            .statusBarsPadding()
            .padding(top = topClearance)
            // 禁滑仅作小屏高度兜底裁剪，避免子项被压缩或溢出
            .verticalScroll(rememberScrollState(), enabled = false)
            .padding(bottom = MelodiaSpacing.lg)
    ) {
        when (selectedTab) {
            ListenTab.WEEK, ListenTab.MONTH -> PeriodSkeleton()
            ListenTab.TODAY -> TodaySkeleton()
            ListenTab.YEAR -> YearSkeleton()
        }
    }
}

@Composable
private fun PeriodSkeleton() {
    val heroHorizontal = MelodiaSpacing.md + MelodiaSpacing.xs
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = heroHorizontal, vertical = MelodiaSpacing.lg)
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(MelodiaSpacing.sm)
        ) {
            Spacer(modifier = Modifier.size(32.dp).shimmerBackground(CircleShape))
            Spacer(modifier = Modifier.width(96.dp).height(16.dp).shimmerBackground(TextBarShape))
            Spacer(modifier = Modifier.size(32.dp).shimmerBackground(CircleShape))
        }

        Spacer(Modifier.height(MelodiaSpacing.md))

        Row(verticalAlignment = Alignment.Bottom) {
            Spacer(modifier = Modifier.width(136.dp).height(56.dp).shimmerBackground(RoundedCornerShape(8.dp)))
            Spacer(Modifier.width(MelodiaSpacing.sm))
            Spacer(
                modifier = Modifier
                    .padding(bottom = 10.dp)
                    .width(28.dp)
                    .height(16.dp)
                    .shimmerBackground(TextBarShape)
            )
        }

        Spacer(Modifier.height(MelodiaSpacing.md))
        Spacer(modifier = Modifier.fillMaxWidth(0.78f).height(18.dp).shimmerBackground(TextBarShape))
        Spacer(Modifier.height(MelodiaSpacing.sm))
        Spacer(modifier = Modifier.fillMaxWidth(0.56f).height(18.dp).shimmerBackground(TextBarShape))

        Spacer(Modifier.height(MelodiaSpacing.md))
        Row(horizontalArrangement = Arrangement.spacedBy(MelodiaSpacing.sm)) {
            listOf(88.dp, 72.dp, 64.dp).forEach { badgeWidth ->
                Spacer(
                    modifier = Modifier
                        .width(badgeWidth)
                        .height(28.dp)
                        .shimmerBackground(RoundedCornerShape(PillRadius))
                )
            }
        }
    }

    // 每日曲线图区块占位（含顶部悬浮轨高度，切换真数据时版面零跳动）
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = MelodiaSpacing.md)
            .padding(top = MelodiaSpacing.lg)
    ) {
        Spacer(modifier = Modifier.width(72.dp).height(12.dp).shimmerBackground(TextBarShape))
        Spacer(Modifier.height(MelodiaSpacing.sm + MelodiaSpacing.xs))
        Spacer(modifier = Modifier.fillMaxWidth(0.84f).height(20.dp).shimmerBackground(TextBarShape))

        Row(
            modifier = Modifier.fillMaxWidth().padding(top = MelodiaSpacing.md),
            horizontalArrangement = Arrangement.spacedBy(MelodiaSpacing.lg)
        ) {
            repeat(3) {
                Column {
                    Spacer(modifier = Modifier.width(44.dp).height(20.dp).shimmerBackground(TextBarShape))
                    Spacer(Modifier.height(MelodiaSpacing.xs))
                    Spacer(modifier = Modifier.width(36.dp).height(11.dp).shimmerBackground(TextBarShape))
                }
            }
        }

        Spacer(Modifier.height(MelodiaSpacing.sm))
        Box(
            modifier = Modifier.fillMaxWidth().height(30.dp),
            contentAlignment = Alignment.BottomCenter
        ) {
            Spacer(modifier = Modifier.width(52.dp).height(14.dp).shimmerBackground(TextBarShape))
        }
        Spacer(Modifier.height(4.dp))
        Spacer(
            modifier = Modifier
                .fillMaxWidth()
                .height(116.dp)
                .shimmerBackground(RoundedCornerShape(InfoCardRadius))
        )
        Spacer(Modifier.height(MelodiaSpacing.xs))
        Row(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 4.dp),
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            repeat(CHART_TICK_COUNT) {
                Spacer(modifier = Modifier.width(22.dp).height(11.dp).shimmerBackground(TextBarShape))
            }
        }
    }

    // 亮点卡片区块占位（主卡 + 露边次卡）
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(top = MelodiaSpacing.lg)
    ) {
        Spacer(
            modifier = Modifier
                .padding(horizontal = MelodiaSpacing.md)
                .width(84.dp)
                .height(12.dp)
                .shimmerBackground(TextBarShape)
        )
        Spacer(Modifier.height(MelodiaSpacing.sm + MelodiaSpacing.xs))
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState(), enabled = false)
                .padding(horizontal = MelodiaSpacing.md),
            horizontalArrangement = Arrangement.spacedBy(MelodiaSpacing.sm + MelodiaSpacing.xs)
        ) {
            HighlightCardSkeleton(cardWidth = 276.dp, coverSize = 80.dp, textLines = 3)
            HighlightCardSkeleton(cardWidth = 236.dp, coverSize = 64.dp, textLines = 2)
        }
    }
}

@Composable
private fun HighlightCardSkeleton(
    cardWidth: Dp,
    coverSize: Dp,
    textLines: Int
) {
    Row(
        modifier = Modifier
            .width(cardWidth)
            .clip(RoundedCornerShape(InfoCardRadius))
            .background(MelodiaColors.CardSurface)
            .padding(MelodiaSpacing.md),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(MelodiaSpacing.sm + MelodiaSpacing.xs)
    ) {
        Spacer(
            modifier = Modifier
                .size(coverSize)
                .shimmerBackground(RoundedCornerShape(RadiusCompact))
        )
        Column(modifier = Modifier.weight(1f)) {
            Spacer(modifier = Modifier.fillMaxWidth(0.55f).height(11.dp).shimmerBackground(TextBarShape))
            Spacer(Modifier.height(MelodiaSpacing.xs))
            Spacer(modifier = Modifier.fillMaxWidth(0.9f).height(14.dp).shimmerBackground(TextBarShape))
            if (textLines >= 3) {
                Spacer(Modifier.height(MelodiaSpacing.sm))
                Spacer(modifier = Modifier.fillMaxWidth(0.48f).height(18.dp).shimmerBackground(TextBarShape))
            }
        }
    }
}

@Composable
private fun TodaySkeleton() {
    val heroHorizontal = MelodiaSpacing.md + MelodiaSpacing.xs
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = heroHorizontal, vertical = MelodiaSpacing.lg)
    ) {
        Spacer(modifier = Modifier.width(72.dp).height(13.dp).shimmerBackground(TextBarShape))
        Spacer(Modifier.height(MelodiaSpacing.sm))
        Row(verticalAlignment = Alignment.Bottom) {
            Spacer(modifier = Modifier.width(96.dp).height(56.dp).shimmerBackground(RoundedCornerShape(8.dp)))
            Spacer(Modifier.width(MelodiaSpacing.sm))
            Spacer(
                modifier = Modifier
                    .padding(bottom = 10.dp)
                    .width(28.dp)
                    .height(16.dp)
                    .shimmerBackground(TextBarShape)
            )
        }
        Spacer(Modifier.height(MelodiaSpacing.md))
        Spacer(modifier = Modifier.fillMaxWidth(0.72f).height(18.dp).shimmerBackground(TextBarShape))
    }

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(
                start = MelodiaSpacing.md,
                end = MelodiaSpacing.md,
                top = MelodiaSpacing.sm,
                bottom = MelodiaSpacing.xs
            ),
        horizontalArrangement = Arrangement.End
    ) {
        Spacer(
            modifier = Modifier
                .width(76.dp)
                .height(28.dp)
                .shimmerBackground(RoundedCornerShape(PillRadius))
        )
    }

    repeat(TODAY_SKELETON_ROW_COUNT) {
        SearchResultRowSkeleton()
    }
}

@Composable
private fun YearSkeleton() {
    val heroHorizontal = MelodiaSpacing.md + MelodiaSpacing.xs
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = heroHorizontal, vertical = MelodiaSpacing.lg)
    ) {
        Spacer(modifier = Modifier.width(92.dp).height(13.dp).shimmerBackground(TextBarShape))
        Spacer(Modifier.height(MelodiaSpacing.sm))
        Row(verticalAlignment = Alignment.Bottom) {
            Spacer(modifier = Modifier.width(124.dp).height(56.dp).shimmerBackground(RoundedCornerShape(8.dp)))
            Spacer(Modifier.width(MelodiaSpacing.sm))
            Spacer(
                modifier = Modifier
                    .padding(bottom = 10.dp)
                    .width(32.dp)
                    .height(16.dp)
                    .shimmerBackground(TextBarShape)
            )
        }
        Spacer(Modifier.height(MelodiaSpacing.md))
        Row(horizontalArrangement = Arrangement.spacedBy(MelodiaSpacing.sm)) {
            Spacer(modifier = Modifier.width(84.dp).height(28.dp).shimmerBackground(RoundedCornerShape(PillRadius)))
            Spacer(modifier = Modifier.width(108.dp).height(28.dp).shimmerBackground(RoundedCornerShape(PillRadius)))
        }
    }

    // 历年柱状图区块占位
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = MelodiaSpacing.md)
            .padding(top = MelodiaSpacing.lg)
    ) {
        Spacer(modifier = Modifier.width(72.dp).height(12.dp).shimmerBackground(TextBarShape))
        Spacer(Modifier.height(MelodiaSpacing.sm + MelodiaSpacing.xs))
        Spacer(modifier = Modifier.fillMaxWidth(0.76f).height(20.dp).shimmerBackground(TextBarShape))
        Spacer(Modifier.height(MelodiaSpacing.md))

        val barShape = RoundedCornerShape(RadiusCompact)
        YEAR_BAR_RATIOS.forEach { ratio ->
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(vertical = MelodiaSpacing.xs + 2.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(MelodiaSpacing.sm + MelodiaSpacing.xs)
            ) {
                Spacer(modifier = Modifier.width(42.dp).height(14.dp).shimmerBackground(TextBarShape))
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .height(22.dp)
                        .clip(barShape)
                        .background(MelodiaColors.CardSurface)
                ) {
                    Spacer(
                        modifier = Modifier
                            .fillMaxWidth(ratio)
                            .height(22.dp)
                            .shimmerBackground(barShape)
                    )
                }
                Spacer(modifier = Modifier.width(64.dp).height(12.dp).shimmerBackground(TextBarShape))
            }
        }
    }
}
