package dev.folia.player.ui.player.lyric.sonnet

import android.graphics.Paint
import android.os.Build
import android.graphics.Path
import android.graphics.Typeface
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.BlurEffect
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.ColorMatrix
import androidx.compose.ui.graphics.RenderEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.TileMode
import androidx.compose.ui.graphics.asComposePath
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.layer.GraphicsLayer
import androidx.compose.ui.graphics.layer.CompositingStrategy
import androidx.compose.ui.graphics.Path as ComposePath
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.graphics.layer.drawLayer
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.graphics.rememberGraphicsLayer
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalFontFamilyResolver
import androidx.compose.ui.viewinterop.AndroidView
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
import dev.folia.domain.lyrics.sonnet.SonnetPostProfile
import dev.folia.domain.lyrics.sonnet.SonnetProgramCompiler
import dev.folia.domain.lyrics.sonnet.SonnetRandom
import dev.folia.domain.lyrics.sonnet.SonnetRole
import dev.folia.domain.lyrics.sonnet.SonnetSegment
import dev.folia.domain.lyrics.sonnet.SonnetShot
import dev.folia.domain.lyrics.sonnet.SonnetShotKind
import dev.folia.domain.lyrics.sonnet.SonnetTransitions
import dev.folia.domain.lyrics.sonnet.SonnetTransitionFrame
import dev.folia.domain.lyrics.sonnet.SonnetTuning
import dev.folia.domain.lyrics.style.WordColoring
import dev.folia.domain.model.AnimationIntensity
import dev.folia.domain.model.WordColor
import java.util.IdentityHashMap
import dev.folia.domain.model.LyricRenderQuality
import dev.folia.domain.model.LyricStyleSettings
import dev.folia.player.ui.player.lyric.hanabi.HanabiLucide
import dev.folia.player.ui.player.monet.toFontFamily
import dev.folia.player.ui.theme.FoliaColors
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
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
    wordColors: List<WordColor> = emptyList(),
    songKey: String,
    intensity: AnimationIntensity = AnimationIntensity.NORMAL,
    /** 主题 lyricsIcons（上游 `sonnetIconTextures` 的图集来源；空时按上游回退单朵花）。 */
    lyricsIcons: List<String> = emptyList(),
    /** 全局渲染分辨率与抗锯齿（由 LyricStage 透传，乘在 textureResolution 上）。 */
    lyricRenderQuality: LyricRenderQuality = LyricRenderQuality.DEFAULT,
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
    // 歌词编译（ICU 分词 + 段落/镜头切分）放到后台线程，并且保留上一首已编译好的节目：
    // 切歌解析/编译期间继续显示旧场景，完成后由下面的换歌遮盖接替，主线程不再被编译卡住。
    val compiled by produceState<SonnetCompiledProgram?>(null, lyrics, songKey) {
        val targetLyrics = lyrics
        val targetKey = songKey
        val compiledProgram = if (targetLyrics == null) {
            null
        } else {
            withContext(Dispatchers.Default) {
                SonnetProgramCompiler.compile(targetLyrics, targetKey.ifEmpty { "sonnet" })
            }
        }
        value = SonnetCompiledProgram(compiledProgram, targetKey)
    }
    var displayed by remember { mutableStateOf<SonnetCompiledProgram?>(null) }
    // 后台编译期间 `compiled` 保留旧值，完成后才更新：画面一直有节目可画，不会出现空帧。
    // 这里直接切到新节目，不再叠上游那层「主题底色全屏遮盖」——深色主题下它本身就是一次黑闪。
    LaunchedEffect(compiled) {
        compiled?.let { displayed = it }
    }
    val program = displayed?.program
    // 关键词着色按「整行区间 × 每个语义段的字符区间」相交，避免分词比关键词粗时（如「星光」vs「光」）漏色。
    val keywordColors = remember(program, wordColors, visuals.keywordColoringEnabled) {
        sonnetKeywordColors(program, wordColors, visuals.keywordColoringEnabled)
    }
    val tuning = remember(settings) { settings.toSonnetTuning() }
    // 主题图标：上游 `loadSonnetIconNames` 解析主题 lyricsIcons，为空时回退单朵 Flower；
    // 每个图标按 24×24 路径以 3.5px 绝对线宽描边（`buildSonnetIconDataUrl` 的 strokeWidth=3.5 / absoluteStrokeWidth）。
    val iconArt = remember(lyricsIcons) {
        val names = HanabiLucide.resolveNames(lyricsIcons).ifEmpty { listOf(SONNET_FALLBACK_ICON) }
        names.mapIndexed { index, name ->
            SonnetIconArt(
                path = HanabiLucide.path(name)?.asComposePath(),
                strokeWidthInViewBox = 3.5f * 24f / (192f + (index % 4) * 32f),
            )
        }
    }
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
    val sceneCache = remember(
        program, widthPx, heightPx, widthDp, heightDp, density.density,
        tuning, typeface, colors.primary, colors.secondary, colors.accent, iconArt,
    ) {
        SonnetSceneCache()
    }
    val sceneKey = "$paragraphIndex:$shotIndex"
    // 当前镜头场景（排版落点、MG 计划、引导线、画框、文字底几何）整包按镜头缓存：
    // 镜头/段落切换时命中预取的场景，主线程不再同步跑排版与几何生成。
    val prepared = remember(sceneKey, sceneCache, program, active, shot) {
        if (program == null || active == null || shot == null) {
            null
        } else {
            sceneCache.getOrBuild(sceneKey) {
                buildSonnetScene(
                    program = program,
                    paragraph = active,
                    paragraphIndex = paragraphIndex,
                    shot = shot,
                    shotIndex = shotIndex,
                    widthDp = widthDp,
                    heightDp = heightDp,
                    density = density.density,
                    tuning = tuning,
                    colors = colors,
                    typeface = typeface,
                    sceneHash = sceneHash,
                    iconCount = iconArt.size,
                )
            }
        }
    }
    // 对齐上游 sceneCache 的邻居预建：在后台线程预排下一个镜头、下一段首镜、上一段末镜，
    // 让段落/镜头边界的那一帧只需要取缓存。
    LaunchedEffect(
        sceneCache, program, active, shot, paragraphIndex, shotIndex,
        widthPx, heightPx, tuning, typeface,
        colors.primary, colors.secondary, colors.accent, iconArt,
    ) {
        val p = program ?: return@LaunchedEffect
        val para = active ?: return@LaunchedEffect
        val targets = ArrayList<Triple<Int, SonnetShot, Int>>(3)
        para.shots.getOrNull(shotIndex + 1)?.let { targets += Triple(paragraphIndex, it, shotIndex + 1) }
        p.paragraphs.getOrNull(paragraphIndex + 1)?.let { next ->
            next.shots.firstOrNull()?.let { targets += Triple(paragraphIndex + 1, it, 0) }
        }
        p.paragraphs.getOrNull(paragraphIndex - 1)?.let { prev ->
            prev.shots.lastOrNull()?.let { targets += Triple(paragraphIndex - 1, it, prev.shots.lastIndex) }
        }
        if (targets.isEmpty()) return@LaunchedEffect
        withContext(Dispatchers.Default) {
            for ((targetParagraphIndex, targetShot, targetShotIndex) in targets) {
                val key = "$targetParagraphIndex:$targetShotIndex"
                if (sceneCache.peek(key) == null) {
                    val targetParagraph = p.paragraphs[targetParagraphIndex]
                    sceneCache.put(
                        key,
                        buildSonnetScene(
                            program = p,
                            paragraph = targetParagraph,
                            paragraphIndex = targetParagraphIndex,
                            shot = targetShot,
                            shotIndex = targetShotIndex,
                            widthDp = widthDp,
                            heightDp = heightDp,
                            density = density.density,
                            tuning = tuning,
                            colors = colors,
                            typeface = typeface,
                            sceneHash = SonnetRandom.hash("${p.seed}:sonnet-p$targetParagraphIndex"),
                            iconCount = iconArt.size,
                        ),
                    )
                }
            }
        }
    }

    // 转场种子只依赖 program / 段落下标，预先算好，避免每帧重算字符串哈希。
    val transitionSeed = remember(program, paragraphIndex) {
        if (program == null) 0L else SonnetTransitions.sceneSeed(program, paragraphIndex)
    }
    // 整层转场透明度：由场景自身的 graphicsLayer 合成，不再用全屏 Canvas.saveLayer。
    // 真机上带 alpha 的全屏离屏层在部分机型（HONOR / Android 17）会让整个图层区域合成成纯黑，
    // 正好覆盖「退场 + 入场」约 0.4s 的转场窗口；换成 RenderNode 图层 alpha 后，淡出时正常
    // 露出下层 MonetBackdrop，语义仍与上游一致（只淡出场景，外框/主题标签保持不透明）。
    val transition = remember(
        program, paragraphIndex, shotIndex, transitionSeed,
        tuning.enableTransitions, clock,
    ) {
        derivedStateOf {
            val p = program ?: return@derivedStateOf SonnetTransitionFrame()
            SonnetTransitions.sceneFrame(
                program = p,
                paragraphIndex = paragraphIndex,
                visibleShotIndex = shotIndex,
                time = clock.value / 1000.0,
                enabled = tuning.enableTransitions,
                seed = transitionSeed,
            )
        }
    }
    val sceneAlpha = remember(transition) {
        derivedStateOf { transition.value.alpha.toFloat().coerceIn(0f, 1f) }
    }
    // 后处理链（1:1 上游 sonnetPostProcess.ts）；总开关关时全 0。
    // 转场模糊/撕裂不依赖总开关（上游它们挂在场景容器上，始终可用），默认路径在 Compose 图层里做，
    // 不因为转场临时切换绘制管线——那样每次转场都会重建 GL 视图与离屏位图，画面会「重置再重渲」。
    val postProfile = remember(tuning, themeAnimationScale) {
        SonnetPostProfile.resolve(tuning, staticMode = false, themeAnimationScale = themeAnimationScale)
    }
    val postScale = lyricRenderQuality.resolvePixelRatio(tuning.textureResolution, max = 4.0)
    // Robolectric 没有真实 EGL 与 TextureView 硬件层，单测里跳过 GL 后处理视图，
    // 场景绘制本身照常走 Compose Canvas（真机上不受影响）。
    val hasGlSurface = !Build.FINGERPRINT.contains("robolectric", ignoreCase = true)
    val usePost = hasGlSurface && !tuning.showOnlyText && postProfile.active
    var postView by remember { mutableStateOf<SonnetPostGl?>(null) }
    // 转场用的图层与虚化缓存：常驻同一个 GraphicsLayer / BlurEffect，转场开始与结束都不重建。
    val transitionLayer = rememberGraphicsLayer()
    val transitionBlurCache = remember { SonnetBlurCache() }
    // 逐字宽度缓存：drawPlacement 每帧画多份字层，不再反复 measureText。
    val glyphWidthCache = remember { HashMap<Long, Float>() }
    Box(modifier = modifier.fillMaxSize()) {
    Canvas(
        Modifier
            .matchParentSize()
            .graphicsLayer { alpha = sceneAlpha.value },
    ) {
        val drawScene: DrawScope.() -> Unit = drawScene@{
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

        if (active == null || shot == null || prepared == null) {
            return@drawScene
        }
        val scene = prepared

        // 镜头状态完全按上游 `updateSonnetShot`：基础位置（0.5/0.48 + 镜头偏移）、
        // hero 作为 pivot、焦点跟踪、间隙漂移、揭示后的呼吸。
        val camera = SonnetCamera.state(
            shot = shot,
            shotIndex = shotIndex,
            placements = scene.placements,
            time = now,
            widthDp = widthDp,
            heightDp = heightDp,
            tuning = tuning,
            themeAnimationScale = themeAnimationScale,
        )
        val cx = widthPx / 2f
        val cy = heightPx / 2f
        val paintAlpha = 255

        // 子节点坐标以布局中心为 0；容器按下式变换：pos + R*S*(child - pivot)。
        withTransform({
            translate(
                (camera.positionX * density.density).toFloat(),
                (camera.positionY * density.density).toFloat(),
            )
            rotate((camera.rotation * 180.0 / PI).toFloat())
            scale(camera.scale.toFloat(), camera.scale.toFloat())
            translate((-camera.pivotX * density.density).toFloat(), (-camera.pivotY * density.density).toFloat())
        }) {

        // 上游 `updateTime`：rawProgress 覆盖该 shot 的歌词时长；最后一 cue 之外再至少
        // 铺到 95% 的镜头时长，避免长音时 MG 早早画完僵住。
        val targetFinish = minOf(
            shot.end,
            maxOf(scene.lastCueStart ?: shot.start, shot.start + (shot.end - shot.start) * 0.95),
        )
        val drawDuration = maxOf(1.0, targetFinish - shot.start)
        val mgProgress = ((now - shot.start) / drawDuration).coerceIn(0.0, 1.0)

            // 原版 MG 素材层（geo → fixedGeo → bg → 粒子/主题图标）在场景中心坐标系。
            scene.mgPlan?.let { plan ->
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
                    icons = iconArt,
                    colors = colors,
                    tuning = tuning,
                )
            }
            // 原版引导线：在镜头容器内、原点平移到 placement 中心；默认不旋转。
            if (!showOnlyText && tuning.showGuide) {
                scene.guideInstances.forEach { guide ->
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
                scene.frameInstances.forEach { frame ->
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
                    plans = scene.textBgPlans,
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
            scene.placements.forEach { placement ->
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
                    keywordColors = keywordColors,
                    alpha = paintAlpha,
                    motionScale = camera.motionScale,
                    platformShotKind = shot.kind,
                    cameraFrameX = camera.frameX,
                    cameraFrameY = camera.frameY,
                    cameraIntensity = camera.cameraIntensity,
                    canvasWidth = widthPx,
                    canvasHeight = heightPx,
                    shotDuration = shot.end - shot.start,
                    glyphWidthCache = glyphWidthCache,
                )
            }
        }
        }
        if (usePost) {
            val view = postView
            if (view != null) {
                val tr = transition.value
                val bmp = SonnetOffscreen.draw(
                    widthPx, heightPx, postScale.toFloat(), density.density, drawScene,
                )
                view.submit(
                    SonnetPostFrame(
                        bitmap = bmp,
                        profile = postProfile,
                        seed = sceneSeed,
                        blurSigma = tr.blur * density.density * postScale,
                        glitch = tr.glitch,
                        glitchSeed = tr.glitchSeed,
                    ),
                )
            } else {
                drawScene()
            }
        } else {
            // 默认路径（总开关关闭）：转场的 alpha 走外层 graphicsLayer，模糊与撕裂在本层 Canvas
            // 用图层效果完成，和普通帧共用同一条 Compose 管线，不切换 GL 离屏视图。
            val tr = transition.value
            val blurRadius = (tr.blur * density.density).toFloat()
            if (tr.glitch > 0.002 || blurRadius > 0.5f) {
                val w = size.width
                val h = size.height
                transitionLayer.renderEffect = transitionBlurCache.effect(blurRadius)
                transitionLayer.compositingStrategy = CompositingStrategy.Offscreen
                transitionLayer.record(
                    IntSize(w.roundToInt().coerceAtLeast(1), h.roundToInt().coerceAtLeast(1)),
                ) { drawScene() }
                if (tr.glitch > 0.002) {
                    drawSonnetGlitch(transitionLayer, tr.glitch, tr.glitchSeed, w, h)
                } else {
                    drawLayer(transitionLayer)
                }
            } else {
                drawScene()
            }
        }
    }
    if (usePost) {
        AndroidView(
            factory = { ctx -> SonnetPostGl(ctx).also { postView = it } },
            modifier = Modifier.matchParentSize().graphicsLayer { alpha = sceneAlpha.value },
        )
    }
    // 外框与主题标签属于常显舞台框架，不随场景转场淡出（与上游一致）。
    // 单独一层 Canvas 绘制，避免被场景层的 graphicsLayer alpha 波及。
    Canvas(Modifier.matchParentSize()) {
        if (!tuning.showOnlyText && tuning.outerFrameMode == "full") {
            drawOuterFrame(colors.primary, widthPx.toFloat(), heightPx.toFloat(), density.density)
            drawThemeLabel(labelPaint, colors.primary, density.density, heightPx)
        }
    }
    }
}

/** 后台编译完成、等待上屏的一份节目（含它对应的 seed，二者必须成对切换）。 */
private data class SonnetCompiledProgram(
    val program: SonnetProgram?,
    val songKey: String,
)

/** 单个镜头场景的全部静态数据；与逐帧时间无关，可按镜头缓存。 */
private data class SonnetSceneData(
    val placements: List<SonnetPlacement>,
    val mgPlan: SonnetMgPlan?,
    val guideInstances: List<SonnetGuideInstance>,
    val frameInstances: List<SonnetFrameDecorInstance>,
    val textBgPlans: List<SonnetTextBgPlan>,
    val lastCueStart: Double?,
)

/** 上游 sceneCache 的轻量等价物：按 "段落:镜头" 缓存场景，供后台预建、主线程直接取。 */
private class SonnetSceneCache {
    private val entries = object : LinkedHashMap<String, SonnetSceneData>(8, 0.75f, true) {
        override fun removeEldestEntry(
            eldest: MutableMap.MutableEntry<String, SonnetSceneData>?,
        ): Boolean = size > 12
    }

    @Synchronized
    fun peek(key: String): SonnetSceneData? = entries[key]

    @Synchronized
    fun put(key: String, value: SonnetSceneData) {
        entries[key] = value
    }

    fun getOrBuild(key: String, build: () -> SonnetSceneData): SonnetSceneData {
        peek(key)?.let { return it }
        val built = build()
        put(key, built)
        return built
    }
}

/** 纯函数：为一个镜头的排版、MG 计划、引导线、画框与文字底几何一次性算好。 */
private fun buildSonnetScene(
    program: SonnetProgram,
    paragraph: SonnetParagraph,
    paragraphIndex: Int,
    shot: SonnetShot,
    shotIndex: Int,
    widthDp: Double,
    heightDp: Double,
    density: Float,
    tuning: SonnetTuning,
    colors: FoliaColors,
    typeface: Typeface,
    sceneHash: Long,
    iconCount: Int,
): SonnetSceneData {
    // 独立画笔：预建跑在后台线程，不与绘制线程共用 Paint。
    val measurePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        this.typeface = typeface
        isSubpixelText = true
        textAlign = Paint.Align.LEFT
    }
    val placements = SonnetLayout.placements(
        shot = shot,
        lines = program.lines,
        widthDp = widthDp,
        heightDp = heightDp,
        tuning = tuning,
        measureText = { text, fontDp ->
            measurePaint.textSize = (fontDp * density).toFloat()
            (measurePaint.measureText(text) / density).toDouble()
        },
    )
    val lastCueStart = placements.asSequence()
        .filter { it.role != SonnetRole.DECORATION && it.glyphs.isNotEmpty() }
        .map { it.segment.start }
        .maxOrNull()
    val guideInstances = placements
        .filter { it.role != SonnetRole.DECORATION }
        .mapIndexed { index, placement ->
            SonnetGuideInstance(placement, (sceneHash + index * 97L).toInt())
        }
    val frameInstances = placements
        .filter { it.role != SonnetRole.DECORATION }
        .mapIndexedNotNull { index, placement ->
            SonnetFrameDecor.create(
                placement = placement,
                seed = (sceneHash + index * 193L).toInt(),
                width = widthDp,
                height = heightDp,
                shotStartTime = shot.start,
                shotEndTime = shot.end,
            )
        }
    val textBgPlans = if (!tuning.showFixedGeo || tuning.showOnlyText) {
        emptyList()
    } else {
        placements.mapNotNull { placement ->
            if (placement.role == SonnetRole.DECORATION || !placement.segment.wordLike || placement.glyphs.isEmpty()) {
                return@mapNotNull null
            }
            val textSeed = placement.segment.text.sumOf { it.code } + placement.segmentIndex * 13
            val isChorusEffect = paragraph.kind == SonnetParagraphKind.CHORUS || (textSeed % 100) < 35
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
    val mgPlan = SonnetMgPlanner.build(
        kind = shot.kind,
        programSeed = program.seed,
        paragraphIndex = paragraphIndex,
        shotIndex = shotIndex,
        widthDp = widthDp,
        heightDp = heightDp,
        primary = colors.primary,
        secondary = colors.secondary,
        iconCount = iconCount,
    )
    return SonnetSceneData(
        placements = placements,
        mgPlan = mgPlan,
        guideInstances = guideInstances,
        frameInstances = frameInstances,
        textBgPlans = textBgPlans,
        lastCueStart = lastCueStart,
    )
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

/**
 * 整首歌每个语义段的关键词颜色。按行建 `buildRanges`，再用 `locateSequential` 把段文本对回
 * 行内字符区间；`IdentityHashMap` 保证不同行里文本相同的段不会互相串色。
 */
private fun sonnetKeywordColors(
    program: SonnetProgram?,
    wordColors: List<WordColor>,
    enabled: Boolean,
): Map<SonnetSegment, Color> {
    if (program == null || !enabled || wordColors.isEmpty()) return emptyMap()
    val out = IdentityHashMap<SonnetSegment, Color>()
    for (line in program.lines) {
        val ranges = WordColoring.buildRanges(line.text, wordColors)
        if (ranges.isEmpty()) continue
        val spans = WordColoring.locateSequential(line.text, line.segments.map { it.text })
        line.segments.forEachIndexed { index, segment ->
            val span = spans.getOrNull(index)
            val rangeColor = span?.let { WordColoring.colorOfSpan(ranges, it) }
            // 区间规则覆盖 CJK 短关键词 / 英文整词；区间对不上时退回旧的按词包含匹配（如 It’s 这类带撇号的词）。
            val color = rangeColor
                ?: WordColoring.resolve(segment.text, wordColors, 0L, enabled = true).takeIf { it != 0L }
                ?: return@forEachIndexed
            out[segment] = Color(color)
        }
    }
    return out
}

private fun DrawScope.drawPlacement(
    placement: SonnetPlacement,
    now: Double,
    density: Float,
    paint: Paint,
    primary: Color,
    accent: Color,
    keywordColors: Map<SonnetSegment, Color>,
    alpha: Int,
    motionScale: Double,
    platformShotKind: SonnetShotKind,
    cameraFrameX: Double,
    cameraFrameY: Double,
    cameraIntensity: Double,
    canvasWidth: Int,
    canvasHeight: Int,
    shotDuration: Double,
    glyphWidthCache: MutableMap<Long, Float>,
) {
    if (placement.glyphs.isEmpty()) return
    val fontPx = placement.fontDp.toFloat() * density
    if (fontPx < 1f) return
    val isDecoration = placement.role == SonnetRole.DECORATION
    val emphasis = placement.role == SonnetRole.HERO || placement.role == SonnetRole.SEMI_HERO
    // 命中词色的词整词上色，未命中的保持上游的 hero/accent/primary 语义。
    // 与上游 `sonnetTextViewBuilder` 的 exact 匹配相比，这里沿用全站统一的「行内区间 × 段区间」
    // 规则（CJK 关键词短于段也能命中，英文仍整词）；上游只染 glow，本端 body 也染同色。
    val matchedWordColor = if (isDecoration) {
        null
    } else {
        keywordColors[placement.segment]
    }
    val glowColor = matchedWordColor ?: if (emphasis) primary else accent
    val bodyColor = when {
        matchedWordColor != null -> matchedWordColor
        isDecoration -> accent
        else -> primary
    }
    paint.textAlign = Paint.Align.LEFT
    paint.style = if (isDecoration) Paint.Style.STROKE else Paint.Style.FILL
    if (isDecoration) paint.strokeWidth = (fontPx * 0.006f).coerceIn(1f, 8f)
    paint.clearShadowLayer()
    if (!isDecoration) {
        paint.color = bodyColor.toArgb()
    } else {
        paint.color = accent.toArgb()
    }
    val shadowRadius = max(12f, fontPx * 0.18f)
    val shadowColor = withAlpha(glowColor.toArgb(), 0.30f)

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
        // 色散副本不带文字阴影（带阴影会让每个字多画 2 次大半径模糊，且画面上也过脏）。
        if (!isDecoration) {
            val caOffset = (fontPx * if (emphasis) 0.025f else 0.010f) *
                (1f - SonnetCamera.easeInOut(p).toFloat() * 0.8f)
            paint.clearShadowLayer()
            drawGlyphLayer(
                paint, glyph.char, x - caOffset, y + caOffset * 0.5f, fontPx, x, y,
                rotation, scaleF, (glyphAlpha * if (emphasis) 0.8f else 0.5f).toInt(),
                0xFF00FFFF.toInt(), glyphWidthCache,
            )
            drawGlyphLayer(
                paint, glyph.char, x + caOffset, y - caOffset * 0.5f, fontPx, x, y,
                rotation, scaleF, (glyphAlpha * if (emphasis) 0.8f else 0.5f).toInt(),
                0xFFFF0044.toInt(), glyphWidthCache,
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
                        rotation, scaleF, paint.alpha, glowColor.toArgb(), glyphWidthCache,
                    )
                }
                paint.style = ghostPaintStyle
                paint.strokeWidth = ghostStroke
                paint.color = ghostColor
            }
        }

        // 只有主字层带辉光阴影。
        if (!isDecoration) {
            paint.setShadowLayer(shadowRadius, 0f, 0f, shadowColor)
        } else {
            paint.clearShadowLayer()
        }
        drawGlyphLayer(
            paint, glyph.char, x, y, fontPx, x, y,
            rotation, scaleF, glyphAlpha, bodyColor.toArgb(), glyphWidthCache,
        )
        paint.clearShadowLayer()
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
    widthCache: MutableMap<Long, Float>,
) {
    if (alpha <= 2) return
    paint.textSize = fontPx
    paint.color = color
    paint.alpha = alpha
    val key = (char.hashCode().toLong() shl 32) xor fontPx.toBits().toLong()
    val measured = widthCache.getOrPut(key) { paint.measureText(char) }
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
    icons: List<SonnetIconArt>,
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
            icons = icons,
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
    icons: List<SonnetIconArt>,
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
        val icon = icons.getOrNull(particle.iconIndex) ?: return@forEach
        // 上游 iconTextures 的颜色按 [accent, secondary, primary] 轮转。
        val color = when (particle.iconIndex % 3) {
            0 -> colors.accent
            1 -> colors.secondary
            else -> colors.primary
        }
        drawSonnetIcon(
            art = icon,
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

/**
 * 主题图标：24×24 路径按 [SonnetIconArt.strokeWidthInViewBox] 描边（上游 SVG `strokeWidth=3.5`、
 * `absoluteStrokeWidth`，并渲染在 `192 + index % 4 * 32` 像素的纹理上再缩放）。
 */
private fun DrawScope.drawSonnetIcon(
    art: SonnetIconArt,
    cx: Float,
    cy: Float,
    size: Float,
    color: Color,
    rotation: Float,
    alpha: Float,
) {
    val path = art.path ?: return
    rotate((rotation * 180.0 / PI).toFloat(), Offset(cx, cy)) {
        withTransform({
            translate(cx - size / 2f, cy - size / 2f)
            scale(size / 24f, size / 24f, pivot = Offset.Zero)
        }) {
            drawPath(
                path = path,
                color = color,
                alpha = alpha.coerceIn(0f, 1f),
                style = Stroke(
                    width = art.strokeWidthInViewBox,
                    cap = StrokeCap.Round,
                    join = StrokeJoin.Round,
                ),
            )
        }
    }
}

/** 上游 `SONNET_FALLBACK_ICON`：主题没有可用 lyricsIcons 时使用的单朵花。 */
private const val SONNET_FALLBACK_ICON = "Flower"

/** 一个主题图标的可绘制形态：24×24 路径 + 线宽（24 坐标系）。 */
private class SonnetIconArt(val path: ComposePath?, val strokeWidthInViewBox: Float)

// ─── 转场（默认路径的 Compose 图层实现） ─────────────────────────────

/**
 * 转场虚化的 `RenderEffect` 缓存：半径按 0.25px 量化，避免每帧新建原生对象。
 * 半径语义与上游 `BlurFilter.strength` 一致：逻辑像素 × display density = 屏幕像素。
 * Android 12 以下没有 `RenderEffect`，退化为只保留透明度转场。
 */
private class SonnetBlurCache {
    private var radius = -1f
    private var effect: RenderEffect? = null

    fun effect(radiusPx: Float): RenderEffect? {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.S) return null
        if (radiusPx <= 0.5f) return null
        val q = kotlin.math.round(radiusPx * 4f) / 4f
        if (q != radius) {
            radius = q
            effect = BlurEffect(q, q, TileMode.Clamp)
        }
        return effect
    }
}

private const val SONNET_GLITCH_COARSE_BANDS = 14
private const val SONNET_GLITCH_FINE_BANDS = 58

/** 上游 `sonnetGlitchFilter.ts` 的 `hash(vec2)`。 */
private fun sonnetGlitchHash(x: Float, y: Float): Float {
    val v = sin(x * 12.9898f + y * 78.233f) * 43758.5453f
    return v - floor(v)
}

private fun sonnetBrightnessFilter(scale: Float): ColorFilter =
    // 图层内容是预乘 alpha：四个通道一起放大，撕裂处才真正变亮（只放大 RGB 会被混合时的 clamp 吃掉）。
    ColorFilter.colorMatrix(ColorMatrix().apply { setToScale(scale, scale, scale, scale) })

/**
 * 单色水平切片撕裂（1:1 移植上游 `sonnetGlitchFilter.ts` 的着色器规则）：
 * 14 条粗带 + 58 条细带按 `uSeed` 取伪随机，门槛通过的带水平位移（粗带 ±10% 宽、细带 ±3.7% 宽 × 撕裂量），
 * 带内亮度按撕裂量提亮（`1 + tear * 0.42`）。用同一个 [GraphicsLayer] 按切片裁剪重画，
 * 不把整个场景重新栅格化。
 */
private fun DrawScope.drawSonnetGlitch(
    layer: GraphicsLayer,
    amount: Double,
    seed: Double,
    width: Float,
    height: Float,
) {
    if (width <= 0f || height <= 0f) return
    val a = amount.toFloat().coerceIn(0f, 1f)
    val s = seed.toFloat()
    val coarseStep = height / SONNET_GLITCH_COARSE_BANDS
    val fineStep = height / SONNET_GLITCH_FINE_BANDS
    var ci = 0
    var fi = 0
    var y = 0f
    while (ci < SONNET_GLITCH_COARSE_BANDS && fi < SONNET_GLITCH_FINE_BANDS && y < height - 1e-3f) {
        val cEnd = (ci + 1) * coarseStep
        val fEnd = (fi + 1) * fineStep
        val end = min(cEnd, fEnd)
        if (end > y + 1e-3f) {
            val mid = (y + end) * 0.5f
            val coarseBand = floor(mid / coarseStep)
            val fineBand = floor(mid / fineStep)
            val coarseNoise = sonnetGlitchHash(coarseBand, s)
            val fineNoise = sonnetGlitchHash(fineBand + 41f, s * 1.37f)
            val coarseGate = if (coarseNoise >= 0.58f) 1f else 0f
            val fineGate = if (fineNoise >= 0.88f) 1f else 0f
            val shift = (
                (sonnetGlitchHash(coarseBand + 17f, s) * 2f - 1f) * coarseGate * a * 0.1f +
                    (sonnetGlitchHash(fineBand + 73f, s) * 2f - 1f) * fineGate * a * 0.037f
                ) * width
            val tear = (coarseGate * (coarseNoise - 0.58f) + fineGate * 0.12f) * a
            // 每个带整段从图层取一次（带位移），位移后的空隙透出下层而不是叠一层原位画面。
            layer.colorFilter = if (tear > 0.002f) sonnetBrightnessFilter(1f + tear * 0.42f) else null
            clipRect(0f, y, width, end) {
                withTransform({ translate(shift, 0f) }) {
                    drawLayer(layer)
                }
            }
        }
        y = end
        if (cEnd <= end + 1e-3f) ci += 1
        if (fEnd <= end + 1e-3f) fi += 1
    }
    layer.colorFilter = null
    // 极窄的边界残缝（累积浮点误差）补一条；通常不会进来。
    if (y < height - 1e-3f) {
        clipRect(0f, y, width, height) { drawLayer(layer) }
    }
}

