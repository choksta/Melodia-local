package com.lin0721.linmusic.desktop.data

import coil3.BitmapImage
import coil3.ImageLoader
import coil3.PlatformContext
import coil3.request.ErrorResult
import coil3.request.ImageRequest
import coil3.request.SuccessResult
import coil3.size.Scale
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.awt.Color
import java.awt.image.BufferedImage
import java.io.ByteArrayOutputStream
import javax.imageio.ImageIO

class CoverImageDecoderTest {

    private lateinit var loader: ImageLoader

    @Before
    fun setUp() {
        loader = ImageLoader.Builder(PlatformContext.INSTANCE).build()
    }

    @After
    fun tearDown() {
        loader.shutdown()
    }

    @Test
    fun scalesDownToRequestedSize() {
        val bitmap = decode(png(600, 600) { _, _ -> Color.RED.rgb }, 48).bitmap
        assertEquals(48, bitmap.width)
        assertEquals(48, bitmap.height)
    }

    @Test
    fun fillsRequestedSizeForNonSquareCover() {
        val bitmap = decode(png(600, 300) { _, _ -> Color.RED.rgb }, 100).bitmap
        assertEquals(200, bitmap.width)
        assertEquals(100, bitmap.height)
    }

    @Test
    fun neverUpscalesSmallCover() {
        assertEquals(40, decode(png(40, 40) { _, _ -> Color.RED.rgb }, 200).bitmap.width)
    }

    // 一像素宽的黑白竖条应混成均匀灰色，最近邻会只留下其中一种颜色
    @Test
    fun averagesFineDetailInsteadOfDroppingIt() {
        val bitmap = decode(png(512, 512) { x, _ -> if (x % 2 == 0) Color.BLACK.rgb else Color.WHITE.rgb }, 64).bitmap
        for (x in 1 until 63) {
            val gray = bitmap.getColor(x, 32) and 0xFF
            assertTrue("第 $x 列灰度为 $gray", gray in 96..160)
        }
    }

    @Test
    fun reportsErrorForBrokenImage() {
        assertTrue(execute("不是图片".toByteArray(), 64) is ErrorResult)
    }

    private fun decode(bytes: ByteArray, size: Int): BitmapImage =
        (execute(bytes, size) as SuccessResult).image as BitmapImage

    private fun execute(bytes: ByteArray, size: Int) = runBlocking {
        loader.execute(
            ImageRequest.Builder(PlatformContext.INSTANCE)
                .data(bytes)
                .size(size, size)
                .scale(Scale.FILL)
                .decoderFactory(CoverImageDecoder.Factory)
                .build()
        )
    }

    private fun png(width: Int, height: Int, color: (Int, Int) -> Int): ByteArray {
        val image = BufferedImage(width, height, BufferedImage.TYPE_INT_RGB)
        for (y in 0 until height) for (x in 0 until width) image.setRGB(x, y, color(x, y))
        return ByteArrayOutputStream().also { ImageIO.write(image, "png", it) }.toByteArray()
    }
}
