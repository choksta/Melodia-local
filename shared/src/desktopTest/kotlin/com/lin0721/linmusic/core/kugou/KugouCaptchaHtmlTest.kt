package com.lin0721.linmusic.core.kugou

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class KugouCaptchaHtmlTest {

    @Test
    fun `构建的 HTML 包含腾讯验证码脚本与统一桥接名`() {
        val html = buildKugouCaptchaHtml(txAppId = "190001", title = "安全验证")
        assertTrue(html.contains("<title>安全验证</title>"))
        assertTrue(html.contains("https://turing.captcha.qcloud.com/TCaptcha.js"))
        assertTrue(html.contains("'190001'"))
        assertTrue(html.contains("window.$KUGOU_CAPTCHA_BRIDGE_NAME.onSuccess"))
        assertTrue(html.contains("window.$KUGOU_CAPTCHA_BRIDGE_NAME.onCancel"))
        assertTrue(html.contains("window.$KUGOU_CAPTCHA_BRIDGE_NAME.onError"))
    }

    @Test
    fun `对 txAppId 与标题进行转义防止注入`() {
        val html = buildKugouCaptchaHtml(
            txAppId = "123';alert(1)//",
            title = "<script>alert(1)</script>"
        )
        assertTrue(html.contains("'123\\';alert(1)//'"))
        assertFalse(html.contains("<title><script>"))
        assertTrue(html.contains("<title>&lt;script&gt;alert(1)&lt;/script&gt;</title>"))
    }
}
