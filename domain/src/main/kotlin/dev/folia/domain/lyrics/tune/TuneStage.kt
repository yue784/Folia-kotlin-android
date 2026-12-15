package dev.folia.domain.lyrics.tune

import kotlin.math.abs
import kotlin.math.floor
import kotlin.math.sin

/** 舞台脚本的一个停点（上游 `stage.ts` 的 `Stop`）。 */
data class TuneStop(val x: Double, val act: String, val stay: Double)

data class TuneActorState(
    val x: Double,
    val act: String,
    val dir: Int,
    val time: Double,
    val left: Double,
)

/** 一个场景帧里角色的舞台位置与状态（上游 `Stage`）。 */
data class TuneStage(
    val scene: Int,
    val t: Double,
    val gait: Int,
    /** 世界宽度（格）：飞行场景为列数，其余为 3 或 2.6 × 列数。 */
    val world: Double,
    val cam: Int,
    /** 角色在屏幕上的列；飞行场景为连续坐标，其余为整数格。 */
    val x: Double,
    /** 角色脚底所在行（含 +0.85）。 */
    val y: Double,
    val act: String,
    val dir: Int,
    val time: Double,
    val left: Double,
    /** 角色在世界中的归一位置 0..1（动作查布景用）。 */
    val spot: Double,
    val pose: TunePose,
    val trick: TuneDoing?,
)

/**
 * 角色在场景里的剧本（上游 `tune/stage.ts` 的 1:1 移植）：在哪走、在哪停、每个时刻在做什么。
 * 停点用世界坐标，所以改变尺寸不会改变走路循环。
 */
object TuneStageScript {

    /** 走路速度：每秒多少屏宽。 */
    const val WALK_SPEED = 0.09
    private const val GAIT_STRIDE = 3.0

    /** 每个场景的停点表；场景 0（飞行）没有停点，只有脸和头能参与动作。 */
    private val SCRIPTS: List<List<TuneStop>> = listOf(
        emptyList(),
        listOf(
            TuneStop(0.2, "guitar", 14.0),
            TuneStop(0.52, "look", 9.0),
            TuneStop(0.68, "listen", 10.0),
            TuneStop(0.84, "guitar", 12.0),
        ),
        listOf(
            TuneStop(0.3, "type", 12.0),
            TuneStop(0.53, "listen", 11.0),
            TuneStop(0.75, "tea", 7.0),
            TuneStop(0.91, "guitar", 12.0),
            TuneStop(0.13, "look", 9.0),
        ),
        listOf(
            TuneStop(0.32, "warm", 14.0),
            TuneStop(0.5, "listen", 9.0),
            TuneStop(0.7, "look", 9.0),
            TuneStop(0.12, "look", 8.0),
        ),
    )

    private fun actorAt(stops: List<TuneStop>, world: Double, t: Double): TuneActorState {
        fun walk(i: Int): Double {
            val cur = stops[i]
            val next = stops[(i + 1) % stops.size]
            return (next.x - cur.x) * world / WALK_SPEED
        }
        var duration = 0.0
        for (i in stops.indices) duration += stops[i].stay + abs(walk(i))
        var time = ((t % duration) + duration) % duration
        for (i in stops.indices) {
            val stop = stops[i]
            if (time < stop.stay) {
                return TuneActorState(stop.x * world, stop.act, 0, time, stop.stay - time)
            }
            time -= stop.stay
            val w = walk(i)
            val dir = TuneMath.sign(w)
            if (time < abs(w)) {
                return TuneActorState(
                    x = stop.x * world + dir * WALK_SPEED * time,
                    act = "walk",
                    dir = dir,
                    time = time,
                    left = abs(w) - time,
                )
            }
            time -= abs(w)
        }
        return TuneActorState(stops[0].x * world, stops[0].act, 0, 0.0, stops[0].stay)
    }

    /** 山丘场景的地面行（上游 `hillGround`）。 */
    fun hillGround(g: TuneGrid, x: Double): Int =
        floor(g.floor + g.rows * (0.04 - 0.1 * terrain(x / (g.cols * 0.45) + 0.3, 5))).toInt()

    fun hillGround(g: TuneGrid, x: Int): Int = hillGround(g, x.toDouble())

    /**
     * 某场景某时刻的舞台状态（上游 `stage`）。
     *
     * `t` 驱动布景；`walk` 是剧本自己的时钟（安静段落运行时会停住它，角色原地站着，雨和云继续）；
     * `pose` 来自心情（已叠上小动作），`trick` 是进行中的小动作（画道具、往场景里放东西）。
     */
    fun stage(
        g: TuneGrid,
        scene: Int,
        t: Double,
        walk: Double = t,
        pose: TunePose = TUNE_REST_POSE,
        trick: TuneDoing? = null,
    ): TuneStage {
        val stops = SCRIPTS[scene]
        if (stops.isEmpty()) {
            return TuneStage(
                scene = scene,
                t = t,
                gait = 0,
                world = g.cols.toDouble(),
                cam = 0,
                x = g.cols * (0.5 + sin(t * 0.21) * 0.12),
                y = g.horizon + sin(t * 0.33) * g.rows * 0.018,
                act = "fly",
                dir = 0,
                time = t,
                left = Double.POSITIVE_INFINITY,
                spot = 0.0,
                pose = pose,
                trick = trick,
            )
        }
        val world = if (scene == 3) 2.6 else 3.0
        val actor = actorAt(stops, world, walk)
        var avg = 0.0
        for (i in 0 until 8) avg += actorAt(stops, world, walk - 0.2 * i).x / 8
        // 布景整格滚动；角色按未取整的相机定位后再统一取整一次，这样相机跟随时角色在屏上不抖。
        val view = maxOf(0.0, minOf(world - 1, avg - 0.5)) * g.cols
        val cam = floor(view).toInt()
        val x = TuneMath.jsRound(actor.x * g.cols - view) + cam
        // 四帧走路（接触、左脚过步、接触、右脚过步），每走 GAIT_STRIDE 个艺术像素换一帧，
        // 所以任意窗口尺寸下脚都和地面同速。一个艺术像素是 min(cols, 2 rows)/115 格。
        val walked = actor.time * WALK_SPEED * g.cols * 115 / minOf(g.cols, 2 * g.rows)
        val stride = floor(walked / GAIT_STRIDE).toInt() % 4
        // 安静段落停下的走路站在最近的接触帧上。
        val gait = if (actor.act == "walk") (if (pose.halt) stride and 1.inv() else stride) else 0
        var y = if (scene == 1) hillGround(g, x) else g.floor
        if (actor.act == "type") y -= 4
        if (scene == 2 && actor.act == "guitar") y -= 3
        return TuneStage(
            scene = scene,
            t = t,
            gait = gait,
            world = g.cols * world,
            cam = cam,
            x = (x - cam).toDouble(),
            y = y + 0.85,
            act = actor.act,
            dir = actor.dir,
            time = actor.time,
            left = actor.left,
            spot = actor.x / world,
            pose = pose,
            trick = trick,
        )
    }

    /** 剧本此刻的动作与剩余秒数（上游 `actAt`）。 */
    fun actAt(scene: Int, walk: Double): Pair<String, Double> {
        val stops = SCRIPTS[scene]
        if (stops.isEmpty()) return "fly" to Double.POSITIVE_INFINITY
        val actor = actorAt(stops, if (scene == 3) 2.6 else 3.0, walk)
        return actor.act to actor.left
    }
}
