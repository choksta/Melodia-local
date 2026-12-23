package com.lin0721.linmusic.core.network

import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.logging.HttpLoggingInterceptor
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class PlatformHttpLoggingTest {

    @Test
    fun `请求与响应日志均不含 URL 中的登录凭据`() {
        val lines = mutableListOf<String>()
        MockWebServer().use { server ->
            server.enqueue(MockResponse().setBody("ok"))
            val client = OkHttpClient.Builder()
                .addInterceptor(
                    platformHttpLoggingInterceptor("Test") { lines += it }.apply {
                        level = HttpLoggingInterceptor.Level.BASIC
                    }
                )
                .build()
            val url = server.url("/v5/url?token=SECRET1&hash=abc&auth=SECRET2&qrcode=SECRET3&ptsigx=SECRET4&ptqrtoken=SECRET5")
            client.newCall(Request.Builder().url(url).build()).execute().close()

            assertEquals("SECRET1", server.takeRequest().requestUrl!!.queryParameter("token"))
        }

        assertEquals(2, lines.size)
        assertFalse(lines.any { it.contains("SECRET") })
        assertTrue(lines.all { it.contains("hash=abc") })
    }

    @Test
    fun `名称相近的普通参数不受影响`() {
        val line = "--> GET https://example.com/v2/qrcode?qrcode_txt=a&access=b&author=c"
        assertEquals(line, redactCredentialQuery(line))
    }
}
