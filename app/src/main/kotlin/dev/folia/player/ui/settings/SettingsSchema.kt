package dev.folia.player.ui.settings

import dev.folia.domain.model.PlayerControlSlotAction

/**
 * 设置项注册表（契约 19/23 号）。**每一项都是可施工的真实设置**：
 * `id` = 存储键（原样沿用 sonnet），`default` = 默认值，`kind` = 控件形态。
 *
 * 只收录「本地真实生效」的项；歌词样式/背景视觉（15/16 号）、液态玻璃、云端缓存、
 * 桌面专属（🖥️）、在线音源等按契约排除，不在导航中伪造入口；AI 服务已整体移除。
 * 每项的默认值与键名逐条取自契约 23 号 §三。
 */
enum class SettingKind { TOGGLE, SEGMENTED, SLIDER, SELECT, PICTURE, COLOR, ACTION }

data class SettingOption(val value: String, val label: String)

data class SettingSpec(
    val id: String,
    val title: String,
    val kind: SettingKind,
    val default: String,
    val subtitle: String? = null,
    val options: List<SettingOption> = emptyList(),
    val min: Float = 0f,
    val max: Float = 1f,
    val step: Float = 0f,
    val unit: String = "",
    val visible: (Map<String, String>) -> Boolean = { true },
    /**
     * 本端不能生效的原因；null = 真能生效。
     *
     * 为什么保留这些项而不删掉：设置页是 sonnet 的信息架构，用户会来找这些开关。
     * 删掉会变成"功能失踪"，画一个能拨但什么也不改的开关则是假控件。折中是：
     * 收进页面底部的「本端不适用」折叠组，逐条写明为什么——将来补上歌词层/引擎交叉淡化，
     * 把这一行删掉即可，不用去翻是不是漏了某个设置。
     */
    val unavailable: String? = null,
)

/**
 * 折叠组（对应 sonnet `FoldedGroup`）：低频的几项收成一行，点开才铺。
 * [ids] 按展示顺序列出 [SettingsPage.specs] 里要收进这一组的项；未列出的项照常平铺在上方。
 */
data class SettingFold(val title: String, val ids: List<String>)

data class SettingsPage(
    val id: String,
    val group: String,
    val title: String,
    val specs: List<SettingSpec>,
    val folds: List<SettingFold> = emptyList(),
)

object SettingsSchema {

    /**
     * 由专门组件渲染、不在 [SettingsScreen] 的通用 SpecList 里重复铺的项。
     *
     * 网格卡片组（预览 + 全出血/方形/两条衰减滑杆 + 恢复默认）在「主页与歌单」页由
     * `GridCardsGroup` 按 major `Group(preview=GridCardsPreview)` 的形态画；schema 仍保留这些项，
     * 只是为了避免同一开关出现两次。设置搜索仍按 schema 命中。
     */
    val customRenderedSpecIds: Set<String> = setOf(
        "grid3d_card_style",
        "grid_view_full_bleed_cover",
        "grid_view_square_card",
        "grid_view_min_card_scale",
        "grid_view_min_card_opacity",
    )

    private fun opts(vararg pairs: Pair<String, String>): List<SettingOption> =
        pairs.map { SettingOption(it.first, it.second) }

    private fun toggle(
        id: String, title: String, default: Boolean, subtitle: String? = null,
        visible: (Map<String, String>) -> Boolean = { true },
        unavailable: String? = null,
    ) = SettingSpec(id, title, SettingKind.TOGGLE, default.toString(), subtitle, visible = visible, unavailable = unavailable)

    private fun seg(
        id: String, title: String, default: String, options: List<SettingOption>,
        subtitle: String? = null, visible: (Map<String, String>) -> Boolean = { true },
        unavailable: String? = null,
    ) = SettingSpec(id, title, SettingKind.SEGMENTED, default, subtitle, options, visible = visible, unavailable = unavailable)

    private fun slider(
        id: String, title: String, default: Float, min: Float, max: Float, step: Float = 0f,
        unit: String = "", subtitle: String? = null, visible: (Map<String, String>) -> Boolean = { true },
        unavailable: String? = null,
    ) = SettingSpec(id, title, SettingKind.SLIDER, default.toString(), subtitle, min = min, max = max, step = step, unit = unit, visible = visible, unavailable = unavailable)

    private fun select(
        id: String, title: String, default: String, options: List<SettingOption>,
        subtitle: String? = null, visible: (Map<String, String>) -> Boolean = { true },
        unavailable: String? = null,
    ) = SettingSpec(id, title, SettingKind.SELECT, default, subtitle, options, visible = visible, unavailable = unavailable)

    private fun color(
        id: String, title: String, default: String,
        subtitle: String? = null, visible: (Map<String, String>) -> Boolean = { true },
    ) = SettingSpec(id, title, SettingKind.COLOR, default, subtitle, visible = visible)

    private fun picture(
        id: String, title: String, default: String, options: List<SettingOption>,
        subtitle: String? = null, visible: (Map<String, String>) -> Boolean = { true },
        unavailable: String? = null,
    ) = SettingSpec(id, title, SettingKind.PICTURE, default, subtitle, options, visible = visible, unavailable = unavailable)

    /**
     * 动作项：不存值，点一下触发一个一次性操作（例如跳到另一个应用）。
     * [id] 仍然要唯一，`SettingsViewModel.set` 按 id 分发。
     */
    private fun action(
        id: String, title: String, subtitle: String? = null,
        visible: (Map<String, String>) -> Boolean = { true },
    ) = SettingSpec(id, title, SettingKind.ACTION, "", subtitle, visible = visible)

    private fun isOn(state: Map<String, String>, id: String): Boolean =
        state[id] == "true" || (id == "auto_switch_song_theme" && state[id] == null)

    // ---- 界面 / 外观（歌词动画、场景、壁纸按契约 🚫 排除）----
    private val appearance = SettingsPage(
        id = "appearance", group = "界面", title = "外观",
        specs = listOf(
            // 主题预设/来源由外观页顶部的「主题来源」分段控件（ThemeViewModel.activeSource）负责；
            // 不再保留一个无人读取的 theme_preset 死开关（17 号记录里 ThemeSourceRow 的分工）。
            toggle("auto_switch_song_theme", "按歌曲自动切换主题", true),
            toggle(
                "auto_generate_song_theme", "自动生成歌曲主题", true,
                visible = { isOn(it, "auto_switch_song_theme") },
            ),
            toggle("prefer_custom_theme", "优先自定义主题", false),
        ),
    )

    // ---- 界面 / 播放页（背景视频等按「背景暂缓」排除）----
    private val player = SettingsPage(
        id = "player", group = "界面", title = "播放页",
        specs = listOf(
            picture(
                "playback_entry_view", "播放页进入视图", "player",
                opts(
                    "player" to "播放页",
                    "lattice" to "队列拼贴",
                    "stay" to "停留",
                ),
            ),
            seg(
                "lattice_wall_form", "队列拼贴形态", "wall",
                opts("wall" to "歌词墙", "poster" to "浮卡", "radio" to "电台"),
            ),
            toggle("lattice_vignette", "拼贴暗角", true),
            toggle("lattice_poster_tint", "海报叠色", true),
            toggle(
                "lattice_poster_tint_custom_color", "自定义叠色", false,
                visible = { isOn(it, "lattice_poster_tint") },
            ),
            color(
                "lattice_poster_tint_color", "叠色颜色", "#161419",
                subtitle = "取色器里拖动手柄，松手生效",
                visible = { isOn(it, "lattice_poster_tint") && isOn(it, "lattice_poster_tint_custom_color") },
            ),
            slider(
                "lattice_poster_tint_intensity", "叠色强度", 0.5f, 0f, 1f, 0.01f,
                visible = { isOn(it, "lattice_poster_tint") },
            ),
            toggle("lattice_badge_current_only", "仅当前卡显示角标", false),
            toggle("auto_hide_player_chrome", "自动隐藏播放页控件", false),
            toggle(
                "transparent_player_background", "播放页背景透明", false,
                subtitle = "窗口底色让开，播放页只留内容与胶囊（面板里的同名开关写同一个值）",
            ),
            toggle(
                "auto_hide_cursor_with_player_chrome", "随控件一起隐藏光标", true,
                visible = { isOn(it, "auto_hide_player_chrome") },
                unavailable = "触摸端没有鼠标光标，随控件隐藏光标不适用"),
            toggle("hide_player_progress_bar", "隐藏播放进度条", false),
            slider(
                "player_bottom_bar_offset", "播放条纵向位置", 0f, 0f, 96f, 1f, unit = "dp",
                subtitle = "也可以在播放页直接上下拖动胶囊调整，两处写同一个值",
            ),
            toggle(
                "hide_player_translation_subtitle", "隐藏底部字幕层", false,
                subtitle = "不影响使用独立字幕的动画模式。",
            ),
            slider(
                "subtitle_overlay_opacity", "字幕透明度", 0.6f, 0.2f, 1f, 0.05f,
                visible = { it["hide_player_translation_subtitle"] != "true" },
                subtitle = "底部共享字幕（流光 / 倾诉 / 云阶等）的整体不透明度",
            ),
            toggle(
                "subtitle_overlay_background", "字幕背景", true,
                visible = { it["hide_player_translation_subtitle"] != "true" },
                subtitle = "为底部字幕添加主题自适应的柔和扩散光晕，提高复杂画面中的可读性。",
            ),
            toggle(
                "subtitle_upcoming_lyrics_blur", "下一句歌词添加模糊效果", true,
                visible = { it["hide_player_translation_subtitle"] != "true" },
            ),
            slider(
                "subtitle_font_scale", "字幕缩放", 1f, 0.85f, 1.4f, 0.05f,
                subtitle = "底部字幕字号倍率（不影响歌词正文字号）",
            ),
            seg(
                "subtitle_content_mode", "副字幕内容", "translation",
                opts(
                    "translation" to "翻译",
                    "romanization" to "罗马音",
                    "both" to "罗马音 + 翻译",
                    "none" to "不显示",
                ),
                subtitle = "莫奈、时计、Lattice 和静止排进自己版面的副字幕，以及顶部和声字幕显示什么。底部字幕按行数和每行内容显示。",
            ),
            toggle("hide_player_right_panel_button", "隐藏右侧面板按钮", false),
            toggle("always_show_player_back_button", "总是显示返回键", false),
            toggle("always_show_track_switch_buttons", "总是显示切歌键", true),
            toggle("show_open_panel_close_button", "面板显示关闭键", true),
            seg("stage_track_pill_mode", "舞台曲目标签", "auto", opts("auto" to "自动", "always" to "常显", "never" to "不显示"),
            unavailable = "本端没有舞台（直播 / OBS）图层，舞台曲目标签无处显示"),
            slider(
                "stage_track_pill_timeout", "标签停留时长", 10f, 3f, 60f, 0f, unit = "s",
                visible = { it["stage_track_pill_mode"] == "auto" },
                unavailable = "本端没有舞台图层"),
            toggle("stage_track_pill_on_home", "首页显示舞台标签", false,
            unavailable = "本端没有舞台图层"),
            toggle("stage_track_pill_in_obs", "OBS 中显示舞台标签", false,
            unavailable = "本端没有 OBS 输出"),
        ),
        // 播放页界面（PlayerPage.tsx:414 PLAYER_UI）：低频，收进一张折叠卡。
        folds = listOf(
            SettingFold(
                title = "播放页界面",
                ids = listOf(
                    "hide_player_progress_bar",
                    "hide_player_translation_subtitle",
                    "hide_player_right_panel_button",
                    "always_show_player_back_button",
                    "always_show_track_switch_buttons",
                ),
            ),
        ),
    )

    // ---- 界面 / 主页与歌单（grid 参数；suite/bravais 由专门组件渲染）----
    private val home = SettingsPage(
        id = "home", group = "界面", title = "主页与歌单",
        specs = listOf(
            picture("grid3d_card_style", "首页卡片样式", "card", opts("image" to "图片", "card" to "卡片"),
                subtitle = "图片：整面封面；卡片：相纸卡（封面 + 文字区）。默认卡片"),
            toggle("remember_home_card_position", "记住首页卡片位置", true),
            toggle("grid_view_full_bleed_cover", "网格全出血封面", false),
            toggle(
                "grid_view_square_card", "方形卡片", false,
                visible = { isOn(it, "grid_view_full_bleed_cover") },
            ),
            slider("grid_view_min_card_scale", "卡片最小缩放", 0.45f, 0.2f, 1.1f, 0.01f),
            slider("grid_view_min_card_opacity", "卡片最小透明度", 0.4f, 0f, 1f, 0.01f),
            toggle("scratchpad_show_handle", "显示便签把手", true),
            picture(
                "scratchpad_handle_style", "把手样式", "strip",
                opts("strip" to "条", "line" to "线", "dot" to "点", "shapes" to "图形"),
            ),
            slider("scratchpad_handle_position", "把手位置", 0.5f, 0f, 1f, 0.01f),
            // 首页本地页签的可见性（对应 sonnet `HomePage.tsx` 的 showHomeTab* 一组）。
            // 关掉某一类只是不画它的页签，集合本身仍在（从目录页照样进得去）。
            toggle("show_home_tab_folders", "显示「文件夹」页签", true),
            toggle("show_home_tab_albums", "显示「专辑」页签", true),
            toggle("show_home_tab_artists", "显示「歌手」页签", true),
            toggle(
                "show_home_directory_entry", "显示「地图」入口", true,
                subtitle = "地图是首页左端的目录入口；关掉后仍可从集合页进目录",
            ),
        ),
    )

    // ---- 界面 / 动画与性能 ----
    private val graphics = SettingsPage(
        id = "graphics", group = "界面", title = "动画与性能",
        specs = listOf(
            toggle("enable_static_mode", "静态模式", false),
            toggle("disable_home_dynamic_background", "禁用首页动态背景", false),
            toggle("enable_player_page_native_blur", "播放页原生模糊", false,
            unavailable = "播放页由 Compose 直接绘制，尚未接离屏模糊"),
            toggle("visualizer_frame_rate", "限制全局动效帧率", false,
                subtitle = "节流全站 Compose 动画帧时钟，对齐 PC 原版帧率限制器"),
            seg(
                "visualizer_frame_rate_value", "帧率上限", "120",
                opts("30" to "30", "60" to "60", "90" to "90", "120" to "120"),
                visible = { isOn(it, "visualizer_frame_rate") }),
            seg("lyric_render_scale", "歌词渲染倍率", "1", opts("0.5" to "0.5×", "0.75" to "0.75×", "1" to "1×", "1.5" to "1.5×", "2" to "2×"),
                subtitle = "歌词画布的分辨率倍率，高于 1× 是超采样；各样式可在「歌词样式」里单独覆盖"),
            seg("lyric_antialias", "歌词抗锯齿", "auto", opts("auto" to "自动", "on" to "开", "off" to "关"),
                subtitle = "自动＝用各样式自己的默认抗锯齿设置"),
            toggle("glow_blur_quantize", "辉光量化修复", false,
            unavailable = "本端未实现歌词辉光层"),
            toggle("reduce_motion_follow_system", "跟随系统降低动态", false,
                subtitle = "仅在系统动画缩放为 0× 时降级，对齐 PC 原版 prefers-reduced-motion"),
            toggle("reduce_motion_lattice", "降低拼贴动态", false),
            toggle("reduce_motion_transition_overlay", "降低转场覆盖动画", false),
            toggle("reduce_motion_collection_morph", "降低集合变形动画", false),
            toggle("reduce_motion_monet_background", "降低莫奈背景动画", false,
            unavailable = "本端没有莫奈动态背景，没有可降的动态"),
            toggle("reduce_motion_ui_micro_motion", "降低控件微动效", false),
            toggle("reduce_motion_settings_scroll", "降低设置滚动动画", false,
            unavailable = "设置滚动由 Compose 原生滚动承担，没有额外的滚动动画"),
        ),
    )

    // ---- 界面 / 控制栏（底部胶囊的两个槽位与快捷栏；布局编辑器由 PlayerControlLayoutSection 画）----
    private val controlbar = SettingsPage(
        id = "controlbar", group = "界面", title = "控制栏",
        specs = listOf(
            select(
                PlayerControlSlotAction.KEY_PRIMARY, "左侧按钮", PlayerControlSlotAction.DEFAULT_PRIMARY.key,
                PlayerControlSlotAction.entries.map { SettingOption(it.key, it.label) },
                subtitle = "展开胶囊最下一行、播放键左边的按钮；也可以在胶囊上长按槽位原地更换",
            ),
            select(
                PlayerControlSlotAction.KEY_SECONDARY, "右侧按钮", PlayerControlSlotAction.DEFAULT_SECONDARY.key,
                PlayerControlSlotAction.entries.map { SettingOption(it.key, it.label) },
                subtitle = "展开胶囊最下一行、播放键右边的按钮",
            ),
            select(
                PlayerControlSlotAction.KEY_ISLAND, "快捷栏", "",
                PlayerControlSlotAction.entries.map { SettingOption(it.key, it.label) },
                subtitle = "播放页点开胶囊（或暂停时）浮出的那一排，最多 8 个；触屏不放音量",
            ),
        ),
    )

    // ---- 音乐 / 播放控制 ----
    private val playback = SettingsPage(
        id = "playback", group = "音乐", title = "播放控制",
        specs = listOf(
            toggle(
                "automix_enabled", "无缝过渡", false,
                subtitle = "曲末提前叠入下一首，按下面的模式交接；关闭则直接切换。" +
                    "第一次播放的曲子会先跑一次节拍分析（一首约一分钟），跑完接缝才谈得上对拍",
            ),
            select(
                "transition_mode", "过渡模式", "auto",
                // 十一种模式一行分段控件放不下（每个只剩 30dp，两字标签都会被截），
                // 改用下拉：菜单里能把名字写全，也能按「智能 / 基础 / 频谱 / 节奏」的顺序扫读。
                // 下拉宽度上限 240dp，13sp 下约 18 字：标签压到 11 字内才不会截断，
                // 详细听感交给 subtitle 和构建文档。
                opts(
                    "auto" to "智能过渡 · 按分析选",
                    "crossfade" to "淡入淡出 · 等功率",
                    "automix" to "自动混音 · 对齐 8 拍",
                    "filter_sweep" to "滤波扫频 · 旧闷新亮",
                    "filter_rise" to "反向扫频 · 旧薄新揭",
                    "bass_swap" to "低频交换 · 只留一路",
                    "echo_out" to "回声推远 · 一拍延迟",
                    "gate" to "节奏门控 · 1/8 拍断续",
                    "drop" to "双曲叠加 · 同响后抽走",
                    "spin_down" to "减速刹车 · 降速降调",
                    "cut" to "硬切 · 小节头瞬切",
                ),
                subtitle = "智能＝按两首的 BPM 差、拍网格、首尾静音、低频活跃度现挑手法，并避开上一次用过的；" +
                    "其余是固定手法：频谱类改音色，节奏类改律动——拍点检测不准的曲子会退化成普通淡化",
                // 总开关关着时这一行整体不出现：以前它始终可见，选了「智能过渡」也没有任何
                // 声音变化，看起来像坏了，其实是「无缝过渡」没打开。
                visible = { isOn(it, "automix_enabled") },
            ),
            slider(
                "crossfade_max_seconds", "淡入淡出时长", 5f, 1f, 25f, unit = "s",
                // 自动混音固定至少 8 拍、硬切固定 30 ms，这两档下时长没有意义。
                visible = {
                    isOn(it, "automix_enabled") &&
                        it["transition_mode"] != "automix" && it["transition_mode"] != "cut"
                },
                subtitle = "重叠时长（自动取整拍）；整首短于这个长度的曲子不淡化，播完直接切",
            ),
            toggle(
                "beat_match", "节拍对齐", true,
                subtitle = "把下一首的入口对齐到它自己的小节头，两首的鼓点才不会互相踩；拍点检测失败的曲子自动跳过",
                visible = { isOn(it, "automix_enabled") },
            ),
            toggle("transition_performance", "过渡性能模式", false),
            toggle("transition_animation_ring", "过渡环形动画", false,
            unavailable = "本端没有过渡环形动画层，开关没有作用对象"),
            toggle("transition_animation_card", "过渡卡片动画", false,
            unavailable = "本端没有过渡卡片动画层，开关没有作用对象"),
            seg("replay_gain_mode", "响度归一", "auto", opts("off" to "关", "auto" to "自动", "track" to "单曲", "album" to "专辑"),
            unavailable = "曲目没有 ReplayGain 扫描数据，响度归一无法计算"),
            toggle("playback_fade", "播放淡入淡出", true),
            toggle(
                "skip_silence", "跳过首尾静音", true,
                subtitle = "自动略过歌曲开头/结尾的空白段，让过渡真正无缝；未分析过的曲子首次播放可能还不生效",
            ),
            toggle(
                "beat_visualizer", "律动视效", true,
                subtitle = "播放页底部跟随音乐跳动的频谱条；关闭后不再做实时采样，省一点电",
            ),
            toggle(
                "beat_model_enabled", "节拍模型分析", false,
                subtitle = "用 Beat This! 模型提取每首歌的拍点与重拍，智能过渡和律动视效靠它对齐；" +
                    "关闭时只用轻量追踪器与 FFT 兜底，省电、省内存。默认关闭",
            ),
            toggle(
                "mix_with_other_audio", "与其他音源同时播放", true,
                subtitle = "别的应用出声（导航、短视频、游戏）时不停音乐；关闭则按系统默认，对方一出声就暂停",
            ),
            seg("queue_default_behavior", "入队行为", "append", opts("append" to "追加", "next" to "下一首")),
            toggle("auto_skip_unplayable", "自动跳过不可播", false),
            toggle("shuffle_round_no_repeat", "打乱一轮不重复", false,
            unavailable = "打乱由引擎一次洗牌完成，尚未维护「本轮已播」集合"),
        ),
    )

    // ---- 音乐 / 歌词 ----
    // 与上游 LyricsPage.tsx 对齐（AI 自动断句已随 AI 服务移除）。本端歌词层已接入：
    // 首选本地歌词格式、整段时间轴偏移，以及「自动选择最佳歌词 / 匹配优先来源 / 保留音源逐字 / 本地与在线优先级」四项
    // 均已真实生效（本地歌曲可按歌名歌手匹配多平台在线歌词，逐字/翻译/罗马音随 ParsedLyrics 保留）。
    // 上游第 8 项「歌词过滤」是一行打开正则对话框的工具入口，本端没有那个对话框，故不列此项。
    private val lyrics = SettingsPage(
        id = "lyrics", group = "音乐", title = "歌词",
        specs = listOf(
            toggle(
                "auto_use_best_lyric", "自动选择最佳歌词", true,
                subtitle = "本地歌曲跨平台搜索在线歌词并优先采用逐字歌词；关闭时只问优先来源（或第一个可用平台）",
            ),
            select(
                "lyric_match_priority", "歌词匹配优先来源", "netease",
                opts(
                    "netease" to "网易云音乐",
                    "kugou" to "酷狗音乐",
                    "qq" to "QQ 音乐",
                    "navidrome" to "Navidrome",
                    "feiniu" to "飞牛",
                    "lxmusic" to "洛雪音源",
                ),
                subtitle = "多个歌词源都存在匹配歌词时，优先采用该来源的结果",
            ),
            toggle(
                "keep_provider_word_timing", "保留音源逐字时序", true,
                subtitle = "优先采用平台自带的逐字歌词时间轴；关闭后按行时长均匀估算逐字轴",
            ),
            seg(
                "local_lyrics_priority", "本地歌词优先", "local",
                opts("local" to "本地", "online" to "在线"),
                subtitle = "本地歌曲同时有本地歌词与在线匹配歌词时先用哪一份，缺失时再用另一份",
            ),
            slider(
                "global_lyric_timeline_offset_ms", "整段歌词时间轴偏移", 0f, -3000f, 3000f, 100f, unit = "ms",
                subtitle = "把整首歌词整体提前（负数）或延后（正数）；对本地与在线歌词同时生效",
            ),
            select(
                "local_lyric_format_order", "首选本地歌词格式", "lrc",
                opts("lrc" to "LRC", "vtt" to "VTT", "ttml" to "TTML", "qrc" to "QRC", "yrc" to "YRC", "krc" to "KRC"),
                subtitle = "同一首歌存在多个同名歌词文件时，优先用这一种；其余按默认顺序（lrc>vtt>ttml>qrc>yrc>krc）",
            ),
        ),
    )

    // ---- 应用 / 通用 ----
    private val general = SettingsPage(
        id = "general", group = "应用", title = "通用",
        specs = listOf(
            select(
                "app_language", "语言", "system",
                opts("system" to "跟随系统", "zh-CN" to "简体中文", "zh-TW" to "繁體中文", "en" to "English", "in" to "Bahasa", "vi" to "Tiếng Việt"),
                unavailable = "当前只有中文文案，未接多语言资源"),
            toggle("auto_play_on_launch", "启动时自动播放", false),
            toggle("auto_jump_to_visualizer_on_launch", "启动时进入播放页", false),
            toggle("open_player_on_launch", "启动时打开播放器", false),
            seg(
                "ponder_hint_visibility", "思索提示", "unseen",
                opts("always" to "始终", "unseen" to "未读时", "off" to "关闭"),
                subtitle = "控制右侧灯泡上的小圆点：始终显示 / 只在没看过时显示 / 不显示",
            ),
            toggle(
                "ponder_touch_button", "思索触控按钮", true,
                subtitle = "右侧中间那颗灯泡：点一下点亮本页可教的区域",
            ),
            toggle("keep_screen_awake", "保持屏幕常亮", false),
            toggle(
                "lite_link_enabled", "Folia Lite 联动", false,
                subtitle = "允许 Folia Lite 读取播放队列与智能动感特征，并遥控本机播放。" +
                    "需要安装 Folia Lite、且在它那侧也打开同一个开关；两端安装包必须使用同一签名",
            ),
            // 跳转按钮：只在联动开关打开时出现，避免没装 Lite 的人看到一个无效入口。
            action(
                "open_lite_app", "打开 Folia Lite",
                subtitle = "跳到 Lite 的遥控界面。Lite 那边的「打开 Folia」在它自己的设置页里",
                visible = { isOn(it, "lite_link_enabled") },
            ),
        ),
    )

    // ---- 应用 / 快捷操作 ----
    private val interaction = SettingsPage(
        id = "interaction", group = "应用", title = "快捷操作",
        specs = listOf(
            seg("grid_slide_target", "网格滑动目标", "filter", opts("filter" to "筛选", "command-palette" to "命令面板"),
            unavailable = "首页横向滑动用于翻卡，不承接筛选 / 命令面板"),
            toggle("grid_palette_hotkey", "裸按 S 筛选", false,
            unavailable = "裸按 S 是键盘手势，触摸端没有这个入口"),
        ),
    )

    // ---- 应用 / 存储与备份 ----
    private val storage = SettingsPage(
        id = "storage", group = "应用", title = "存储与备份",
        specs = listOf(
            toggle(
                "enable_media_cache", "缓存在线歌曲", true,
                subtitle = "播过的在线歌曲存一份到本地，下次直接读缓存、不再走流量；关掉只是不再新增，已有的仍能播",
            ),
            toggle("prebuild_tracks", "预构建曲目", true,
            unavailable = "曲库在启动时整表扫描，没有可预构建的二级索引"),
            toggle("local_library_auto_scan", "本地曲库自动扫描", false),
        ),
    )

    // ---- 连接 / 集成 ----
    // 这一页的条目不是设置项，是服务器配置表单（服务器地址/用户名/密码 + 测试连接），
    // 由 SettingsScreen 的 "integration" 分支画（对应 sonnet 的 NavidromeRows）。
    private val integration = SettingsPage(
        id = "integration", group = "连接", title = "在线服务器",
        specs = emptyList(),
    )

    // ---- 连接 / 洛雪音源 ----
    // 同样不是设置项：音源是一张可增删的列表（导入 / 启用 / 重试 / 删除），
    // 由 SettingsScreen 的 "lx-sources" 分支画（见 LxSourceSettings）。
    private val lxSources = SettingsPage(
        id = "lx-sources", group = "连接", title = "洛雪音源",
        specs = emptyList(),
    )

    // ---- 高级 / 模组 ----
    private val mods = SettingsPage(
        id = "mods", group = "高级", title = "模组",
        specs = listOf(
            toggle("enable_mod_system", "启用模组系统", true,
            unavailable = "本端没有模组加载器"),
        ),
    )

    // ---- 高级 / 开发者 ----
    private val developer = SettingsPage(
        id = "developer", group = "高级", title = "开发者",
        specs = listOf(
            toggle("perf_diagnostics", "性能诊断", false,
            unavailable = "帧率 / 内存浮层尚未接入（诊断导出与崩溃日志已有）"),
            toggle("enable_run_log", "运行日志", false,
            subtitle = "只记启动、服务、登录、播放换曲和异常这几类关键事件。默认关闭，关闭时不占运行内存；开启后最多保留 800 条，可在下方导出成 txt。"),
        ),
    )

    // ---- 帮助（侧栏脚部固定入口，不是设置分类；specs 为空，界面由 HelpPage 自己画）----
    // `HelpPage.tsx:18-24`：它不进 pages/index 的设置分类，搜索也不列它。
    // 这里放成最后一组的一页，侧栏自然落在底部，导航/返回逻辑不用另写一套。
    private val help = SettingsPage(
        id = "help", group = "帮助", title = "帮助",
        specs = emptyList(),
    )

    val groups: List<String> = listOf("界面", "音乐", "连接", "应用", "高级", "帮助")

    val pages: List<SettingsPage> = listOf(
        appearance, player, home, controlbar, graphics, playback, lyrics, integration, lxSources, general, interaction, storage, mods, developer, help,
    )

    fun pagesOf(group: String): List<SettingsPage> = pages.filter { it.group == group }

    fun page(id: String): SettingsPage? = pages.firstOrNull { it.id == id }

    /** 空 specs 的自定义页面（洛雪音源等）在设置搜索里也要可达：这些关键词命中即返回整页。 */
    val pageSearchKeywords: Map<String, String> = mapOf(
        "integration" to "在线服务器 飞牛 Navidrome 服务器 地址 账号",
        "lx-sources" to "洛雪 音源 自定义 导入 脚本",
        "help" to "帮助 项目主页 版本 更新 日志",
    )
}
