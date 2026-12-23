package com.lin0721.linmusic.desktop.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.lin0721.linmusic.desktop.ui.theme.DesktopColors

@Composable
internal fun <T> TabBar(
    tabs: List<T>,
    selected: T,
    label: (T) -> String,
    onSelect: (T) -> Unit,
    modifier: Modifier = Modifier,
    small: Boolean = false
) {
    Row(modifier, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        tabs.forEach { tab ->
            val active = tab == selected
            Box(
                Modifier.clip(RoundedCornerShape(16.dp))
                    .background(if (active) DesktopColors.TextPrimary else DesktopColors.Surface)
                    .clickable { onSelect(tab) }
                    .padding(horizontal = if (small) 12.dp else 16.dp, vertical = if (small) 4.dp else 6.dp)
            ) {
                Text(
                    label(tab),
                    color = if (active) DesktopColors.Pane else DesktopColors.TextPrimary,
                    fontSize = if (small) 13.sp else 14.sp
                )
            }
        }
    }
}
