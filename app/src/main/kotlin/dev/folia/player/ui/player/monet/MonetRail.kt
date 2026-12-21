package dev.folia.player.ui.player.monet

import android.graphics.BlurMaskFilter
import android.graphics.Paint as AndroidPaint
import android.os.Build
import android.graphics.Path as AndroidPath
import android.graphics.Typeface
import androidx.compose.animation.core.keyframes
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.BlurEffect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Paint
import androidx.compose.ui.graphics.TileMode
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import dev.folia.domain.lyrics.LyricGraphemeTiming.GraphemeTiming
import dev.folia.domain.lyrics.ParsedLyricLine
import dev.folia.domain.lyrics.ParsedLyrics
import dev.folia.domain.lyrics.monet.MonetLyricsMath
import dev.folia.domain.lyrics.monet.MonetLyricsMath.MonetDisplayToken
import dev.folia.domain.lyrics.monet.MonetLyricsMath.MonetLineEntry
import dev.folia.domain.lyrics.monet.MonetLyricsMath.MonetLineStatus
import dev.folia.domain.lyrics.monet.MonetLyricsMath.MonetLineTone
import dev.folia.domain.lyrics.monet.MonetLyricsMath.MonetSubtitleTrack
import dev.folia.domain.lyrics.monet.MonetLyricsMath.SubtitleMode
import dev.folia.domain.lyrics.style.WordColoring
import dev.folia.domain.model.FontStyle as FoliaFontStyle
import dev.folia.domain.model.MonetVisuals
import dev.folia.domain.model.WordColor
import dev.folia.player.ui.player.lyrics.findLineIndex
import dev.folia.player.ui.theme.FoliaColors
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

/** 上游 `MONET_SCROLL_TRANSITION` 的 ease `[0.32, 0.72, 0, 1]`。 */
private val MonetEase = CubicBezierEasing(0.32f, 0.72f, 0f, 1f)

/** 上游副歌光晕过渡 ease-out。 */
private val MonetEaseOut = CubicBezierEasing(0f, 0f, 0.58f, 1f)

/** 上游 `VisualizerMonet` 入场统一的 ease `[0.25, 1, 0.5, 1]`。 */
val MonetEntranceEase = CubicBezierEasing(0.25f, 1f, 0.5f, 1f)

/** 三次贝塞尔缓动（与 CSS cubic-bezier 同式）。 */
class CubicBezierEasing(
    private val x1: Float,
    private val y1: Float,
    private val x2: Float,
    private val y2: Float,
) : androidx.compose.animation.core.Easing {
    override fun transform(fraction: Float): Float = ease(fraction)

    private fun sampleX(t: Float): Float {
        val inv = 1f - t
        return 3f * inv * inv * t * x1 + 3f * inv * t * t * x2 + t * t * t
    }

    private fun sampleY(t: Float): Float {
        val inv = 1f - t
        return 3f * inv * inv * t * y1 + 3f * inv * t * t * y2 + t * t * t
    }

    fun ease(x: Float): Float {
        val target = x.coerceIn(0f, 1f)
        var lo = 0f
        var hi = 1f
        repeat(18) {
            val mid = (lo + hi) / 2f
            if (sampleX(mid) < target) lo = mid else hi = mid
        }
        return sampleY((lo + hi) / 2f)
    }
}

// ---------------------------------------------------------------------------
// 测量结果
// ---------------------------------------------------------------------------

private data class PlacedToken(
    val token: MonetDisplayToken,
    val xDp: Float,
    val widthDp: Float,
    val rowIndex: Int,
    /** 前缀宽度（dp），长度 = 字素数 + 1。 */
    val graphemeOffsetsDp: FloatArray,
)

private data class MeasuredSubtitleTrack(
    val role: String,
    val text: String,
    val fontPx: Float,
    val fontWeight: Int,
    val lineHeightDp: Float,
    val paddingTopDp: Float,
    val paddingBottomDp: Float,
    val lines: List<String>,
    val lineCount: Int,
    val contentHeightDp: Float,
    val heightDp: Float,
    val isClipped: Boolean,
)

private data class MeasuredLine(
    val key: String,
    val lineIndex: Int,
    val line: ParsedLyricLine,
    val offset: Int,
    val status: MonetLineStatus,
    val tone: MonetLineTone,
    val placedTokens: List<PlacedToken>,
    val lineHeightDp: Float,
    val textPaddingTopDp: Float,
    val textPaddingBottomDp: Float,
    val textContentHeightDp: Float,
    val textHeightDp: Float,
    val textLineCount: Int,
    val visibleTextLineCount: Int,
    val isTextClipped: Boolean,
    val isTextOverflowingWidth: Boolean,
    val subtitleTracks: List<MeasuredSubtitleTrack>,
    val subtitleHeightDp: Float,
    val visualHeightDp: Float,
    val tokenColors: Map<String, Long>,
    val lineRenderEndMs: Long,
    val yDp: Float,
    val scaledHeightDp: Float,
    val layoutWidthDp: Float,
) {
    val scaledHeight: Float get() = visualHeightDp * tone.scale
}

// ---------------------------------------------------------------------------
// 动画状态
// ---------------------------------------------------------------------------

private class TweenTrack(initial: Float, defaultDurationNs: Long) {
    var value by mutableFloatStateOf(initial)
    private var from = initial
    private var to = initial
    private var startNs = 0L
    private var active = false
    var durationNs: Long = defaultDurationNs

    fun snap(v: Float) {
        value = v
        from = v
        to = v
        active = false
    }

    fun target(v: Float, nowNs: Long, dur: Long = durationNs) {
        if (!active && kotlin.math.abs(v - value) < 0.0001f) {
            value = v
            return
        }
        if (active && kotlin.math.abs(v - to) < 0.0001f) return
        from = value
        to = v
        startNs = nowNs
        durationNs = dur
        active = true
    }

    fun step(nowNs: Long, ease: CubicBezierEasing = MonetEase) {
        if (!active) return
        val p = ((nowNs - startNs).toFloat() / durationNs.coerceAtLeast(1L)).coerceIn(0f, 1f)
        value = from + (to - from) * ease.ease(p)
        if (p >= 1f) active = false
    }

    fun isSettled(): Boolean = !active
}

private class SpringTrack(initial: Float, stiffness: Float, damping: Float, mass: Float) {
    var value by mutableFloatStateOf(initial)
    private var velocity = 0f
    var target = initial
        private set
    private val k = stiffness / mass
    private val c = damping / mass

    fun snap(v: Float) {
        value = v
        velocity = 0f
        target = v
    }

    fun setTarget(v: Float) {
        target = v
    }

    fun step(dtSec: Float) {
        if (velocity == 0f && kotlin.math.abs(value - target) < 0.0005f) {
            if (value != target) value = target
            return
        }
        val dt = dtSec.coerceIn(0f, 0.033f)
        val steps = ceil(dt / (1f / 120f)).toInt().coerceAtLeast(1)
        val h = dt / steps
        var x = value
        var v = velocity
        repeat(steps) {
            val a = -k * (x - target) - c * v
            v += a * h
            x += v * h
        }
        if (kotlin.math.abs(x - target) < 0.02f && kotlin.math.abs(v) < 0.3f) {
            x = target
            v = 0f
        }
        value = x
        velocity = v
    }

    fun isSettled(): Boolean = velocity == 0f && kotlin.math.abs(value - target) < 0.001f
}

private class MonetLineAnim(initial: MeasuredLine, nowNs: Long) {
    // 换行时这里会把既有行对象原地更新成新布局（active / passed / 新词表）。
    // 必须是快照状态：`MonetRailLine` 在组合期按 `anim.layout` 取状态、token 来绘制，
    // 如果只是普通字段，行参数稳定后子组合会被跳过，Canvas 一直用旧布局画——活动行
    // 只剩图层缩放变大，逐字高亮 / 着色却“消失”（r3 把 frameTick 改为 State 后暴露）。
    var layout: MeasuredLine by mutableStateOf(initial)
    val key: String = initial.key

    val y: SpringTrack
    val scale: SpringTrack
    val alpha: TweenTrack
    val blur: TweenTrack
    val chorusGlow: TweenTrack

    var exiting = false
    var exitEndNs = 0L
    var removed = false
    var subtitleStartNs = nowNs
    private var lastStatus = initial.status
    private var lastScale = initial.tone.scale
    private var lastLayoutY = initial.yDp

    init {
        val initialOffset = if (initial.offset >= 0) 34f else -34f
        y = SpringTrack(
            initial.yDp + initialOffset,
            MonetLyricsMath.SCROLL_SPRING_STIFFNESS,
            MonetLyricsMath.SCROLL_SPRING_DAMPING,
            MonetLyricsMath.SCROLL_SPRING_MASS,
        )
        scale = SpringTrack(
            initial.tone.scale * 0.98f,
            MonetLyricsMath.SCALE_SPRING_STIFFNESS,
            MonetLyricsMath.SCALE_SPRING_DAMPING,
            MonetLyricsMath.SCALE_SPRING_MASS,
        )
        alpha = TweenTrack(0f, OPACITY_NS)
        blur = TweenTrack(5f, FILTER_NS)
        chorusGlow = TweenTrack(
            if (initial.line.isChorus && initial.status == MonetLineStatus.ACTIVE) 1f else 0f,
            CHORUS_GLOW_NS,
        )
        y.setTarget(initial.yDp)
        scale.setTarget(initial.tone.scale)
        alpha.target(initial.tone.alpha, nowNs)
        blur.target(initial.tone.blur, nowNs)
    }

    fun update(newLayout: MeasuredLine, nowNs: Long) {
        if (newLayout == layout && !exiting) return
        layout = newLayout
        exiting = false
        lastLayoutY = newLayout.yDp
        lastScale = newLayout.tone.scale
        y.setTarget(newLayout.yDp)
        scale.setTarget(newLayout.tone.scale)
        alpha.target(newLayout.tone.alpha, nowNs)
        blur.target(newLayout.tone.blur, nowNs)
        if (newLayout.line.isChorus) {
            chorusGlow.target(
                if (newLayout.status == MonetLineStatus.ACTIVE) 1f else 0f,
                nowNs,
            )
        }
        if (newLayout.status == MonetLineStatus.ACTIVE && lastStatus != MonetLineStatus.ACTIVE) {
            subtitleStartNs = nowNs
        }
        lastStatus = newLayout.status
    }

    private var exitStartNs = 0L
    private var exitFromY = 0f
    private var exitToY = 0f
    private var exitFromScale = 1f
    private var exitToScale = 1f
    private var exitFromAlpha = 1f
    private var exitFromBlur = 0f

    fun startExit(nowNs: Long) {
        if (exiting) return
        exiting = true
        val exitOffset = if (layout.status == MonetLineStatus.PASSED || layout.offset < 0) -38f else 38f
        exitFromY = y.value
        exitToY = lastLayoutY + exitOffset
        exitFromScale = scale.value
        exitToScale = lastScale * 0.98f
        exitFromAlpha = alpha.value
        exitFromBlur = blur.value
        exitStartNs = nowNs
        exitEndNs = nowNs + EXIT_NS
    }

    fun step(nowNs: Long, dtSec: Float) {
        if (exiting) {
            val p = ((nowNs - exitStartNs).toFloat() / EXIT_NS).coerceIn(0f, 1f)
            val e = MonetEase.ease(p)
            y.snap(exitFromY + (exitToY - exitFromY) * e)
            scale.snap(exitFromScale + (exitToScale - exitFromScale) * e)
            alpha.snap(exitFromAlpha * (1f - e))
            blur.snap(exitFromBlur + (6f - exitFromBlur) * e)
        } else {
            y.step(dtSec)
            scale.step(dtSec)
            alpha.step(nowNs)
            blur.step(nowNs)
            chorusGlow.step(nowNs, MonetEaseOut)
        }
        if (exiting && nowNs >= exitEndNs) removed = true
    }

    fun isAnimating(): Boolean =
        !(y.isSettled() && scale.isSettled() && alpha.isSettled() && blur.isSettled() &&
            chorusGlow.isSettled() && !exiting)
}

private const val OPACITY_NS = 280_000_000L
private const val CHORUS_GLOW_NS = 450_000_000L

/** 上游 `CHORUS_GLOW_STOPS`（alpha, at%）。 */
private val CHORUS_GLOW_STOPS = arrayOf(
    0.14f to 0f,
    0.12f to 0.15f,
    0.085f to 0.35f,
    0.05f to 0.55f,
    0.022f to 0.72f,
    0.007f to 0.87f,
)
private const val FILTER_NS = 320_000_000L
private const val EXIT_NS = 200_000_000L

// ---------------------------------------------------------------------------
// 测量工具（原生 Paint）
// ---------------------------------------------------------------------------

private const val MIN_MEASURE_WIDTH = 180f

private fun colorLongToCompose(color: Long): Color = Color(color.toInt())

private fun createPaint(typeface: Typeface, sizeDp: Float, density: Float): AndroidPaint =
    AndroidPaint(AndroidPaint.ANTI_ALIAS_FLAG).apply {
        this.typeface = typeface
        textSize = sizeDp * density
        isSubpixelText = true
        letterSpacing = 0f
        hinting = AndroidPaint.HINTING_ON
    }

private fun glyphHeightDp(text: String, paint: AndroidPaint, density: Float): Float {
    val sample = text.ifEmpty { "Hg" }
    val bounds = android.graphics.Rect()
    paint.getTextBounds(sample, 0, sample.length, bounds)
    val height = bounds.height().toFloat()
    return if (height > 0f) height / density else 0f
}

private fun layoutSubtitleLines(text: String, paint: AndroidPaint, maxWidthPx: Float): List<String> {
    if (text.isEmpty()) return listOf("")
    val out = ArrayList<String>()
    val paragraphs = text.split('\n')
    for (paragraph in paragraphs) {
        if (paragraph.isEmpty()) {
            out += ""
            continue
        }
        var start = 0
        while (start < paragraph.length) {
            val count = paint.breakText(paragraph as CharSequence, start, paragraph.length, true, maxWidthPx, null)
            val take = if (count <= 0) 1 else count
            out += paragraph.substring(start, start + take).trimEnd()
            start += take
        }
    }
    return out
}

// ---------------------------------------------------------------------------
// 轨道
// ---------------------------------------------------------------------------

@Composable
internal fun MonetRail(
    lyrics: ParsedLyrics?,
    clock: State<Long>,
    visuals: MonetVisuals,
    colors: FoliaColors,
    fontStyle: FoliaFontStyle,
    lyricFontPx: Float,
    inactiveFontPx: Float,
    translationFontPx: Float,
    lyricFontWeight: Int,
    translationFontWeight: Int,
    secondaryTranslationFontWeight: Int,
    wordColors: List<WordColor>,
    alignEnd: Boolean,
    subtitleMode: SubtitleMode,
    onSeek: (Long) -> Unit,
    modifier: Modifier = Modifier,
) {
    val lines = lyrics?.lines.orEmpty()
    if (lines.isEmpty()) return
    val density = LocalDensity.current
    val densityValue = density.density

    val lyricTypeface = rememberMonetTypeface(fontStyle, lyricFontWeight)
    val translationTypeface = rememberMonetTypeface(fontStyle, translationFontWeight)
    val secondaryTranslationTypeface = rememberMonetTypeface(fontStyle, secondaryTranslationFontWeight)

    val currentIndex by remember(lines) {
        derivedStateOf { findLineIndex(lines, clock.value) }
    }
    var manualAnchor by remember(lines) { mutableStateOf<Int?>(null) }
    var manualResetTick by remember { mutableIntStateOf(0) }
    LaunchedEffect(manualAnchor, manualResetTick) {
        if (manualAnchor != null) {
            kotlinx.coroutines.delay(MonetLyricsMath.SCROLL_IDLE_RESET_MS)
            manualAnchor = null
        }
    }

    val wordMatchers = remember(wordColors, visuals.keywordColoringEnabled) {
        WordColoring.prepareMatchers(wordColors, visuals.keywordColoringEnabled)
    }

    BoxWithConstraints(modifier) {
        val railWidthDp = maxWidth.value
        val railHeightDp = maxHeight.value
        if (railWidthDp <= 0f) return@BoxWithConstraints

        val glowBufferDp = (lyricFontPx * 1.2f).roundToInt().toFloat()
        val vGlowBufferDp = glowBufferDp
        val contentWidthDp = (railWidthDp - glowBufferDp * 2f).coerceAtLeast(0f)
        val measureMaxWidthDp = contentWidthDp - 8f
        val measureWidthDp = max(measureMaxWidthDp, MIN_MEASURE_WIDTH)

        val lyricPaint = remember(lyricTypeface, lyricFontPx, densityValue) {
            createPaint(lyricTypeface, lyricFontPx, densityValue)
        }
        val translationPaint = remember(translationTypeface, translationFontPx, densityValue) {
            createPaint(translationTypeface, translationFontPx * MonetLyricsMath.SECONDARY_TRACK_SIZE_FACTOR, densityValue)
        }
        val secondaryTranslationPaint = remember(secondaryTranslationTypeface, translationFontPx, densityValue) {
            createPaint(
                secondaryTranslationTypeface,
                translationFontPx * MonetLyricsMath.SECONDARY_TRACK_SIZE_FACTOR,
                densityValue,
            )
        }
        val firstTranslationPaint = remember(translationTypeface, translationFontPx, densityValue) {
            createPaint(translationTypeface, translationFontPx, densityValue)
        }

        val isManual = manualAnchor != null
        val entries: List<MonetLineEntry> = remember(lines, currentIndex, manualAnchor) {
            val time = 0L
            if (manualAnchor != null) {
                MonetLyricsMath.buildScrollableLineEntries(lines, manualAnchor!!, currentIndex, time)
            } else {
                MonetLyricsMath.buildVisibleLineEntries(lines, currentIndex, time)
            }
        }

        val inactiveScale = MonetLyricsMath.resolveInactiveScale(inactiveFontPx, lyricFontPx)

        // 行测量缓存：换行时 `entries` 整体重建，但只有旧活动行 / 新活动行 / 新进窗口行
        // 的状态真的变了，其余行的文本宽度、折行、token 颜色完全相同。旧实现每次换行
        // 把窗口内 7 行全部重新 measureText + 折行，首帧负担直接压在过渡那一帧上。
        val measureCache = remember(
            lyricPaint, firstTranslationPaint, translationPaint, secondaryTranslationPaint,
            lyricFontPx, translationFontPx, lyricFontWeight, translationFontWeight,
            secondaryTranslationFontWeight, measureWidthDp, contentWidthDp, densityValue,
            subtitleMode, wordMatchers, inactiveScale, alignEnd,
        ) {
            HashMap<String, MeasuredLine>()
        }

        // ---- 逐行测量 + 定位 ----
        val positioned: List<MeasuredLine> = remember(
            entries, railWidthDp, railHeightDp, lyricFontPx, translationFontPx,
            lyricFontWeight, translationFontWeight, secondaryTranslationFontWeight,
            subtitleMode, wordMatchers, glowBufferDp, alignEnd, contentWidthDp, measureCache,
        ) {
            val measured = entries.map { entry ->
                val cacheKey = "${entry.key}|${entry.status}|${entry.offset}"
                measureCache[cacheKey] ?: measureLine(
                    entry = entry,
                    lyricPaint = lyricPaint,
                    firstTranslationPaint = firstTranslationPaint,
                    translationPaint = translationPaint,
                    secondaryTranslationPaint = secondaryTranslationPaint,
                    lyricFontPx = lyricFontPx,
                    translationFontPx = translationFontPx,
                    lyricFontWeight = lyricFontWeight,
                    translationFontWeight = translationFontWeight,
                    secondaryTranslationFontWeight = secondaryTranslationFontWeight,
                    maxWidthDp = measureWidthDp,
                    layoutWidthDp = contentWidthDp,
                    densityValue = densityValue,
                    subtitleMode = subtitleMode,
                    wordMatchers = wordMatchers,
                    active = entry.status == MonetLineStatus.ACTIVE,
                    inactiveScale = inactiveScale,
                    alignEnd = alignEnd,
                    contentWidthDp = contentWidthDp,
                ).also { measureCache[cacheKey] = it }
            }
            if (measured.isEmpty()) return@remember emptyList()
            val anchorIndex = measured.indexOfFirst { it.offset == 0 }.coerceAtLeast(0)
            val focusCenter = railHeightDp * 0.46f
            val ys = FloatArray(measured.size)
            ys[anchorIndex] = focusCenter - measured[anchorIndex].scaledHeight / 2f
            for (i in anchorIndex + 1 until measured.size) {
                ys[i] = ys[i - 1] + measured[i - 1].scaledHeight +
                    MonetLyricsMath.resolveLineGap(measured[i - 1].status, measured[i].status, lyricFontPx)
            }
            for (i in anchorIndex - 1 downTo 0) {
                ys[i] = ys[i + 1] - measured[i].scaledHeight -
                    MonetLyricsMath.resolveLineGap(measured[i].status, measured[i + 1].status, lyricFontPx)
            }
            measured.mapIndexed { i, line ->
                line.copy(
                    yDp = ys[i],
                    scaledHeightDp = line.visualHeightDp * line.tone.scale,
                )
            }
        }

        // ---- 动画对象存储 ----
        val store = remember { LinkedHashMap<String, MonetLineAnim>() }
        var liveSnapshot by remember { mutableStateOf<List<MonetLineAnim>>(emptyList()) }
        // 帧计数以 State 传给行，由行内 Canvas 在绘制阶段读取；旧实现按值传参，父级
        // 组合阶段读 `frameTick`，换行弹簧播放期间整条轨道每个 vsync 都重组一次。
        val frameTick = remember { mutableLongStateOf(0L) }
        val frameNowNs = remember { mutableLongStateOf(0L) }

        // 位置 / 可见集合变化时对齐动画对象：新增走入场，消失走退场（手动滚动时立刻切换）。
        LaunchedEffect(positioned, isManual) {
            val now = withFrameNanos { it }
            val keys = positioned.map { it.key }.toHashSet()
            val iter = store.entries.iterator()
            while (iter.hasNext()) {
                val entry = iter.next()
                if (entry.key !in keys) {
                    if (isManual) {
                        iter.remove()
                    } else {
                        entry.value.startExit(now)
                    }
                }
            }
            for (line in positioned) {
                val existing = store[line.key]
                if (existing == null) {
                    val anim = MonetLineAnim(line, now)
                    if (isManual) {
                        anim.y.snap(line.yDp)
                        anim.scale.snap(line.tone.scale)
                        anim.alpha.snap(line.tone.alpha)
                        anim.blur.snap(if (line.status == MonetLineStatus.ACTIVE) 0f else line.tone.blur)
                        anim.chorusGlow.snap(if (line.line.isChorus && line.status == MonetLineStatus.ACTIVE) 1f else 0f)
                    }
                    store[line.key] = anim
                } else {
                    if (isManual) {
                        existing.exiting = false
                        existing.layout = line
                        existing.y.snap(line.yDp)
                        existing.scale.snap(line.tone.scale)
                        existing.alpha.snap(line.tone.alpha)
                        existing.blur.snap(if (line.status == MonetLineStatus.ACTIVE) 0f else line.tone.blur)
                        existing.chorusGlow.snap(if (line.line.isChorus && line.status == MonetLineStatus.ACTIVE) 1f else 0f)
                    } else {
                        existing.update(line, now)
                    }
                }
            }
            liveSnapshot = store.values.toList()
        }

        // 帧循环：推进弹簧 / 补间；有动画或字幕入场未完成时才请求重绘。
        LaunchedEffect(Unit) {
            var lastNs = 0L
            while (true) {
                withFrameNanos { now ->
                    val dt = if (lastNs == 0L) 0f else (now - lastNs) / 1_000_000_000f
                    lastNs = now
                    var needsTick = false
                    var removedAny = false
                    val iter = store.values.iterator()
                    while (iter.hasNext()) {
                        val anim = iter.next()
                        anim.step(now, dt)
                        if (anim.removed) {
                            iter.remove()
                            removedAny = true
                        } else if (anim.isAnimating()) {
                            needsTick = true
                        }
                        if (anim.layout.subtitleTracks.isNotEmpty() &&
                            now - anim.subtitleStartNs < 500_000_000L
                        ) {
                            needsTick = true
                        }
                    }
                    if (removedAny) liveSnapshot = store.values.toList()
                    if (needsTick) {
                        frameTick.longValue = now
                        frameNowNs.longValue = now
                    }

                }
            }
        }

        val seekHandler: (Offset) -> Unit = { pos ->
            val yDp = pos.y / densityValue
            val hit = liveSnapshot.minByOrNull { anim ->
                val top = anim.y.value
                val bottom = top + anim.layout.visualHeightDp * anim.scale.value
                when {
                    yDp < top -> top - yDp
                    yDp > bottom -> yDp - bottom
                    else -> 0f
                }
            }
            hit?.layout?.line?.let { onSeek(it.startMs) }
        }

        var dragAccum by remember { mutableFloatStateOf(0f) }
        Box(
            modifier = Modifier
                .fillMaxSize()
                .pointerInput(lines, currentIndex) {
                    detectTapGestures(onTap = { seekHandler(it) })
                }
                .pointerInput(lines, currentIndex, manualAnchor) {
                    detectVerticalDragGestures(
                        onDragStart = {
                            dragAccum = 0f
                            if (lines.isNotEmpty()) {
                                manualAnchor = if (manualAnchor != null) manualAnchor else currentIndex.coerceAtLeast(0)
                                manualResetTick++
                            }
                        },
                        onVerticalDrag = { change, dragAmount ->
                            change.consume()
                            dragAccum += dragAmount
                            val stepDp = MonetLyricsMath.TOUCH_STEP_PX
                            val steps = (dragAccum / (stepDp * densityValue)).toInt()
                            if (steps != 0) {
                                dragAccum = 0f
                                val base = manualAnchor ?: currentIndex.coerceAtLeast(0)
                                val next = (base + steps.coerceIn(-1, 1)).coerceIn(0, lines.size - 1)
                                manualAnchor = next
                                manualResetTick++
                            } else {
                                manualResetTick++
                            }
                        },
                        onDragEnd = {
                            dragAccum = 0f
                            manualResetTick++
                        },
                        onDragCancel = {
                            dragAccum = 0f
                            manualResetTick++
                        },
                    )
                },
        ) {
            // 绘制顺序：zIndex 升序（active 在最后/最上层）
            for (anim in liveSnapshot.sortedBy { it.layout.tone.zIndex }) {
                androidx.compose.runtime.key(anim.key) {
                    MonetRailLine(
                        anim = anim,
                        clock = clock,
                        frameTick = frameTick,
                        frameNowNs = frameNowNs,
                        colors = colors,
                        lyricTypeface = lyricTypeface,
                        translationTypeface = translationTypeface,
                        secondaryTranslationTypeface = secondaryTranslationTypeface,
                        lyricFontPx = lyricFontPx,
                        glowBufferDp = glowBufferDp,
                        vGlowBufferDp = vGlowBufferDp,
                        densityValue = densityValue,
                        alignEnd = alignEnd,
                        renderStaticPassed = isManual && anim.layout.lineIndex != currentIndex,
                        fontStyle = fontStyle,
                        subtitleMode = subtitleMode,
                    )
                }
            }
        }
    }
}

@Composable
private fun MonetRailLine(
    anim: MonetLineAnim,
    clock: State<Long>,
    frameTick: State<Long>,
    frameNowNs: State<Long>,
    colors: FoliaColors,
    lyricTypeface: Typeface,
    translationTypeface: Typeface,
    secondaryTranslationTypeface: Typeface,
    lyricFontPx: Float,
    glowBufferDp: Float,
    vGlowBufferDp: Float,
    densityValue: Float,
    alignEnd: Boolean,
    renderStaticPassed: Boolean,
    fontStyle: FoliaFontStyle,
    subtitleMode: SubtitleMode,
) {
    val layout = anim.layout
    Box(
        modifier = Modifier
            .offset(x = glowBufferDp.dp)
            .size(width = layout.layoutWidthDp.dp, height = layout.visualHeightDp.dp)
            .graphicsLayer {
                clip = false
                translationY = anim.y.value * densityValue
                val s = anim.scale.value
                scaleX = s
                scaleY = s
                transformOrigin = TransformOrigin(if (alignEnd) 1f else 0f, 0f)
                val blurPx = anim.blur.value
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S && blurPx > 0.05f) {
                    val blurValue = blurPx * densityValue
                    renderEffect = BlurEffect(blurValue, blurValue, TileMode.Clamp)
                } else {
                    renderEffect = null
                }
            },
    ) {
        Canvas(Modifier.fillMaxSize()) {
            val nowMs = clock.value
            val nowNs = frameNowNs.value
            // 读取 frameTick 让字幕入场在暂停时也能随补偿帧重绘
            @Suppress("UNUSED_VARIABLE")
            val tick = frameTick.value
            drawMonetLine(
                layout = layout,
                nowMs = nowMs,
                nowNs = nowNs,
                colors = colors,
                lyricTypeface = lyricTypeface,
                translationTypeface = translationTypeface,
                secondaryTranslationTypeface = secondaryTranslationTypeface,
                lyricFontPx = lyricFontPx,
                glowBufferDp = glowBufferDp,
                vGlowBufferDp = vGlowBufferDp,
                densityValue = densityValue,
                alignEnd = alignEnd,
                renderStaticPassed = renderStaticPassed,
                anim = anim,
            )
        }
    }
}

// ---------------------------------------------------------------------------
// 行绘制
// ---------------------------------------------------------------------------

private fun cssBlurToAndroidRadius(cssBlurPx: Float): Float =
    max((cssBlurPx * 0.5f - 0.5f) / 0.57735f, 0.5f)

private fun DrawScope.drawMonetLine(
    layout: MeasuredLine,
    nowMs: Long,
    nowNs: Long,
    colors: FoliaColors,
    lyricTypeface: Typeface,
    translationTypeface: Typeface,
    secondaryTranslationTypeface: Typeface,
    lyricFontPx: Float,
    glowBufferDp: Float,
    vGlowBufferDp: Float,
    densityValue: Float,
    alignEnd: Boolean,
    renderStaticPassed: Boolean,
    anim: MonetLineAnim,
) {
    val status = layout.status
    val active = status == MonetLineStatus.ACTIVE
    val primary = colors.primary.toArgb().toLong() and 0xFFFFFFFFL
    val accent = colors.accent.toArgb().toLong() and 0xFFFFFFFFL
    val background = colors.background.toArgb().toLong() and 0xFFFFFFFFL

    val baseColorLong = MonetLyricsMath.colorWithAlpha(primary, layout.tone.baseAlpha)
    val baseColor = Color(baseColorLong.toInt())
    // 未命中词色的词：非副歌用主字色（@0.98），副歌向主题强调色偏 48%（对齐上游
    // MonetRailTokens 的 resolvedAccentColor）；不再把整句基色向 accent 混色。
    val primaryAccent = MonetLyricsMath.colorWithAlpha(primary, 0.98f)
    val resolvedAccent = if (layout.line.isChorus) {
        MonetLyricsMath.mixColors(primaryAccent, accent, 0.48f)
    } else {
        primaryAccent
    }

    val paint = AndroidPaint(AndroidPaint.ANTI_ALIAS_FLAG).apply {
        typeface = lyricTypeface
        textSize = lyricFontPx * densityValue
        isSubpixelText = true
        letterSpacing = 0f
    }
    val fm = paint.fontMetrics
    val fontHeightPx = (-fm.ascent + fm.descent)
    val lineHeightPx = layout.lineHeightDp * densityValue
    val baselineOffsetPx = (lineHeightPx - fontHeightPx) / 2f - fm.ascent
    val padTopPx = layout.textPaddingTopDp * densityValue
    val originXPx = 0f

    val canvas = drawContext.canvas.nativeCanvas
    val lineAlpha = anim.alpha.value.coerceIn(0f, 1f)
    if (lineAlpha <= 0.001f) return
    val lineLayerBounds = android.graphics.RectF(
        -glowBufferDp * densityValue,
        -vGlowBufferDp * densityValue,
        size.width + glowBufferDp * densityValue,
        size.height + vGlowBufferDp * densityValue,
    )
    val lineLayerActive = lineAlpha < 0.999f
    if (lineLayerActive) {
        val alphaPaint = AndroidPaint().apply { alpha = (lineAlpha * 255f).roundToInt().coerceIn(0, 255) }
        canvas.saveLayer(lineLayerBounds, alphaPaint)
    }

    // 垂直裁切掩码（非激活行被截断时）
    val needsTextMask = layout.isTextClipped || layout.isTextOverflowingWidth
    val contentTopPx = padTopPx
    val contentBottomPx = padTopPx + layout.textContentHeightDp * densityValue
    val textClipTopPx = -vGlowBufferDp * densityValue
    val textClipBottomPx = contentBottomPx + vGlowBufferDp * densityValue

    val layerBounds = android.graphics.RectF(
        -glowBufferDp * densityValue,
        if (active) 0f else textClipTopPx,
        size.width + glowBufferDp * densityValue,
        if (active) size.height else textClipBottomPx,
    )

    if (needsTextMask) {
        canvas.saveLayer(layerBounds, null)
    }

    // 副歌行（isChorus）背后的椭圆径向光晕：inset-y -56px，active 时淡入到 1，0.45s easeOut。
    val chorusOpacity = if (layout.line.isChorus) anim.chorusGlow.value.coerceIn(0f, 1f) else 0f
    if (chorusOpacity > 0.001f) {
        val verticalExtend = 56f * densityValue
        val centerX = size.width / 2f
        val centerY = size.height / 2f
        val rx = size.width / 2f
        val ry = (size.height / 2f + verticalExtend)
        val s = 0.96f + 0.04f * chorusOpacity
        if (rx > 0.5f && ry > 0.5f) {
            val accentArgb = colors.accent.toArgb()
            val colorInts = IntArray(CHORUS_GLOW_STOPS.size + 1)
            val positions = FloatArray(CHORUS_GLOW_STOPS.size + 1)
            for (i in CHORUS_GLOW_STOPS.indices) {
                val (alpha, at) = CHORUS_GLOW_STOPS[i]
                val rgb = accentArgb and 0x00FFFFFF
                val a = ((alpha * chorusOpacity * 255f).roundToInt()).coerceIn(0, 255)
                colorInts[i] = (a shl 24) or rgb
                positions[i] = at
            }
            colorInts[CHORUS_GLOW_STOPS.size] = 0
            positions[CHORUS_GLOW_STOPS.size] = 1f
            val shader = android.graphics.RadialGradient(
                0f, 0f, rx * s, colorInts, positions,
                android.graphics.Shader.TileMode.CLAMP,
            )
            val glowPaint = AndroidPaint(AndroidPaint.ANTI_ALIAS_FLAG).apply {
                this.shader = shader
            }
            canvas.save()
            canvas.translate(centerX, centerY)
            canvas.scale(1f, (ry * s) / (rx * s))
            canvas.drawCircle(0f, 0f, rx * s, glowPaint)
            canvas.restore()
        }
    }

    // 激活行的容器 text-shadow: 0 14px 34px background@0.22（作用于底字层）
    val activeShadowColor = withAlpha(background, 0.22f)
    // ---- 主歌词 token ----
    for (placed in layout.placedTokens) {
        val token = placed.token
        val xPx = originXPx + placed.xDp * densityValue
        val rowTopPx = padTopPx + placed.rowIndex * lineHeightPx
        val baselinePx = rowTopPx + baselineOffsetPx
        val matchedWordColor = if (token.timed) layout.tokenColors[token.key] else null
        val wordColor = matchedWordColor ?: if (token.timed) resolvedAccent else baseColorLong
        // 命中词色的词在等待/未唱状态也带上自己的颜色（透明度略高），这样整行歌词
        // 不靠扫光也能看出主题分配的多色；扫光再从该基色亮到完整词色。
        val tokenBase = if (matchedWordColor != null) {
            MonetLyricsMath.colorWithAlpha(
                matchedWordColor,
                (layout.tone.baseAlpha + 0.20f).coerceAtMost(0.85f),
            )
        } else {
            baseColorLong
        }

        if (renderStaticPassed) {
            paint.shader = null
            paint.clearShadowLayer()
            paint.maskFilter = null
            paint.color = Color(wordColor.toInt()).toArgbCompat()
            // 上游 renderStaticPassed 不使用行 opacity 的 baseColor alpha？baseColor 已含 alpha。
            canvas.drawText(token.text, xPx, baselinePx, paint)
            continue
        }

        val startMs = token.startMs
        val endMs = token.endMs
        val wordStatus = if (token.timed && startMs != null && endMs != null) {
            if (active) MonetLyricsMath.resolveMonetWordStatus(nowMs, startMs, endMs) else status
        } else {
            status
        }

        // 光晕层（仅在 active / passed 且词已开始）
        if (token.timed && startMs != null && endMs != null && (active || status == MonetLineStatus.PASSED)) {
            val glowOpacity = if (nowMs <= startMs) 0f else {
                max(0f, MonetLyricsMath.resolveMonetGlow(nowMs, startMs, endMs, layout.lineRenderEndMs))
            }
            if (glowOpacity > 0.005f) {
                val isChorus = layout.line.isChorus
                val radiusOne = (lyricFontPx * (if (isChorus) 0.45f else 0.28f)).roundToInt() * densityValue
                val radiusTwo = (lyricFontPx * (if (isChorus) 0.90f else 0.65f)).roundToInt() * densityValue
                val glowAlpha = (if (isChorus) 1.0f else 0.88f) * glowOpacity
                val glowColor = MonetLyricsMath.colorWithAlpha(
                    MonetLyricsMath.mixColors(baseColorLong, wordColor, 1f, 1f),
                    glowAlpha,
                )
                paint.shader = null
                paint.clearShadowLayer()
                paint.color = Color(glowColor.toInt()).toArgbCompat()
                // CSS text-shadow blur 半径 r → 高斯 sigma = r/2；
                // Android BlurMaskFilter 的 radius 经内部换算 sigma = radius*0.57735+0.5，反解得到下面半径。
                paint.maskFilter = BlurMaskFilter(cssBlurToAndroidRadius(radiusTwo), BlurMaskFilter.Blur.NORMAL)
                canvas.drawText(token.text, xPx, baselinePx, paint)
                paint.maskFilter = BlurMaskFilter(cssBlurToAndroidRadius(radiusOne), BlurMaskFilter.Blur.NORMAL)
                canvas.drawText(token.text, xPx, baselinePx, paint)
                paint.maskFilter = null
            }
        }

        // 底字层
        val resolvedBase = if ((active && wordStatus == MonetLineStatus.PASSED) || status == MonetLineStatus.PASSED) {
            wordColor
        } else {
            tokenBase
        }
        paint.shader = null
        paint.maskFilter = null
        paint.color = Color(resolvedBase.toInt()).toArgbCompat()
        if (active) {
            paint.setShadowLayer(34f * densityValue, 0f, 14f * densityValue, activeShadowColor)
        } else {
            paint.clearShadowLayer()
        }
        canvas.drawText(token.text, xPx, baselinePx, paint)
        paint.clearShadowLayer()

        // 扫色填充层（仅激活行、有词时间）
        if (active && token.timed && startMs != null && endMs != null && nowMs > startMs) {
            val fullWidthDp = placed.widthDp
            val softness = MonetLyricsMath.resolveMonetSweepEdgeSoftness(lyricFontPx)
            val fillWidth = MonetLyricsMath.resolveMonetFillWidth(
                nowMs, startMs, endMs, placed.graphemeOffsetsDp, token.graphemeTimings,
            )
            val sweepEnd = MonetLyricsMath.resolveMonetSweepEnd(fillWidth, fullWidthDp, softness)
            val solidEnd = max(sweepEnd - softness, 0f)
            val featherStart = max(sweepEnd - softness * 0.55f, 0f)
            val featherEnd = max(sweepEnd, 0f)
            if (featherEnd > 0f) {
                val progress = ((nowMs - startMs).toFloat() / max(1L, endMs - startMs)).coerceIn(0f, 1f)
                val fillColor = MonetLyricsMath.resolveFillColor(tokenBase, wordColor, progress)
                val stops = buildSweepStops(
                    widthDp = fullWidthDp,
                    solidEnd = solidEnd,
                    featherStart = featherStart,
                    featherEnd = featherEnd,
                    fillColor = fillColor,
                )
                if (stops != null) {
                    val (colorsArr, positionsArr) = stops
                    paint.shader = android.graphics.LinearGradient(
                        xPx, 0f, xPx + fullWidthDp * densityValue, 0f,
                        colorsArr, positionsArr,
                        android.graphics.Shader.TileMode.CLAMP,
                    )
                    paint.color = android.graphics.Color.WHITE
                    paint.clearShadowLayer()
                    canvas.drawText(token.text, xPx, baselinePx, paint)
                    paint.shader = null
                }
            }
        }
    }

    if (needsTextMask) {
        // 垂直裁切渐隐 +（超宽时）水平边缘渐隐
        if (layout.isTextClipped) {
            val fadePx = max(lyricFontPx * 0.55f, 12f) * densityValue
            val total = (textClipBottomPx - textClipTopPx).coerceAtLeast(1f)
            val solidEnd = (contentBottomPx - fadePx)
            val solidFrac = ((solidEnd - textClipTopPx) / total).coerceIn(0f, 1f)
            val endFrac = ((contentBottomPx - textClipTopPx) / total).coerceIn(0f, 1f)
            val shader = android.graphics.LinearGradient(
                0f, textClipTopPx, 0f, textClipBottomPx,
                intArrayOf(
                    android.graphics.Color.BLACK,
                    android.graphics.Color.BLACK,
                    android.graphics.Color.TRANSPARENT,
                    android.graphics.Color.TRANSPARENT,
                ),
                floatArrayOf(0f, solidFrac, endFrac, 1f),
                android.graphics.Shader.TileMode.CLAMP,
            )
            val maskPaint = AndroidPaint().apply {
                this.shader = shader
                xfermode = android.graphics.PorterDuffXfermode(android.graphics.PorterDuff.Mode.DST_IN)
            }
            canvas.drawRect(layerBounds, maskPaint)
        }
        if (layout.isTextOverflowingWidth) {
            val fadePx = max(lyricFontPx * 0.9f, 24f) * densityValue
            val w = size.width
            val shader = android.graphics.LinearGradient(
                if (alignEnd) w else 0f, 0f,
                if (alignEnd) 0f else w, 0f,
                intArrayOf(
                    android.graphics.Color.BLACK,
                    android.graphics.Color.BLACK,
                    android.graphics.Color.TRANSPARENT,
                ),
                floatArrayOf(0f, ((w - fadePx) / w).coerceIn(0f, 1f), 1f),
                android.graphics.Shader.TileMode.CLAMP,
            )
            val maskPaint = AndroidPaint().apply {
                this.shader = shader
                xfermode = android.graphics.PorterDuffXfermode(android.graphics.PorterDuff.Mode.DST_IN)
            }
            canvas.drawRect(layerBounds, maskPaint)
        }
        canvas.restore()
    }

    // ---- 副字幕轨 ----
    if (layout.subtitleTracks.isNotEmpty()) {
        var trackTopDp = layout.textHeightDp
        layout.subtitleTracks.forEachIndexed { trackIndex, track ->
            drawSubtitleTrack(
                track = track,
                trackIndex = trackIndex,
                topDp = trackTopDp,
                nowNs = nowNs,
                anim = anim,
                colors = colors,
                typeface = if (trackIndex > 0) secondaryTranslationTypeface else translationTypeface,
                glowBufferDp = glowBufferDp,
                densityValue = densityValue,
                alignEnd = alignEnd,
            )
            trackTopDp += track.heightDp
        }
    }
    if (lineLayerActive) canvas.restore()
}

/** 生成扫色填充的 [颜色数组, 位置数组]（把 mask 的软边透明度和填充渐变本身的透明度相乘）。 */
private fun buildSweepStops(
    widthDp: Float,
    solidEnd: Float,
    featherStart: Float,
    featherEnd: Float,
    fillColor: Long,
): Pair<IntArray, FloatArray>? {
    if (widthDp <= 0f) return null
    val sampleCount = 32
    val colors = IntArray(sampleCount)
    val positions = FloatArray(sampleCount)
    val r = ((fillColor shr 16) and 0xFF).toInt()
    val g = ((fillColor shr 8) and 0xFF).toInt()
    val b = (fillColor and 0xFF).toInt()
    var anyAlpha = false
    for (i in 0 until sampleCount) {
        val pos = i / (sampleCount - 1f)
        val x = pos * widthDp
        val maskAlpha = when {
            x <= solidEnd -> 1f
            x <= featherStart -> {
                val t = if (featherStart - solidEnd > 0f) (x - solidEnd) / (featherStart - solidEnd) else 1f
                1f + (0.92f - 1f) * t
            }
            x <= featherEnd -> {
                val t = if (featherEnd - featherStart > 0f) (x - featherStart) / (featherEnd - featherStart) else 1f
                0.92f * (1f - t)
            }
            else -> 0f
        }
        val fillAlpha = when {
            pos <= 0.68f -> 1f + (0.92f - 1f) * (pos / 0.68f)
            else -> 0.92f + (0.72f - 0.92f) * ((pos - 0.68f) / 0.32f)
        }
        val alpha = (maskAlpha * fillAlpha).coerceIn(0f, 1f)
        if (alpha > 0.001f) anyAlpha = true
        val a = (alpha * 255f).roundToInt().coerceIn(0, 255)
        colors[i] = (a shl 24) or (r shl 16) or (g shl 8) or b
        positions[i] = pos
    }
    return if (anyAlpha) colors to positions else null
}

private fun DrawScope.drawSubtitleTrack(
    track: MeasuredSubtitleTrack,
    trackIndex: Int,
    topDp: Float,
    nowNs: Long,
    anim: MonetLineAnim,
    colors: FoliaColors,
    typeface: Typeface,
    glowBufferDp: Float,
    densityValue: Float,
    alignEnd: Boolean,
) {
    val primary = colors.primary.toArgb()
    val channelAlpha = if (trackIndex > 0) {
        0.68f * MonetLyricsMath.SECONDARY_TRACK_OPACITY
    } else {
        0.68f
    }

    // 入场：{opacity 0, y 8} → {opacity 1, y 0}，0.28s ease[0.32,0.72,0,1]，delay = index * 0.04s
    val elapsed = (nowNs - anim.subtitleStartNs - trackIndex * MonetLyricsMath.SUBTITLE_TRACK_STAGGER_MS * 1_000_000L)
    val progress = (elapsed.toFloat() / OPACITY_NS).coerceIn(0f, 1f)
    if (progress <= 0f) return
    val eased = MonetEase.ease(progress)
    val yOffsetPx = (8f * (1f - eased)) * densityValue
    val opacity = eased

    val paint = AndroidPaint(AndroidPaint.ANTI_ALIAS_FLAG).apply {
        this.typeface = typeface
        textSize = track.fontPx * densityValue
        isSubpixelText = true
        letterSpacing = 0f
        color = primary
        alpha = (channelAlpha * opacity * 255f).roundToInt().coerceIn(0, 255)
    }
    val fm = paint.fontMetrics
    val fontHeightPx = -fm.ascent + fm.descent
    val lineHeightPx = track.lineHeightDp * densityValue
    val baselineOffset = (lineHeightPx - fontHeightPx) / 2f - fm.ascent
    val topPx = topDp * densityValue + track.paddingTopDp * densityValue + yOffsetPx
    val originXPx = glowBufferDp * densityValue
    val canvas = drawContext.canvas.nativeCanvas

    val contentHeightPx = track.contentHeightDp * densityValue
    val clipped = track.isClipped
    if (clipped) {
        val bounds = android.graphics.RectF(
            -glowBufferDp * densityValue,
            topPx - track.paddingTopDp * densityValue,
            size.width + glowBufferDp * densityValue,
            topPx - track.paddingTopDp * densityValue + track.heightDp * densityValue,
        )
        canvas.saveLayer(bounds, null)
    }

    val contentWidthPx = (size.width - originXPx * 2f).coerceAtLeast(0f)
    track.lines.take(track.lineCount).forEachIndexed { lineIndex, text ->
        val lineBaseline = topPx + lineIndex * lineHeightPx + baselineOffset
        val x = if (alignEnd) {
            originXPx + max(contentWidthPx - paint.measureText(text), 0f)
        } else {
            originXPx
        }
        canvas.drawText(text, x, lineBaseline, paint)
    }

    if (clipped) {
        val fadePx = max(track.fontPx * 0.65f, 10f) * densityValue
        val layerTop = topPx - track.paddingTopDp * densityValue
        val layerBottom = layerTop + track.heightDp * densityValue
        val contentBottom = topPx + contentHeightPx
        val total = (layerBottom - layerTop).coerceAtLeast(1f)
        val solidFrac = ((contentBottom - fadePx - layerTop) / total).coerceIn(0f, 1f)
        val endFrac = ((contentBottom - layerTop) / total).coerceIn(0f, 1f)
        val shader = android.graphics.LinearGradient(
            0f, layerTop, 0f, layerBottom,
            intArrayOf(
                android.graphics.Color.BLACK,
                android.graphics.Color.BLACK,
                android.graphics.Color.TRANSPARENT,
                android.graphics.Color.TRANSPARENT,
            ),
            floatArrayOf(0f, solidFrac, endFrac, 1f),
            android.graphics.Shader.TileMode.CLAMP,
        )
        val maskPaint = AndroidPaint().apply {
            this.shader = shader
            xfermode = android.graphics.PorterDuffXfermode(android.graphics.PorterDuff.Mode.DST_IN)
        }
        canvas.drawRect(
            -glowBufferDp * densityValue,
            layerTop,
            size.width + glowBufferDp * densityValue,
            layerBottom,
            maskPaint,
        )
        canvas.restore()
    }
}

// ---------------------------------------------------------------------------
// 测量
// ---------------------------------------------------------------------------

private fun measureLine(
    entry: MonetLineEntry,
    lyricPaint: AndroidPaint,
    firstTranslationPaint: AndroidPaint,
    translationPaint: AndroidPaint,
    secondaryTranslationPaint: AndroidPaint,
    lyricFontPx: Float,
    translationFontPx: Float,
    lyricFontWeight: Int,
    translationFontWeight: Int,
    secondaryTranslationFontWeight: Int,
    maxWidthDp: Float,
    layoutWidthDp: Float,
    densityValue: Float,
    subtitleMode: SubtitleMode,
    wordMatchers: List<WordColoring.Matcher>,
    active: Boolean,
    inactiveScale: Float,
    alignEnd: Boolean,
    contentWidthDp: Float,
): MeasuredLine {
    val line = entry.line
    val tokens = MonetLyricsMath.buildMonetDisplayTokens(line)

    // 逐 token 宽度 + 原子换行
    val placed = ArrayList<PlacedToken>(tokens.size)
    val rowWidths = ArrayList<Float>()
    var row = 0
    var cursorX = 0f
    var maxLineWidth = 0f
    var currentRowWidth = 0f
    for (token in tokens) {
        val widthDp = lyricPaint.measureText(token.text) / densityValue
        if (cursorX > 0f && cursorX + widthDp > maxWidthDp) {
            maxLineWidth = max(maxLineWidth, currentRowWidth)
            rowWidths += currentRowWidth
            row += 1
            cursorX = 0f
            currentRowWidth = 0f
        }
        val graphemeCount = MonetLyricsMath.splitGraphemes(token.text).size
        val offsets = FloatArray(graphemeCount + 1)
        var utf16 = 0
        val graphemes = MonetLyricsMath.splitGraphemes(token.text)
        for (g in 0 until graphemeCount) {
            utf16 += graphemes[g].length
            offsets[g + 1] = lyricPaint.measureText(token.text, 0, utf16) / densityValue
        }
        placed += PlacedToken(
            token = token,
            xDp = cursorX,
            widthDp = widthDp,
            rowIndex = row,
            graphemeOffsetsDp = offsets,
        )
        cursorX += widthDp
        currentRowWidth = cursorX
    }
    maxLineWidth = max(maxLineWidth, currentRowWidth)
    rowWidths += currentRowWidth
    val textLineCount = (row + 1).coerceAtLeast(1)
    val alignedPlaced = if (alignEnd) {
        placed.mapIndexed { index, p ->
            val rowWidth = rowWidths.getOrElse(p.rowIndex) { 0f }
            p.copy(xDp = p.xDp + max(contentWidthDp - rowWidth, 0f))
        }
    } else {
        placed
    }

    val glyphHeight = glyphHeightDp(line.text, lyricPaint, densityValue)
    val defaultLineHeight = MonetLyricsMath.defaultLineHeight(lyricFontPx)
    val lineHeightDp = MonetLyricsMath.measuredLineHeight(glyphHeight, defaultLineHeight)
    val padTop = MonetLyricsMath.textPaddingTop(lyricFontPx)
    val padBottom = MonetLyricsMath.textPaddingBottom(lyricFontPx)
    val limit = if (active) MonetLyricsMath.ACTIVE_TEXT_LINE_LIMIT else MonetLyricsMath.INACTIVE_TEXT_LINE_LIMIT
    val visibleLineCount = min(textLineCount, limit)
    val textContentHeight = visibleLineCount * lineHeightDp
    val textHeight = textContentHeight + padTop + padBottom

    // 副字幕（仅激活行）
    val tracks = if (!active) emptyList() else {
        val resolved = MonetLyricsMath.resolveMonetSubtitleTracks(line, subtitleMode)
        resolved.mapIndexed { index, track ->
            measureSubtitleTrack(
                track = track,
                isSecondary = index > 0,
                firstPaint = firstTranslationPaint,
                secondaryPaint = secondaryTranslationPaint,
                translationFontPx = translationFontPx,
                translationFontWeight = translationFontWeight,
                secondaryTranslationFontWeight = secondaryTranslationFontWeight,
                maxWidthDp = maxWidthDp,
                densityValue = densityValue,
            )
        }
    }
    val subtitleHeight = tracks.sumOf { it.heightDp.toDouble() }.toFloat()

    // token 着色
    val ranges = WordColoring.buildRanges(line.text, wordMatchers)
    val tokenColors = LinkedHashMap<String, Long>()
    if (ranges.isNotEmpty()) {
        val ordered = placed.map { it.token }.filter { it.timed }.sortedBy { it.startOffset }
        var rangeIndex = 0
        for (token in ordered) {
            while (rangeIndex < ranges.size && ranges[rangeIndex].endOffset <= token.startOffset) rangeIndex++
            val range = ranges.getOrNull(rangeIndex) ?: continue
            if (range.startOffset < token.endOffset && token.startOffset < range.endOffset) {
                tokenColors[token.key] = range.color
            }
        }
    }

    val tone = MonetLyricsMath.resolveRailTone(entry.status, entry.offset, inactiveScale, lyricFontWeight)
    return MeasuredLine(
        key = entry.key,
        lineIndex = entry.lineIndex,
        line = line,
        offset = entry.offset,
        status = entry.status,
        tone = tone,
        placedTokens = alignedPlaced,
        lineHeightDp = lineHeightDp,
        textPaddingTopDp = padTop,
        textPaddingBottomDp = padBottom,
        textContentHeightDp = textContentHeight,
        textHeightDp = textHeight,
        textLineCount = textLineCount,
        visibleTextLineCount = visibleLineCount,
        isTextClipped = textLineCount > visibleLineCount,
        isTextOverflowingWidth = maxLineWidth > maxWidthDp,
        subtitleTracks = tracks,
        subtitleHeightDp = subtitleHeight,
        visualHeightDp = textHeight + subtitleHeight,
        tokenColors = tokenColors,
        lineRenderEndMs = MonetLyricsMath.lineRenderEndMs(line),
        yDp = 0f,
        scaledHeightDp = 0f,
        layoutWidthDp = layoutWidthDp,
    )
}

private fun measureSubtitleTrack(
    track: MonetSubtitleTrack,
    isSecondary: Boolean,
    firstPaint: AndroidPaint,
    secondaryPaint: AndroidPaint,
    translationFontPx: Float,
    translationFontWeight: Int,
    secondaryTranslationFontWeight: Int,
    maxWidthDp: Float,
    densityValue: Float,
): MeasuredSubtitleTrack {
    val fontPx = MonetLyricsMath.subtitleTrackFontPx(translationFontPx, isSecondary)
    val weight = if (isSecondary) secondaryTranslationFontWeight else translationFontWeight
    val paint = AndroidPaint(AndroidPaint.ANTI_ALIAS_FLAG).apply {
        typeface = (if (isSecondary) secondaryPaint else firstPaint).typeface
        textSize = fontPx * densityValue
        isSubpixelText = true
        letterSpacing = 0f
    }
    val glyphHeight = glyphHeightDp(track.text, paint, densityValue)
    val lineHeight = MonetLyricsMath.measuredLineHeight(
        glyphHeight,
        MonetLyricsMath.subtitleDefaultLineHeight(fontPx),
    )
    val padTop = MonetLyricsMath.subtitlePaddingTop(fontPx, isSecondary)
    val padBottom = MonetLyricsMath.subtitlePaddingBottom(fontPx)
    val maxWidthPx = max(maxWidthDp, MIN_MEASURE_WIDTH) * densityValue
    val rawLines = layoutSubtitleLines(track.text, paint, maxWidthPx)
    val lineCount = min(rawLines.size, MonetLyricsMath.TRANSLATION_LINE_LIMIT)
    val contentHeight = lineCount * lineHeight
    return MeasuredSubtitleTrack(
        role = track.role,
        text = track.text,
        fontPx = fontPx,
        fontWeight = weight,
        lineHeightDp = lineHeight,
        paddingTopDp = padTop,
        paddingBottomDp = padBottom,
        lines = rawLines,
        lineCount = lineCount,
        contentHeightDp = contentHeight,
        heightDp = contentHeight + padTop + padBottom,
        isClipped = rawLines.size > lineCount,
    )
}

private fun withAlpha(argb: Long, alpha: Float): Int {
    val a = (alpha.coerceIn(0f, 1f) * 255f).roundToInt().coerceIn(0, 255)
    return (a shl 24) or (argb.toInt() and 0xFFFFFF)
}

private fun withAlpha(argb: Int, alpha: Float): Int {
    val a = (alpha.coerceIn(0f, 1f) * 255f).roundToInt().coerceIn(0, 255)
    return (a shl 24) or (argb and 0xFFFFFF)
}

private fun Color.toArgbCompat(): Int = android.graphics.Color.argb(
    (alpha * 255f).roundToInt().coerceIn(0, 255),
    (red * 255f).roundToInt().coerceIn(0, 255),
    (green * 255f).roundToInt().coerceIn(0, 255),
    (blue * 255f).roundToInt().coerceIn(0, 255),
)
