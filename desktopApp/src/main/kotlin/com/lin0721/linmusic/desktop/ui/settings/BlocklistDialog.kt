package com.lin0721.linmusic.desktop.ui.settings

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Icon
import androidx.compose.material3.InputChip
import androidx.compose.material3.InputChipDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.pointer.PointerIcon
import androidx.compose.ui.input.pointer.pointerHoverIcon
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.lin0721.linmusic.core.comment.BlockedCommenter
import com.lin0721.linmusic.core.i18n.S
import com.lin0721.linmusic.core.ui.icons.Close
import com.lin0721.linmusic.core.ui.icons.MelodiaIcons
import com.lin0721.linmusic.desktop.ui.components.DesktopDialog
import com.lin0721.linmusic.desktop.ui.components.DialogButton
import com.lin0721.linmusic.desktop.ui.theme.DesktopColors

// 评论黑名单：点击条目立即解除屏蔽
@Composable
internal fun BlocklistDialog(
    users: List<BlockedCommenter>,
    onUnblock: (BlockedCommenter) -> Unit,
    onDismiss: () -> Unit
) {
    DesktopDialog(
        title = S.settings.blocklistTitle,
        onDismiss = onDismiss,
        actions = { DialogButton(S.common.close, onClick = onDismiss) }
    ) {
        BlocklistContent(users, onUnblock)
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun BlocklistContent(users: List<BlockedCommenter>, onUnblock: (BlockedCommenter) -> Unit) {
    val settingsStrings = S.settings
    val searchStrings = S.search
    Text(
        if (users.isEmpty()) settingsStrings.blocklistEmpty else settingsStrings.blocklistHint,
        color = DesktopColors.TextGray,
        fontSize = 12.sp
    )
    Box(Modifier.fillMaxWidth().heightIn(max = 320.dp).padding(top = 10.dp).verticalScroll(rememberScrollState())) {
        FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            users.forEach { user ->
                InputChip(
                    selected = false,
                    onClick = { onUnblock(user) },
                    label = { Text("${user.nickname} · ${searchStrings.platformDisplayName(user.platform)}", fontSize = 12.sp) },
                    trailingIcon = {
                        Icon(MelodiaIcons.Close, settingsStrings.blocklistRemoveDesc, tint = DesktopColors.TextGray, modifier = Modifier.size(14.dp))
                    },
                    colors = InputChipDefaults.inputChipColors(
                        containerColor = DesktopColors.Surface,
                        labelColor = DesktopColors.TextPrimary
                    ),
                    border = null,
                    modifier = Modifier.height(28.dp).pointerHoverIcon(PointerIcon.Hand)
                )
            }
        }
    }
}
