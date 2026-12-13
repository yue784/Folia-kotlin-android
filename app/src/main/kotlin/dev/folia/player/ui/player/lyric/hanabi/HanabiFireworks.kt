package dev.folia.player.ui.player.lyric.hanabi

import dev.folia.domain.lyrics.hanabi.BurstEvent
import dev.folia.domain.lyrics.hanabi.HanabiBurst
import dev.folia.domain.lyrics.hanabi.HanabiPalette
import dev.folia.domain.lyrics.hanabi.LaunchEvent

/**
 * 烟花层（上游 `mg/fireworks.ts`）：方案按事件缓存，逐帧只算「此刻还在燃烧」的那几朵，
 * 精灵直接提交给 [HanabiBatch]。
 *
 * 与上游一样分两个池：开花闪光走加色混合（画在上面），星与尾迹走普通混合；两池合用一个粒子上限，
 * 超出时按 rank 等比抽稀（[HanabiBurst.keepRatio]）。
 */
class HanabiFireworks(
    private val textures: IntArray,
    private val unit: Double,
    private val palette: HanabiPalette,
    private val amount: Double,
    private val maxParticles: Int = 750,
) {
    private val plans = HashMap<BurstEvent, HanabiBurst.Plan>(256)
    private val active = ArrayList<HanabiBurst.Plan>(16)

    fun draw(time: Double, bursts: List<BurstEvent>, launches: List<LaunchEvent>, batch: HanabiBatch, matrix: HanabiMatrix) {
        val scale = matrix.scale
        val rotation = matrix.rotation
        active.clear()
        for (event in bursts) {
            if (time < event.at || time > event.at + event.spec.duration) continue
            val plan = plans.getOrPut(event) { HanabiBurst.plan(event, palette, unit, amount) }
            if (HanabiBurst.active(plan, time)) active += plan
        }
        if (plans.size > 220) {
            val keep = active.toHashSet()
            plans.entries.removeAll { it.value !in keep }
        }

        val sink = object : HanabiBurst.SparkSink {
            override fun emit(
                texture: Int,
                x: Double,
                y: Double,
                width: Double,
                height: Double,
                rot: Double,
                alpha: Double,
                tint: Int,
            ): Boolean {
                batch.quad(
                    textures[texture],
                    matrix.applyX(x, y), matrix.applyY(x, y),
                    width / 2 * scale, height / 2 * scale,
                    rot + rotation,
                    0f, 0f, 1f, 1f,
                    ((tint shr 16) and 255) / 255f,
                    ((tint shr 8) and 255) / 255f,
                    (tint and 255) / 255f,
                    alpha.coerceIn(0.0, 1.0).toFloat(),
                )
                return true
            }
        }

        // 升空尾迹先画（普通混合，在上游是烟花层下面的独立一层），它的精灵数很少，余下的全给烟花。
        var launchUsed = 0
        if (launches.isNotEmpty() && maxParticles > 0) {
            batch.blend(false)
            var budget = 0
            for (launch in launches) {
                if (time < launch.at || time > HanabiBurst.launchEnd(launch)) continue
                budget += HanabiBurst.launchDemand(launch, time)
            }
            val launchBudget = minOf(budget, maxParticles / 5)
            val launchSink = object : HanabiBurst.SparkSink {
                override fun emit(
                    texture: Int,
                    x: Double,
                    y: Double,
                    width: Double,
                    height: Double,
                    rot: Double,
                    alpha: Double,
                    tint: Int,
                ): Boolean {
                    if (launchUsed >= launchBudget) return false
                    launchUsed += 1
                    return sink.emit(texture, x, y, width, height, rot, alpha, tint)
                }
            }
            for (launch in launches) {
                if (launchUsed >= launchBudget) break
                if (!HanabiBurst.drawLaunch(launch, time, unit, launchSink)) break
            }
        }
        if (active.isEmpty()) {
            batch.blend(false)
            return
        }

        val demand = HanabiBurst.demand(active, time)
        val budget = maxParticles - launchUsed
        val emitter = HanabiBurst.Emitter(budget, sink)
        val keep = HanabiBurst.keepRatio(demand, budget)
        // 闪光（加色）压在上面，火星与尾迹（普通）在下面——与上游两个精灵池的绘制次序一致。
        batch.blend(true)
        HanabiBurst.drawFlashes(active, time, emitter)
        batch.blend(false)
        HanabiBurst.drawSparks(active, time, keep, emitter)
    }
}
