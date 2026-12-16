package dev.folia.player.ui.player.lyric

import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.State
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.folia.domain.lyrics.ParsedLyricLine
import dev.folia.domain.lyrics.ParsedLyrics
import dev.folia.domain.lyrics.style.LyricViewport
import dev.folia.domain.model.AnimationIntensity
import dev.folia.domain.model.LyricStyleSettings
import dev.folia.domain.model.MonetVisuals
import dev.folia.domain.model.WordColor
import dev.folia.player.ui.player.lyrics.findLineIndex
import dev.folia.player.ui.theme.FoliaColors
import kotlin.math.max
import kotlin.math.min

/**
 * 群唱（上游 `cappella/`）。
 *
 * 歌词被编排成一条**确定性**的聊天流（`cappellaMessages.ts`）：
 *  - 首条是曲名消息，恒在右上（头像索引 8，`side: 'right'`，`cappellaMessages.ts:44-50`），
 *    字号用 `baseFontSize`、内边距用 inactive 档（`CappellaMessageRow.tsx:53-59`）；
 *  - 每行一条歌词，左右侧由 `sideSequence` 轮转，按 FNV-1a 以 `sideFlipChance` 翻面，
 *    每 `forceRightEveryLines` 行强制右侧并把序列游标复位（`cappellaMessages.ts:95-105,186-188`）；
 *  - 短句（去空白后 ≤12 字）有 `shortLineCarryChance` 的概率**沿用上一条的发送者**，
 *    侧别与头像都不变（`cappellaMessages.ts:96-99`）；
 *  - 间奏 `......` 在上游会换成表情图；本端没有表情图资源，等价于
 *    `showEmoMessages=false` 的分支，仍然渲染成普通气泡（`cappellaMessages.ts:52,142-151`）。
 *
 * 视口（`VisualizerCappella.tsx:173-174`）：容器 `items-start justify-center`，即**顶对齐**；
 * 内列 `max-w-4xl`（896）+ `gap-3`（12）。上游底部 `pb-36` 是给字幕层让位，
 * 本端由 [LyricStage] 的 `bottomPad` 承担，这里只按内容区高度取窗口。
 * 可见条数从最新往回累加估算高度，至少留 2 条、最多 20 条（`cappellaMessageLayout.ts:94-123`）。
 *
 * 气泡（`CappellaMessageRow.tsx:219-327` + `cappellaIntensity.ts`）：
 *  - 行宽上限 68%（≥640 宽）/78%，气泡宽度上限 `maxTextWidth + paddingX*2 + 2`；
 *  - 圆角 24，指向侧的下角收成 6（`rounded-3xl` + `rounded-br-md`/`rounded-bl-md`）；
 *  - active 字号 ×1.34、内边距 20×16、高 64、scale 1.12（以底边为原点，向上溢出）；
 *    非 active 字号 ×0.94、内边距 16×12、高 44；已唱 opacity 0.82、scale 0.92；
 *  - 右侧底色 `accent→primary 18%` @0.94、文字取背景色；左侧按头像索引在
 *    `secondary→accent (0.18+tone*0.62)` 之间取色；
 *  - 正文逐字淡入：每个字素的出现时刻来自词时间轴，淡入时长 = 该字素时长（≥40ms），
 *    默认 220ms（`cappellaReveal.ts:115-150`）。
 */
@Composable
internal fun CappellaLyrics(
    lyrics: ParsedLyrics?,
    clock: State<Long>,
    widthPx: Int,
    heightPx: Int,
    visuals: MonetVisuals,
    settings: LyricStyleSettings,
    intensity: AnimationIntensity,
    colors: FoliaColors,
    fontFamily: FontFamily,
    wordColors: List<WordColor> = emptyList(),
    title: String = "",
) {
    if (lyrics == null || lyrics.lines.isEmpty()) {
        LyricWaiting(colors, widthPx)
        return
    }
    val lines = lyrics.lines
    val index by remember(lines) { derivedStateOf { findLineIndex(lines, clock.value) } }
    if (widthPx <= 0 || heightPx <= 0) return

    val density = LocalDensity.current
    val measurer = rememberTextMeasurer(cacheSize = 96)
    val widthDp = widthPx / density.density
    val heightDp = heightPx / density.density
    val viewport = LyricViewport(widthDp, heightDp)

    val sequencing = remember(intensity) { cappellaSequencing(intensity) }
    val motion = remember(intensity) { cappellaMotion(intensity) }

    // `VisualizerCappella.tsx:88-91`：18 * lyricsFontScale 夹在 15..26；面板宽上限 896，
    // 气泡组占 68%（≥640）/78%，再扣掉头像 40 与间距 12 后的余量（源码写死 56）。
    // 群唱是气泡列表，字号本身不溢出，但横屏矮视口要显示更多条、竖屏窄列要压住换行高度，
    // 都会用到字号——按统一度量的 compact 收一档，下限放到 14 保住可读。
    val baseFont = (18f * visuals.fontScale * viewport.compact).coerceIn(14f, 26f)
    val maxPanelWidth = min(widthDp - 32f, 896f).coerceAtLeast(1f)
    val bubbleGroupRatio = if (widthDp >= 640f) 0.68f else 0.78f
    val maxTextWidth = max(96f, maxPanelWidth * bubbleGroupRatio - 56f)

    // —— 消息流（标题 + 每行一条）——
    val rows = remember(lines, title, sequencing) {
        buildCappellaRows(lines, title, sequencing)
    }

    val textStyleFor = { font: Float ->
        TextStyle(fontFamily = fontFamily, fontSize = font.sp, lineHeight = (font * 1.45f).sp)
    }

    // 可见窗口：从最新一条往回累加，`usableHeight = heightDp`（字幕的让位已由外层扣掉）。
    // 横屏矮视口只保底 1 条，避免两三条把 253dp 撑破；正常竖屏/平板仍保底 2 条。
    val minVisible = if (viewport.shortLandscape) 1 else 2
    val visible = remember(index, heightDp, baseFont, maxTextWidth, rows, motion, minVisible) {
        val usable = heightDp
        val picked = ArrayDeque<Int>()
        var acc = 0f
        for (i in rows.indices.reversed()) {
            val row = rows[i]
            if (row.lineIndex > index) continue
            val active = row.lineIndex == index && row.lineIndex >= 0
            val h = estimateCappellaHeight(
                row = row,
                isActive = active,
                motion = motion,
                measurer = measurer,
                style = textStyleFor(baseFont * if (active) motion.activeFontMultiplier else motion.inactiveFontMultiplier),
                maxTextWidth = maxTextWidth,
                density = density.density,
            )
            if (acc + h > usable && picked.size >= minVisible) break
            acc += h
            picked.addFirst(i)
            if (picked.size >= 20) break
        }
        picked.toList()
    }

    Box(
        modifier = Modifier.fillMaxSize().clipToBounds(),
        contentAlignment = Alignment.TopCenter,
    ) {
        Column(
            modifier = Modifier
                .widthIn(max = maxPanelWidth.dp)
                .fillMaxWidth()
                .padding(top = 8.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
            horizontalAlignment = Alignment.Start,
        ) {
            visible.forEach { i ->
                val row = rows.getOrNull(i) ?: return@forEach
                val isActive = row.lineIndex == index && row.lineIndex >= 0
                val isPassed = row.lineIndex >= 0 && row.lineIndex < index
                CappellaBubble(
                    row = row,
                    isActive = isActive,
                    isPassed = isPassed,
                    clock = clock,
                    colors = colors,
                    fontFamily = fontFamily,
                    baseFont = baseFont,
                    maxTextWidth = maxTextWidth,
                    motion = motion,
                )
            }
        }
    }
}

/** 聊天流里的一行：标题（`lineIndex = -1`）或某句歌词。 */
private data class CappellaRow(
    val lineIndex: Int,
    val text: String,
    val side: CappellaSide,
    val avatarIndex: Int,
    val startMs: Long,
    val endMs: Long,
    val line: ParsedLyricLine?,
)

private enum class CappellaSide { LEFT, RIGHT }

/**
 * `buildCappellaMessages` 的等价实现（不含表情图分支）。
 *
 * 光标规则照抄源码：强制右侧后 `sideSequenceCursor = 0`；沿用发送者时游标与左侧头像都不前进。
 */
private fun buildCappellaRows(
    lines: List<ParsedLyricLine>,
    title: String,
    sequencing: CappellaSequencing,
): List<CappellaRow> {
    val rows = ArrayList<CappellaRow>(lines.size + 1)
    if (title.isNotBlank()) {
        rows += CappellaRow(
            lineIndex = -1,
            text = title,
            side = CappellaSide.RIGHT,
            avatarIndex = 8,
            startMs = Long.MIN_VALUE,
            endMs = Long.MIN_VALUE,
            line = null,
        )
    }
    var sideCursor = 0
    var leftAvatarCursor = 0
    var lastSide: CappellaSide? = null
    var lastAvatar = 0

    lines.forEachIndexed { i, line ->
        val isShort = line.text.replace(Regex("\\s"), "").length <= 12
        val forceRight = (i + 1) % sequencing.forceRightEveryLines == 0
        val carry = !forceRight && isShort && lastSide != null &&
            seededUnit("carry", line.startMs, i) <= sequencing.shortLineCarryChance
        val base = sequencing.sideSequence[sideCursor % sequencing.sideSequence.size]
        val flip = !forceRight && seededUnit("flip", line.startMs, i) < sequencing.sideFlipChance
        val resolved = if (flip) base.inverse() else base

        val side: CappellaSide
        val avatar: Int
        when {
            forceRight -> { side = CappellaSide.RIGHT; avatar = 8 }
            carry -> { side = lastSide!!; avatar = lastAvatar }
            else -> {
                side = resolved
                avatar = if (resolved == CappellaSide.LEFT) leftAvatarCursor else 8
            }
        }
        rows += CappellaRow(
            lineIndex = i,
            text = line.text,
            side = side,
            avatarIndex = avatar,
            startMs = line.startMs,
            endMs = line.endMs,
            line = line,
        )
        when {
            forceRight -> { sideCursor = 0; lastSide = null; lastAvatar = 0 }
            !carry -> {
                if (side == CappellaSide.LEFT) leftAvatarCursor += 1
                sideCursor += 1
                lastSide = side
                lastAvatar = avatar
            }
            else -> { lastSide = side; lastAvatar = avatar }
        }
    }
    return rows
}

private fun CappellaSide.inverse(): CappellaSide =
    if (this == CappellaSide.LEFT) CappellaSide.RIGHT else CappellaSide.LEFT

/** FNV-1a（`cappellaMessages.ts:12-19`）。逐 UTF-16 码元异或、乘 16777619。 */
private fun fnv1a(input: String): UInt {
    var hash = 2166136261u
    input.forEach { ch ->
        hash = hash xor ch.code.toUInt()
        hash *= 16777619u
    }
    return hash
}

private fun seededUnit(vararg parts: Any): Double =
    fnv1a(parts.joinToString("|")).toDouble() / 4294967295.0

@Composable
private fun CappellaBubble(
    row: CappellaRow,
    isActive: Boolean,
    isPassed: Boolean,
    clock: State<Long>,
    colors: FoliaColors,
    fontFamily: FontFamily,
    baseFont: Float,
    maxTextWidth: Float,
    motion: CappellaMotion,
) {
    val isRight = row.side == CappellaSide.RIGHT
    val isTitle = row.lineIndex < 0
    val now = clock.value
    val fontSize = when {
        isActive -> baseFont * motion.activeFontMultiplier
        isTitle -> baseFont
        else -> baseFont * motion.inactiveFontMultiplier
    }
    val padX = if (isActive) motion.activePaddingX else motion.inactivePaddingX
    val padY = if (isActive) motion.activePaddingY else motion.inactivePaddingY
    val minHeight = if (isActive) motion.activeMinHeight else motion.inactiveMinHeight

    // `getBubbleColors`（`cappellaMessageLayout.ts:152-169`）
    val bg: Color = if (isRight) {
        lerpColor(colors.accent, colors.primary, 0.18f).copy(alpha = 0.94f)
    } else {
        val tone = (row.avatarIndex % 9) / 8f
        lerpColor(colors.secondary, colors.accent, 0.18f + tone * 0.62f)
    }
    val borderColor: Color = if (isRight) {
        lerpColor(colors.accent, colors.primary, 0.34f).copy(alpha = 0.3f)
    } else {
        val tone = (row.avatarIndex % 9) / 8f
        lerpColor(colors.secondary, colors.accent, min(0.18f + tone * 0.62f + 0.18f, 1f))
            .copy(alpha = 0.26f)
    }
    val textColor = if (isRight) colors.background else colors.primary

    // 圆角 24，指向侧下角 6（`rounded-3xl` + `rounded-br-md` / `rounded-bl-md`）。
    val bubbleShape = if (isRight) {
        RoundedCornerShape(24.dp, 24.dp, 6.dp, 24.dp)
    } else {
        RoundedCornerShape(24.dp, 24.dp, 24.dp, 6.dp)
    }

    // 进场：源码 `initial={{opacity:0, y:rowEnterY, scale:rowEnterScale}}`，0.32s ease-out，
    // 从行首开始算，这样任意一帧都能直接由时间求值（不依赖动画引擎状态）。
    val enter = if (isTitle) 1f else (((now - row.startMs) / motion.rowEnterDurationMs.toFloat())).coerceIn(0f, 1f)
    val enterEase = 1f - (1f - enter) * (1f - enter)
    val rowAlpha = if (isTitle) 1f else enterEase
    val rowOffset = if (isTitle) 0f else motion.rowEnterY * (1f - enterEase)
    val rowScale = if (isTitle) 1f else 1f + (motion.rowEnterScale - 1f) * (1f - enterEase)

    // 气泡本体的 scale：active 1.12 / passed 0.92 / 其它 1（`CappellaMessageRow.tsx:221-226`）。
    val bubbleTarget = when {
        isActive -> motion.activeScale
        isPassed -> motion.passedScale
        else -> 1f
    }
    val bubbleScale = 1f + (bubbleTarget - 1f) * enterEase
    val bubbleAlpha = if (isPassed) motion.passedOpacity else 1f
    // scale 以底边为原点向上溢出，用 paddingTop 把这部分补回去，避免压住上一条。
    val scaleOverflow = if (isActive && motion.activeScale > 1f) {
        (max(minHeight, fontSize * 1.45f + padY * 2f) * (motion.activeScale - 1f)).toInt().toFloat()
    } else {
        0f
    }

    val visibleText: AnnotatedString = if (isActive && row.line != null) {
        cappellaRevealText(row.line, now, textColor, fontSize)
    } else {
        AnnotatedString(row.text)
    }

    val timestamp = if (isTitle) null else formatCappellaTime(row.endMs)
    val showTimestamp = !isTitle && (isPassed || now >= row.endMs)

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .graphicsLayer {
                alpha = rowAlpha
                translationY = rowOffset.dp.toPx()
                scaleX = rowScale
                scaleY = rowScale
            },
        horizontalArrangement = if (isRight) Arrangement.End else Arrangement.Start,
        verticalAlignment = Alignment.Bottom,
    ) {
        if (!isRight) {
            CappellaAvatar(colors)
            Spacer(Modifier.width(12.dp))
        }
        Box(
            modifier = Modifier
                .padding(top = scaleOverflow.dp)
                .graphicsLayer {
                    transformOrigin = TransformOrigin(if (isRight) 1f else 0f, 1f)
                    scaleX = bubbleScale
                    scaleY = bubbleScale
                    alpha = bubbleAlpha
                },
        ) {
            CappellaBubbleBody(
                isRight = isRight,
                shape = bubbleShape,
                bg = bg,
                borderColor = borderColor,
                isActive = isActive,
                motion = motion,
                accent = colors.accent,
                maxWidth = maxTextWidth + padX * 2 + 2,
                padX = padX,
                padY = padY,
                minHeight = minHeight,
                timestamp = timestamp.takeIf { showTimestamp },
                timestampColor = colors.secondary,
                fontFamily = fontFamily,
                textAlign = if (isRight) TextAlign.End else TextAlign.Start,
            ) {
                Text(
                    text = visibleText,
                    color = textColor,
                    fontSize = fontSize.sp,
                    lineHeight = (fontSize * 1.45f).sp,
                    fontFamily = fontFamily,
                    textAlign = if (isRight) TextAlign.End else TextAlign.Start,
                )
            }
        }
        if (isRight) {
            Spacer(Modifier.width(12.dp))
            CappellaAvatar(colors)
        }
    }
}

/**
 * 气泡本体 + 外挂时间戳。
 *
 * 时间戳在源码里是气泡的绝对定位子元素：`bottom: 4`，横向 `calc(100% + 8px)`，
 * 也就是贴在气泡朝外那一侧的底角（`CappellaMessageRow.tsx:296-306`）。
 * 用自定义 Layout 贴着气泡外侧摆放，不参与行宽计算，和源码的 absolute 一致。
 */
@Composable
private fun CappellaBubbleBody(
    isRight: Boolean,
    shape: RoundedCornerShape,
    bg: Color,
    borderColor: Color,
    isActive: Boolean,
    motion: CappellaMotion,
    accent: Color,
    maxWidth: Float,
    padX: Float,
    padY: Float,
    minHeight: Float,
    timestamp: String?,
    timestampColor: Color,
    fontFamily: FontFamily,
    textAlign: TextAlign,
    content: @Composable () -> Unit,
) {
    Layout(
        content = {
            Box(
                modifier = Modifier
                    .widthIn(max = maxWidth.dp)
                    .shadow(
                        elevation = if (isActive) 18.dp else 0.dp,
                        shape = shape,
                        clip = false,
                        ambientColor = accent.copy(alpha = motion.activeShadowAlpha),
                        spotColor = accent.copy(alpha = motion.activeShadowAlpha),
                    )
                    .clip(shape)
                    .background(bg)
                    .border(1.dp, borderColor, shape)
                    .heightIn(min = minHeight.dp),
            ) {
                if (isActive) CappellaBubbleGlow(isRight, motion, shape)
                Box(Modifier.padding(horizontal = padX.dp, vertical = padY.dp)) {
                    content()
                }
            }
            if (timestamp != null) {
                Text(
                    text = timestamp,
                    color = timestampColor.copy(alpha = 0.62f),
                    fontSize = 11.sp,
                    fontFamily = fontFamily,
                    textAlign = textAlign,
                )
            }
        },
        modifier = Modifier,
    ) { measurables, constraints ->
        val bubble = measurables[0].measure(constraints)
        val stamp = measurables.getOrNull(1)?.measure(Constraints())
        val gapPx = 8.dp.roundToPx()
        val bottomPx = 4.dp.roundToPx()
        layout(bubble.width, bubble.height) {
            bubble.place(0, 0)
            if (stamp != null) {
                val x = if (isRight) -stamp.width - gapPx else bubble.width + gapPx
                stamp.place(x, bubble.height - stamp.height - bottomPx)
            }
        }
    }
}

/** 气泡内的高光扫过（`CappellaBubbleGlow`，`CappellaBubbleParts.tsx:160-185`）。 */
@Composable
private fun BoxScope.CappellaBubbleGlow(
    isRight: Boolean,
    motion: CappellaMotion,
    shape: RoundedCornerShape,
) {
    val transition = rememberInfiniteTransition(label = "cappella-glow")
    val progress by transition.animateFloat(
        initialValue = 0f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(
            animation = tween(
                durationMillis = (motion.glowDurationS * 1000).toInt(),
                easing = LinearEasing,
            ),
        ),
        label = "cappella-glow-pan",
    )
    val glowAlpha = if (isRight) motion.glowRightAlpha else motion.glowLeftAlpha
    Canvas(
        modifier = Modifier.matchParentSize().clip(shape),
    ) {
        val span = size.width * 2f
        val left = -span * 1.5f + (span * 2.5f) * progress
        drawRect(
            brush = Brush.linearGradient(
                0f to Color.Transparent,
                0.23f to Color.White.copy(alpha = glowAlpha),
                0.34f to Color.Transparent,
                0.66f to Color.Transparent,
                0.73f to Color.White.copy(alpha = glowAlpha),
                0.84f to Color.Transparent,
                1f to Color.Transparent,
                start = androidx.compose.ui.geometry.Offset(left, size.height),
                end = androidx.compose.ui.geometry.Offset(left + span, 0f),
            ),
            alpha = motion.glowOpacity,
        )
    }
}

@Composable
private fun CappellaAvatar(colors: FoliaColors) {
    // 本端无头像图集，走源码 `!avatarUrl` 的分支：secondary 底 + primary→accent 135° 渐变。
    Box(
        modifier = Modifier
            .size(40.dp)
            .clip(CircleShape)
            .background(colors.secondary)
            .background(
                Brush.linearGradient(
                    colors = listOf(colors.primary, colors.accent),
                    start = androidx.compose.ui.geometry.Offset.Zero,
                    end = androidx.compose.ui.geometry.Offset.Infinite,
                ),
            )
            .border(1.dp, Color.White.copy(alpha = 0.24f), CircleShape),
    )
}

private fun formatCappellaTime(ms: Long): String {
    val total = (ms.coerceAtLeast(0L) / 1000L)
    val minutes = total / 60
    val seconds = total % 60
    return "$minutes:${seconds.toString().padStart(2, '0')}"
}

/**
 * 当前行正文：每个字素按自己的出现时刻淡入（`cappellaReveal.ts` + `ActiveCappellaText`）。
 *
 * 未到时刻的字素直接不输出，正在淡入的字素给一个中间 alpha，
 * 这样不依赖动画引擎，任何一帧都能由 `now` 直接算出。
 */
private fun cappellaRevealText(
    line: ParsedLyricLine,
    nowMs: Long,
    color: Color,
    fontSize: Float,
): AnnotatedString {
    val chars = cappellaCodePoints(line.text)
    if (chars.isEmpty()) return AnnotatedString("")
    val reveal = cappellaRevealTimes(line, chars)
    val fade = cappellaFadeDurations(line, chars)
    return buildAnnotatedString {
        chars.forEachIndexed { i, ch ->
            val start = reveal.getOrElse(i) { Long.MAX_VALUE }
            if (nowMs < start) return@forEachIndexed
            val duration = fade.getOrElse(i) { 220L }.coerceAtLeast(1L)
            val alpha = ((nowMs - start).toFloat() / duration).coerceIn(0f, 1f)
            withStyle(SpanStyle(color = color.copy(alpha = alpha))) { append(ch) }
        }
    }
}

/** `Array.from(line.fullText)`：按码点切，不按字素簇（源码即如此）。 */
private fun cappellaCodePoints(text: String): List<String> {
    val out = ArrayList<String>(text.length)
    var i = 0
    while (i < text.length) {
        val cp = text.codePointAt(i)
        out += String(Character.toChars(cp))
        i += Character.charCount(cp)
    }
    return out
}

/**
 * 每个码点的出现时刻：把词时间按词内码点数均分；
 * 两个词之间的空隙（空格 / 粘连标点）跟着**后一个**词一起出现；
 * 词尾未覆盖到的字符挂在最后一个已解析时刻上（`cappellaReveal.ts:33-87`）。
 */
private fun cappellaRevealTimes(line: ParsedLyricLine, chars: List<String>): LongArray {
    val times = LongArray(chars.size) { Long.MAX_VALUE }
    if (line.words.isEmpty()) {
        val step = ((line.endMs - line.startMs).coerceAtLeast(1L)) / chars.size.coerceAtLeast(1)
        chars.indices.forEach { i -> times[i] = line.startMs + step * i }
        return times
    }
    var searchFrom = 0
    var prevEndChar = 0
    var lastResolved = line.startMs
    var hasResolved = false
    line.words.forEach { word ->
        val idx = line.text.indexOf(word.text, searchFrom)
        if (idx < 0) return@forEach
        val startChar = cappellaCodePoints(line.text.substring(0, idx)).size
        val endChar = cappellaCodePoints(line.text.substring(0, idx + word.text.length)).size
        var c = prevEndChar
        while (c < startChar && c < times.size) { times[c] = word.startMs; c++ }
        val count = (endChar - startChar).coerceAtLeast(1)
        val span = (word.endMs - word.startMs).coerceAtLeast(1L)
        for (k in 0 until count) {
            val target = startChar + k
            if (target >= times.size) break
            val t = word.startMs + span * k / count
            times[target] = t
            if (t > lastResolved) lastResolved = t
            hasResolved = true
        }
        searchFrom = idx + word.text.length
        prevEndChar = endChar
    }
    val trailing = if (hasResolved) lastResolved else line.endMs
    for (i in prevEndChar until times.size) times[i] = trailing
    // 兜底：仍有未解析的（词文本对不上）挂到行尾。
    for (i in times.indices) if (times[i] == Long.MAX_VALUE) times[i] = line.endMs
    return times
}

/** 每个码点的淡入时长 = 该字素在词里的时长，夹在 40ms..∞，默认 220ms。 */
private fun cappellaFadeDurations(line: ParsedLyricLine, chars: List<String>): LongArray {
    val out = LongArray(chars.size) { 220L }
    val reveal = cappellaRevealTimes(line, chars)
    for (i in chars.indices) {
        val next = reveal.getOrNull(i + 1) ?: line.endMs
        out[i] = max((next - reveal[i]).coerceAtLeast(40L).coerceAtMost(600L), 40L)
    }
    return out
}

private fun estimateCappellaHeight(
    row: CappellaRow,
    isActive: Boolean,
    motion: CappellaMotion,
    measurer: androidx.compose.ui.text.TextMeasurer,
    style: TextStyle,
    maxTextWidth: Float,
    density: Float,
): Float {
    val padY = if (isActive) motion.activePaddingY else motion.inactivePaddingY
    val minHeight = if (isActive) motion.activeMinHeight else motion.inactiveMinHeight
    if (row.text.isBlank()) return max(minHeight, 44f) + 12f
    val measured = measurer.measure(
        text = row.text,
        style = style,
        maxLines = 6,
        softWrap = true,
        constraints = Constraints(maxWidth = (maxTextWidth * density).toInt().coerceAtLeast(1)),
    )
    val textHeight = measured.size.height / density
    val rendered = max(textHeight + padY * 2f, minHeight)
    val overflow = if (isActive && motion.activeScale > 1f) {
        (rendered * (motion.activeScale - 1f)).toInt().toFloat()
    } else {
        0f
    }
    return rendered + overflow + 12f
}

private data class CappellaSequencing(
    val forceRightEveryLines: Int,
    val shortLineCarryChance: Double,
    val sideSequence: List<CappellaSide>,
    val sideFlipChance: Double,
)

private data class CappellaMotion(
    val rowEnterY: Float,
    val rowEnterScale: Float,
    val rowEnterDurationMs: Int,
    val activeScale: Float,
    val passedScale: Float,
    val passedOpacity: Float,
    val activeFontMultiplier: Float,
    val inactiveFontMultiplier: Float,
    val activePaddingX: Float,
    val activePaddingY: Float,
    val inactivePaddingX: Float,
    val inactivePaddingY: Float,
    val activeMinHeight: Float,
    val inactiveMinHeight: Float,
    val glowOpacity: Float,
    val glowDurationS: Float,
    val glowRightAlpha: Float,
    val glowLeftAlpha: Float,
    val activeShadowAlpha: Float,
)

/** `cappellaIntensity.ts`：三档只差参数，编排与动效结构一致。 */
private fun cappellaSequencing(intensity: AnimationIntensity): CappellaSequencing = when (intensity) {
    AnimationIntensity.CALM -> CappellaSequencing(
        forceRightEveryLines = 7,
        shortLineCarryChance = 0.92,
        sideSequence = listOf(CappellaSide.LEFT, CappellaSide.LEFT, CappellaSide.RIGHT, CappellaSide.LEFT, CappellaSide.RIGHT),
        sideFlipChance = 0.08,
    )
    AnimationIntensity.CHAOTIC -> CappellaSequencing(
        forceRightEveryLines = 3,
        shortLineCarryChance = 0.36,
        sideSequence = listOf(CappellaSide.LEFT, CappellaSide.RIGHT, CappellaSide.RIGHT, CappellaSide.LEFT, CappellaSide.RIGHT, CappellaSide.LEFT),
        sideFlipChance = 0.42,
    )
    AnimationIntensity.NORMAL -> CappellaSequencing(
        forceRightEveryLines = 5,
        shortLineCarryChance = 0.68,
        sideSequence = listOf(CappellaSide.LEFT, CappellaSide.RIGHT, CappellaSide.LEFT, CappellaSide.RIGHT, CappellaSide.RIGHT),
        sideFlipChance = 0.18,
    )
}

private fun cappellaMotion(intensity: AnimationIntensity): CappellaMotion = when (intensity) {
    AnimationIntensity.CALM -> CappellaMotion(
        rowEnterY = 14f, rowEnterScale = 0.992f, rowEnterDurationMs = 280,
        activeScale = 1.07f, passedScale = 0.96f, passedOpacity = 0.88f,
        activeFontMultiplier = 1.22f, inactiveFontMultiplier = 0.96f,
        activePaddingX = 18f, activePaddingY = 14f, inactivePaddingX = 16f, inactivePaddingY = 12f,
        activeMinHeight = 58f, inactiveMinHeight = 44f,
        glowOpacity = 0.26f, glowDurationS = 2.2f, glowRightAlpha = 0.26f, glowLeftAlpha = 0.14f,
        activeShadowAlpha = 0.24f,
    )
    AnimationIntensity.CHAOTIC -> CappellaMotion(
        rowEnterY = 30f, rowEnterScale = 0.968f, rowEnterDurationMs = 380,
        activeScale = 1.18f, passedScale = 0.88f, passedOpacity = 0.76f,
        activeFontMultiplier = 1.4f, inactiveFontMultiplier = 0.92f,
        activePaddingX = 22f, activePaddingY = 17f, inactivePaddingX = 15f, inactivePaddingY = 11f,
        activeMinHeight = 68f, inactiveMinHeight = 42f,
        glowOpacity = 0.52f, glowDurationS = 1.35f, glowRightAlpha = 0.42f, glowLeftAlpha = 0.24f,
        activeShadowAlpha = 0.42f,
    )
    AnimationIntensity.NORMAL -> CappellaMotion(
        rowEnterY = 22f, rowEnterScale = 0.98f, rowEnterDurationMs = 320,
        activeScale = 1.12f, passedScale = 0.92f, passedOpacity = 0.82f,
        activeFontMultiplier = 1.34f, inactiveFontMultiplier = 0.94f,
        activePaddingX = 20f, activePaddingY = 16f, inactivePaddingX = 16f, inactivePaddingY = 12f,
        activeMinHeight = 64f, inactiveMinHeight = 44f,
        glowOpacity = 0.4f, glowDurationS = 1.8f, glowRightAlpha = 0.34f, glowLeftAlpha = 0.18f,
        activeShadowAlpha = 0.34f,
    )
}
