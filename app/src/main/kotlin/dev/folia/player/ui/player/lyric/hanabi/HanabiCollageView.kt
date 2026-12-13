package dev.folia.player.ui.player.lyric.hanabi

import dev.folia.domain.lyrics.hanabi.HanabiEase
import dev.folia.domain.lyrics.hanabi.HanabiRandom
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin

/**
 * 拼贴件的逐帧摆姿态（上游 `collage/collageViews.ts`）。
 *
 * 上游全用精灵 / 平铺精灵（矩形用 `Texture.WHITE` 上色），不用 Graphics、不用遮罩：
 * 装饰带「擦出」靠改平铺精灵的宽度与 tilePosition，图案钉在带上不跟着动。这里一一对应到
 * [HanabiDraw.quad]（本地坐标 + 镜头矩阵）与 [HanabiBatch] 的纯色图元。
 *
 *   back：装饰带（胶片 / 剪切线 + 剪刀 / 蕾丝花边）、重复字、纸片、窗口、后层贴纸（在字底色块后面）
 *   front：贴纸、胶带、标签、开花时的图标贴纸、跟着尾迹升空的小图标、间奏的贴纸气球（在字前面，但都摆在字组外面）
 */
class HanabiCollageView(
    private val plan: HanabiCollage.Plan,
    private val textures: HanabiCollageTextures,
) {

    private val back = plan.items.filter { frontOf(it).not() }
    private val front = plan.items.filter { frontOf(it) }

    private fun frontOf(item: HanabiCollage.Item): Boolean = when (item) {
        is HanabiCollage.Sticker -> item.front
        is HanabiCollage.Tape -> true
        is HanabiCollage.Label -> true
        is HanabiCollage.Pop -> true
        is HanabiCollage.Whoosh -> true
        is HanabiCollage.Floater -> true
        else -> false
    }

    fun drawBack(time: Double, batch: HanabiBatch, matrix: HanabiMatrix) {
        for (item in back) drawItem(item, time, batch, matrix)
    }

    fun drawFront(time: Double, batch: HanabiBatch, matrix: HanabiMatrix) {
        for (item in front) drawItem(item, time, batch, matrix)
    }

    // ─── 姿态 ────────────────────────────────────────────────────────────

    private fun drawItem(item: HanabiCollage.Item, time: Double, batch: HanabiBatch, matrix: HanabiMatrix) {
        when (item) {
            is HanabiCollage.Strip -> drawStrip(item, time, batch, matrix)
            is HanabiCollage.Echo -> drawEcho(item, time, batch, matrix)
            is HanabiCollage.Patch -> drawPatch(item, time, batch, matrix)
            is HanabiCollage.Window -> drawWindow(item, time, batch, matrix)
            is HanabiCollage.Sticker -> drawSticker(item, time, batch, matrix)
            is HanabiCollage.Tape -> drawTape(item, time, batch, matrix)
            is HanabiCollage.Label -> drawLabel(item, time, batch, matrix)
            is HanabiCollage.Headline -> drawHeadline(item, time, batch, matrix)
            is HanabiCollage.Pop -> drawPop(item, time, batch, matrix)
            is HanabiCollage.Whoosh -> drawWhoosh(item, time, batch, matrix)
            is HanabiCollage.Floater -> drawFloater(item, time, batch, matrix)
        }
    }

    /** 弹出：0.32 秒 easeOutBack 到 1。 */
    private fun popIn(time: Double, at: Double, duration: Double = 0.32): Double =
        HanabiEase.easeOutBack((time - at) / duration, 2.4)

    /** 退场进度 0..1。 */
    private fun leave(time: Double, exitAt: Double, exitDuration: Double): Double =
        HanabiEase.clamp01((time - exitAt) / max(exitDuration, 0.05))

    /** 贴纸精灵的缩放：形状半径约是纹理边长的 0.34，加白边约 0.4。 */
    private fun stickerScale(size: Double): Double = size / (textures.stickerPx * 0.8)

    /** 本地坐标（相对件的位置 + 件的旋转）→ 容器坐标。 */
    private fun local(ox: Double, oy: Double, rotation: Double, x: Double, y: Double): DoubleArray {
        val c = cos(rotation)
        val s = sin(rotation)
        return doubleArrayOf(ox + x * c - y * s, oy + x * s + y * c)
    }

    /** 纯色矩形（上游的 `sprite(Texture.WHITE)` + tint）。 */
    private fun rect(
        batch: HanabiBatch,
        matrix: HanabiMatrix,
        x: Double,
        y: Double,
        width: Double,
        height: Double,
        rotation: Double,
        color: Int,
        alpha: Double,
    ) {
        HanabiDraw.quad(batch, matrix, batch.whiteTexture, x, y, width, height, rotation, color, alpha)
    }

    /** 居中的矩形，左上角相对件的位置给（上游 setRect 的用法）。 */
    private fun boxRect(
        batch: HanabiBatch,
        matrix: HanabiMatrix,
        ox: Double,
        oy: Double,
        rotation: Double,
        left: Double,
        top: Double,
        width: Double,
        height: Double,
        color: Int,
        alpha: Double,
    ) {
        if (width <= 0.01 || height <= 0.01) return
        val p = local(ox, oy, rotation, left + width / 2, top + height / 2)
        rect(batch, matrix, p[0], p[1], width, height, rotation, color, alpha)
    }

    /** 圆点（窗口标题栏的三颗按钮）。 */
    private fun dot(
        batch: HanabiBatch,
        matrix: HanabiMatrix,
        ox: Double,
        oy: Double,
        rotation: Double,
        x: Double,
        y: Double,
        radius: Double,
        color: Int,
        alpha: Double,
    ) {
        if (radius <= 0.05 || alpha <= 0.004) return
        val p = local(ox, oy, rotation, x, y)
        val s = matrix.scale
        batch.circle(
            matrix.applyX(p[0], p[1]), matrix.applyY(p[0], p[1]), radius * s,
            HanabiDraw.r(color), HanabiDraw.g(color), HanabiDraw.b(color),
            alpha.coerceIn(0.0, 1.0).toFloat(), segments = 20,
        )
    }

    /**
     * 沿一条轴平铺的带子：把长度切成若干段，每段一次 quad。
     *
     * 上游用 TilingSprite；这里手动切段，避免依赖 GL 的 REPEAT（贴纸类纹理用 CLAMP 更稳）。
     * [offset] 是图案沿轴走的像素（可负），起点由它取模得到——图案钉在整条带上，不跟着擦出的边缘走。
     */
    private fun band(
        batch: HanabiBatch,
        matrix: HanabiMatrix,
        textureId: Int,
        tile: Double,
        cx: Double,
        cy: Double,
        width: Double,
        height: Double,
        rotation: Double,
        offset: Double,
        color: Int,
        alpha: Double,
        vertical: Boolean = false,
    ) {
        if (tile <= 0.5 || width <= 0.01 || height <= 0.01 || alpha <= 0.004) return
        val length = if (vertical) height else width
        val across = if (vertical) width else height
        val cosR = cos(rotation)
        val sinR = sin(rotation)
        var travelled = 0.0
        var u0 = HanabiEase.wrap(offset, tile) / tile
        var guard = 0
        while (travelled < length - 0.01 && guard < 128) {
            val seg = min(length - travelled, tile * (1 - u0))
            if (seg <= 0.01) break
            val center = -length / 2 + travelled + seg / 2
            val px = if (vertical) cx - center * sinR else cx + center * cosR
            val py = if (vertical) cy + center * cosR else cy + center * sinR
            val w = if (vertical) across else seg
            val h = if (vertical) seg else across
            val u0f = (if (vertical) 0.0 else u0).toFloat()
            val v0f = (if (vertical) u0 else 0.0).toFloat()
            val u1f = (if (vertical) 1.0 else u0 + seg / tile).toFloat()
            val v1f = (if (vertical) u0 + seg / tile else 1.0).toFloat()
            HanabiDraw.quad(
                batch, matrix, textureId, px, py, w, h, rotation, color, alpha,
                u0 = u0f, v0 = v0f, u1 = u1f, v1 = v1f,
            )
            travelled += seg
            u0 = 0.0
            guard += 1
        }
    }

    private fun drawStrip(item: HanabiCollage.Strip, time: Double, batch: HanabiBatch, matrix: HanabiMatrix) {
        if (time <= item.at) return
        val tex = textures.strip(item.style, item.color, item.thickness)
        // 剪刀剪过整条线要一段时间，看得见它走；另外两种是快速擦出。
        val wipe = when (item.style) {
            HanabiStripStyle.CUT -> 1.25
            HanabiStripStyle.LACE -> 0.55
            else -> 0.42
        }
        val raw = HanabiEase.clamp01((time - item.at) / wipe)
        val enter = if (item.style == HanabiStripStyle.CUT) {
            raw * raw * (3 - 2 * raw)
        } else {
            HanabiEase.easeOutCubic(raw)
        }
        val exit = HanabiEase.easeInCubic(leave(time, item.exitAt, item.exitDuration))
        if (exit >= 1) return

        // 从 from 那一端擦出，退场时朝另一端收走。
        val startAt = if (item.from < 0) exit else 1 - enter
        val endAt = if (item.from < 0) enter else 1 - exit
        val x0 = -item.length / 2 + item.length * min(startAt, endAt)
        val width = item.length * max(0.0, abs(endAt - startAt))
        if (width <= 0.01) return
        val half = item.length / 2
        val center = local(item.x, item.y, item.rotation, x0 + width / 2, 0.0)

        // 胶片是直边，阴影用一块偏移的深色矩形；花边、剪切线的阴影画在纹理里。
        if (item.style == HanabiStripStyle.FILM) {
            val lift = item.thickness * 0.14
            val sp = local(item.x, item.y, item.rotation, x0 + width / 2 + lift, -item.thickness / 2 + lift * 1.3 + item.thickness / 2)
            boxRect(
                batch, matrix, sp[0], sp[1], item.rotation,
                -width / 2, -item.thickness / 2, width, item.thickness,
                HanabiCollage.CANDY_INK, 0.3,
            )
        }
        // 图案钉在整条带上：带的左缘移动多少，tilePosition 反向补多少；再加上图案自己沿带子走。
        band(
            batch, matrix, tex.id, tex.width,
            center[0], center[1], width, item.thickness, item.rotation,
            offset = item.speed * time - (x0 + half),
            color = 0xffffff, alpha = 1.0,
        )

        if (item.style == HanabiStripStyle.CUT) {
            // 一把剪刀在「剪开」的那一头，剪的时候一开一合。
            val age = time - item.at
            if (raw < 1 && exit <= 0) {
                val blade = textures.scissors(item.thickness)
                val edgeX = if (item.from < 0) x0 + width else x0
                val p = local(item.x, item.y, item.rotation, edgeX, 0.0)
                val squash = 1 - 0.3 * abs(sin(age * 16))
                HanabiDraw.quad(
                    batch, matrix, blade.id, p[0], p[1],
                    blade.width,
                    blade.height * squash,
                    item.rotation + (if (item.from < 0) 0.0 else Math.PI),
                    0xffffff, HanabiEase.clamp01(age / 0.12),
                )
            }
        }
    }

    private fun drawEcho(item: HanabiCollage.Echo, time: Double, batch: HanabiBatch, matrix: HanabiMatrix) {
        val enter = HanabiEase.easeOutCubic((time - item.at) / 0.6)
        val exit = leave(time, item.exitAt, item.exitDuration)
        val alpha = item.alpha * enter * (1 - exit)
        if (alpha <= 0.002) return
        val tex = textures.echo(item.text, item.color, item.size, item.axis)
        val scale = 1 + 0.06 * (1 - enter)
        if (item.axis == HanabiEchoAxis.X) {
            band(
                batch, matrix, tex.id, tex.width,
                item.x, item.y, item.width * scale, item.height * scale, item.rotation,
                offset = item.speed * time, color = 0xffffff, alpha = alpha,
            )
        } else {
            band(
                batch, matrix, tex.id, tex.height,
                item.x, item.y, item.width, item.height * scale, item.rotation,
                offset = item.speed * time, color = 0xffffff, alpha = alpha, vertical = true,
            )
        }
    }

    private fun drawPatch(item: HanabiCollage.Patch, time: Double, batch: HanabiBatch, matrix: HanabiMatrix) {
        if (time < item.at) return
        val exit = leave(time, item.exitAt, item.exitDuration)
        if (exit >= 1) return
        val enter = popIn(time, item.at, 0.36)
        val alpha = HanabiEase.clamp01((time - item.at) / 0.12) * (1 - exit)
        val scale = 1.14 - 0.14 * enter
        val rotation = item.rotation + 0.12 * (1 - min(1.0, enter))
        val oy = item.y + exit * item.height * 0.15
        val hw = item.width / 2 * scale
        val hh = item.height / 2 * scale
        val border = max(3.0, min(item.width, item.height) * 0.025) * scale

        // 阴影 → 白边 → 填充。
        boxRect(
            batch, matrix, item.x, oy, rotation,
            -hw - border + border * 2.2, -hh - border + border * 2.6,
            hw * 2 + border * 2, hh * 2 + border * 2,
            HanabiCollage.CANDY_INK, (if (item.dark) 0.35 else 0.3) * alpha,
        )
        boxRect(
            batch, matrix, item.x, oy, rotation,
            -hw - border, -hh - border, hw * 2 + border * 2, hh * 2 + border * 2,
            0xffffff, (if (item.dark) 0.9 else 1.0) * alpha,
        )
        boxRect(
            batch, matrix, item.x, oy, rotation,
            -hw, -hh, hw * 2, hh * 2,
            item.color, (if (item.dark) 0.86 else 1.0) * alpha,
        )
        if (item.pattern != HanabiPatchPattern.PLAIN) {
            val tex = textures.pattern(item.pattern)
            val p = local(item.x, oy, rotation, 0.0, 0.0)
            band(
                batch, matrix, tex.id, tex.width,
                p[0], p[1], hw * 2, hh * 2, rotation,
                offset = 0.0, color = 0xffffff,
                alpha = (if (item.dark) 0.16 else 0.45) * alpha,
            )
        }
    }

    private fun drawWindow(item: HanabiCollage.Window, time: Double, batch: HanabiBatch, matrix: HanabiMatrix) {
        if (time < item.at) return
        val exit = leave(time, item.exitAt, item.exitDuration)
        if (exit >= 1) return
        val enter = popIn(time, item.at, 0.34)
        val alpha = HanabiEase.clamp01((time - item.at) / 0.1) * (1 - HanabiEase.easeInCubic(exit))
        val scale = (0.86 + 0.14 * enter) * (1 - 0.12 * exit)
        val hw = item.width / 2
        val hh = item.height / 2
        val border = max(2.5, item.bar * 0.12) * scale
        val offset = item.bar * 0.32 * scale
        val w = item.width * scale
        val h = item.height * scale
        val bar = item.bar * scale
        val rotation = item.rotation
        val ox = item.x
        val oy = item.y

        fun rl(left: Double, top: Double, rw: Double, rh: Double, color: Int, a: Double) {
            boxRect(batch, matrix, ox, oy, rotation, left, top, rw, rh, color, a)
        }

        // 糖果粉的硬阴影：日系 PV 的界面窗口不用灰影。
        rl(-w / 2 + offset, -h / 2 + offset, w, h, HanabiCollage.CANDY[0], 0.85 * alpha)
        rl(-w / 2 - border, -h / 2 - border, w + border * 2, h + border * 2, 0xffffff, alpha)
        rl(-w / 2, -h / 2 + bar, w, h - bar, HanabiCollage.DEEP_CARD, 0.62 * alpha)
        val titleColor = HanabiCollage.CANDY[abs(Math.round(item.x + item.y).toInt()) % HanabiCollage.CANDY.size]
        rl(-w / 2, -h / 2, w, bar, titleColor, alpha)

        // 标题栏右边三颗圆点按钮。
        val buttons = intArrayOf(0xff8fb5, 0xffe27a, 0x8ff0c8)
        for (k in buttons.indices) {
            dot(
                batch, matrix, ox, oy, rotation,
                hw * scale - bar * (0.55 + k * 0.6), -h / 2 + bar / 2,
                bar * 0.21, buttons[k], alpha,
            )
        }
        // 标题文字：圆角胶囊里一行小字，左对齐贴在标题栏。
        val title = textures.label(item.title, titleColor, bar * 0.48)
        val tx = -hw * scale + bar * 0.25 + title.width * 0.92 / 2
        val ty = -h / 2 + bar / 2
        val tp = local(ox, oy, rotation, tx, ty)
        HanabiDraw.quad(
            batch, matrix, title.id, tp[0], tp[1],
            title.width * 0.92, title.height * 0.92, rotation, 0xffffff, alpha,
        )
    }

    private fun drawSticker(item: HanabiCollage.Sticker, time: Double, batch: HanabiBatch, matrix: HanabiMatrix) {
        if (time < item.at) return
        val exit = leave(time, item.exitAt, min(0.3, item.exitDuration))
        if (exit >= 1) return
        val tex = textures.sticker(item.shape, item.color, item.label)
        val enter = popIn(time, item.at)
        val age = time - item.at
        val base = stickerScale(item.size)
        val phase = HanabiEase.wrap(item.x * 0.013 + item.y * 0.007, HanabiEase.TAU)
        val scale = base * enter * (1 - HanabiEase.easeInCubic(exit))
        if (scale <= 0.0001) return
        val rotation = item.rotation + (1 - min(1.0, enter)) * 0.8 + sin(age * 2.6 + phase) * 0.07 + exit * 0.9
        val y = item.y + sin(age * 1.9 + phase) * item.size * 0.05
        HanabiDraw.quad(
            batch, matrix, tex.id, item.x, y,
            tex.width * scale, tex.height * scale, rotation, 0xffffff, 1.0,
        )
    }

    private fun drawTape(item: HanabiCollage.Tape, time: Double, batch: HanabiBatch, matrix: HanabiMatrix) {
        if (time < item.at) return
        val exit = leave(time, item.exitAt, item.exitDuration)
        if (exit >= 1) return
        val tex = textures.tape(item.color, item.pattern)
        // 「啪」地贴上：从稍大处压下来。
        val stick = HanabiEase.easeOutCubic((time - item.at) / 0.16)
        val k = 1.25 - 0.25 * stick
        HanabiDraw.quad(
            batch, matrix, tex.id, item.x, item.y,
            item.length * k, item.width * k, item.rotation, 0xffffff, stick * (1 - exit),
        )
    }

    private fun drawLabel(item: HanabiCollage.Label, time: Double, batch: HanabiBatch, matrix: HanabiMatrix) {
        if (time < item.at) return
        val exit = leave(time, item.exitAt, item.exitDuration)
        if (exit >= 1) return
        val tex = textures.label(item.text, item.color, item.size)
        val scale = popIn(time, item.at, 0.28) * (1 - HanabiEase.easeInCubic(exit))
        if (scale <= 0.0001) return
        HanabiDraw.quad(
            batch, matrix, tex.id, item.x, item.y,
            tex.width * scale, tex.height * scale, item.rotation, 0xffffff, 1.0,
        )
    }

    private fun drawHeadline(item: HanabiCollage.Headline, time: Double, batch: HanabiBatch, matrix: HanabiMatrix) {
        if (time < item.at) return
        val exit = leave(time, item.exitAt, item.exitDuration)
        if (exit >= 1) return
        val tex = textures.sound(item.text, item.color, item.size)
        val age = time - item.at
        val scale = popIn(time, item.at, 0.4) * (1 - HanabiEase.easeInCubic(exit))
        if (scale <= 0.0001) return
        val rotation = item.rotation + sin(age * 1.6) * 0.015
        val y = item.y + sin(age * 2.1) * item.size * 0.04
        HanabiDraw.quad(
            batch, matrix, tex.id, item.x, y,
            tex.width * scale, tex.height * scale, rotation, 0xffffff, 1.0,
        )
    }

    private fun drawPop(item: HanabiCollage.Pop, time: Double, batch: HanabiBatch, matrix: HanabiMatrix) {
        val age = time - item.at
        if (age < 0 || age > item.duration) return
        val tex = textures.icon(item.icon, item.color, item.size)
        val fade = HanabiEase.clamp01((age - (item.duration - 0.35)) / 0.35)
        // 跟着开花蹦出来：从小弹过 1 再落定、转着摆两下；最后往上飘着淡出。
        val pop = HanabiEase.easeOutBack(age / 0.24, 3.0)
        val swing = exp(-age / 0.18) * sin(age * 38) * 0.22
        val scale = max(0.0, pop) * (1 + 0.06 * fade)
        if (scale <= 0.0001) return
        HanabiDraw.quad(
            batch, matrix, tex.id, item.x, item.y - fade * item.size * 0.6,
            tex.width * scale, tex.height * scale, item.rotation + swing,
            0xffffff, 1 - HanabiEase.easeInCubic(fade),
        )
    }

    private fun drawWhoosh(item: HanabiCollage.Whoosh, time: Double, batch: HanabiBatch, matrix: HanabiMatrix) {
        val age = time - item.at
        val life = item.duration + 0.55
        if (age < 0 || age > life) return
        val tex = textures.icon(item.icon, item.color, item.size)
        val p = HanabiEase.easeOutCubic(age / item.duration)
        // 贴着尾迹的头、偏右一点往上走，一路转着；到顶后停一下再淡出。
        val x = item.fromX + (item.toX - item.fromX) * p + item.size * 0.8
        val y = item.fromY + (item.toY - item.fromY) * p + item.size * 0.3
        val alpha = HanabiEase.clamp01(age / 0.08) * (1 - HanabiEase.clamp01((age - item.duration - 0.2) / 0.35))
        val scale = 0.7 + 0.3 * HanabiEase.clamp01(age / item.duration)
        HanabiDraw.quad(
            batch, matrix, tex.id, x, y,
            tex.width * scale, tex.height * scale, p * Math.PI * 1.5, 0xffffff, alpha,
        )
    }

    private fun drawFloater(item: HanabiCollage.Floater, time: Double, batch: HanabiBatch, matrix: HanabiMatrix) {
        val age = time - item.at
        if (age < 0 || age > item.duration) return
        val tex = textures.sticker(item.shape, item.color, null)
        val p = age / item.duration
        val phase = HanabiEase.wrap(item.x * 0.017, HanabiEase.TAU)
        val x = item.x + sin(age * 2.2 + phase) * item.sway
        val y = item.y - item.rise * p
        val rotation = sin(age * 1.7 + phase) * 0.25
        val scale = stickerScale(item.size) * min(1.0, popIn(time, item.at, 0.3))
        if (scale <= 0.0001) return
        HanabiDraw.quad(
            batch, matrix, tex.id, x, y,
            tex.width * scale, tex.height * scale, rotation,
            0xffffff, 1 - HanabiEase.clamp01((p - 0.82) / 0.18),
        )
    }
}

/**
 * 整个场景单元一份的拼贴层（上游 `collage/unitCollage.ts`，屏幕坐标，不放进上升的世界里）：
 *   - back：满屏的网点底纹，按世界上升量的 0.35 倍视差往下流——画面空着的地方也看得出一直在往上走；
 *   - front：画面左缘一条竖着的电影胶片（齿孔 + 一格格粉彩画面，不带字），跟着世界的上升一起往下走。
 * 两层的位置只由 t 与 rise(t) 决定。
 */
class HanabiUnitCollage(
    private val width: Double,
    private val height: Double,
    seed: String,
    private val paper: Int,
    amount: Double,
    private val startTime: Double,
) {

    private val unit = min(width, height)
    private val random = HanabiRandom.rng("$seed:unit-collage")
    private val thickness = max(20.0, unit * 0.055)
    private val railColor = HanabiCollage.CANDY[min(
        HanabiCollage.CANDY.size - 1,
        (random() * HanabiCollage.CANDY.size).toInt(),
    )]
    private val dotsAlpha = 0.05 + 0.03 * min(1.0, amount)
    private val railX = max(thickness * 0.9, width * 0.022)
    private val drift = unit * 0.03

    /** 网点底纹：整屏一张 quad，UV 按屏幕尺寸 / 格宽算（纹理是 REPEAT）。 */
    fun drawBack(time: Double, rise: Double, batch: HanabiBatch, matrix: HanabiMatrix, textures: HanabiCollageTextures) {
        if (dotsAlpha <= 0.004) return
        val tex = textures.dotTile()
        val tile = tex.width
        if (tile <= 0.5) return
        val w = width * 1.2
        val h = height * 1.2
        // 往下流：v 偏移 = rise * 0.35 / 格高（与上游 tilePosition.y 一致）。
        val shift = HanabiEase.wrap(rise * 0.35, tile) / tile
        HanabiDraw.quad(
            batch, matrix, tex.id,
            width / 2, height / 2,
            w, h, 0.0, paper, dotsAlpha,
            u0 = 0f, v0 = shift.toFloat(), u1 = (w / tile).toFloat(), v1 = (h / tile + shift).toFloat(),
        )
    }

    /** 左缘竖排胶片：转 90° 的装饰带，图案随上升往下走。 */
    fun drawFront(time: Double, rise: Double, batch: HanabiBatch, matrix: HanabiMatrix, textures: HanabiCollageTextures) {
        val tex = textures.strip(HanabiStripStyle.FILM, railColor, thickness)
        if (tex.width <= 0.5) return
        val length = height * 1.3
        val offset = -(rise + drift * (time - startTime))
        var travelled = 0.0
        var u0 = HanabiEase.wrap(offset, tex.width) / tex.width
        var guard = 0
        while (travelled < length - 0.01 && guard < 160) {
            val seg = min(length - travelled, tex.width * (1 - u0))
            if (seg <= 0.01) break
            val center = -length / 2 + travelled + seg / 2
            // 带子的 +x 朝上 → 屏幕 y 反向。
            HanabiDraw.quad(
                batch, matrix, tex.id, railX, height / 2 - center, thickness, seg, 0.0,
                0xffffff, 0.92,
                u0 = u0.toFloat(), v0 = 0f, u1 = (u0 + seg / tex.width).toFloat(), v1 = 1f,
            )
            travelled += seg
            u0 = 0.0
            guard += 1
        }
    }
}
