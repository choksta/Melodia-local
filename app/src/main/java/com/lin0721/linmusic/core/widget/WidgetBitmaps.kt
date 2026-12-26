package com.lin0721.linmusic.core.widget

import android.graphics.Bitmap
import android.graphics.BitmapShader
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Path
import android.graphics.PorterDuff
import android.graphics.PorterDuffXfermode
import android.graphics.Rect
import android.graphics.RectF
import android.graphics.Shader
import android.util.LruCache
import androidx.compose.ui.graphics.toArgb

private const val BACKGROUND_ENTRIES = 16
private const val BACKGROUND_MAX_SIDE = 420
private const val CIRCLE_ENTRIES = 8
private const val COLLAGE_CELLS = 2
private const val WATERMARK_START_RATIO = 0.36f
private const val WATERMARK_MASK_START_RATIO = 0.38f

// Glance 不支持渐变与整图圆角，背景与拼图在位图上绘制
internal object WidgetBitmaps {

    private val backgrounds = LruCache<String, Bitmap>(BACKGROUND_ENTRIES)
    private val circles = LruCache<String, Bitmap>(CIRCLE_ENTRIES)

    fun background(
        tone: WidgetTone,
        width: Int,
        height: Int,
        radius: Float,
        watermark: Bitmap? = null,
        watermarkKey: String? = null,
        watermarkAlpha: Float = 0.24f
    ): Bitmap {
        val rawW = width.coerceAtLeast(1)
        val rawH = height.coerceAtLeast(1)
        val maxSide = maxOf(rawW, rawH)
        val scale = if (maxSide > BACKGROUND_MAX_SIDE) BACKGROUND_MAX_SIDE.toFloat() / maxSide else 1f
        val targetW = (rawW * scale).toInt().coerceAtLeast(1)
        val targetH = (rawH * scale).toInt().coerceAtLeast(1)
        val targetRadius = radius * scale
        val alpha = watermarkAlpha.coerceIn(0f, 1f)
        val wmId = if (watermark != null && alpha > 0f) watermarkKey ?: "wm" else "none"
        val key = "${tone.fill}_${tone.shade}_${targetW}x${targetH}_${targetRadius.toInt()}_${wmId}_${(alpha * 100).toInt()}"
        backgrounds.get(key)?.let { return it }

        val bitmap = Bitmap.createBitmap(targetW, targetH, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bitmap)
        val w = targetW.toFloat()
        val h = targetH.toFloat()
        val gradientPaint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.DITHER_FLAG).apply {
            isFilterBitmap = true
            shader = LinearGradient(0f, 0f, w, h, tone.fill, tone.shade, Shader.TileMode.CLAMP)
        }
        canvas.drawRoundRect(0f, 0f, w, h, targetRadius, targetRadius, gradientPaint)

        if (watermark != null && alpha > 0f) {
            drawWatermark(canvas, watermark, w, h, targetRadius, alpha)
        }

        backgrounds.put(key, bitmap)
        return bitmap
    }

    private fun drawWatermark(
        canvas: Canvas,
        watermark: Bitmap,
        width: Float,
        height: Float,
        radius: Float,
        alpha: Float
    ) {
        val clipPath = Path().apply {
            addRoundRect(RectF(0f, 0f, width, height), radius, radius, Path.Direction.CW)
        }
        val clipSave = canvas.save()
        canvas.clipPath(clipPath)
        val layer = canvas.saveLayer(0f, 0f, width, height, null)

        val dst = RectF(width * WATERMARK_START_RATIO, 0f, width, height)
        val src = centerCropRect(watermark.width, watermark.height, dst.width(), dst.height())
        val imagePaint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG or Paint.DITHER_FLAG)
        canvas.drawBitmap(watermark, src, dst, imagePaint)

        val maskPaint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.DITHER_FLAG).apply {
            xfermode = PorterDuffXfermode(PorterDuff.Mode.DST_IN)
            shader = LinearGradient(
                width * WATERMARK_MASK_START_RATIO,
                0f,
                width,
                0f,
                Color.TRANSPARENT,
                Color.argb((255 * alpha).toInt(), 255, 255, 255),
                Shader.TileMode.CLAMP
            )
        }
        canvas.drawRect(0f, 0f, width, height, maskPaint)
        canvas.restoreToCount(layer)
        canvas.restoreToCount(clipSave)
    }

    private fun centerCropRect(srcW: Int, srcH: Int, dstW: Float, dstH: Float): Rect {
        if (srcW <= 0 || srcH <= 0 || dstW <= 0f || dstH <= 0f) return Rect(0, 0, srcW, srcH)
        val srcRatio = srcW.toFloat() / srcH
        val dstRatio = dstW / dstH
        return if (srcRatio > dstRatio) {
            val cropW = (srcH * dstRatio).toInt()
            val left = (srcW - cropW) / 2
            Rect(left, 0, left + cropW, srcH)
        } else {
            val cropH = (srcW / dstRatio).toInt()
            val top = (srcH - cropH) / 2
            Rect(0, top, srcW, top + cropH)
        }
    }

    // 供 API 26–30 实心圆形按钮兜底
    fun circle(color: Int, sizePx: Int): Bitmap {
        val size = sizePx.coerceAtLeast(1)
        val key = "${color}_$size"
        circles.get(key)?.let { return it }
        val bitmap = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888)
        val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            this.color = color
            style = Paint.Style.FILL
        }
        val radius = size / 2f
        Canvas(bitmap).drawCircle(radius, radius, radius, paint)
        circles.put(key, bitmap)
        return bitmap
    }

    fun rounded(source: Bitmap, radius: Float): Bitmap {
        val output = Bitmap.createBitmap(source.width, source.height, Bitmap.Config.ARGB_8888)
        val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            shader = BitmapShader(source, Shader.TileMode.CLAMP, Shader.TileMode.CLAMP)
        }
        Canvas(output).drawRoundRect(0f, 0f, source.width.toFloat(), source.height.toFloat(), radius, radius, paint)
        return output
    }

    // 缺图的格子按卡片语义色留占位
    fun collage(
        covers: List<Bitmap?>,
        size: Int,
        radius: Float,
        gap: Int,
        placeholderColor: Int = WidgetColors.Chip.toArgb()
    ): Bitmap {
        val output = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(output)
        val cell = (size - gap) / COLLAGE_CELLS
        val placeholder = Paint().apply { color = placeholderColor }
        val imagePaint = Paint(Paint.FILTER_BITMAP_FLAG)
        repeat(COLLAGE_CELLS * COLLAGE_CELLS) { index ->
            val left = (index % COLLAGE_CELLS) * (cell + gap)
            val top = (index / COLLAGE_CELLS) * (cell + gap)
            val target = RectF(left.toFloat(), top.toFloat(), (left + cell).toFloat(), (top + cell).toFloat())
            val cover = covers.getOrNull(index)
            if (cover == null) {
                canvas.drawRect(target, placeholder)
            } else {
                canvas.drawBitmap(cover, Rect(0, 0, cover.width, cover.height), target, imagePaint)
            }
        }
        return rounded(output, radius)
    }
}
