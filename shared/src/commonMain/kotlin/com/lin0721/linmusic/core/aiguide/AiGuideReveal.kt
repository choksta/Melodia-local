package com.lin0721.linmusic.core.aiguide

import java.text.BreakIterator
import kotlin.math.ceil
import kotlin.math.exp
import kotlin.math.max
import kotlin.math.min

private const val HEADING_MARKER = "## "

data class AiGuideSegment(
    val text: String,
    // 在全文可见字符中的起始下标
    val start: Int,
    val isTitle: Boolean,
    val startsSection: Boolean
)

class AiGuideDocument(
    val segments: List<AiGuideSegment>,
    // 不含换行与标题标记的可见字符
    val plain: String
)

fun aiGuideDocument(
    text: String,
    completed: Boolean,
    transform: (List<AiGuideSection>) -> List<AiGuideSection> = { it }
): AiGuideDocument {
    val segments = ArrayList<AiGuideSegment>()
    val plain = StringBuilder()
    fun add(value: String, isTitle: Boolean, startsSection: Boolean) {
        segments.add(AiGuideSegment(value, plain.length, isTitle, startsSection))
        plain.append(value)
    }
    val safeText = if (completed) text else trimUnfinishedTail(text)
    transform(AiGuideSectionParser.parse(safeText)).forEach { section ->
        val title = section.title.orEmpty()
        if (title.isNotBlank()) add(title, isTitle = true, startsSection = true)
        if (section.body.isNotBlank()) {
            section.body.split('\n').forEachIndexed { index, line ->
                add(line, isTitle = false, startsSection = index == 0 && title.isBlank())
            }
        }
    }
    return AiGuideDocument(segments, plain.toString())
}

// 半截的标题标记与代理对先扣住，避免闪现或先按正文显示
private fun trimUnfinishedTail(text: String): String {
    val whole = if (text.lastOrNull()?.isHighSurrogate() == true) text.dropLast(1) else text
    val lineStart = whole.lastIndexOf('\n') + 1
    val tail = whole.substring(lineStart)
    return if (tail.isNotEmpty() && HEADING_MARKER.startsWith(tail)) whole.substring(0, lineStart) else whole
}

data class AiGuideFade(val start: Int, val end: Int, val alpha: Float)

data class AiGuideRevealFrame(
    // 已露出的字数
    val visible: Int,
    // 已完全不透明的字数
    val solid: Int,
    val fades: List<AiGuideFade>,
    val settled: Boolean
) {
    fun slice(start: Int, length: Int): AiGuideSlice = when {
        visible <= start -> AiGuideSlice.Hidden
        solid >= start + length -> AiGuideSlice.Full
        else -> AiGuideSlice.Partial(
            end = min(visible - start, length),
            fades = fades.mapNotNull { fade ->
                val from = (fade.start - start).coerceAtLeast(0)
                val to = (fade.end - start).coerceAtMost(length)
                if (from < to) AiGuideFade(from, to, fade.alpha) else null
            }
        )
    }
}

sealed interface AiGuideSlice {
    data object Hidden : AiGuideSlice
    data object Full : AiGuideSlice
    data class Partial(val end: Int, val fades: List<AiGuideFade>) : AiGuideSlice
}

private const val BASE_SPEED = 32f
private const val MIN_SPEED = 10f
private const val LOW_BACKLOG = 12f
private const val HIGH_BACKLOG = 60f
private const val BACKLOG_GAIN = 1.2f
private const val SPEED_SMOOTH_SEC = 0.3f
private const val FADE_SEC = 0.28f
private const val FINISH_SEC = 1.2f
private const val MAX_FRAME_SEC = 0.05f
private const val MIN_ALPHA = 0.08f

// 出字节奏：按帧时间推进，输出当前可显示的字数与尾部淡入区间
class AiGuideRevealPacer {
    private class Batch(val end: Int, val bornAt: Float)

    private var text = ""
    private var completed = false
    private var started = false
    private var position = 0f
    private var visible = 0
    private var solid = 0
    private var speed = BASE_SPEED
    private var finishLeft = FINISH_SEC
    private var clock = 0f
    private var lastNanos: Long? = null
    private val batches = ArrayDeque<Batch>()
    private val breaks = BreakIterator.getCharacterInstance()

    // 文本整体换掉时递增
    var documentId = 0
        private set

    // 本篇是否在生成过程中展示过
    var live = false
        private set

    var frame = AiGuideRevealFrame(0, 0, emptyList(), settled = true)
        private set

    fun submit(next: String, completed: Boolean, animate: Boolean, fromCache: Boolean = false): AiGuideRevealFrame {
        val first = !started
        val replaced = started && !next.startsWith(text)
        started = true
        if (first || replaced) {
            if (replaced) documentId++
            live = !completed
            position = 0f
            visible = 0
            solid = 0
            speed = BASE_SPEED
            batches.clear()
            lastNanos = null
        }
        if (fromCache) live = false
        if (!completed || !this.completed) finishLeft = FINISH_SEC
        text = next
        this.completed = completed
        breaks.setText(next)
        // 首次进入时已有的内容与整篇替换的成稿不重播
        if (first || !animate || (replaced && completed)) revealAll()
        return publish()
    }

    fun advance(frameNanos: Long): AiGuideRevealFrame {
        val last = lastNanos
        lastNanos = frameNanos
        val delta = if (last == null) 0f else ((frameNanos - last) / 1e9f).coerceIn(0f, MAX_FRAME_SEC)
        clock += delta

        val backlog = text.length - position
        if (backlog > 0f) {
            val desired = when {
                backlog < LOW_BACKLOG -> MIN_SPEED + (BASE_SPEED - MIN_SPEED) * backlog / LOW_BACKLOG
                backlog > HIGH_BACKLOG -> BASE_SPEED + (backlog - HIGH_BACKLOG) * BACKLOG_GAIN
                else -> BASE_SPEED
            }
            speed += (desired - speed) * (1f - exp(-delta / SPEED_SMOOTH_SEC))
            var step = speed
            if (completed) {
                step = max(step, backlog / max(finishLeft, MAX_FRAME_SEC))
                finishLeft -= delta
            }
            position = if (completed && finishLeft <= 0f) {
                text.length.toFloat()
            } else {
                min(position + step * delta, text.length.toFloat())
            }
            val reached = boundaryAtOrAfter(ceil(position).toInt())
            if (reached > visible) {
                visible = reached
                batches.addLast(Batch(reached, clock))
            }
        }
        while (batches.isNotEmpty() && clock - batches.first().bornAt >= FADE_SEC) {
            solid = batches.removeFirst().end
        }
        return publish()
    }

    private fun revealAll() {
        position = text.length.toFloat()
        visible = text.length
        solid = text.length
        batches.clear()
    }

    private fun boundaryAtOrAfter(index: Int): Int = when {
        index <= 0 -> 0
        index >= text.length -> text.length
        breaks.isBoundary(index) -> index
        else -> breaks.following(index)
    }

    private fun publish(): AiGuideRevealFrame {
        var from = solid
        val fades = batches.map { batch ->
            val alpha = ((clock - batch.bornAt) / FADE_SEC).coerceIn(MIN_ALPHA, 1f)
            AiGuideFade(from, batch.end, alpha).also { from = batch.end }
        }
        val settled = position >= text.length && batches.isEmpty()
        // 停下后丢弃时间基准，下次起步不把空闲时长算进去
        if (settled) lastNanos = null
        frame = AiGuideRevealFrame(visible, solid, fades, settled)
        return frame
    }
}

private const val SCROLL_SMOOTH_SEC = 0.18f

// 自动跟随：最新内容停在锚点处，用户往回滚即停止，滚回最新处恢复
class AiGuideFollower(private var snapPending: Boolean) {
    private var expected: Int? = null

    var following = true
        private set

    // 返回本帧应滚动的距离，只向前滚
    fun step(
        value: Int,
        maxValue: Int,
        target: Int,
        resumeRange: Int,
        busy: Boolean,
        deltaSec: Float,
        snap: Boolean
    ): Float {
        val previous = expected
        if (previous != null && value != previous) {
            // 内容变短导致的回收不算用户操作
            if (value < previous && value < maxValue) following = false
            else if (value > previous && value >= target - resumeRange) following = true
        }
        expected = value
        val distance = min(target, maxValue) - value
        if (!following || busy || distance <= 0) return 0f
        if (snap || snapPending) {
            snapPending = false
            return distance.toFloat()
        }
        val eased = distance * (1f - exp(-deltaSec / SCROLL_SMOOTH_SEC))
        return min(max(eased, 1f), distance.toFloat())
    }

    fun onScrolled(value: Int) {
        expected = value
    }
}
