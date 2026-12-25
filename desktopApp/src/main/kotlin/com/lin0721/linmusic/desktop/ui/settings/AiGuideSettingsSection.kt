package com.lin0721.linmusic.desktop.ui.settings

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.input.pointer.PointerIcon
import androidx.compose.ui.input.pointer.pointerHoverIcon
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.lin0721.linmusic.core.aiguide.AiGuideClient
import com.lin0721.linmusic.core.aiguide.AiGuideConfigStore
import com.lin0721.linmusic.core.aiguide.AiGuideProvider
import com.lin0721.linmusic.core.aiguide.AiGuideWebSearchSupport
import com.lin0721.linmusic.core.aiguide.DEEPSEEK_WEB_SEARCH_MODEL
import com.lin0721.linmusic.core.aiguide.aiGuideWebSearchSupport
import com.lin0721.linmusic.core.i18n.AppI18n
import com.lin0721.linmusic.core.i18n.S
import com.lin0721.linmusic.core.ui.icons.Check
import com.lin0721.linmusic.core.ui.icons.MelodiaIcons
import com.lin0721.linmusic.desktop.ui.components.DesktopDialog
import com.lin0721.linmusic.desktop.ui.components.DialogButton
import com.lin0721.linmusic.desktop.ui.components.DialogTextField
import com.lin0721.linmusic.desktop.ui.components.readTextFromClipboard
import com.lin0721.linmusic.desktop.ui.theme.DesktopColors

internal fun aiGuideSettingsEntries(
    configStore: AiGuideConfigStore,
    client: AiGuideClient
): List<SettingsEntry> {
    val strings = AppI18n.current.settingsDetail.aiGuide
    val providerKeywords = AiGuideProvider.entries.map { strings.providerName(it) }
    val keywords = listOf("ai", "openai", "llm", "api", "key", "model", "导听", "古典", "模型", "接口", "guide")
    return listOf(
        SettingsEntry(
            key = "aiGuideConfig",
            category = SettingsCategory.AiGuide,
            title = strings.sectionTitle,
            subtitle = strings.sectionSubtitle,
            keywords = keywords + providerKeywords + listOf(
                strings.providerLabel,
                strings.baseUrlLabel,
                strings.apiKeyLabel,
                strings.modelLabel,
                strings.fetchModelsAction,
                strings.autoGenerateTitle,
                strings.webSearchTitle,
                strings.testConnectionAction
            )
        ) {
            AiGuideSettingsSection(configStore = configStore, client = client)
        }
    )
}

@Composable
private fun AiGuideSettingsSection(
    configStore: AiGuideConfigStore,
    client: AiGuideClient
) {
    val strings = S.settingsDetail.aiGuide
    val scope = rememberCoroutineScope()
    val stateHolder = remember(configStore, client) {
        AiGuideSettingsState(configStore = configStore, client = client, scope = scope)
    }
    DisposableEffect(stateHolder) {
        onDispose { stateHolder.onDispose() }
    }
    val uiState by stateHolder.uiState.collectAsState()

    Column(
        modifier = Modifier.fillMaxWidth().padding(vertical = 8.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Text(strings.sectionSubtitle, color = DesktopColors.TextGray, fontSize = 12.sp)

        SettingRow(title = strings.providerLabel) {
            SettingsDropdown(
                options = AiGuideProvider.entries,
                current = uiState.provider,
                label = { strings.providerName(it) },
                onSelect = stateHolder::selectProvider,
                menuWidth = 200.dp
            )
        }

        if (uiState.provider == AiGuideProvider.CUSTOM) {
            LabeledField(label = strings.baseUrlLabel) {
                DialogTextField(
                    value = uiState.baseUrl,
                    onValueChange = stateHolder::updateBaseUrl,
                    placeholder = strings.baseUrlPlaceholder,
                    modifier = Modifier.onFocusChanged { if (!it.isFocused) stateHolder.flushPendingSave() }
                )
            }
        }

        LabeledField(
            label = if (uiState.provider.requiresApiKey) strings.apiKeyLabel else strings.apiKeyOptionalLabel
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                DialogTextField(
                    value = uiState.apiKey,
                    onValueChange = stateHolder::updateApiKey,
                    placeholder = strings.apiKeyPlaceholder,
                    visualTransformation = if (uiState.showApiKey) VisualTransformation.None else PasswordVisualTransformation(),
                    modifier = Modifier.weight(1f).onFocusChanged { if (!it.isFocused) stateHolder.flushPendingSave() }
                )
                if (uiState.apiKey.isEmpty()) {
                    SettingsActionButton(
                        text = strings.pasteApiKeyAction,
                        onClick = { stateHolder.pasteApiKey(readTextFromClipboard()) }
                    )
                } else {
                    SettingsActionButton(
                        text = if (uiState.showApiKey) strings.hideApiKeyAction else strings.showApiKeyAction,
                        onClick = stateHolder::toggleShowApiKey
                    )
                }
            }
        }

        LabeledField(label = strings.modelLabel) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                DialogTextField(
                    value = uiState.model,
                    onValueChange = stateHolder::updateModel,
                    placeholder = strings.modelPlaceholder,
                    modifier = Modifier.weight(1f).onFocusChanged { if (!it.isFocused) stateHolder.flushPendingSave() }
                )
                val fetching = uiState.fetchState is FetchModelsState.Fetching
                SettingsActionButton(
                    text = if (fetching) strings.fetchingModels else strings.fetchModelsAction,
                    enabled = !fetching,
                    onClick = stateHolder::fetchModels
                )
            }
            if (uiState.fetchState is FetchModelsState.Failed) {
                val reason = (uiState.fetchState as FetchModelsState.Failed).reason
                Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Text("${strings.fetchModelsFailed}：$reason", color = DesktopColors.Accent, fontSize = 12.sp)
                    Text(strings.fetchModelsManualHint, color = DesktopColors.TextGray, fontSize = 12.sp)
                }
            }
        }

        SettingRow(
            title = strings.autoGenerateTitle,
            subtitle = strings.autoGenerateSubtitle
        ) {
            SettingSwitch(
                checked = uiState.autoGenerate,
                onChange = stateHolder::setAutoGenerate
            )
        }

        val webSearchSupport = aiGuideWebSearchSupport(uiState.provider, uiState.model)
        SettingRow(
            title = strings.webSearchTitle,
            subtitle = when (webSearchSupport) {
                AiGuideWebSearchSupport.SUPPORTED -> strings.webSearchSubtitle
                AiGuideWebSearchSupport.UNSUPPORTED_PROVIDER -> strings.webSearchUnsupportedProvider
                AiGuideWebSearchSupport.UNSUPPORTED_MODEL -> strings.webSearchRequiresModel(DEEPSEEK_WEB_SEARCH_MODEL)
            }
        ) {
            SettingSwitch(
                checked = uiState.webSearch,
                enabled = webSearchSupport == AiGuideWebSearchSupport.SUPPORTED,
                onChange = stateHolder::setWebSearch
            )
        }

        val (statusText, statusColor) = when (val state = uiState.testState) {
            TestConnectionState.Idle -> null to DesktopColors.TextGray
            TestConnectionState.Testing -> strings.testingConnection to DesktopColors.TextGray
            TestConnectionState.Success -> strings.testSuccess to DesktopColors.Accent
            is TestConnectionState.Failed -> "${strings.testFailed}：${state.reason}" to DesktopColors.Accent
        }
        SettingRow(
            title = strings.testConnectionAction,
            subtitle = statusText,
            subtitleColor = statusColor
        ) {
            val testing = uiState.testState is TestConnectionState.Testing
            SettingsActionButton(
                text = if (testing) strings.testingConnection else strings.testConnectionAction,
                enabled = !testing,
                onClick = stateHolder::testConnection
            )
        }
    }

    if (uiState.modelPickerCandidates != null) {
        ModelPickerDialog(
            query = uiState.modelSearchQuery,
            models = uiState.filteredModels,
            selectedModel = uiState.model.trim(),
            onQueryChange = stateHolder::updateModelSearchQuery,
            onSelect = stateHolder::selectModel,
            onDismiss = stateHolder::dismissModelPicker
        )
    }
}

@Composable
private fun ModelPickerDialog(
    query: String,
    models: List<String>,
    selectedModel: String,
    onQueryChange: (String) -> Unit,
    onSelect: (String) -> Unit,
    onDismiss: () -> Unit
) {
    val strings = S.settingsDetail.aiGuide
    DesktopDialog(
        title = strings.selectModelTitle,
        onDismiss = onDismiss,
        width = 440.dp,
        actions = {
            DialogButton(S.common.cancel, onClick = onDismiss)
        }
    ) {
        DialogTextField(
            value = query,
            onValueChange = onQueryChange,
            placeholder = strings.searchModelPlaceholder
        )
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .padding(top = 12.dp)
                .heightIn(min = 120.dp, max = 320.dp)
        ) {
            if (models.isEmpty()) {
                Text(
                    text = strings.noMatchingModel,
                    color = DesktopColors.TextGray,
                    fontSize = 13.sp,
                    modifier = Modifier.align(Alignment.Center)
                )
            } else {
                LazyColumn(
                    modifier = Modifier.fillMaxWidth(),
                    verticalArrangement = Arrangement.spacedBy(2.dp)
                ) {
                    items(models, key = { it }) { modelName ->
                        val selected = modelName == selectedModel
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(6.dp))
                                .background(if (selected) DesktopColors.Surface else DesktopColors.PopupSurface)
                                .pointerHoverIcon(PointerIcon.Hand)
                                .clickable { onSelect(modelName) }
                                .padding(horizontal = 12.dp, vertical = 10.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Text(
                                text = modelName,
                                color = if (selected) DesktopColors.Accent else DesktopColors.TextPrimary,
                                fontSize = 13.sp,
                                fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.weight(1f).padding(end = 8.dp)
                            )
                            if (selected) {
                                Icon(
                                    MelodiaIcons.Check,
                                    contentDescription = null,
                                    tint = DesktopColors.Accent,
                                    modifier = Modifier.size(16.dp)
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun LabeledField(label: String, content: @Composable () -> Unit) {
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Text(label, color = DesktopColors.TextPrimary, fontSize = 14.sp)
        content()
    }
}
