package com.lin0721.linmusic.feature.settings.ui

import android.content.Context
import androidx.compose.animation.*
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.*
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.lin0721.linmusic.core.ui.back.BackTransitionGestureState
import com.lin0721.linmusic.core.ui.back.MelodiaTransitionBackHandler
import com.lin0721.linmusic.core.ui.back.PredictiveBackTransitionContainer
import com.lin0721.linmusic.core.ui.back.predictiveContentTransform
import com.lin0721.linmusic.core.ui.back.rememberPredictiveBackTransition
import com.lin0721.linmusic.core.ui.components.AdaptiveContentWidth
import com.lin0721.linmusic.core.ui.components.MelodiaIconButton
import com.lin0721.linmusic.core.ui.components.MelodiaButton
import com.lin0721.linmusic.core.ui.components.MelodiaSwitch
import com.lin0721.linmusic.core.ui.components.PlaceholderTextField
import com.lin0721.linmusic.LocalBottomOverlayInset
import com.lin0721.linmusic.LocalGlobalOverlayOpen
import com.lin0721.linmusic.core.ui.components.ToastManager
import com.lin0721.linmusic.core.ui.interaction.pressable
import com.lin0721.linmusic.core.ui.theme.*
import com.lin0721.linmusic.core.ui.theme.LocalUiMotion
import com.lin0721.linmusic.core.ui.theme.MelodiaColors
import kotlinx.coroutines.flow.collectLatest
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.lin0721.linmusic.core.i18n.AppI18n
import com.lin0721.linmusic.core.i18n.S
import com.lin0721.linmusic.core.i18n.strings.SettingsStrings
import com.lin0721.linmusic.core.i18n.strings.SettingsSubMenuText
import com.lin0721.linmusic.core.player.floatinglyric.FloatingLyricRequests
import org.koin.androidx.compose.koinViewModel
import org.koin.compose.koinInject
import java.io.Serializable
import com.lin0721.linmusic.core.ui.theme.MelodiaSpacing
import com.lin0721.linmusic.core.ui.icons.MelodiaIcons
import com.lin0721.linmusic.core.ui.icons.Subtitles
import com.lin0721.linmusic.core.ui.icons.Sparkle
import com.lin0721.linmusic.core.ui.icons.ArrowBack
import com.lin0721.linmusic.core.ui.icons.ChevronRight
import com.lin0721.linmusic.core.ui.icons.HighQuality
import com.lin0721.linmusic.core.ui.icons.Link
import com.lin0721.linmusic.core.ui.icons.Comment
import com.lin0721.linmusic.core.ui.icons.Info
import com.lin0721.linmusic.core.ui.icons.Palette
import com.lin0721.linmusic.core.ui.icons.Phone
import com.lin0721.linmusic.core.ui.icons.PlayCircleOutline
import com.lin0721.linmusic.core.ui.icons.Storage
import com.lin0721.linmusic.core.ui.icons.Wifi
import com.lin0721.linmusic.core.ui.icons.FolderOpen
import com.lin0721.linmusic.feature.localmusic.ui.settings.LocalMusicSettingsContent

// 定义多级菜单类型。sectionTitles 与子页面 SettingsGroupCard 的标题及顺序一致，子页面按下标引用；主菜单预览取前两项
enum class SettingsSubMenu(val icon: ImageVector) {
    ACCOUNT(MelodiaIcons.Person),
    LOCAL_SCAN(MelodiaIcons.FolderOpen),
    PLAYBACK(MelodiaIcons.PlayCircleOutline),
    QUALITY_SOURCES(MelodiaIcons.HighQuality),
    DOWNLOAD_STORAGE(MelodiaIcons.Storage),
    NETWORK(MelodiaIcons.Wifi),
    // 本仓库不提供独立关于页（定制），因此不包含上游的 ABOUT 分组
    LYRICS(MelodiaIcons.Subtitles),
    AI_GUIDE(MelodiaIcons.Sparkle),
    APPEARANCE(MelodiaIcons.Palette),
    SYSTEM(MelodiaIcons.Plugin);

    fun text(strings: SettingsStrings = AppI18n.current.settings): SettingsSubMenuText = when (this) {
        ACCOUNT -> strings.subMenuAccount
        LOCAL_SCAN -> strings.subMenuLocalScan
        PLAYBACK -> strings.subMenuPlayback
        QUALITY_SOURCES -> strings.subMenuQualitySources
        DOWNLOAD_STORAGE -> strings.subMenuDownloadStorage
        NETWORK -> strings.subMenuNetwork
        LYRICS -> strings.subMenuLyrics
        AI_GUIDE -> strings.subMenuAiGuide
        APPEARANCE -> strings.subMenuAppearance
        SYSTEM -> strings.subMenuSystem
    }

    val title: String get() = text().title
    val sectionTitles: List<String> get() = text().sectionTitles

    @Composable
    @ReadOnlyComposable
    fun localizedTitle(): String = text(S.settings).title

    @Composable
    @ReadOnlyComposable
    fun localizedSectionTitles(): List<String> = text(S.settings).sectionTitles
}

// 设置页内的层级：主菜单 → 子菜单 → 均衡器
internal sealed interface SettingsPage : Serializable {
    val depth: Int
    val parent: SettingsPage

    data object Main : SettingsPage {
        override val depth get() = 0
        override val parent get() = Main
    }

    data class SubMenu(val menu: SettingsSubMenu) : SettingsPage {
        override val depth get() = 1
        override val parent get() = Main
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SettingsScreen(
    onBack: () -> Unit,
    viewModel: SettingsViewModel = koinViewModel()
) {
    val context = LocalContext.current
    // 缩放变更会重建 Activity，当前打开的页面要随之保留
    var activePage by rememberSaveable { mutableStateOf<SettingsPage>(SettingsPage.Main) }
    val pageStateHolder = rememberSaveableStateHolder()
    val navigateUp = {
        // 关闭的页面不留现场，再次进入从顶部开始
        pageStateHolder.removeState(activePage)
        activePage = activePage.parent
    }
    val floatingLyricRequests: FloatingLyricRequests = koinInject()
    val pendingLyricSettings by floatingLyricRequests.pendingOpenSettings.collectAsStateWithLifecycle()
    LaunchedEffect(pendingLyricSettings) {
        if (pendingLyricSettings && floatingLyricRequests.consumeOpenSettings()) {
            activePage = SettingsPage.SubMenu(SettingsSubMenu.LYRICS)
        }
    }

    // 全局浮层开着时让位，避免抢先吞掉本该用来关浮层的返回事件
    val backGestureState = remember { BackTransitionGestureState<SettingsPage>() }
    MelodiaTransitionBackHandler(
        enabled = activePage != SettingsPage.Main && !LocalGlobalOverlayOpen.current,
        currentState = activePage,
        targetState = activePage.parent,
        gestureState = backGestureState,
        onBack = navigateUp
    )
    
    // 监听 Toast 提示消息
    LaunchedEffect(viewModel) {
        viewModel.toastEvent.collectLatest { msg ->
            ToastManager.showToast(msg)
        }
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = {
                    Text(
                        text = when (val page = activePage) {
                            SettingsPage.Main -> S.settings.settingsTitle
                            is SettingsPage.SubMenu -> page.menu.localizedTitle()
                        },
                        fontSize = 20.sp,
                        fontWeight = FontWeight.Bold,
                        color = MaterialTheme.colorScheme.onBackground
                    )
                },
                navigationIcon = {
                    MelodiaIconButton(
                        onClick = {
                            if (activePage == SettingsPage.Main) onBack() else navigateUp()
                        }
                    ) {
                        Icon(
                            imageVector = MelodiaIcons.ArrowBack,
                            contentDescription = S.common.back,
                            tint = MaterialTheme.colorScheme.onBackground
                        )
                    }
                },
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = MelodiaColors.PageFill
                )
            )
        },
        containerColor = MelodiaColors.PageFill
    ) { innerPadding ->
        AdaptiveContentWidth(
            modifier = Modifier.padding(innerPadding)
        ) {
            // 使用 SeekableTransitionState 实现各级页面的平滑切换及预见式跟手返回
            val motion = LocalUiMotion.current
            val menuTransition = rememberPredictiveBackTransition(
                currentState = activePage,
                gestureState = backGestureState,
                label = "SettingsMenuTransition"
            )
            menuTransition.AnimatedContent(
                transitionSpec = {
                    predictiveContentTransform(backGestureState) {
                        motion.transform(
                            if (targetState.depth >= initialState.depth) {
                                // 进入下一级：从右往左滑入
                                slideInHorizontally { width -> width } + fadeIn() togetherWith
                                        slideOutHorizontally { width -> -width } + fadeOut()
                            } else {
                                // 返回上一级：从左向右滑入
                                slideInHorizontally { width -> -width } + fadeIn() togetherWith
                                        slideOutHorizontally { width -> width } + fadeOut()
                            }
                        )
                    }
                }
            ) { page ->
                PredictiveBackTransitionContainer(
                    parentTransition = menuTransition,
                    itemState = page,
                    gestureState = backGestureState,
                    containerColor = MelodiaColors.PageFill
                ) {
                    // 进入下一级后保留上一级的滚动位置
                    pageStateHolder.SaveableStateProvider(page) {
                        when (page) {
                            SettingsPage.Main -> MainSettingsMenu(
                                onNavigate = { activePage = SettingsPage.SubMenu(it) },
                                onBack = onBack,
                                viewModel = viewModel
                            )
                            is SettingsPage.SubMenu -> SubMenuContent(
                                subMenu = page.menu,
                                viewModel = viewModel,
                                context = context
                            )
                        }
                    }
                }
            }
        }
    }
}

// 主设置列表菜单
@Composable
private fun MainSettingsMenu(
    onNavigate: (SettingsSubMenu) -> Unit,
    onBack: () -> Unit,
    viewModel: SettingsViewModel
) {
    val isLoggedIn by viewModel.isLoggedIn.collectAsStateWithLifecycle()
    val localMode by viewModel.isLocalMode.collectAsStateWithLifecycle()
    val settingsStrings = S.settings
    var query by rememberSaveable { mutableStateOf("") }
    val supportsTabletPlayer = supportsMelodiaTabletPlayer
    val searchResult = remember(query, localMode, settingsStrings, supportsTabletPlayer) {
        SettingsSearchIndex.search(query, localMode, settingsStrings, supportsTabletPlayer)
    }
    val highlightColor = MelodiaColors.AccentText

    LazyColumn(
        modifier = Modifier
            .fillMaxSize()
            .padding(horizontal = MelodiaSpacing.md),
        verticalArrangement = Arrangement.spacedBy(MelodiaSpacing.md),
        contentPadding = PaddingValues(bottom = LocalBottomOverlayInset.current + 16.dp, top = 8.dp)
    ) {
        item {
            PlaceholderTextField(
                value = query,
                onValueChange = { query = it },
                placeholder = settingsStrings.searchPlaceholder,
                modifier = Modifier.padding(horizontal = 0.dp),
                containerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.4f)
            )
        }

        if (query.isNotBlank()) {
            if (searchResult.entries.isEmpty()) {
                item {
                    Text(
                        text = settingsStrings.searchNoResult,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        fontSize = 13.sp,
                        modifier = Modifier.padding(MelodiaSpacing.xs)
                    )
                }
            } else {
                if (searchResult.isApproximate) {
                    item {
                        Text(
                            text = settingsStrings.searchApproximateHint,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            fontSize = 13.sp,
                            modifier = Modifier.padding(MelodiaSpacing.xs)
                        )
                    }
                }
                items(searchResult.entries, key = { it.id }) { entry ->
                    val subtitle = "${entry.subMenu.text(settingsStrings).title} · ${entry.section}"
                    SettingsRow(
                        title = SettingsSearchMatcher.highlight(entry.title, searchResult.highlightTerms, highlightColor),
                        subtitle = SettingsSearchMatcher.highlight(subtitle, searchResult.highlightTerms, highlightColor),
                        onClick = { onNavigate(entry.subMenu) }
                    )
                }
            }
            return@LazyColumn
        }

        // 多级设置菜单入口组
        item {
            Column(modifier = Modifier.fillMaxWidth()) {
                Text(
                    text = settingsStrings.generalSettingsGroup,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    fontSize = 13.sp,
                    fontWeight = FontWeight.Bold,
                    modifier = Modifier.padding(start = MelodiaSpacing.xs, bottom = MelodiaSpacing.sm)
                )
                SettingsPlatformFilter.visibleSubMenus(localMode).forEach { item ->
                    SettingsMainMenuRow(
                        icon = item.icon,
                        title = item.text(settingsStrings).title,
                        subtitle = SettingsPlatformFilter.subtitle(item, localMode, settingsStrings),
                        onClick = { onNavigate(item) }
                    )
                }
            }
        }

        // 关于与更新：手动检查 + 启动自动检查
        item {
            val isChecking by viewModel.isCheckingUpdate.collectAsStateWithLifecycle()
            val available by viewModel.availableUpdate.collectAsStateWithLifecycle()
            val autoCheck by viewModel.autoCheckUpdateEnabled.collectAsStateWithLifecycle()

            SettingsGroupCard(title = "关于与更新") {
                SettingsRow(
                    title = "检查更新",
                    subtitle = when {
                        isChecking -> "正在检查…"
                        available != null -> "发现新版本 ${available!!.versionName}，点击查看"
                        else -> "当前版本 ${viewModel.appVersionName}（${viewModel.appVersionCode}）"
                    },
                    onClick = {
                        if (available != null) viewModel.openUpdateDialog() else viewModel.checkForUpdate()
                    }
                )
                SettingsSwitchRow(
                    title = "启动时自动检查",
                    subtitle = "打开应用后静默查询 GitHub 发布页，发现新版本时在底部提示",
                    checked = autoCheck,
                    onCheckedChange = { viewModel.updateAutoCheckUpdateEnabled(it) }
                )
            }
        }

        // 底部账户操作按钮组，仅登录态显示
        if (isLoggedIn) item {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(top = MelodiaSpacing.md),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                // 退出登录按钮
                MelodiaButton(
                    onClick = {
                        viewModel.executeLogout {
                            onBack()
                        }
                    },
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(50.dp),
                    shape = RoundedCornerShape(PillRadiusLarge),
                    colors = ButtonDefaults.buttonColors(containerColor = Color.Transparent),
                    border = BorderStroke(1.dp, MelodiaColors.Accent.copy(alpha = 0.6f))
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.Center
                    ) {
                        Icon(
                            imageVector = MelodiaIcons.Logout,
                            contentDescription = null,
                            tint = MelodiaColors.Accent,
                            modifier = Modifier.size(20.dp)
                        )
                        Spacer(modifier = Modifier.width(8.dp))
                        Text(
                            text = settingsStrings.logoutCurrentAccount,
                            color = MelodiaColors.AccentText,
                            fontSize = 15.sp,
                            fontWeight = FontWeight.Bold
                        )
                    }
                }
            }
        }
    }
}

// 统一子菜单内容分发器
@Composable
private fun SubMenuContent(
    subMenu: SettingsSubMenu,
    viewModel: SettingsViewModel,
    context: Context
) {
    val localMode by viewModel.isLocalMode.collectAsStateWithLifecycle()
    Box(
        modifier = Modifier
            .fillMaxSize()
            .padding(horizontal = MelodiaSpacing.md)
    ) {
        when (subMenu) {
            SettingsSubMenu.ACCOUNT -> MultiPlatformAccountSettingsView(viewModel)
            SettingsSubMenu.LOCAL_SCAN -> LocalMusicSettingsContent(
                contentPadding = PaddingValues(top = 8.dp, bottom = LocalBottomOverlayInset.current + 16.dp)
            )
            SettingsSubMenu.PLAYBACK -> PlaybackSettingsView(viewModel)
            SettingsSubMenu.QUALITY_SOURCES -> SettingsMergedPage {
                AudioQualitySettingsView(viewModel)
                AudioSourcesSettingsView(viewModel)
            }
            SettingsSubMenu.DOWNLOAD_STORAGE -> SettingsMergedPage {
                if (SettingsPlatformFilter.isSectionVisible(subMenu, subMenu.sectionTitles[0], localMode)) {
                    DownloadSettingsView(viewModel)
                }
                StorageSettingsView(viewModel, context)
            }
            SettingsSubMenu.NETWORK -> NetworkSettingsView(viewModel)
            SettingsSubMenu.APPEARANCE -> AppearanceSettingsView(viewModel)
            SettingsSubMenu.SYSTEM -> SystemSettingsView(viewModel)
            SettingsSubMenu.LYRICS -> LyricsSettingsView(viewModel)
            SettingsSubMenu.AI_GUIDE -> AiGuideSettingsContent()
        }
    }
}

// ─── 辅助卡片及布局小组件 (不带 private，以便同包子模块访问) ───

@Composable
fun SettingsGroupCard(
    title: String,
    content: @Composable ColumnScope.() -> Unit
) {
    Column(modifier = Modifier.fillMaxWidth()) {
        Text(
            text = title,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            fontSize = 13.sp,
            fontWeight = FontWeight.Bold,
            modifier = Modifier.padding(start = MelodiaSpacing.xs, bottom = MelodiaSpacing.sm)
        )
        Column(content = content)
    }
}

@Composable
private fun SettingsMainMenuRow(
    icon: ImageVector,
    title: String,
    subtitle: String,
    onClick: () -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .pressable(MelodiaPress.Row, onClick = onClick)
            .padding(vertical = 14.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Icon(
            imageVector = icon,
            contentDescription = null,
            tint = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.size(22.dp)
        )
        Spacer(modifier = Modifier.width(MelodiaSpacing.md))
        Column(modifier = Modifier.weight(1f).padding(end = MelodiaSpacing.sm)) {
            Text(
                text = title,
                color = MaterialTheme.colorScheme.onSurface,
                fontSize = 15.sp
            )
            if (subtitle.isNotEmpty()) {
                Spacer(modifier = Modifier.height(2.dp))
                Text(
                    text = subtitle,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    fontSize = 12.sp,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
        Icon(
            imageVector = MelodiaIcons.ChevronRight,
            contentDescription = null,
            tint = MaterialTheme.colorScheme.onSurfaceVariant
        )
    }
}

@Composable
fun SettingsRow(
    title: String,
    subtitle: String,
    onClick: () -> Unit
) {
    SettingsRow(
        title = AnnotatedString(title),
        subtitle = AnnotatedString(subtitle),
        onClick = onClick
    )
}

@Composable
fun SettingsRow(
    title: AnnotatedString,
    subtitle: AnnotatedString,
    onClick: () -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .pressable(MelodiaPress.Row, onClick = onClick)
            .padding(vertical = 14.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(modifier = Modifier.weight(1f).padding(end = MelodiaSpacing.sm)) {
            Text(title, color = MaterialTheme.colorScheme.onSurface, fontSize = 15.sp)
            if (subtitle.isNotEmpty()) {
                Spacer(modifier = Modifier.height(2.dp))
                Text(subtitle, color = MaterialTheme.colorScheme.onSurfaceVariant, fontSize = 12.sp)
            }
        }
        Icon(
            imageVector = MelodiaIcons.ChevronRight,
            contentDescription = null,
            tint = MaterialTheme.colorScheme.onSurfaceVariant
        )
    }
}

@Composable
fun SettingsSwitchRow(
    title: String,
    subtitle: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
    enabled: Boolean = true
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 14.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(modifier = Modifier.weight(1f).padding(end = MelodiaSpacing.md)) {
            Text(
                title,
                color = if (enabled) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.onSurfaceVariant,
                fontSize = 15.sp
            )
            if (subtitle.isNotEmpty()) {
                Spacer(modifier = Modifier.height(2.dp))
                Text(subtitle, color = MaterialTheme.colorScheme.onSurfaceVariant, fontSize = 12.sp)
            }
        }
        MelodiaSwitch(
            checked = checked,
            onCheckedChange = onCheckedChange,
            enabled = enabled
        )
    }
}

fun getBindingIcon(type: Int): androidx.compose.ui.graphics.vector.ImageVector {
    return when (type) {
        1 -> MelodiaIcons.Phone
        10 -> MelodiaIcons.Comment
        20 -> MelodiaIcons.Person
        else -> MelodiaIcons.Link
    }
}
