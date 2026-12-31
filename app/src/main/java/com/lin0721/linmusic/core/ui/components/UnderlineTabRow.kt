package com.lin0721.linmusic.core.ui.components

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.snap
import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.onPlaced
import androidx.compose.ui.layout.positionInParent
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.lin0721.linmusic.core.ui.interaction.pressable
import com.lin0721.linmusic.core.ui.theme.LocalUiMotion
import com.lin0721.linmusic.core.ui.theme.MelodiaPress
import com.lin0721.linmusic.core.ui.theme.MelodiaSpacing
import com.lin0721.linmusic.core.ui.theme.TabColorDurationMs
import com.lin0721.linmusic.core.ui.theme.uiTween
import kotlin.math.roundToInt

// 选中项带细线的文字页签，放不下时可横滑；counts 是页签名后面的数量，大于 0 才显示
@Composable
fun UnderlineTabRow(
    items: List<String>,
    selectedIndex: Int,
    onSelected: (Int) -> Unit,
    modifier: Modifier = Modifier,
    counts: List<Int> = emptyList(),
    contentPadding: PaddingValues = PaddingValues(horizontal = MelodiaSpacing.md),
    spacing: Dp = 22.dp
) {
    val motion = LocalUiMotion.current
    val density = LocalDensity.current
    val scrollState = rememberScrollState()
    val tabCenters = remember(items) { mutableStateMapOf<Int, Int>() }
    val selectedCenter = tabCenters[selectedIndex]
    // 首次拿到中心坐标时直接落位，避免下划线从左侧滑入
    var hasInitializedIndicator by remember(items) { mutableStateOf(false) }
    LaunchedEffect(selectedCenter) {
        if (selectedCenter != null) {
            hasInitializedIndicator = true
            motion.scrollBy(scrollState, (selectedCenter - scrollState.viewportSize / 2 - scrollState.value).toFloat())
        }
    }
    val indicatorWidthPx = with(density) { 28.dp.toPx() }
    val targetIndicatorX = (selectedCenter ?: 0) - indicatorWidthPx / 2f
    val indicatorX by animateFloatAsState(
        targetValue = targetIndicatorX,
        animationSpec = if (hasInitializedIndicator) uiTween(TabColorDurationMs) else snap(),
        label = "underline_tab_indicator_x"
    )

    Box(
        modifier = modifier
            .fillMaxWidth()
            .horizontalScroll(scrollState)
            .padding(contentPadding)
    ) {
        Row(
            horizontalArrangement = Arrangement.spacedBy(spacing)
        ) {
            items.forEachIndexed { index, title ->
                val selected = index == selectedIndex
                val textColor by animateColorAsState(
                    targetValue = if (selected) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.onSurfaceVariant,
                    animationSpec = uiTween(TabColorDurationMs),
                    label = "underline_tab_color"
                )
                Column(
                    horizontalAlignment = Alignment.CenterHorizontally,
                    modifier = Modifier
                        .onPlaced { tabCenters[index] = it.positionInParent().x.toInt() + it.size.width / 2 }
                        .pressable(MelodiaPress.Tab) { onSelected(index) }
                        .padding(vertical = MelodiaSpacing.xs)
                ) {
                    Row(
                        horizontalArrangement = Arrangement.spacedBy(MelodiaSpacing.xs),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = title,
                            color = textColor,
                            fontSize = 15.sp,
                            fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
                            maxLines = 1
                        )
                        counts.getOrNull(index)?.takeIf { it > 0 }?.let { count ->
                            Text(
                                text = count.toString(),
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                fontSize = 12.sp,
                                maxLines = 1
                            )
                        }
                    }
                    // 占位高度保持与原来一致，不影响外部引用方的排版
                    Spacer(modifier = Modifier.height(8.dp))
                }
            }
        }
        if (selectedCenter != null) {
            Box(
                modifier = Modifier
                    .align(Alignment.BottomStart)
                    .padding(bottom = MelodiaSpacing.xs)
                    .offset { IntOffset(indicatorX.roundToInt(), 0) }
                    .height(2.dp)
                    .width(28.dp)
                    .background(MaterialTheme.colorScheme.primary, shape = RoundedCornerShape(1.dp))
            )
        }
    }
}
