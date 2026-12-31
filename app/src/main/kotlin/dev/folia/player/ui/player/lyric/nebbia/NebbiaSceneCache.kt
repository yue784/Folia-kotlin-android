package dev.folia.player.ui.player.lyric.nebbia

import android.content.Context
import android.graphics.Typeface
import android.util.Log
import android.util.LruCache
import dev.folia.domain.lyrics.ParsedLyrics
import dev.folia.domain.lyrics.nebbia.NebbiaChars
import dev.folia.domain.lyrics.nebbia.NebbiaCredits
import dev.folia.domain.lyrics.nebbia.NebbiaLaidLine
import dev.folia.domain.lyrics.nebbia.NebbiaRandom
import dev.folia.domain.lyrics.nebbia.NebbiaScene
import dev.folia.domain.lyrics.nebbia.NebbiaSceneParams
import dev.folia.domain.lyrics.nebbia.NebbiaSourceLine

/**
 * 一首歌在雾笺上的「预烘焙」结果：排版、逐字时间轴、大雨点全都算好，
 * 渲染器拿到就能直接画，不再在 GL 线程里做排版。
 *
 * 只由歌词、尺寸、字号和字形来源决定，因此可以按 key 缓存、跨进程复用（同一次运行内）。
 */
class NebbiaPrepared(
    val key: Long,
    val widthDp: Double,
    val heightDp: Double,
    val fontScale: Double,
    val songToken: Int,
    val laid: List<NebbiaLaidLine>,
    val words: List<List<List<Int>>>,
    val hits: NebbiaHits,
    val buildMs: Long,
) {
    /**
     * 尺寸是否还合用。
     *
     * 排版与渲染现在都用表面尺寸，正常情况下逐位相同；这里留 1% 容差只是兜住
     * 「表面刚变、新场景还没到」的那几帧，不能靠它去吸收两套不同来源的误差——
     * 早先用 0.5dp 精确匹配时，Compose 的 Float 与渲染器的 Double 末位不同就被整体丢弃，
     * 表现是只剩车窗。真正的解法是让尺寸只有一个来源，见 `NebbiaLyrics` 的 `surface`。
     */
    fun fits(w: Double, h: Double): Boolean {
        val dw = kotlin.math.abs(widthDp - w)
        val dh = kotlin.math.abs(heightDp - h)
        return dw <= maxOf(1.0, widthDp * 0.01) && dh <= maxOf(1.0, heightDp * 0.01)
    }
}

/**
 * 场景预烘焙：把 [NebbiaScene.buildNebbiaScene] 从 GL 线程挪到后台，并缓存最近几首。
 *
 * 进播放页时 Compose 在组合阶段就发起构建，等 GL 表面就绪时场景往往已经算完；
 * 即使没算完，渲染器也会先画「只有雨夜车窗」的画面，而不是黑屏。
 */
object NebbiaSceneCache {

    private const val TAG = "NebbiaSceneCache"
    const val SEED = "nebbia"

    /** 当前歌前后各留一首，换歌与切回都不必重算。 */
    private val cache = object : LruCache<Long, NebbiaPrepared>(3) {
        override fun entryRemoved(evicted: Boolean, key: Long, oldValue: NebbiaPrepared, newValue: NebbiaPrepared?) {
            // 排版结果是不可变的普通对象，交给 GC 即可。
        }
    }

    fun keyOf(
        songToken: Int,
        widthDp: Double,
        heightDp: Double,
        fontScale: Double,
        typeface: Typeface?,
        params: NebbiaSceneParams = NebbiaSceneParams(),
    ): Long {
        // 尺寸量化到 0.5dp 再入键：Compose 的 Float→Double 与 GL 侧 px/density 的末位不同，
        // 直接用 toRawBits() 会让「同一尺寸」算出两个键，首帧白烤一遍（见 15-剩余13种样式移植方案.md §16.5）。
        val w = (widthDp * 2.0).toLong()
        val h = (heightDp * 2.0).toLong()
        var k = songToken.toLong() * -0x61c8864680b583ebL
        k = k xor w
        k *= -0x7a1435958e1ffcebL
        k = k xor h
        k *= -0x3d4d51cb90ef72cbL
        k = k xor fontScale.toRawBits()
        k = k xor ((typeface?.hashCode() ?: 0).toLong() shl 17)
        k = k * -0x61c8864680b583ebL xor params.hashCode().toLong()
        return k
    }

    /** 只取缓存，不构建；尺寸对不上就当没有（旧排版的坐标不能用在新尺寸上）。 */
    fun peek(key: Long, widthDp: Double, heightDp: Double): NebbiaPrepared? {
        val hit = cache.get(key) ?: return null
        return if (hit.fits(widthDp, heightDp)) hit else null
    }

    /**
     * 构建（或复用）一首歌的排版。调用方必须在后台线程调用。
     *
     * @param params 只在构建时读取，不写入；渲染阶段用的是同一份默认值。
     */
    fun build(
        context: Context,
        typeface: Typeface,
        lyrics: ParsedLyrics,
        title: String,
        artist: String,
        widthDp: Double,
        heightDp: Double,
        fontScale: Double,
        songToken: Int,
        params: NebbiaSceneParams = NebbiaSceneParams(),
    ): NebbiaPrepared {
        val key = keyOf(songToken, widthDp, heightDp, fontScale, typeface, params)
        peek(key, widthDp, heightDp)?.let { return it }
        val started = System.nanoTime()
        val factory = NebbiaGlyphFactory(context.applicationContext ?: context, typeface)
        val source: List<NebbiaSourceLine> = NebbiaCredits.appendNebbiaCredits(
            NebbiaChars.buildNebbiaLines(lyrics.lines, SEED),
            title,
            artist,
        )
        val laid = NebbiaScene.buildNebbiaScene(
            source = source,
            glyphs = factory,
            params = params,
            widthDp = widthDp,
            heightDp = heightDp,
            fontScale = fontScale,
            seed = SEED,
            strokes = factory,
        )
        val words = source.map { it.words }
        val hits = NebbiaHits(NebbiaRandom.hashSeed(SEED))
        hits.buildBig(laid, words, widthDp, heightDp)
        val prepared = NebbiaPrepared(
            key = key,
            widthDp = widthDp,
            heightDp = heightDp,
            fontScale = fontScale,
            songToken = songToken,
            laid = laid,
            words = words,
            hits = hits,
            buildMs = (System.nanoTime() - started) / 1_000_000,
        )
        cache.put(key, prepared)
        Log.i(TAG, "预烘焙 ${laid.size} 行，${prepared.buildMs} ms（${widthDp.toInt()}x${heightDp.toInt()} dp）")
        if (laid.none { it.chars.isNotEmpty() }) {
            Log.w(TAG, "排版结果一个字都没有：字形来源可能不可用")
        }
        return prepared
    }
}
