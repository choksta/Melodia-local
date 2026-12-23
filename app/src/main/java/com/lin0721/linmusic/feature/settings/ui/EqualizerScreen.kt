package com.lin0721.linmusic.feature.settings.ui

import android.content.ActivityNotFoundException
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.AssistChip
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.lin0721.linmusic.LocalBottomOverlayInset
import com.lin0721.linmusic.core.i18n.S
import com.lin0721.linmusic.core.player.SystemAudioEffectHelper
import com.lin0721.linmusic.core.player.equalizer.EqualizerCurveMath
import com.lin0721.linmusic.core.player.equalizer.EqualizerPreset
import com.lin0721.linmusic.core.player.equalizer.EqualizerPresets
import com.lin0721.linmusic.core.player.equalizer.ui.AnimatedChipLabel
import com.lin0721.linmusic.core.player.equalizer.ui.EqualizerCurveEditor
import com.lin0721.linmusic.core.player.equalizer.ui.presetChipKey
import com.lin0721.linmusic.core.player.equalizer.ui.revealItem
import com.lin0721.linmusic.core.ui.components.MelodiaSwitch
import com.lin0721.linmusic.core.ui.components.MelodiaTextButton
import com.lin0721.linmusic.core.ui.components.PlaceholderTextField
import com.lin0721.linmusic.core.ui.components.SecondaryScreenScaffold
import com.lin0721.linmusic.core.ui.components.ToastManager
import com.lin0721.linmusic.core.ui.icons.MelodiaIcons
import com.lin0721.linmusic.core.ui.theme.MelodiaColors
import com.lin0721.linmusic.core.ui.theme.MelodiaSpacing
import org.koin.androidx.compose.koinViewModel

private data class PresetChipEntry(
    val id: String,
    val label: String,
    val isCustomMarker: Boolean = false,
    val preset: EqualizerPreset? = null
)

@Composable
fun EqualizerScreen(
    onBack: () -> Unit,
    viewModel: EqualizerViewModel = koinViewModel()
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    val context = LocalContext.current
    val audio = S.player.audio
    val colorScheme = MaterialTheme.colorScheme

    var showDeviceProfilesDialog by remember { mutableStateOf(false) }
    var showSaveDialog by remember { mutableStateOf(false) }
    var renamingPreset by remember { mutableStateOf<EqualizerPreset?>(null) }
    var deletingPreset by remember { mutableStateOf<EqualizerPreset?>(null) }

    val systemAudioEffectAvailable = remember(context) {
        SystemAudioEffectHelper.isSystemAudioEffectAvailable(context)
    }

    val builtinPresets = remember(audio) { EqualizerPresets.builtins() }
    val chipEntries = remember(state.presetId, builtinPresets, state.customPresets, audio) {
        buildList {
            builtinPresets.forEach { preset ->
                add(PresetChipEntry(id = preset.id, label = preset.name, preset = preset))
            }
            state.customPresets.forEach { preset ->
                add(PresetChipEntry(id = preset.id, label = preset.name, preset = preset))
            }
            // 放在末尾，出现或消失时不挤动前面的预设
            if (state.presetId == EqualizerPresets.CUSTOM_ID) {
                add(
                    PresetChipEntry(
                        id = EqualizerPresets.CUSTOM_ID,
                        label = audio.eqPresetCustom,
                        isCustomMarker = true
                    )
                )
            }
        }
    }

    val selectedUserPreset = state.customPresets.firstOrNull { it.id == state.presetId }?.takeIf { state.enabled }

    val chipListState = rememberLazyListState()
    LaunchedEffect(state.presetId, chipEntries.size) {
        chipListState.revealItem(chipEntries.indexOfFirst { it.id == state.presetId })
    }

    SecondaryScreenScaffold(
        title = audio.eqTitle,
        onBack = onBack
    ) {
        LazyColumn(
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(
                start = MelodiaSpacing.md,
                end = MelodiaSpacing.md,
                top = MelodiaSpacing.sm,
                bottom = LocalBottomOverlayInset.current + MelodiaSpacing.lg
            ),
            verticalArrangement = Arrangement.spacedBy(MelodiaSpacing.md)
        ) {
            // 顶部总开关
            item {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = audio.eqTitle,
                        color = colorScheme.onSurface,
                        fontSize = 18.sp,
                        fontWeight = FontWeight.SemiBold
                    )
                    MelodiaSwitch(
                        checked = state.enabled,
                        onCheckedChange = viewModel::setEnabled
                    )
                }
            }

            // 当前设备与设备配置管理入口
            item {
                Surface(
                    shape = RoundedCornerShape(12.dp),
                    color = colorScheme.surfaceVariant.copy(alpha = 0.55f),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 14.dp, vertical = 10.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f).padding(end = 8.dp)) {
                            Text(
                                text = audio.eqCurrentDeviceLabel,
                                color = colorScheme.onSurfaceVariant,
                                fontSize = 12.sp
                            )
                            Text(
                                text = state.activeDeviceName ?: audio.eqDefaultDeviceName,
                                color = colorScheme.onSurface,
                                fontSize = 14.sp,
                                fontWeight = FontWeight.Medium,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                        MelodiaTextButton(onClick = { showDeviceProfilesDialog = true }) {
                            Text(audio.eqManageDevices)
                        }
                    }
                }
            }

            // USB 独占输出提示
            if (state.isUsbExclusive) {
                item {
                    Text(
                        text = audio.eqUsbExclusiveHint,
                        color = colorScheme.tertiary,
                        fontSize = 12.sp,
                        modifier = Modifier.padding(horizontal = 4.dp)
                    )
                }
            }

            // 交互式频响曲线控件
            item {
                Surface(
                    shape = RoundedCornerShape(16.dp),
                    color = colorScheme.surfaceVariant.copy(alpha = 0.35f),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    EqualizerCurveEditor(
                        gains = state.gains,
                        frequencies = state.frequencies,
                        qs = state.qs,
                        enabled = state.enabled,
                        curveColor = colorScheme.primary,
                        gridColor = colorScheme.outlineVariant,
                        zeroLineColor = colorScheme.outline,
                        labelColor = colorScheme.onSurfaceVariant,
                        knobFillColor = colorScheme.surface,
                        valueTextColor = colorScheme.onSurface,
                        onDragGain = viewModel::onDragGain,
                        onDragEnd = viewModel::onDragEnd,
                        onGainInput = viewModel::setBandGain,
                        onFrequencyInput = viewModel::setBandFrequency,
                        onQInput = viewModel::setBandQ,
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 14.dp)
                    )
                }
            }

            // 预设 Chip 横向滚动
            item {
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
                            label = { AnimatedChipLabel(entry.label) { Text(it, fontSize = 13.sp) } },
                            modifier = Modifier.animateItem()
                        )
                    }
                    item(key = "save_preset_action") {
                        AssistChip(
                            onClick = { showSaveDialog = true },
                            enabled = state.enabled,
                            label = { Text(audio.eqSaveAsPreset, fontSize = 13.sp) },
                            leadingIcon = { Icon(MelodiaIcons.Plus, contentDescription = null, modifier = Modifier.size(16.dp)) },
                            modifier = Modifier.animateItem()
                        )
                    }
                }
            }

            // 自动前级与恢复平直
            item {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(top = 4.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = audio.eqAutoPreamp(EqualizerCurveMath.formatGainDb(state.preampDb)),
                        color = colorScheme.onSurfaceVariant,
                        fontSize = 13.sp
                    )
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        // FilterChip 不支持长按，自定义预设的管理放在选中后的操作按钮里
                        AnimatedVisibility(visible = selectedUserPreset != null, enter = fadeIn(), exit = fadeOut()) {
                            Row {
                                MelodiaTextButton(onClick = { renamingPreset = selectedUserPreset }) {
                                    Text(audio.eqRenameAction)
                                }
                                MelodiaTextButton(onClick = { deletingPreset = selectedUserPreset }) {
                                    Text(audio.eqDeleteAction, color = colorScheme.error)
                                }
                            }
                        }
                        MelodiaTextButton(
                            onClick = viewModel::resetFlat,
                            enabled = state.enabled
                        ) {
                            Text(audio.eqResetFlat)
                        }
                    }
                }
            }

            // 系统音效入口（仅 Android 且系统可用时显示）
            if (systemAudioEffectAvailable) {
                item {
                    HorizontalDivider(color = MelodiaColors.Divider)
                    SettingsRow(
                        title = audio.eqSystemAudioEffectTitle,
                        subtitle = if (state.isUsbExclusive) {
                            audio.eqSystemAudioEffectUsbHint
                        } else {
                            audio.eqSystemAudioEffectSubtitle
                        },
                        onClick = {
                            val intent = SystemAudioEffectHelper.buildSystemAudioEffectIntent(
                                packageName = context.packageName
                            )
                            try {
                                context.startActivity(intent)
                            } catch (_: ActivityNotFoundException) {
                                ToastManager.showToast(audio.eqSystemAudioEffectUnavailable)
                            }
                        }
                    )
                }
            }
        }
    }

    if (showDeviceProfilesDialog) {
        DeviceProfilesDialog(
            profiles = state.savedDeviceProfiles,
            activeDeviceKey = state.activeDeviceKey,
            activeDeviceName = state.activeDeviceName,
            customPresets = state.customPresets,
            onClear = viewModel::clearDeviceProfile,
            onDismiss = { showDeviceProfilesDialog = false }
        )
    }

    if (showSaveDialog) {
        PresetNameDialog(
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
        PresetNameDialog(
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
        AlertDialog(
            onDismissRequest = { deletingPreset = null },
            title = { Text(audio.eqDeletePresetTitle, color = colorScheme.onSurface, fontWeight = FontWeight.Bold) },
            text = { Text(audio.eqDeletePresetConfirm(target.name), color = colorScheme.onSurfaceVariant, fontSize = 14.sp) },
            confirmButton = {
                MelodiaTextButton(
                    onClick = {
                        viewModel.deleteCustomPreset(target.id)
                        deletingPreset = null
                    },
                    colors = ButtonDefaults.textButtonColors(contentColor = colorScheme.error)
                ) {
                    Text(audio.eqDeleteAction, fontWeight = FontWeight.Bold)
                }
            },
            dismissButton = {
                MelodiaTextButton(onClick = { deletingPreset = null }) {
                    Text(audio.eqCancelAction, color = colorScheme.onSurface)
                }
            },
            containerColor = colorScheme.surface,
            shape = MaterialTheme.shapes.medium
        )
    }
}

@Composable
private fun DeviceProfilesDialog(
    profiles: Map<String, com.lin0721.linmusic.core.player.equalizer.EqualizerProfile>,
    activeDeviceKey: String?,
    activeDeviceName: String?,
    customPresets: List<EqualizerPreset>,
    onClear: (String) -> Unit,
    onDismiss: () -> Unit
) {
    val audio = S.player.audio
    val colorScheme = MaterialTheme.colorScheme
    val entries = profiles.entries.toList()

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(audio.eqManageDevicesTitle, color = colorScheme.onSurface, fontWeight = FontWeight.Bold) },
        text = {
            if (entries.isEmpty()) {
                Text(
                    text = audio.eqManageDevicesEmpty,
                    color = colorScheme.onSurfaceVariant,
                    fontSize = 14.sp
                )
            } else {
                Column(
                    modifier = Modifier
                        .heightIn(max = 360.dp)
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
                                    color = colorScheme.onSurface,
                                    fontSize = 14.sp,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                                Text(
                                    text = presetName,
                                    color = colorScheme.onSurfaceVariant,
                                    fontSize = 12.sp
                                )
                            }
                            MelodiaTextButton(
                                onClick = { onClear(key) },
                                colors = ButtonDefaults.textButtonColors(contentColor = colorScheme.error)
                            ) {
                                Text(audio.eqClearDeviceProfile)
                            }
                        }
                    }
                }
            }
        },
        confirmButton = {
            MelodiaTextButton(onClick = onDismiss) {
                Text(audio.eqCloseAction, color = colorScheme.onSurface)
            }
        },
        containerColor = colorScheme.surface,
        shape = MaterialTheme.shapes.medium
    )
}

@Composable
private fun PresetNameDialog(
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
    val colorScheme = MaterialTheme.colorScheme

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title, color = colorScheme.onSurface, fontWeight = FontWeight.Bold) },
        text = {
            PlaceholderTextField(
                value = text,
                onValueChange = { text = it },
                placeholder = placeholder
            )
        },
        confirmButton = {
            MelodiaTextButton(
                onClick = { onConfirm(trimmed) },
                enabled = trimmed.isNotEmpty(),
                colors = ButtonDefaults.textButtonColors(contentColor = colorScheme.primary)
            ) {
                Text(confirmLabel, fontWeight = FontWeight.Bold)
            }
        },
        dismissButton = {
            MelodiaTextButton(onClick = onDismiss) {
                Text(cancelLabel, color = colorScheme.onSurface)
            }
        },
        containerColor = colorScheme.surface,
        shape = MaterialTheme.shapes.medium
    )
}
