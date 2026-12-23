package com.lin0721.linmusic.core.ui.components

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import androidx.compose.animation.AnimatedContent
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.google.zxing.common.BitMatrix
import com.lin0721.linmusic.core.auth.PlatformLoginTab
import com.lin0721.linmusic.core.auth.PlatformLoginViewModel
import com.lin0721.linmusic.core.auth.PlatformPhoneLoginState
import com.lin0721.linmusic.core.auth.PlatformQrState
import com.lin0721.linmusic.core.auth.StoredAccount
import com.lin0721.linmusic.core.auth.platformLoginTabs
import com.lin0721.linmusic.core.auth.platformQrSubTabs
import com.lin0721.linmusic.core.i18n.S
import com.lin0721.linmusic.core.i18n.strings.AuthUiStrings
import com.lin0721.linmusic.core.source.MusicPlatform
import com.lin0721.linmusic.core.ui.icons.MelodiaIcons
import com.lin0721.linmusic.core.ui.icons.Phone
import com.lin0721.linmusic.core.ui.icons.QrCode
import com.lin0721.linmusic.core.ui.theme.BottomSheetShape
import com.lin0721.linmusic.core.ui.theme.MelodiaColors
import com.lin0721.linmusic.core.ui.theme.MelodiaSpacing
import org.koin.androidx.compose.koinViewModel
import org.koin.core.parameter.parametersOf

private fun PlatformLoginTab.label(platform: MusicPlatform, auth: AuthUiStrings): String = when (this) {
    PlatformLoginTab.QR -> if (platform == MusicPlatform.QQ) auth.qqTabQr else auth.kugouTabQr
    PlatformLoginTab.PHONE -> if (platform == MusicPlatform.QQ) auth.qqTabPhone else auth.kugouTabPhone
    PlatformLoginTab.QQ_QR -> auth.qqTabQrQq
    PlatformLoginTab.WECHAT_QR -> auth.qqTabQrWechat
}

// 通用平台登录底部弹窗：支持扫码与手机号验证码，QQ 扫码内可切换 QQ/微信
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun PlatformLoginBottomSheet(
    platform: MusicPlatform,
    onDismiss: () -> Unit,
    onLoginSuccess: (StoredAccount) -> Unit,
    addAccount: Boolean = false
) {
    val viewModel: PlatformLoginViewModel = koinViewModel(
        key = "platform_login_${platform.key}",
        parameters = { parametersOf(platform) }
    )
    val availableTabs = remember(platform) { platformLoginTabs(platform) }
    val qrSubTabs = remember(platform) { platformQrSubTabs(platform) }
    var activeTab by remember(platform) { mutableStateOf(availableTabs.first()) }
    var lastQrSubTab by remember(platform) { mutableStateOf(qrSubTabs.firstOrNull() ?: PlatformLoginTab.QR) }
    val currentOnLoginSuccess by rememberUpdatedState(onLoginSuccess)
    val stableOnLoginSuccess = remember {
        { account: StoredAccount -> currentOnLoginSuccess(account) }
    }

    DisposableEffect(platform) {
        onDispose { viewModel.reset() }
    }

    LaunchedEffect(platform) {
        viewModel.reset()
    }

    val effectiveQrTab = if (qrSubTabs.isNotEmpty()) lastQrSubTab else activeTab
    LaunchedEffect(platform, activeTab, effectiveQrTab) {
        if (activeTab.isQrTab) {
            viewModel.startQrLogin(
                method = effectiveQrTab.qrLoginMethod,
                onLoginSuccess = stableOnLoginSuccess
            )
        } else {
            viewModel.stopQrPolling()
        }
    }

    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    ModalBottomSheet(
        onDismissRequest = {
            viewModel.reset()
            onDismiss()
        },
        sheetState = sheetState,
        containerColor = MelodiaColors.Surface,
        shape = BottomSheetShape,
        dragHandle = { MelodiaDragHandle() }
    ) {
        val auth = S.auth
        val title = when {
            platform == MusicPlatform.QQ && addAccount -> auth.qqAddAccountTitle
            platform == MusicPlatform.QQ -> auth.qqLoginTitle
            addAccount -> auth.kugouAddAccountTitle
            else -> auth.kugouLoginTitle
        }
        val isolationHint = if (platform == MusicPlatform.QQ) {
            auth.qqSessionIsolationHint
        } else {
            auth.kugouSessionIsolationHint
        }
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = MelodiaSpacing.lg)
                .padding(bottom = 48.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Text(
                text = title,
                fontSize = 22.sp,
                fontWeight = FontWeight.ExtraBold,
                color = MelodiaColors.TextPrimary
            )
            Spacer(modifier = Modifier.height(6.dp))
            Text(
                text = isolationHint,
                fontSize = 12.sp,
                color = MelodiaColors.HintText
            )

            Spacer(modifier = Modifier.height(MelodiaSpacing.md))

            if (availableTabs.size > 1) {
                // 方式切换胶囊
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(14.dp))
                        .background(MelodiaColors.SurfaceLight.copy(alpha = 0.6f))
                        .padding(4.dp),
                    horizontalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    availableTabs.forEach { tab ->
                        val selected = activeTab == tab
                        Row(
                            modifier = Modifier
                                .weight(1f)
                                .clip(RoundedCornerShape(10.dp))
                                .background(if (selected) MelodiaColors.Surface else Color.Transparent)
                                .clickable { activeTab = tab }
                                .padding(vertical = 10.dp),
                            horizontalArrangement = Arrangement.Center,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Icon(
                                imageVector = if (tab.isQrTab) MelodiaIcons.QrCode else MelodiaIcons.Phone,
                                contentDescription = null,
                                modifier = Modifier.size(16.dp),
                                tint = if (selected) MelodiaColors.AccentText else MelodiaColors.HintText
                            )
                            Spacer(modifier = Modifier.width(6.dp))
                            Text(
                                text = tab.label(platform, auth),
                                fontSize = 13.sp,
                                fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
                                color = if (selected) MelodiaColors.TextPrimary else MelodiaColors.HintText
                            )
                        }
                    }
                }

                Spacer(modifier = Modifier.height(MelodiaSpacing.lg))
            }

            AnimatedContent(
                targetState = activeTab,
                label = "PlatformLoginTabContent"
            ) { tab ->
                Column(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    if (tab.isQrTab) {
                        if (qrSubTabs.size > 1) {
                            FilterChipsRow(
                                items = qrSubTabs.map { it.label(platform, auth) },
                                selectedIndex = qrSubTabs.indexOf(lastQrSubTab).coerceAtLeast(0),
                                onSelected = { idx ->
                                    qrSubTabs.getOrNull(idx)?.let { lastQrSubTab = it }
                                }
                            )
                            Spacer(modifier = Modifier.height(MelodiaSpacing.md))
                        }
                        PlatformQrLoginContent(
                            viewModel = viewModel,
                            platform = platform,
                            activeTab = effectiveQrTab,
                            onLoginSuccess = stableOnLoginSuccess
                        )
                    } else {
                        PlatformPhoneLoginContent(
                            platform = platform,
                            viewModel = viewModel,
                            onLoginSuccess = stableOnLoginSuccess,
                            onSwitchToQr = { activeTab = PlatformLoginTab.QR }
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun PlatformQrLoginContent(
    viewModel: PlatformLoginViewModel,
    platform: MusicPlatform,
    activeTab: PlatformLoginTab,
    onLoginSuccess: (StoredAccount) -> Unit
) {
    val auth = S.auth
    val qrState by viewModel.qrState.collectAsStateWithLifecycle()
    val qrCodeDesc = if (platform == MusicPlatform.QQ) auth.qqQrCodeDesc else auth.kugouQrCodeDesc
    val qrGenerating = if (platform == MusicPlatform.QQ) auth.qqQrGenerating else auth.kugouQrGenerating
    val qrWaitingScan = when (activeTab) {
        PlatformLoginTab.QQ_QR -> auth.qqQrWaitingScanQq
        PlatformLoginTab.WECHAT_QR -> auth.qqQrWaitingScanWechat
        else -> auth.kugouQrWaitingScan
    }
    val retryQr: () -> Unit = {
        viewModel.startQrLogin(method = activeTab.qrLoginMethod, onLoginSuccess = onLoginSuccess)
    }

    Box(
        modifier = Modifier
            .size(220.dp)
            .clip(RoundedCornerShape(16.dp))
            .background(Color.White),
        contentAlignment = Alignment.Center
    ) {
        when (val s = qrState) {
            is PlatformQrState.WaitingScan -> {
                val bitmap = remember(s.qrImageBytes, s.qrMatrix) {
                    s.qrImageBytes?.toImageBitmap() ?: s.qrMatrix?.toImageBitmap()
                }
                if (bitmap != null) {
                    Image(
                        bitmap = bitmap,
                        contentDescription = qrCodeDesc,
                        modifier = Modifier
                            .fillMaxSize()
                            .padding(12.dp)
                    )
                } else {
                    CircularProgressIndicator(color = MelodiaColors.Accent)
                }
            }
            is PlatformQrState.Confirming -> {
                val bitmap = remember(s.qrImageBytes, s.qrMatrix) {
                    s.qrImageBytes?.toImageBitmap() ?: s.qrMatrix?.toImageBitmap()
                }
                if (bitmap != null) {
                    Image(
                        bitmap = bitmap,
                        contentDescription = qrCodeDesc,
                        modifier = Modifier
                            .fillMaxSize()
                            .padding(12.dp)
                            .alpha(0.3f)
                    )
                }
                CircularProgressIndicator(color = MelodiaColors.Accent)
            }
            is PlatformQrState.Expired, is PlatformQrState.Error -> {
                MelodiaTextButton(onClick = retryQr) {
                    Text(auth.kugouTapRefreshQr, color = MelodiaColors.AccentText, fontWeight = FontWeight.Bold)
                }
            }
            else -> CircularProgressIndicator(color = MelodiaColors.Accent)
        }
    }

    Spacer(modifier = Modifier.height(MelodiaSpacing.md))

    val statusText = when (val s = qrState) {
        PlatformQrState.Idle, PlatformQrState.Loading -> qrGenerating
        is PlatformQrState.WaitingScan -> qrWaitingScan
        is PlatformQrState.Confirming -> {
            val name = s.nickname?.takeIf { it.isNotBlank() }
            if (name != null) auth.kugouQrConfirmingWithName(name) else auth.kugouQrConfirmingFallback
        }
        PlatformQrState.Expired -> auth.kugouQrExpiredRefresh
        is PlatformQrState.Success -> auth.kugouQrSuccess(s.account.nickname.ifBlank { s.account.effectivePlatformUid })
        is PlatformQrState.Error -> s.message
    }

    Text(
        text = statusText,
        fontSize = 14.sp,
        color = if (qrState is PlatformQrState.Error) MelodiaColors.Error else MelodiaColors.PillContent
    )

    if (qrState is PlatformQrState.Expired || qrState is PlatformQrState.Error) {
        Spacer(modifier = Modifier.height(MelodiaSpacing.sm))
        MelodiaTextButton(onClick = retryQr) {
            Text(auth.kugouRetryGetQr, color = MelodiaColors.AccentText, fontWeight = FontWeight.Bold)
        }
    }
}

@Composable
private fun PlatformPhoneLoginContent(
    platform: MusicPlatform,
    viewModel: PlatformLoginViewModel,
    onLoginSuccess: (StoredAccount) -> Unit,
    onSwitchToQr: () -> Unit
) {
    val auth = S.auth
    val phoneState by viewModel.phoneState.collectAsStateWithLifecycle()
    val countdownSec by viewModel.captchaCountdownSec.collectAsStateWithLifecycle()

    var mobile by remember { mutableStateOf("") }
    var code by remember { mutableStateOf("") }

    val isBusy = phoneState is PlatformPhoneLoginState.SendingCaptcha || phoneState is PlatformPhoneLoginState.Submitting
    val isQq = platform == MusicPlatform.QQ
    val minMobileLength = if (isQq) 11 else 6
    val maxMobileLength = if (isQq) 11 else 15
    val phonePlaceholder = if (isQq) auth.qqPhonePlaceholder else auth.kugouPhonePlaceholder
    val loginButtonText = if (isQq) auth.qqLoginButton else auth.kugouLoginButton

    PlaceholderTextField(
        value = mobile,
        onValueChange = {
            mobile = it.filter(Char::isDigit).take(maxMobileLength)
            if (phoneState is PlatformPhoneLoginState.Error) viewModel.resetPhoneState()
        },
        placeholder = phonePlaceholder,
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Phone)
    )

    Spacer(modifier = Modifier.height(MelodiaSpacing.sm))

    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(MelodiaSpacing.sm),
        verticalAlignment = Alignment.CenterVertically
    ) {
        PlaceholderTextField(
            value = code,
            onValueChange = {
                code = it.filter(Char::isDigit).take(8)
                if (phoneState is PlatformPhoneLoginState.Error) viewModel.resetPhoneState()
            },
            placeholder = auth.kugouSmsCodePlaceholder,
            modifier = Modifier.weight(1f),
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number)
        )
        MelodiaOutlinedButton(
            onClick = { viewModel.sendPhoneCaptcha(mobile) },
            enabled = !isBusy && countdownSec == 0 && mobile.length >= minMobileLength,
            shape = RoundedCornerShape(12.dp),
            border = BorderStroke(1.dp, MelodiaColors.SurfaceLight),
            modifier = Modifier.height(44.dp)
        ) {
            val btnText = when {
                phoneState is PlatformPhoneLoginState.SendingCaptcha -> auth.kugouSendingCaptcha
                countdownSec > 0 -> "${countdownSec}s"
                else -> auth.kugouGetCaptcha
            }
            Text(text = btnText, fontSize = 13.sp, color = MelodiaColors.TextPrimary)
        }
    }

    Spacer(modifier = Modifier.height(MelodiaSpacing.sm))

    when (val s = phoneState) {
        PlatformPhoneLoginState.CaptchaSent -> {
            Text(
                text = auth.kugouCaptchaSentHint,
                fontSize = 12.sp,
                color = MelodiaColors.HintText,
                modifier = Modifier.fillMaxWidth()
            )
        }
        is PlatformPhoneLoginState.Error -> {
            Text(
                text = s.message,
                fontSize = 12.sp,
                color = MelodiaColors.Error,
                modifier = Modifier.fillMaxWidth()
            )
            if (s.suggestQrFallback) {
                Spacer(modifier = Modifier.height(6.dp))
                MelodiaOutlinedButton(
                    onClick = onSwitchToQr,
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(12.dp),
                    border = BorderStroke(1.dp, MelodiaColors.Accent.copy(alpha = 0.6f))
                ) {
                    Text(auth.kugouSwitchToQrButton, color = MelodiaColors.AccentText, fontWeight = FontWeight.Bold)
                }
            }
        }
        else -> Unit
    }

    Spacer(modifier = Modifier.height(MelodiaSpacing.lg))

    MelodiaButton(
        onClick = { viewModel.loginByPhone(mobile, code, onLoginSuccess) },
        enabled = !isBusy && mobile.length >= minMobileLength && code.isNotBlank(),
        modifier = Modifier
            .fillMaxWidth()
            .height(50.dp),
        shape = RoundedCornerShape(16.dp),
        colors = ButtonDefaults.buttonColors(containerColor = MelodiaColors.Accent)
    ) {
        if (phoneState is PlatformPhoneLoginState.Submitting) {
            CircularProgressIndicator(
                modifier = Modifier.size(20.dp),
                color = MelodiaColors.OnAccent,
                strokeWidth = 2.dp
            )
        } else {
            Text(
                text = loginButtonText,
                fontSize = 15.sp,
                fontWeight = FontWeight.Bold,
                color = MelodiaColors.OnAccent
            )
        }
    }
}

private fun BitMatrix.toImageBitmap(): ImageBitmap {
    val pixels = IntArray(width * height)
    for (y in 0 until height) {
        val rowOffset = y * width
        for (x in 0 until width) {
            pixels[rowOffset + x] = if (get(x, y)) android.graphics.Color.BLACK else android.graphics.Color.WHITE
        }
    }
    val bitmap = Bitmap.createBitmap(width, height, Bitmap.Config.RGB_565)
    bitmap.setPixels(pixels, 0, width, 0, 0, width, height)
    return bitmap.asImageBitmap()
}

private fun ByteArray.toImageBitmap(): ImageBitmap? =
    BitmapFactory.decodeByteArray(this, 0, size)?.asImageBitmap()
