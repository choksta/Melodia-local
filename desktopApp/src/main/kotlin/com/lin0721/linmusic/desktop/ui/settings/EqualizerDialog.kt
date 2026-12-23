package com.lin0721.linmusic.desktop.ui.settings

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.input.pointer.PointerIcon
import androidx.compose.ui.input.pointer.pointerHoverIcon
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.lin0721.linmusic.core.i18n.S
import com.lin0721.linmusic.core.player.equalizer.EqualizerCurveMath
import com.lin0721.linmusic.core.player.equalizer.EqualizerPreset
import com.lin0721.linmusic.core.player.equalizer.EqualizerPresets
import com.lin0721.linmusic.core.player.equalizer.EqualizerProfile
import com.lin0721.linmusic.core.player.equalizer.ui.EqualizerCurveEditor
import com.lin0721.linmusic.core.player.equalizer.ui.AnimatedChipLabel
import com.lin0721.linmusic.core.player.equalizer.ui.presetChipKey
import com.lin0721.linmusic.core.player.equalizer.ui.revealItem
import com.lin0721.linmusic.core.ui.icons.MelodiaIcons
import com.lin0721.linmusic.desktop.ui.components.DesktopDialog
import com.lin0721.linmusic.desktop.ui.components.DialogButton
import com.lin0721.linmusic.desktop.ui.components.DialogTextField
import com.lin0721.linmusic.desktop.ui.theme.DesktopColors
import com.lin0721.linmusic.feature.settings.ui.EqualizerViewModel

private data class DesktopPresetChipEntry(
    val id: String,
    val label: String,
    val isCustomMarker: Boolean = false,
    val preset: EqualizerPreset? = null
)

@Composable
internal fun EqualizerDialog(
    viewModel: EqualizerViewModel,
    onDismiss: () -> Unit
) {
    val state by viewModel.uiState.collectAsState()
    val audio = S.player.audio

    var showDeviceProfilesDialog by remember { mutableStateOf(false) }
    var showSaveDialog by remember { mutableStateOf(false) }
    var renamingPreset by remember { mutableStateOf<EqualizerPreset?>(null) }
    var deletingPreset by remember { mutableStateOf<EqualizerPreset?>(null) }

    val builtinPresets = remember(audio) { EqualizerPresets.builtins() }
    val chipEntries = remember(state.presetId, builtinPresets, state.customPresets, audio) {
        buildList {
            builtinPresets.forEach { preset ->
                add(DesktopPresetChipEntry(id = preset.id, label = preset.name, preset = preset))
            }
            state.customPresets.forEach { preset ->
                add(DesktopPresetChipEntry(id = preset.id, label = preset.name, preset = preset))
            }
            // 放在末尾，出现或消失时不挤动前面的预设
            if (state.presetId == EqualizerPresets.CUSTOM_ID) {
                add(
                    DesktopPresetChipEntry(
                        id = EqualizerPresets.CUSTOM_ID,
                        label = audio.eqPresetCustom,
                        isCustomMarker = true
                    )
                )
            }
        }
    }

    val selectedUserPreset = state.customPresets.firstOrNull { it.id == state.presetId }?.takeIf { state.enabled }
    val presetChipColors = FilterChipDefaults.filterChipColors(
        containerColor = DesktopColors.Surface,
        labelColor = DesktopColors.TextGray,
        iconColor = DesktopColors.TextGray,
        selectedContainerColor = DesktopColors.TextPrimary,
        selectedLabelColor = DesktopColors.WindowBackground
    )

    val chipListState = rememberLazyListState()
    LaunchedEffect(state.presetId, chipEntries.size) {
        chipListState.revealItem(chipEntries.indexOfFirst { it.id == state.presetId })
    }

    DesktopDialog(
        title = audio.eqTitle,
        width = 560.dp,
        onDismiss = onDismiss,
        actions = {
            DialogButton(
                text = audio.eqCloseAction,
                onClick = onDismiss,
                primary = true
            )
        }
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(modifier = Modifier.weight(1f).padding(end = 12.dp)) {
                Text(
                    text = audio.eqCurrentDeviceLabel,
                    color = DesktopColors.TextGray,
                    fontSize = 11.sp
                )
                Text(
                    text = state.activeDeviceName ?: audio.eqDefaultDeviceName,
                    color = DesktopColors.TextPrimary,
                    fontSize = 13.sp,
                    fontWeight = FontWeight.Medium,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
            SettingsActionButton(
                text = audio.eqManageDevices,
                onClick = { showDeviceProfilesDialog = true }
            )
            Spacer(Modifier.padding(horizontal = 6.dp))
            SettingSwitch(
                checked = state.enabled,
                onChange = viewModel::setEnabled
            )
        }

        if (state.isUsbExclusive) {
            Spacer(Modifier.height(8.dp))
            Text(
                text = audio.eqUsbExclusiveHint,
                color = DesktopColors.AccentText,
                fontSize = 12.sp
            )
        }

        Spacer(Modifier.height(12.dp))

        Box(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(12.dp))
                .background(DesktopColors.Surface)
                .padding(horizontal = 10.dp, vertical = 12.dp)
        ) {
            EqualizerCurveEditor(
                gains = state.gains,
                frequencies = state.frequencies,
                qs = state.qs,
                enabled = state.enabled,
                curveColor = DesktopColors.Accent,
                gridColor = DesktopColors.Divider,
                zeroLineColor = DesktopColors.Outline,
                labelColor = DesktopColors.TextGray,
                knobFillColor = DesktopColors.PopupSurface,
                valueTextColor = DesktopColors.TextPrimary,
                onDragGain = viewModel::onDragGain,
                onDragEnd = viewModel::onDragEnd,
                onGainInput = viewModel::setBandGain,
                onFrequencyInput = viewModel::setBandFrequency,
                onQInput = viewModel::setBandQ
            )
        }

        Spacer(Modifier.height(12.dp))

        LazyRow(
            state = chipListState,
            modifier = Modifier
                .fillMaxWidth()
                .alpha(if (state.enabled) 1f else 0.45f),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            itemsIndexed(chipEntries, key = { _, item -> presetChipKey(item.id, state.chipHandoffPresetId) }) { _, entry ->
                FilterChip(
                    selected = entry.id == state.presetId,
                    onClick = { if (!entry.isCustomMarker) viewModel.applyPreset(entry.id) },
                    enabled = state.enabled,
                    label = { AnimatedChipLabel(entry.label) { Text(it, fontSize = 12.sp) } },
                    colors = presetChipColors,
                    border = null,
                    modifier = Modifier.animateItem().pointerHoverIcon(PointerIcon.Hand)
                )
            }
            item(key = "save_preset_action") {
                FilterChip(
                    selected = false,
                    onClick = { showSaveDialog = true },
                    enabled = state.enabled,
                    label = { Text(audio.eqSaveAsPreset, fontSize = 12.sp) },
                    leadingIcon = { Icon(MelodiaIcons.Plus, contentDescription = null, modifier = Modifier.size(14.dp)) },
                    colors = presetChipColors,
                    border = null,
                    modifier = Modifier.animateItem().pointerHoverIcon(PointerIcon.Hand)
                )
            }
        }

        Spacer(Modifier.height(12.dp))

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = audio.eqAutoPreamp(EqualizerCurveMath.formatGainDb(state.preampDb)),
                color = DesktopColors.TextGray,
                fontSize = 12.sp
            )
            Row(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                // FilterChip 不支持右键，自定义预设的管理放在选中后的操作按钮里
                AnimatedVisibility(visible = selectedUserPreset != null, enter = fadeIn(), exit = fadeOut()) {
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        SettingsActionButton(text = audio.eqRenameAction, onClick = { renamingPreset = selectedUserPreset })
                        SettingsActionButton(text = audio.eqDeleteAction, onClick = { deletingPreset = selectedUserPreset })
                    }
                }
                SettingsActionButton(
                    text = audio.eqResetFlat,
                    onClick = viewModel::resetFlat,
                    enabled = state.enabled
                )
            }
        }
    }

    if (showDeviceProfilesDialog) {
        DesktopDeviceProfilesDialog(
            profiles = state.savedDeviceProfiles,
            activeDeviceKey = state.activeDeviceKey,
            activeDeviceName = state.activeDeviceName,
            customPresets = state.customPresets,
            onClear = viewModel::clearDeviceProfile,
            onDismiss = { showDeviceProfilesDialog = false }
        )
    }

    if (showSaveDialog) {
        DesktopPresetNameDialog(
            title = audio.eqSavePresetTitle,
            initialName = "",
            placeholder = audio.eqPresetNameHint,
            confirmLabel = audio.eqSavePresetAction,
            cancelLabel = audio.eqCancelAction,
            onConfirm = { name ->
                viewModel.saveCustomPreset(name)
                showSaveDialog = false
            },
            onDismiss = { showSaveDialog = false }
        )
    }

    renamingPreset?.let { target ->
        DesktopPresetNameDialog(
            title = audio.eqRenamePresetTitle,
            initialName = target.name,
            placeholder = audio.eqPresetNameHint,
            confirmLabel = audio.eqConfirmAction,
            cancelLabel = audio.eqCancelAction,
            onConfirm = { newName ->
                viewModel.renameCustomPreset(target.id, newName)
                renamingPreset = null
            },
            onDismiss = { renamingPreset = null }
        )
    }

    deletingPreset?.let { target ->
        DesktopDialog(
            title = audio.eqDeletePresetTitle,
            width = 360.dp,
            onDismiss = { deletingPreset = null },
            actions = {
                DialogButton(audio.eqCancelAction, onClick = { deletingPreset = null })
                DialogButton(
                    text = audio.eqDeleteAction,
                    danger = true,
                    onClick = {
                        viewModel.deleteCustomPreset(target.id)
                        deletingPreset = null
                    }
                )
            }
        ) {
            Text(
                text = audio.eqDeletePresetConfirm(target.name),
                color = DesktopColors.TextPrimary,
                fontSize = 13.sp
            )
        }
    }
}

@Composable
private fun DesktopDeviceProfilesDialog(
    profiles: Map<String, EqualizerProfile>,
    activeDeviceKey: String?,
    activeDeviceName: String?,
    customPresets: List<EqualizerPreset>,
    onClear: (String) -> Unit,
    onDismiss: () -> Unit
) {
    val audio = S.player.audio
    val entries = profiles.entries.toList()

    DesktopDialog(
        title = audio.eqManageDevicesTitle,
        width = 420.dp,
        onDismiss = onDismiss,
        actions = {
            DialogButton(audio.eqCloseAction, onClick = onDismiss, primary = true)
        }
    ) {
        if (entries.isEmpty()) {
            Text(
                text = audio.eqManageDevicesEmpty,
                color = DesktopColors.TextGray,
                fontSize = 13.sp
            )
        } else {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(max = 260.dp)
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                entries.forEach { (key, profile) ->
                    val title = if (key == activeDeviceKey && !activeDeviceName.isNullOrBlank()) {
                        "$activeDeviceName ($key)"
                    } else {
                        key
                    }
                    val presetName = EqualizerPresets.displayName(profile.presetId, customPresets)
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f).padding(end = 8.dp)) {
                            Text(
                                text = title,
                                color = DesktopColors.TextPrimary,
                                fontSize = 13.sp,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            Text(
                                text = presetName,
                                color = DesktopColors.TextGray,
                                fontSize = 11.sp
                            )
                        }
                        SettingsActionButton(
                            text = audio.eqClearDeviceProfile,
                            onClick = { onClear(key) }
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun DesktopPresetNameDialog(
    title: String,
    initialName: String,
    placeholder: String,
    confirmLabel: String,
    cancelLabel: String,
    onConfirm: (String) -> Unit,
    onDismiss: () -> Unit
) {
    var text by remember(initialName) { mutableStateOf(initialName) }
    val trimmed = text.trim()

    DesktopDialog(
        title = title,
        width = 360.dp,
        onDismiss = onDismiss,
        actions = {
            DialogButton(cancelLabel, onClick = onDismiss)
            DialogButton(
                text = confirmLabel,
                primary = true,
                enabled = trimmed.isNotEmpty(),
                onClick = { onConfirm(trimmed) }
            )
        }
    ) {
        DialogTextField(
            value = text,
            onValueChange = { text = it },
            placeholder = placeholder,
            onEnter = {
                if (trimmed.isNotEmpty()) {
                    onConfirm(trimmed)
                }
            }
        )
    }
}
