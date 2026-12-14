package dev.folia.player.ui.player.lyric.sonnet

import android.graphics.Paint
import android.graphics.Path
import android.graphics.Typeface
import androidx.compose.foundation.Canvas
import androidx.compose.runtime.Composable
import androidx.compose.runtime.State
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.blur
import androidx.compose.ui.unit.dp
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Paint as ComposePaint
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.Path as ComposePath
import androidx.compose.ui.graphics.painter.Painter
import androidx.compose.ui.graphics.vector.rememberVectorPainter
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalFontFamilyResolver
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import dev.folia.domain.lyrics.ParsedLyrics
import dev.folia.domain.lyrics.sonnet.SonnetCamera
import dev.folia.domain.lyrics.sonnet.SonnetCameraState
import dev.folia.domain.lyrics.sonnet.SonnetLayout
import dev.folia.domain.lyrics.sonnet.SonnetParagraph
import dev.folia.domain.lyrics.sonnet.SonnetParagraphKind
import dev.folia.domain.lyrics.sonnet.SonnetPlacement
import dev.folia.domain.lyrics.sonnet.SonnetProgram
import dev.folia.domain.lyrics.sonnet.SonnetProgramCompiler
import dev.folia.domain.lyrics.sonnet.SonnetRandom
import dev.folia.domain.lyrics.sonnet.SonnetRole
import dev.folia.domain.lyrics.sonnet.SonnetShotKind
import dev.folia.domain.lyrics.sonnet.SonnetTransitions
import dev.folia.domain.lyrics.sonnet.SonnetTuning
import dev.folia.domain.model.AnimationIntensity
import com.composables.icons.lucide.Flower
import com.composables.icons.lucide.Lucide
import com.composables.icons.lucide.Speaker
import dev.folia.domain.model.LyricStyleSettings
import dev.folia.player.ui.player.monet.toFontFamily
import dev.folia.player.ui.theme.FoliaColors
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin

/**
 * 商籁（sonnet）：海报式文字排版 + 原版装饰层 + 镜头。
 *
 * 上游默认 `postProcessEnabled=false`，画面主体是「逐词大字号排版 + 背景 MG + 固定几何 +
 * 粒子/主题图标 + 画框 + 镜头」，正是 Compose Canvas 能表达的部分；透明背景由 Compose 合成。
 *
 * 版式与装饰逐条对照上游：
 *  - 文字布局：`sonnetTypographyLayout` / `sonnetShotFlowLayouts`（七种镜头、editorial 五种变体、
 *    全局收放阶梯、0.48w/0.46h 安全区、竖排、装饰字副本）；
 *  - 背景：`sonnetSceneBuilder` 的 10% 蒙版 + 9 条 HUD 线 + `[ THEME ]` 标签；
 *  - 装饰：`sonnetBackgroundMgVariants`（HUD 变体）、`sonnetFixedGeoVariants`（固定几何）、
 *    `sonnetBackgroundDecor`（粒子）、`sonnetFrameDecor`（开放画框）、`sonnetIcons`（主题图标）、
 *    `sonnetGuides`（引导线）。
 *
 * 镜头作用在整块内容上（字、装饰同一变换），与上游 `shotContainer` 的父子关系一致。
 */
@Composable
fun SonnetLyrics(
    lyrics: ParsedLyrics?,
    clock: State<Long>,
    widthPx: Int,
    heightPx: Int,
    colors: FoliaColors,
    visuals: dev.folia.domain.model.MonetVisuals,
    settings: LyricStyleSettings,
    songKey: String,
    intensity: AnimationIntensity = AnimationIntensity.NORMAL,
    modifier: Modifier = Modifier,
) {
    val density = LocalDensity.current
    val fontFamily = visuals.lyricFontStyle.toFontFamily()
    val resolver = LocalFontFamilyResolver.current
    val typeface = remember(fontFamily) {
        runCatching {
            resolver.resolve(fontFamily, FontWeight(900), FontStyle.Normal).value as? Typeface
                ?: Typeface.DEFAULT_BOLD
        }.getOrElse { Typeface.DEFAULT_BOLD }
    }
    val program = remember(lyrics, songKey) {
        lyrics?.let { SonnetProgramCompiler.compile(it, songKey.ifEmpty { "sonnet" }) }
    }
    val tuning = remember { SonnetTuning() }
    val flowerPainter = rememberVectorPainter(Lucide.Flower)
    val speakerPainter = rememberVectorPainter(Lucide.Speaker)
    val widthDp = (widthPx / density.density).toDouble()
    val heightDp = (heightPx / density.density).toDouble()
    val themeAnimationScale = SonnetCamera.animationScale(
        when (intensity) {
            AnimationIntensity.CALM -> 0.65
            AnimationIntensity.CHAOTIC -> 1.35
            AnimationIntensity.NORMAL -> 1.0
        },
    )

    val activeInfo by remember(program, clock) {
        derivedStateOf {
            val p = program ?: return@derivedStateOf null
            val paragraph = activeParagraph(p, clock.value / 1000.0)
                ?: return@derivedStateOf null
            val paragraphIndex = p.paragraphs.indexOf(paragraph)
            ActiveInfo(
                paragraph,
                SonnetLayout.shotIndexAt(paragraph.shots, clock.value / 1000.0),
                paragraphIndex,
            )
        }
    }
    val active = activeInfo?.paragraph
    val shotIndex = activeInfo?.shotIndex ?: 0
    val paragraphIndex = activeInfo?.paragraphIndex ?: 0
    val shot = active?.shots?.getOrNull(shotIndex)

    // 原版 MG 素材计划：sceneSeed → shotSeed，HUD / geo / fixedGeo / 粒子与主题图标。
    val mgPlan = remember(
        program?.seed, shot?.kind, paragraphIndex, shotIndex, widthDp, heightDp,
        colors.primary, colors.secondary,
    ) {
        if (program == null || shot == null) {
            null
        } else {
            SonnetMgPlanner.build(
                kind = shot.kind,
                programSeed = program.seed,
                paragraphIndex = paragraphIndex,
                shotIndex = shotIndex,
                widthDp = widthDp,
                heightDp = heightDp,
                primary = colors.primary,
                secondary = colors.secondary,
            )
        }
    }

    val paint = remember(typeface) {
        Paint(Paint.ANTI_ALIAS_FLAG).apply {
            this.typeface = typeface
            isSubpixelText = true
            textAlign = Paint.Align.LEFT
        }
    }
    val labelPaint = remember(typeface) {
        Paint(Paint.ANTI_ALIAS_FLAG).apply {
            this.typeface = typeface
            isSubpixelText = true
            textSize = 13f * density.density
            letterSpacing = 0.25f
            textAlign = Paint.Align.LEFT
        }
    }

    // 上游 sceneSeed 只由 programSeed 与段落序号决定；MG 层的 shotSeed 在 planner 里再 + shotIndex*97。
    val sceneHash = remember(program?.seed, paragraphIndex) {
        if (program == null) 0L else SonnetRandom.hash("${program.seed}:sonnet-p$paragraphIndex")
    }
    val sceneSeed = (sceneHash xor (sceneHash ushr 32)).toInt()
    val placements = remember(program, active, shot, widthPx, heightPx, density, tuning, typeface) {
        if (program == null || shot == null) {
            emptyList()
        } else {
            SonnetLayout.placements(
                shot = shot,
                lines = program.lines,
                widthDp = widthDp,
                heightDp = heightDp,
                tuning = tuning,
                measureText = { text, fontDp ->
                    paint.textSize = (fontDp * density.density).toFloat()
                    (paint.measureText(text) / density.density).toDouble()
                },
            )
        }
    }

    // 引导线与开放画框：每个非装饰 segment 一套；坐标相对 placement 中心。
    val guideInstances = remember(placements, sceneHash) {
        placements.filter { it.role != SonnetRole.DECORATION }.mapIndexed { index, placement ->
            SonnetGuideInstance(placement, (sceneHash + index * 97L).toInt())
        }
    }
    val frameInstances = remember(placements, sceneHash, widthDp, heightDp, shot) {
        if (shot == null) {
            emptyList()
        } else {
            placements.filter { it.role != SonnetRole.DECORATION }.mapIndexedNotNull { index, placement ->
                SonnetFrameDecor.create(
                    placement = placement,
                    seed = (sceneHash + index * 193L).toInt(),
                    width = widthDp,
                    height = heightDp,
                    shotStartTime = shot.start,
                    shotEndTime = shot.end,
                )
            }
        }
    }

    // 文字背后的固定几何：上游 buildSonnetTextFixedGeo（每段按 textSeed 概率生成，与开放画框互斥）。
    val textBgPlans = remember(
        placements, active?.kind, widthDp, heightDp,
        colors.primary, colors.secondary, colors.accent, tuning.showFixedGeo,
    ) {
        if (shot == null || !tuning.showFixedGeo || tuning.showOnlyText) {
            emptyList()
        } else {
            placements.mapNotNull { placement ->
                if (placement.role == SonnetRole.DECORATION || !placement.segment.wordLike || placement.glyphs.isEmpty()) {
                    return@mapNotNull null
                }
                val textSeed = placement.segment.text.sumOf { it.code } + placement.segmentIndex * 13
                val isChorusEffect = active?.kind == SonnetParagraphKind.CHORUS || (textSeed % 100) < 35
                val shapeThreshold = if (isChorusEffect) 26 else 15
                val hasFrameDecor = SonnetFrameDecor.resolveSpec(placement.segment).applied
                if ((textSeed % 100) >= shapeThreshold || hasFrameDecor) return@mapNotNull null
                val plan = SonnetTextFixedGeo.build(
                    seed = textSeed,
                    isChorusEffect = isChorusEffect,
                    fontSize = placement.fontDp,
                    layoutWidth = widthDp,
                    primary = colors.primary,
                    secondary = colors.secondary,
                    accent = colors.accent,
                )
                val first = placement.glyphs.first()
                SonnetTextBgPlan(
                    placement = placement,
                    graphics = plan.graphics,
                    extraRotation = plan.rotation,
                    startTime = first.startTime,
                    settleTime = first.settleTime,
                    zDepth = -0.5 - (textSeed % 5) * 0.1,
                    emphasis = placement.role == SonnetRole.HERO || placement.role == SonnetRole.SEMI_HERO,
                )
            }
        }
    }

    // fast-blur 转场的图层模糊：真正应用上游的 blur 半径（glitch 仍在图层侧待接）。
    val transitionBlur by remember(program, activeInfo, tuning.enableTransitions) {
        derivedStateOf {
            val p = program ?: return@derivedStateOf 0f
            val info = activeInfo ?: return@derivedStateOf 0f
            val frame = SonnetTransitions.sceneFrame(
                program = p,
                paragraphIndex = info.paragraphIndex,
                visibleShotIndex = info.shotIndex,
                time = clock.value / 1000.0,
                enabled = tuning.enableTransitions,
            )
            if (frame.blur > 0.01) frame.blur.toFloat() else 0f
        }
    }
    val sceneModifier = if (transitionBlur > 0.01f) modifier.blur(transitionBlur.dp) else modifier
    Canvas(sceneModifier) {
        val now = clock.value / 1000.0
        val accent = colors.accent
        val primary = colors.primary
        val secondary = colors.secondary
        val bg = colors.background

        val showOnlyText = tuning.showOnlyText
        val showMg = !showOnlyText && tuning.showBackgroundMg
        // 场景底：10% 主题色蒙版（上游 shouldDrawSonnetSceneBackdrop / sceneBackgroundLayer）。
        if (showMg) {
            drawRect(bg.copy(alpha = 0.10f), size = size)
        }
        if (showMg) {
            drawSceneStatic(
                primary = primary,
                secondary = secondary,
                accent = accent,
                widthPx = widthPx.toFloat(),
                heightPx = heightPx.toFloat(),
                density = density.density,
                seed = sceneHash,
                mgDensity = tuning.mgDensity,
            )
        }

        if (active == null || shot == null) {
            if (!showOnlyText && tuning.outerFrameMode == "full") {
                drawOuterFrame(primary, widthPx.toFloat(), heightPx.toFloat(), density.density)
            }
            return@Canvas
        }
        // 原版段落/镜头转场：fast-blur / mono-glitch / camera-pull 共用一套时间函数；
        // 当前渲染先应用 alpha（模糊与撕裂后续在图层侧补）。
        val transition = program?.let {
            SonnetTransitions.sceneFrame(
                program = it,
                paragraphIndex = paragraphIndex,
                visibleShotIndex = shotIndex,
                time = now,
                enabled = tuning.enableTransitions,
            )
        }
        val alpha = (transition?.alpha ?: 1.0).toFloat()
        if (alpha <= 0.002f) {
            if (!showOnlyText && tuning.outerFrameMode == "full") {
                drawOuterFrame(primary, widthPx.toFloat(), heightPx.toFloat(), density.density)
            }
            return@Canvas
        }

        // 镜头状态完全按上游 `updateSonnetShot`：基础位置（0.5/0.48 + 镜头偏移）、
        // hero 作为 pivot、焦点跟踪、间隙漂移、揭示后的呼吸。
        val camera = SonnetCamera.state(
            shot = shot,
            shotIndex = shotIndex,
            placements = placements,
            time = now,
            widthDp = widthDp,
            heightDp = heightDp,
            tuning = tuning,
            themeAnimationScale = themeAnimationScale,
        )
        val cx = widthPx / 2f
        val cy = heightPx / 2f
        val paintAlpha = 255

        // 上游 `updateTime`：rawProgress 覆盖该 shot 的歌词时长；最后一 cue 之外再至少
        // 铺到 95% 的镜头时长，避免长音时 MG 早早画完僵住。
        val lastCueStart = placements.asSequence()
            .filter { it.role != SonnetRole.DECORATION && it.glyphs.isNotEmpty() }
            .map { it.segment.start }
            .maxOrNull()
        val targetFinish = minOf(
            shot.end,
            maxOf(lastCueStart ?: shot.start, shot.start + (shot.end - shot.start) * 0.95),
        )
        val drawDuration = maxOf(1.0, targetFinish - shot.start)
        val mgProgress = ((now - shot.start) / drawDuration).coerceIn(0.0, 1.0)

        val needLayer = alpha < 0.999f
        if (needLayer) {
            drawContext.canvas.saveLayer(
                Rect(0f, 0f, widthPx.toFloat(), heightPx.toFloat()),
                ComposePaint().apply { this.alpha = (alpha * 255).toInt().coerceIn(0, 255) / 255f },
            )
        }
        // 子节点坐标以布局中心为 0；容器按下式变换：pos + R*S*(child - pivot)。
        withTransform({
            translate((camera.positionX * density.density).toFloat(), (camera.positionY * density.density).toFloat())
            rotate((camera.rotation * 180.0 / PI).toFloat())
            scale(camera.scale.toFloat(), camera.scale.toFloat())
            translate((-camera.pivotX * density.density).toFloat(), (-camera.pivotY * density.density).toFloat())
        }) {
            // 原版 MG 素材层（geo → fixedGeo → bg → 粒子/主题图标）在场景中心坐标系。
            mgPlan?.let { plan ->
                drawSonnetMgLayers(
                    plan = plan,
                    rawProgress = mgProgress,
                    density = density.density,
                    now = now,
                    shotStart = shot.start,
                    shotEnd = shot.end,
                    camera = camera,
                    widthDp = widthDp,
                    heightDp = heightDp,
                    flower = flowerPainter,
                    speaker = speakerPainter,
                    colors = colors,
                    tuning = tuning,
                )
            }
            // 原版引导线：在镜头容器内、原点平移到 placement 中心；默认不旋转。
            if (!showOnlyText && tuning.showGuide) {
                guideInstances.forEach { guide ->
                    if (now >= guide.startTime && now <= guide.endTime) {
                        val progress = ((now - guide.startTime) / maxOf(0.001, guide.endTime - guide.startTime))
                            .coerceIn(0.0, 1.0)
                        withTransform({
                            translate(
                                (guide.placement.centerX * density.density).toFloat(),
                                (guide.placement.centerY * density.density).toFloat(),
                            )
                        }) {
                            guide.draw(
                                scope = this,
                                progress = progress,
                                density = density.density,
                                secondary = secondary,
                                accent = accent,
                            )
                        }
                    }
                }
            }
            // 原版开放画框：文字之前绘制；跟随 showFixedGeo 与 showOnlyText。
            if (!showOnlyText && tuning.showFixedGeo) {
                frameInstances.forEach { frame ->
                    if (now >= frame.startTime) {
                        val progress = ((now - frame.startTime) / maxOf(0.001, frame.endTime - frame.startTime))
                            .coerceIn(0.0, 1.0)
                        if (progress > 0.0) {
                            withTransform({
                                translate(
                                    (frame.placement.centerX * density.density).toFloat(),
                                    (frame.placement.centerY * density.density).toFloat(),
                                )
                                rotate(frame.placement.rotation.toFloat())
                            }) {
                                frame.draw(
                                    scope = this,
                                    progress = progress,
                                    density = density.density,
                                    primary = primary,
                                    secondary = secondary,
                                    accent = accent,
                                )
                            }
                        }
                    }
                }
            }
            if (!showOnlyText && tuning.showFixedGeo) {
                drawTextBgShapes(
                    plans = textBgPlans,
                    now = now,
                    density = density.density,
                    motionScale = camera.motionScale,
                    cameraFrameX = camera.frameX,
                    cameraFrameY = camera.frameY,
                    cameraIntensity = camera.cameraIntensity,
                    widthPx = widthPx,
                    heightPx = heightPx,
                    shotKind = shot.kind,
                )
            }
            placements.forEach { placement ->
                if (placement.role == SonnetRole.DECORATION && !tuning.showGiantDecorativeText) {
                    return@forEach
                }
                drawPlacement(
                    placement = placement,
                    now = now,
                    density = density.density,
                    paint = paint,
                    primary = primary,
                    accent = accent,
                    alpha = paintAlpha,
                    motionScale = camera.motionScale,
                    platformShotKind = shot.kind,
                    cameraFrameX = camera.frameX,
                    cameraFrameY = camera.frameY,
                    cameraIntensity = camera.cameraIntensity,
                    canvasWidth = widthPx,
                    canvasHeight = heightPx,
                    shotDuration = shot.end - shot.start,
                )
            }
        }
        if (needLayer) drawContext.canvas.restore()
        if (!showOnlyText && tuning.outerFrameMode == "full") {
            drawOuterFrame(primary, widthPx.toFloat(), heightPx.toFloat(), density.density)
            drawThemeLabel(labelPaint, primary, density.density, heightPx)
        }
    }
}

/** 当前段落 + 镜头下标；只在切换时变化。 */
private data class ActiveInfo(
    val paragraph: SonnetParagraph,
    val shotIndex: Int,
    val paragraphIndex: Int,
)

private fun activeParagraph(program: SonnetProgram, time: Double): SonnetParagraph? {
    if (program.paragraphs.isEmpty()) return null
    var current: SonnetParagraph? = null
    for (paragraph in program.paragraphs) {
        if (paragraph.start <= time) current = paragraph
    }
    return current ?: program.paragraphs.first()
}

// ─── 文字 ────────────────────────────────────────────────────────

private data class SonnetTextBgPlan(
    val placement: SonnetPlacement,
    val graphics: SonnetGraphics,
    val extraRotation: Double,
    val startTime: Double,
    val settleTime: Double,
    val zDepth: Double,
    val emphasis: Boolean,
)

/** 文字背后的固定几何（上游 `bgGlyph`）：跟随首字入场、视差、深度缩放，整件静态。 */
private fun DrawScope.drawTextBgShapes(
    plans: List<SonnetTextBgPlan>,
    now: Double,
    density: Float,
    motionScale: Double,
    cameraFrameX: Double,
    cameraFrameY: Double,
    cameraIntensity: Double,
    widthPx: Int,
    heightPx: Int,
    shotKind: SonnetShotKind,
) {
    plans.forEach { plan ->
        val p = resolveGlyphProgress(plan.startTime, plan.settleTime, now)
        if (now < plan.startTime) return@forEach
        val coreAlpha = 0.16 + p * 0.84
        if (coreAlpha <= 0.002) return@forEach
        val baseScale = if (plan.emphasis && shotKind == SonnetShotKind.TYPE_IMPACT) {
            0.52 + p * 0.48
        } else {
            0.86 + p * 0.14
        }
        val offset = (1 - p) * motionScale
        val depthScale = 1 + plan.zDepth * 0.45
        val parallaxX = cameraFrameX * widthPx * cameraIntensity * plan.zDepth * 2.5
        val parallaxY = cameraFrameY * heightPx * cameraIntensity * plan.zDepth * 2.5
        val x = ((plan.placement.centerX + plan.placement.enterX * offset) * density + parallaxX).toFloat()
        val y = ((plan.placement.centerY + plan.placement.enterY * offset) * density + parallaxY).toFloat()
        val scaleF = (baseScale * depthScale).toFloat()
        withTransform({
            translate(x, y)
            rotate((plan.placement.rotation * 180.0 / PI).toFloat())
            scale(scaleF, scaleF, pivot = Offset.Zero)
        }) {
            plan.graphics.draw(
                scope = this,
                rawProgress = 1.0,
                density = density,
                rotation = plan.extraRotation,
                layerAlpha = coreAlpha.toFloat(),
            )
        }
    }
}

private fun DrawScope.drawPlacement(
    placement: SonnetPlacement,
    now: Double,
    density: Float,
    paint: Paint,
    primary: Color,
    accent: Color,
    alpha: Int,
    motionScale: Double,
    platformShotKind: SonnetShotKind,
    cameraFrameX: Double,
    cameraFrameY: Double,
    cameraIntensity: Double,
    canvasWidth: Int,
    canvasHeight: Int,
    shotDuration: Double,
) {
    if (placement.glyphs.isEmpty()) return
    val fontPx = placement.fontDp.toFloat() * density
    if (fontPx < 1f) return
    val isDecoration = placement.role == SonnetRole.DECORATION
    val emphasis = placement.role == SonnetRole.HERO || placement.role == SonnetRole.SEMI_HERO
    val glowColor = if (emphasis) primary else accent
    val bodyColor = if (isDecoration) accent else primary
    paint.textAlign = Paint.Align.LEFT
    paint.style = if (isDecoration) Paint.Style.STROKE else Paint.Style.FILL
    if (isDecoration) paint.strokeWidth = (fontPx * 0.006f).coerceIn(1f, 8f)
    paint.clearShadowLayer()
    if (!isDecoration) {
        paint.color = bodyColor.toArgb()
        paint.setShadowLayer(
            max(12f, fontPx * 0.18f),
            0f,
            0f,
            withAlpha(glowColor.toArgb(), 0.30f),
        )
    } else {
        paint.color = accent.toArgb()
    }

    // 半英雄回声：沿排版法线偏移的两层空心副本，只在入场最初一小段出现。
    val ghostDuration = min(0.7, max(0.4, shotDuration * 0.12 + 0.1))
    val ghostSide = if ((placement.segment.text.hashCode() and 1) == 0) 1 else -1
    val ghostSpread = fontPx * 0.85f
    val ghostNormalX: Float
    val ghostNormalY: Float
    if (placement.vertical) {
        ghostNormalX = 1f
        ghostNormalY = 0f
    } else {
        ghostNormalX = 0f
        ghostNormalY = 1f
    }

    placement.glyphs.forEachIndexed { glyphIndex, glyph ->
        val p = resolveGlyphProgress(glyph.startTime, glyph.settleTime, now)
        val waiting = now < glyph.startTime
        val coreAlpha = if (waiting) 0.0 else 0.16 + p * 0.84
        if (coreAlpha <= 0.002) return@forEachIndexed
        val scale = if (emphasis && platformShotKind == SonnetShotKind.TYPE_IMPACT) {
            0.52 + p * 0.48
        } else {
            0.86 + p * 0.14
        }
        val offset = (1 - p) * motionScale
        val depth = glyph.zDepth
        val depthScale = 1 + depth * 0.45
        val parallaxX = cameraFrameX * canvasWidth * cameraIntensity * depth * 2.5
        val parallaxY = cameraFrameY * canvasHeight * cameraIntensity * depth * 2.5
        val x = ((glyph.baseX + glyph.enterX * offset) * density).toFloat() + parallaxX.toFloat()
        val y = ((glyph.baseY + glyph.enterY * offset) * density).toFloat() + parallaxY.toFloat()
        val rotation = (placement.rotation + glyph.entryRotation * offset).toFloat()
        val scaleF = (scale * depthScale).toFloat()
        // 上游装饰字是「外层 wrapper alpha=coreAlpha × 内层 Text alpha=0.2」，
        // 所以巨大空心字只有 20% 的存在感；之前漏乘 0.2，才会压得正文看不清。
        val decorationAlpha = if (isDecoration) 0.2f else 1f
        val glyphAlpha = (alpha * coreAlpha * decorationAlpha).toInt().coerceIn(0, 255)
        if (glyphAlpha <= 2) return@forEachIndexed

        // Chromatic aberration：入场时沿对角分离，随后收回到很小的基础偏移。
        if (!isDecoration) {
            val caOffset = (fontPx * if (emphasis) 0.025f else 0.010f) *
                (1f - SonnetCamera.easeInOut(p).toFloat() * 0.8f)
            drawGlyphLayer(
                paint, glyph.char, x - caOffset, y + caOffset * 0.5f, fontPx, x, y,
                rotation, scaleF, (glyphAlpha * if (emphasis) 0.8f else 0.5f).toInt(),
                0xFF00FFFF.toInt(),
            )
            drawGlyphLayer(
                paint, glyph.char, x + caOffset, y - caOffset * 0.5f, fontPx, x, y,
                rotation, scaleF, (glyphAlpha * if (emphasis) 0.8f else 0.5f).toInt(),
                0xFFFF0044.toInt(),
            )
        }

        // 半英雄回声（在上游是 wrapper 内的空心副本）。
        if (placement.role == SonnetRole.SEMI_HERO) {
            val ghostProgress = SonnetCamera.clamp01((now - glyph.startTime) / ghostDuration)
            if (ghostProgress > 0.0 && ghostProgress < 1.0) {
                val envelope = if (ghostProgress <= 0.2) {
                    ghostProgress / 0.2
                } else {
                    (1 - (ghostProgress - 0.2) / 0.8).let { it * it }
                }
                val spread = ((1 - (1 - ghostProgress).let { it * it * it }) * ghostSpread).toFloat()
                val ghostPaintStyle = paint.style
                val ghostStroke = paint.strokeWidth
                val ghostColor = paint.color
                paint.style = Paint.Style.STROKE
                paint.strokeWidth = (fontPx * 0.006f).coerceIn(1f, 8f)
                paint.color = glowColor.toArgb()
                paint.clearShadowLayer()
                for (layer in 1..2) {
                    val factor = if (layer == 1) 1f else 1.7f
                    val dirX = ghostNormalX * ghostSide * factor * spread
                    val dirY = ghostNormalY * ghostSide * factor * spread
                    val baseAlpha = if (layer == 1) 0.3f else 0.16f
                    paint.alpha = (alpha * envelope * baseAlpha).toInt().coerceIn(0, 255)
                    drawGlyphLayer(
                        paint, glyph.char, x + dirX, y + dirY, fontPx, x + dirX, y + dirY,
                        rotation, scaleF, paint.alpha, glowColor.toArgb(),
                    )
                }
                paint.style = ghostPaintStyle
                paint.strokeWidth = ghostStroke
                paint.color = ghostColor
                paint.setShadowLayer(
                    max(12f, fontPx * 0.18f), 0f, 0f, withAlpha(glowColor.toArgb(), 0.30f),
                )
            }
        }

        drawGlyphLayer(
            paint, glyph.char, x, y, fontPx, x, y,
            rotation, scaleF, glyphAlpha, bodyColor.toArgb(),
        )
    }
    paint.alpha = 255
    paint.clearShadowLayer()
    paint.style = Paint.Style.FILL
    paint.xfermode = null
}

/** 画一个已定位、已旋转/缩放的字符（局部坐标以字符中心为原点）。 */
private fun DrawScope.drawGlyphLayer(
    paint: Paint,
    char: String,
    drawX: Float,
    drawY: Float,
    fontPx: Float,
    centerX: Float,
    centerY: Float,
    rotation: Float,
    scale: Float,
    alpha: Int,
    color: Int,
) {
    if (alpha <= 2) return
    paint.textSize = fontPx
    paint.color = color
    paint.alpha = alpha
    val measured = paint.measureText(char)
    drawIntoCanvas { canvas ->
        val native = canvas.nativeCanvas
        native.save()
        native.translate(centerX, centerY)
        native.rotate((rotation * 180.0 / PI).toFloat())
        native.scale(scale, scale)
        native.drawText(char, -measured / 2f, fontPx * 0.35f, paint)
        native.restore()
    }
    paint.alpha = 255
}

private fun resolveGlyphProgress(startTime: Double, settleTime: Double, time: Double): Double {
    val p = SonnetCamera.clamp01((time - startTime) / max(0.08, settleTime - startTime))
    return SonnetCamera.easeExpoOut(p)
}

private fun withAlpha(color: Int, alpha: Float): Int =
    (color and 0x00FFFFFF) or ((alpha.coerceIn(0f, 1f) * 255).toInt() shl 24)

// ─── 背景 / 装饰 ────────────────────────────────────────────────

private fun DrawScope.drawSceneStatic(
    primary: Color,
    secondary: Color,
    accent: Color,
    widthPx: Float,
    heightPx: Float,
    density: Float,
    seed: Long,
    mgDensity: Double = 1.0,
) {
    // 上游 sceneBackgroundLayer：density = round(4 + mgDensity*5)，默认 9 条。
    val count = Math.round(4.0 + mgDensity * 5.0).toInt().coerceAtLeast(0)
    for (index in 0 until count) {
        val x = (((seed + index * 97L) % 997L) / 997.0 * (widthPx / density)).toFloat() * density
        val y = (((seed + index * 193L) % 991L) / 991.0 * (heightPx / density)).toFloat() * density
        val length = (32.0 + ((seed + index * 43L) % 180L)) * density
        drawLine(
            color = (if (index % 2 != 0) secondary else accent).copy(alpha = (0.12f + (index % 4) * 0.04f)),
            start = Offset(x, y),
            end = Offset(min(widthPx, x + length.toFloat()), y),
            strokeWidth = (if (index % 3 == 0) 2f else 1f) * density,
        )
    }
}

/** 原版 MG 素材层：geo → fixedGeo → bg → 粒子/主题图标，全部在镜头中心坐标系里。 */
private fun DrawScope.drawSonnetMgLayers(
    plan: SonnetMgPlan,
    rawProgress: Double,
    density: Float,
    now: Double,
    shotStart: Double,
    shotEnd: Double,
    camera: SonnetCameraState,
    widthDp: Double,
    heightDp: Double,
    flower: Painter,
    speaker: Painter,
    colors: FoliaColors,
    tuning: SonnetTuning,
) {
    val showOnlyText = tuning.showOnlyText
    // 上游顺序：geo 先加，fixedGeo 次之，bg 再上，粒子最后。
    if (!showOnlyText && tuning.showBackgroundMg) {
        plan.geo?.draw(this, rawProgress, density, rotation = plan.geoRotation)
    }
    if (!showOnlyText && tuning.showFixedGeo) {
        plan.fixedGeo.forEach { part ->
            // fixedGeo 直立：抵消镜头容器旋转。
            part.draw(this, rawProgress, density, rotation = -camera.rotation)
        }
    }
    if (!showOnlyText && tuning.showBackgroundMg) {
        plan.bg.draw(this, rawProgress, density)
    }
    if (showOnlyText || !tuning.showBackgroundDecor) return

    // 粒子层有独立视差、自转与缩放；图标在其上再叠加逐图标入场。
    val parallaxX = camera.frameX * widthDp * camera.cameraIntensity * 0.4
    val parallaxY = camera.frameY * heightDp * camera.cameraIntensity * 0.4
    val particleScale = 1.0 + (camera.frameScale - 1.0) * 0.3
    val swim = (now - shotStart) * 0.05
    withTransform({
        translate((parallaxX * density).toFloat(), (parallaxY * density).toFloat())
        rotate((swim * 180.0 / PI).toFloat())
        scale(particleScale.toFloat(), particleScale.toFloat(), pivot = Offset.Zero)
    }) {
        drawDecorParticles(
            plan = plan.decor,
            now = now,
            shotStart = shotStart,
            shotEnd = shotEnd,
            density = density,
            flower = flower,
            speaker = speaker,
            colors = colors,
        )
    }
}

private fun DrawScope.drawDecorParticles(
    plan: SonnetDecorPlan,
    now: Double,
    shotStart: Double,
    shotEnd: Double,
    density: Float,
    flower: Painter,
    speaker: Painter,
    colors: FoliaColors,
) {
    val iconCount = plan.particles.count { it.graphics == null }
    var iconOrdinal = 0
    val sceneDuration = maxOf(0.01, shotEnd - shotStart)
    plan.particles.forEach { particle ->
        val graphics = particle.graphics
        if (graphics != null) {
            withTransform({
                translate((particle.x * density).toFloat(), (particle.y * density).toFloat())
                rotate((particle.rotation * 180.0 / PI).toFloat())
            }) {
                // 粒子形状是静态 Graphics（上游不是 AnimatedGraphics），直接整件画出。
                graphics.draw(this, 1.0, density)
            }
            return@forEach
        }
        // 主题图标：上游 buildSonnetBackgroundDecor 先按粒子序放 Sprite，再在
        // buildSonnetShotMg 末尾按 iconAnimations 顺序重算 entryPhase。
        val phase = if (iconCount <= 1) 0.12 else {
            val index = iconOrdinal.coerceIn(0, iconCount - 1)
            0.04 + (index.toDouble() / (iconCount - 1)) * 0.82
        }
        iconOrdinal += 1
        val entryDuration = minOf(
            maxOf(0.01, particle.iconPreferredDuration),
            maxOf(0.08, sceneDuration * 0.18),
            sceneDuration,
        )
        val entryDelay = phase.coerceIn(0.0, 1.0) * maxOf(0.0, sceneDuration - entryDuration)
        val entryProgress = ((now - shotStart - entryDelay) / entryDuration).coerceIn(0.0, 1.0)
        val entryEased = 1.0 - Math.pow(1.0 - entryProgress, 3.0)
        val loopPulse = (sin((now - shotStart) * PI * 0.7 + particle.iconPhase) + 1.0) * 0.5
        val alpha = minOf(1.0, particle.iconBaseAlpha * entryEased * (0.72 + loopPulse * 0.03))
        if (alpha <= 0.004) return@forEach
        val scale = (0.72 + entryEased * 0.28) * (1.0 + loopPulse * 0.025)
        val icon = if (particle.iconIndex % 2 == 0) flower else speaker
        // 上游 iconTextures 的颜色按 [accent, secondary, primary] 轮转。
        val color = when (particle.iconIndex % 3) {
            0 -> colors.accent
            1 -> colors.secondary
            else -> colors.primary
        }
        drawLucide(
            painter = icon,
            cx = (particle.x * density).toFloat(),
            cy = (particle.y * density).toFloat(),
            size = (particle.iconSize * scale * density).toFloat(),
            color = color,
            rotation = particle.rotation.toFloat(),
            alpha = alpha.toFloat(),
        )
    }
}

private fun DrawScope.drawOuterFrame(primary: Color, widthPx: Float, heightPx: Float, density: Float) {
    val padX = max(30f * density, widthPx * 0.05f)
    val padY = max(30f * density, heightPx * 0.05f)
    val stroke = 1f * density
    drawRect(primary.copy(alpha = 0.8f), Offset(padX, padY), Size(30f * density, 4f * density))
    drawLine(primary.copy(alpha = 0.5f), Offset(padX, padY + 16f * density), Offset(padX, padY + 120f * density), stroke)
    drawRect(primary.copy(alpha = 0.8f), Offset(widthPx - padX - 4f * density, heightPx - padY - 16f * density), Size(4f * density, 16f * density))
    drawLine(primary.copy(alpha = 0.5f), Offset(widthPx - padX - 160f * density, heightPx - padY), Offset(widthPx - padX - 20f * density, heightPx - padY), stroke)
    drawLine(primary.copy(alpha = 0.5f), Offset(widthPx - padX, heightPx - padY - 180f * density), Offset(widthPx - padX, heightPx - padY - 30f * density), stroke)
    drawCross(widthPx - padX, padY + 20f * density, 6f * density, primary.copy(alpha = 0.55f), density)
    val dx = padX
    val dy = heightPx - padY
    val diamond = 4f * density
    drawLine(primary.copy(alpha = 0.7f), Offset(dx, dy - diamond), Offset(dx + diamond, dy), stroke)
    drawLine(primary.copy(alpha = 0.7f), Offset(dx + diamond, dy), Offset(dx, dy + diamond), stroke)
    drawLine(primary.copy(alpha = 0.7f), Offset(dx, dy + diamond), Offset(dx - diamond, dy), stroke)
    drawLine(primary.copy(alpha = 0.7f), Offset(dx - diamond, dy), Offset(dx, dy - diamond), stroke)
}

/** 左下角竖排 `[ THEME ]` 标签（上游 alpha 0.2、字号 14、字距 4）。 */
private fun DrawScope.drawThemeLabel(
    paint: Paint,
    primary: Color,
    density: Float,
    heightPx: Int,
) {
    // 上游这里是 `[ THEME ] <主题名>`；本端主题没有对外显示名，用固定厂牌字代替，
    // 不拿歌名冒充主题名（长标题会沿着左边竖排铺满整屏）。
    val label = "[ FOLIA ]"
    paint.color = primary.toArgb()
    paint.alpha = (255 * 0.20f).toInt()
    val x = 20f * density
    val y = heightPx - 20f * density
    drawIntoCanvas { canvas ->
        canvas.nativeCanvas.save()
        canvas.nativeCanvas.rotate(-90f, x, y)
        canvas.nativeCanvas.drawText(label, x, y, paint)
        canvas.nativeCanvas.restore()
    }
    paint.alpha = 255
}

// ─── 形状工具 ────────────────────────────────────────────────────

private fun DrawScope.drawCross(x: Float, y: Float, size: Float, color: Color, density: Float) {
    drawLine(color, Offset(x - size, y), Offset(x + size, y), 1f * density)
    drawLine(color, Offset(x, y - size), Offset(x, y + size), 1f * density)
}

private fun DrawScope.drawLucide(
    painter: Painter,
    cx: Float,
    cy: Float,
    size: Float,
    color: Color,
    rotation: Float,
    alpha: Float,
) {
    rotate((rotation * 180.0 / PI).toFloat(), Offset(cx, cy)) {
        withTransform({ translate(cx - size / 2f, cy - size / 2f) }) {
            with(painter) {
                draw(Size(size, size), alpha, ColorFilter.tint(color))
            }
        }
    }
}

