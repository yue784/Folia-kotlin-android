package dev.folia.player.ui.player.lyric

import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.LinearOutSlowInEasing
import androidx.compose.animation.core.animateDpAsState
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
import androidx.compose.foundation.layout.offset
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
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.platform.LocalContext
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
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.folia.domain.lyrics.ParsedLyricLine
import dev.folia.domain.lyrics.ParsedLyrics
import dev.folia.domain.lyrics.cappella.CappellaAvatarSource
import dev.folia.domain.lyrics.cappella.CappellaMath
import dev.folia.domain.lyrics.cappella.CappellaPackImage
import dev.folia.domain.lyrics.cappella.CappellaTuning
import dev.folia.domain.lyrics.style.LyricViewport
import dev.folia.domain.lyrics.style.WordColoring
import dev.folia.domain.model.AnimationIntensity
import dev.folia.domain.model.LyricStyleSettings
import dev.folia.domain.model.MonetVisuals
import dev.folia.domain.model.WordColor
import dev.folia.player.ui.player.lyric.cappella.CappellaBuiltinAssets
import dev.folia.player.ui.player.lyric.cappella.CappellaImageRef
import dev.folia.player.ui.player.lyric.cappella.CappellaImageStore
import dev.folia.player.ui.player.lyric.cappella.rememberCappellaImage
import dev.folia.player.ui.player.lyrics.findLineIndex
import dev.folia.player.ui.theme.FoliaColors
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

/**
 * 群唱（上游 `cappella/`）。
 *
 * 歌词被编排成一条**确定性**的聊天流（`cappellaMessages.ts`）：
 *  - 首条是曲名消息，恒在右上（头像索引 8，`side: 'right'`）；
 *  - 每行一条歌词，左右侧由 `sideSequence` 轮转，按 FNV-1a 以 `sideFlipChance` 翻面，
 *    每 `forceRightEveryLines` 行强制右侧并把序列游标复位；
 *  - 短句（去空白后 ≤12 字）有 `shortLineCarryChance` 的概率沿用上一条的发送者；
 *  - 间奏 `......` 在开启表情消息时换成表情图；普通行尾按概率追加「表情回应」
 *    （`randomEmoChance` / `minLinesBetweenRandomEmos` / `maxRandomEmoRatio`），
 *    同一首歌每次渲染结果一致；
 *  - 头像来源：封面 3×3 网格裁切（默认）/ 内置头像图集 / 主题渐变 / 自定义头像包；
 *    表情包同理支持内置 9 张与自定义导入。
 *
 * 逐字出现：每个字符按词时间轴算出出现时刻（`cappellaReveal.ts`），只渲染已出现的
 * 前缀字符并按淡入时长算透明度（`ActiveCappellaText`），不再整句占位透明。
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
    coverImage: ImageBitmap? = null,
    coverUrl: String? = null,
    songKey: String = "",
    tuning: CappellaTuning = CappellaTuning.DEFAULT,
) {
    if (lyrics == null || lyrics.lines.isEmpty()) {
        LyricWaiting(colors, widthPx)
        return
    }
    val lines = lyrics.lines
    if (widthPx <= 0 || heightPx <= 0) return

    val density = LocalDensity.current
    val context = LocalContext.current
    val measurer = rememberTextMeasurer(cacheSize = 96)
    val widthDp = widthPx / density.density
    val heightDp = heightPx / density.density
    val viewport = LyricViewport(widthDp, heightDp)

    val sequencing = remember(intensity) { cappellaSequencing(intensity) }
    val motion = remember(intensity) { cappellaMotion(intensity) }

    // `VisualizerCappella.tsx`：18 * lyricsFontScale 夹在 15..26；面板宽上限 896，
    // 气泡组占 68%（≥640）/78%，再扣掉头像 40 与间距 12 后的余量（源码写死 56）。
    val baseFont = (18f * visuals.fontScale * viewport.compact).coerceIn(14f, 26f)
    val maxPanelWidth = min(widthDp - 32f, 896f).coerceAtLeast(1f)
    val bubbleGroupRatio = if (widthDp >= 640f) 0.68f else 0.78f
    val maxTextWidth = max(96f, maxPanelWidth * bubbleGroupRatio - 56f)

    val resolvedTuning = remember(tuning) { tuning.resolved() }
    val builtinAvatars = remember {
        CappellaBuiltinAssets.avatars(context.applicationContext)
    }
    val builtinEmojis = remember {
        CappellaBuiltinAssets.emojis(context.applicationContext)
    }
    val emoPool = remember(resolvedTuning.emojiPackSource, resolvedTuning.customEmojiImages, builtinEmojis) {
        if (resolvedTuning.emojiPackSource == CappellaTuning.EMOJI_SOURCE_CUSTOM &&
            resolvedTuning.customEmojiImages.isNotEmpty()
        ) {
            resolvedTuning.customEmojiImages
        } else {
            builtinEmojis
        }
    }
    val avatarSeed = songKey.takeIf { it.isNotBlank() } ?: title.ifBlank { "cappella" }
    val hasCover = coverImage != null || !coverUrl.isNullOrBlank()
    val renderContext = remember(resolvedTuning, avatarSeed, coverImage, hasCover, builtinAvatars, emoPool) {
        CappellaRenderContext(
            tuning = resolvedTuning,
            avatarSeed = avatarSeed,
            coverImage = coverImage,
            hasCover = hasCover,
            builtinAvatars = builtinAvatars,
            emoPool = emoPool,
        )
    }

    // —— 消息流（标题 + 歌词 / 间奏表情 / 随机回应表情）——
    val rows = remember(lines, title, sequencing, resolvedTuning.showEmoMessages, emoPool.size) {
        buildCappellaRows(
            lines = lines,
            title = title,
            sequencing = sequencing,
            showEmoMessages = resolvedTuning.showEmoMessages,
            emoPoolSize = emoPool.size,
        )
    }

    val textStyleFor = { font: Float ->
        TextStyle(fontFamily = fontFamily, fontSize = font.sp, lineHeight = (font * 1.45f).sp)
    }

    // 消息流状态：当前行下标 + 表情出现 / 激活位图。
    // derivedStateOf 每帧算（无分配），但结果只在换行或表情出现/激活/结束时变化，父列表不会逐帧重组。
    val flow by remember(rows, lines) {
        derivedStateOf {
            val now = clock.value
            var appeared = 0L
            var active = 0L
            var mul = 1L
            for (row in rows) {
                if (row.kind == CappellaKind.EMO) {
                    if (now >= row.activationStartMs) appeared = appeared or mul
                    if (now >= row.activationStartMs && now < row.activationEndMs) active = active or mul
                    mul = mul shl 1
                }
            }
            CappellaFlow(findLineIndex(lines, now), appeared, active)
        }
    }
    val index = flow.lineIndex
    val emoOrdinalOfRow = remember(rows) {
        val out = IntArray(rows.size) { -1 }
        var n = 0
        for (i in rows.indices) if (rows[i].kind == CappellaKind.EMO) out[i] = n++
        out
    }

    // 候选消息：标题恒在；emo 在激活时刻后出现；歌词行过行首后出现。
    val candidateIndices = remember(rows, flow.lineIndex, flow.emoAppearedKey) {
        rows.mapIndexedNotNull { i, row ->
            val visible = when (row.kind) {
                CappellaKind.TITLE -> true
                CappellaKind.EMO -> ((flow.emoAppearedKey ushr emoOrdinalOfRow[i]) and 1L) != 0L
                CappellaKind.LYRIC -> row.lineIndex <= flow.lineIndex
            }
            if (visible) i else null
        }
    }

    // 可见窗口：从最新一条往回累加估算高度，至少留 2 条（矮横屏 1 条）、最多 20 条。
    // 只依赖换行 / 表情状态变化时重算，不再在组合阶段读时钟。
    // 高度测量缓存：换行时只有新旧活动行状态改变，其余行文本与测量参数都没变，
    // 旧实现每次换行把候选行全部重新 measure，首帧负担压在过渡那一帧上。
    val heightCache = remember(rows, baseFont, maxTextWidth, motion, density, fontFamily) {
        HashMap<Long, Float>()
    }
    val minVisible = if (viewport.shortLandscape) 1 else 2
    val visible = remember(
        candidateIndices, heightDp, baseFont, maxTextWidth, rows, motion, minVisible,
        flow.lineIndex, flow.emoActiveKey, heightCache,
    ) {
        val lineIndex = flow.lineIndex
        // 底部留出进场下移（rowEnterY）与 Column 顶部 8dp 内边距的余量，
        // 对应上游 usableHeight = viewportHeight - 240 比容器实际可用高度多减出的预留空间。
        val usable = max(200f, heightDp - 8f - motion.rowEnterY)
        val picked = ArrayDeque<Int>()
        var acc = 0f
        for (i in candidateIndices.asReversed()) {
            val row = rows[i]
            val active = when (row.kind) {
                CappellaKind.TITLE -> false
                CappellaKind.LYRIC -> row.lineIndex == lineIndex
                CappellaKind.EMO -> ((flow.emoActiveKey ushr emoOrdinalOfRow[i]) and 1L) != 0L
            }
            val cacheKey = (i.toLong() shl 1) or (if (active) 1L else 0L)
            val h = heightCache[cacheKey] ?: estimateCappellaHeight(
                row = row,
                isActive = active,
                motion = motion,
                measurer = measurer,
                style = textStyleFor(
                    when {
                        row.kind == CappellaKind.TITLE -> baseFont
                        active -> baseFont * motion.activeFontMultiplier
                        else -> baseFont * motion.inactiveFontMultiplier
                    },
                ),
                maxTextWidth = maxTextWidth,
                density = density.density,
            ).also { heightCache[cacheKey] = it }
            if (acc + h > usable && picked.size >= minVisible) break
            acc += h
            picked.addFirst(i)
            if (picked.size >= 20) break
        }
        picked.toList()
    }

    Box(
        // 上游容器是 `overflow-visible`，底部安全区已由 LyricStage 的 bottomPad 让出；
        // 这里再做 clipToBounds 会把刚进场、尚未回到位的新句从中间腰斩。
        modifier = Modifier.fillMaxSize(),
        contentAlignment = Alignment.TopCenter,
    ) {
        // 自定义纵向排布而不是 Column：Column 会把「剩余高度」当约束传给下一行，
        // 列总高一贴近画布高度，正在唱的那句就会被压矮，气泡自身的 clip(shape)
        // 把文字腰斩成平口（上游 flex 容器 overflow-visible，子项从不收缩）。
        // 行高一律用无界高度测量，彻底杜绝压缩。
        Layout(
            content = {
                visible.forEach { i ->
                    val row = rows.getOrNull(i) ?: return@forEach
                    // 可见窗口在换行时会从头裁掉一条、尾部追加一条；没有 key 会按下标复用
                    // 节点，把整列气泡的 row 参数整体错位替换，导致所有行重组/重排。
                    androidx.compose.runtime.key(i) {
                    if (row.kind == CappellaKind.EMO) {
                        CappellaEmoRow(
                            row = row,
                            clock = clock,
                            colors = colors,
                            fontFamily = fontFamily,
                            motion = motion,
                            renderContext = renderContext,
                        )
                    } else {
                        CappellaBubbleRow(
                            row = row,
                            currentLineIndex = index,
                            clock = clock,
                            colors = colors,
                            fontFamily = fontFamily,
                            wordColors = wordColors,
                            keywordColoring = visuals.keywordColoringEnabled,
                            baseFont = baseFont,
                            maxTextWidth = maxTextWidth,
                            motion = motion,
                            renderContext = renderContext,
                        )
                    }
                    }
                }
            },
            modifier = Modifier
                .widthIn(max = maxPanelWidth.dp)
                .fillMaxWidth(),
        ) { measurables, constraints ->
            val gapPx = 12.dp.roundToPx()
            val topPx = 8.dp.roundToPx()
            val placeables = measurables.map { m ->
                m.measure(Constraints(maxWidth = constraints.maxWidth))
            }
            val total = placeables.fold(topPx) { acc, p -> acc + p.height } +
                gapPx * (placeables.size - 1).coerceAtLeast(0)
            layout(constraints.maxWidth, total.coerceAtMost(constraints.maxHeight)) {
                var y = topPx
                for (p in placeables) {
                    p.place(0, y)
                    y += p.height + gapPx
                }
            }
        }
    }
}

private enum class CappellaKind { TITLE, LYRIC, EMO }

/** 消息流只随这三样变化：当前行、哪些表情已出现、哪些表情正在激活窗口内。 */
private data class CappellaFlow(
    val lineIndex: Int,
    val emoAppearedKey: Long,
    val emoActiveKey: Long,
)

private data class CappellaBubblePhase(
    val isActive: Boolean,
    val isPassed: Boolean,
    val showTimestamp: Boolean,
)

private data class CappellaEmoPhase(
    val isActive: Boolean,
    val isPassed: Boolean,
)

private enum class CappellaSide { LEFT, RIGHT }

/** 聊天流里的一条消息：标题、某句歌词、或表情（间奏 / 随机回应）。 */
private data class CappellaRow(
    val key: Int,
    val kind: CappellaKind,
    /** 标题为 -1；歌词与表情为对应歌词行下标。 */
    val lineIndex: Int,
    val text: String,
    val side: CappellaSide,
    val avatarIndex: Int,
    val startMs: Long,
    val endMs: Long,
    val line: ParsedLyricLine?,
    val emoPoolIndex: Int = -1,
    val activationStartMs: Long = Long.MIN_VALUE,
    val activationEndMs: Long = Long.MAX_VALUE,
)

private data class CappellaRenderContext(
    val tuning: CappellaTuning,
    val avatarSeed: String,
    val coverImage: ImageBitmap?,
    val hasCover: Boolean,
    val builtinAvatars: List<CappellaPackImage>,
    val emoPool: List<CappellaPackImage>,
)

/**
 * `buildCappellaMessages` 的等价实现。
 *
 * 光标规则照抄源码：强制右侧后 `sideSequenceCursor = 0`；沿用发送者时游标与左侧头像都不前进。
 */
private fun buildCappellaRows(
    lines: List<ParsedLyricLine>,
    title: String,
    sequencing: CappellaSequencing,
    showEmoMessages: Boolean,
    emoPoolSize: Int,
): List<CappellaRow> {
    val showEmo = showEmoMessages && emoPoolSize > 0
    val rows = ArrayList<CappellaRow>(lines.size * 2 + 1)
    if (title.isNotBlank()) {
        rows += CappellaRow(
            key = 0,
            kind = CappellaKind.TITLE,
            lineIndex = -1,
            text = title,
            side = CappellaSide.RIGHT,
            avatarIndex = CappellaMath.RIGHT_AVATAR_INDEX,
            startMs = Long.MIN_VALUE,
            endMs = Long.MIN_VALUE,
            line = null,
        )
    }
    if (lines.isEmpty()) {
        if (showEmo) {
            val emoIndex = CappellaMath.pickStableEmoIndex(
                emoPoolSize,
                "no-lyrics",
                title,
                sequencing.forceRightEveryLines,
            )
            if (emoIndex >= 0) {
                rows += CappellaRow(
                    key = rows.size,
                    kind = CappellaKind.EMO,
                    lineIndex = 0,
                    text = CappellaMath.INTERLUDE_TEXT,
                    side = CappellaSide.RIGHT,
                    avatarIndex = CappellaMath.RIGHT_AVATAR_INDEX,
                    startMs = 0L,
                    endMs = 0L,
                    line = null,
                    emoPoolIndex = emoIndex,
                    activationStartMs = 0L,
                    activationEndMs = 999_999L,
                )
            }
        }
        return rows
    }

    var sideCursor = 0
    var leftAvatarCursor = 0
    var lastSide: CappellaSide? = null
    var lastAvatar = 0
    var randomEmoCount = 0
    var messagesSinceRandomEmo = Int.MAX_VALUE / 2
    val randomEmoCap = (lines.size * sequencing.maxRandomEmoRatio).toInt()

    lines.forEachIndexed { i, line ->
        val nextLine = lines.getOrNull(i + 1)
        val compactChars = line.text.replace(Regex("\\s"), "")
        val isShort = compactChars.codePointCount(0, compactChars.length) <= CappellaMath.SHORT_LINE_CHAR_LIMIT
        val forceRight = (i + 1) % sequencing.forceRightEveryLines == 0
        val carry = !forceRight && isShort && lastSide != null &&
            CappellaMath.seededUnit("carry", line.startMs, i) <= sequencing.shortLineCarryChance
        val base = sequencing.sideSequence[sideCursor % sequencing.sideSequence.size]
        val flip = !forceRight && CappellaMath.seededUnit("flip", line.startMs, i) < sequencing.sideFlipChance
        val resolved = if (flip) base.inverse() else base

        val side: CappellaSide
        val avatar: Int
        when {
            forceRight -> {
                side = CappellaSide.RIGHT
                avatar = CappellaMath.RIGHT_AVATAR_INDEX
            }
            carry -> {
                side = lastSide!!
                avatar = lastAvatar
            }
            else -> {
                side = resolved
                avatar = if (resolved == CappellaSide.LEFT) leftAvatarCursor else CappellaMath.RIGHT_AVATAR_INDEX
            }
        }

        val isInterlude = line.text == CappellaMath.INTERLUDE_TEXT
        val interludeEmo = if (isInterlude && showEmo) {
            CappellaMath.pickStableEmoIndex(emoPoolSize, "interlude", line.startMs, i)
        } else {
            -1
        }
        val renderEnd = cappellaLineRenderEndMs(line)
        val effectiveRenderEnd = min(renderEnd, nextLine?.startMs ?: Long.MAX_VALUE)
        if (isInterlude && interludeEmo >= 0) {
            rows += CappellaRow(
                key = rows.size,
                kind = CappellaKind.EMO,
                lineIndex = i,
                text = line.text,
                side = side,
                avatarIndex = avatar,
                startMs = line.startMs,
                endMs = line.endMs,
                line = line,
                emoPoolIndex = interludeEmo,
                activationStartMs = line.startMs,
                activationEndMs = max(line.startMs + 120L, effectiveRenderEnd),
            )
        } else {
            rows += CappellaRow(
                key = rows.size,
                kind = CappellaKind.LYRIC,
                lineIndex = i,
                text = line.text,
                side = side,
                avatarIndex = avatar,
                startMs = line.startMs,
                endMs = line.endMs,
                line = line,
            )
        }
        messagesSinceRandomEmo = (messagesSinceRandomEmo + 1).coerceAtMost(Int.MAX_VALUE / 2)

        val rawDuration = (line.endMs - line.startMs).coerceAtLeast(0L)
        val canAppendRandomEmo = !isInterlude &&
            showEmo &&
            sequencing.randomEmoChance > 0.0 &&
            randomEmoCount < randomEmoCap &&
            messagesSinceRandomEmo >= sequencing.minLinesBetweenRandomEmos &&
            rawDuration >= 180L
        if (canAppendRandomEmo) {
            val score = CappellaMath.seededUnit(
                "random-emo",
                line.startMs,
                line.endMs,
                i,
                sequencing.randomEmoChance,
            )
            if (score < sequencing.randomEmoChance) {
                val sideKey = if (side == CappellaSide.RIGHT) "right" else "left"
                val reactionImage = CappellaMath.pickStableEmoIndex(
                    emoPoolSize,
                    "reaction",
                    line.startMs,
                    line.endMs,
                    i,
                    sideKey,
                )
                if (reactionImage >= 0) {
                    rows += CappellaRow(
                        key = rows.size,
                        kind = CappellaKind.EMO,
                        lineIndex = i,
                        text = line.text,
                        side = side,
                        avatarIndex = avatar,
                        startMs = line.startMs,
                        endMs = line.endMs,
                        line = line,
                        emoPoolIndex = reactionImage,
                        activationStartMs = line.endMs,
                        activationEndMs = max(line.endMs + 80L, effectiveRenderEnd),
                    )
                    randomEmoCount += 1
                    messagesSinceRandomEmo = 0
                }
            }
        }

        when {
            forceRight -> {
                sideCursor = 0
                lastSide = null
                lastAvatar = 0
            }
            !carry -> {
                if (side == CappellaSide.LEFT) leftAvatarCursor += 1
                sideCursor += 1
                lastSide = side
                lastAvatar = avatar
            }
            else -> {
                lastSide = side
                lastAvatar = avatar
            }
        }
    }
    return rows
}

private fun CappellaSide.inverse(): CappellaSide =
    if (this == CappellaSide.LEFT) CappellaSide.RIGHT else CappellaSide.LEFT

/**
 * `getLineRenderEndTime`（`renderHints.ts`）：行末之后还能保留多久。
 * 时长阈值：<100ms micro（无转场）、<180ms short（快速）、其余 normal。
 */
private fun cappellaLineRenderEndMs(line: ParsedLyricLine): Long {
    val raw = (line.endMs - line.startMs).coerceAtLeast(0L)
    if (raw < 100L) return max(line.endMs, line.startMs + 67L)
    val short = raw < 180L
    val hold = if (short) 30L else 60L
    val enter = if (short) {
        (raw * 0.45).toLong().coerceIn(45L, 60L)
    } else {
        (max(raw, 120L) * 0.34).toLong().coerceIn(220L, 420L)
    }
    val exit = if (short) {
        (raw * 0.22).toLong().coerceIn(30L, 40L)
    } else {
        (max(raw, 120L) * 0.18).toLong().coerceIn(180L, 320L)
    }
    val lastWordEnd = line.words.lastOrNull()?.endMs ?: line.endMs
    val linePassStart = max(lastWordEnd, line.startMs) + hold
    val exitStart = if (short) {
        maxOf(line.startMs + enter + 10L, linePassStart, line.endMs - exit)
    } else {
        maxOf(linePassStart, line.endMs - exit)
    }
    return max(line.endMs, exitStart + exit)
}

private fun isCappellaRowActive(row: CappellaRow, now: Long, currentLineIndex: Int): Boolean =
    when (row.kind) {
        CappellaKind.EMO -> now >= row.activationStartMs && now < row.activationEndMs
        CappellaKind.LYRIC -> row.lineIndex == currentLineIndex && row.lineIndex >= 0
        CappellaKind.TITLE -> false
    }

private fun isCappellaRowPassed(row: CappellaRow, now: Long, currentLineIndex: Int): Boolean =
    when (row.kind) {
        CappellaKind.EMO -> now >= row.activationEndMs
        CappellaKind.LYRIC -> row.lineIndex >= 0 && row.lineIndex < currentLineIndex
        CappellaKind.TITLE -> false
    }

@Composable
private fun CappellaBubbleRow(
    row: CappellaRow,
    currentLineIndex: Int,
    clock: State<Long>,
    colors: FoliaColors,
    fontFamily: FontFamily,
    wordColors: List<WordColor>,
    keywordColoring: Boolean,
    baseFont: Float,
    maxTextWidth: Float,
    motion: CappellaMotion,
    renderContext: CappellaRenderContext,
) {
    // 激活 / 唱过 / 显示时间都只在行切换等阈值处变化：放在 derivedStateOf 里，
    // 时钟每帧推进不会让整条气泡重组（旧实现在组合阶段读 now，所有可见行逐帧重组）。
    val phase by remember(row, currentLineIndex) {
        derivedStateOf {
            val now = clock.value
            val active = isCappellaRowActive(row, now, currentLineIndex)
            val passed = isCappellaRowPassed(row, now, currentLineIndex)
            CappellaBubblePhase(
                isActive = active,
                isPassed = passed,
                showTimestamp = row.kind != CappellaKind.TITLE && (passed || now >= row.endMs),
            )
        }
    }
    val isActive = phase.isActive
    val isPassed = phase.isPassed
    val isRight = row.side == CappellaSide.RIGHT
    val isTitle = row.kind == CappellaKind.TITLE
    val fontSize = when {
        isActive -> baseFont * motion.activeFontMultiplier
        isTitle -> baseFont
        else -> baseFont * motion.inactiveFontMultiplier
    }
    val padX = if (isActive) motion.activePaddingX else motion.inactivePaddingX
    val padY = if (isActive) motion.activePaddingY else motion.inactivePaddingY
    val minHeight = if (isActive) motion.activeMinHeight else motion.inactiveMinHeight
    val localDensity = LocalDensity.current

    // `getBubbleColors`（`cappellaMessageLayout.ts`）
    val tone = (row.avatarIndex % 9) / 8f
    val bg: Color = if (isRight) {
        lerpColor(colors.accent, colors.primary, 0.18f).copy(alpha = 0.94f)
    } else {
        lerpColor(colors.secondary, colors.accent, 0.18f + tone * 0.62f)
    }
    val borderColor: Color = if (isRight) {
        lerpColor(colors.accent, colors.primary, 0.34f).copy(alpha = 0.3f)
    } else {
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

    // 进场（opacity / y / scale）逐帧变化，但只写图层属性：在 graphicsLayer 里读时钟。
    // 气泡本体的 scale：active 1.12 / passed 0.92 / 其它 1。
    // scale 以底边为原点向上溢出，用 paddingTop 把这部分补回去，避免压住上一条。
    val scaleOverflow = if (isActive && motion.activeScale > 1f) {
        (max(minHeight, fontSize * 1.45f + padY * 2f) * (motion.activeScale - 1f)).toInt().toFloat()
    } else {
        0f
    }

    val line = row.line
    val revealPlan = remember(line) { line?.let { cappellaRevealPlan(it) } }
    val timestamp = if (isTitle) null else formatCappellaTime(row.endMs)
    val showTimestamp = phase.showTimestamp

    Row(
        modifier = Modifier
            .fillMaxWidth()
            // 进场 y 位移走布局偏移而非 graphicsLayer.translationY：后者会被行自身的
            // 绘制层边界裁掉，导致刚出现的新句只剩顶部一条边缘。
            .offset {
                if (isTitle) {
                    IntOffset.Zero
                } else {
                    val enter = (((clock.value - row.startMs) / motion.rowEnterDurationMs.toFloat()))
                        .coerceIn(0f, 1f)
                    val ease = 1f - (1f - enter) * (1f - enter)
                    IntOffset(0, (motion.rowEnterY * (1f - ease) * localDensity.density).roundToInt())
                }
            }
            .graphicsLayer {
                if (isTitle) {
                    alpha = 1f
                    scaleX = 1f
                    scaleY = 1f
                } else {
                    val enter = (((clock.value - row.startMs) / motion.rowEnterDurationMs.toFloat()))
                        .coerceIn(0f, 1f)
                    val ease = 1f - (1f - enter) * (1f - enter)
                    alpha = ease
                    val s = 1f + (motion.rowEnterScale - 1f) * (1f - ease)
                    scaleX = s
                    scaleY = s
                }
            },
        horizontalArrangement = if (isRight) Arrangement.End else Arrangement.Start,
        verticalAlignment = Alignment.Bottom,
    ) {
        if (!isRight) {
            CappellaAvatar(row, renderContext, colors)
            Spacer(Modifier.width(12.dp))
        }
        Box(
            modifier = Modifier
                .padding(top = scaleOverflow.dp)
                .graphicsLayer {
                    val enter = if (isTitle) {
                        1f
                    } else {
                        (((clock.value - row.startMs) / motion.rowEnterDurationMs.toFloat()))
                            .coerceIn(0f, 1f)
                    }
                    val ease = 1f - (1f - enter) * (1f - enter)
                    val target = when {
                        isActive -> motion.activeScale
                        isPassed -> motion.passedScale
                        else -> 1f
                    }
                    val scale = 1f + (target - 1f) * ease
                    transformOrigin = TransformOrigin(if (isRight) 1f else 0f, 1f)
                    scaleX = scale
                    scaleY = scale
                    alpha = if (isPassed) motion.passedOpacity else 1f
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
                minWidth = if (isActive) 72f else 0f,
                padX = padX,
                padY = padY,
                minHeight = minHeight,
                timestamp = timestamp.takeIf { showTimestamp },
                timestampColor = colors.secondary,
                fontFamily = fontFamily,
                textAlign = if (isRight) TextAlign.End else TextAlign.Start,
            ) {
                if (isActive && revealPlan != null) {
                    // 只有正在唱的这一条需要随卡拉OK 进度更新文本；时钟读取收进叶子节点，
                    // 逐帧重组只影响这一个 Text，不会让整条气泡（阴影/边框/头像/图层）跟着重组。
                    CappellaActiveText(
                        plan = revealPlan,
                        clock = clock,
                        textColor = textColor,
                        wordColors = wordColors,
                        keywordColoring = keywordColoring,
                        fontSize = fontSize,
                        fontFamily = fontFamily,
                        textAlign = if (isRight) TextAlign.End else TextAlign.Start,
                    )
                } else {
                    Text(
                        text = wordColoredLine(
                            text = row.text,
                            baseColor = textColor,
                            wordColors = wordColors,
                            enabled = keywordColoring,
                        ),
                        color = textColor,
                        fontSize = fontSize.sp,
                        lineHeight = (fontSize * 1.45f).sp,
                        fontFamily = fontFamily,
                        textAlign = if (isRight) TextAlign.End else TextAlign.Start,
                    )
                }
            }
        }
        if (isRight) {
            Spacer(Modifier.width(12.dp))
            CappellaAvatar(row, renderContext, colors)
        }
    }
}

@Composable
private fun CappellaEmoRow(
    row: CappellaRow,
    clock: State<Long>,
    colors: FoliaColors,
    fontFamily: FontFamily,
    motion: CappellaMotion,
    renderContext: CappellaRenderContext,
) {
    val phase by remember(row) {
        derivedStateOf {
            val now = clock.value
            CappellaEmoPhase(
                isActive = now >= row.activationStartMs && now < row.activationEndMs,
                isPassed = now >= row.activationEndMs,
            )
        }
    }
    val isRight = row.side == CappellaSide.RIGHT
    val isActive = phase.isActive
    val isPassed = phase.isPassed
    val localDensity = LocalDensity.current

    val targetSize = if (isActive) motion.emoActiveSize else motion.emoInactiveSize
    val animatedSize by animateDpAsState(
        targetValue = targetSize.dp,
        animationSpec = tween(
            durationMillis = motion.emoSizeTransitionMs,
            easing = LinearOutSlowInEasing,
        ),
        label = "cappella-emo-size",
    )
    val scaleTarget = when {
        isActive -> motion.activeScale
        isPassed -> motion.passedScale
        else -> 1f
    }
    val innerAlpha = if (isPassed) motion.passedOpacity else 1f
    val scaleOverflow = if (isActive && motion.activeScale > 1f) {
        (targetSize * (motion.activeScale - 1f)).toInt().toFloat()
    } else {
        0f
    }

    val poolImage = renderContext.emoPool.getOrNull(row.emoPoolIndex)
    val emoRef = remember(poolImage) { poolImage?.let { cappellaEmoRef(it) } }
    val emoBitmap = rememberCappellaImage(emoRef, 512)
    val timestampVisible = isPassed
    val timestamp = formatCappellaTime(row.endMs)

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(top = 48.dp)
            .offset {
                val enter = (((clock.value - row.activationStartMs) / motion.rowEnterDurationMs.toFloat()))
                    .coerceIn(0f, 1f)
                val ease = 1f - (1f - enter) * (1f - enter)
                IntOffset(0, (motion.rowEnterY * (1f - ease) * localDensity.density).roundToInt())
            }
            .graphicsLayer {
                val enter = (((clock.value - row.activationStartMs) / motion.rowEnterDurationMs.toFloat()))
                    .coerceIn(0f, 1f)
                val ease = 1f - (1f - enter) * (1f - enter)
                alpha = ease
                val s = 1f + (motion.rowEnterScale - 1f) * (1f - ease)
                scaleX = s
                scaleY = s
            },
        horizontalArrangement = if (isRight) Arrangement.End else Arrangement.Start,
        verticalAlignment = Alignment.Bottom,
    ) {
        if (!isRight) {
            CappellaAvatar(row, renderContext, colors)
            Spacer(Modifier.width(12.dp))
        }
        Box(
            modifier = Modifier
                .padding(top = scaleOverflow.dp)
                .graphicsLayer {
                    val enter = (((clock.value - row.activationStartMs) / motion.rowEnterDurationMs.toFloat()))
                        .coerceIn(0f, 1f)
                    val ease = 1f - (1f - enter) * (1f - enter)
                    val scale = 1f + (scaleTarget - 1f) * ease
                    transformOrigin = TransformOrigin(if (isRight) 1f else 0f, 1f)
                    scaleX = scale
                    scaleY = scale
                    alpha = innerAlpha
                },
        ) {
            CappellaEmoBody(
                isRight = isRight,
                sizeDp = animatedSize,
                timestamp = timestamp.takeIf { timestampVisible },
                timestampColor = colors.secondary,
                fontFamily = fontFamily,
            ) {
                Box(
                    modifier = Modifier
                        .matchParentSize()
                        .graphicsLayer {
                            val now = clock.value
                            val enter = (((now - row.activationStartMs) / motion.rowEnterDurationMs.toFloat()))
                                .coerceIn(0f, 1f)
                            val ease = 1f - (1f - enter) * (1f - enter)
                            val imageScale = motion.emoEnterScale + (1f - motion.emoEnterScale) * ease
                            // CSS `cappella-emo-wiggle 1.9s ease-in-out infinite`：-1.6° → +1.6° → -1.6°。
                            val wigglePhase = ((now % 1900L).toFloat() / 1900f) * 2f * Math.PI.toFloat()
                            scaleX = imageScale
                            scaleY = imageScale
                            rotationZ = -1.6f * cos(wigglePhase)
                        },
                ) {
                    val bitmap = emoBitmap
                    if (bitmap != null) {
                        Canvas(Modifier.matchParentSize().clip(RoundedCornerShape(16.dp))) {
                            val w = size.width.roundToInt().coerceAtLeast(1)
                            val h = size.height.roundToInt().coerceAtLeast(1)
                            val sw = bitmap.width
                            val sh = bitmap.height
                            // objectFit: contain：等比缩放到框内居中。
                            val scale = min(w.toFloat() / sw, h.toFloat() / sh)
                            val dw = (sw * scale).roundToInt().coerceAtLeast(1)
                            val dh = (sh * scale).roundToInt().coerceAtLeast(1)
                            drawImage(
                                image = bitmap,
                                dstOffset = IntOffset((w - dw) / 2, (h - dh) / 2),
                                dstSize = IntSize(dw, dh),
                                filterQuality = FilterQuality.Medium,
                            )
                        }
                    }
                }
            }
        }
        if (isRight) {
            Spacer(Modifier.width(12.dp))
            CappellaAvatar(row, renderContext, colors)
        }
    }
}

/**
 * 表情本体 + 外挂时间戳。时间戳 `bottom: -2`、横向 `calc(100% + 8px)`（朝外侧）。
 */
@Composable
private fun CappellaEmoBody(
    isRight: Boolean,
    sizeDp: androidx.compose.ui.unit.Dp,
    timestamp: String?,
    timestampColor: Color,
    fontFamily: FontFamily,
    content: @Composable () -> Unit,
) {
    Layout(
        content = {
            Box(modifier = Modifier.size(sizeDp)) { content() }
            if (timestamp != null) {
                Text(
                    text = timestamp,
                    color = timestampColor.copy(alpha = 0.62f),
                    fontSize = 11.sp,
                    fontFamily = fontFamily,
                    textAlign = if (isRight) TextAlign.End else TextAlign.Start,
                )
            }
        },
    ) { measurables, constraints ->
        val emo = measurables[0].measure(constraints)
        val stamp = measurables.getOrNull(1)?.measure(Constraints())
        val gapPx = 8.dp.roundToPx()
        val bottomPx = (-2).dp.roundToPx()
        layout(emo.width, emo.height) {
            emo.place(0, 0)
            if (stamp != null) {
                val x = if (isRight) -stamp.width - gapPx else emo.width + gapPx
                stamp.place(x, emo.height - stamp.height - bottomPx)
            }
        }
    }
}

/**
 * 气泡本体 + 外挂时间戳。
 *
 * 时间戳在源码里是气泡的绝对定位子元素：`bottom: 4`，横向 `calc(100% + 8px)`，
 * 也就是贴在气泡朝外那一侧的底角。用自定义 Layout 贴着气泡外侧摆放。
 */
/**
 * 活动气泡的逐字揭示文本：时钟只在这个叶子节点内读取，构造好的 AnnotatedString 变化时
 * 仅重组/重排本 Text，父级气泡不参与逐帧重组。
 */
@Composable
private fun CappellaActiveText(
    plan: CappellaRevealPlan,
    clock: State<Long>,
    textColor: Color,
    wordColors: List<WordColor>,
    keywordColoring: Boolean,
    fontSize: Float,
    fontFamily: FontFamily,
    textAlign: TextAlign,
) {
    val text by remember(plan, clock, textColor, wordColors, keywordColoring) {
        derivedStateOf { cappellaRevealText(plan, clock.value, textColor, wordColors, keywordColoring) }
    }
    Text(
        text = text,
        color = textColor,
        fontSize = fontSize.sp,
        lineHeight = (fontSize * 1.45f).sp,
        fontFamily = fontFamily,
        textAlign = textAlign,
    )
}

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
    minWidth: Float,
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
                    .widthIn(min = minWidth.dp, max = maxWidth.dp)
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

/** 气泡内的高光扫过（`CappellaBubbleGlow`，`CappellaBubbleParts.tsx`）。 */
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
                start = Offset(left, size.height),
                end = Offset(left + span, 0f),
            ),
            alpha = motion.glowOpacity,
        )
    }
}

/** 头像解析结果。 */
private data class CappellaAvatarTarget(
    val ref: CappellaImageRef? = null,
    val useCover: Boolean = false,
    val gridCrop: Boolean = false,
    val gridIndex: Int = 0,
)

private fun resolveCappellaAvatar(
    row: CappellaRow,
    renderContext: CappellaRenderContext,
): CappellaAvatarTarget {
    val isRight = row.side == CappellaSide.RIGHT
    val tuning = renderContext.tuning
    val gridIndex = CappellaMath.avatarGridIndex(row.avatarIndex, isRight)
    fun packTarget(images: List<CappellaPackImage>): CappellaAvatarTarget {
        val picked = CappellaMath.pickStableAvatar(
            images,
            row.avatarIndex,
            isRight,
            renderContext.avatarSeed,
        )
        return CappellaAvatarTarget(
            ref = picked?.let { cappellaAvatarRef(it) },
            useCover = false,
            gridCrop = false,
            gridIndex = row.avatarIndex,
        )
    }
    return when (tuning.avatarSource) {
        CappellaAvatarSource.COLOR -> CappellaAvatarTarget(
            ref = null,
            useCover = false,
            gridCrop = false,
            gridIndex = row.avatarIndex,
        )
        CappellaAvatarSource.COVER -> if (renderContext.hasCover) {
            CappellaAvatarTarget(
                ref = null,
                useCover = true,
                gridCrop = true,
                gridIndex = gridIndex,
            )
        } else {
            packTarget(renderContext.builtinAvatars)
        }
        CappellaAvatarSource.CUSTOM -> if (tuning.customAvatarImages.isNotEmpty()) {
            packTarget(tuning.customAvatarImages)
        } else {
            packTarget(renderContext.builtinAvatars)
        }
        CappellaAvatarSource.BUILTIN -> packTarget(renderContext.builtinAvatars)
    }
}

private fun cappellaAvatarRef(image: CappellaPackImage): CappellaImageRef {
    val builtinPrefix = "builtin-avatar-"
    return if (image.id.startsWith(builtinPrefix)) {
        val name = image.id.removePrefix(builtinPrefix)
        CappellaImageRef.Asset(
            CappellaBuiltinAssets.assetPath(CappellaBuiltinAssets.AVATAR_ASSET_DIR, "$name.png"),
        )
    } else {
        CappellaImageRef.File(CappellaImageStore.KIND_AVATAR, image.id)
    }
}

private fun cappellaEmoRef(image: CappellaPackImage): CappellaImageRef {
    val builtinPrefix = "builtin-"
    return if (image.id.startsWith(builtinPrefix) && !image.id.startsWith("builtin-avatar-")) {
        val name = image.id.removePrefix(builtinPrefix)
        CappellaImageRef.Asset(
            CappellaBuiltinAssets.assetPath(CappellaBuiltinAssets.EMO_ASSET_DIR, "$name.png"),
        )
    } else {
        CappellaImageRef.File(CappellaImageStore.KIND_EMO, image.id)
    }
}

@Composable
private fun CappellaAvatar(
    row: CappellaRow,
    renderContext: CappellaRenderContext,
    colors: FoliaColors,
) {
    val target = remember(row.avatarIndex, row.side, renderContext) {
        resolveCappellaAvatar(row, renderContext)
    }
    val refBitmap = rememberCappellaImage(target.ref, 256)
    val image: ImageBitmap? = if (target.useCover) renderContext.coverImage else refBitmap
    Box(
        modifier = Modifier
            .size(40.dp)
            .clip(CircleShape)
            .background(colors.secondary),
    ) {
        Canvas(Modifier.matchParentSize()) {
            val bitmap = image
            if (bitmap != null) {
                val w = size.width.roundToInt().coerceAtLeast(1)
                val h = size.height.roundToInt().coerceAtLeast(1)
                val sw = bitmap.width
                val sh = bitmap.height
                if (target.gridCrop) {
                    // 3×3 九宫格：取格 (col/3, row/3) 铺满 40dp 圆。
                    val (col, gridRow) = CappellaMath.avatarGridCell(target.gridIndex)
                    val left = (sw * col / CappellaMath.AVATAR_GRID_SIZE)
                    val top = (sh * gridRow / CappellaMath.AVATAR_GRID_SIZE)
                    val cellW = (sw / CappellaMath.AVATAR_GRID_SIZE).coerceAtLeast(1)
                    val cellH = (sh / CappellaMath.AVATAR_GRID_SIZE).coerceAtLeast(1)
                    drawImage(
                        image = bitmap,
                        srcOffset = IntOffset(left, top),
                        srcSize = IntSize(
                            cellW.coerceAtMost(sw - left).coerceAtLeast(1),
                            cellH.coerceAtMost(sh - top).coerceAtLeast(1),
                        ),
                        dstOffset = IntOffset.Zero,
                        dstSize = IntSize(w, h),
                        filterQuality = FilterQuality.Medium,
                    )
                } else {
                    // background-size: cover; center：取居中方形再铺满。
                    val side = min(sw, sh)
                    val left = (sw - side) / 2
                    val top = (sh - side) / 2
                    drawImage(
                        image = bitmap,
                        srcOffset = IntOffset(left, top),
                        srcSize = IntSize(side, side),
                        dstOffset = IntOffset.Zero,
                        dstSize = IntSize(w, h),
                        filterQuality = FilterQuality.Medium,
                    )
                }
            } else {
                drawRect(
                    brush = Brush.linearGradient(
                        colors = listOf(colors.primary, colors.accent),
                        start = Offset.Zero,
                        end = Offset(size.width, size.height),
                    ),
                )
            }
        }
        Box(
            modifier = Modifier
                .matchParentSize()
                .border(1.dp, Color.White.copy(alpha = 0.24f), CircleShape),
        )
    }
}

private fun formatCappellaTime(ms: Long): String {
    val total = (ms.coerceAtLeast(0L) / 1000L)
    val minutes = total / 60
    val seconds = total % 60
    return "$minutes:${seconds.toString().padStart(2, '0')}"
}

/** 一行歌词的逐字时间表：字符（按码点）、出现时刻（毫秒）、淡入时长。 */
internal data class CappellaRevealPlan(
    val characters: List<String>,
    val revealTimes: LongArray,
    val fadeDurationsMs: IntArray,
) {
    override fun equals(other: Any?): Boolean {
        if (this === other) return true
        if (other !is CappellaRevealPlan) return false
        return characters == other.characters &&
            revealTimes.contentEquals(other.revealTimes) &&
            fadeDurationsMs.contentEquals(other.fadeDurationsMs)
    }

    override fun hashCode(): Int {
        var result = characters.hashCode()
        result = 31 * result + revealTimes.contentHashCode()
        result = 31 * result + fadeDurationsMs.contentHashCode()
        return result
    }
}

/**
 * 计算逐字出现时间表（`cappellaReveal.ts`）。
 *
 * 词时间按 `line.text.indexOf(word.text)` 对齐（词文本带空白时再试 trim）；
 * 词间空隙跟随后一个词出现；尾随未匹配字符挂在最后已解析时刻；
 * 所有词都匹配不上时**回退为整行均匀铺开**，而不是全部压到行尾（否则整行会一直空着）。
 */
internal fun cappellaRevealPlan(line: ParsedLyricLine): CappellaRevealPlan {
    val chars = cappellaCodePoints(line.text)
    val n = chars.size
    if (n == 0) {
        return CappellaRevealPlan(emptyList(), LongArray(0), IntArray(0))
    }
    val start = line.startMs
    val end = max(line.endMs, start)
    val times = LongArray(n) { Long.MAX_VALUE }
    var hasResolved = false
    var previousWordEndChar = 0
    var searchCursor = 0
    var lastResolvedReveal = start

    line.words.forEach { word ->
        val idx = cappellaFindWordIndex(line.text, word.text, searchCursor)
        if (idx < 0) return@forEach
        val startChar = cappellaCodePointCount(line.text, idx)
        val endChar = cappellaCodePointCount(line.text, idx + word.text.length)
        val wordStart = word.startMs.coerceAtLeast(start).coerceAtMost(end)
        val wordEnd = max(word.endMs, word.startMs).coerceAtLeast(wordStart).coerceAtMost(end)
        // 词间字符（空格 / 粘连标点）跟随后一个词一起出现。
        for (c in previousWordEndChar until min(startChar, n)) {
            if (times[c] == Long.MAX_VALUE) times[c] = wordStart
        }
        val count = (endChar - startChar).coerceAtLeast(1)
        val span = (wordEnd - wordStart).coerceAtLeast(1L)
        for (k in 0 until count) {
            val target = startChar + k
            if (target >= n) break
            val t = wordStart + span * k / count
            times[target] = t
            if (t > lastResolvedReveal) lastResolvedReveal = t
            hasResolved = true
        }
        searchCursor = idx + word.text.length
        previousWordEndChar = max(previousWordEndChar, min(endChar, n))
    }

    if (!hasResolved) {
        val duration = (end - start).coerceAtLeast(1L)
        for (i in 0 until n) {
            times[i] = start + duration * i / n
        }
    } else {
        val trailing = lastResolvedReveal
        for (i in previousWordEndChar until n) {
            if (times[i] == Long.MAX_VALUE) times[i] = trailing
        }
        var prev = start
        for (i in 0 until n) {
            if (times[i] == Long.MAX_VALUE) times[i] = prev
            prev = times[i]
        }
    }

    // 夹到行时间范围并保证单调，否则二分可见字数会出错。
    var last = start
    for (i in 0 until n) {
        var t = times[i].coerceIn(start, end)
        if (t < last) t = last
        times[i] = t
        last = t
    }

    val fades = IntArray(n) { 220 }
    for (i in 0 until n) {
        val next = if (i + 1 < n) times[i + 1] else end
        fades[i] = (next - times[i]).coerceAtLeast(40L).coerceAtMost(1000L).toInt()
    }
    return CappellaRevealPlan(chars, times, fades)
}

private fun cappellaFindWordIndex(text: String, wordText: String, from: Int): Int {
    if (wordText.isEmpty()) return -1
    var idx = text.indexOf(wordText, from)
    if (idx >= 0) return idx
    val trimmed = wordText.trim()
    if (trimmed.isNotEmpty() && trimmed != wordText) {
        idx = text.indexOf(trimmed, from)
        if (idx >= 0) return idx
    }
    return -1
}

private fun cappellaCodePointCount(text: String, endIndex: Int): Int =
    text.codePointCount(0, endIndex.coerceIn(0, text.length))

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

/** 当前时刻已出现的字符数（`getCharacterCountAtTime`，revealTimes 单调 → 二分）。 */
private fun cappellaRevealCount(times: LongArray, nowMs: Long): Int {
    var low = 0
    var high = times.size
    while (low < high) {
        val mid = (low + high) ushr 1
        if (times[mid] <= nowMs) {
            low = mid + 1
        } else {
            high = mid
        }
    }
    return low
}

/**
 * 当前行正文：只渲染已出现的字素前缀，每个字素按自己的淡入时长从透明淡入。
 * 不依赖动画引擎，任何一帧都能由 `now` 直接求出（`ActiveCappellaText`）。
 */
private fun cappellaRevealText(
    plan: CappellaRevealPlan,
    nowMs: Long,
    color: Color,
    wordColors: List<WordColor> = emptyList(),
    keywordColoring: Boolean = true,
): AnnotatedString {
    val count = cappellaRevealCount(plan.revealTimes, nowMs)
    if (count <= 0) return AnnotatedString("")
    val ranges = if (keywordColoring && wordColors.isNotEmpty()) {
        WordColoring.buildRanges(plan.characters.joinToString(""), wordColors, enabled = true)
    } else {
        emptyList()
    }
    return buildAnnotatedString {
        var offset = 0
        for (i in 0 until count) {
            val elapsed = (nowMs - plan.revealTimes[i]).coerceAtLeast(0L)
            val duration = plan.fadeDurationsMs.getOrElse(i) { 220 }.coerceAtLeast(1).toLong()
            val alpha = (elapsed.toFloat() / duration.toFloat()).coerceIn(0f, 1f)
            val charColor = resolveLyricRangeColor(ranges, offset) ?: color
            offset += plan.characters[i].length
            withStyle(SpanStyle(color = charColor.copy(alpha = alpha))) {
                append(plan.characters[i])
            }
        }
    }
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
    if (row.kind == CappellaKind.EMO) {
        val imageSize = if (isActive) motion.emoActiveSize else motion.emoInactiveSize
        val overflow = if (isActive && motion.activeScale > 1f) {
            kotlin.math.ceil(imageSize * (motion.activeScale - 1f)).toFloat()
        } else {
            0f
        }
        return imageSize + overflow + 48f + 12f
    }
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
    val randomEmoChance: Double,
    val minLinesBetweenRandomEmos: Int,
    val maxRandomEmoRatio: Double,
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
    val emoActiveSize: Float,
    val emoInactiveSize: Float,
    val emoEnterScale: Float,
    val emoSizeTransitionMs: Int,
)

/** `cappellaIntensity.ts`：三档只差参数，编排与动效结构一致。 */
private fun cappellaSequencing(intensity: AnimationIntensity): CappellaSequencing = when (intensity) {
    AnimationIntensity.CALM -> CappellaSequencing(
        forceRightEveryLines = 7,
        shortLineCarryChance = 0.92,
        sideSequence = listOf(CappellaSide.LEFT, CappellaSide.LEFT, CappellaSide.RIGHT, CappellaSide.LEFT, CappellaSide.RIGHT),
        sideFlipChance = 0.08,
        randomEmoChance = 0.0,
        minLinesBetweenRandomEmos = 6,
        maxRandomEmoRatio = 0.0,
    )
    AnimationIntensity.CHAOTIC -> CappellaSequencing(
        forceRightEveryLines = 3,
        shortLineCarryChance = 0.36,
        sideSequence = listOf(CappellaSide.LEFT, CappellaSide.RIGHT, CappellaSide.RIGHT, CappellaSide.LEFT, CappellaSide.RIGHT, CappellaSide.LEFT),
        sideFlipChance = 0.42,
        randomEmoChance = 0.22,
        minLinesBetweenRandomEmos = 2,
        maxRandomEmoRatio = 1.0 / 6.0,
    )
    AnimationIntensity.NORMAL -> CappellaSequencing(
        forceRightEveryLines = 5,
        shortLineCarryChance = 0.68,
        sideSequence = listOf(CappellaSide.LEFT, CappellaSide.RIGHT, CappellaSide.LEFT, CappellaSide.RIGHT, CappellaSide.RIGHT),
        sideFlipChance = 0.18,
        randomEmoChance = 0.1,
        minLinesBetweenRandomEmos = 3,
        maxRandomEmoRatio = 1.0 / 8.0,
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
        emoActiveSize = 132f, emoInactiveSize = 96f, emoEnterScale = 0.74f, emoSizeTransitionMs = 220,
    )
    AnimationIntensity.CHAOTIC -> CappellaMotion(
        rowEnterY = 30f, rowEnterScale = 0.968f, rowEnterDurationMs = 380,
        activeScale = 1.18f, passedScale = 0.88f, passedOpacity = 0.76f,
        activeFontMultiplier = 1.4f, inactiveFontMultiplier = 0.92f,
        activePaddingX = 22f, activePaddingY = 17f, inactivePaddingX = 15f, inactivePaddingY = 11f,
        activeMinHeight = 68f, inactiveMinHeight = 42f,
        glowOpacity = 0.52f, glowDurationS = 1.35f, glowRightAlpha = 0.42f, glowLeftAlpha = 0.24f,
        activeShadowAlpha = 0.42f,
        emoActiveSize = 178f, emoInactiveSize = 122f, emoEnterScale = 0.54f, emoSizeTransitionMs = 280,
    )
    AnimationIntensity.NORMAL -> CappellaMotion(
        rowEnterY = 22f, rowEnterScale = 0.98f, rowEnterDurationMs = 320,
        activeScale = 1.12f, passedScale = 0.92f, passedOpacity = 0.82f,
        activeFontMultiplier = 1.34f, inactiveFontMultiplier = 0.94f,
        activePaddingX = 20f, activePaddingY = 16f, inactivePaddingX = 16f, inactivePaddingY = 12f,
        activeMinHeight = 64f, inactiveMinHeight = 44f,
        glowOpacity = 0.4f, glowDurationS = 1.8f, glowRightAlpha = 0.34f, glowLeftAlpha = 0.18f,
        activeShadowAlpha = 0.34f,
        emoActiveSize = 160f, emoInactiveSize = 110f, emoEnterScale = 0.6f, emoSizeTransitionMs = 250,
    )
}
