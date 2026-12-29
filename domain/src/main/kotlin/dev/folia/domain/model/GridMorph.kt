package dev.folia.domain.model

import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.sin

/**
 * 网格主题「移形换影」与卡片入场/退场的数值真源。
 *
 * 全部数值取自 `chthollyphile/folia-major` v0.8.6 的 `src/library/suites/grid/transitions/`：
 * - `morphGeometry.ts`：推进距离、错峰、种子、观察窗、计划 TTL；
 * - `morphFlight.ts`：飞行时长、阻尼弹簧曲线、交接溶解；
 * - `morphFlyIn.ts`：径向推进入场时长与曲线；
 * - `morphScatter.ts`：返回时其余卡片散开时长/错峰；
 * - `standInHandover.ts`：替身翻面交接；
 * - `collectionMorphStore.ts`：页面退出淡出时长。
 *
 * 纯 Kotlin，禁止 Compose / Android 依赖。
 */
object GridMorph {
    /** 覆盖层 z-index（morphGeometry.ts COLLECTION_MORPH_Z_INDEX）。 */
    const val Z_INDEX = 50

    /** 最小矩形宽：小于它不参与飞行（COLLECTION_MORPH_MIN_RECT_WIDTH）。 */
    const val MIN_RECT_WIDTH = 48f

    /** 点击采集观察窗口（COLLECTION_MORPH_OBSERVATION_WINDOW_MS）。 */
    const val OBSERVATION_WINDOW_MS = 450

    /** 入场计划过期（COLLECTION_MORPH_PLAN_TTL_MS）。 */
    const val PLAN_TTL_MS = 2400

    /** 推进距离 = min(min(w,h) × 0.32, 260)（collectionMorphEntranceTravel）。 */
    const val TRAVEL_RATIO = 0.32f
    const val MAX_TRAVEL = 260f

    /** 卡片入场不倾斜（morphGeometry.ts collectionMorphFlyIn.rotate = 0）。 */
    const val ROTATE_DEG = 0f

    /** 径向推进入场（morphFlyIn.ts）：500ms、cubic-bezier(0.32, 0.72, 0, 1)、scale 0.94。 */
    const val FLY_IN_MS = 500
    const val FLY_IN_SCALE = 0.94f

    /** 卡片飞行（morphFlight.ts）：460ms、response 0.36s、damping 0.86。 */
    const val FLIGHT_MS = 460
    const val FLIGHT_RESPONSE_SECONDS = 0.36f
    const val FLIGHT_DAMPING = 0.86f
    const val HANDOVER_MS = 140

    /** 飞行中封面换页区间（morphFlight.ts `TURN = {from: 0.2, to: 0.7}`）。 */
    const val FLIGHT_TURN_FROM = 0.2f
    const val FLIGHT_TURN_TO = 0.7f

    /** 替身交接（standInHandover.ts）：翻出 140ms、翻入 260ms、无替身淡出 260ms。 */
    const val TURN_AWAY_MS = 140
    const val TURN_IN_MS = 260
    const val FADE_OVER_HERO_MS = 140
    const val FADE_ALONE_MS = 260

    /** 飞行落地后替身让位的等待（standInHandover.ts `GIVES_WAY_AFTER_MS = HANDOVER_MS / 2`）。 */
    const val GIVES_WAY_AFTER_MS = HANDOVER_MS / 2

    /** 页面根淡入 / 无飞行退出（GridView.tsx:1645-1647、ArtistGridView.tsx:1298-1300、GridMap.tsx:984-986）。 */
    const val PAGE_ENTER_MS = 300
    const val PAGE_EXIT_MS = 300

    /** 其余卡片散开（morphScatter.ts）：420ms、错峰 70ms、终点缩放 0.92。 */
    const val SCATTER_MS = 420
    const val SCATTER_STAGGER_MS = 70
    const val SCATTER_SCALE = 0.92f
    const val SCATTER_MOST = 60

    /** 页面退出（collectionMorphStore.ts）：有返程飞行时 0.4s cubic(0.4,0,1,1)。 */
    const val PAGE_EXIT_WITH_FLIGHT_MS = 400

    /** 普通卡片翻面入场/退场（GridView.tsx:1191-1201）。 */
    const val CARD_ENTRANCE_MS = 420
    const val CARD_EXIT_MS = 360
    /** 卡片退场终点：scale 0.98、rotateY 90（GridView.tsx:1193-1195）。 */
    const val CARD_EXIT_SCALE = 0.98f
    const val CARD_EXIT_ROTATE_Y = 90f

    /** 歌手页非简介卡入场（ArtistGridView.tsx:1213）：220ms、scale 0.96。 */
    const val ARTIST_CARD_ENTER_MS = 220
    const val ARTIST_CARD_ENTER_SCALE = 0.96f

    /** 歌手页简介卡入场（ArtistGridView.tsx:1104-1110）：延迟 120ms；opacity 300ms，scale 420ms、0.985。 */
    const val ARTIST_BIO_DELAY_MS = 120
    const val ARTIST_BIO_FADE_MS = 300
    const val ARTIST_BIO_SCALE_MS = 420
    const val ARTIST_BIO_SCALE_FROM = 0.985f

    /** 从集合移除曲目时的 180° 翻出（GridView.tsx:222 / 1178）。 */
    const val TRACK_REMOVAL_MS = 460

    /** 推进距离。 */
    fun entranceTravel(width: Float, height: Float): Float =
        minOf(minOf(width, height) * TRAVEL_RATIO, MAX_TRAVEL)

    /**
     * 入场错峰：`delay = min(0.04 + eased × 0.34 + seed × 0.04, 0.32s)`。
     * 与 major `morphGeometry.ts collectionMorphFlyIn.delay` 逐项一致。
     */
    fun cascadeDelayS(eased: Float, seed: Float): Float {
        val d = 0.04f + eased.coerceIn(0f, 1f) * 0.34f + seed.coerceIn(0f, 1f) * 0.04f
        return d.coerceAtMost(MAX_DELAY_S)
    }

    /** 错峰上限 0.32s（morphGeometry.ts）。 */
    const val MAX_DELAY_S = 0.32f

    /**
     * 飞行进度 0→1（morphFlight.ts `flightProgress`）：
     * 阻尼二阶弹簧 `1 - e^(-ζωt)·(cos(ω_d t) + ζω/ω_d · sin(ω_d t))`，
     * `ω = 2π / RESPONSE`，`ζ = DAMPING`，`ω_d = ω·√(1−ζ²)`。
     */
    fun flightProgress(time01: Float): Float {
        if (time01 <= 0f) return 0f
        if (time01 >= 1f) return 1f
        val seconds = time01 * (FLIGHT_MS / 1000f)
        val natural = (2f * Math.PI.toFloat()) / FLIGHT_RESPONSE_SECONDS
        val damped = natural * kotlin.math.sqrt(1f - FLIGHT_DAMPING * FLIGHT_DAMPING)
        val decay = exp(-FLIGHT_DAMPING * natural * seconds)
        return 1f - decay * (cos(damped * seconds) + ((FLIGHT_DAMPING * natural) / damped) * sin(damped * seconds))
    }

    /** 确定性抖动种子（morphGeometry.ts `collectionMorphSeed`）：按 JS `>>> 0` 取无符号 32 位再取模。 */
    fun seedFor(key: String): Float {
        val unsigned = seedHash(key).toLong() and 0xFFFFFFFFL
        return (unsigned % 1000).toFloat() / 1000f
    }

    /** 与 `collectionMorphSeed` 二进制等价的 32 位字符串散列。 */
    fun seedHash(key: String): Int {
        var h = 0
        for (ch in key) {
            h = h * 31 + ch.code
        }
        return h
    }

    /** 兼容旧调用点的非负散列。 */
    fun stableHash(key: String): Int = seedHash(key) and 0x7FFFFFFF

    /**
     * 飞行换页（morphFlight.ts `flightFade`）：在 `[start, end]` 内由 [from] 线性过渡到 [to]，
     * 区间外保持端点。`flightTurn.leaving = flightFade(1, 0, TURN.from, TURN.to)`、
     * `arriving = flightFade(0, 1, TURN.from, TURN.to)`。
     */
    fun flightFade(from: Float, to: Float, start: Float, end: Float, time01: Float): Float {
        if (end <= start) return if (time01 < end) from else to
        val p = ((time01 - start) / (end - start)).coerceIn(0f, 1f)
        return from + (to - from) * p
    }

    /** 飞行中「起点的封面」的透明度（1→0，TURN 区间）。 */
    fun flightTurnLeaving(time01: Float): Float =
        flightFade(1f, 0f, FLIGHT_TURN_FROM, FLIGHT_TURN_TO, time01)

    /** 飞行中「落点的封面」的透明度（0→1，TURN 区间）。 */
    fun flightTurnArriving(time01: Float): Float =
        flightFade(0f, 1f, FLIGHT_TURN_FROM, FLIGHT_TURN_TO, time01)

    /** 是否达到可飞行的最小矩形宽。 */
    fun isMorphEligible(rectWidth: Float): Boolean = rectWidth >= MIN_RECT_WIDTH
}
