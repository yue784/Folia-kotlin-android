package dev.folia.domain.model

import dev.folia.domain.lyrics.cappella.CappellaAvatarSource
import dev.folia.domain.lyrics.cappella.CappellaPackImage
import dev.folia.domain.lyrics.cappella.CappellaStyleCodec
import dev.folia.domain.lyrics.cappella.CappellaTuning
import dev.folia.domain.lyrics.tempera.TemperaColorMode
import dev.folia.domain.lyrics.tempera.TemperaLayerImage
import dev.folia.domain.lyrics.tempera.TemperaLayerImageAlign
import dev.folia.domain.lyrics.tempera.TemperaLayerImageDepth
import dev.folia.domain.lyrics.tempera.TemperaLayerImageVerticalAlign
import dev.folia.domain.lyrics.tempera.TemperaRenderOverride
import dev.folia.domain.lyrics.tempera.TemperaTuning
import dev.folia.domain.lyrics.tempera.TEMPERA_MAX_LAYER_IMAGES
import dev.folia.domain.lyrics.diorama.DioramaGeometryMode
import dev.folia.domain.lyrics.diorama.DioramaGeometryVisibility
import dev.folia.domain.lyrics.diorama.DioramaTuning
import dev.folia.domain.lyrics.diorama.resolveDioramaMoteCircumference
import dev.folia.domain.lyrics.diorama.resolveDioramaMoteRadial
import dev.folia.domain.lyrics.hanabi.HanabiColorMode
import dev.folia.domain.lyrics.hanabi.HanabiRenderQuality
import dev.folia.domain.lyrics.hanabi.HanabiTuning
import dev.folia.domain.lyrics.sonnet.SonnetTuning
import dev.folia.domain.lyrics.miro.MiroTuning
import dev.folia.domain.lyrics.tune.TuneCharacter
import dev.folia.domain.lyrics.tune.TuneSceneChoice
import dev.folia.domain.lyrics.tune.TuneTuning
import java.net.URLDecoder
import java.net.URLEncoder

/**
 * 播放页歌词样式。id 与上游 `src/types/visualizerModes.ts` 的 mode 字符串一致，
 * 设置里存 id，跨端配置可以对得上。
 *
 * 第一批是**纯 Compose 文本**五种：`monet`（已有）、`classic`、`still`、`tilt`、`partita`。
 * 第二批是纯 Canvas / 离屏文本实现的五种：`cadenza`（心象）、`claddagh`（回环）、
 * `cappella`（群唱）、`fume`（浮名）、`pendolo`（时计，取上游 Canvas2D 回退路径）。
 * 上游剩下的 machi、metaphor 等依赖 Pixi 滤镜，尚未移植。
 */
enum class LyricVisualStyle(val key: String, val label: String, val hint: String) {
    /** 莫奈：左侧歌词列 + 左上曲目块，逐字点亮 + 脉冲（本仓库既有实现）。 */
    MONET("monet", "莫奈", "左侧歌词列，逐字点亮"),

    /** 流光：单行居中，词各自从随机方向飞入、弹簧落位（上游 `classic`）。 */
    CLASSIC("classic", "流光", "单行居中，逐词飞入"),

    /** 静止：三行静态歌词，当前行放大（上游 `still`）。 */
    STILL("still", "静止", "三行静态，低占用"),

    /** 倾诉：一行拆 1~4 段，主行水平、副行斜体错落（上游 `tilt`）。 */
    TILT("tilt", "倾诉", "主行水平，副行倾斜"),

    /** 云阶：一行切成若干块，竖向码成一列、左右交错（上游 `partita`）。 */
    PARTITA("partita", "云阶", "分块竖排，左右错落"),

    /** 心象：整行散成云，焦点词被放大居中、光圈套住（上游 `cadenza`）。 */
    CADENZA("cadenza", "心象", "字散成云，焦点词套光圈"),

    /** 回环：一行字沿倾斜椭圆环排开，换行时整环转半圈（上游 `claddagh`）。 */
    CLADDAGH("claddagh", "回环", "椭圆环排字，整环转动"),

    /** 群唱：歌词变成左右交替的聊天气泡，逐字浮现（上游 `cappella`）。 */
    CAPPELLA("cappella", "群唱", "歌词排成聊天气泡"),

    /** 浮名：全曲排成一篇文章，相机在字里行间推移（上游 `fume`）。 */
    FUME("fume", "浮名", "全曲成文，相机穿行"),

    /** 时计：表盘齿轮 + 沿弧线排布的歌词，换行棘轮式转动（上游 `pendolo`）。 */
    PENDOLO("pendolo", "时计", "表盘齿轮，弧线排词"),

    /** 雾笺：雨夜车窗，歌词按笔顺一笔一笔写在起雾的玻璃上（上游 `nebbia`，GLES 3.0）。 */
    NEBBIA("nebbia", "雾笺", "雨夜车窗，手写歌词起雾"),

    /** 花火：夜空里放烟花，歌词逐字炸开成色带，MG 装饰件跟着字跑（上游 `hanabi`，GLES 3.0）。 */
    HANABI("hanabi", "花火", "夜空烟花，逐字炸开"),

    /**
     * 绘光：体积光柱穿过烟雾，歌词落在光束里，唱到哪个字就被哪束光照亮
     * （上游 `lumiere`，GLES 3.0 双组 bloom + 全屏光场 pass）。
     */
    LUMIERE("lumiere", "绘光", "光柱穿雾，逐字被照亮"),

    /**
     * 商籁：海报式排版 —— 每段选一个主词放大、其余按编辑栏/冲击/拼贴等版式落位，
     * 镜头缓慢推近，画框是四角的非对称角标（上游 `sonnet`）。
     */
    SONNET("sonnet", "商籁", "海报排版，镜头推近"),

    /**
     * 凝彩：色块构图导演 —— 每段歌词按种子确定性切分成若干镜头，
     * 每个镜头从 121 种构图里挑一种拼贴色块/网点/排线/文字，歌词逐字入场；
     * 支持墨染奥行（鼓点墨斑 + 景深视差）与电影后处理（上游 `tempera`，GLES 3.0）。
     */
    TEMPERA("tempera", "凝彩", "色块构图，逐字拼贴"),

    /**
     * 镜台：点阵化的歌词行在 3D 空间里排成路径，逐行立起，镜头跟着歌词运镜；
     * 点云粒子、背景尘埃、跟唱逐单元辉光/出窍/渐变与关键字着色（上游 `diorama`，GLES 3.0）。
     */
    DIORAMA("diorama", "镜台", "点阵文字穿行，镜头跟歌词运镜"),

    /**
     * 调谐：终端字符网格搭出场景，像素小人随拍点头、踏步、挥手、跳起；像素字体的歌词横幅
     * 逐帧小数格滑动，关键字按主题着色（上游 `tune`，GLES 3.0）。
     */
    TUNE("tune", "调谐", "像素歌词，角色随拍起舞"),

    /**
     * 米偌：流动的细线上方逐笔手写歌词，纸面、题注与行内字幕同页呈现；
     * 可选雾笺街景雪夜（上游 `miro`，Canvas2D + GLES 3.0 街景）。
     */
    MIRO("miro", "米偌", "纸面上逐笔手写歌词"),

    ;

    /**
     * 该样式是否按词排版（上游 registry 的 `usesWordSegmentation`）。
     *
     * 与上游一致：classic / partita / sonnet / tempera / nebbia / lumiere / hanabi 都是 true。
     * icu-folia 预切只在这种样式下触发；`wordSegments` 也由这些样式消费。
     */
    val usesWordSegmentation: Boolean
        get() = this == CLASSIC || this == PARTITA || this == SONNET || this == TEMPERA ||
            this == NEBBIA || this == LUMIERE || this == HANABI

    companion object {
        fun fromKey(key: String?): LyricVisualStyle =
            entries.firstOrNull { it.key == key } ?: MONET
    }
}

/** 歌词样式的持久化键与各样式自有的调参键（与上游 localStorage 键同风格）。 */
object LyricStyleKeys {
    /** 当前样式 id，取值见 [LyricVisualStyle.key]。 */
    const val STYLE = "lyric_visual_style"

    // ---- classic（上游 `classic_tuning`）----
    const val CLASSIC_WORD_ROTATION = "classic_word_rotation"
    const val CLASSIC_BREATHING_FLOAT = "classic_breathing_float"
    const val CLASSIC_WORD_SPACING = "classic_word_spacing"
    const val CLASSIC_AVOID_OVERLAP = "classic_avoid_overlap"
    const val CLASSIC_LEGACY_LAYOUT = "classic_legacy_layout"
    const val CLASSIC_HANDWRITING = "classic_handwriting"

    // ---- cadenza（上游 `cadenza_tuning`）----
    const val CADENZA_HANDWRITING = "cadenza_handwriting"
    const val CADENZA_RENDER_SCALE = "cadenza_render_scale"

    // ---- tilt（上游 `tilt_tuning`）----
    const val TILT_SPLIT_PROBABILITY = "tilt_split_probability"
    const val TILT_STYLE_PROBABILITY = "tilt_style_probability"
    const val TILT_COLOR_SCHEME = "tilt_color_scheme"

    // ---- partita（上游 `partita_tuning`）----
    const val PARTITA_GUIDE_LINES = "partita_guide_lines"
    const val PARTITA_SEMANTIC_LAYOUT = "partita_semantic_layout"
    const val PARTITA_STAGGER_MIN = "partita_stagger_min"
    const val PARTITA_STAGGER_MAX = "partita_stagger_max"
    const val PARTITA_AVOID_OVERLAP = "partita_avoid_overlap"
    const val PARTITA_HANDWRITING = "partita_handwriting"

    // ---- lumiere（上游 `lumiere_tuning`）----
    const val LUMIERE_LIGHT_INTENSITY = "lumiere_light_intensity"
    const val LUMIERE_AUDIO_RESPONSE = "lumiere_audio_response"
    const val LUMIERE_FOG_DENSITY = "lumiere_fog_density"
    const val LUMIERE_DARK_FIELD = "lumiere_dark_field"
    const val LUMIERE_BLOOM = "lumiere_bloom"
    const val LUMIERE_TEXT_BLOOM = "lumiere_text_bloom"
    const val LUMIERE_UNLIT_OPACITY = "lumiere_unlit_opacity"
    const val LUMIERE_DECAY = "lumiere_decay"
    const val LUMIERE_ECHO = "lumiere_echo"
    const val LUMIERE_LINE_ART = "lumiere_line_art"
    const val LUMIERE_FRONT_BOKEH = "lumiere_front_bokeh"
    const val LUMIERE_OVERLAY_FRAME = "lumiere_overlay_frame"
    const val LUMIERE_TEXT_ONLY = "lumiere_text_only"
    const val LUMIERE_THEME_COLOR_MIX = "lumiere_theme_color_mix"
    const val LUMIERE_HIDE_TRAILS = "lumiere_hide_trails"
    const val LUMIERE_FOG_OCTAVES = "lumiere_fog_octaves"
    const val LUMIERE_MOTE_AMOUNT = "lumiere_mote_amount"
    const val LUMIERE_WINDOW_NEIGHBORS = "lumiere_window_neighbors"
    const val LUMIERE_TRAILS = "lumiere_trails"
    const val LUMIERE_SEAMLESS_TRANSITIONS = "lumiere_seamless_transitions"
    const val LUMIERE_KEYWORD_COLORS = "lumiere_keyword_colors"
    const val LUMIERE_THEME_ICONS = "lumiere_theme_icons"
    const val LUMIERE_RENDER_QUALITY = "lumiere_render_quality"
    const val LUMIERE_RENDER_SCALE = "lumiere_render_scale"
    const val LUMIERE_RENDER_ANTIALIAS = "lumiere_render_antialias"

    // ---- claddagh（上游 `claddagh_tuning` 的扁平化键）----
    const val CLADDAGH_FOCUS_SCALE_RATIO = "claddagh_focus_scale_ratio"
    const val CLADDAGH_RADIUS_SCALE = "claddagh_radius_scale"
    const val CLADDAGH_ELLIPSE_TILT_DEG = "claddagh_ellipse_tilt_deg"
    const val CLADDAGH_SHOW_AXIS_LINE = "claddagh_show_axis_line"
    const val CLADDAGH_LETTER_SPACING_OFFSET = "claddagh_letter_spacing_offset"
    const val CLADDAGH_POSITION_X = "claddagh_position_x"
    const val CLADDAGH_POSITION_Y = "claddagh_position_y"
    const val CLADDAGH_SHOW_TRANSLATION = "claddagh_show_translation"
    const val CLADDAGH_TRANSLATION_SCALE = "claddagh_translation_scale"
    const val CLADDAGH_TRANSLATION_LETTER_SPACING_OFFSET = "claddagh_translation_letter_spacing_offset"

    // ---- fume（上游 `fume_tuning` 的扁平化键）----
    const val FUME_HIDE_PRINT_SYMBOLS = "fume_hide_print_symbols"
    const val FUME_DISABLE_GEOMETRIC_BACKGROUND = "fume_disable_geometric_background"
    const val FUME_BACKGROUND_OBJECT_OPACITY = "fume_background_object_opacity"
    const val FUME_TEXT_HOLD_RATIO = "fume_text_hold_ratio"
    const val FUME_CAMERA_TRACKING_MODE = "fume_camera_tracking_mode"
    const val FUME_CAMERA_SPEED = "fume_camera_speed"
    const val FUME_GLOW_INTENSITY = "fume_glow_intensity"
    const val FUME_HERO_SCALE = "fume_hero_scale"
    const val FUME_HANDWRITING = "fume_handwriting"

    // ---- nebbia（上游 `nebbia_tuning` 的扁平化键）----
    const val NEBBIA_APPEAR = "nebbia_appear"
    const val NEBBIA_FADE = "nebbia_fade"
    const val NEBBIA_LAYOUTS = "nebbia_layouts"
    const val NEBBIA_BEHIND = "nebbia_behind"
    const val NEBBIA_GLASS = "nebbia_glass"
    const val NEBBIA_SCENERY = "nebbia_scenery"
    const val NEBBIA_RAIN = "nebbia_rain"
    const val NEBBIA_CREDITS = "nebbia_credits"
    const val NEBBIA_DIRECT_WRITE = "nebbia_direct_write"
    const val NEBBIA_JITTER = "nebbia_jitter"
    const val NEBBIA_WARP = "nebbia_warp"
    const val NEBBIA_MIST = "nebbia_mist"
    const val NEBBIA_HOLD = "nebbia_hold"
    const val NEBBIA_REFOG = "nebbia_refog"
    const val NEBBIA_STROKE_WIDTH = "nebbia_stroke_width"
    const val NEBBIA_WRITE_SPEED = "nebbia_write_speed"
    const val NEBBIA_DOODLE = "nebbia_doodle"
    const val NEBBIA_BUS_SPEED = "nebbia_bus_speed"
    const val NEBBIA_NEON = "nebbia_neon"
    const val NEBBIA_SPOT = "nebbia_spot"
    const val NEBBIA_SPOT_X = "nebbia_spot_x"
    const val NEBBIA_RAIN_HIT = "nebbia_rain_hit"
    const val NEBBIA_RAIN_BIG = "nebbia_rain_big"
    const val NEBBIA_BUMP = "nebbia_bump"
    const val NEBBIA_JELLIES = "nebbia_jellies"
    const val NEBBIA_JELLY_SIZE = "nebbia_jelly_size"
    const val NEBBIA_BUBBLES = "nebbia_bubbles"
    const val NEBBIA_DEW = "nebbia_dew"
    const val NEBBIA_DEW_SIZE = "nebbia_dew_size"
    const val NEBBIA_DEW_GLINT = "nebbia_dew_glint"
    const val NEBBIA_SNOW = "nebbia_snow"
    const val NEBBIA_SNOW_SIZE = "nebbia_snow_size"
    const val NEBBIA_SNOW_MELT = "nebbia_snow_melt"
    const val NEBBIA_SNOW_GROUND_MELT = "nebbia_snow_ground_melt"
    const val NEBBIA_SNOW_GROUND_LIGHT = "nebbia_snow_ground_light"

    // ---- tempera（上游 `tempera_tuning` 的扁平化键）----
    const val TEMPERA_RENDER_SCALE = "tempera_render_scale"
    const val TEMPERA_RENDER_ANTIALIAS = "tempera_render_antialias"
    const val TEMPERA_CAMERA_INTENSITY = "tempera_camera_intensity"
    const val TEMPERA_GLYPH_MOTION = "tempera_glyph_motion"
    const val TEMPERA_WHOLE_LINE_LYRICS = "tempera_whole_line_lyrics"
    const val TEMPERA_GLYPH_SETTLE_STRETCH = "tempera_glyph_settle_stretch"
    const val TEMPERA_DEPTH_OF_FIELD = "tempera_depth_of_field"
    const val TEMPERA_DEPTH_PAN = "tempera_depth_pan"
    const val TEMPERA_GLYPH_DEPTH = "tempera_glyph_depth"
    const val TEMPERA_COLOR_MODE = "tempera_color_mode"
    const val TEMPERA_SHOW_BLOCKS = "tempera_show_blocks"
    const val TEMPERA_SHOW_DECOR = "tempera_show_decor"
    const val TEMPERA_SHOW_CORNER_MARKS = "tempera_show_corner_marks"
    const val TEMPERA_TEXT_INVERSION = "tempera_text_inversion"
    const val TEMPERA_LAYER_IMAGES = "tempera_layer_images"
    const val TEMPERA_LAYER_IMAGE_DEPTH = "tempera_layer_image_depth"
    const val TEMPERA_LAYER_IMAGE_FREQUENCY = "tempera_layer_image_frequency"
    const val TEMPERA_ENABLE_TRANSITIONS = "tempera_enable_transitions"
    const val TEMPERA_TEXTURE_RESOLUTION = "tempera_texture_resolution"
    const val TEMPERA_POST_PROCESS_ENABLED = "tempera_post_process_enabled"
    const val TEMPERA_POST_PROCESS_TEXTURE_COMPRESSION = "tempera_post_process_texture_compression"
    const val TEMPERA_POST_PROCESS_GRAIN = "tempera_post_process_grain"
    const val TEMPERA_POST_PROCESS_CONTRAST = "tempera_post_process_contrast"
    const val TEMPERA_POST_PROCESS_RGB_SHIFT = "tempera_post_process_rgb_shift"
    const val TEMPERA_POST_PROCESS_VIGNETTE = "tempera_post_process_vignette"
    const val TEMPERA_POST_PROCESS_LENS_DISTORTION = "tempera_post_process_lens_distortion"

    // ---- diorama（上游 `diorama_tuning` 的扁平化键）----
    const val DIORAMA_RENDER_SCALE = "diorama_render_scale"
    const val DIORAMA_RENDER_ANTIALIAS = "diorama_render_antialias"
    const val DIORAMA_CAMERA_SPEED = "diorama_camera_speed"
    const val DIORAMA_MOTION_AMOUNT = "diorama_motion_amount"
    const val DIORAMA_AUDIO_REACTIVITY = "diorama_audio_reactivity"
    const val DIORAMA_GEOMETRY_ENABLED = "diorama_geometry_enabled"
    const val DIORAMA_GEOMETRY_MODE = "diorama_geometry_mode"
    const val DIORAMA_GEOMETRY_STRANDS = "diorama_geometry_strands"
    const val DIORAMA_GEOMETRY_BLOBS = "diorama_geometry_blobs"
    const val DIORAMA_GEOMETRY_RIBBONS = "diorama_geometry_ribbons"
    const val DIORAMA_GEOMETRY_RINGS = "diorama_geometry_rings"
    const val DIORAMA_PARTICLE_DENSITY = "diorama_particle_density"
    const val DIORAMA_PARTICLE_SCALE = "diorama_particle_scale"
    const val DIORAMA_PARTICLE_GLOW_ENABLED = "diorama_particle_glow_enabled"
    const val DIORAMA_PARTICLE_GLOW_INTENSITY = "diorama_particle_glow_intensity"
    const val DIORAMA_SHOW_PARTICLES = "diorama_show_particles"
    const val DIORAMA_BACKGROUND_PARTICLE_CIRCUMFERENCE = "diorama_background_particle_circumference"
    const val DIORAMA_BACKGROUND_PARTICLE_RADIAL = "diorama_background_particle_radial"
    const val DIORAMA_GLOW_ENABLED = "diorama_glow_enabled"
    const val DIORAMA_GLOW_INTENSITY = "diorama_glow_intensity"
    const val DIORAMA_SOUL_ENABLED = "diorama_soul_enabled"
    const val DIORAMA_SOUL_INTENSITY = "diorama_soul_intensity"
    const val DIORAMA_SOUL_ACTIVE_ENABLED = "diorama_soul_active_enabled"
    const val DIORAMA_GRADIENT_ENABLED = "diorama_gradient_enabled"
    const val DIORAMA_GRADIENT_INTENSITY = "diorama_gradient_intensity"
    const val DIORAMA_KEYWORD_COLORING_ENABLED = "diorama_keyword_coloring_enabled"

    // ---- sonnet（上游 `sonnet_tuning` 的扁平化键）----
    const val SONNET_CAMERA_INTENSITY = "sonnet_camera_intensity"
    const val SONNET_TYPOGRAPHY_MOTION = "sonnet_typography_motion"
    const val SONNET_MG_DENSITY = "sonnet_mg_density"
    const val SONNET_OUTER_FRAME_MODE = "sonnet_outer_frame_mode"
    const val SONNET_SHOW_ONLY_TEXT = "sonnet_show_only_text"
    const val SONNET_SHOW_GUIDE = "sonnet_show_guide"
    const val SONNET_SHOW_BACKGROUND_MG = "sonnet_show_background_mg"
    const val SONNET_SHOW_FIXED_GEO = "sonnet_show_fixed_geo"
    const val SONNET_SHOW_GIANT_DECORATIVE_TEXT = "sonnet_show_giant_decorative_text"
    const val SONNET_SHOW_BACKGROUND_DECOR = "sonnet_show_background_decor"
    const val SONNET_ENABLE_TRANSITIONS = "sonnet_enable_transitions"
    const val SONNET_TEXTURE_RESOLUTION = "sonnet_texture_resolution"
    const val SONNET_POST_PROCESS_ENABLED = "sonnet_post_process_enabled"
    const val SONNET_POST_PROCESS_GRAIN = "sonnet_post_process_grain"
    const val SONNET_POST_PROCESS_CONTRAST = "sonnet_post_process_contrast"
    const val SONNET_POST_PROCESS_RGB_SHIFT = "sonnet_post_process_rgb_shift"
    const val SONNET_POST_PROCESS_HALFTONE = "sonnet_post_process_halftone"
    const val SONNET_POST_PROCESS_VIGNETTE = "sonnet_post_process_vignette"
    const val SONNET_POST_PROCESS_LENS_DISTORTION = "sonnet_post_process_lens_distortion"
    const val SONNET_POST_PROCESS_LENS_DISPERSION = "sonnet_post_process_lens_dispersion"

    // ---- hanabi（上游 `hanabi_tuning` 的扁平化键）----
    const val HANABI_COLOR_MODE = "hanabi_color_mode"
    const val HANABI_SPARK_AMOUNT = "hanabi_spark_amount"
    const val HANABI_ORNAMENT_AMOUNT = "hanabi_ornament_amount"
    const val HANABI_TEXT_MOTION = "hanabi_text_motion"
    const val HANABI_BLOCK_OPACITY = "hanabi_block_opacity"
    const val HANABI_RISE_SPEED = "hanabi_rise_speed"
    const val HANABI_SPIN = "hanabi_spin"
    const val HANABI_AMBIENT = "hanabi_ambient"
    const val HANABI_GLOW = "hanabi_glow"
    const val HANABI_BLOOM = "hanabi_bloom"
    const val HANABI_CHORUS_BLOOM = "hanabi_chorus_bloom"
    const val HANABI_LAUNCHES = "hanabi_launches"
    const val HANABI_OVERLAY_FRAME = "hanabi_overlay_frame"
    const val HANABI_TEXT_ONLY = "hanabi_text_only"
    const val HANABI_SKY = "hanabi_sky"
    const val HANABI_COLLAGE = "hanabi_collage"
    const val HANABI_RENDER_QUALITY = "hanabi_render_quality"

    // ---- pendolo（上游 `pendolo_tuning` 的扁平化键）----
    const val PENDOLO_WHEEL_CENTER_X = "pendolo_wheel_center_x"
    const val PENDOLO_WHEEL_CENTER_Y = "pendolo_wheel_center_y"
    const val PENDOLO_ARC_RADIUS = "pendolo_arc_radius"
    const val PENDOLO_ARC_ANGLE_DEG = "pendolo_arc_angle_deg"
    const val PENDOLO_TICK_SNAPPINESS = "pendolo_tick_snappiness"
    const val PENDOLO_ACTIVE_SCALE = "pendolo_active_scale"
    const val PENDOLO_SHOW_GEAR_DECOR = "pendolo_show_gear_decor"
    const val PENDOLO_SHOW_CENTER_GRADIENT = "pendolo_show_center_gradient"
    const val PENDOLO_SHOW_COVER_ON_WATCH_FACE = "pendolo_show_cover_on_watch_face"
    const val PENDOLO_ENABLE_LINE_GLOW = "pendolo_enable_line_glow"
    const val PENDOLO_MIRROR_LAYOUT = "pendolo_mirror_layout"
    const val PENDOLO_TILT_DEG = "pendolo_tilt_deg"
    const val PENDOLO_TILT_AXIS_DEG = "pendolo_tilt_axis_deg"
    const val PENDOLO_PARALLAX_DEPTH = "pendolo_parallax_depth"
    const val PENDOLO_HUB_VIEW = "pendolo_hub_view"
    const val PENDOLO_HUB_VIEW_HEIGHT = "pendolo_hub_view_height"
    const val PENDOLO_HUB_VIEW_BACK = "pendolo_hub_view_back"

    // ---- cappella（上游 `cappella_tuning` 的扁平化键）----
    const val CAPPELLA_SHOW_EMO_MESSAGES = "cappella_show_emo_messages"
    const val CAPPELLA_EMOJI_PACK_SOURCE = "cappella_emoji_pack_source"
    const val CAPPELLA_AVATAR_SOURCE = "cappella_avatar_source"
    const val CAPPELLA_CUSTOM_AVATAR_PACK = "cappella_custom_avatar_pack"
    const val CAPPELLA_CUSTOM_EMOJI_PACK = "cappella_custom_emoji_pack"

    // ---- tune（上游 `tune_tuning` 的扁平化键）----
    const val TUNE_CHARACTER = "tune_character"
    const val TUNE_SCENE = "tune_scene"
    const val TUNE_KEYWORD_COLORS = "tune_keyword_colors"

    // ---- miro（上游 `miro_tuning` 的扁平化键）----
    const val MIRO_SNOW_NIGHT = "miro_snow_night"
    const val MIRO_SWAP_TRANSLATION = "miro_swap_translation"
    const val MIRO_TRANSPARENT = "miro_transparent"
    const val MIRO_KEYWORD_COLORS = "miro_keyword_colors"
    const val MIRO_THEME_COLOR_MIX = "miro_theme_color_mix"

    /** 底部共享字幕的档位（上游 `subtitleOverlayLayout`），默认 `translation`。 */
    const val SUBTITLE_OVERLAY_LAYOUT = "subtitle_overlay_layout"
}

/**
 * 凝彩图片池（`TEMPERA_LAYER_IMAGES`）的字符串编解码。
 *
 * 上游把图片池存成 JSON 数组；本端 domain 不依赖 JSON 库，用
 * 「URL 编码字段 + `|` 分隔字段 + `\n` 分隔条目」的等价格式，
 * 字段顺序固定为 `id|name|align|verticalAlign|scale|opacity`。
 * 解析规则与上游 `sanitizeLayerImages` 对齐：非法条目丢弃、id 为空的丢弃、
 * 枚举回退默认值、数值夹范围、最多 16 项。
 */
object TemperaStyleCodec {

    private val RENDER_SCALES = setOf(0.5f, 0.75f, 1f, 1.5f, 2f)

    fun encodeLayerImages(images: List<TemperaLayerImage>): String =
        images.take(TEMPERA_MAX_LAYER_IMAGES).joinToString("\n") { image ->
            listOf(
                URLEncoder.encode(image.id, "UTF-8"),
                URLEncoder.encode(image.name, "UTF-8"),
                image.align.key,
                image.verticalAlign.key,
                image.scale.toString(),
                image.opacity.toString(),
            ).joinToString("|")
        }

    fun decodeLayerImages(raw: String?): List<TemperaLayerImage> {
        if (raw.isNullOrEmpty()) return emptyList()
        val result = ArrayList<TemperaLayerImage>()
        for (entry in raw.split('\n')) {
            if (result.size >= TEMPERA_MAX_LAYER_IMAGES) break
            val parts = entry.split('|')
            if (parts.size < 6) continue
            val id = runCatching { URLDecoder.decode(parts[0], "UTF-8") }.getOrNull().orEmpty()
            if (id.isEmpty()) continue
            val name = runCatching { URLDecoder.decode(parts[1], "UTF-8") }.getOrNull()?.takeIf { it.isNotEmpty() } ?: id
            val align = TemperaLayerImageAlign.fromKey(parts[2])
            val verticalAlign = TemperaLayerImageVerticalAlign.fromKey(parts[3])
            val scale = parts[4].toFloatOrNull()?.takeIf { it.isFinite() }?.coerceIn(0.05f, 2f) ?: 0.7f
            val opacity = parts[5].toFloatOrNull()?.takeIf { it.isFinite() }?.coerceIn(0f, 1f) ?: 1f
            result += TemperaLayerImage(
                id = id,
                name = name,
                align = align,
                verticalAlign = verticalAlign,
                scale = scale,
                opacity = opacity,
            )
        }
        return result
    }

    /** 对应上游 `normalizeLyricRenderOverride` 的 scale 字段。 */
    fun normalizeRenderScale(raw: String?): String =
        if (raw != null && raw.toFloatOrNull()?.let { value -> RENDER_SCALES.any { it == value } } == true) {
            raw.toFloatOrNull()!!.let { value ->
                when (value) {
                    0.5f -> "0.5"
                    0.75f -> "0.75"
                    1f -> "1"
                    1.5f -> "1.5"
                    2f -> "2"
                    else -> "global"
                }
            }
        } else {
            "global"
        }

    /** 对应上游 `normalizeLyricRenderOverride` 的 antialias 字段（只接受 on/off）。 */
    fun normalizeRenderAntialias(raw: String?): String =
        if (raw == "on" || raw == "off") raw else "global"
}

/** tilt 的四种配色（上游 `TiltColorScheme`），取值与上游一致。 */
enum class TiltColorScheme(val key: String, val label: String) {
    DEFAULT("default", "双色1"),
    SWAP("swap", "双色2"),
    ACCENT_ALL("accentAll", "单色1"),
    PRIMARY_ALL("primaryAll", "单色2"),
    ;

    companion object {
        fun fromKey(key: String?): TiltColorScheme =
            entries.firstOrNull { it.key == key } ?: DEFAULT
    }
}

/** 时计的齿轮饰线档位（上游 `PendoloTuning.showGearDecor`）。 */
enum class PendoloGearDecor(val key: String) {
    NONE("none"),
    SUBTLE("subtle"),
    FULL("full"),
    ;

    companion object {
        fun fromKey(key: String?): PendoloGearDecor? = entries.firstOrNull { it.key == key }
    }
}

/** 浮名的相机追焦方式（上游 `FumeTuning.cameraTrackingMode`）。 */
enum class FumeCameraTrackingMode(val key: String) {
    STEPPED("stepped"),
    SMOOTH("smooth"),
    ;

    companion object {
        fun fromKey(key: String?): FumeCameraTrackingMode =
            entries.firstOrNull { it.key == key } ?: SMOOTH
    }
}

/** 雾笺的多选项常量（与上游 `nebbia/types.ts` 同名单、同顺序）。 */
val NEBBIA_APPEAR_STYLES: List<String> = listOf("write", "fade", "breath")
val NEBBIA_FADE_STYLES: List<String> = listOf("fog", "fingers")
val NEBBIA_LAYOUTS: List<String> = listOf(
    "ribbon", "lines2", "lines3", "cross", "pillar", "header", "badge", "columns", "orbit",
)
val NEBBIA_BEHIND: List<String> = listOf("night", "snowNight", "aquarium", "backdrop")
val NEBBIA_GLASS: List<String> = listOf("rain", "dew", "snow")
val NEBBIA_SCENERY: List<String> = listOf("spot", "buildings", "lights", "cars", "road")
val NEBBIA_RAIN: List<String> = listOf("slant", "straight", "off")

/**
 * 非莫奈样式的调参快照。
 *
 * 默认值逐项取自上游 `src/types.ts`：
 *  - `DEFAULT_CLASSIC_TUNING`：rotation=true / breathingFloat=1 / legacy=false / spacing=0.7 / avoidOverlap=false
 *  - `DEFAULT_TILT_TUNING`：splitProbability=0.75 / tiltStyleProbability=0.35 / colorScheme='default'
 *  - `DEFAULT_PARTITA_TUNING`：showGuideLines=true / useSemanticLayout=true / staggerMin=20 /
 *    staggerMax=100 / avoidOverlap=false
 */
data class LyricStyleSettings(
    val classicWordRotation: Boolean = true,
    val classicBreathingFloat: Float = 1f,
    val classicWordSpacing: Float = 0.7f,
    val classicAvoidOverlap: Boolean = false,
    val classicLegacyLayout: Boolean = false,
    val classicHandwriting: Boolean = false,
    val tiltSplitProbability: Float = 0.75f,
    val tiltStyleProbability: Float = 0.35f,
    val tiltColorScheme: TiltColorScheme = TiltColorScheme.DEFAULT,

    // ---- partita ----
    /** 块左侧/右侧的引导线（上游 `showGuideLines`，默认开）。 */
    val partitaGuideLines: Boolean = true,
    /** 先按语义合词再切块（上游 `useSemanticLayout`，默认开）。 */
    val partitaSemanticLayout: Boolean = true,
    /** 左右交错的最小/最大幅度（上游 20 / 100，单位 CSS px）。 */
    val partitaStaggerMin: Float = 20f,
    val partitaStaggerMax: Float = 100f,
    /** 打开后块与块之间按词的旋转包围盒补间距（上游 `avoidOverlap`，默认关）。 */
    val partitaAvoidOverlap: Boolean = false,
    val partitaHandwriting: Boolean = false,

    // ---- lumiere ----
    /** 光强倍率（上游默认 1）。 */
    val lumiereLightIntensity: Float = 1f,
    /** 光束随低频变亮的程度（1 = 低频打满时亮 15%，0 = 不随音乐变）。 */
    val lumiereAudioResponse: Float = 1f,
    /** 烟雾浓度倍率。 */
    val lumiereFogDensity: Float = 1f,
    /** 暗场强度 0..1（浅色主题保底 0.94）。 */
    val lumiereDarkField: Float = 0.75f,
    /** 图形组 bloom 强度倍率。 */
    val lumiereBloom: Float = 1f,
    /** 文字组 bloom 强度倍率。 */
    val lumiereTextBloom: Float = 1f,
    /** 未唱字的不透明度。 */
    val lumiereUnlitOpacity: Float = 0.22f,
    /** 崩解强度倍率（0 = 字一直待在排版位置上）。 */
    val lumiereDecay: Float = 1f,
    /** 背景歌词（巨大碎片字）的亮度倍率（0 = 关）。 */
    val lumiereEcho: Float = 1f,
    /** 线稿。 */
    val lumiereLineArt: Boolean = true,
    /** 前景散景。 */
    val lumiereFrontBokeh: Boolean = true,
    /** 画框装饰（四角、刻度与对位十字）。 */
    val lumiereOverlayFrame: Boolean = true,
    /** 仅显示歌词文字：只画字与字上的效果。 */
    val lumiereTextOnly: Boolean = false,
    /** 主题色占比 0..1：0 = 香槟金光，越高光色越接近强调色、字色越接近主色 / 次色。 */
    val lumiereThemeColorMix: Float = 0.3f,
    /** 隐藏所有歌词换位的轨迹线（上游 `hideTrails`，默认关）。 */
    val lumiereHideTrails: Boolean = false,
    /** 烟雾噪声倍频数 2..6（上游默认 5）。 */
    val lumiereFogOctaves: Float = 5f,
    /** 浮尘数量倍率（上游默认 1）。 */
    val lumiereMoteAmount: Float = 1f,
    /** 当前行之外显示几行：1 = 上一行，2 = 上一行 + 当前行 + 下一行（上游默认 2）。 */
    val lumiereWindowNeighbors: Int = 2,
    /** 所有换位都走轨迹线（上游默认开）。 */
    val lumiereTrails: Boolean = true,
    /** 轨迹过渡：段落之间也在同一束光里交接（上游默认开）。 */
    val lumiereSeamlessTransitions: Boolean = true,
    /** 关键字着色（上游默认开）。 */
    val lumiereKeywordColors: Boolean = true,
    /** 主题图标（上游默认开）。 */
    val lumiereThemeIcons: Boolean = true,
    /** 画质档：full / balanced / low（上游默认 full）。 */
    val lumiereRenderQuality: String = "full",
    /** 分辨率覆盖：global / 0.5 / 0.75 / 1 / 1.5 / 2。 */
    val lumiereRenderScale: String = "global",
    /** 抗锯齿覆盖：global / on / off。 */
    val lumiereRenderAntialias: String = "global",

    // ---- claddagh（默认值逐项取自上游 `DEFAULT_CLADDAGH_TUNING`）----
    val claddaghFocusScaleRatio: Float = 0.65f,
    val claddaghRadiusScale: Float = 1f,
    val claddaghEllipseTiltDeg: Float = 45f,
    val claddaghShowAxisLine: Boolean = true,
    val claddaghLetterSpacingOffset: Float = 0f,
    val claddaghPositionX: Float = 0f,
    val claddaghPositionY: Float = 0f,
    val claddaghShowTranslation: Boolean = false,
    val claddaghTranslationScale: Float = 1f,
    val claddaghTranslationLetterSpacingOffset: Float = 0f,

    // ---- fume（默认值逐项取自上游 `DEFAULT_FUME_TUNING`）----
    val fumeHidePrintSymbols: Boolean = false,
    val fumeDisableGeometricBackground: Boolean = true,
    val fumeBackgroundObjectOpacity: Float = 0.5f,
    val fumeTextHoldRatio: Float = 1f,
    val fumeCameraTrackingMode: FumeCameraTrackingMode = FumeCameraTrackingMode.SMOOTH,
    val fumeCameraSpeed: Float = 1f,
    val fumeGlowIntensity: Float = 1f,
    val fumeHeroScale: Float = 1f,
    val fumeHandwriting: Boolean = false,

    // ---- tempera（默认值逐项取自上游 `DEFAULT_TEMPERA_TUNING`）----
    val temperaRenderScale: String = "global",
    val temperaRenderAntialias: String = "global",
    val temperaCameraIntensity: Float = 1f,
    val temperaGlyphMotion: Float = 1f,
    val temperaWholeLineLyrics: Boolean = false,
    val temperaGlyphSettleStretch: Float = 0.5f,
    val temperaDepthOfField: Float = 1f,
    val temperaDepthPan: Float = 1f,
    val temperaGlyphDepth: Float = 1f,
    val temperaColorMode: TemperaColorMode = TemperaColorMode.DUO,
    val temperaShowBlocks: Boolean = true,
    val temperaShowDecor: Boolean = true,
    val temperaShowCornerMarks: Boolean = true,
    val temperaTextInversion: Boolean = true,
    val temperaLayerImages: List<TemperaLayerImage> = emptyList(),
    val temperaLayerImageDepth: TemperaLayerImageDepth = TemperaLayerImageDepth.BACK,
    val temperaLayerImageFrequency: Float = 0.6f,
    val temperaEnableTransitions: Boolean = true,
    val temperaTextureResolution: Float = 1.5f,
    val temperaPostProcessEnabled: Boolean = true,
    val temperaPostProcessTextureCompression: Boolean = false,
    val temperaPostProcessGrain: Float = 0.2f,
    val temperaPostProcessContrast: Float = 0f,
    val temperaPostProcessRgbShift: Float = 0f,
    val temperaPostProcessVignette: Float = 0.85f,
    val temperaPostProcessLensDistortion: Float = 0.3f,

    // ---- diorama（默认值逐项取自上游 `DEFAULT_DIORAMA_TUNING`）----
    val dioramaRenderScale: String = "global",
    val dioramaRenderAntialias: String = "global",
    val dioramaCameraSpeed: Float = 1f,
    val dioramaMotionAmount: Float = 1f,
    val dioramaAudioReactivity: Float = 1f,
    val dioramaGeometryEnabled: Boolean = true,
    val dioramaGeometryMode: DioramaGeometryMode = DioramaGeometryMode.CLOUDS,
    val dioramaGeometryStrands: Boolean = true,
    val dioramaGeometryBlobs: Boolean = true,
    val dioramaGeometryRibbons: Boolean = true,
    val dioramaGeometryRings: Boolean = true,
    val dioramaParticleDensity: Int = 576,
    val dioramaParticleScale: Float = 1f,
    val dioramaParticleGlowEnabled: Boolean = true,
    val dioramaParticleGlowIntensity: Float = 0.65f,
    val dioramaShowParticles: Boolean = true,
    val dioramaBackgroundParticleCircumference: Int = 28,
    val dioramaBackgroundParticleRadial: Int = 2,
    val dioramaGlowEnabled: Boolean = true,
    val dioramaGlowIntensity: Float = 1f,
    val dioramaSoulEnabled: Boolean = true,
    val dioramaSoulIntensity: Float = 1f,
    val dioramaSoulActiveEnabled: Boolean = false,
    val dioramaGradientEnabled: Boolean = false,
    val dioramaGradientIntensity: Float = 1f,
    val dioramaKeywordColoringEnabled: Boolean = true,

    // ---- sonnet（默认值逐项取自上游 `DEFAULT_SONNET_TUNING`）----
    val sonnetCameraIntensity: Float = 1f,
    val sonnetTypographyMotion: Float = 1f,
    val sonnetMgDensity: Float = 1f,
    val sonnetOuterFrameMode: String = "full",
    val sonnetShowOnlyText: Boolean = false,
    val sonnetShowGuide: Boolean = true,
    val sonnetShowBackgroundMg: Boolean = true,
    val sonnetShowFixedGeo: Boolean = true,
    val sonnetShowGiantDecorativeText: Boolean = true,
    val sonnetShowBackgroundDecor: Boolean = true,
    val sonnetEnableTransitions: Boolean = true,
    val sonnetTextureResolution: Float = 1.5f,
    val sonnetPostProcessEnabled: Boolean = false,
    val sonnetPostProcessGrain: Float = 0.2f,
    val sonnetPostProcessContrast: Float = 0f,
    val sonnetPostProcessRgbShift: Float = 0f,
    val sonnetPostProcessHalftone: Float = 0f,
    val sonnetPostProcessVignette: Float = 0.85f,
    val sonnetPostProcessLensDistortion: Float = 0.3f,
    val sonnetPostProcessLensDispersion: Float = 0.6f,

    // ---- hanabi（默认值逐项取自上游 `DEFAULT_HANABI_TUNING`）----
    val hanabiColorMode: HanabiColorMode = HanabiColorMode.MIXED,
    val hanabiSparkAmount: Float = 1f,
    val hanabiOrnamentAmount: Float = 1f,
    val hanabiTextMotion: Float = 1f,
    val hanabiBlockOpacity: Float = 1f,
    val hanabiRiseSpeed: Float = 1f,
    val hanabiSpin: Float = 1f,
    val hanabiAmbient: Float = 1f,
    val hanabiGlow: Float = 1f,
    val hanabiBloom: Float = 0.8f,
    val hanabiChorusBloom: Float = 1.3f,
    val hanabiLaunches: Boolean = true,
    val hanabiOverlayFrame: Boolean = true,
    val hanabiTextOnly: Boolean = false,
    val hanabiSky: Float = 0.85f,
    val hanabiCollage: Float = 1f,
    /** 画质档：空串表示跟随性能模式（上游默认 full）。 */
    val hanabiRenderQuality: String = "",

    // ---- pendolo（默认值逐项取自上游 `DEFAULT_PENDOLO_TUNING`）----
    val pendoloWheelCenterX: Float = 0f,
    val pendoloWheelCenterY: Float = 0.5f,
    val pendoloArcRadius: Float = 0.42f,
    val pendoloArcAngleDeg: Float = 100f,
    val pendoloTickSnappiness: Float = 2f,
    val pendoloActiveScale: Float = 1.25f,
    val pendoloShowGearDecor: PendoloGearDecor = PendoloGearDecor.SUBTLE,
    val pendoloShowCenterGradient: Boolean = true,
    val pendoloShowCoverOnWatchFace: Boolean = false,
    val pendoloEnableLineGlow: Boolean = false,
    val pendoloMirrorLayout: Boolean = false,
    val pendoloTiltDeg: Float = 0f,
    val pendoloTiltAxisDeg: Float = 0f,
    val pendoloParallaxDepth: Float = 1f,
    val pendoloHubView: Boolean = false,
    val pendoloHubViewHeight: Float = 1.4f,
    val pendoloHubViewBack: Float = 1.2f,

    // ---- nebbia（默认值逐项取自上游 `DEFAULT_NEBBIA_TUNING`）----
    val nebbiaAppear: List<String> = listOf("write", "fade"),
    val nebbiaFade: List<String> = listOf("fog"),
    val nebbiaLayouts: List<String> = listOf(
        "ribbon", "lines2", "lines3", "cross", "pillar", "header", "badge", "columns", "orbit",
    ),
    val nebbiaBehind: String = "night",
    val nebbiaGlass: String = "rain",
    val nebbiaScenery: List<String> = listOf("spot", "buildings", "lights", "cars", "road"),
    val nebbiaRain: String = "slant",
    val nebbiaCredits: Boolean = true,
    val nebbiaDirectWrite: Boolean = false,
    val nebbiaJitter: Float = 0.6f,
    val nebbiaWarp: Float = 0.6f,
    val nebbiaMist: Float = 0.75f,
    val nebbiaHold: Float = 1.2f,
    val nebbiaRefog: Float = 4f,
    val nebbiaStrokeWidth: Float = 0.09f,
    val nebbiaWriteSpeed: Float = 1f,
    val nebbiaDoodle: Float = 0.3f,
    val nebbiaBusSpeed: Float = 1f,
    val nebbiaNeon: Float = 1f,
    val nebbiaSpot: Float = 0.5f,
    val nebbiaSpotX: Float = 0.8f,
    val nebbiaRainHit: Float = 1f,
    val nebbiaRainBig: Float = 1f,
    val nebbiaBump: Float = 1f,
    val nebbiaJellies: Int = 16,
    val nebbiaJellySize: Float = 1f,
    val nebbiaBubbles: Float = 0.6f,
    val nebbiaDew: Float = 1f,
    val nebbiaDewSize: Float = 1f,
    val nebbiaDewGlint: Float = 1f,
    val nebbiaSnow: Float = 1f,
    val nebbiaSnowSize: Float = 1f,
    val nebbiaSnowMelt: Float = 1f,
    val nebbiaSnowGroundMelt: Float = 1f,
    val nebbiaSnowGroundLight: Float = 0.55f,

    // ---- tune（默认值逐项取自上游 `DEFAULT_TUNE_TUNING`）----
    val tuneCharacter: TuneCharacter = TuneCharacter.ORIGINAL,
    val tuneScene: TuneSceneChoice = TuneSceneChoice.AUTO,
    val tuneKeywordColors: Boolean = true,

    // ---- miro（默认值逐项取自上游 `defaults`）----
    val miroSnowNight: Boolean = false,
    val miroSwapTranslation: Boolean = false,
    val miroTransparent: Boolean = false,
    val miroKeywordColors: Boolean = true,
    val miroThemeColorMix: Float = 1f,

    // ---- cappella（默认值逐项取自上游 `DEFAULT_CAPPELLA_TUNING`）----
    val cappellaShowEmoMessages: Boolean = true,
    val cappellaEmojiPackSource: String = CappellaTuning.EMOJI_SOURCE_BUILTIN,
    val cappellaAvatarSource: CappellaAvatarSource = CappellaAvatarSource.COVER,
    val cappellaCustomAvatarImages: List<CappellaPackImage> = emptyList(),
    val cappellaCustomEmojiImages: List<CappellaPackImage> = emptyList(),

    // ---- cadenza（上游 `CadenzaSettingsPanel`）----
    val cadenzaHandwriting: Boolean = false,
    val cadenzaRenderScale: String = "global",

    /** 底部共享字幕的档位字符串（见 `SubtitleLayout`），默认 `translation`。 */
    val subtitleOverlayLayout: String = "translation",
) {
    /** 转成群唱渲染用的 [CappellaTuning]。 */
    fun toCappellaTuning(): CappellaTuning = CappellaTuning(
        showEmoMessages = cappellaShowEmoMessages,
        emojiPackSource = cappellaEmojiPackSource,
        avatarSource = cappellaAvatarSource,
        customAvatarImages = cappellaCustomAvatarImages,
        customEmojiImages = cappellaCustomEmojiImages,
    )

    /** 转成凝彩渲染用的 [TemperaTuning]；[globalRenderScale] 为「动画与性能」里的全局倍率。 */
    fun toTemperaTuning(globalRenderScale: String = "1"): TemperaTuning = TemperaTuning(
        render = TemperaRenderOverride(
            scale = TemperaStyleCodec.normalizeRenderScale(temperaRenderScale)
                .takeIf { it != "global" } ?: globalRenderScale,
            antialias = temperaRenderAntialias,
        ),
        cameraIntensity = temperaCameraIntensity,
        glyphMotion = temperaGlyphMotion,
        wholeLineLyrics = temperaWholeLineLyrics,
        glyphSettleStretch = temperaGlyphSettleStretch,
        depthOfField = temperaDepthOfField,
        depthPan = temperaDepthPan,
        glyphDepth = temperaGlyphDepth,
        colorMode = temperaColorMode,
        showBlocks = temperaShowBlocks,
        showDecor = temperaShowDecor,
        showCornerMarks = temperaShowCornerMarks,
        textInversion = temperaTextInversion,
        layerImages = temperaLayerImages,
        layerImageDepth = temperaLayerImageDepth,
        layerImageFrequency = temperaLayerImageFrequency,
        enableTransitions = temperaEnableTransitions,
        textureResolution = temperaTextureResolution,
        postProcessEnabled = temperaPostProcessEnabled,
        postProcessTextureCompression = temperaPostProcessTextureCompression,
        postProcessGrain = temperaPostProcessGrain,
        postProcessContrast = temperaPostProcessContrast,
        postProcessRgbShift = temperaPostProcessRgbShift,
        postProcessVignette = temperaPostProcessVignette,
        postProcessLensDistortion = temperaPostProcessLensDistortion,
    )

    /** 转成商籁渲染用的 [SonnetTuning]。 */
    fun toSonnetTuning(): SonnetTuning = SonnetTuning(
        cameraIntensity = sonnetCameraIntensity.toDouble(),
        typographyMotion = sonnetTypographyMotion.toDouble(),
        showOnlyText = sonnetShowOnlyText,
        showGuide = sonnetShowGuide,
        showBackgroundMg = sonnetShowBackgroundMg,
        showFixedGeo = sonnetShowFixedGeo,
        showBackgroundDecor = sonnetShowBackgroundDecor,
        showGiantDecorativeText = sonnetShowGiantDecorativeText,
        enableTransitions = sonnetEnableTransitions,
        outerFrameMode = sonnetOuterFrameMode,
        mgDensity = sonnetMgDensity.toDouble(),
        textureResolution = sonnetTextureResolution.toDouble(),
        postProcessEnabled = sonnetPostProcessEnabled,
        postProcessGrain = sonnetPostProcessGrain.toDouble(),
        postProcessContrast = sonnetPostProcessContrast.toDouble(),
        postProcessRgbShift = sonnetPostProcessRgbShift.toDouble(),
        postProcessHalftone = sonnetPostProcessHalftone.toDouble(),
        postProcessVignette = sonnetPostProcessVignette.toDouble(),
        postProcessLensDistortion = sonnetPostProcessLensDistortion.toDouble(),
        postProcessLensDispersion = sonnetPostProcessLensDispersion.toDouble(),
    )

    /** 转成花火渲染用的 [HanabiTuning]；[renderQuality] 由调用方决定（设置 > 性能模式）。 */
    fun toHanabiTuning(renderQuality: HanabiRenderQuality = HanabiRenderQuality.FULL): HanabiTuning = HanabiTuning(
        colorMode = hanabiColorMode,
        sparkAmount = hanabiSparkAmount.toDouble(),
        ornamentAmount = hanabiOrnamentAmount.toDouble(),
        textMotion = hanabiTextMotion.toDouble(),
        blockOpacity = hanabiBlockOpacity.toDouble(),
        riseSpeed = hanabiRiseSpeed.toDouble(),
        spin = hanabiSpin.toDouble(),
        ambient = hanabiAmbient.toDouble(),
        glow = hanabiGlow.toDouble(),
        bloom = hanabiBloom.toDouble(),
        chorusBloom = hanabiChorusBloom.toDouble(),
        launches = hanabiLaunches,
        overlayFrame = hanabiOverlayFrame,
        textOnly = hanabiTextOnly,
        sky = hanabiSky.toDouble(),
        collage = hanabiCollage.toDouble(),
        renderQuality = renderQuality,
    )

    /** 转成调谐渲染用的 [TuneTuning]。 */
    fun toTuneTuning(): TuneTuning = TuneTuning(
        character = tuneCharacter,
        scene = tuneScene,
        keywordColors = tuneKeywordColors,
    )

    /** 转成米偌渲染用的 [MiroTuning]（含 snowNight 与 transparent 的互斥归一化）。 */
    fun toMiroTuning(): MiroTuning = MiroTuning.normalize(
        snowNight = miroSnowNight,
        swapTranslation = miroSwapTranslation,
        transparent = miroTransparent,
        keywordColors = miroKeywordColors,
        themeColorMix = miroThemeColorMix,
    )

    /** 转成镜台渲染用的 [DioramaTuning]。 */
    fun toDioramaTuning(): DioramaTuning = DioramaTuning(
        renderScale = dioramaRenderScale,
        renderAntialias = dioramaRenderAntialias,
        cameraSpeed = dioramaCameraSpeed.toDouble(),
        motionAmount = dioramaMotionAmount.toDouble(),
        audioReactivity = dioramaAudioReactivity.toDouble(),
        geometryVisibility = DioramaGeometryVisibility(
            enabled = dioramaGeometryEnabled,
            mode = dioramaGeometryMode,
            strands = dioramaGeometryStrands,
            blobs = dioramaGeometryBlobs,
            ribbons = dioramaGeometryRibbons,
            rings = dioramaGeometryRings,
        ),
        particleDensity = dioramaParticleDensity,
        particleScale = dioramaParticleScale.toDouble(),
        particleGlowEnabled = dioramaParticleGlowEnabled,
        particleGlowIntensity = dioramaParticleGlowIntensity.toDouble(),
        showParticles = dioramaShowParticles,
        backgroundParticleCircumference = dioramaBackgroundParticleCircumference,
        backgroundParticleRadial = dioramaBackgroundParticleRadial,
        glowEnabled = dioramaGlowEnabled,
        glowIntensity = dioramaGlowIntensity.toDouble(),
        soulEnabled = dioramaSoulEnabled,
        soulIntensity = dioramaSoulIntensity.toDouble(),
        soulActiveEnabled = dioramaSoulActiveEnabled,
        gradientEnabled = dioramaGradientEnabled,
        gradientIntensity = dioramaGradientIntensity.toDouble(),
        keywordColoringEnabled = dioramaKeywordColoringEnabled,
    ).sanitized()

    companion object {
        val DEFAULT = LyricStyleSettings()

        fun fromSettings(settings: Map<String, String>): LyricStyleSettings {
            val base = DEFAULT
            fun flag(key: String, fallback: Boolean) = when (settings[key]) {
                "true" -> true
                "false" -> false
                else -> fallback
            }
            fun boolOr(key: String, fallback: Boolean) = flag(key, fallback)
            fun numberOr(key: String, fallback: Float, min: Float, max: Float): Float {
                val value = settings[key]?.trim()?.toFloatOrNull()?.takeIf { it.isFinite() } ?: return fallback
                return value.coerceIn(min, max)
            }
            fun range(key: String, fallback: Float) = numberOr(key, fallback, 0f, 2f)
            fun rangeIn(key: String, fallback: Float, min: Float, max: Float) =
                numberOr(key, fallback, min, max)
            fun listOr(key: String, fallback: List<String>, allowed: List<String>? = null): List<String> {
                val raw = settings[key] ?: return fallback
                val items = raw.split(',').map { it.trim() }.filter { it.isNotEmpty() }
                val picked = if (allowed == null) items else allowed.filter { it in items }
                return picked.ifEmpty { fallback }
            }
            // 上游 normalize：snowNight 只在背景透明未开启时成立。
            val miroTransparent = boolOr(LyricStyleKeys.MIRO_TRANSPARENT, base.miroTransparent)
            return LyricStyleSettings(
                classicWordRotation = flag(LyricStyleKeys.CLASSIC_WORD_ROTATION, base.classicWordRotation),
                classicBreathingFloat = range(
                    LyricStyleKeys.CLASSIC_BREATHING_FLOAT,
                    base.classicBreathingFloat,
                ),
                classicWordSpacing = range(LyricStyleKeys.CLASSIC_WORD_SPACING, base.classicWordSpacing),
                classicAvoidOverlap = flag(
                    LyricStyleKeys.CLASSIC_AVOID_OVERLAP,
                    base.classicAvoidOverlap,
                ),
                classicLegacyLayout = flag(
                    LyricStyleKeys.CLASSIC_LEGACY_LAYOUT,
                    base.classicLegacyLayout,
                ),
                classicHandwriting = flag(
                    LyricStyleKeys.CLASSIC_HANDWRITING,
                    base.classicHandwriting,
                ),
                tiltSplitProbability = settings[LyricStyleKeys.TILT_SPLIT_PROBABILITY]
                    ?.toFloatOrNull()?.coerceIn(0f, 1f) ?: base.tiltSplitProbability,
                tiltStyleProbability = settings[LyricStyleKeys.TILT_STYLE_PROBABILITY]
                    ?.toFloatOrNull()?.coerceIn(0f, 1f) ?: base.tiltStyleProbability,
                tiltColorScheme = TiltColorScheme.fromKey(settings[LyricStyleKeys.TILT_COLOR_SCHEME]),
                partitaGuideLines = flag(LyricStyleKeys.PARTITA_GUIDE_LINES, base.partitaGuideLines),
                partitaSemanticLayout = flag(
                    LyricStyleKeys.PARTITA_SEMANTIC_LAYOUT,
                    base.partitaSemanticLayout,
                ),
                // 上游把两个交错值夹在 0..180，且小的在前（`resolvePartitaTuning`）。
                partitaStaggerMin = settings[LyricStyleKeys.PARTITA_STAGGER_MIN]
                    ?.toFloatOrNull()?.coerceIn(0f, 180f) ?: base.partitaStaggerMin,
                partitaStaggerMax = settings[LyricStyleKeys.PARTITA_STAGGER_MAX]
                    ?.toFloatOrNull()?.coerceIn(0f, 180f) ?: base.partitaStaggerMax,
                partitaAvoidOverlap = flag(
                    LyricStyleKeys.PARTITA_AVOID_OVERLAP,
                    base.partitaAvoidOverlap,
                ),
                partitaHandwriting = flag(
                    LyricStyleKeys.PARTITA_HANDWRITING,
                    base.partitaHandwriting,
                ),
                lumiereLightIntensity = rangeIn(
                    LyricStyleKeys.LUMIERE_LIGHT_INTENSITY,
                    base.lumiereLightIntensity,
                    0.4f,
                    1.8f,
                ),
                lumiereAudioResponse = range(LyricStyleKeys.LUMIERE_AUDIO_RESPONSE, base.lumiereAudioResponse),
                lumiereFogDensity = range(LyricStyleKeys.LUMIERE_FOG_DENSITY, base.lumiereFogDensity),
                lumiereDarkField = rangeIn(
                    LyricStyleKeys.LUMIERE_DARK_FIELD,
                    base.lumiereDarkField,
                    0f,
                    1f,
                ),
                lumiereBloom = rangeIn(LyricStyleKeys.LUMIERE_BLOOM, base.lumiereBloom, 0f, 2f),
                lumiereTextBloom = rangeIn(LyricStyleKeys.LUMIERE_TEXT_BLOOM, base.lumiereTextBloom, 0f, 2f),
                lumiereUnlitOpacity = rangeIn(
                    LyricStyleKeys.LUMIERE_UNLIT_OPACITY,
                    base.lumiereUnlitOpacity,
                    0f,
                    0.8f,
                ),
                lumiereDecay = rangeIn(LyricStyleKeys.LUMIERE_DECAY, base.lumiereDecay, 0f, 1.6f),
                lumiereEcho = rangeIn(LyricStyleKeys.LUMIERE_ECHO, base.lumiereEcho, 0f, 1.6f),
                lumiereLineArt = flag(LyricStyleKeys.LUMIERE_LINE_ART, base.lumiereLineArt),
                lumiereFrontBokeh = flag(LyricStyleKeys.LUMIERE_FRONT_BOKEH, base.lumiereFrontBokeh),
                lumiereOverlayFrame = flag(LyricStyleKeys.LUMIERE_OVERLAY_FRAME, base.lumiereOverlayFrame),
                lumiereTextOnly = flag(LyricStyleKeys.LUMIERE_TEXT_ONLY, base.lumiereTextOnly),
                lumiereThemeColorMix = rangeIn(
                    LyricStyleKeys.LUMIERE_THEME_COLOR_MIX,
                    base.lumiereThemeColorMix,
                    0f,
                    1f,
                ),
                lumiereHideTrails = flag(LyricStyleKeys.LUMIERE_HIDE_TRAILS, base.lumiereHideTrails),
                lumiereFogOctaves = rangeIn(
                    LyricStyleKeys.LUMIERE_FOG_OCTAVES,
                    base.lumiereFogOctaves,
                    2f,
                    6f,
                ).let { kotlin.math.round(it) },
                lumiereMoteAmount = rangeIn(
                    LyricStyleKeys.LUMIERE_MOTE_AMOUNT,
                    base.lumiereMoteAmount,
                    0f,
                    2f,
                ),
                lumiereWindowNeighbors = when (settings[LyricStyleKeys.LUMIERE_WINDOW_NEIGHBORS]?.trim()) {
                    "1" -> 1
                    "2" -> 2
                    else -> base.lumiereWindowNeighbors
                },
                lumiereTrails = flag(LyricStyleKeys.LUMIERE_TRAILS, base.lumiereTrails),
                lumiereSeamlessTransitions = flag(
                    LyricStyleKeys.LUMIERE_SEAMLESS_TRANSITIONS,
                    base.lumiereSeamlessTransitions,
                ),
                lumiereKeywordColors = flag(
                    LyricStyleKeys.LUMIERE_KEYWORD_COLORS,
                    base.lumiereKeywordColors,
                ),
                lumiereThemeIcons = flag(LyricStyleKeys.LUMIERE_THEME_ICONS, base.lumiereThemeIcons),
                lumiereRenderQuality = settings[LyricStyleKeys.LUMIERE_RENDER_QUALITY]
                    ?.takeIf { it == "full" || it == "balanced" || it == "low" }
                    ?: base.lumiereRenderQuality,
                lumiereRenderScale = TemperaStyleCodec.normalizeRenderScale(
                    settings[LyricStyleKeys.LUMIERE_RENDER_SCALE],
                ),
                lumiereRenderAntialias = TemperaStyleCodec.normalizeRenderAntialias(
                    settings[LyricStyleKeys.LUMIERE_RENDER_ANTIALIAS],
                ),
                cadenzaHandwriting = flag(LyricStyleKeys.CADENZA_HANDWRITING, base.cadenzaHandwriting),
                cadenzaRenderScale = TemperaStyleCodec.normalizeRenderScale(settings[LyricStyleKeys.CADENZA_RENDER_SCALE]),
                temperaRenderScale = TemperaStyleCodec.normalizeRenderScale(settings[LyricStyleKeys.TEMPERA_RENDER_SCALE]),
                temperaRenderAntialias = TemperaStyleCodec.normalizeRenderAntialias(
                    settings[LyricStyleKeys.TEMPERA_RENDER_ANTIALIAS],
                ),
                temperaCameraIntensity = range(
                    LyricStyleKeys.TEMPERA_CAMERA_INTENSITY,
                    base.temperaCameraIntensity,
                ),
                temperaGlyphMotion = range(LyricStyleKeys.TEMPERA_GLYPH_MOTION, base.temperaGlyphMotion),
                temperaWholeLineLyrics = boolOr(
                    LyricStyleKeys.TEMPERA_WHOLE_LINE_LYRICS,
                    base.temperaWholeLineLyrics,
                ),
                temperaGlyphSettleStretch = rangeIn(
                    LyricStyleKeys.TEMPERA_GLYPH_SETTLE_STRETCH,
                    base.temperaGlyphSettleStretch,
                    0f,
                    1f,
                ),
                temperaDepthOfField = range(LyricStyleKeys.TEMPERA_DEPTH_OF_FIELD, base.temperaDepthOfField),
                temperaDepthPan = range(LyricStyleKeys.TEMPERA_DEPTH_PAN, base.temperaDepthPan),
                temperaGlyphDepth = range(LyricStyleKeys.TEMPERA_GLYPH_DEPTH, base.temperaGlyphDepth),
                temperaColorMode = settings[LyricStyleKeys.TEMPERA_COLOR_MODE]
                    ?.let { key -> TemperaColorMode.entries.firstOrNull { it.key == key } }
                    ?: base.temperaColorMode,
                temperaShowBlocks = boolOr(LyricStyleKeys.TEMPERA_SHOW_BLOCKS, base.temperaShowBlocks),
                temperaShowDecor = boolOr(LyricStyleKeys.TEMPERA_SHOW_DECOR, base.temperaShowDecor),
                temperaShowCornerMarks = boolOr(
                    LyricStyleKeys.TEMPERA_SHOW_CORNER_MARKS,
                    base.temperaShowCornerMarks,
                ),
                temperaTextInversion = boolOr(LyricStyleKeys.TEMPERA_TEXT_INVERSION, base.temperaTextInversion),
                temperaLayerImages = if (settings.containsKey(LyricStyleKeys.TEMPERA_LAYER_IMAGES)) {
                    TemperaStyleCodec.decodeLayerImages(settings[LyricStyleKeys.TEMPERA_LAYER_IMAGES])
                } else {
                    base.temperaLayerImages
                },
                temperaLayerImageDepth = settings[LyricStyleKeys.TEMPERA_LAYER_IMAGE_DEPTH]
                    ?.let { key -> TemperaLayerImageDepth.entries.firstOrNull { it.key == key } }
                    ?: base.temperaLayerImageDepth,
                temperaLayerImageFrequency = rangeIn(
                    LyricStyleKeys.TEMPERA_LAYER_IMAGE_FREQUENCY,
                    base.temperaLayerImageFrequency,
                    0f,
                    1f,
                ),
                temperaEnableTransitions = boolOr(
                    LyricStyleKeys.TEMPERA_ENABLE_TRANSITIONS,
                    base.temperaEnableTransitions,
                ),
                temperaTextureResolution = rangeIn(
                    LyricStyleKeys.TEMPERA_TEXTURE_RESOLUTION,
                    base.temperaTextureResolution,
                    0.5f,
                    4f,
                ),
                temperaPostProcessEnabled = boolOr(
                    LyricStyleKeys.TEMPERA_POST_PROCESS_ENABLED,
                    base.temperaPostProcessEnabled,
                ),
                temperaPostProcessTextureCompression = boolOr(
                    LyricStyleKeys.TEMPERA_POST_PROCESS_TEXTURE_COMPRESSION,
                    base.temperaPostProcessTextureCompression,
                ),
                temperaPostProcessGrain = rangeIn(
                    LyricStyleKeys.TEMPERA_POST_PROCESS_GRAIN,
                    base.temperaPostProcessGrain,
                    0f,
                    1f,
                ),
                temperaPostProcessContrast = rangeIn(
                    LyricStyleKeys.TEMPERA_POST_PROCESS_CONTRAST,
                    base.temperaPostProcessContrast,
                    0f,
                    1f,
                ),
                temperaPostProcessRgbShift = rangeIn(
                    LyricStyleKeys.TEMPERA_POST_PROCESS_RGB_SHIFT,
                    base.temperaPostProcessRgbShift,
                    0f,
                    1f,
                ),
                temperaPostProcessVignette = rangeIn(
                    LyricStyleKeys.TEMPERA_POST_PROCESS_VIGNETTE,
                    base.temperaPostProcessVignette,
                    0f,
                    2f,
                ),
                temperaPostProcessLensDistortion = rangeIn(
                    LyricStyleKeys.TEMPERA_POST_PROCESS_LENS_DISTORTION,
                    base.temperaPostProcessLensDistortion,
                    0f,
                    2f,
                ),
                subtitleOverlayLayout = settings[LyricStyleKeys.SUBTITLE_OVERLAY_LAYOUT]
                    ?.takeIf { it.isNotBlank() } ?: base.subtitleOverlayLayout,
                dioramaRenderScale = TemperaStyleCodec.normalizeRenderScale(
                    settings[LyricStyleKeys.DIORAMA_RENDER_SCALE],
                ),
                dioramaRenderAntialias = TemperaStyleCodec.normalizeRenderAntialias(
                    settings[LyricStyleKeys.DIORAMA_RENDER_ANTIALIAS],
                ),
                dioramaCameraSpeed = rangeIn(
                    LyricStyleKeys.DIORAMA_CAMERA_SPEED,
                    base.dioramaCameraSpeed,
                    0.55f,
                    1.85f,
                ),
                dioramaMotionAmount = rangeIn(
                    LyricStyleKeys.DIORAMA_MOTION_AMOUNT,
                    base.dioramaMotionAmount,
                    0.4f,
                    1.6f,
                ),
                dioramaAudioReactivity = rangeIn(
                    LyricStyleKeys.DIORAMA_AUDIO_REACTIVITY,
                    base.dioramaAudioReactivity,
                    0f,
                    1.5f,
                ),
                dioramaGeometryEnabled = boolOr(
                    LyricStyleKeys.DIORAMA_GEOMETRY_ENABLED,
                    base.dioramaGeometryEnabled,
                ),
                dioramaGeometryMode = settings[LyricStyleKeys.DIORAMA_GEOMETRY_MODE]
                    ?.let { DioramaGeometryMode.fromKey(it) } ?: base.dioramaGeometryMode,
                dioramaGeometryStrands = boolOr(
                    LyricStyleKeys.DIORAMA_GEOMETRY_STRANDS,
                    base.dioramaGeometryStrands,
                ),
                dioramaGeometryBlobs = boolOr(
                    LyricStyleKeys.DIORAMA_GEOMETRY_BLOBS,
                    base.dioramaGeometryBlobs,
                ),
                dioramaGeometryRibbons = boolOr(
                    LyricStyleKeys.DIORAMA_GEOMETRY_RIBBONS,
                    base.dioramaGeometryRibbons,
                ),
                dioramaGeometryRings = boolOr(
                    LyricStyleKeys.DIORAMA_GEOMETRY_RINGS,
                    base.dioramaGeometryRings,
                ),
                dioramaParticleDensity = settings[LyricStyleKeys.DIORAMA_PARTICLE_DENSITY]
                    ?.trim()?.toFloatOrNull()?.takeIf { it.isFinite() }
                    ?.let { kotlin.math.round(it.coerceIn(96f, 1536f)).toInt() }
                    ?: base.dioramaParticleDensity,
                dioramaParticleScale = rangeIn(
                    LyricStyleKeys.DIORAMA_PARTICLE_SCALE,
                    base.dioramaParticleScale,
                    0.65f,
                    1.6f,
                ),
                dioramaParticleGlowEnabled = boolOr(
                    LyricStyleKeys.DIORAMA_PARTICLE_GLOW_ENABLED,
                    base.dioramaParticleGlowEnabled,
                ),
                dioramaParticleGlowIntensity = rangeIn(
                    LyricStyleKeys.DIORAMA_PARTICLE_GLOW_INTENSITY,
                    base.dioramaParticleGlowIntensity,
                    0.1f,
                    1.5f,
                ),
                dioramaShowParticles = boolOr(
                    LyricStyleKeys.DIORAMA_SHOW_PARTICLES,
                    base.dioramaShowParticles,
                ),
                dioramaBackgroundParticleCircumference = settings[
                    LyricStyleKeys.DIORAMA_BACKGROUND_PARTICLE_CIRCUMFERENCE
                ]?.trim()?.toFloatOrNull()?.takeIf { it.isFinite() }
                    ?.let { resolveDioramaMoteCircumference(it.toDouble()) }
                    ?: base.dioramaBackgroundParticleCircumference,
                dioramaBackgroundParticleRadial = settings[
                    LyricStyleKeys.DIORAMA_BACKGROUND_PARTICLE_RADIAL
                ]?.trim()?.toFloatOrNull()?.takeIf { it.isFinite() }
                    ?.let { resolveDioramaMoteRadial(it.toDouble()) }
                    ?: base.dioramaBackgroundParticleRadial,
                dioramaGlowEnabled = boolOr(
                    LyricStyleKeys.DIORAMA_GLOW_ENABLED,
                    base.dioramaGlowEnabled,
                ),
                dioramaGlowIntensity = rangeIn(
                    LyricStyleKeys.DIORAMA_GLOW_INTENSITY,
                    base.dioramaGlowIntensity,
                    0.1f,
                    1.5f,
                ),
                dioramaSoulEnabled = boolOr(
                    LyricStyleKeys.DIORAMA_SOUL_ENABLED,
                    base.dioramaSoulEnabled,
                ),
                dioramaSoulIntensity = rangeIn(
                    LyricStyleKeys.DIORAMA_SOUL_INTENSITY,
                    base.dioramaSoulIntensity,
                    0.1f,
                    1.5f,
                ),
                dioramaSoulActiveEnabled = boolOr(
                    LyricStyleKeys.DIORAMA_SOUL_ACTIVE_ENABLED,
                    base.dioramaSoulActiveEnabled,
                ),
                dioramaGradientEnabled = boolOr(
                    LyricStyleKeys.DIORAMA_GRADIENT_ENABLED,
                    base.dioramaGradientEnabled,
                ),
                dioramaGradientIntensity = rangeIn(
                    LyricStyleKeys.DIORAMA_GRADIENT_INTENSITY,
                    base.dioramaGradientIntensity,
                    0.1f,
                    1.5f,
                ),
                dioramaKeywordColoringEnabled = boolOr(
                    LyricStyleKeys.DIORAMA_KEYWORD_COLORING_ENABLED,
                    base.dioramaKeywordColoringEnabled,
                ),
                sonnetCameraIntensity = rangeIn(
                    LyricStyleKeys.SONNET_CAMERA_INTENSITY,
                    base.sonnetCameraIntensity,
                    0f,
                    2f,
                ),
                sonnetTypographyMotion = rangeIn(
                    LyricStyleKeys.SONNET_TYPOGRAPHY_MOTION,
                    base.sonnetTypographyMotion,
                    0f,
                    2f,
                ),
                sonnetMgDensity = rangeIn(
                    LyricStyleKeys.SONNET_MG_DENSITY,
                    base.sonnetMgDensity,
                    0f,
                    2f,
                ),
                sonnetOuterFrameMode = settings[LyricStyleKeys.SONNET_OUTER_FRAME_MODE]
                    ?.takeIf { it == "none" || it == "frame" || it == "full" }
                    ?: base.sonnetOuterFrameMode,
                sonnetShowOnlyText = boolOr(
                    LyricStyleKeys.SONNET_SHOW_ONLY_TEXT,
                    base.sonnetShowOnlyText,
                ),
                sonnetShowGuide = boolOr(LyricStyleKeys.SONNET_SHOW_GUIDE, base.sonnetShowGuide),
                sonnetShowBackgroundMg = boolOr(
                    LyricStyleKeys.SONNET_SHOW_BACKGROUND_MG,
                    base.sonnetShowBackgroundMg,
                ),
                sonnetShowFixedGeo = boolOr(
                    LyricStyleKeys.SONNET_SHOW_FIXED_GEO,
                    base.sonnetShowFixedGeo,
                ),
                sonnetShowGiantDecorativeText = boolOr(
                    LyricStyleKeys.SONNET_SHOW_GIANT_DECORATIVE_TEXT,
                    base.sonnetShowGiantDecorativeText,
                ),
                sonnetShowBackgroundDecor = boolOr(
                    LyricStyleKeys.SONNET_SHOW_BACKGROUND_DECOR,
                    base.sonnetShowBackgroundDecor,
                ),
                sonnetEnableTransitions = boolOr(
                    LyricStyleKeys.SONNET_ENABLE_TRANSITIONS,
                    base.sonnetEnableTransitions,
                ),
                sonnetTextureResolution = rangeIn(
                    LyricStyleKeys.SONNET_TEXTURE_RESOLUTION,
                    base.sonnetTextureResolution,
                    0.5f,
                    4f,
                ),
                sonnetPostProcessEnabled = boolOr(
                    LyricStyleKeys.SONNET_POST_PROCESS_ENABLED,
                    base.sonnetPostProcessEnabled,
                ),
                sonnetPostProcessGrain = rangeIn(
                    LyricStyleKeys.SONNET_POST_PROCESS_GRAIN,
                    base.sonnetPostProcessGrain,
                    0f,
                    1f,
                ),
                sonnetPostProcessContrast = rangeIn(
                    LyricStyleKeys.SONNET_POST_PROCESS_CONTRAST,
                    base.sonnetPostProcessContrast,
                    0f,
                    1f,
                ),
                sonnetPostProcessRgbShift = rangeIn(
                    LyricStyleKeys.SONNET_POST_PROCESS_RGB_SHIFT,
                    base.sonnetPostProcessRgbShift,
                    0f,
                    1f,
                ),
                sonnetPostProcessHalftone = rangeIn(
                    LyricStyleKeys.SONNET_POST_PROCESS_HALFTONE,
                    base.sonnetPostProcessHalftone,
                    0f,
                    1f,
                ),
                sonnetPostProcessVignette = rangeIn(
                    LyricStyleKeys.SONNET_POST_PROCESS_VIGNETTE,
                    base.sonnetPostProcessVignette,
                    0f,
                    2f,
                ),
                sonnetPostProcessLensDistortion = rangeIn(
                    LyricStyleKeys.SONNET_POST_PROCESS_LENS_DISTORTION,
                    base.sonnetPostProcessLensDistortion,
                    0f,
                    2f,
                ),
                sonnetPostProcessLensDispersion = rangeIn(
                    LyricStyleKeys.SONNET_POST_PROCESS_LENS_DISPERSION,
                    base.sonnetPostProcessLensDispersion,
                    0f,
                    1f,
                ),
                hanabiColorMode = settings[LyricStyleKeys.HANABI_COLOR_MODE]
                    ?.let { key -> HanabiColorMode.entries.firstOrNull { it.key == key } }
                    ?: base.hanabiColorMode,
                hanabiSparkAmount = rangeIn(
                    LyricStyleKeys.HANABI_SPARK_AMOUNT,
                    base.hanabiSparkAmount,
                    0f,
                    2f,
                ),
                hanabiOrnamentAmount = rangeIn(
                    LyricStyleKeys.HANABI_ORNAMENT_AMOUNT,
                    base.hanabiOrnamentAmount,
                    0f,
                    2f,
                ),
                hanabiTextMotion = rangeIn(
                    LyricStyleKeys.HANABI_TEXT_MOTION,
                    base.hanabiTextMotion,
                    0f,
                    2f,
                ),
                hanabiBlockOpacity = rangeIn(
                    LyricStyleKeys.HANABI_BLOCK_OPACITY,
                    base.hanabiBlockOpacity,
                    0f,
                    1f,
                ),
                hanabiRiseSpeed = rangeIn(
                    LyricStyleKeys.HANABI_RISE_SPEED,
                    base.hanabiRiseSpeed,
                    0f,
                    2f,
                ),
                hanabiSpin = rangeIn(LyricStyleKeys.HANABI_SPIN, base.hanabiSpin, 0f, 2f),
                hanabiAmbient = rangeIn(
                    LyricStyleKeys.HANABI_AMBIENT,
                    base.hanabiAmbient,
                    0f,
                    2f,
                ),
                hanabiGlow = rangeIn(LyricStyleKeys.HANABI_GLOW, base.hanabiGlow, 0f, 2f),
                hanabiBloom = rangeIn(LyricStyleKeys.HANABI_BLOOM, base.hanabiBloom, 0f, 2f),
                hanabiChorusBloom = rangeIn(
                    LyricStyleKeys.HANABI_CHORUS_BLOOM,
                    base.hanabiChorusBloom,
                    0f,
                    2f,
                ),
                hanabiLaunches = boolOr(LyricStyleKeys.HANABI_LAUNCHES, base.hanabiLaunches),
                hanabiOverlayFrame = boolOr(
                    LyricStyleKeys.HANABI_OVERLAY_FRAME,
                    base.hanabiOverlayFrame,
                ),
                hanabiTextOnly = boolOr(LyricStyleKeys.HANABI_TEXT_ONLY, base.hanabiTextOnly),
                hanabiSky = rangeIn(LyricStyleKeys.HANABI_SKY, base.hanabiSky, 0f, 1f),
                hanabiCollage = rangeIn(
                    LyricStyleKeys.HANABI_COLLAGE,
                    base.hanabiCollage,
                    0f,
                    2f,
                ),
                hanabiRenderQuality = settings[LyricStyleKeys.HANABI_RENDER_QUALITY]
                    ?.takeIf { key -> HanabiRenderQuality.entries.any { it.key == key } }
                    ?: base.hanabiRenderQuality,
                pendoloWheelCenterX = rangeIn(
                    LyricStyleKeys.PENDOLO_WHEEL_CENTER_X,
                    base.pendoloWheelCenterX,
                    -0.3f,
                    0.5f,
                ),
                pendoloWheelCenterY = rangeIn(
                    LyricStyleKeys.PENDOLO_WHEEL_CENTER_Y,
                    base.pendoloWheelCenterY,
                    0.2f,
                    0.8f,
                ),
                pendoloArcRadius = rangeIn(
                    LyricStyleKeys.PENDOLO_ARC_RADIUS,
                    base.pendoloArcRadius,
                    0.25f,
                    0.8f,
                ),
                pendoloArcAngleDeg = rangeIn(
                    LyricStyleKeys.PENDOLO_ARC_ANGLE_DEG,
                    base.pendoloArcAngleDeg,
                    40f,
                    160f,
                ),
                pendoloTickSnappiness = rangeIn(
                    LyricStyleKeys.PENDOLO_TICK_SNAPPINESS,
                    base.pendoloTickSnappiness,
                    0.5f,
                    2f,
                ),
                pendoloActiveScale = rangeIn(
                    LyricStyleKeys.PENDOLO_ACTIVE_SCALE,
                    base.pendoloActiveScale,
                    1f,
                    1.6f,
                ),
                pendoloShowGearDecor = PendoloGearDecor.fromKey(settings[LyricStyleKeys.PENDOLO_SHOW_GEAR_DECOR])
                    ?: base.pendoloShowGearDecor,
                pendoloShowCenterGradient = flag(
                    LyricStyleKeys.PENDOLO_SHOW_CENTER_GRADIENT,
                    base.pendoloShowCenterGradient,
                ),
                pendoloShowCoverOnWatchFace = flag(
                    LyricStyleKeys.PENDOLO_SHOW_COVER_ON_WATCH_FACE,
                    base.pendoloShowCoverOnWatchFace,
                ),
                pendoloEnableLineGlow = flag(
                    LyricStyleKeys.PENDOLO_ENABLE_LINE_GLOW,
                    base.pendoloEnableLineGlow,
                ),
                pendoloMirrorLayout = flag(LyricStyleKeys.PENDOLO_MIRROR_LAYOUT, base.pendoloMirrorLayout),
                pendoloTiltDeg = rangeIn(LyricStyleKeys.PENDOLO_TILT_DEG, base.pendoloTiltDeg, -70f, 70f),
                pendoloTiltAxisDeg = rangeIn(
                    LyricStyleKeys.PENDOLO_TILT_AXIS_DEG,
                    base.pendoloTiltAxisDeg,
                    -90f,
                    90f,
                ),
                pendoloParallaxDepth = rangeIn(
                    LyricStyleKeys.PENDOLO_PARALLAX_DEPTH,
                    base.pendoloParallaxDepth,
                    0f,
                    2f,
                ),
                pendoloHubView = flag(LyricStyleKeys.PENDOLO_HUB_VIEW, base.pendoloHubView),
                pendoloHubViewHeight = rangeIn(
                    LyricStyleKeys.PENDOLO_HUB_VIEW_HEIGHT,
                    base.pendoloHubViewHeight,
                    0.4f,
                    3f,
                ),
                pendoloHubViewBack = rangeIn(
                    LyricStyleKeys.PENDOLO_HUB_VIEW_BACK,
                    base.pendoloHubViewBack,
                    0.2f,
                    3f,
                ),
                tuneCharacter = settings[LyricStyleKeys.TUNE_CHARACTER]
                    ?.let { TuneCharacter.fromId(it) } ?: base.tuneCharacter,
                tuneScene = settings[LyricStyleKeys.TUNE_SCENE]
                    ?.let { TuneSceneChoice.fromKey(it) } ?: base.tuneScene,
                tuneKeywordColors = boolOr(
                    LyricStyleKeys.TUNE_KEYWORD_COLORS,
                    base.tuneKeywordColors,
                ),
                miroSnowNight = boolOr(LyricStyleKeys.MIRO_SNOW_NIGHT, base.miroSnowNight) && !miroTransparent,
                miroSwapTranslation = boolOr(
                    LyricStyleKeys.MIRO_SWAP_TRANSLATION,
                    base.miroSwapTranslation,
                ),
                miroTransparent = miroTransparent,
                miroKeywordColors = boolOr(
                    LyricStyleKeys.MIRO_KEYWORD_COLORS,
                    base.miroKeywordColors,
                ),
                miroThemeColorMix = rangeIn(
                    LyricStyleKeys.MIRO_THEME_COLOR_MIX,
                    base.miroThemeColorMix,
                    0f,
                    1f,
                ),
                cappellaShowEmoMessages = boolOr(
                    LyricStyleKeys.CAPPELLA_SHOW_EMO_MESSAGES,
                    base.cappellaShowEmoMessages,
                ),
                cappellaEmojiPackSource = settings[LyricStyleKeys.CAPPELLA_EMOJI_PACK_SOURCE]
                    ?.takeIf { it == CappellaTuning.EMOJI_SOURCE_BUILTIN || it == CappellaTuning.EMOJI_SOURCE_CUSTOM }
                    ?: base.cappellaEmojiPackSource,
                cappellaAvatarSource = settings[LyricStyleKeys.CAPPELLA_AVATAR_SOURCE]
                    ?.let { CappellaAvatarSource.fromKey(it) }
                    ?: base.cappellaAvatarSource,
                cappellaCustomAvatarImages = if (settings.containsKey(LyricStyleKeys.CAPPELLA_CUSTOM_AVATAR_PACK)) {
                    CappellaStyleCodec.decodePack(settings[LyricStyleKeys.CAPPELLA_CUSTOM_AVATAR_PACK])
                } else {
                    base.cappellaCustomAvatarImages
                },
                cappellaCustomEmojiImages = if (settings.containsKey(LyricStyleKeys.CAPPELLA_CUSTOM_EMOJI_PACK)) {
                    CappellaStyleCodec.decodePack(settings[LyricStyleKeys.CAPPELLA_CUSTOM_EMOJI_PACK])
                } else {
                    base.cappellaCustomEmojiImages
                },
                // ---- claddagh ----
                claddaghFocusScaleRatio = rangeIn(
                    LyricStyleKeys.CLADDAGH_FOCUS_SCALE_RATIO,
                    base.claddaghFocusScaleRatio,
                    0f,
                    1.5f,
                ),
                claddaghRadiusScale = rangeIn(
                    LyricStyleKeys.CLADDAGH_RADIUS_SCALE,
                    base.claddaghRadiusScale,
                    0.5f,
                    1.5f,
                ),
                claddaghEllipseTiltDeg = rangeIn(
                    LyricStyleKeys.CLADDAGH_ELLIPSE_TILT_DEG,
                    base.claddaghEllipseTiltDeg,
                    0f,
                    60f,
                ),
                claddaghShowAxisLine = flag(
                    LyricStyleKeys.CLADDAGH_SHOW_AXIS_LINE,
                    base.claddaghShowAxisLine,
                ),
                claddaghLetterSpacingOffset = rangeIn(
                    LyricStyleKeys.CLADDAGH_LETTER_SPACING_OFFSET,
                    base.claddaghLetterSpacingOffset,
                    -5f,
                    20f,
                ),
                claddaghPositionX = rangeIn(
                    LyricStyleKeys.CLADDAGH_POSITION_X,
                    base.claddaghPositionX,
                    -40f,
                    40f,
                ),
                claddaghPositionY = rangeIn(
                    LyricStyleKeys.CLADDAGH_POSITION_Y,
                    base.claddaghPositionY,
                    -40f,
                    40f,
                ),
                claddaghShowTranslation = flag(
                    LyricStyleKeys.CLADDAGH_SHOW_TRANSLATION,
                    base.claddaghShowTranslation,
                ),
                claddaghTranslationScale = rangeIn(
                    LyricStyleKeys.CLADDAGH_TRANSLATION_SCALE,
                    base.claddaghTranslationScale,
                    0.5f,
                    2f,
                ),
                claddaghTranslationLetterSpacingOffset = rangeIn(
                    LyricStyleKeys.CLADDAGH_TRANSLATION_LETTER_SPACING_OFFSET,
                    base.claddaghTranslationLetterSpacingOffset,
                    -5f,
                    20f,
                ),
                // ---- fume ----
                fumeHidePrintSymbols = flag(
                    LyricStyleKeys.FUME_HIDE_PRINT_SYMBOLS,
                    base.fumeHidePrintSymbols,
                ),
                fumeDisableGeometricBackground = flag(
                    LyricStyleKeys.FUME_DISABLE_GEOMETRIC_BACKGROUND,
                    base.fumeDisableGeometricBackground,
                ),
                fumeBackgroundObjectOpacity = rangeIn(
                    LyricStyleKeys.FUME_BACKGROUND_OBJECT_OPACITY,
                    base.fumeBackgroundObjectOpacity,
                    0f,
                    1f,
                ),
                fumeTextHoldRatio = rangeIn(
                    LyricStyleKeys.FUME_TEXT_HOLD_RATIO,
                    base.fumeTextHoldRatio,
                    0f,
                    1f,
                ),
                fumeCameraTrackingMode = FumeCameraTrackingMode.fromKey(
                    settings[LyricStyleKeys.FUME_CAMERA_TRACKING_MODE],
                ),
                fumeCameraSpeed = rangeIn(
                    LyricStyleKeys.FUME_CAMERA_SPEED,
                    base.fumeCameraSpeed,
                    0.55f,
                    1.85f,
                ),
                fumeGlowIntensity = rangeIn(
                    LyricStyleKeys.FUME_GLOW_INTENSITY,
                    base.fumeGlowIntensity,
                    0f,
                    1.8f,
                ),
                fumeHeroScale = rangeIn(
                    LyricStyleKeys.FUME_HERO_SCALE,
                    base.fumeHeroScale,
                    0.82f,
                    1.32f,
                ),
                fumeHandwriting = flag(LyricStyleKeys.FUME_HANDWRITING, base.fumeHandwriting),
                // ---- nebbia ----
                nebbiaAppear = listOr(
                    LyricStyleKeys.NEBBIA_APPEAR,
                    base.nebbiaAppear,
                    NEBBIA_APPEAR_STYLES,
                ),
                nebbiaFade = listOr(LyricStyleKeys.NEBBIA_FADE, base.nebbiaFade, NEBBIA_FADE_STYLES),
                nebbiaLayouts = listOr(LyricStyleKeys.NEBBIA_LAYOUTS, base.nebbiaLayouts, NEBBIA_LAYOUTS),
                nebbiaBehind = settings[LyricStyleKeys.NEBBIA_BEHIND]
                    ?.takeIf { it in NEBBIA_BEHIND } ?: base.nebbiaBehind,
                nebbiaGlass = settings[LyricStyleKeys.NEBBIA_GLASS]
                    ?.takeIf { it in NEBBIA_GLASS } ?: base.nebbiaGlass,
                nebbiaScenery = if (settings.containsKey(LyricStyleKeys.NEBBIA_SCENERY)) {
                    val raw = settings[LyricStyleKeys.NEBBIA_SCENERY].orEmpty()
                    val chosen = raw.split(',').map { it.trim() }.filter { it in NEBBIA_SCENERY }
                    chosen
                } else {
                    base.nebbiaScenery
                },
                nebbiaRain = settings[LyricStyleKeys.NEBBIA_RAIN]
                    ?.takeIf { it in NEBBIA_RAIN } ?: base.nebbiaRain,
                nebbiaCredits = flag(LyricStyleKeys.NEBBIA_CREDITS, base.nebbiaCredits),
                nebbiaDirectWrite = flag(LyricStyleKeys.NEBBIA_DIRECT_WRITE, base.nebbiaDirectWrite),
                nebbiaJitter = rangeIn(LyricStyleKeys.NEBBIA_JITTER, base.nebbiaJitter, 0f, 1.5f),
                nebbiaWarp = rangeIn(LyricStyleKeys.NEBBIA_WARP, base.nebbiaWarp, 0f, 1.5f),
                nebbiaMist = rangeIn(LyricStyleKeys.NEBBIA_MIST, base.nebbiaMist, 0.2f, 1f),
                nebbiaHold = rangeIn(LyricStyleKeys.NEBBIA_HOLD, base.nebbiaHold, 0f, 6f),
                nebbiaRefog = rangeIn(LyricStyleKeys.NEBBIA_REFOG, base.nebbiaRefog, 0.5f, 12f),
                nebbiaStrokeWidth = rangeIn(
                    LyricStyleKeys.NEBBIA_STROKE_WIDTH,
                    base.nebbiaStrokeWidth,
                    0.04f,
                    0.16f,
                ),
                nebbiaWriteSpeed = rangeIn(
                    LyricStyleKeys.NEBBIA_WRITE_SPEED,
                    base.nebbiaWriteSpeed,
                    0.4f,
                    2.5f,
                ),
                nebbiaDoodle = rangeIn(LyricStyleKeys.NEBBIA_DOODLE, base.nebbiaDoodle, 0f, 1f),
                nebbiaBusSpeed = rangeIn(LyricStyleKeys.NEBBIA_BUS_SPEED, base.nebbiaBusSpeed, 0f, 3f),
                nebbiaNeon = rangeIn(LyricStyleKeys.NEBBIA_NEON, base.nebbiaNeon, 0f, 2f),
                nebbiaSpot = rangeIn(LyricStyleKeys.NEBBIA_SPOT, base.nebbiaSpot, 0f, 2f),
                nebbiaSpotX = rangeIn(LyricStyleKeys.NEBBIA_SPOT_X, base.nebbiaSpotX, 0f, 1f),
                nebbiaRainHit = rangeIn(LyricStyleKeys.NEBBIA_RAIN_HIT, base.nebbiaRainHit, 0f, 3f),
                nebbiaRainBig = rangeIn(LyricStyleKeys.NEBBIA_RAIN_BIG, base.nebbiaRainBig, 0f, 2f),
                nebbiaBump = rangeIn(LyricStyleKeys.NEBBIA_BUMP, base.nebbiaBump, 0f, 2.5f),
                nebbiaJellies = settings[LyricStyleKeys.NEBBIA_JELLIES]
                    ?.trim()?.toFloatOrNull()?.takeIf { it.isFinite() }
                    ?.let { kotlin.math.round(it.coerceIn(0f, 24f)).toInt() }
                    ?: base.nebbiaJellies,
                nebbiaJellySize = rangeIn(
                    LyricStyleKeys.NEBBIA_JELLY_SIZE,
                    base.nebbiaJellySize,
                    0.5f,
                    1.8f,
                ),
                nebbiaBubbles = rangeIn(LyricStyleKeys.NEBBIA_BUBBLES, base.nebbiaBubbles, 0f, 1f),
                nebbiaDew = rangeIn(LyricStyleKeys.NEBBIA_DEW, base.nebbiaDew, 0f, 1.5f),
                nebbiaDewSize = rangeIn(LyricStyleKeys.NEBBIA_DEW_SIZE, base.nebbiaDewSize, 0.5f, 2f),
                nebbiaDewGlint = rangeIn(LyricStyleKeys.NEBBIA_DEW_GLINT, base.nebbiaDewGlint, 0f, 2f),
                nebbiaSnow = rangeIn(LyricStyleKeys.NEBBIA_SNOW, base.nebbiaSnow, 0f, 3f),
                nebbiaSnowSize = rangeIn(LyricStyleKeys.NEBBIA_SNOW_SIZE, base.nebbiaSnowSize, 0.5f, 2f),
                nebbiaSnowMelt = rangeIn(LyricStyleKeys.NEBBIA_SNOW_MELT, base.nebbiaSnowMelt, 0.25f, 3f),
                nebbiaSnowGroundMelt = rangeIn(
                    LyricStyleKeys.NEBBIA_SNOW_GROUND_MELT,
                    base.nebbiaSnowGroundMelt,
                    0.2f,
                    3f,
                ),
                nebbiaSnowGroundLight = rangeIn(
                    LyricStyleKeys.NEBBIA_SNOW_GROUND_LIGHT,
                    base.nebbiaSnowGroundLight,
                    0f,
                    1f,
                ),
            )
        }
    }
}
