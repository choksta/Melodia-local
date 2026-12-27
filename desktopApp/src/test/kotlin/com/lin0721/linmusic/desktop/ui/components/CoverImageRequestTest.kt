package com.lin0721.linmusic.desktop.ui.components

import coil3.BitmapImage
import coil3.ImageLoader
import coil3.PlatformContext
import coil3.memory.MemoryCache
import coil3.request.SuccessResult
import coil3.size.Precision
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.awt.image.BufferedImage
import javax.imageio.ImageIO

class CoverImageRequestTest {

    @get:Rule
    val folder = TemporaryFolder()

    private lateinit var loader: ImageLoader

    @Before
    fun setUp() {
        loader = ImageLoader.Builder(PlatformContext.INSTANCE)
            .memoryCache { MemoryCache.Builder().maxSizeBytes(8L * 1024 * 1024).build() }
            .build()
    }

    @After
    fun tearDown() {
        loader.shutdown()
    }

    // 本地封面地址不带尺寸，小封面若命中大图缓存会在绘制时直接缩小，细线断裂
    @Test
    fun smallCoverDoesNotReuseLargerCachedImage() {
        val file = folder.newFile("cover.png")
        ImageIO.write(BufferedImage(600, 600, BufferedImage.TYPE_INT_RGB), "png", file)
        val url = file.toURI().toString()

        assertEquals(400, loadWidth(url, 400))
        assertEquals(40, loadWidth(url, 40))
        assertEquals(400, loadWidth(url, 400))
    }

    private fun loadWidth(url: String, px: Int): Int = runBlocking {
        // 与 AsyncImage 的默认精度一致
        val request = coverImageRequest(PlatformContext.INSTANCE, url, px).newBuilder().precision(Precision.INEXACT).build()
        val result = loader.execute(request) as SuccessResult
        (result.image as BitmapImage).bitmap.width
    }
}
