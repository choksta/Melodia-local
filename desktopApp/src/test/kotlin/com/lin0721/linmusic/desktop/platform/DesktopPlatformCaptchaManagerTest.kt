package com.lin0721.linmusic.desktop.platform

import com.lin0721.linmusic.core.captcha.PlatformCaptchaBroker
import com.lin0721.linmusic.core.captcha.PlatformCaptchaOutcome
import com.lin0721.linmusic.core.captcha.PlatformCaptchaRequest
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.concurrent.atomic.AtomicInteger

class DesktopPlatformCaptchaManagerTest {

    @Test
    fun `解析 CDP bindingCalled 消息覆盖成功取消与错误`() {
        val successMsg = """
            {"method":"Runtime.bindingCalled","params":{"name":"melodiaCaptchaCallback","payload":"{\"type\":\"success\",\"ticket\":\"tkt_1\",\"randstr\":\"rnd_1\"}"}}
        """.trimIndent()
        assertEquals(
            PlatformCaptchaBridgeEvent.SliderVerified("tkt_1", "rnd_1"),
            parsePlatformCaptchaCdpMessage(successMsg)
        )

        val cancelMsg = """
            {"method":"Runtime.bindingCalled","params":{"name":"melodiaCaptchaCallback","payload":"{\"type\":\"cancel\"}"}}
        """.trimIndent()
        assertEquals(PlatformCaptchaBridgeEvent.Cancelled, parsePlatformCaptchaCdpMessage(cancelMsg))

        val errorMsg = """
            {"method":"Runtime.bindingCalled","params":{"name":"melodiaCaptchaCallback","payload":"{\"type\":\"error\",\"message\":\"脚本加载失败\"}"}}
        """.trimIndent()
        assertEquals(
            PlatformCaptchaBridgeEvent.Error("脚本加载失败"),
            parsePlatformCaptchaCdpMessage(errorMsg)
        )

        val emptyTicketMsg = """
            {"method":"Runtime.bindingCalled","params":{"name":"melodiaCaptchaCallback","payload":"{\"type\":\"success\",\"ticket\":\"\",\"randstr\":\"rnd\"}"}}
        """.trimIndent()
        assertTrue(parsePlatformCaptchaCdpMessage(emptyTicketMsg) is PlatformCaptchaBridgeEvent.Error)

        val webPassedMsg = """
            {"method":"Runtime.bindingCalled","params":{"name":"melodiaCaptchaCallback","payload":"{\"type\":\"web_passed\"}"}}
        """.trimIndent()
        assertEquals(PlatformCaptchaBridgeEvent.WebPassed, parsePlatformCaptchaCdpMessage(webPassedMsg))

        val unrelatedMsg = """
            {"method":"Runtime.bindingCalled","params":{"name":"otherBinding","payload":"{\"type\":\"cancel\"}"}}
        """.trimIndent()
        assertNull(parsePlatformCaptchaCdpMessage(unrelatedMsg))
        assertNull(parsePlatformCaptchaCdpMessage("not json"))
    }

    @Test
    fun `校验主框架导航限制`() {
        val allowed = """
            {"method":"Page.frameNavigated","params":{"frame":{"url":"https://y.qq.com/verify?a=1"}}}
        """.trimIndent()
        assertFalse(isDisallowedMainFrameNavigation(allowed))

        val disallowedMain = """
            {"method":"Page.frameNavigated","params":{"frame":{"url":"https://evil.example/verify"}}}
        """.trimIndent()
        assertTrue(isDisallowedMainFrameNavigation(disallowedMain))

        val subFrame = """
            {"method":"Page.frameNavigated","params":{"frame":{"parentId":"root","url":"https://cdn.example/frame"}}}
        """.trimIndent()
        assertFalse(isDisallowedMainFrameNavigation(subFrame))

        val blank = """
            {"method":"Page.frameNavigated","params":{"frame":{"url":"about:blank"}}}
        """.trimIndent()
        assertFalse(isDisallowedMainFrameNavigation(blank))
    }

    @Test
    fun `host 正确回传成功取消失败结果`() = runBlocking {
        val broker = PlatformCaptchaBroker(timeoutMs = 2_000L, cancelCooldownMs = 0L)
        val mode = AtomicInteger(0)
        val host = DesktopPlatformCaptchaHost(
            broker = broker,
            timeoutMs = 2_000L,
            sessionFactory = { request, onSliderVerified, onWebPassed, onCancel, onError ->
                object : DesktopCaptchaSession {
                    override fun start(): Boolean {
                        when (request) {
                            is PlatformCaptchaRequest.TencentSlider -> when (mode.get()) {
                                0 -> onSliderVerified("tkt_ok", "rnd_ok")
                                1 -> onCancel()
                                else -> onError("未找到浏览器")
                            }
                            is PlatformCaptchaRequest.WebVerification -> when (mode.get()) {
                                0 -> onWebPassed()
                                1 -> onCancel()
                                else -> onError("未找到浏览器")
                            }
                        }
                        return true
                    }

                    override fun cancel() = Unit
                }
            }
        )
        host.start()
        delay(50)

        try {
            mode.set(0)
            assertEquals(
                PlatformCaptchaOutcome.Verified("tkt_ok", "rnd_ok"),
                broker.requestVerification("evt_1", "app_1")
            )
            assertEquals(
                PlatformCaptchaOutcome.WebPassed,
                broker.requestWebVerification("https://y.qq.com/verify")
            )

            mode.set(1)
            assertEquals(
                PlatformCaptchaOutcome.Cancelled,
                broker.requestVerification("evt_2", "app_1")
            )

            mode.set(2)
            assertEquals(
                PlatformCaptchaOutcome.Failed("未找到浏览器"),
                broker.requestVerification("evt_3", "app_1")
            )
        } finally {
            host.dispose()
        }
    }

    @Test
    fun `host 超时时取消活动窗口`() = runBlocking {
        val broker = PlatformCaptchaBroker(timeoutMs = 150L, cancelCooldownMs = 0L)
        val cancelledCount = AtomicInteger(0)
        val host = DesktopPlatformCaptchaHost(
            broker = broker,
            timeoutMs = 100L,
            sessionFactory = { _, _, _, _, _ ->
                object : DesktopCaptchaSession {
                    override fun start(): Boolean = true
                    override fun cancel() {
                        cancelledCount.incrementAndGet()
                    }
                }
            }
        )
        host.start()
        delay(50)

        try {
            val outcome = broker.requestVerification("evt_timeout", "app_1")
            assertEquals(PlatformCaptchaOutcome.Timeout, outcome)
            delay(50)
            assertEquals(1, cancelledCount.get())
        } finally {
            host.dispose()
        }
    }

    @Test
    fun `等待方协程取消时 host 收到关闭信号并取消活动窗口`() = runBlocking {
        val broker = PlatformCaptchaBroker(timeoutMs = 5_000L, cancelCooldownMs = 0L)
        val cancelledCount = AtomicInteger(0)
        val host = DesktopPlatformCaptchaHost(
            broker = broker,
            timeoutMs = 5_000L,
            sessionFactory = { _, _, _, _, _ ->
                object : DesktopCaptchaSession {
                    override fun start(): Boolean = true
                    override fun cancel() {
                        cancelledCount.incrementAndGet()
                    }
                }
            }
        )
        host.start()
        delay(50)

        try {
            val job = launch {
                broker.requestWebVerification("https://y.qq.com/verify")
            }
            delay(50)
            job.cancel()
            job.join()
            delay(50)
            assertEquals(1, cancelledCount.get())
        } finally {
            host.dispose()
        }
    }
}
