package com.lin0721.linmusic.feature.settings.ui

import android.content.Intent
import android.net.Uri
import android.os.Environment
import android.provider.DocumentsContract
import com.lin0721.linmusic.core.ui.theme.MelodiaColors
import java.io.File
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.documentfile.provider.DocumentFile
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.lin0721.linmusic.LocalBottomOverlayInset
import com.lin0721.linmusic.core.download.DownloadFolderScanner
import com.lin0721.linmusic.core.i18n.AppI18n
import com.lin0721.linmusic.core.i18n.S
import com.lin0721.linmusic.core.player.AudioEffectSettings
import com.lin0721.linmusic.core.player.CrossfadePolicy
import com.lin0721.linmusic.core.player.equalizer.EqualizerConfig
import com.lin0721.linmusic.core.player.equalizer.EqualizerPresets
import com.lin0721.linmusic.core.player.equalizer.EqualizerProfile
import com.lin0721.linmusic.core.player.equalizer.EqualizerRepository
import com.lin0721.linmusic.core.player.component.NativeComponentState
import com.lin0721.linmusic.core.player.ffmpeg.FfmpegCatalogInfo
import com.lin0721.linmusic.core.player.ffmpeg.FfmpegComponentState
import com.lin0721.linmusic.core.player.ffmpeg.formatComponentSize
import com.lin0721.linmusic.core.preferences.SettingsPreferences
import com.lin0721.linmusic.core.ui.components.MelodiaTextButton
import com.lin0721.linmusic.feature.player.ui.LyricCapsuleSlider
import com.lin0721.linmusic.core.ui.components.ToastManager
import com.lin0721.linmusic.core.ui.theme.MelodiaSpacing
import org.koin.compose.koinInject

private fun resolveDisplayPath(
    context: android.content.Context,
    uriString: String?,
    customDirectoryLabel: String
): String {
    if (uriString.isNullOrBlank()) {
        return "${Environment.getExternalStorageDirectory().absolutePath}/Music/Melodia"
    }
    val uri = Uri.parse(uriString)
    return runCatching {
        val treeDocId = DocumentsContract.getTreeDocumentId(uri)
        val (volumeId, relativePath) = treeDocId.split(":", limit = 2).let { it[0] to it.getOrElse(1) { "" } }
        if (volumeId == "primary") {
            "${Environment.getExternalStorageDirectory().absolutePath}/$relativePath".trimEnd('/')
        } else {
            "$volumeId/$relativePath".trimEnd('/')
        }
    }.getOrElse {
        DocumentFile.fromTreeUri(context, uri)?.name ?: customDirectoryLabel
    }
}

private fun resolveInitialFolderUri(uriString: String?): Uri {
    if (!uriString.isNullOrBlank()) {
        return Uri.parse(uriString)
    }
    runCatching {
        val defaultDir = File(Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_MUSIC), "Melodia")
        if (!defaultDir.exists()) {
            defaultDir.mkdirs()
        }
    }
    return DocumentsContract.buildDocumentUri(
        "com.android.externalstorage.documents",
        "primary:Music/Melodia"
    )
}

@Composable
fun PlaybackSettingsView(
    viewModel: SettingsViewModel,
    onOpenEqualizer: () -> Unit = {}
) {
    val autoPlayNext by viewModel.autoPlayNext.collectAsStateWithLifecycle()
    val localMode by viewModel.isLocalMode.collectAsStateWithLifecycle()
    val playWithOtherApps by viewModel.playWithOtherApps.collectAsStateWithLifecycle()
    val audioOffload by viewModel.audioOffload.collectAsStateWithLifecycle()
    val exclusiveOutput by viewModel.exclusiveOutput.collectAsStateWithLifecycle()
    val resumeAfterExternalInterruption by viewModel.resumeAfterExternalInterruption.collectAsStateWithLifecycle()
    val autoPlayOnStartup by viewModel.autoPlayOnStartup.collectAsStateWithLifecycle()
    val previousRestartsTrack by viewModel.previousRestartsTrack.collectAsStateWithLifecycle()
    val crossfadeEnabled by viewModel.crossfadeEnabled.collectAsStateWithLifecycle()
    val pauseOnHeadsetDisconnect by viewModel.pauseOnHeadsetDisconnect.collectAsStateWithLifecycle()
    val crossfadeDurationMs by viewModel.crossfadeDurationMs.collectAsStateWithLifecycle()
    val audioEffectEnabled by viewModel.audioEffectEnabled.collectAsStateWithLifecycle()
    val audioEffectPreset by viewModel.audioEffectPreset.collectAsStateWithLifecycle()
    val audioEffectBands by viewModel.audioEffectBands.collectAsStateWithLifecycle()
    val bassBoostStrength by viewModel.bassBoostStrength.collectAsStateWithLifecycle()
    val streamCacheEnabled by viewModel.streamCacheEnabled.collectAsStateWithLifecycle()
    val downloadFolderUri by viewModel.downloadFolderUri.collectAsStateWithLifecycle()
    val downloadLyricsEnabled by viewModel.downloadLyricsEnabled.collectAsStateWithLifecycle()
    val smartCrossfadeEnabled by viewModel.smartCrossfadeEnabled.collectAsStateWithLifecycle()
    val loudnessNormalizationEnabled by viewModel.loudnessNormalizationEnabled.collectAsStateWithLifecycle()
    val dynamicCoverEnabled by viewModel.dynamicCoverEnabled.collectAsStateWithLifecycle()
    val mvBackgroundEnabled by viewModel.mvBackgroundEnabled.collectAsStateWithLifecycle()
    val mvBackgroundResolution by viewModel.mvBackgroundResolution.collectAsStateWithLifecycle()
    val mvBackgroundDisplayMode by viewModel.mvBackgroundDisplayMode.collectAsStateWithLifecycle()
    val notificationButtons by viewModel.notificationButtons.collectAsStateWithLifecycle()
    val playerButtonLayout by viewModel.playerButtonLayout.collectAsStateWithLifecycle()
    val playbackController: com.lin0721.linmusic.core.player.PlaybackController = koinInject()
    val equalizerRepository: EqualizerRepository = koinInject()
    val eqConfig by equalizerRepository.config.collectAsStateWithLifecycle(initialValue = EqualizerConfig())
    val eqProfile by equalizerRepository.activeProfile.collectAsStateWithLifecycle(initialValue = EqualizerProfile())
    val playMode by playbackController.playMode.collectAsStateWithLifecycle()
    val ffmpegState by viewModel.ffmpegComponentState.collectAsStateWithLifecycle()
    val ffmpegCatalogInfo by viewModel.ffmpegCatalogInfo.collectAsStateWithLifecycle()
    val decryptState by viewModel.decryptComponentState.collectAsStateWithLifecycle()
    val decryptCatalogInfo by viewModel.decryptCatalogInfo.collectAsStateWithLifecycle()
    val decryptLoadFailureReason by viewModel.decryptLoadFailureReason.collectAsStateWithLifecycle()
    var showNotificationButtonsSheet by remember { mutableStateOf(false) }
    var showPlayerButtonsSheet by remember { mutableStateOf(false) }
    var showFfmpegDialog by remember { mutableStateOf(false) }
    var showDecryptDialog by remember { mutableStateOf(false) }
    var showMvResolutionSheet by remember { mutableStateOf(false) }
    var showMvDisplayModeSheet by remember { mutableStateOf(false) }
    val pd = S.settingsDetail.playbackDownload
    val sys = S.system
    val listSeparator = S.settings.listSeparator
    val sectionTitles = SettingsSubMenu.PLAYBACK.localizedSectionTitles()

    LaunchedEffect(Unit) {
        viewModel.refreshFfmpegCatalog()
        viewModel.refreshDecryptCatalog()
    }

    // 渲染播放的子设置项
    SettingsPageColumn {
        item {
            SettingsGroupCard(sectionTitles[0]) {
                val enabledButtonsSummary = remember(notificationButtons, pd, sys, listSeparator) {
                    val titles = notificationButtons.filter { it.visible }.map { notificationButtonTitle(it.item, sys) }
                    if (titles.isEmpty()) pd.onlyFixedNotificationButtons
                    else pd.notificationButtonsEnabledSummary(titles.joinToString(listSeparator))
                }
                SettingsRow(
                    title = pd.notificationButtonsTitle,
                    subtitle = enabledButtonsSummary,
                    onClick = { showNotificationButtonsSheet = true }
                )
                HorizontalDivider(color = MelodiaColors.Divider)
                val playerButtonsSummary = remember(playerButtonLayout, pd, listSeparator) {
                    val actionTitles = playerButtonLayout.actionButtons.filter { it.visible }.map { pd.playerButtonTitle(it.item) }
                    pd.playerButtonsSummary(
                        pd.playerButtonTitle(playerButtonLayout.leftSlot),
                        pd.playerButtonTitle(playerButtonLayout.rightSlot)
                    ) + if (actionTitles.isNotEmpty()) pd.playerButtonsToolsSuffix(actionTitles.joinToString(listSeparator)) else ""
                }
                SettingsRow(
                    title = pd.playerButtonsTitle,
                    subtitle = playerButtonsSummary,
                    onClick = { showPlayerButtonsSheet = true }
                )
                if (SettingsPlatformFilter.isItemVisible(SettingsSubMenu.PLAYBACK, pd.autoPlayRecommendTitle, localMode)) {
                    HorizontalDivider(color = MelodiaColors.Divider)
                    SettingsSwitchRow(
                        title = pd.autoPlayRecommendTitle,
                        subtitle = pd.autoPlayRecommendSubtitle,
                        checked = autoPlayNext,
                        onCheckedChange = { viewModel.updateAutoPlayNext(it) }
                    )
                }
                HorizontalDivider(color = MelodiaColors.Divider)
                SettingsSwitchRow(
                    title = pd.playWithOthersTitle,
                    subtitle = pd.playWithOthersSubtitle,
                    checked = playWithOtherApps,
                    onCheckedChange = { viewModel.updatePlayWithOtherApps(it) }
                )
                HorizontalDivider(color = MelodiaColors.Divider)
                SettingsSwitchRow(
                    title = pd.hardwareDecodeTitle,
                    subtitle = pd.hardwareDecodeSubtitle,
                    checked = audioOffload,
                    onCheckedChange = { viewModel.updateAudioOffload(it) }
                )
                HorizontalDivider(color = MelodiaColors.Divider)
                SettingsSwitchRow(
                    title = pd.usbExclusiveTitle,
                    subtitle = pd.usbExclusiveSubtitle,
                    checked = exclusiveOutput,
                    onCheckedChange = { viewModel.updateExclusiveOutput(it) }
                )
                HorizontalDivider(color = MelodiaColors.Divider)
                SettingsSwitchRow(
                    title = pd.resumeAfterInterruptTitle,
                    subtitle = pd.resumeAfterInterruptSubtitle,
                    checked = resumeAfterExternalInterruption,
                    onCheckedChange = { viewModel.updateResumeAfterExternalInterruption(it) }
                )
                HorizontalDivider(color = MelodiaColors.Divider)
                SettingsSwitchRow(
                    title = "拔出耳机时暂停",
                    subtitle = "拔掉有线耳机、蓝牙耳机断开或收回耳机盒时自动暂停，避免突然外放",
                    checked = pauseOnHeadsetDisconnect,
                    onCheckedChange = { viewModel.updatePauseOnHeadsetDisconnect(it) }
                )
                HorizontalDivider(color = MelodiaColors.Divider)
                SettingsSwitchRow(
                    title = pd.autoPlayOnStartupTitle,
                    subtitle = pd.autoPlayOnStartupSubtitle,
                    checked = autoPlayOnStartup,
                    onCheckedChange = { viewModel.updateAutoPlayOnStartup(it) }
                )
                HorizontalDivider(color = MelodiaColors.Divider)
                SettingsSwitchRow(
                    title = pd.previousRestartsTrackTitle,
                    subtitle = pd.previousRestartsTrackSubtitle,
                    checked = previousRestartsTrack,
                    onCheckedChange = { viewModel.updatePreviousRestartsTrack(it) }
                )
                HorizontalDivider(color = MelodiaColors.Divider)
                SettingsSwitchRow(
                    title = pd.loudnessNormTitle,
                    subtitle = pd.loudnessNormSubtitle,
                    checked = loudnessNormalizationEnabled,
                    onCheckedChange = { viewModel.updateLoudnessNormalizationEnabled(it) }
                )
                HorizontalDivider(color = MelodiaColors.Divider)
                val eqAudio = S.player.audio
                val eqSubtitle = if (eqConfig.enabled) {
                    eqAudio.eqEntrySubtitleOn(
                        EqualizerPresets.displayName(eqProfile.presetId, eqConfig.customPresets)
                    )
                } else {
                    eqAudio.eqEntrySubtitleOff
                }
                SettingsRow(
                    title = eqAudio.eqTitle,
                    subtitle = eqSubtitle,
                    onClick = onOpenEqualizer
                )
                HorizontalDivider(color = MelodiaColors.Divider)
                SettingsSwitchRow(
                    title = pd.crossfadeTitle,
                    subtitle = pd.crossfadeSubtitle,
                    checked = crossfadeEnabled,
                    onCheckedChange = { viewModel.updateCrossfadeEnabled(it) }
                )
                if (crossfadeEnabled) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(vertical = 12.dp)
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(pd.crossfadeDurationLabel, color = MaterialTheme.colorScheme.onSurface, fontSize = 15.sp)
                            Text(
                                text = "${crossfadeDurationMs} ms",
                                color = MaterialTheme.colorScheme.primary,
                                fontSize = 14.sp,
                                fontWeight = FontWeight.Bold
                            )
                        }
                        Spacer(modifier = Modifier.height(10.dp))
                        LyricCapsuleSlider(
                            value = crossfadeDurationMs,
                            onValueChange = { viewModel.updateCrossfadeDurationMs(CrossfadePolicy.normalizeDurationMs(it)) },
                            valueRange = CrossfadePolicy.MIN_DURATION_MS.toFloat()..CrossfadePolicy.MAX_DURATION_MS.toFloat(),
                            startLabel = pd.crossfadeShort,
                            endLabel = pd.crossfadeLong
                        )
                    }
                    SettingsSwitchRow(
                        title = pd.smartCrossfadeTitle,
                        subtitle = pd.smartCrossfadeSubtitle,
                        checked = smartCrossfadeEnabled,
                        onCheckedChange = { viewModel.updateSmartCrossfadeEnabled(it) }
                    )
                }

                HorizontalDivider(color = MelodiaColors.Divider)
                SettingsSwitchRow(
                    title = "音效调节",
                    subtitle = "均衡器与低音增强，蓝牙与扬声器均生效；开启后会自动关闭硬件音频解码",
                    checked = audioEffectEnabled,
                    onCheckedChange = { viewModel.updateAudioEffectEnabled(it) }
                )
                if (audioEffectEnabled) {
                    // 控件本体与播放页弹层共用，避免两处各维护一套
                    AudioEffectControls(
                        preset = audioEffectPreset,
                        bands = audioEffectBands,
                        bassStrength = bassBoostStrength,
                        onPresetSelected = viewModel::updateAudioEffectPreset,
                        onBandChanged = viewModel::updateAudioEffectBand,
                        onBassChanged = viewModel::updateBassBoostStrength
                    )
                }

                HorizontalDivider(color = MelodiaColors.Divider)
                SettingsSwitchRow(
                    title = pd.dynamicCoverTitle,
                    subtitle = pd.dynamicCoverSubtitle,
                    checked = dynamicCoverEnabled,
                    onCheckedChange = { viewModel.updateDynamicCoverEnabled(it) }
                )
                HorizontalDivider(color = MelodiaColors.Divider)
                SettingsSwitchRow(
                    title = pd.mvBackgroundTitle,
                    subtitle = pd.mvBackgroundSubtitle,
                    checked = mvBackgroundEnabled,
                    onCheckedChange = { viewModel.updateMvBackgroundEnabled(it) }
                )
                HorizontalDivider(color = MelodiaColors.Divider)
                SettingsRow(
                    title = pd.mvResolutionTitle,
                    subtitle = pd.mvResolutionLabel(mvBackgroundResolution),
                    onClick = { showMvResolutionSheet = true }
                )
                HorizontalDivider(color = MelodiaColors.Divider)
                SettingsRow(
                    title = pd.mvDisplayModeTitle,
                    subtitle = pd.mvDisplayModeLabel(mvBackgroundDisplayMode),
                    onClick = { showMvDisplayModeSheet = true }
                )
                HorizontalDivider(color = MelodiaColors.Divider)
                val hasFfmpegUpdate = viewModel.hasFfmpegUpdate(ffmpegState, ffmpegCatalogInfo)
                val ffmpegStatusText = componentStatusText(ffmpegState, ffmpegCatalogInfo, hasFfmpegUpdate, pd)
                SettingsRow(
                    title = pd.ffmpegTitle,
                    subtitle = pd.ffmpegSubtitle(ffmpegStatusText),
                    onClick = {
                        viewModel.refreshFfmpegCatalog()
                        showFfmpegDialog = true
                    }
                )
                HorizontalDivider(color = MelodiaColors.Divider)
                val hasDecryptUpdate = viewModel.hasDecryptUpdate(decryptState, decryptCatalogInfo)
                val decryptBaseStatus = componentStatusText(decryptState, decryptCatalogInfo, hasDecryptUpdate, pd)
                val decryptStatusText = decryptLoadFailureReason?.let { pd.decryptLoadFailed(it) } ?: decryptBaseStatus
                SettingsRow(
                    title = pd.decryptTitle,
                    subtitle = pd.decryptSubtitle(decryptStatusText),
                    onClick = {
                        viewModel.refreshDecryptCatalog()
                        showDecryptDialog = true
                    }
                )
            }
        }
    }

    if (showNotificationButtonsSheet) {
        NotificationButtonsSheet(
            layout = notificationButtons,
            onLayoutChange = { viewModel.updateNotificationButtons(it) },
            onDismiss = { showNotificationButtonsSheet = false }
        )
    }

    if (showPlayerButtonsSheet) {
        PlayerButtonsSheet(
            config = playerButtonLayout,
            onConfigChange = { viewModel.updatePlayerButtonLayout(it) },
            onDismiss = { showPlayerButtonsSheet = false },
            playMode = playMode
        )
    }

    if (showFfmpegDialog) {
        NativeComponentDialog(
            title = pd.ffmpegTitle,
            body = pd.ffmpegDialogBody,
            state = ffmpegState,
            catalogInfo = ffmpegCatalogInfo,
            hasUpdate = viewModel.hasFfmpegUpdate(ffmpegState, ffmpegCatalogInfo),
            extraError = null,
            onInstallOrUpdate = { viewModel.installOrUpdateFfmpegComponent() },
            onRefreshCatalog = { viewModel.refreshFfmpegCatalog() },
            onDelete = {
                viewModel.deleteFfmpegComponent()
                showFfmpegDialog = false
            },
            onDismiss = {
                viewModel.cancelFfmpegInstallOrRestore()
                showFfmpegDialog = false
            }
        )
    }

    if (showDecryptDialog) {
        NativeComponentDialog(
            title = pd.decryptTitle,
            body = pd.decryptDialogBody,
            state = decryptState,
            catalogInfo = decryptCatalogInfo,
            hasUpdate = viewModel.hasDecryptUpdate(decryptState, decryptCatalogInfo),
            extraError = decryptLoadFailureReason?.let { pd.decryptLoadFailed(it) },
            onInstallOrUpdate = { viewModel.installOrUpdateDecryptComponent() },
            onRefreshCatalog = { viewModel.refreshDecryptCatalog() },
            onDelete = {
                viewModel.deleteDecryptComponent()
                showDecryptDialog = false
            },
            onDismiss = {
                viewModel.cancelDecryptInstallOrRestore()
                showDecryptDialog = false
            }
        )
    }

    if (showMvResolutionSheet) {
        OptionPickerSheet(
            title = pd.mvResolutionPickerTitle,
            options = SettingsPreferences.MV_RESOLUTION_OPTIONS.map { it.toString() to pd.mvResolutionLabel(it) },
            selected = mvBackgroundResolution.toString(),
            onSelect = { selected ->
                selected.toIntOrNull()?.let(viewModel::updateMvBackgroundResolution)
                showMvResolutionSheet = false
            },
            onDismiss = { showMvResolutionSheet = false }
        )
    }

    if (showMvDisplayModeSheet) {
        OptionPickerSheet(
            title = pd.mvDisplayModePickerTitle,
            options = SettingsPreferences.MV_DISPLAY_MODE_OPTIONS.map { it to pd.mvDisplayModeLabel(it) },
            selected = mvBackgroundDisplayMode,
            onSelect = { selected ->
                viewModel.updateMvBackgroundDisplayMode(selected)
                showMvDisplayModeSheet = false
            },
            onDismiss = { showMvDisplayModeSheet = false }
        )
    }
}

private fun componentStatusText(
    state: FfmpegComponentState,
    catalogInfo: FfmpegCatalogInfo,
    hasUpdate: Boolean,
    pd: com.lin0721.linmusic.core.i18n.strings.SettingsPlaybackDownloadStrings
): String = when (state) {
    NativeComponentState.NotInstalled ->
        catalogInfo.remoteSizeBytes?.let { pd.ffmpegStatusNotInstalledSized(formatComponentSize(it)) }
            ?: pd.ffmpegStatusNotInstalled
    is NativeComponentState.Downloading -> {
        val pct = state.progress?.let { (it * 100).toInt() } ?: 0
        pd.ffmpegStatusDownloading(pct)
    }
    is NativeComponentState.Installed -> buildString {
        append(pd.ffmpegStatusInstalled(state.version, formatComponentSize(state.sizeBytes)))
        if (hasUpdate && catalogInfo.remoteVersion != null) {
            append(pd.ffmpegUpdateAvailableSuffix(catalogInfo.remoteVersion!!))
        }
    }
    is NativeComponentState.RestartRequired ->
        pd.decryptStatusRestartRequired(state.version, formatComponentSize(state.sizeBytes))
    is NativeComponentState.Failed -> pd.ffmpegStatusFailed(state.reason)
}

@Composable
private fun NativeComponentDialog(
    title: String,
    body: String,
    state: FfmpegComponentState,
    catalogInfo: FfmpegCatalogInfo,
    hasUpdate: Boolean,
    extraError: String?,
    onInstallOrUpdate: () -> Unit,
    onRefreshCatalog: () -> Unit,
    onDelete: () -> Unit,
    onDismiss: () -> Unit
) {
    val isDownloading = state is NativeComponentState.Downloading
    val isInstalled = state is NativeComponentState.Installed || state is NativeComponentState.RestartRequired
    val pd = S.settingsDetail.playbackDownload
    val common = S.common

    AlertDialog(
        onDismissRequest = { if (!isDownloading) onDismiss() },
        title = {
            Text(title, color = MelodiaColors.TextPrimary, fontWeight = FontWeight.Bold)
        },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(
                    text = body,
                    color = MelodiaColors.TextSecondary,
                    fontSize = 13.sp,
                    lineHeight = 18.sp
                )
                if (extraError != null) {
                    Text(
                        text = extraError,
                        color = MelodiaColors.Error,
                        fontSize = 13.sp,
                        lineHeight = 18.sp
                    )
                }
                when (state) {
                    NativeComponentState.NotInstalled -> {
                        Text(pd.ffmpegDialogStateNotInstalled, color = MelodiaColors.TextPrimary, fontSize = 13.sp)
                    }
                    is NativeComponentState.Installed -> {
                        Text(
                            text = pd.ffmpegDialogInstalledVersion(state.version, formatComponentSize(state.sizeBytes)),
                            color = MelodiaColors.TextPrimary,
                            fontSize = 13.sp
                        )
                    }
                    is NativeComponentState.RestartRequired -> {
                        Text(
                            text = pd.decryptStatusRestartRequired(state.version, formatComponentSize(state.sizeBytes)),
                            color = MelodiaColors.TextPrimary,
                            fontSize = 13.sp
                        )
                    }
                    is NativeComponentState.Downloading -> {
                        val progress = state.progress
                        if (progress != null) {
                            LinearProgressIndicator(
                                progress = { progress },
                                modifier = Modifier.fillMaxWidth()
                            )
                            Text(
                                text = common.ffmpegDownloadingProgress(
                                    (progress * 100).toInt(),
                                    formatComponentSize(state.downloadedBytes),
                                    formatComponentSize(state.totalBytes)
                                ),
                                color = MelodiaColors.TextSecondary,
                                fontSize = 12.sp
                            )
                        } else {
                            LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
                            Text(common.ffmpegConnecting, color = MelodiaColors.TextSecondary, fontSize = 12.sp)
                        }
                    }
                    is NativeComponentState.Failed -> {
                        Text(
                            text = state.reason,
                            color = MelodiaColors.Error,
                            fontSize = 13.sp,
                            lineHeight = 18.sp
                        )
                    }
                }
                when {
                    catalogInfo.checking -> {
                        Text(pd.ffmpegCheckingRemote, color = MelodiaColors.TextTertiary, fontSize = 12.sp)
                    }
                    catalogInfo.remoteVersion != null -> {
                        val sizeText = catalogInfo.remoteSizeBytes?.let { formatComponentSize(it) }
                        Text(
                            text = pd.ffmpegRemoteVersion(catalogInfo.remoteVersion!!, sizeText),
                            color = MelodiaColors.TextSecondary,
                            fontSize = 12.sp
                        )
                    }
                    catalogInfo.error != null -> {
                        Text(
                            text = pd.ffmpegDirectoryCheckFailed(catalogInfo.error!!),
                            color = MelodiaColors.TextTertiary,
                            fontSize = 12.sp
                        )
                    }
                }
            }
        },
        confirmButton = {
            when {
                isDownloading -> {
                    MelodiaTextButton(enabled = false, onClick = {}) {
                        Text(common.downloading, color = MelodiaColors.TextTertiary)
                    }
                }
                isInstalled && !hasUpdate -> {
                    MelodiaTextButton(
                        enabled = !catalogInfo.checking,
                        onClick = onRefreshCatalog
                    ) {
                        Text(
                            text = if (catalogInfo.checking) pd.ffmpegButtonChecking else pd.ffmpegButtonCheckUpdate,
                            color = MaterialTheme.colorScheme.primary,
                            fontWeight = FontWeight.Bold
                        )
                    }
                }
                else -> {
                    val label = when {
                        isInstalled && hasUpdate -> pd.ffmpegButtonUpdate
                        state is NativeComponentState.Failed -> common.retry
                        else -> common.download
                    }
                    MelodiaTextButton(onClick = onInstallOrUpdate) {
                        Text(label, color = MaterialTheme.colorScheme.primary, fontWeight = FontWeight.Bold)
                    }
                }
            }
        },
        dismissButton = {
            Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                if (isInstalled && !isDownloading) {
                    MelodiaTextButton(onClick = onDelete) {
                        Text(common.delete, color = MaterialTheme.colorScheme.error, fontWeight = FontWeight.Bold)
                    }
                }
                MelodiaTextButton(onClick = onDismiss) {
                    Text(if (isDownloading) common.cancel else common.close, color = MaterialTheme.colorScheme.onSurface)
                }
            }
        },
        containerColor = MaterialTheme.colorScheme.surface,
        shape = MaterialTheme.shapes.medium
    )
}

@Composable
fun DownloadSettingsView(viewModel: SettingsViewModel) {
    val context = LocalContext.current
    val streamCacheEnabled by viewModel.streamCacheEnabled.collectAsStateWithLifecycle()
    val downloadFolderUri by viewModel.downloadFolderUri.collectAsStateWithLifecycle()
    val downloadLyricsEnabled by viewModel.downloadLyricsEnabled.collectAsStateWithLifecycle()
    val downloadFuzzyLegacyId by viewModel.downloadFuzzyLegacyId.collectAsStateWithLifecycle()
    val askDownloadQuality by viewModel.askDownloadQuality.collectAsStateWithLifecycle()
    val folderScanner: DownloadFolderScanner = koinInject()
    val scanning by folderScanner.scanning.collectAsStateWithLifecycle()
    val pd = S.settingsDetail.playbackDownload
    val sectionTitles = SettingsSubMenu.DOWNLOAD_STORAGE.localizedSectionTitles()

    val folderPickerLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.OpenDocumentTree()
    ) { uri ->
        if (uri == null) return@rememberLauncherForActivityResult
        context.contentResolver.takePersistableUriPermission(
            uri,
            Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION
        )
        // 保留旧目录持久权限，避免已有下载文件丢失读取授权
        viewModel.updateDownloadFolderUri(uri.toString())
        ToastManager.showToast(AppI18n.current.settingsDetail.playbackDownload.downloadFolderUpdatedToast)
    }

    val scanPickerLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.OpenDocumentTree()
    ) { uri ->
        if (uri == null) return@rememberLauncherForActivityResult
        folderScanner.launchScan(uri) { count ->
            val strings = AppI18n.current.settingsDetail.playbackDownload
            ToastManager.showToast(
                when {
                    count == null -> strings.downloadFolderReadFailedToast
                    count == 0 -> strings.downloadFolderNoAudioToast
                    else -> strings.downloadScanSuccessToast(count)
                }
            )
        }
    }

    val downloadFolderSubtitle = remember(downloadFolderUri, pd) {
        resolveDisplayPath(context, downloadFolderUri, pd.customDirectoryLabel)
    }

    SettingsPageColumn {
        item {
            SettingsGroupCard(sectionTitles[0]) {
                SettingsSwitchRow(
                    title = pd.streamCacheTitle,
                    subtitle = pd.streamCacheSubtitle,
                    checked = streamCacheEnabled,
                    onCheckedChange = { viewModel.updateStreamCacheEnabled(it) }
                )
                HorizontalDivider(color = MelodiaColors.Divider)
                SettingsRow(
                    title = pd.downloadFolderTitle,
                    subtitle = downloadFolderSubtitle,
                    onClick = {
                        val initialUri = resolveInitialFolderUri(downloadFolderUri)
                        folderPickerLauncher.launch(initialUri)
                    }
                )
                HorizontalDivider(color = MelodiaColors.Divider)
                SettingsRow(
                    title = pd.scanDownloadedTitle,
                    subtitle = if (scanning) pd.scanDownloadedScanning else pd.scanDownloadedSubtitle,
                    onClick = {
                        if (!scanning) scanPickerLauncher.launch(resolveInitialFolderUri(downloadFolderUri))
                    }
                )
                HorizontalDivider(color = MelodiaColors.Divider)
                SettingsSwitchRow(
                    title = pd.legacyMatchTitle,
                    subtitle = pd.legacyMatchSubtitle,
                    checked = downloadFuzzyLegacyId,
                    onCheckedChange = { viewModel.updateDownloadFuzzyLegacyId(it) }
                )
                HorizontalDivider(color = MelodiaColors.Divider)
                SettingsSwitchRow(
                    title = pd.embedLyricsTitle,
                    subtitle = pd.embedLyricsSubtitle,
                    checked = downloadLyricsEnabled,
                    onCheckedChange = { viewModel.updateDownloadLyricsEnabled(it) }
                )
                HorizontalDivider(color = MelodiaColors.Divider)
                SettingsSwitchRow(
                    title = pd.askDownloadQualityTitle,
                    subtitle = pd.askDownloadQualitySubtitle,
                    checked = askDownloadQuality,
                    onCheckedChange = { viewModel.updateAskDownloadQuality(it) }
                )
                if (!downloadFolderUri.isNullOrBlank()) {
                    HorizontalDivider(color = MelodiaColors.Divider)
                    SettingsRow(
                        title = pd.resetDownloadFolderTitle,
                        subtitle = pd.resetDownloadFolderSubtitle,
                        onClick = {
                            viewModel.updateDownloadFolderUri(null)
                            ToastManager.showToast(pd.resetDownloadFolderToast)
                        }
                    )
                }
            }
        }
    }
}

// 频段与增益的显示格式化已移到 AudioEffectControls.kt，与播放页弹层共用
