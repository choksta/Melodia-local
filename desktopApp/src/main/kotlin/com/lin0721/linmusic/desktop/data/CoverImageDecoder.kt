package com.lin0721.linmusic.desktop.data

import coil3.ImageLoader
import coil3.asImage
import coil3.decode.DecodeResult
import coil3.decode.DecodeUtils
import coil3.decode.Decoder
import coil3.decode.ImageSource
import coil3.fetch.SourceFetchResult
import coil3.request.Options
import coil3.size.pxOrElse
import org.jetbrains.skia.Bitmap
import org.jetbrains.skia.Canvas
import org.jetbrains.skia.Image
import org.jetbrains.skia.Rect
import org.jetbrains.skia.SamplingMode
import org.jetbrains.skia.impl.use
import kotlin.math.roundToInt

// Coil 自带解码器用最近邻缩小，按实际显示尺寸解码时小封面会缺笔断线，这里改用线性采样
internal class CoverImageDecoder(private val source: ImageSource, private val options: Options) : Decoder {

    override suspend fun decode(): DecodeResult {
        val bytes = source.source().use { it.readByteArray() }
        return Image.makeFromEncoded(bytes).use { image ->
            val multiplier = DecodeUtils.computeSizeMultiplier(
                srcWidth = image.width,
                srcHeight = image.height,
                dstWidth = options.size.width.pxOrElse { image.width },
                dstHeight = options.size.height.pxOrElse { image.height },
                scale = options.scale
            ).coerceAtMost(1.0)
            val bitmap = scaled(
                image,
                (image.width * multiplier).roundToInt().coerceAtLeast(1),
                (image.height * multiplier).roundToInt().coerceAtLeast(1)
            )
            DecodeResult(image = bitmap.asImage(), isSampled = bitmap.width < image.width || bitmap.height < image.height)
        }
    }

    // 逐次减半到接近目标尺寸，中间图用完即释放；Skia 的多级采样会把中间层留在全局缓存里，白占几十 MB
    private fun scaled(image: Image, width: Int, height: Int): Bitmap {
        val halfWidth = image.width / 2
        val halfHeight = image.height / 2
        if (halfWidth <= width || halfHeight <= height) return drawn(image, width, height)
        return drawn(image, halfWidth, halfHeight).use { half ->
            Image.makeFromBitmap(half).use { scaled(it, width, height) }
        }
    }

    private fun drawn(image: Image, width: Int, height: Int): Bitmap {
        val bitmap = Bitmap()
        check(bitmap.allocN32Pixels(width, height)) { "封面位图分配失败：${width}x$height" }
        Canvas(bitmap).use { canvas ->
            canvas.drawImageRect(
                image,
                Rect.makeWH(image.width.toFloat(), image.height.toFloat()),
                Rect.makeWH(width.toFloat(), height.toFloat()),
                SamplingMode.LINEAR,
                null,
                true
            )
        }
        return bitmap.setImmutable()
    }

    object Factory : Decoder.Factory {
        override fun create(result: SourceFetchResult, options: Options, imageLoader: ImageLoader): Decoder =
            CoverImageDecoder(result.source, options)
    }
}
