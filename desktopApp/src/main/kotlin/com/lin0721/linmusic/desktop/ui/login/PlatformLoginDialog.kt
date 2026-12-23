package com.lin0721.linmusic.desktop.ui.login

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.toComposeImageBitmap
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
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
import com.lin0721.linmusic.core.i18n.strings.DesktopStrings
import com.lin0721.linmusic.core.source.MusicPlatform
import com.lin0721.linmusic.core.ui.icons.CheckCircle
import com.lin0721.linmusic.core.ui.icons.MelodiaIcons
import com.lin0721.linmusic.core.ui.icons.Warning
import com.lin0721.linmusic.desktop.ui.components.TabBar
import com.lin0721.linmusic.desktop.ui.components.DialogButton
import com.lin0721.linmusic.desktop.ui.components.DialogTextField
import com.lin0721.linmusic.desktop.ui.theme.DesktopColors
import org.jetbrains.skia.Image as SkiaImage
import java.awt.image.BufferedImage

private fun PlatformLoginTab.localizedLabel(platform: MusicPlatform, auth: AuthUiStrings): String = when (this) {
    PlatformLoginTab.QR -> if (platform == MusicPlatform.QQ) auth.qqTabQr else auth.kugouTabQr
    PlatformLoginTab.PHONE -> if (platform == MusicPlatform.QQ) auth.qqTabPhone else auth.kugouTabPhone
    PlatformLoginTab.QQ_QR -> auth.qqTabQrQq
    PlatformLoginTab.WECHAT_QR -> auth.qqTabQrWechat
}

// 桌面端通用平台登录弹窗：支持扫码与手机验证码，QQ 扫码内可切换 QQ/微信
@Composable
fun PlatformLoginDialog(
    platform: MusicPlatform,
    viewModel: PlatformLoginViewModel,
    onLoginSuccess: (StoredAccount) -> Unit,
    onDismiss: () -> Unit,
    addAccount: Boolean = false
) {
    val auth = S.auth
    val common = S.common
    val availableTabs = remember(platform) { platformLoginTabs(platform) }
    val qrSubTabs = remember(platform) { platformQrSubTabs(platform) }
    var tab by remember(platform) { mutableStateOf(availableTabs.first()) }
    var lastQrSubTab by remember(platform) { mutableStateOf(qrSubTabs.firstOrNull() ?: PlatformLoginTab.QR) }
    val effectiveQrTab = if (qrSubTabs.isNotEmpty()) lastQrSubTab else tab

    // 停留在扫码标签时启动二维码轮询，切走立即停止，防止后台空转
    LaunchedEffect(platform, tab, effectiveQrTab) {
        if (tab.isQrTab) {
            viewModel.startQrLogin(method = effectiveQrTab.qrLoginMethod, onLoginSuccess = onLoginSuccess)
        } else {
            viewModel.stopQrPolling()
        }
    }
    DisposableEffect(platform) {
        onDispose {
            viewModel.reset()
        }
    }

    val title = when {
        platform == MusicPlatform.QQ && addAccount -> auth.qqAddAccountTitle
        platform == MusicPlatform.QQ -> auth.qqLoginTitle
        addAccount -> auth.kugouAddAccountTitle
        else -> auth.kugouLoginTitle
    }

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(dismissOnClickOutside = false)
    ) {
        Surface(
            shape = RoundedCornerShape(12.dp),
            color = DesktopColors.PopupSurface
        ) {
            Column(
                Modifier.width(380.dp).padding(28.dp),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                Text(
                    title,
                    color = DesktopColors.TextPrimary,
                    fontSize = 20.sp,
                    fontWeight = FontWeight.Bold
                )
                if (availableTabs.size > 1) {
                    TabBar(
                        tabs = availableTabs,
                        selected = tab,
                        label = { it.localizedLabel(platform, auth) },
                        onSelect = { tab = it },
                        modifier = Modifier.padding(top = 14.dp, bottom = if (tab.isQrTab && qrSubTabs.size > 1) 12.dp else 18.dp),
                        small = true
                    )
                } else {
                    Spacer(Modifier.height(14.dp))
                }
                if (tab.isQrTab) {
                    if (qrSubTabs.size > 1) {
                        TabBar(
                            tabs = qrSubTabs,
                            selected = lastQrSubTab,
                            label = { it.localizedLabel(platform, auth) },
                            onSelect = { lastQrSubTab = it },
                            modifier = Modifier.padding(bottom = 18.dp),
                            small = true
                        )
                    }
                    PlatformScanLogin(viewModel, platform, effectiveQrTab, onLoginSuccess)
                } else {
                    PlatformPhoneLogin(
                        platform = platform,
                        viewModel = viewModel,
                        onLoginSuccess = onLoginSuccess,
                        onSwitchToQr = { tab = PlatformLoginTab.QR }
                    )
                }
                Spacer(Modifier.height(8.dp))
                DialogButton(common.cancel, onDismiss)
            }
        }
    }
}

@Composable
private fun PlatformScanLogin(
    viewModel: PlatformLoginViewModel,
    platform: MusicPlatform,
    activeTab: PlatformLoginTab,
    onLoginSuccess: (StoredAccount) -> Unit
) {
    val auth = S.auth
    val state by viewModel.qrState.collectAsState()
    val hint = when (activeTab) {
        PlatformLoginTab.QQ_QR -> auth.qqQrWaitingScanQq
        PlatformLoginTab.WECHAT_QR -> auth.qqQrWaitingScanWechat
        else -> auth.kugouQrWaitingScan
    }
    Text(
        hint,
        color = DesktopColors.TextGray,
        fontSize = 13.sp,
        textAlign = TextAlign.Center
    )
    Spacer(Modifier.height(16.dp))
    Box(
        Modifier.size(220.dp).clip(RoundedCornerShape(12.dp)).background(Color.White),
        contentAlignment = Alignment.Center
    ) {
        PlatformQrContent(
            state = state,
            platform = platform,
            onRetry = { viewModel.startQrLogin(method = activeTab.qrLoginMethod, onLoginSuccess = onLoginSuccess) }
        )
    }
    Spacer(Modifier.height(16.dp))
    Text(
        text = platformQrStatusText(state, platform, activeTab, auth, S.desktop),
        color = if (state is PlatformQrState.Error) DesktopColors.AccentText else DesktopColors.TextGray,
        fontSize = 13.sp,
        textAlign = TextAlign.Center
    )
}

@Composable
private fun PlatformPhoneLogin(
    platform: MusicPlatform,
    viewModel: PlatformLoginViewModel,
    onLoginSuccess: (StoredAccount) -> Unit,
    onSwitchToQr: () -> Unit
) {
    val auth = S.auth
    val common = S.common
    val desktop = S.desktop
    val phoneState by viewModel.phoneState.collectAsState()
    val countdownSec by viewModel.captchaCountdownSec.collectAsState()
    var mobile by remember { mutableStateOf("") }
    var code by remember { mutableStateOf("") }

    val isBusy = phoneState is PlatformPhoneLoginState.SendingCaptcha || phoneState is PlatformPhoneLoginState.Submitting
    val isQq = platform == MusicPlatform.QQ
    val minMobileLength = if (isQq) 11 else 1
    val maxMobileLength = if (isQq) 11 else 15
    val phonePlaceholder = if (isQq) auth.qqPhonePlaceholder else auth.kugouPhonePlaceholder
    val loginButtonText = if (isQq) auth.qqLoginButton else auth.loginTitle

    DialogTextField(
        value = mobile,
        onValueChange = { input ->
            mobile = input.filter { it.isDigit() }.take(maxMobileLength)
            if (phoneState is PlatformPhoneLoginState.Error) viewModel.resetPhoneState()
        },
        placeholder = phonePlaceholder
    )
    Spacer(Modifier.height(12.dp))
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        DialogTextField(
            value = code,
            onValueChange = { input ->
                code = input.filter { it.isDigit() }.take(8)
                if (phoneState is PlatformPhoneLoginState.Error) viewModel.resetPhoneState()
            },
            placeholder = auth.kugouSmsCodePlaceholder,
            modifier = Modifier.weight(1f)
        )
        DialogButton(
            text = if (countdownSec > 0) "${countdownSec}s" else auth.kugouGetCaptcha,
            onClick = { viewModel.sendPhoneCaptcha(mobile) },
            enabled = !isBusy && countdownSec == 0 && mobile.length >= minMobileLength,
            loading = phoneState is PlatformPhoneLoginState.SendingCaptcha
        )
    }

    Spacer(Modifier.height(10.dp))
    val hintText = when (val s = phoneState) {
        PlatformPhoneLoginState.Idle -> ""
        PlatformPhoneLoginState.SendingCaptcha -> auth.kugouSendingCaptcha
        PlatformPhoneLoginState.CaptchaSent -> auth.kugouCaptchaSentHint
        PlatformPhoneLoginState.Submitting -> common.loading
        is PlatformPhoneLoginState.Success -> desktop.kugouPhoneSyncingProfile
        is PlatformPhoneLoginState.Error -> s.message
    }
    Text(
        text = hintText,
        color = if (phoneState is PlatformPhoneLoginState.Error) DesktopColors.AccentText else DesktopColors.TextGray,
        fontSize = 12.sp,
        modifier = Modifier.fillMaxWidth()
    )

    val riskError = (phoneState as? PlatformPhoneLoginState.Error)?.takeIf { it.suggestQrFallback }
    if (riskError != null) {
        Spacer(Modifier.height(8.dp))
        DialogButton(auth.kugouSwitchToQrButton, onSwitchToQr)
    }

    Spacer(Modifier.height(14.dp))
    DialogButton(
        text = loginButtonText,
        onClick = { viewModel.loginByPhone(mobile, code, onLoginSuccess) },
        primary = true,
        enabled = !isBusy && mobile.length >= minMobileLength && code.isNotBlank(),
        loading = phoneState is PlatformPhoneLoginState.Submitting
    )
}

@Composable
private fun PlatformQrContent(state: PlatformQrState, platform: MusicPlatform, onRetry: () -> Unit) {
    val auth = S.auth
    val common = S.common
    val desktop = S.desktop
    when (state) {
        PlatformQrState.Idle, PlatformQrState.Loading -> CircularProgressIndicator(color = DesktopColors.Accent)
        is PlatformQrState.WaitingScan -> PlatformQrImage(state.qrMatrix, state.qrImageBytes, platform, dimmed = false)
        is PlatformQrState.Confirming -> Box(contentAlignment = Alignment.Center) {
            PlatformQrImage(state.qrMatrix, state.qrImageBytes, platform, dimmed = true)
            CircularProgressIndicator(color = DesktopColors.Accent)
        }
        PlatformQrState.Expired -> DialogButton(auth.kugouTapRefreshQr, onRetry)
        is PlatformQrState.Error -> Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Icon(
                MelodiaIcons.Warning,
                contentDescription = null,
                tint = DesktopColors.AccentText,
                modifier = Modifier.size(32.dp)
            )
            DialogButton(common.retry, onRetry)
        }
        is PlatformQrState.Success -> Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Icon(
                MelodiaIcons.CheckCircle,
                contentDescription = null,
                tint = DesktopColors.Accent,
                modifier = Modifier.size(40.dp)
            )
            Text(desktop.kugouLoginSuccessTitle, color = DesktopColors.TextPrimary, fontSize = 14.sp, fontWeight = FontWeight.Bold)
        }
    }
}

@Composable
private fun PlatformQrImage(
    matrix: BitMatrix?,
    imageBytes: ByteArray?,
    platform: MusicPlatform,
    dimmed: Boolean
) {
    val image = remember(matrix, imageBytes) {
        imageBytes?.toComposeImageBitmap() ?: matrix?.toComposeImageBitmap()
    }
    if (image != null) {
        Image(
            bitmap = image,
            contentDescription = if (platform == MusicPlatform.QQ) S.auth.qqQrCodeDesc else S.auth.kugouQrCodeDesc,
            modifier = Modifier.fillMaxSize().padding(12.dp).alpha(if (dimmed) 0.3f else 1f)
        )
    }
}

private fun platformQrStatusText(
    state: PlatformQrState,
    platform: MusicPlatform,
    activeTab: PlatformLoginTab,
    auth: AuthUiStrings,
    desktop: DesktopStrings
): String = when (state) {
    PlatformQrState.Idle, PlatformQrState.Loading ->
        if (platform == MusicPlatform.QQ) auth.qqQrGenerating else auth.kugouQrGenerating
    is PlatformQrState.WaitingScan -> when (activeTab) {
        PlatformLoginTab.QQ_QR -> auth.qqQrWaitingScanQq
        PlatformLoginTab.WECHAT_QR -> auth.qqQrWaitingScanWechat
        else -> auth.kugouQrWaitingScan
    }
    is PlatformQrState.Confirming -> {
        val nick = state.nickname?.takeIf { it.isNotBlank() }
        if (nick != null) auth.kugouQrConfirmingWithName(nick) else auth.kugouQrConfirmingFallback
    }
    PlatformQrState.Expired -> auth.kugouQrExpiredRefresh
    is PlatformQrState.Success -> desktop.kugouWelcomeUser(state.account.nickname.ifBlank { state.account.effectivePlatformUid })
    is PlatformQrState.Error -> state.message
}

private fun ByteArray.toComposeImageBitmap(): ImageBitmap? =
    runCatching { SkiaImage.makeFromEncoded(this).toComposeImageBitmap() }.getOrNull()

private fun BitMatrix.toComposeImageBitmap(): ImageBitmap {
    val image = BufferedImage(width, height, BufferedImage.TYPE_INT_RGB)
    for (y in 0 until height) {
        for (x in 0 until width) {
            image.setRGB(x, y, if (get(x, y)) 0x000000 else 0xFFFFFF)
        }
    }
    return image.toComposeImageBitmap()
}
