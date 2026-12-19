package dev.folia.player.ui.player.lyric.tempera

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Typeface
import dev.folia.domain.playback.AudioClock
import dev.folia.domain.lyrics.tempera.TemperaCreditsMetadata
import dev.folia.domain.lyrics.tempera.TemperaDrumHits
import dev.folia.domain.lyrics.tempera.TemperaMeasure
import dev.folia.domain.lyrics.tempera.TemperaProgram
import dev.folia.domain.lyrics.tempera.TemperaThemeColors
import dev.folia.domain.lyrics.tempera.TemperaTuning
import dev.folia.domain.model.AnimationIntensity
import dev.folia.domain.model.WordColor
import dev.folia.gl.GlTextureView

/**
 * 推给凝彩渲染器的全部歌曲级输入（程序、主题配色、字体、字号、歌词着色、图片池）。
 *
 * 与上游 `TemperaSongContext` + 运行时选项对应：`songSeed` 只标记「是不是换了一首歌」，
 * 同一首歌内主题/封面取色/歌词变化也换新对象，但缺失歌曲身份时只静默换场、不播切歌。
 */
class TemperaPrepared(
    val songSeed: String,
    val program: TemperaProgram,
    val themeColors: TemperaThemeColors,
    val coverColors: List<String>,
    val lyricsFontScale: Double,
    val staticMode: Boolean,
    val fontFamilyKey: String,
    val fontWeight: Int,
    val typeface: Typeface,
    val measurer: TemperaMeasure.TextMeasurer,
    val wordColors: List<WordColor>,
    val animationIntensity: AnimationIntensity,
    /** 用户图片池 id → 已解码位图（内部持有引用，GL 线程只上传纹理）。 */
    val imageBitmaps: Map<String, Bitmap>,
    /** id → 贴图逻辑高度（等于位图像素高度，与上游 `texture.height` 一致）。 */
    val imageHeights: Map<String, Double>,
)

/**
 * 凝彩（tempera）的原生 GLES 3.0 视图。
 *
 * 与上游 Pixi 运行时一一对应：程序段落编译在 Compose 侧后台完成，GL 线程只做场景缓存、
 * 段落转场、逐字运动、差色反色、景深烘焙、墨染与后处理，每帧从播放时钟外推。
 */
class TemperaView(context: Context) : GlTextureView(context) {

    @Volatile
    var positionMs: Long = 0L

    @Volatile
    var playing: Boolean = false

    /** 统一音频时钟：有值时逐帧直接读连续播放位置；为 null 时退回快照锚定外推。 */
    @Volatile
    var audioClock: AudioClock? = null

    /** 歌曲级输入；null 时只画透明底。 */
    @Volatile
    var prepared: TemperaPrepared? = null

    /** 样式调参（拖动滑块时持续更新，不重建 GL 上下文）。 */
    @Volatile
    var tuning: TemperaTuning = TemperaTuning.DEFAULT

    /** 主题配色；没有歌曲时画框角标仍按主题主色绘制（上游 overlay 独立于节目）。 */
    @Volatile
    var themeColors: TemperaThemeColors? = null

    /** 片尾署名。 */
    @Volatile
    var metadata: TemperaCreditsMetadata = TemperaCreditsMetadata()

    /** 智能动感「墨染奥行」强度（0 关闭；>0 同时开启景深烘焙与视差）。 */
    @Volatile
    var inkStrength: Double = 0.0

    /** 当前曲目的鼓点时间线；缺失时墨染不显示。 */
    @Volatile
    var drumHits: TemperaDrumHits? = null

    /** 表面实际逻辑尺寸（dp）回推；与排版尺寸同源。 */
    @Volatile
    var onSurfaceSize: ((Double, Double) -> Unit)? = null

    private val glRenderer = TemperaRenderer(context.applicationContext, this)

    init {
        renderer = glRenderer
        renderMode = RENDERMODE_CONTINUOUSLY
        preserveEGLContextOnPause = true
    }

    fun update(positionMs: Long, playing: Boolean) {
        this.positionMs = positionMs
        this.playing = playing
        setAnimating(playing)
        invalidateFrame()
    }

    override fun onDetachedFromWindow() {
        super.onDetachedFromWindow()
        glRenderer.destroy()
    }
}
