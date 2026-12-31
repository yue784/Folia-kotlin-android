package dev.folia.player.ui.player.lyric

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.State
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shadow
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.TextMeasurer
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.folia.domain.lyrics.LyricGraphemeTiming
import dev.folia.domain.lyrics.ParsedLyricLine
import dev.folia.domain.lyrics.ParsedLyrics
import dev.folia.domain.lyrics.style.SemanticLayout
import dev.folia.domain.lyrics.style.WordColoring
import dev.folia.domain.model.AnimationIntensity
import dev.folia.domain.model.LyricStyleSettings
import dev.folia.domain.model.MonetVisuals
import dev.folia.domain.model.WordColor
import dev.folia.player.ui.player.lyrics.findLineIndex
import dev.folia.player.ui.theme.FoliaColors
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.sin

/**
 * 回环（上游 `claddagh/CladdaghRingLine.tsx` + `claddaghLayout.ts` + `claddaghTimeline.ts`）。
 *
 * 每个字素都按实测宽度折算成环上的角度：
 *  - `totalSpan = 总宽 / Rx`，超过 `CLADDAGH_MAX_ARC_SPAN = 4.25` 时整行等比压回
 *    （`claddaghLayout.ts:74-77`）；
 *  - `nominalAngle = (字素中心累计宽/Rx - totalSpan/2) * scaleFactor`；
 *  - 屏幕角 `psi = lineIndex*π + nominalAngle - curLineOffset - wordOffset`；
 *  - `thetaCurve = psi`（RingLine 里 `R_ref = R_major = Rx`），
 *    `D = (cos(psi)+1)/2`，`spacingFactor = 0.35 + 0.65*D^1.2`；
 *  - 平面坐标 `rawX = sin(psi)*Rx*spacingFactor`、`rawY = cos(psi)*Rx*0.09`，
 *    再整体绕轮心转 `-ellipseTiltDeg`（默认 45°），就是倾斜椭圆环；
 *  - 切线角 clamp 到 ±38°，缩放 `(0.22+0.98*D^1.5)*(1+0.65*F)*scaleFactor`。
 *
 * 换行：`lineOffset` 用 spring（上游 stiffness 55 / damping 14 / mass 0.9，阻尼比≈0.995）
 * 从上一行的 `index*π` 走到下一行，整环转半圈。行高亮色按字素进度 `progress*15` 快切。
 */
@Composable
internal fun CladdaghLyrics(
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
) {
    if (lyrics == null || lyrics.lines.isEmpty()) {
        LyricWaiting(colors, widthPx)
        return
    }
    val lines = lyrics.lines
    val index by remember(lines) { derivedStateOf { findLineIndex(lines, clock.value) } }
    if (widthPx <= 0 || heightPx <= 0) return

    val density = LocalDensity.current
    val measurer = rememberTextMeasurer(cacheSize = 64)
    val widthDp = widthPx / density.density
    val heightDp = heightPx / density.density

    // `VisualizerCladdagh.tsx:181-182`：Rx = min(width*0.44, 560) * radiusScale，Ry = Rx*0.707。
    // RingLine 实际只用 R_major = Rx、R_minor = Rx*0.09（`CladdaghRingLine.tsx:319-321`）。
    //
    // 多一道高度约束：环整体转 45°，垂直半高 ≈ Rx*sin45 + 字号*0.7，而字号又 = 72*Rx/560
    // （下面是同样的比例），合起来 0.797*Rx 必须落在内容区半高内，否则横屏会把字画到字幕上。
    // 竖屏 Rx 只有 150 上下，这条约束不起作用。
    val rxByWidth = min(widthDp * 0.44f, 560f)
    val radiusScale = settings.claddaghRadiusScale.coerceIn(0.5f, 1.5f)
    val rx = min(rxByWidth, heightDp / 2f / 0.7971f) * radiusScale
    val rMinor = rx * 0.09f
    // 上游字号固定 72px（`CladdaghRingLine.tsx:140`），是**按 1280 宽、Rx=560 的桌面视口**定的：
    // 一行 8 字约摊 1.2 弧度。手机上 Rx 只有 150 上下，同样 72px 会把整行折过 ±90°（`sin` 回折，
    // 字素叠在一起）。这里按半径等比收字号，保持与桌面相同的角度密度，折角永远发生在
    // ±90° 之前；桌面宽（Rx≥560）时系数为 1，与源码完全一致。
    val baseFontPx = 72f * visuals.fontScale * (rx / 560f).coerceAtMost(1f)
    val focusScaleRatio = settings.claddaghFocusScaleRatio.coerceIn(0f, 1.5f)
    // 上游 `VisualizerCladdagh.tsx:183-184`：活动行字距倍率随主歌词放大倍率变化。
    val focusSpacingScale = (1f + focusScaleRatio) / 1.65f
    val letterSpacingOffsetPx = settings.claddaghLetterSpacingOffset.coerceIn(-5f, 20f) * (baseFontPx / 72f)
    val tiltDeg = settings.claddaghEllipseTiltDeg.coerceIn(0f, 60f)
    val tiltRad = (-tiltDeg * PI / 180f).toFloat()
    val cosTilt = cos(tiltRad)
    val sinTilt = sin(tiltRad)

    // 行切换：spring(55, 阻尼比≈0.995)，curOffset 从上一行的 index*π 走到本行。
    // 逐帧的 spring 值只在绘制阶段读：旧实现把 `curOffset` 在组合阶段算好，换行弹簧
    // 每帧变化都会让整棵样式（含 Canvas 回调与所有 remember 参数）重组一次。
    val animIndex = animateFloatAsState(
        targetValue = index.toFloat(),
        animationSpec = spring(
            dampingRatio = 0.995f,
            stiffness = 55f,
        ),
        label = "claddaghTurn",
    )

    val style = remember(baseFontPx, fontFamily) {
        TextStyle(
            fontFamily = fontFamily,
            fontSize = baseFontPx.sp,
            fontWeight = FontWeight.Bold,
            lineHeight = (baseFontPx * 1.1f).sp,
        )
    }
    val baseColor = colors.primary.copy(alpha = 0.55f)
    val highlight = colors.accent
    // 每行的词色区间：命中词色的字在未唱时也带自己的颜色，
    // 唱到时再高亮到同一词色，整圈歌词就能呈现多色而不是只有 accent 一种。
    val wordRangesByLine = remember(lines, wordColors, visuals.keywordColoringEnabled) {
        if (!visuals.keywordColoringEnabled || wordColors.isEmpty()) {
            emptyList()
        } else {
            lines.map { line -> WordColoring.buildRanges(line.text, wordColors, enabled = true) }
        }
    }
    val glyphLayoutCache = remember(style) { HashMap<String, TextLayoutResult>() }
    val glowRadiusPx = with(density) { 12.dp.toPx() }
    val densityScale = density.density
    val showRingTranslation = settings.claddaghShowTranslation
    val translationScale = settings.claddaghTranslationScale.coerceIn(0.5f, 2f)
    val translationFontPx = baseFontPx * 0.5f * translationScale
    val translationLetterSpacingOffsetPx =
        settings.claddaghTranslationLetterSpacingOffset.coerceIn(-5f, 20f) * (translationFontPx / 72f)
    val translationStyle = remember(translationFontPx, fontFamily) {
        TextStyle(
            fontFamily = fontFamily,
            fontSize = translationFontPx.sp,
            fontWeight = FontWeight.SemiBold,
            lineHeight = (translationFontPx * 1.1f).sp,
        )
    }

    // 逐字素量宽（只量一次，按行缓存）；字素时间轴按上游 `buildLineGraphemeTimeline`：
    // 有词表就按词匹配回映射（词内按字素均分），无词表整行均分，再过 `adjustCladdaghTimeline`
    // 平滑零时长间隙——出字速度跟歌声走，不再固定均分。
    val perLine = remember(
        lines, style, rx, baseFontPx, focusSpacingScale, letterSpacingOffsetPx,
        showRingTranslation, translationStyle, translationFontPx, translationLetterSpacingOffsetPx,
    ) {
        lines.map { line ->
            val chars = SemanticLayout.splitGraphemes(line.text)
            val offsets = FloatArray(chars.size + 1)
            var acc = 0f
            // `claddaghLayout.ts:42-59`：每个字符间隙累加 BASE_TRACKING_EM=0.18*fontPx 与字距偏移。
            chars.forEachIndexed { i, ch ->
                val w = measurer.measure(ch, style, maxLines = 1, softWrap = false).size.width / density.density
                offsets[i] = acc
                acc += w + baseFontPx * 0.18f
                if (i < chars.size - 1) acc += max(0f, letterSpacingOffsetPx)
            }
            offsets[chars.size] = acc
            val totalWidth = acc * focusSpacingScale
            val totalSpan = totalWidth / max(rx, baseFontPx * 2f)
            val scaleFactor = if (totalSpan > 4.25f) 4.25f / totalSpan else 1f
            val angles = FloatArray(chars.size)
            chars.indices.forEach { i ->
                val centerPx = ((offsets[i] + offsets[i + 1]) / 2f) * focusSpacingScale
                angles[i] = (centerPx / max(rx, baseFontPx * 2f) - totalSpan / 2f) * scaleFactor
            }
            // 译文环（同一条椭圆，沿短轴向外挪开；无逐字时间，跟主歌词进度填色）。
            val transText = line.translation?.trim().orEmpty()
            val transChars = if (showRingTranslation && transText.isNotEmpty()) {
                SemanticLayout.splitGraphemes(transText)
            } else emptyList()
            val transAngles = FloatArray(transChars.size)
            var transScaleFactor = 1f
            if (transChars.isNotEmpty()) {
                val tOffsets = FloatArray(transChars.size + 1)
                var tAcc = 0f
                transChars.forEachIndexed { i, ch ->
                    val w = measurer.measure(ch, translationStyle, maxLines = 1, softWrap = false).size.width / density.density
                    tOffsets[i] = tAcc
                    tAcc += w + translationFontPx * 0.18f
                    if (i < transChars.size - 1) tAcc += max(0f, translationLetterSpacingOffsetPx)
                }
                tOffsets[transChars.size] = tAcc
                val tSpan = tAcc / max(rx, translationFontPx * 2f)
                transScaleFactor = if (tSpan > 4.25f) 4.25f / tSpan else 1f
                transChars.indices.forEach { i ->
                    val centerPx = (tOffsets[i] + tOffsets[i + 1]) / 2f
                    transAngles[i] = (centerPx / max(rx, translationFontPx * 2f) - tSpan / 2f) * transScaleFactor
                }
            }
            val timeline = LyricGraphemeTiming.adjustCladdaghTimeline(
                LyricGraphemeTiming.buildLineGraphemeTimeline(line),
                line.startMs,
                line.endMs,
            )
            val hints = LyricGraphemeTiming.buildLineRenderHints(
                line.startMs,
                line.endMs,
                line.words.lastOrNull()?.endMs ?: line.endMs,
            )
            CladLineData(
                chars, angles, scaleFactor, timeline, hints, line.isChorus,
                transChars, transAngles, transScaleFactor,
            )
        }
    }

    Canvas(modifier = Modifier.fillMaxSize()) {
        val now = clock.value
        val curOffset = animIndex.value * PI.toFloat()
        val positionX = settings.claddaghPositionX.coerceIn(-40f, 40f)
        val positionY = settings.claddaghPositionY.coerceIn(-40f, 40f)
        val cx = widthDp / 2f + widthDp * positionX / 100f
        val cy = heightDp / 2f + heightDp * positionY / 100f

        // 轴线（`VisualizerCladdagh.tsx:269-283`）：300px 长、4px 粗，转 90-tilt 度；随开关与位置。
        if (settings.claddaghShowAxisLine) {
            drawCladdaghAxis(cx * densityScale, cy * densityScale, densityScale, 90f - tiltDeg, baseColor)
        }

        // 活动行的逐字状态（`CladdaghRingLine.tsx:283-326`，renderBaseIndex 即当前行）：
        // renderEnd 用 renderHints.renderEndTime（含退场窗口），**不**再延续到下一行起点。
        // 上游把间奏交给独立的 `"......"` 行；把它并进上一行会让环在整段间奏里继续慢转，
        // 观感就是「间奏越长，歌词动画越拖」。本端没有间奏行，就该在行尾停住。
        val activeIdx = index.coerceIn(0, lines.size - 1)
        val activePer = perLine[activeIdx]
        val activeRenderEnd = activePer.hints.renderEndMs
        val activeWordOffset = claddaghWordOffset(activePer.angles, activePer.timeline, now, activeRenderEnd)
        val activeProgress = claddaghPlaybackProgress(activePer.timeline, now, activeRenderEnd)
        // backOrbitFollow（`BACK_ORBIT_FOLLOW_RATIO = 0.52`）：随活动行播放进度推进的轨道跟随。
        val backOrbitFollow = PI.toFloat() * 0.52f * (1f - (1f - activeProgress).pow(1.35f))

        for (li in (index - 1)..(index + 1)) {
            val line = lines.getOrNull(li) ?: continue
            val per = perLine.getOrNull(li) ?: continue
            val (chars, angles, scaleFactor) = Triple(per.chars, per.angles, per.scaleFactor)
            val lineDiff = abs(curOffset - li * PI.toFloat()) / PI.toFloat()
            val lineWindowFade = (2f - lineDiff).coerceIn(0f, 1f)
            if (lineWindowFade <= 0.01f) continue
            val activeLineFactor = (1f - lineDiff).coerceAtLeast(0f)
            val isUpcoming = li > index
            val isPast = li < index

            // wordOffset 组合（`CladdaghRingLine.tsx:300-326`）：已过行只保留自己的
            // 完成偏移；当前行与未来行再叠加活动行偏移 ×0.28（BACK_FOLLOW_RATIO）与
            // 轨道跟随，随 spring 转角渐入（backFollowFactor）避免跳变。
            val ownRenderEnd = per.hints.renderEndMs
            var wordOffset = claddaghWordOffset(angles, per.timeline, now, ownRenderEnd)
            if (li >= index) {
                val backFollow = if (li > index) 1f else lineDiff.coerceIn(0f, 1f)
                wordOffset += (activeWordOffset * 0.28f + backOrbitFollow) * backFollow
            }

            val lineWordRanges = wordRangesByLine.getOrElse(li) { emptyList() }
            var charOffset = 0
            chars.forEachIndexed { i, ch ->
                val matchedCharColor = resolveLyricRangeColor(lineWordRanges, charOffset)
                charOffset += ch.length
                val psi = li * PI.toFloat() + angles[i] - curOffset - wordOffset
                val deltaDist = psi * rx
                val thetaCurve = psi
                val localCos = cos(thetaCurve)
                val depth = (localCos + 1f) / 2f
                val spacingFactor = 0.35f + 0.65f * depth.pow(1.2f)
                // 副歌的奇偶垂直交错（`CladdaghRingLine.tsx:351-355`）：随节拍 power 起伏，
                // 本端未接音频特征，取 power = 0 的静止值。
                var rawY = localCos * rMinor
                if (per.isChorus) {
                    rawY += (if (i % 2 == 0) 1f else -1f) * baseFontPx * 0.06f
                }
                val rawX = sin(thetaCurve) * rx * spacingFactor
                val x = rawX * cosTilt - rawY * sinTilt
                val y = rawX * sinTilt + rawY * cosTilt

                val tangentX = cos(thetaCurve) * rx
                val tangentY = -sin(thetaCurve) * rMinor
                val rotTanX = tangentX * cosTilt - tangentY * sinTilt
                val rotTanY = tangentX * sinTilt + tangentY * cosTilt
                val tangentAngle = normalizeReadableAngle(atan2(rotTanY, rotTanX) * 180f / PI.toFloat())

                val maxVisibleDist = rx * 0.48f
                val distRatio = min(1f, abs(deltaDist) / max(maxVisibleDist, 1f))
                val focus = activeLineFactor * (1f - distRatio).pow(1.8f)

                val distanceOpacity = 0.68f + 0.32f * depth.pow(1.9f)
                var opacity = (0.35f + 0.65f * depth.pow(1.5f) * (0.35f + 0.65f * focus)) * distanceOpacity
                opacity *= lineWindowFade
                if (isPast) opacity *= (1f - lineDiff).coerceAtLeast(0f)
                if (isUpcoming) {
                    val entryLead = 0.34f
                    val progress = ((now / 1000f - (line.startMs / 1000f - entryLead)) / entryLead).coerceIn(0f, 1f)
                    opacity *= 0.18f + 0.82f * progress
                }
                if (opacity <= 0.01f) return@forEachIndexed

                val scale = (0.22f + 0.98f * depth.pow(1.5f)) *
                    (1f + focusScaleRatio * focus) * scaleFactor
                val tilt = (tangentAngle * (0.4f + 0.6f * depth)).coerceIn(-38f, 38f)

                // 字素进度（`CladdaghRingLine.tsx:435-469`）：用真实逐字时间轴（词内均分 +
                // 间隙平滑），过了窗口就是 1；其间 progress*15 快切到高亮色，并带 0.65 半径 flash。
                val g = per.timeline.getOrNull(i)
                val progress = when {
                    g == null -> 0f
                    now >= g.endMs -> 1f
                    now > g.startMs -> ((now - g.startMs).toFloat() / max(g.endMs - g.startMs, 1L)).coerceIn(0f, 1f)
                    else -> 0f
                }
                val charBase = (matchedCharColor ?: baseColor.copy(alpha = 1f)).copy(alpha = baseColor.alpha)
                val charHighlight = matchedCharColor ?: highlight
                val colorMix = (progress * 15f).coerceAtMost(1f)
                val charColor = if (progress <= 0f) charBase
                else lerpColor(charBase, charHighlight, colorMix).copy(alpha = 0.55f + 0.45f * colorMix)
                // 副歌 glow 基值换 (36+power*24)*F^1.5（power=0 → 36*F^1.5），普通句 24*F^2
                // （`CladdaghRingLine.tsx:445-448`）。
                val baseGlow = if (per.isChorus) 36f * focus.pow(1.5f) else 24f * focus.pow(2f)
                val glow = if (progress > 0f) baseGlow * (1f + if (progress < 0.4f) (1f - progress / 0.4f).pow(2f) * 0.65f else 0f) else 0f

                val glyphLayout = glyphLayoutCache.getOrPut(ch) {
                    measurer.measure(ch, style, maxLines = 1, softWrap = false)
                }
                drawCladdaghGlyph(
                    layout = glyphLayout,
                    centerX = (cx + x) * densityScale,
                    centerY = (cy + y) * densityScale,
                    rotate = tilt,
                    scale = scale,
                    alpha = opacity,
                    color = charColor,
                    glow = glow,
                    glowColor = charHighlight,
                    glowRadiusPx = glowRadiusPx,
                    scaleDensity = densityScale,
                )
            }

            // 译文环（上游 `CladdaghRingLine.tsx:525-620`）：同椭圆、沿短轴外移，按主歌词进度填色。
            if (per.transChars.isNotEmpty()) {
                val transProgress = claddaghPlaybackProgress(per.timeline, now, ownRenderEnd)
                val sungGlyphs = transProgress * per.transChars.size
                val gapPx = baseFontPx * 0.62f * (1f + focusScaleRatio * 0.5f) + translationFontPx * 0.8f
                per.transChars.forEachIndexed { i, ch ->
                    val psi = li * PI.toFloat() + per.transAngles[i] - curOffset - wordOffset
                    val deltaDist = psi * rx
                    val thetaCurve = psi
                    val localCos = cos(thetaCurve)
                    val depth = (localCos + 1f) / 2f
                    val depthScale = 0.22f + 0.98f * depth.pow(1.5f)
                    val spacingFactor = 0.35f + 0.65f * depth.pow(1.2f)
                    val rawX = sin(thetaCurve) * rx * spacingFactor
                    val rawY = localCos * rMinor + gapPx * depthScale
                    val x = rawX * cosTilt - rawY * sinTilt
                    val y = rawX * sinTilt + rawY * cosTilt
                    val tangentX = cos(thetaCurve) * rx
                    val tangentY = -sin(thetaCurve) * rMinor
                    val rotTanX = tangentX * cosTilt - tangentY * sinTilt
                    val rotTanY = tangentX * sinTilt + tangentY * cosTilt
                    val tangentAngle = normalizeReadableAngle(atan2(rotTanY, rotTanX) * 180f / PI.toFloat())
                    val maxVisibleDist = rx * 0.48f
                    val distRatio = min(1f, abs(deltaDist) / max(maxVisibleDist, 1f))
                    val focus = activeLineFactor * (1f - distRatio).pow(1.8f)
                    var opacity = (0.35f + 0.65f * depth.pow(1.5f) * (0.35f + 0.65f * focus)) *
                        (0.68f + 0.32f * depth.pow(1.9f))
                    opacity *= lineWindowFade * 0.9f
                    if (isPast) opacity *= (1f - lineDiff).coerceAtLeast(0f)
                    if (isUpcoming) {
                        val entryLead = 0.34f
                        val progress = ((now / 1000f - (line.startMs / 1000f - entryLead)) / entryLead).coerceIn(0f, 1f)
                        opacity *= 0.18f + 0.82f * progress
                    }
                    if (lineDiff > 0.02f) {
                        val cosThreshold = 1f - 1.2f * ((lineDiff - 0.3f) / 0.6f).coerceIn(0f, 1f)
                        if (localCos > cosThreshold) {
                            opacity *= (1f - (localCos - cosThreshold) / 0.15f).coerceIn(0f, 1f)
                        }
                    }
                    if (opacity <= 0.01f) return@forEachIndexed
                    val scale = depthScale * (1f + focusScaleRatio * 0.35f * focus) * per.transScaleFactor
                    val tilt = (tangentAngle * (0.4f + 0.6f * depth)).coerceIn(-38f, 38f)
                    val sung = (sungGlyphs - i).coerceIn(0f, 1f)
                    val color = if (sung > 0f) {
                        lerpColor(baseColor, highlight, sung).copy(alpha = 0.55f + 0.3f * sung)
                    } else baseColor
                    val layout = glyphLayoutCache.getOrPut("t:$ch") {
                        measurer.measure(ch, translationStyle, maxLines = 1, softWrap = false)
                    }
                    drawCladdaghGlyph(
                        layout = layout,
                        centerX = (cx + x) * densityScale,
                        centerY = (cy + y) * densityScale,
                        rotate = tilt,
                        scale = scale,
                        alpha = opacity,
                        color = color,
                        glow = 0f,
                        glowColor = highlight,
                        glowRadiusPx = glowRadiusPx,
                        scaleDensity = densityScale,
                    )
                }
            }
        }
    }
}

/** `normalizeReadableAngle`（`claddaghLayout.ts:24-29`）：把角度折到 ±90°，避免倒字。 */
private fun normalizeReadableAngle(degrees: Float): Float {
    var d = degrees
    while (d > 90f) d -= 180f
    while (d < -90f) d += 180f
    return d
}

/** 每行的渲染缓存：字素、名义角、压回系数、真实字素时间轴、渲染提示、副歌标记。 */
private data class CladLineData(
    val chars: List<String>,
    val angles: FloatArray,
    val scaleFactor: Float,
    val timeline: List<LyricGraphemeTiming.GraphemeTiming>,
    val hints: LyricGraphemeTiming.LineRenderHints,
    val isChorus: Boolean,
    val transChars: List<String>,
    val transAngles: FloatArray,
    val transScaleFactor: Float,
)

// ---- 逐字转动的时间轴（`claddaghTimeline.ts:101-191`）。----
// 输入是 `LyricGraphemeTiming.buildLineGraphemeTimeline` 的真实逐字时间（词内均分 +
// 间隙平滑），不再整行均分——出字跟歌声走。

/**
 * `getFractionalActiveIndex`（`claddaghTimeline.ts:101-151`）：当前时间对应的小数字素下标。
 * 过最后一字后继续外推（有 renderEnd 时最多 +2.0 个字位，否则 +1.8），
 * 保证器乐段整环仍在缓慢漂移而不是冻结。
 */
private fun claddaghFractionalIndex(
    timeline: List<LyricGraphemeTiming.GraphemeTiming>,
    nowMs: Long,
    renderEndMs: Long,
): Float {
    if (timeline.isEmpty()) return 0f
    if (timeline.size == 1) {
        val item = timeline[0]
        // 单字行：dur 下限 0.2s（`claddaghTimeline.ts:109`）
        val dur = max(200f, (renderEndMs - item.startMs).toFloat())
        if (nowMs <= item.startMs) return 0f
        return (nowMs - item.startMs) / dur
    }
    if (nowMs <= timeline[0].startMs) return 0f
    val lastIdx = timeline.size - 1
    val lastStart = timeline[lastIdx].startMs
    if (nowMs >= lastStart) {
        if (renderEndMs > lastStart) {
            val progress = ((nowMs - lastStart).toFloat() / (renderEndMs - lastStart)).coerceIn(0f, 1f)
            return lastIdx + progress * 2f
        }
        val itemDur = (timeline[lastIdx].endMs - timeline[lastIdx].startMs).toFloat()
        val gapDur = (lastStart - timeline[lastIdx - 1].startMs).toFloat()
        val stepDur = if (itemDur > 0f) itemDur else (if (gapDur > 0f) gapDur else 500f)
        val progress = (nowMs - lastStart).toFloat() / stepDur
        return lastIdx + min(progress, 1.8f)
    }
    for (i in 0 until timeline.size - 1) {
        val tStart = timeline[i].startMs
        val tEnd = timeline[i + 1].startMs
        if (nowMs >= tStart && nowMs < tEnd) {
            if (tEnd == tStart) return i.toFloat()
            return i + (nowMs - tStart).toFloat() / (tEnd - tStart)
        }
    }
    return lastIdx.toFloat()
}

/**
 * `getLineWordOffset`（`claddaghTimeline.ts:154-175`）：小数下标插值出当前的
 * 名义角偏移 —— 环随播放进度连续转动的驱动力。
 */
private fun claddaghWordOffset(
    angles: FloatArray,
    timeline: List<LyricGraphemeTiming.GraphemeTiming>,
    nowMs: Long,
    renderEndMs: Long,
): Float {
    if (angles.isEmpty() || timeline.isEmpty()) return 0f
    val lastIdx = angles.size - 1
    val frac = claddaghFractionalIndex(timeline, nowMs, renderEndMs)
    if (frac <= lastIdx) {
        val intPart = frac.toInt()
        val fracPart = frac - intPart
        val angleA = angles.getOrElse(intPart) { 0f }
        val angleB = angles.getOrElse(min(intPart + 1, lastIdx)) { 0f }
        return angleA + (angleB - angleA) * fracPart
    }
    val lastAngle = angles[lastIdx]
    val prevAngle = angles[max(0, lastIdx - 1)]
    val step = lastAngle - prevAngle
    return lastAngle + step * (frac - lastIdx)
}

/** `getLinePlaybackProgress`（`claddaghTimeline.ts:177-191`）。 */
private fun claddaghPlaybackProgress(
    timeline: List<LyricGraphemeTiming.GraphemeTiming>,
    nowMs: Long,
    renderEndMs: Long,
): Float {
    if (timeline.isEmpty()) return 0f
    if (timeline.size == 1) {
        val duration = max(1f, (renderEndMs - timeline[0].startMs).toFloat())
        return ((nowMs - timeline[0].startMs) / duration).coerceIn(0f, 1f)
    }
    val frac = claddaghFractionalIndex(timeline, nowMs, renderEndMs)
    return (frac / max(1, timeline.size - 1)).coerceIn(0f, 1f)
}

private fun DrawScope.drawCladdaghAxis(
    cx: Float,
    cy: Float,
    densityScale: Float,
    angleDeg: Float,
    color: Color,
) {
    val half = 150f * densityScale
    val rad = (angleDeg * PI / 180f).toFloat()
    val dx = cos(rad) * half
    val dy = sin(rad) * half
    drawLine(
        color = color.copy(alpha = 0.18f),
        start = Offset(cx - dx, cy - dy),
        end = Offset(cx + dx, cy + dy),
        strokeWidth = 1.2f * densityScale,
        cap = StrokeCap.Round,
    )
}

private fun DrawScope.drawCladdaghGlyph(
    layout: TextLayoutResult,
    centerX: Float,
    centerY: Float,
    rotate: Float,
    scale: Float,
    alpha: Float,
    color: Color,
    glow: Float,
    glowColor: Color,
    glowRadiusPx: Float,
    scaleDensity: Float,
) {
    val w = layout.size.width.toFloat()
    val h = layout.size.height.toFloat()
    val shadow = if (glow > 0.01f) {
        Shadow(
            color = glowColor.copy(alpha = 0.42f * (glow / 24f).coerceIn(0f, 1f)),
            blurRadius = glowRadiusPx,
        )
    } else {
        null
    }
    withTransform({
        translate(centerX, centerY)
        rotate(rotate, Offset.Zero)
        // 字号已经按 sp 写好，这里只叠行内相对缩放；不再乘 density，避免二次放大。
        scale(scale, scale, Offset.Zero)
    }) {
        drawText(
            textLayoutResult = layout,
            topLeft = Offset(-w / 2f, -h / 2f),
            color = color.copy(alpha = alpha),
            shadow = shadow,
        )
    }
}
