package com.lin0721.linmusic.core.ui.components

import android.annotation.SuppressLint
import android.os.Handler
import android.os.Looper
import android.webkit.JavascriptInterface
import android.webkit.WebChromeClient
import android.webkit.WebResourceRequest
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.lin0721.linmusic.core.captcha.PlatformCaptchaBroker
import com.lin0721.linmusic.core.captcha.PlatformCaptchaRequest
import com.lin0721.linmusic.core.i18n.S
import com.lin0721.linmusic.core.kugou.KUGOU_CAPTCHA_BASE_URL
import com.lin0721.linmusic.core.kugou.KUGOU_CAPTCHA_BRIDGE_NAME
import com.lin0721.linmusic.core.kugou.buildKugouCaptchaHtml
import com.lin0721.linmusic.core.qq.buildQqWebVerificationScript
import com.lin0721.linmusic.core.qq.isAllowedQqVerificationUrl
import com.lin0721.linmusic.core.ui.icons.Close
import com.lin0721.linmusic.core.ui.icons.MelodiaIcons
import com.lin0721.linmusic.core.ui.theme.MelodiaColors
import kotlinx.coroutines.delay
import java.util.concurrent.atomic.AtomicBoolean

private const val CAPTCHA_USER_AGENT =
    "Mozilla/5.0 (Linux; Android 13; Pixel 7 Pro) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/112.0.0.0 Mobile Safari/537.36"

@Composable
fun PlatformCaptchaHost(broker: PlatformCaptchaBroker) {
    var activeRequest by remember { mutableStateOf<PlatformCaptchaRequest?>(null) }

    LaunchedEffect(broker) {
        broker.requests.collect { request ->
            if (request is PlatformCaptchaRequest.WebVerification && !isAllowedQqVerificationUrl(request.url)) {
                broker.fail(request.id, "验证链接不合法")
                return@collect
            }
            activeRequest = request
        }
    }

    LaunchedEffect(broker) {
        broker.dismissEvents.collect { dismissedId ->
            if (activeRequest?.id == dismissedId) {
                activeRequest = null
            }
        }
    }

    val request = activeRequest ?: return
    // broker 超时后已放弃等待，仅关闭弹窗，不计入取消冷却
    LaunchedEffect(request.id) {
        delay(broker.timeoutMs)
        if (activeRequest?.id == request.id) {
            activeRequest = null
        }
    }
    // 按请求重建弹窗，避免连续请求复用已销毁的 WebView
    key(request.id) {
        PlatformCaptchaDialog(
            request = request,
            onSliderVerified = { ticket, randstr ->
                if (activeRequest?.id == request.id) {
                    activeRequest = null
                }
                broker.submitVerified(request.id, ticket, randstr)
            },
            onWebPassed = {
                if (activeRequest?.id == request.id) {
                    activeRequest = null
                }
                broker.submitWebPassed(request.id)
            },
            onCancel = {
                if (activeRequest?.id == request.id) {
                    activeRequest = null
                }
                broker.cancel(request.id)
            },
            onError = { message ->
                if (activeRequest?.id == request.id) {
                    activeRequest = null
                }
                broker.fail(request.id, message)
            }
        )
    }
}

@SuppressLint("SetJavaScriptEnabled")
@Composable
private fun PlatformCaptchaDialog(
    request: PlatformCaptchaRequest,
    onSliderVerified: (ticket: String, randstr: String) -> Unit,
    onWebPassed: () -> Unit,
    onCancel: () -> Unit,
    onError: (String) -> Unit
) {
    var isLoading by remember(request.id) { mutableStateOf(true) }
    val settled = remember(request.id) { AtomicBoolean(false) }
    val mainHandler = remember { Handler(Looper.getMainLooper()) }
    var webViewRef by remember(request.id) { mutableStateOf<WebView?>(null) }

    fun finishOnce(action: () -> Unit) {
        if (settled.compareAndSet(false, true)) {
            mainHandler.post(action)
        }
    }

    DisposableEffect(request.id) {
        onDispose {
            webViewRef?.apply {
                stopLoading()
                removeJavascriptInterface(KUGOU_CAPTCHA_BRIDGE_NAME)
                destroy()
            }
            webViewRef = null
        }
    }

    val isWebVerify = request is PlatformCaptchaRequest.WebVerification
    val screenHeightDp = LocalConfiguration.current.screenHeightDp
    val contentHeight = if (isWebVerify) {
        (screenHeightDp * 0.78f).toInt().coerceIn(480, 620).dp
    } else {
        380.dp
    }
    val captchaTitle = S.auth.kugouCaptchaTitle
    val webVerifyScript = remember(isWebVerify) {
        if (isWebVerify) buildQqWebVerificationScript(KUGOU_CAPTCHA_BRIDGE_NAME) else ""
    }

    Dialog(
        onDismissRequest = { finishOnce(onCancel) },
        properties = DialogProperties(
            usePlatformDefaultWidth = false,
            dismissOnClickOutside = false
        )
    ) {
        Surface(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 20.dp),
            shape = RoundedCornerShape(16.dp),
            color = MelodiaColors.CardSurface
        ) {
            Column(modifier = Modifier.fillMaxWidth()) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(start = 16.dp, end = 8.dp, top = 8.dp, bottom = 4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Text(
                        text = captchaTitle,
                        fontSize = 16.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = MelodiaColors.TextPrimary
                    )
                    MelodiaIconButton(onClick = { finishOnce(onCancel) }) {
                        Icon(
                            imageVector = MelodiaIcons.Close,
                            contentDescription = S.common.close,
                            tint = MelodiaColors.TextPrimary
                        )
                    }
                }

                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(contentHeight)
                        .padding(start = 8.dp, end = 8.dp, bottom = 12.dp)
                        .clip(RoundedCornerShape(12.dp))
                        .background(Color.White)
                ) {
                    AndroidView(
                        modifier = Modifier.fillMaxSize(),
                        factory = { context ->
                            WebView(context).apply {
                                webViewRef = this
                                setBackgroundColor(android.graphics.Color.WHITE)
                                webChromeClient = WebChromeClient()
                                settings.apply {
                                    javaScriptEnabled = true
                                    domStorageEnabled = true
                                    loadWithOverviewMode = true
                                    useWideViewPort = true
                                    mixedContentMode = if (isWebVerify) {
                                        WebSettings.MIXED_CONTENT_NEVER_ALLOW
                                    } else {
                                        WebSettings.MIXED_CONTENT_ALWAYS_ALLOW
                                    }
                                    userAgentString = CAPTCHA_USER_AGENT
                                }
                                webViewClient = object : WebViewClient() {
                                    override fun onPageStarted(
                                        view: WebView?,
                                        url: String?,
                                        favicon: android.graphics.Bitmap?
                                    ) {
                                        if (isWebVerify) {
                                            view?.evaluateJavascript(webVerifyScript, null)
                                        }
                                    }

                                    override fun onPageFinished(view: WebView?, url: String?) {
                                        if (isWebVerify) {
                                            view?.evaluateJavascript(webVerifyScript, null)
                                        }
                                        isLoading = false
                                    }

                                    override fun shouldOverrideUrlLoading(
                                        view: WebView?,
                                        resourceRequest: WebResourceRequest?
                                    ): Boolean {
                                        if (!isWebVerify) return false
                                        if (resourceRequest?.isForMainFrame != true) return false
                                        val targetUrl = resourceRequest.url?.toString().orEmpty()
                                        return !isAllowedQqVerificationUrl(targetUrl)
                                    }
                                }
                                addJavascriptInterface(
                                    object {
                                        @JavascriptInterface
                                        fun onSuccess(ticket: String?, randstr: String?) {
                                            val cleanTicket = ticket.orEmpty()
                                            val cleanRandstr = randstr.orEmpty()
                                            if (cleanTicket.isNotBlank() && cleanRandstr.isNotBlank()) {
                                                finishOnce { onSliderVerified(cleanTicket, cleanRandstr) }
                                            } else {
                                                finishOnce { onError("验证码票据为空") }
                                            }
                                        }

                                        @JavascriptInterface
                                        fun onPassed() {
                                            finishOnce(onWebPassed)
                                        }

                                        @JavascriptInterface
                                        fun onCancel() {
                                            finishOnce(onCancel)
                                        }

                                        @JavascriptInterface
                                        fun onError(message: String?) {
                                            finishOnce { onError(message.orEmpty().ifBlank { "验证码加载失败" }) }
                                        }
                                    },
                                    KUGOU_CAPTCHA_BRIDGE_NAME
                                )
                                when (request) {
                                    is PlatformCaptchaRequest.TencentSlider -> loadDataWithBaseURL(
                                        KUGOU_CAPTCHA_BASE_URL,
                                        buildKugouCaptchaHtml(request.txAppId, captchaTitle),
                                        "text/html",
                                        "UTF-8",
                                        null
                                    )
                                    is PlatformCaptchaRequest.WebVerification -> loadUrl(request.url)
                                }
                            }
                        }
                    )

                    if (isLoading) {
                        Box(
                            modifier = Modifier
                                .fillMaxSize()
                                .background(Color.White),
                            contentAlignment = Alignment.Center
                        ) {
                            CircularProgressIndicator(color = MelodiaColors.Accent)
                        }
                    }
                }
            }
        }
    }
}
