package dev.folia.player.ui.player.background

import android.content.Context
import android.opengl.GLES20
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.viewinterop.AndroidView
import dev.folia.gl.GlTextureView
import dev.folia.player.ui.player.lyric.GlRenderLifecycle
import dev.folia.player.ui.theme.FoliaColors
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.FloatBuffer

/**
 * 星空背景（上游 `backgrounds/sora/SoraBackground.tsx` 的 GL_POINTS 着色器移植）。
 *
 * 150 个随机星点在屏幕上横向漂移、上下浮动并闪烁；片段着色器画圆形软点并按预乘 alpha 混合
 * （`ONE, ONE_MINUS_SRC_ALPHA`）。清屏用日光白 / 夜间黑；主题色变化时直接更新 uniform。
 * 暂停（`paused || staticMode`）时不推进时间，只在输入 / 尺寸变化时补一帧。
 */
class SoraBackgroundView(context: Context) : GlTextureView(context) {

    @Volatile
    var paused: Boolean = false

    @Volatile
    var particleColor: FloatArray = floatArrayOf(1f, 1f, 1f)

    @Volatile
    var accentColor: FloatArray = floatArrayOf(1f, 1f, 1f)

    @Volatile
    var clearColor: FloatArray = floatArrayOf(0f, 0f, 0f)

    private val soraRenderer = SoraRenderer(this)

    init {
        renderer = soraRenderer
        renderMode = RENDERMODE_CONTINUOUSLY
        preserveEGLContextOnPause = true
    }

    fun update(paused: Boolean, particle: FloatArray, accent: FloatArray, background: FloatArray) {
        this.paused = paused
        this.particleColor = particle
        this.accentColor = accent
        this.clearColor = background
        setAnimating(!paused)
        invalidateFrame()
    }
}

private class SoraRenderer(private val view: SoraBackgroundView) : GlTextureView.Renderer {

    private var program = 0
    private var aIndex = -1
    private var uResolution = -1
    private var uTime = -1
    private var uParticleColor = -1
    private var uParticleAccentColor = -1
    private var indices: FloatBuffer? = null
    private var width = 0
    private var height = 0
    private var time = 0f
    private var lastNanos: Long? = null

    override fun onSurfaceCreated() {
        program = createProgram(VERTEX_SHADER, FRAGMENT_SHADER)
        aIndex = GLES20.glGetAttribLocation(program, "a_index")
        uResolution = GLES20.glGetUniformLocation(program, "u_resolution")
        uTime = GLES20.glGetUniformLocation(program, "u_time")
        uParticleColor = GLES20.glGetUniformLocation(program, "u_particle_color")
        uParticleAccentColor = GLES20.glGetUniformLocation(program, "u_particle_accent_color")
        val data = FloatArray(PARTICLE_COUNT) { it.toFloat() }
        indices = ByteBuffer.allocateDirect(data.size * 4)
            .order(ByteOrder.nativeOrder())
            .asFloatBuffer()
            .apply {
                put(data)
                position(0)
            }
        time = 0f
        lastNanos = null
    }

    override fun onSurfaceChanged(width: Int, height: Int) {
        this.width = width
        this.height = height
    }

    override fun onDrawFrame() {
        val now = System.nanoTime()
        val paused = view.paused
        if (!paused) {
            val last = lastNanos
            if (last != null) time += (now - last) / 1_000_000_000f
            lastNanos = now
        } else {
            lastNanos = null
        }
        if (program == 0 || width <= 0 || height <= 0) return

        val bg = view.clearColor
        GLES20.glViewport(0, 0, width, height)
        GLES20.glClearColor(bg[0], bg[1], bg[2], 1f)
        GLES20.glClear(GLES20.GL_COLOR_BUFFER_BIT)
        GLES20.glEnable(GLES20.GL_BLEND)
        GLES20.glBlendFunc(GLES20.GL_ONE, GLES20.GL_ONE_MINUS_SRC_ALPHA)

        GLES20.glUseProgram(program)
        GLES20.glUniform2f(uResolution, width.toFloat(), height.toFloat())
        GLES20.glUniform1f(uTime, time)
        val particle = view.particleColor
        val accent = view.accentColor
        GLES20.glUniform3f(uParticleColor, particle[0], particle[1], particle[2])
        GLES20.glUniform3f(uParticleAccentColor, accent[0], accent[1], accent[2])

        val buffer = indices ?: return
        GLES20.glEnableVertexAttribArray(aIndex)
        GLES20.glVertexAttribPointer(aIndex, 1, GLES20.GL_FLOAT, false, 0, buffer)
        GLES20.glDrawArrays(GLES20.GL_POINTS, 0, PARTICLE_COUNT)
        GLES20.glDisableVertexAttribArray(aIndex)
    }

    override fun onReleased() {
        if (program != 0) {
            GLES20.glDeleteProgram(program)
            program = 0
        }
    }

    private fun createProgram(vertexSource: String, fragmentSource: String): Int {
        val vertex = compile(GLES20.GL_VERTEX_SHADER, vertexSource)
        val fragment = compile(GLES20.GL_FRAGMENT_SHADER, fragmentSource)
        val program = GLES20.glCreateProgram()
        GLES20.glAttachShader(program, vertex)
        GLES20.glAttachShader(program, fragment)
        GLES20.glLinkProgram(program)
        GLES20.glDeleteShader(vertex)
        GLES20.glDeleteShader(fragment)
        return program
    }

    private fun compile(type: Int, source: String): Int {
        val shader = GLES20.glCreateShader(type)
        GLES20.glShaderSource(shader, source)
        GLES20.glCompileShader(shader)
        return shader
    }

    private companion object {
        const val PARTICLE_COUNT = 150

        val VERTEX_SHADER = """
            attribute float a_index;
            uniform vec2 u_resolution;
            uniform float u_time;
            varying float v_color_type;
            varying float v_intensity_base;

            float hash2(vec2 p) {
              return fract(sin(dot(p, vec2(127.1, 311.7))) * 43758.5453123);
            }

            void main() {
              float seed = a_index * 123.456;

              float speed_rand = hash2(vec2(seed, 1.1));
              float size_rand = hash2(vec2(seed, 2.2));
              float y_rand = hash2(vec2(seed, 3.3));
              float x_rand = hash2(vec2(seed, 4.4));
              float blink_rand = hash2(vec2(seed, 5.5));
              float color_type_rand = hash2(vec2(seed, 6.6));

              float aspect = u_resolution.x / u_resolution.y;
              float speed = 0.008 + speed_rand * 0.024;
              float size = 0.0006 + 0.0032 * pow(size_rand, 3.8);

              float y = -0.45 + y_rand * 0.9;

              float margin = 0.05;
              float width = aspect + margin * 2.0;
              float x = fract(x_rand + u_time * speed);
              x = x * width - (aspect * 0.5 + margin);

              float wave = sin(u_time * 0.3 + y_rand * 6.283) * 0.005;

              float ndc_x = x / (aspect * 0.5);
              float ndc_y = (y + wave) / 0.5;

              gl_Position = vec4(ndc_x, ndc_y, 0.0, 1.0);

              float pointSize = size * u_resolution.y * 3.5;
              gl_PointSize = max(2.0, pointSize);

              float blink = 0.3 + 0.7 * sin(u_time * (1.0 + blink_rand * 2.5) + x_rand * 6.283);
              v_intensity_base = blink;
              v_color_type = color_type_rand;
            }
        """.trimIndent()

        val FRAGMENT_SHADER = """
            precision mediump float;
            uniform vec3 u_particle_color;
            uniform vec3 u_particle_accent_color;

            varying float v_color_type;
            varying float v_intensity_base;

            void main() {
              vec2 pc = gl_PointCoord - 0.5;
              float dist = length(pc);

              float alpha = smoothstep(0.5, 0.1, dist) * v_intensity_base;
              if (alpha < 0.01) discard;

              vec3 baseColor = v_color_type > 0.90 ? u_particle_accent_color : u_particle_color;

              gl_FragColor = vec4(baseColor * alpha, alpha);
            }
        """.trimIndent()
    }
}

/**
 * 星空背景的 Compose 入口（对应上游 `sora/entry.tsx` 的 `render`）：
 * 整块底色固定为日光白 / 夜间黑；`blank` 时不挂 GL 画布，只留纯色底。
 * [staticMode] 直接冻结星空（暂停推进时间）。
 */
@Composable
fun SoraBackground(
    colors: FoliaColors,
    isDaylight: Boolean,
    blank: Boolean,
    paused: Boolean,
    modifier: Modifier = Modifier,
) {
    val background = if (isDaylight) Color.White else Color.Black
    // 上游：主色解析失败时夜里用白、白天用黑；强调色解析失败回落主色。
    val particle = floatArrayOf(colors.primary.red, colors.primary.green, colors.primary.blue)
    val accent = floatArrayOf(colors.accent.red, colors.accent.green, colors.accent.blue)
    val clear = if (isDaylight) floatArrayOf(1f, 1f, 1f) else floatArrayOf(0f, 0f, 0f)
    var view by remember { mutableStateOf<SoraBackgroundView?>(null) }
    Box(modifier.background(background)) {
        if (!blank) {
            AndroidView(
                modifier = Modifier.fillMaxSize(),
                factory = { context ->
                    SoraBackgroundView(context).also { created ->
                        created.update(
                            paused = paused,
                            particle = particle,
                            accent = accent,
                            background = clear,
                        )
                        view = created
                    }
                },
                update = { updated ->
                    updated.update(
                        paused = paused,
                        particle = particle,
                        accent = accent,
                        background = clear,
                    )
                },
                onRelease = { released -> released.release() },
            )
            view?.let { GlRenderLifecycle(it) }
        }
    }
}
