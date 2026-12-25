package com.lin0721.linmusic.core.ui.components

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.lin0721.linmusic.core.i18n.S
import com.lin0721.linmusic.core.ui.theme.MelodiaColors

// 列表尾部或区块级的轻量错误提示，不占满整页
@Composable
fun LoadMoreError(message: String, onRetry: () -> Unit) {
    Column(
        modifier = Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 8.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Text(
            text = message.ifBlank { S.podcast.loadFailed },
            color = MelodiaColors.TextSecondary,
            fontSize = 12.sp,
            textAlign = TextAlign.Center
        )
        MelodiaTextButton(onClick = onRetry) { Text(S.common.retry) }
    }
}
