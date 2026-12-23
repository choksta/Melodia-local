package com.lin0721.linmusic.desktop.platform.linux

import kotlin.math.abs
import kotlin.math.roundToInt

private const val MIN_COMPENSATION = 0.5f
private const val MAX_COMPENSATION = 4.0f
private const val NORMALIZE_EPSILON = 0.01f
private const val COMPOSITOR_SCALED_RATIO_EPSILON = 0.05f
private const val STRICT_SIZE_TOLERANCE_RATIO = 0.02f
private const val RELAXED_SIZE_TOLERANCE_RATIO = 0.05f
private const val MIN_SIZE_TOLERANCE_PX = 2f

internal data class MonitorRect(
    val x: Int,
    val y: Int,
    val width: Int,
    val height: Int
)

internal data class WaylandMonitor(
    val name: String,
    val logicalX: Int,
    val logicalY: Int,
    val physicalWidth: Int,
    val physicalHeight: Int,
    val scale: Float,
    val transform: Int = 0,
    val disabled: Boolean = false
) {
    // 奇数 transform（90/270 度及对应翻转）会交换显示宽高
    private val rotated: Boolean get() = (transform and 1) == 1

    val effectivePhysicalWidth: Int
        get() = if (rotated) physicalHeight else physicalWidth

    val effectivePhysicalHeight: Int
        get() = if (rotated) physicalWidth else physicalHeight

    val logicalWidth: Float
        get() = if (scale > 0f) effectivePhysicalWidth / scale else effectivePhysicalWidth.toFloat()

    val logicalHeight: Float
        get() = if (scale > 0f) effectivePhysicalHeight / scale else effectivePhysicalHeight.toFloat()
}

internal fun computeDisplayScaleCompensation(
    xScreen: MonitorRect,
    awtScale: Float,
    monitors: List<WaylandMonitor>,
    forceZeroScaling: Boolean? = null,
    windowCenter: Pair<Int, Int>? = null
): Float {
    val active = monitors.filter {
        !it.disabled &&
            it.physicalWidth > 0 &&
            it.physicalHeight > 0 &&
            it.scale.isFinite() &&
            it.scale > 0f
    }
    if (active.isEmpty() || xScreen.width <= 0 || xScreen.height <= 0) return 1f

    val safeAwtScale = if (awtScale.isFinite() && awtScale > 0f) awtScale else 1f
    // AWT 在开启 java2d uiScale 时会将 graphicsConfiguration.bounds 按 awtScale 缩放，先还原为原始 X 像素
    val rawXWidth = xScreen.width * safeAwtScale
    val rawXHeight = xScreen.height * safeAwtScale
    val rawX = (xScreen.x * safeAwtScale).roundToInt()
    val rawY = (xScreen.y * safeAwtScale).roundToInt()

    val matched = matchMonitorByGeometry(rawX, rawY, rawXWidth, rawXHeight, active, forceZeroScaling)
        ?: windowCenter?.let { (cx, cy) -> matchMonitorByCenter(cx, cy, safeAwtScale, active, forceZeroScaling) }
        ?: return 1f

    val logicalWidth = matched.logicalWidth
    if (logicalWidth <= 0f) return 1f

    val ratio = rawXWidth / logicalWidth
    // ratio 接近 1 说明合成器已将 XWayland 缓冲缩放到逻辑尺寸，避免二次放大
    if (abs(ratio - 1f) < COMPOSITOR_SCALED_RATIO_EPSILON) return 1f

    val compensation = (matched.scale / safeAwtScale).coerceIn(MIN_COMPENSATION, MAX_COMPENSATION)
    return if (abs(compensation - 1f) < NORMALIZE_EPSILON) 1f else compensation
}

private fun matchMonitorByGeometry(
    rawX: Int,
    rawY: Int,
    rawWidth: Float,
    rawHeight: Float,
    monitors: List<WaylandMonitor>,
    forceZeroScaling: Boolean?
): WaylandMonitor? {
    val strict = findCandidates(rawWidth, rawHeight, monitors, forceZeroScaling, STRICT_SIZE_TOLERANCE_RATIO)
    if (strict.isNotEmpty()) {
        return pickBestByPosition(rawX, rawY, strict)
    }
    val relaxed = findCandidates(rawWidth, rawHeight, monitors, forceZeroScaling, RELAXED_SIZE_TOLERANCE_RATIO)
    if (relaxed.isNotEmpty()) {
        return pickBestByPosition(rawX, rawY, relaxed)
    }
    return null
}

private fun findCandidates(
    rawWidth: Float,
    rawHeight: Float,
    monitors: List<WaylandMonitor>,
    forceZeroScaling: Boolean?,
    toleranceRatio: Float
): List<WaylandMonitor> = monitors.filter { monitor ->
    when (forceZeroScaling) {
        true -> sizeMatches(rawWidth, rawHeight, monitor.effectivePhysicalWidth.toFloat(), monitor.effectivePhysicalHeight.toFloat(), toleranceRatio)
        false -> sizeMatches(rawWidth, rawHeight, monitor.logicalWidth, monitor.logicalHeight, toleranceRatio)
        null -> sizeMatches(rawWidth, rawHeight, monitor.effectivePhysicalWidth.toFloat(), monitor.effectivePhysicalHeight.toFloat(), toleranceRatio) ||
            sizeMatches(rawWidth, rawHeight, monitor.logicalWidth, monitor.logicalHeight, toleranceRatio)
    }
}

private fun sizeMatches(
    actualW: Float,
    actualH: Float,
    expectedW: Float,
    expectedH: Float,
    toleranceRatio: Float
): Boolean {
    val tolW = maxOf(MIN_SIZE_TOLERANCE_PX, expectedW * toleranceRatio)
    val tolH = maxOf(MIN_SIZE_TOLERANCE_PX, expectedH * toleranceRatio)
    return abs(actualW - expectedW) <= tolW && abs(actualH - expectedH) <= tolH
}

private fun pickBestByPosition(
    rawX: Int,
    rawY: Int,
    candidates: List<WaylandMonitor>
): WaylandMonitor {
    if (candidates.size == 1) return candidates.first()
    candidates.firstOrNull { it.logicalX == rawX && it.logicalY == rawY }?.let { return it }
    return candidates.minWith(
        compareBy<WaylandMonitor> { monitor ->
            val logicalDist = manhattanDistance(rawX, rawY, monitor.logicalX, monitor.logicalY)
            val scaledDist = manhattanDistance(
                rawX,
                rawY,
                (monitor.logicalX * monitor.scale).roundToInt(),
                (monitor.logicalY * monitor.scale).roundToInt()
            )
            minOf(logicalDist, scaledDist)
        }.thenBy { it.logicalY }
            .thenBy { it.logicalX }
    )
}

private fun matchMonitorByCenter(
    centerX: Int,
    centerY: Int,
    awtScale: Float,
    monitors: List<WaylandMonitor>,
    forceZeroScaling: Boolean?
): WaylandMonitor? {
    val rawCenterX = (centerX * awtScale).roundToInt()
    val rawCenterY = (centerY * awtScale).roundToInt()
    return monitors.firstOrNull { monitor ->
        val (w, h) = when (forceZeroScaling) {
            true -> monitor.effectivePhysicalWidth to monitor.effectivePhysicalHeight
            false -> monitor.logicalWidth.roundToInt() to monitor.logicalHeight.roundToInt()
            null -> monitor.logicalWidth.roundToInt() to monitor.logicalHeight.roundToInt()
        }
        rawCenterX in monitor.logicalX until (monitor.logicalX + w) &&
            rawCenterY in monitor.logicalY until (monitor.logicalY + h)
    }
}

private fun manhattanDistance(x1: Int, y1: Int, x2: Int, y2: Int): Long =
    abs(x1.toLong() - x2.toLong()) + abs(y1.toLong() - y2.toLong())
