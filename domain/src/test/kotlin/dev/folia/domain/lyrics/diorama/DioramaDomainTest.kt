package dev.folia.domain.lyrics.diorama

import dev.folia.domain.lyrics.LyricGraphemeTiming
import dev.folia.domain.model.LyricStyleKeys
import dev.folia.domain.model.LyricStyleSettings
import dev.folia.domain.model.LyricVisualStyle
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.abs
import kotlin.math.sqrt

/** 镜台 domain 层（上游 `cameraPath` / `dioramaSequencer` / `dioramaGeometry` 等）的关键断言。 */
class DioramaDomainTest {

    private fun line(text: String, start: Double, end: Double) =
        DioramaLine(fullText = text, startTime = start, endTime = end)

    // ─── 路径 / 镜头 ────────────────────────────────────────────────────────────

    @Test
    fun `hold settle 分段曲线`() {
        assertEquals(1.0, resolveHoldSettle(-3.0), 1e-9)
        assertEquals(1.0, resolveHoldSettle(0.0), 1e-9)
        assertEquals(1.0, resolveHoldSettle(2.9), 1e-9)
        assertEquals(0.5, resolveHoldSettle(5.5), 1e-6)
        assertEquals(0.0, resolveHoldSettle(8.0), 1e-9)
        assertEquals(0.0, resolveHoldSettle(600.0), 1e-9)
    }

    @Test
    fun `path 步长 8 且确定性`() {
        val a = buildDioramaPath(6, 4242)
        val b = buildDioramaPath(6, 4242)
        assertEquals(6, a.size)
        for (i in 1 until a.size) {
            val step = (a[i].position - a[i - 1].position).length()
            assertEquals(DioramaConst.STEP_DISTANCE, step, 1e-6)
        }
        assertEquals(a, b)
        for (f in a) {
            assertEquals(1.0, f.forward.length(), 1e-6)
            assertEquals(1.0, f.right.length(), 1e-6)
            assertEquals(1.0, f.up.length(), 1e-6)
            assertTrue(abs(f.forward.y) <= DioramaConst.MAX_PITCH + 1e-6)
        }
    }

    @Test
    fun `motion params 三档预设`() {
        val normal = resolveDioramaMotionParams(null, "normal")
        assertEquals(1.0, normal.moveScale, 1e-9)
        assertEquals(0.62, normal.driftScale, 1e-9)
        assertEquals(0.42, normal.smoothTime, 1e-9)
        assertEquals(1.0, normal.audioLevel, 1e-9)
        assertEquals(1.0, normal.weaveScale, 1e-9)

        val calm = resolveDioramaMotionParams(null, "calm")
        assertEquals(0.6, calm.moveScale, 1e-9)
        assertEquals(0.4, calm.driftScale, 1e-9)
        assertEquals(0.56, calm.smoothTime, 1e-9)
        assertEquals(0.5, calm.audioLevel, 1e-9)
        assertEquals(0.5, calm.weaveScale, 1e-9)

        val chaotic = resolveDioramaMotionParams(null, "chaotic")
        assertEquals(1.35, chaotic.moveScale, 1e-9)
        assertEquals(0.85, chaotic.driftScale, 1e-9)
        assertEquals(0.33, chaotic.smoothTime, 1e-9)
        assertEquals(1.35, chaotic.audioLevel, 1e-9)
        assertEquals(1.35, chaotic.weaveScale, 1e-9)
    }

    // ─── 转场 ───────────────────────────────────────────────────────────────────

    @Test
    fun `transition offset 长度为 46 且确定性`() {
        val a = pickTransitionOffset(123, 1)
        val b = pickTransitionOffset(123, 1)
        assertEquals(a, b)
        assertEquals(DioramaConst.TRANSITION_DISTANCE, a.length(), 1e-6)
        assertTrue(pickTransitionOffset(123, 2) != a)
    }

    @Test
    fun `transition ease 与贝塞尔端点`() {
        assertEquals(0.0, transitionEase(0.0), 1e-9)
        assertEquals(1.0, transitionEase(1.0), 1e-9)
        assertEquals(0.5, transitionEase(0.5), 1e-9)
        val from = Vec3(1.0, 2.0, 3.0)
        val to = Vec3(20.0, -5.0, 40.0)
        val control = bezierControl(from, to, 123, 1)
        val p0 = bezierArc(from, control, to, 0.0)
        val p1 = bezierArc(from, control, to, 1.0)
        assertEquals(from.x, p0.x, 1e-9); assertEquals(from.y, p0.y, 1e-9); assertEquals(from.z, p0.z, 1e-9)
        assertEquals(to.x, p1.x, 1e-9); assertEquals(to.y, p1.y, 1e-9); assertEquals(to.z, p1.z, 1e-9)
    }

    @Test
    fun `flight perp 水平且单位长`() {
        val perp = flightPerp(Vec3(1.0, 3.0, 2.0), Vec3(5.0, 9.0, 12.0))
        assertEquals(0.0, perp.y, 1e-9)
        assertEquals(1.0, perp.length(), 1e-6)
        assertEquals(1, abs(flightSide(99, 3)))
        assertEquals(1, abs(flightSide(99, 4)))
    }

    // ─── sequencer ──────────────────────────────────────────────────────────────

    @Test
    fun `sequencer 追加 解析 原地更新 剪枝`() {
        val state = createSequencerState()
        val lines = listOf(line("a", 0.0, 2.0), line("b", 2.0, 4.0))
        val seg = appendSegment(state, "song", lines, 0, Vec3(0.0, 0.0, 0.0))
        assertEquals("song#0", seg.key)
        assertEquals(0, seg.globalStart)
        assertEquals(2, seg.span)
        assertEquals(2, totalGlobalLines(state))
        assertEquals(DioramaConst.hashSeed("song"), seg.seed)

        val resolved = resolveGlobal(state, 1)!!
        assertEquals(1, resolved.localIndex)
        assertEquals("b", resolved.line!!.fullText)
        assertNull(resolveGlobal(state, 2))

        // 歌词迟到：span 变化，nextGlobalStart 补偿
        val more = listOf(line("a", 0.0, 2.0), line("b", 2.0, 4.0), line("c", 4.0, 6.0))
        updateActiveSegmentLines(state, more)
        assertEquals(3, totalGlobalLines(state))
        assertEquals(1, seg.linesEpoch)
        assertEquals("c", resolveGlobal(state, 2)!!.line!!.fullText)

        // 第二轮（循环）：偏移出生
        val round2 = appendSegment(state, "song", lines, 1, Vec3(46.0, 0.0, 0.0))
        assertEquals("song#1", round2.key)
        assertEquals(3, round2.globalStart)
        assertEquals(5, totalGlobalLines(state))

        pruneSegments(state, 3)
        assertEquals(1, state.segments.size)
        assertEquals("song#1", activeSegment(state)!!.key)
    }

    // ─── 场景数学 ────────────────────────────────────────────────────────────────

    @Test
    fun `text life 近溶解与远淡出`() {
        assertEquals(0.0, resolveTextLife(0.0), 1e-9)
        assertEquals(1.0, resolveTextLife(10.0), 1e-9)
        assertEquals(0.0, resolveTextLife(50.0), 1e-9)
        assertTrue(resolveTextLife(2.0) in 0.0..1.0)
        assertTrue(resolveTextLife(2.0) > resolveTextLife(1.2))
    }

    @Test
    fun `frame fit scale 随宽高比`() {
        assertEquals(1.0, resolveFrameFitScale(0.0, 5.2, 55.0, 1.0), 1e-9)
        val wide = resolveFrameFitScale(20.0, 5.2, 55.0, 2.0)
        val narrow = resolveFrameFitScale(20.0, 5.2, 55.0, 0.5)
        assertTrue(wide > narrow)
        assertTrue(wide <= 1.0 && narrow >= DioramaConst.MIN_FIT_SCALE)
    }

    @Test
    fun `gradient energy 跟唱与拖尾`() {
        val unit = LyricUnit("字", 0, 1, 1.0, 2.0)
        assertEquals(0.0, resolveGradientEnergy(0.5, unit), 1e-9)
        assertEquals(0.5, resolveGradientEnergy(1.5, unit), 1e-6)
        assertEquals(1.0, resolveGradientEnergy(2.2, unit), 1e-9)
        assertEquals(1.0, resolveGradientEnergy(2.35, unit), 1e-9)
        val trail = resolveGradientEnergy(3.0, unit)
        assertTrue(trail > 0.0 && trail < 1.0)
        assertEquals(0.0, resolveGradientEnergy(10.0, unit), 1e-9)
    }

    @Test
    fun `unit 状态重置判定`() {
        assertTrue(shouldResetDioramaUnitState(-1, 0, 0, 2))
        assertTrue(shouldResetDioramaUnitState(1, 2, 2, 2))
        assertTrue(shouldResetDioramaUnitState(2, 2, 1, 2))
        assertFalse(shouldResetDioramaUnitState(2, 2, 2, 2))
    }

    @Test
    fun `mounted indices 窗口`() {
        assertEquals(listOf(0, 1, 2, 3, 4), resolveDioramaMountedIndices(1, null, 10))
        val withOutgoing = resolveDioramaMountedIndices(5, 2, 10)
        assertTrue(withOutgoing.containsAll(listOf(0, 1, 2, 3, 4, 5, 6, 7, 8)))
        assertEquals(withOutgoing, withOutgoing.sorted())
    }

    // ─── 文字栅格布局 ─────────────────────────────────────────────────────────────

    @Test
    fun `split units 与 layout 前缀定位`() {
        val parsed = dev.folia.domain.lyrics.ParsedLyricLine(
            startMs = 0L,
            endMs = 2000L,
            text = "你好 world",
            words = listOf(
                dev.folia.domain.lyrics.ParsedLyricWord("你好", 0L, 1000L),
                dev.folia.domain.lyrics.ParsedLyricWord("world", 1000L, 2000L),
            ),
        )
        val dLine = line(parsed.text, 0.0, 2.0)
        val timeline = LyricGraphemeTiming.buildLineGraphemeTimeline(parsed)
        val units = splitDioramaLyricUnits(dLine, timeline)
        assertEquals(listOf("你", "好", "world"), units.map { it.text })
        assertEquals("你好 world".length, units.last().charEnd)

        val metrics = units.map { DioramaUnitRasterMetrics(advancePx = 100.0, canvasWidthPx = 280.0, canvasHeightPx = 360.0) }
        val measure: (String) -> Double = { s -> s.length * 50.0 }
        val (slots, width) = layoutDioramaActiveUnits(dLine, units, 300.0, metrics, measure)!!
        assertEquals(3, slots.size)
        val worldPerPx = DioramaConst.LINE_FONT_SIZE / DioramaTextRasterConst.RASTER_FONT_PX
        assertEquals(300.0 * worldPerPx, width, 1e-9)
        assertEquals((-150.0 + 50.0) * worldPerPx, slots[0].centerX, 1e-9)
        assertEquals((-150.0 + 50.0 + 50.0) * worldPerPx, slots[1].centerX, 1e-9)
        assertEquals((-150.0 + 150.0 + 50.0) * worldPerPx, slots[2].centerX, 1e-9)
    }

    // ─── 背景尘埃 ────────────────────────────────────────────────────────────────

    @Test
    fun `mote 窗口按槽位回收`() {
        val state = createSequencerState()
        val lines = (0 until 6).map { line("L$it", it * 2.0, it * 2.0 + 2.0) }
        appendSegment(state, "mote", lines, 0, Vec3(0.0, 0.0, 0.0))
        val circumference = 8
        val radial = 2
        val out = FloatArray(DioramaConst.MOTE_MAX_POINTS * 3)
        val slots = IntArray(DioramaConst.MOTE_WINDOW_LINES) { Int.MIN_VALUE }
        assertTrue(recycleDioramaMoteWindow(out, slots, state, 0, circumference, radial))
        assertFalse(recycleDioramaMoteWindow(out, slots, state, 0, circumference, radial))
        assertTrue(recycleDioramaMoteWindow(out, slots, state, 1, circumference, radial))
        // 半径约束：hypot(x, y/0.64) >= 2.4（局部坐标，沿路径也允许，但世界半径至少校验非零）
        var nonZero = 0
        for (i in out.indices) if (out[i] != 0f) nonZero++
        assertEquals(DioramaConst.MOTE_WINDOW_LINES * circumference * radial * 3, nonZero)
    }

    // ─── 粒子几何与响应 ──────────────────────────────────────────────────────────

    @Test
    fun `cloud geometry 确定性且法线单位长`() {
        val clusters = listOf(
            DioramaParticleClusterAnchor(
                shape = DioramaShapePlacement(
                    kind = DioramaShapeKind.BOX,
                    position = Vec3(1.0, 2.0, 3.0),
                    scale = 1.2,
                    stretchY = 1.0,
                    upright = true,
                    spinSpeed = 0.1,
                    colorSlot = 0,
                    layer = "near",
                ),
                key = "0-0",
                sourceLine = 0,
                particleSeed = "seed:0:0:box",
            ),
        )
        val a = buildDioramaCloudGeometryData(clusters, 96)
        val b = buildDioramaCloudGeometryData(clusters, 96)
        assertTrue(a.pointCount > 0)
        assertEquals(a.pointCount, b.pointCount)
        assertTrue(a.positions.contentEquals(b.positions))
        for (i in 0 until a.pointCount) {
            val nx = a.normals[i * 3].toDouble()
            val ny = a.normals[i * 3 + 1].toDouble()
            val nz = a.normals[i * 3 + 2].toDouble()
            assertEquals(1.0, sqrt(nx * nx + ny * ny + nz * nz), 1e-3)
            assertEquals(1.2f, a.scales[i * 3], 1e-5f)
        }
        assertTrue(a.spacing > 0.0)
    }

    @Test
    fun `corridor geometry 环点数与预算`() {
        val state = createSequencerState()
        val lines = (0 until 8).map { line("L$it", it * 2.0, it * 2.0 + 2.0) }
        appendSegment(state, "corr", lines, 0, Vec3(0.0, 0.0, 0.0))
        val spans = buildDioramaParticleCorridorWindow(state, 3, 2, 2)
        assertEquals(5, spans.size)
        val data = buildDioramaCorridorGeometryData(spans, 96)
        assertTrue(data.pointCount > 0)
        assertEquals(0, data.pointCount % spans.size)
        for (i in 0 until data.pointCount) {
            val px = data.positions[i * 3].toDouble()
            val py = data.positions[i * 3 + 1].toDouble()
            val pz = data.positions[i * 3 + 2].toDouble()
            assertEquals(DIORAMA_PARTICLE_CORRIDOR_RADIUS, sqrt(px * px + py * py + pz * pz), 1e-3)
        }
    }

    @Test
    fun `band tracker 攻击 释放 触发边界`() {
        val state = DioramaBandTracker()
        val first = stepDioramaBandTracker(state, 0.1, 0.016)
        assertFalse(first.onset)
        assertTrue(state.primed)
        // 突发高能量触发 onset
        var onsetSeen = false
        repeat(20) {
            val signal = stepDioramaBandTracker(state, if (it == 0) 0.95 else 0.5, 0.016)
            if (signal.onset) onsetSeen = true
        }
        assertTrue(onsetSeen)
        val pulse = resolveDioramaPulseTarget(1.2, 0.5, true)
        assertEquals(1.0 + 0.2 * 0.5 * DIORAMA_CORRIDOR_PULSE_SHARE, pulse, 1e-9)
    }

    @Test
    fun `elastic response 收敛到目标`() {
        val state = DioramaParticleElasticState()
        var value = 1.0
        repeat(120) { value = stepDioramaParticleElasticResponse(state, 1.3, 0.016) }
        assertEquals(1.3, value, 0.02)
        // 越界目标被夹到 [0.9, 1.44]
        repeat(240) { stepDioramaParticleElasticResponse(state, 9.0, 0.016) }
        assertEquals(DioramaConst.PARTICLE_AUDIO_SCALE_MAX, state.value, 1e-6)
    }

    // ─── 节拍涟漪 / 关键字着色 / 调参 ────────────────────────────────────────────

    @Test
    fun `beat ripple 与 hop`() {
        val down = resolveDioramaBeatRipple("downbeat", lowTone = false, intensity = 1.0)
        assertEquals(0, down.index)
        assertEquals(DIORAMA_DOWNBEAT_RIPPLE_STRENGTH, down.strength, 1e-9)
        val beat = resolveDioramaBeatRipple("beat", lowTone = false, intensity = 0.5)
        assertEquals(1, beat.index)
        assertEquals(DIORAMA_BEAT_RIPPLE_STRENGTH * 0.5, beat.strength, 1e-9)
        assertEquals(0.0, resolveDioramaLyricHop(0.0, 0.0), 1e-9)
        assertEquals(DIORAMA_LYRIC_HOP_MAX, resolveDioramaLyricHop(5.0, 5.0), 1e-9)
        val counter = DioramaBeatCounter()
        val first = stepDioramaBeatCounter(counter, 5, 2)
        assertFalse(first.beat); assertFalse(first.downbeat)
        val second = stepDioramaBeatCounter(counter, 6, 2)
        assertTrue(second.beat); assertFalse(second.downbeat)
        val third = stepDioramaBeatCounter(counter, 7, 3)
        assertFalse(third.beat); assertTrue(third.downbeat)
    }

    @Test
    fun `keyword color 对比度与分离`() {
        val primary = Rgb.fromHex(0xFFFFFF)
        val accent = Rgb.fromHex(0xFF3366)
        val bg = Rgb.fromHex(0x101014)
        val keyword = Rgb.fromHex(0xFFFFFF)
        val resolved = resolveDioramaKeywordColor(keyword, primary, accent, bg)
        assertTrue(getDioramaKeywordDisplayedContrastRatio(resolved, bg) >= 4.5 - 0.02)
        assertTrue(
            abs(resolved.r - primary.r) + abs(resolved.g - primary.g) + abs(resolved.b - primary.b) >=
                0.4 - 0.02,
        )
        val particle = resolveDioramaParticleContrastColors(DioramaParticleColors(primary, accent, primary), bg)
        assertTrue(getDioramaParticleDisplayedContrastRatio(particle.primary, bg) >= 4.6 - 0.02)
        assertTrue(getDioramaParticleDisplayedContrastRatio(particle.accent, bg) >= 4.1 - 0.02)
    }

    @Test
    fun `keyword unit colors 命中单元`() {
        val units = listOf(
            LyricUnit("Moon", 0, 4, 0.0, 1.0),
            LyricUnit("light", 5, 10, 1.0, 2.0),
        )
        val matchers = dev.folia.domain.lyrics.style.WordColoring.prepareMatchers(
            listOf(dev.folia.domain.model.WordColor(word = "Moon", color = 0xFFFFAA00L)),
            true,
        )
        val colors = resolveDioramaKeywordUnitColors(
            "Moon light", units, matchers,
            Rgb.fromHex(0xFFFFFF), Rgb.fromHex(0xFF3366), Rgb.fromHex(0x000000),
        )
        assertEquals(setOf(0), colors.keys)
    }

    @Test
    fun `tuning 默认夹取 与 设置读写`() {
        val defaults = LyricStyleSettings.DEFAULT.toDioramaTuning()
        assertEquals(DioramaTuning.DEFAULT.copy(particleGlowIntensity = defaults.particleGlowIntensity), defaults)
        assertEquals("global", defaults.renderScale)
        assertEquals("global", defaults.renderAntialias)
        assertEquals(576, defaults.particleDensity)
        assertEquals(0.65, defaults.particleGlowIntensity, 1e-6)
        assertEquals(28, defaults.backgroundParticleCircumference)
        assertEquals(2, defaults.backgroundParticleRadial)

        val settings = LyricStyleSettings.fromSettings(
            mapOf(
                LyricStyleKeys.DIORAMA_CAMERA_SPEED to "9",
                LyricStyleKeys.DIORAMA_MOTION_AMOUNT to "0.1",
                LyricStyleKeys.DIORAMA_AUDIO_REACTIVITY to "2",
                LyricStyleKeys.DIORAMA_PARTICLE_DENSITY to "100.4",
                LyricStyleKeys.DIORAMA_PARTICLE_SCALE to "3",
                LyricStyleKeys.DIORAMA_PARTICLE_GLOW_INTENSITY to "0",
                LyricStyleKeys.DIORAMA_GEOMETRY_ENABLED to "false",
                LyricStyleKeys.DIORAMA_GEOMETRY_MODE to "corridor",
                LyricStyleKeys.DIORAMA_GEOMETRY_STRANDS to "false",
                LyricStyleKeys.DIORAMA_SHOW_PARTICLES to "false",
                LyricStyleKeys.DIORAMA_BACKGROUND_PARTICLE_CIRCUMFERENCE to "99",
                LyricStyleKeys.DIORAMA_BACKGROUND_PARTICLE_RADIAL to "0",
                LyricStyleKeys.DIORAMA_SOUL_ACTIVE_ENABLED to "true",
                LyricStyleKeys.DIORAMA_GRADIENT_ENABLED to "true",
                LyricStyleKeys.DIORAMA_KEYWORD_COLORING_ENABLED to "false",
                LyricStyleKeys.DIORAMA_RENDER_SCALE to "1.5",
                LyricStyleKeys.DIORAMA_RENDER_ANTIALIAS to "off",
            ),
        )
        val t = settings.toDioramaTuning()
        assertEquals(1.85, t.cameraSpeed, 1e-5)
        assertEquals(0.4, t.motionAmount, 1e-5)
        assertEquals(1.5, t.audioReactivity, 1e-5)
        assertEquals(100, t.particleDensity)
        assertEquals(1.6, t.particleScale, 1e-5)
        assertEquals(0.1, t.particleGlowIntensity, 1e-5)
        assertFalse(t.geometryVisibility.enabled)
        assertEquals(DioramaGeometryMode.CORRIDOR, t.geometryVisibility.mode)
        assertFalse(t.geometryVisibility.strands)
        assertFalse(t.showParticles)
        assertEquals(48, t.backgroundParticleCircumference)
        assertEquals(1, t.backgroundParticleRadial)
        assertTrue(t.soulActiveEnabled)
        assertTrue(t.gradientEnabled)
        assertFalse(t.keywordColoringEnabled)
        assertEquals("1.5", t.renderScale)
        assertEquals("off", t.renderAntialias)

        // 非法值回落默认
        val fallback = LyricStyleSettings.fromSettings(
            mapOf(
                LyricStyleKeys.DIORAMA_RENDER_SCALE to "3",
                LyricStyleKeys.DIORAMA_RENDER_ANTIALIAS to "maybe",
                LyricStyleKeys.DIORAMA_GEOMETRY_MODE to "wire",
                LyricStyleKeys.DIORAMA_CAMERA_SPEED to "nan",
            ),
        ).toDioramaTuning()
        assertEquals(DioramaTuning.DEFAULT.particleGlowIntensity, fallback.particleGlowIntensity, 1e-6)
        assertEquals(DioramaTuning.DEFAULT.particleDensity, fallback.particleDensity)
        assertEquals(DioramaTuning.DEFAULT.renderScale, fallback.renderScale)
        assertEquals(DioramaTuning.DEFAULT.renderAntialias, fallback.renderAntialias)
        assertEquals(DioramaTuning.DEFAULT.geometryVisibility, fallback.geometryVisibility)
        assertEquals(DioramaTuning.DEFAULT.cameraSpeed, fallback.cameraSpeed, 1e-5)

        assertEquals(LyricVisualStyle.DIORAMA, LyricVisualStyle.fromKey("diorama"))
        assertNotNull(DioramaGeometryMode.fromKey("corridor"))
    }

    @Test
    fun `shape life 与 formation 约束`() {
        assertEquals(0.0, resolveShapeLifeOpacity(0.0), 1e-9)
        assertEquals(1.0, resolveShapeLifeOpacity(10.0), 1e-9)
        assertEquals(0.0, resolveShapeLifeOpacity(50.0), 1e-9)
        val frame = buildDioramaPath(3, 777).first()
        val placement = getDioramaTextPlacement(0, 777)
        val shot = getDioramaShot(0, listOf(line("a", 0.0, 2.0)), 777)
        val pieces = buildFormation(0, 777, shot, frame, placement, 1.0)
        assertTrue(pieces.isNotEmpty())
        // 所有装置都与文字保持间距、且不在轨道中轴上
        for (p in pieces) {
            assertTrue(p.scale > 0.0)
            val localRight = (p.position - frame.position).dot(frame.right)
            val localUp = (p.position - frame.position).dot(frame.up)
            val horizontal = sqrt(localRight * localRight + localUp * localUp)
            assertTrue(horizontal >= 1.0)
        }
    }

    // ─── 横竖屏独立布局档位 ────────────────────────────────────────────────────

    @Test
    fun `横竖判定按视口宽高`() {
        assertEquals(DioramaOrientation.PORTRAIT, DioramaLayoutProfile.resolve(1200, 2664).orientation)
        assertEquals(DioramaOrientation.LANDSCAPE, DioramaLayoutProfile.resolve(2664, 1200).orientation)
        // 正方形归竖屏（与 maxWidth>maxHeight 一致：不 > 即竖）。
        assertEquals(DioramaOrientation.PORTRAIT, DioramaLayoutProfile.resolve(1000, 1000).orientation)
    }

    @Test
    fun `竖屏档逐项恒等于上游默认`() {
        val p = DioramaLayoutProfile.PORTRAIT
        assertEquals(55.0, p.fovDeg, 1e-9)
        assertEquals(5.2, p.heroDistance, 1e-9)
        assertEquals(0.5, p.cameraLift, 1e-9)
        assertEquals(0.92, p.safeFrameFraction, 1e-9)
        assertEquals(0.72, p.targetFrameWidthFraction, 1e-9)
        assertEquals(0.28, p.minFitScale, 1e-9)
        assertEquals(0.7, p.frameKeepFraction, 1e-9)
        assertEquals(1.0, p.fitScaleCap, 1e-9)
        assertEquals(1.0, p.shotUpScale, 1e-9)
        assertEquals(1.0, p.textWeaveScale, 1e-9)
    }

    @Test
    fun `横屏档只收紧三个宽屏敏感参数`() {
        val p = DioramaLayoutProfile.LANDSCAPE
        // 三个收紧参数
        assertEquals(0.85, p.fitScaleCap, 1e-9)
        assertEquals(0.8, p.shotUpScale, 1e-9)
        assertEquals(0.8, p.textWeaveScale, 1e-9)
        // 其余与竖屏一致
        assertEquals(DioramaLayoutProfile.PORTRAIT.fovDeg, p.fovDeg, 1e-9)
        assertEquals(DioramaLayoutProfile.PORTRAIT.heroDistance, p.heroDistance, 1e-9)
        assertEquals(DioramaLayoutProfile.PORTRAIT.cameraLift, p.cameraLift, 1e-9)
        assertEquals(DioramaLayoutProfile.PORTRAIT.safeFrameFraction, p.safeFrameFraction, 1e-9)
        assertEquals(DioramaLayoutProfile.PORTRAIT.targetFrameWidthFraction, p.targetFrameWidthFraction, 1e-9)
        assertEquals(DioramaLayoutProfile.PORTRAIT.minFitScale, p.minFitScale, 1e-9)
        assertEquals(DioramaLayoutProfile.PORTRAIT.frameKeepFraction, p.frameKeepFraction, 1e-9)
    }

    @Test
    fun `竖屏 fit 恒等于上游公式`() {
        val w = 4.96
        val d = 5.2
        val aspect = 0.45
        val expected = minOf(1.0, maxOf(0.28, 0.72 * (2.0 * d * kotlin.math.tan(55.0 * Math.PI / 180.0 / 2.0) * aspect) / w))
        assertEquals(expected, resolveProfileFrameFitScale(w, d, DioramaLayoutProfile.PORTRAIT, aspect), 1e-9)
    }

    @Test
    fun `横屏 fit 被上限压住 不再撑满`() {
        // 横屏 aspect 大，原始 fit 顶到 1.0；横屏档上限 0.85 把它压回。
        val w = 4.96
        val d = 5.2
        val aspect = 2.22
        val raw = resolveFrameFitScale(w, d, 55.0, aspect)
        assertEquals(1.0, raw, 1e-9)
        val tuned = resolveProfileFrameFitScale(w, d, DioramaLayoutProfile.LANDSCAPE, aspect)
        assertEquals(0.85, tuned, 1e-9)
        assertTrue(tuned < raw)
    }

    @Test
    fun `weave 摆幅 竖屏恒等 横屏乘 0 8`() {
        val motion = resolveDioramaMotionParams(null, "chaotic") // weaveScale=1.35
        assertEquals(motion.weaveScale, resolveProfileWeave(motion, DioramaLayoutProfile.PORTRAIT), 1e-9)
        assertEquals(motion.weaveScale * 0.8, resolveProfileWeave(motion, DioramaLayoutProfile.LANDSCAPE), 1e-9)
    }

    @Test
    fun `竖屏最坏场景整行不出框 按最近镜头距离兜底`() {
        // 6 个汉字整行（LINE_FONT_SIZE=0.62 → 3.72 世界宽），竖屏 aspect 0.45；
        // 上游 fit 再乘 placement.scale(1.28) 与默认字号 1.2：raw 会让整行超过 100% 视宽。
        val w = 3.72
        val aspect = 0.45
        val p = DioramaLayoutProfile.PORTRAIT
        val raw = resolveProfileFrameFitScale(w, p.heroDistance, p, aspect) * 1.28 * 1.2
        val maxFit = resolveProfileMaxFitScale(w, p, aspect)
        val finalFit = minOf(raw, maxFit)
        assertTrue(finalFit < raw)
        // 最近镜头距离（hero * guard）处的可视宽度：整行占比不得超过 lineMaxFrameFraction。
        val nearestFrameWidth = 2.0 * p.heroDistance * p.fitApproachGuard *
            kotlin.math.tan(p.fovDeg * DioramaConst.DEG_TO_RAD / 2.0) * aspect
        assertTrue(w * finalFit <= nearestFrameWidth * p.lineMaxFrameFraction + 1e-9)
        // hero 距离处的占比会按 guard 缩小，仍保持明显的字高（> 55% 视宽）。
        val heroFrameWidth = 2.0 * p.heroDistance *
            kotlin.math.tan(p.fovDeg * DioramaConst.DEG_TO_RAD / 2.0) * aspect
        assertTrue(w * finalFit / heroFrameWidth > 0.55)
    }

    @Test
    fun `横屏兜底上限不生效 仍由 fitScaleCap 决定`() {
        val w = 3.72
        val aspect = 2.22
        val p = DioramaLayoutProfile.LANDSCAPE
        val raw = resolveProfileFrameFitScale(w, p.heroDistance, p, aspect) * 1.28 * 1.2
        val maxFit = resolveProfileMaxFitScale(w, p, aspect)
        assertTrue(maxFit > raw)
        assertEquals(raw, minOf(raw, maxFit), 1e-9)
    }
}
