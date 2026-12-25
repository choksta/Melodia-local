package com.lin0721.linmusic.feature.settings.ui

import android.content.ClipboardManager
import android.content.Context
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.ime
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.lin0721.linmusic.core.aiguide.AiGuideProvider
import com.lin0721.linmusic.core.aiguide.AiGuideWebSearchSupport
import com.lin0721.linmusic.core.aiguide.DEEPSEEK_WEB_SEARCH_MODEL
import com.lin0721.linmusic.core.aiguide.aiGuideWebSearchSupport
import com.lin0721.linmusic.core.i18n.S
import com.lin0721.linmusic.core.ui.components.MelodiaButton
import com.lin0721.linmusic.core.ui.components.MelodiaDragHandle
import com.lin0721.linmusic.core.ui.components.MelodiaOutlinedButton
import com.lin0721.linmusic.core.ui.components.MelodiaTextButton
import com.lin0721.linmusic.core.ui.components.PlaceholderTextField
import com.lin0721.linmusic.core.ui.components.SecondaryScreenScaffold
import com.lin0721.linmusic.core.ui.components.rememberSheetUpwardLock
import com.lin0721.linmusic.core.ui.icons.Check
import com.lin0721.linmusic.core.ui.icons.MelodiaIcons
import com.lin0721.linmusic.core.ui.interaction.pressable
import com.lin0721.linmusic.core.ui.theme.BottomSheetShape
import com.lin0721.linmusic.core.ui.theme.MelodiaColors
import com.lin0721.linmusic.core.ui.theme.MelodiaPress
import com.lin0721.linmusic.core.ui.theme.MelodiaSpacing
import com.lin0721.linmusic.feature.player.ui.toLocalizedMessage
import org.koin.androidx.compose.koinViewModel
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withTimeoutOrNull

// 个别输入法不上报收起，超时后照常打开
private const val IME_HIDE_TIMEOUT_MS = 600L

@Composable
fun AiGuideSettingsScreen(
    onBack: () -> Unit,
    viewModel: AiGuideSettingsViewModel = koinViewModel()
) {
    val strings = S.settingsDetail.aiGuide
    SecondaryScreenScaffold(
        title = strings.sectionTitle,
        onBack = {
            viewModel.flushSave()
            onBack()
        }
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = MelodiaSpacing.md)
        ) {
            AiGuideSettingsContent(viewModel = viewModel)
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun AiGuideSettingsContent(
    viewModel: AiGuideSettingsViewModel = koinViewModel()
) {
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()
    val strings = S.settingsDetail.aiGuide
    val playerStrings = S.player.aiGuide
    val sectionTitles = SettingsSubMenu.AI_GUIDE.localizedSectionTitles()
    val context = LocalContext.current
    val focusManager = LocalFocusManager.current
    var showApiKey by rememberSaveable { mutableStateOf(false) }

    LaunchedEffect(uiState.provider) {
        showApiKey = false
    }

    DisposableEffect(viewModel) {
        onDispose {
            viewModel.flushSave()
        }
    }

    SettingsPageColumn {
        item {
            SettingsGroupCard(sectionTitles[0]) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(vertical = MelodiaSpacing.sm),
                    verticalArrangement = Arrangement.spacedBy(MelodiaSpacing.md)
                ) {
                    Text(
                        text = strings.sectionSubtitle,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        fontSize = 13.sp,
                        lineHeight = 18.sp
                    )

                    // 与 FontChoiceChips 一致，使用 FlowRow + FilterChip 换行展示全部服务商
                    Column(verticalArrangement = Arrangement.spacedBy(MelodiaSpacing.xs)) {
                        Text(
                            text = strings.providerLabel,
                            color = MaterialTheme.colorScheme.onSurface,
                            fontSize = 14.sp,
                            fontWeight = FontWeight.Medium
                        )
                        FlowRow(
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            AiGuideProvider.entries.forEach { provider ->
                                FilterChip(
                                    selected = uiState.provider == provider,
                                    onClick = { viewModel.selectProvider(provider) },
                                    label = {
                                        Text(
                                            text = strings.providerName(provider),
                                            fontSize = 12.sp,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                    }
                                )
                            }
                        }
                    }

                    if (uiState.provider == AiGuideProvider.CUSTOM) {
                        OutlinedTextField(
                            value = uiState.baseUrl,
                            onValueChange = viewModel::updateBaseUrl,
                            label = { Text(strings.baseUrlLabel) },
                            placeholder = { Text(strings.baseUrlPlaceholder) },
                            singleLine = true,
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri),
                            modifier = Modifier
                                .fillMaxWidth()
                                .onFocusChanged { if (!it.isFocused) viewModel.flushSave() }
                        )
                    }

                    OutlinedTextField(
                        value = uiState.apiKey,
                        onValueChange = viewModel::updateApiKey,
                        label = {
                            Text(if (uiState.provider.requiresApiKey) strings.apiKeyLabel else strings.apiKeyOptionalLabel)
                        },
                        placeholder = { Text(strings.apiKeyPlaceholder) },
                        singleLine = true,
                        visualTransformation = if (showApiKey) {
                            VisualTransformation.None
                        } else {
                            PasswordVisualTransformation()
                        },
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
                        trailingIcon = {
                            if (uiState.apiKey.isEmpty()) {
                                MelodiaTextButton(
                                    onClick = {
                                        readPlainClipboardText(context)?.let(viewModel::updateApiKey)
                                    }
                                ) {
                                    Text(text = strings.pasteApiKeyAction, fontSize = 12.sp)
                                }
                            } else {
                                MelodiaTextButton(onClick = { showApiKey = !showApiKey }) {
                                    Text(
                                        text = if (showApiKey) strings.hideApiKeyAction else strings.showApiKeyAction,
                                        fontSize = 12.sp
                                    )
                                }
                            }
                        },
                        modifier = Modifier
                            .fillMaxWidth()
                            .onFocusChanged { if (!it.isFocused) viewModel.flushSave() }
                    )

                    val isFetchingModels = uiState.fetchModelsState is AiGuideFetchModelsState.Fetching
                    Column(verticalArrangement = Arrangement.spacedBy(MelodiaSpacing.xs)) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(MelodiaSpacing.sm),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            OutlinedTextField(
                                value = uiState.model,
                                onValueChange = viewModel::updateModel,
                                label = { Text(strings.modelLabel) },
                                placeholder = { Text(strings.modelPlaceholder) },
                                singleLine = true,
                                modifier = Modifier
                                    .weight(1f)
                                    .onFocusChanged { if (!it.isFocused) viewModel.flushSave() }
                            )
                            MelodiaOutlinedButton(
                                onClick = {
                                    focusManager.clearFocus()
                                    viewModel.fetchModels()
                                },
                                enabled = !isFetchingModels
                            ) {
                                if (isFetchingModels) {
                                    CircularProgressIndicator(
                                        strokeWidth = 2.dp,
                                        modifier = Modifier.size(14.dp)
                                    )
                                    Spacer(modifier = Modifier.width(6.dp))
                                    Text(text = strings.fetchingModels, fontSize = 13.sp, maxLines = 1)
                                } else {
                                    Text(text = strings.fetchModelsAction, fontSize = 13.sp, maxLines = 1)
                                }
                            }
                        }

                        when (val fetchState = uiState.fetchModelsState) {
                            is AiGuideFetchModelsState.MissingField -> {
                                Text(
                                    text = strings.missingField(fetchState.field),
                                    color = MelodiaColors.Error,
                                    fontSize = 13.sp,
                                    lineHeight = 18.sp
                                )
                            }

                            is AiGuideFetchModelsState.Failed -> {
                                Text(
                                    text = "${strings.fetchModelsFailed}：${fetchState.error.toLocalizedMessage(playerStrings)}",
                                    color = MelodiaColors.Error,
                                    fontSize = 13.sp,
                                    lineHeight = 18.sp
                                )
                                Text(
                                    text = strings.fetchModelsManualHint,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    fontSize = 12.sp,
                                    lineHeight = 16.sp
                                )
                            }

                            else -> Unit
                        }
                    }

                    val isTesting = uiState.testState is AiGuideTestState.Testing
                    Column(verticalArrangement = Arrangement.spacedBy(MelodiaSpacing.sm)) {
                        MelodiaButton(
                            onClick = viewModel::testConnection,
                            enabled = !isTesting,
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            if (isTesting) {
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    CircularProgressIndicator(
                                        color = MaterialTheme.colorScheme.onPrimary,
                                        strokeWidth = 2.dp,
                                        modifier = Modifier.size(16.dp)
                                    )
                                    Spacer(modifier = Modifier.width(MelodiaSpacing.sm))
                                    Text(text = strings.testingConnection)
                                }
                            } else {
                                Text(text = strings.testConnectionAction)
                            }
                        }

                        when (val testState = uiState.testState) {
                            AiGuideTestState.Success -> {
                                Text(
                                    text = strings.testSuccess,
                                    color = MaterialTheme.colorScheme.primary,
                                    fontSize = 13.sp
                                )
                            }

                            is AiGuideTestState.MissingField -> {
                                Text(
                                    text = strings.missingField(testState.field),
                                    color = MelodiaColors.Error,
                                    fontSize = 13.sp,
                                    lineHeight = 18.sp
                                )
                            }

                            is AiGuideTestState.Failed -> {
                                Text(
                                    text = "${strings.testFailed}：${testState.error.toLocalizedMessage(playerStrings)}",
                                    color = MelodiaColors.Error,
                                    fontSize = 13.sp,
                                    lineHeight = 18.sp
                                )
                            }

                            else -> Unit
                        }
                    }
                }
            }
        }

        item {
            HorizontalDivider(color = MelodiaColors.Divider)
            Spacer(modifier = Modifier.height(MelodiaSpacing.xs))
            SettingsGroupCard(sectionTitles[1]) {
                SettingsSwitchRow(
                    title = strings.autoGenerateTitle,
                    subtitle = strings.autoGenerateSubtitle,
                    checked = uiState.autoGenerateOnTrackChange,
                    onCheckedChange = viewModel::updateAutoGenerateOnTrackChange
                )
                val webSearchSupport = aiGuideWebSearchSupport(uiState.provider, uiState.model)
                SettingsSwitchRow(
                    title = strings.webSearchTitle,
                    subtitle = when (webSearchSupport) {
                        AiGuideWebSearchSupport.SUPPORTED -> strings.webSearchSubtitle
                        AiGuideWebSearchSupport.UNSUPPORTED_PROVIDER -> strings.webSearchUnsupportedProvider
                        AiGuideWebSearchSupport.UNSUPPORTED_MODEL ->
                            strings.webSearchRequiresModel(DEEPSEEK_WEB_SEARCH_MODEL)
                    },
                    checked = uiState.webSearch,
                    onCheckedChange = viewModel::updateWebSearch,
                    enabled = webSearchSupport == AiGuideWebSearchSupport.SUPPORTED
                )
            }
        }
    }

    val fetchSuccess = uiState.fetchModelsState as? AiGuideFetchModelsState.Success
    val pickerReady = rememberReadyAfterImeHidden(uiState.showModelPicker)
    if (uiState.showModelPicker && pickerReady && fetchSuccess != null) {
        AiGuideModelPickerSheet(
            models = fetchSuccess.models,
            selectedModel = uiState.model.trim(),
            onSelect = viewModel::selectModel,
            onDismiss = viewModel::dismissModelPicker
        )
    }
}

// 弹层会避让键盘，须等键盘收完再打开，否则高度随收起动画变化而颤动
@Composable
private fun rememberReadyAfterImeHidden(requested: Boolean): Boolean {
    val focusManager = LocalFocusManager.current
    val density = LocalDensity.current
    val ime = WindowInsets.ime
    var ready by remember { mutableStateOf(false) }
    LaunchedEffect(requested) {
        ready = false
        if (requested) {
            focusManager.clearFocus()
            withTimeoutOrNull(IME_HIDE_TIMEOUT_MS) {
                snapshotFlow { ime.getBottom(density) }.first { it == 0 }
            }
            ready = true
        }
    }
    return ready
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun AiGuideModelPickerSheet(
    models: List<String>,
    selectedModel: String,
    onSelect: (String) -> Unit,
    onDismiss: () -> Unit
) {
    val strings = S.settingsDetail.aiGuide
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    var query by rememberSaveable { mutableStateOf("") }

    // 当前已填模型不在返回列表时置顶，便于保留或切回
    val candidateModels = remember(models, selectedModel) {
        if (selectedModel.isNotEmpty() && models.none { it == selectedModel }) {
            listOf(selectedModel) + models
        } else {
            models
        }
    }
    val filteredModels = remember(candidateModels, query) {
        val keyword = query.trim()
        if (keyword.isEmpty()) candidateModels
        else candidateModels.filter { it.contains(keyword, ignoreCase = true) }
    }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        containerColor = MelodiaColors.Surface,
        shape = BottomSheetShape,
        dragHandle = { MelodiaDragHandle() }
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .nestedScroll(rememberSheetUpwardLock(sheetState))
                .navigationBarsPadding()
                .padding(start = MelodiaSpacing.lg, end = MelodiaSpacing.lg, bottom = MelodiaSpacing.lg),
            verticalArrangement = Arrangement.spacedBy(MelodiaSpacing.sm)
        ) {
            Text(
                text = strings.selectModelTitle,
                color = MaterialTheme.colorScheme.onSurface,
                fontSize = 20.sp,
                fontWeight = FontWeight.ExtraBold
            )

            PlaceholderTextField(
                value = query,
                onValueChange = { query = it },
                placeholder = strings.searchModelPlaceholder,
                containerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.4f)
            )

            if (filteredModels.isEmpty()) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(120.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        text = strings.noMatchingModel,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        fontSize = 14.sp
                    )
                }
            } else {
                LazyColumn(
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(max = 360.dp)
                ) {
                    items(filteredModels, key = { it }) { model ->
                        val isSelected = model == selectedModel
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .pressable(MelodiaPress.Row) { onSelect(model) }
                                .padding(vertical = 12.dp, horizontal = MelodiaSpacing.xs),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Text(
                                text = model,
                                color = if (isSelected) {
                                    MaterialTheme.colorScheme.primary
                                } else {
                                    MaterialTheme.colorScheme.onSurface
                                },
                                fontSize = 15.sp,
                                fontWeight = if (isSelected) FontWeight.SemiBold else FontWeight.Normal,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier
                                    .weight(1f)
                                    .padding(end = MelodiaSpacing.sm)
                            )
                            if (isSelected) {
                                Icon(
                                    imageVector = MelodiaIcons.Check,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.primary,
                                    modifier = Modifier.size(18.dp)
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

private fun readPlainClipboardText(context: Context): String? {
    val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager ?: return null
    val item = clipboard.primaryClip?.takeIf { it.itemCount > 0 }?.getItemAt(0) ?: return null
    return item.coerceToText(context)?.toString()?.trim()?.takeIf { it.isNotEmpty() }
}
