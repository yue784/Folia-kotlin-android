package dev.folia.player.ui.settings

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import dev.folia.domain.ai.AiConnectionResolver
import dev.folia.domain.lyrics.LyricParsers
import dev.folia.domain.lyrics.ParsedLyrics
import dev.folia.domain.model.AlbumPalette
import dev.folia.domain.model.BuiltinThemeGenerator
import dev.folia.domain.model.DualTheme
import dev.folia.domain.model.ThemeMode
import dev.folia.domain.model.ThemeSanitizer
import dev.folia.domain.model.ThemeSource
import dev.folia.domain.model.builtinDualTheme
import dev.folia.domain.repository.AiServiceRepository
import dev.folia.domain.repository.AiThemeOutcome
import dev.folia.domain.repository.PlayerController
import dev.folia.domain.repository.SettingsRepository
import dev.folia.domain.repository.ThemeRepository
import dev.folia.domain.repository.ThemeSongTextSource
import dev.folia.player.integration.CoverLoader
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import javax.inject.Inject

/** 主题偏好的初始快照：等仓库首次读盘完成后再给出，供主题乐园对齐当前明暗 / 目标。 */
data class ThemeSnapshot(
    val mode: ThemeMode,
    val customTheme: DualTheme?,
    val aiTheme: DualTheme?,
    val activeSource: ThemeSource,
)

/** 主题生成状态（主题乐园 / 外观页展示进度与错误）。 */
data class ThemeGenerationState(
    val generating: Boolean = false,
    val message: String? = null,
    val error: String? = null,
)

/** 一次主题生成的主题来源，决定状态提示与是否需要说明回退。 */
private enum class ThemeOrigin {
    AI,
    COVER,
    COVER_FALLBACK,
}

private data class GeneratedTheme(
    val theme: DualTheme,
    val origin: ThemeOrigin,
)

/**
 * 主题的唯一持有者：读偏好、写偏好、驱动「按歌曲自动切换 / 自动生成」与 AI 主题生成。
 *
 * 数据来源：
 *  - [ThemeRepository]：明暗模式、自定义双主题、最近 AI 双主题、当前生效来源、按歌曲缓存的主题；
 *  - [SettingsRepository]：`auto_switch_song_theme` / `auto_generate_song_theme` /
 *    `theme_generation_source` / `prefer_custom_theme` / `theme_preset` 与 AI 连接；
 *  - [AiServiceRepository]：AI 主题生成；
 *  - [ThemeSongTextSource]：当前歌曲歌词文本；
 *  - [CoverLoader] + [AlbumPalette]：封面取色与无密钥时的回退。
 *
 * 自动流程只在「歌曲 / 相关设置 / 自定义主题是否存在」变化时触发（对应上游
 * `useSongThemeAutoGeneration` 的依赖），不监听 `activeSource` / `aiTheme`：用户显式切换来源、
 * 保存或重置主题后不会被自动逻辑立刻改回去。按歌曲缓存的键用稳定 ID，重启后仍可恢复。
 */
@HiltViewModel
class ThemeViewModel @Inject constructor(
    private val repo: ThemeRepository,
    private val player: PlayerController,
    private val coverLoader: CoverLoader,
    private val settings: SettingsRepository,
    private val aiService: AiServiceRepository,
    private val songText: ThemeSongTextSource,
) : ViewModel() {

    val mode: StateFlow<ThemeMode> = repo.mode.stateIn(
        viewModelScope,
        SharingStarted.WhileSubscribed(5000),
        ThemeMode.SYSTEM,
    )

    val customTheme: StateFlow<DualTheme?> = repo.customTheme.stateIn(
        viewModelScope,
        SharingStarted.WhileSubscribed(5000),
        null,
    )

    val aiTheme: StateFlow<DualTheme?> = repo.aiTheme.stateIn(
        viewModelScope,
        SharingStarted.WhileSubscribed(5000),
        null,
    )

    val activeSource: StateFlow<ThemeSource> = repo.activeSource.stateIn(
        viewModelScope,
        SharingStarted.WhileSubscribed(5000),
        ThemeSource.DEFAULT,
    )

    /**
     * 首次读盘后的主题快照；null = DataStore 还没读完。
     * 主题乐园用它决定默认编辑面（明暗）与默认目标（AI / 自定义），避免先落到错误默认值。
     */
    val snapshot: StateFlow<ThemeSnapshot?> = combine(
        repo.mode,
        repo.customTheme,
        repo.aiTheme,
        repo.activeSource,
    ) { mode, custom, ai, source ->
        ThemeSnapshot(mode = mode, customTheme = custom, aiTheme = ai, activeSource = source)
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), null)

    /** 全部偏好键：主题乐园预览要复用播放页的歌词样式与调音参数。 */
    val settingsValues: StateFlow<Map<String, String>> = settings.values.stateIn(
        viewModelScope,
        SharingStarted.WhileSubscribed(5000),
        emptyMap(),
    )

    /** 当前生效的双主题；null = 用内置的午夜/日光主题。 */
    val overrideDualTheme: StateFlow<DualTheme?> = combine(
        activeSource,
        customTheme,
        aiTheme,
    ) { source, custom, ai ->
        when (source) {
            ThemeSource.CUSTOM -> custom
            ThemeSource.AI -> ai
            ThemeSource.DEFAULT -> null
        }
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), null)

    val currentTrack = player.snapshot
        .map { it.currentTrack }
        .distinctUntilChanged()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), null)

    /** 当前歌曲封面取出的主色（主题乐园推荐色、封面回退用）；null = 还没取到。 */
    private val _coverColors = MutableStateFlow<List<String>>(emptyList())
    val coverColors: StateFlow<List<String>> = _coverColors.asStateFlow()

    private val _generation = MutableStateFlow(ThemeGenerationState())
    val generation: StateFlow<ThemeGenerationState> = _generation.asStateFlow()

    /** 本会话已自动尝试过生成的歌曲（稳定 ID）：失败也不反复打 AI（对应上游 attemptedSongKeysRef）。 */
    private val attemptedSongKeys = HashSet<String>()

    /** 保证同一时刻只有一次生成在跑；连续切歌不会并发打多个 AI 请求。 */
    private val generationMutex = Mutex()

    /** 最近一次自动流程处理过的 (歌曲, 开关快照)，避免同一状态重复触发。 */
    private var lastAutoKey: String? = null

    init {
        // 0) 上游的「自定义主题」始终有一份默认值（内置亮/暗主题包装），首次启动就写入，
        //    这样主题来源里的「自定义」始终可选，主题乐园也总有可编辑的基线。
        viewModelScope.launch {
            val existing = runCatching { repo.customTheme.first() }.getOrNull()
            if (existing == null) {
                runCatching {
                    repo.setCustomTheme(ThemeSanitizer.sanitizeDualTheme(builtinDualTheme("Custom")))
                }
            }
            // 启动时若偏好是「优先自定义主题」，生效来源应是自定义（上游 resolveControllerTheme
            // 用 customPreferred 覆盖 bgMode）。放在默认自定义主题写入之后，避免读到 null 提前返回。
            // 之后用户显式切换来源不会被自动逻辑改回。
            val values = runCatching { settings.values.first() }.getOrNull() ?: return@launch
            if (values["prefer_custom_theme"] != "true") return@launch
            val custom = runCatching { repo.customTheme.first() }.getOrNull() ?: return@launch
            repo.setActiveSource(ThemeSource.CUSTOM)
        }

        // 1) 当前曲目封面主色：供推荐色与封面回退使用。
        viewModelScope.launch {
            currentTrack.collect { track ->
                _coverColors.value = extractCoverColors(track?.albumId ?: -1L)
            }
        }

        // 2) 自动切换 / 自动生成：曲目、相关设置或自定义主题是否存在变化时重新评估。
        //    不把 activeSource / aiTheme 放进 combine：显式保存、重置、切换来源不应触发自动流程。
        viewModelScope.launch {
            combine(
                currentTrack,
                settings.values,
                customTheme,
            ) { track, values, custom ->
                AutoKey(
                    track = track,
                    // 上游缺省即开启（只有显式写 false 才关）；自动生成仍缺省关闭。
                    autoSwitch = values["auto_switch_song_theme"] != "false",
                    // 换歌自动生成默认开启（显式写 false 才关）；关掉后只恢复缓存主题，不调 AI。
                    autoGenerate = values["auto_generate_song_theme"] != "false",
                    source = values["theme_generation_source"] ?: "ai",
                    customPreferred = values["prefer_custom_theme"] == "true",
                    hasCustom = custom != null,
                )
            }
                .distinctUntilChanged { old, new -> old.autoKey() == new.autoKey() }
                .collect { state -> handleAuto(state) }
        }
    }

    private data class AutoKey(
        val track: dev.folia.domain.model.Track?,
        val autoSwitch: Boolean,
        val autoGenerate: Boolean,
        val source: String,
        val customPreferred: Boolean,
        val hasCustom: Boolean,
    ) {
        val songKey: String? get() = track?.stableId

        fun autoKey(): String =
            listOf(songKey, autoSwitch, autoGenerate, source, customPreferred, hasCustom).joinToString("|")
    }

    private suspend fun handleAuto(state: AutoKey) {
        val key = state.autoKey()
        if (key == lastAutoKey) return
        lastAutoKey = key

        // 「优先自定义主题」开启时不做自动切换；生效来源由设置开关和启动流程负责。
        // 不看 hasCustom：自定义主题是启动时必然补上的默认值，避免它尚未读到时抢跑自动流程。
        if (state.customPreferred) return
        if (!state.autoSwitch) return
        val track = state.track ?: return
        val songKey = track.stableId

        // 这首歌唱过 / 生成过的主题（持久化）在换歌时恢复。命中就无条件应用，不能因为当前
        // 已经是某个 AI 主题就跳过，否则 A→B→A 会继续显示 B 的主题。
        val cached = runCatching { repo.songTheme(songKey) }.getOrNull()
        if (cached != null) {
            if (activeSource.value != ThemeSource.AI || aiTheme.value != cached) {
                applyDual(cached, respectCustomPreference = false)
                _generation.value = ThemeGenerationState(message = "已应用该歌曲的主题「${cached.light.name} / ${cached.dark.name}」")
            }
            return
        }
        if (!state.autoGenerate) return
        if (attemptedSongKeys.contains(songKey)) return

        // 防抖：快速切歌时不发请求；被取消的尝试不占用「已试过」。
        delay(AUTO_GENERATE_DELAY_MS)
        if (currentTrack.value?.stableId != songKey) return
        val values = runCatching { settings.values.first() }.getOrNull() ?: return
        if (values["auto_switch_song_theme"] == "false") return
        if (values["auto_generate_song_theme"] == "false") return
        if (values["prefer_custom_theme"] == "true") return
        generateForTrack(track, sourceSetting = values["theme_generation_source"] ?: "ai", manual = false)
    }

    // ---- 外部动作 ----

    fun setMode(mode: ThemeMode) = viewModelScope.launch { repo.setMode(mode) }

    /** 选择主题来源：缺少对应主题时忽略（不画假控件）。 */
    fun selectSource(source: ThemeSource) {
        viewModelScope.launch {
            when (source) {
                ThemeSource.DEFAULT -> repo.setActiveSource(ThemeSource.DEFAULT)
                ThemeSource.AI -> if (aiTheme.value != null) repo.setActiveSource(ThemeSource.AI)
                ThemeSource.CUSTOM -> if (customTheme.value != null) repo.setActiveSource(ThemeSource.CUSTOM)
            }
        }
    }

    /** 主题乐园「自定义」目标保存并应用。 */
    fun saveCustomTheme(dualTheme: DualTheme) {
        val sanitized = ThemeSanitizer.sanitizeDualTheme(dualTheme)
        viewModelScope.launch {
            repo.setCustomTheme(sanitized)
            repo.setActiveSource(ThemeSource.CUSTOM)
            _generation.value = ThemeGenerationState(
                message = "已保存自定义主题「${sanitized.light.name} / ${sanitized.dark.name}」",
            )
        }
    }

    /** 主题乐园「AI」目标保存并应用（同时写入当前曲目的按曲缓存）。 */
    fun saveAiTheme(dualTheme: DualTheme) {
        val sanitized = ThemeSanitizer.sanitizeDualTheme(dualTheme)
        viewModelScope.launch {
            currentTrack.value?.stableId?.let { songKey ->
                runCatching { repo.setSongTheme(songKey, sanitized) }
            }
            // 显式保存 AI 主题是用户动作：即使勾了优先自定义，也切到 AI 显示刚保存的这份。
            applyDual(sanitized, respectCustomPreference = false)
            _generation.value = ThemeGenerationState(
                message = "已更新 AI 主题「${sanitized.light.name} / ${sanitized.dark.name}」",
            )
        }
    }

    /** 清空 AI 主题并回到内置默认主题（不清按曲缓存 / 已尝试记录，对应上游 reset）。 */
    fun resetTheme() {
        viewModelScope.launch {
            repo.setAiTheme(null)
            repo.setActiveSource(ThemeSource.DEFAULT)
            _generation.value = ThemeGenerationState(message = "已恢复默认主题")
        }
    }

    /** 手动为当前歌曲生成 AI 主题（外观页调用）。 */
    fun generateCurrentSongTheme() {
        val track = currentTrack.value ?: run {
            _generation.value = ThemeGenerationState(error = "当前没有正在播放的歌曲")
            return
        }
        viewModelScope.launch {
            val values = runCatching { settings.values.first() }.getOrNull()
            val sourceSetting = values?.get("theme_generation_source") ?: "ai"
            generateForTrack(track, sourceSetting = sourceSetting, manual = true)
        }
    }

    fun clearGenerationMessage() {
        _generation.value = ThemeGenerationState()
    }

    /** 为主题乐园「复制提示词」准备当前歌曲的完整提示词（歌词 / 标题异步加载）。 */
    fun requestManualPromptForCurrentSong(onReady: (String) -> Unit) {
        val track = currentTrack.value ?: run {
            _generation.value = ThemeGenerationState(error = "当前没有正在播放的歌曲")
            return
        }
        viewModelScope.launch {
            val song = runCatching { songText.load(track) }.getOrNull()
            val text = song?.text?.takeIf { it.isNotBlank() } ?: track.title
            val title = track.title.ifBlank { song?.title.orEmpty() }
            onReady(
                dev.folia.domain.ai.ThemeAiPrompt.buildManualPrompt(
                    sourceText = text,
                    isPureMusic = song?.isPureMusic ?: true,
                    songTitle = title.takeIf { it.isNotBlank() },
                ),
            )
        }
    }

    /**
     * 加载当前歌曲的歌词文本，并铺成带时间轴的 [ParsedLyrics] 给主题乐园实时预览用。
     * 没有在播歌曲 / 取不到歌词时返回 null。
     */
    suspend fun loadCurrentSongPreviewLyrics(): ParsedLyrics? {
        val track = currentTrack.value ?: return null
        val song = runCatching { songText.load(track) }.getOrNull() ?: return null
        val lines = song.text.split('\n')
            .map { it.trim() }
            .filter { it.isNotEmpty() }
            .take(PREVIEW_MAX_LINES)
        if (lines.isEmpty()) return null
        val lrc = buildString {
            lines.forEachIndexed { index, line ->
                append(String.format(java.util.Locale.US, "[%02d:%02d.%02d]%s\n", (index * PREVIEW_LINE_MS) / 60000, (index * PREVIEW_LINE_MS % 60000) / 1000, (index * PREVIEW_LINE_MS % 1000) / 10, line))
            }
        }
        return runCatching { LyricParsers.parseLrc(lrc) }.getOrNull()
    }

    /** 供主题乐园「AI 生成」按钮：基于当前曲目手动生成一次（不改已保存主题，只回传草稿）。 */
    fun generateDraftFromCurrentSong(onResult: (Result<DualTheme>) -> Unit) {
        val track = currentTrack.value ?: run {
            onResult(Result.failure(IllegalStateException("当前没有正在播放的歌曲")))
            return
        }
        viewModelScope.launch {
            if (!generationMutex.tryLock()) {
                onResult(Result.failure(IllegalStateException("正在生成中，请稍候")))
                return@launch
            }
            try {
                val sourceSetting = runCatching { settings.values.first()["theme_generation_source"] }
                    .getOrNull() ?: "ai"
                _generation.value = ThemeGenerationState(generating = true, message = "正在生成主题草稿…")
                val result = generateDual(track, sourceSetting = sourceSetting, allowFallback = false)
                result.fold(
                    onSuccess = { generated ->
                        _generation.value = ThemeGenerationState(message = "已生成主题草稿")
                        onResult(Result.success(generated.theme))
                    },
                    onFailure = { error ->
                        _generation.value = ThemeGenerationState(error = error.message ?: "生成主题失败")
                        onResult(Result.failure(error))
                    },
                )
            } finally {
                generationMutex.unlock()
            }
        }
    }

    // ---- 内部：生成与回退 ----

    private suspend fun generateForTrack(
        track: dev.folia.domain.model.Track,
        sourceSetting: String,
        manual: Boolean,
    ) {
        val songKey = track.stableId
        if (manual) {
            if (!generationMutex.tryLock()) {
                _generation.value = ThemeGenerationState(error = "正在生成主题，请稍候")
                return
            }
        } else {
            // 自动生成排队等锁：前一首歌的请求还在跑时，不能把新歌的自动生成直接丢掉。
            generationMutex.lock()
        }
        try {
            if (!manual) {
                // 等锁期间歌曲/开关可能已经变了：只给仍然当前且仍要自动生成的歌发请求。
                if (currentTrack.value?.stableId != songKey) return
                if (!autoGenerationStillEnabled()) return
                if (!attemptedSongKeys.add(songKey)) return
            }
            _generation.value = ThemeGenerationState(generating = true, message = "正在生成歌曲主题…")
            val result = generateDual(track, sourceSetting, allowFallback = true)
            result.fold(
                onSuccess = { generated ->
                    // 无论当前是否还停在这首歌，生成结果都按原曲缓存，避免花钱后丢失。
                    runCatching { repo.setSongTheme(songKey, generated.theme) }
                    val stillCurrent = currentTrack.value?.stableId == songKey
                    val stillWanted = manual || autoGenerationStillEnabled()
                    if (stillCurrent && stillWanted) {
                        val applied = applyDual(generated.theme, respectCustomPreference = true)
                        _generation.value = ThemeGenerationState(
                            message = statusMessage(generated, applied),
                        )
                    } else if (!stillCurrent) {
                        _generation.value = ThemeGenerationState(
                            message = "已为「${track.title}」生成主题，切回该曲时自动应用",
                        )
                    } else {
                        _generation.value = ThemeGenerationState(message = "已生成主题，但自动生成已关闭，未应用")
                    }
                },
                onFailure = { error ->
                    _generation.value = ThemeGenerationState(error = error.message ?: "生成主题失败")
                },
            )
        } catch (error: CancellationException) {
            throw error
        } finally {
            generationMutex.unlock()
        }
    }

    private suspend fun autoGenerationStillEnabled(): Boolean = runCatching {
        val values = settings.values.first()
        values["auto_switch_song_theme"] != "false" &&
            values["auto_generate_song_theme"] != "false" &&
            values["prefer_custom_theme"] != "true"
    }.getOrDefault(false)

    /**
     * 写入最近 AI 主题；[respectCustomPreference] 为 true 且用户开启了「优先自定义主题」时不切
     * 来源（只更新 AI 主题备用）。返回是否真的切换了生效来源。
     */
    private suspend fun applyDual(
        dual: DualTheme,
        respectCustomPreference: Boolean = true,
    ): Boolean {
        repo.setAiTheme(dual)
        val customPreferred = respectCustomPreference &&
            runCatching { settings.values.first()["prefer_custom_theme"] == "true" }.getOrDefault(false) &&
            runCatching { repo.customTheme.first() != null }.getOrDefault(false)
        if (!customPreferred) repo.setActiveSource(ThemeSource.AI)
        return !customPreferred
    }

    private fun statusMessage(generated: GeneratedTheme, applied: Boolean): String {
        val name = "「${generated.theme.light.name} / ${generated.theme.dark.name}」"
        val base = when (generated.origin) {
            ThemeOrigin.AI -> if (applied) "已应用主题$name" else "已更新 AI 主题$name（当前优先显示自定义主题）"
            ThemeOrigin.COVER -> if (applied) "已应用封面取色主题$name" else "已更新封面取色主题$name（当前优先显示自定义主题）"
            ThemeOrigin.COVER_FALLBACK -> if (applied) {
                "未配置 AI 密钥，已改用封面取色主题$name"
            } else {
                "未配置 AI 密钥，已生成封面取色主题$name（当前优先显示自定义主题）"
            }
        }
        return base
    }

    /** 主题乐园打开时的种子主题（对应上游 getThemeParkSeedTheme）。 */
    fun themeParkSeedTheme(): DualTheme {
        val custom = customTheme.value
        if (activeSource.value == ThemeSource.CUSTOM && custom != null) return custom
        aiTheme.value?.let { return it }
        return builtinDualTheme("Custom")
    }

    /** 自定义目标重置时回到的四色基线（上游 `BASE_DUAL_THEME`）。 */
    fun defaultCustomTheme(): DualTheme = builtinDualTheme("Custom")

    /** 供主题乐园预览加载当前歌曲封面（与播放页共用 CoverLoader）。 */
    suspend fun loadCoverBitmap(albumId: Long, size: Int): android.graphics.Bitmap? {
        if (albumId < 0) return null
        return runCatching { coverLoader.load(albumId, size) }.getOrNull()
    }

    private suspend fun generateDual(
        track: dev.folia.domain.model.Track,
        sourceSetting: String,
        allowFallback: Boolean,
    ): Result<GeneratedTheme> {
        val values = settings.values.first()
        if (sourceSetting == "cover") {
            return Result.success(GeneratedTheme(buildCoverDualTheme(track.albumId), ThemeOrigin.COVER))
        }
        val config = AiConnectionResolver.resolve(values)
        if (!config.hasKey) {
            if (!allowFallback) {
                return Result.failure(IllegalStateException("尚未配置 AI 服务：请在设置 → 连接 → AI 服务填写 API 密钥"))
            }
            return Result.success(GeneratedTheme(buildCoverDualTheme(track.albumId), ThemeOrigin.COVER_FALLBACK))
        }
        if (config.adapterId == "custom" && config.apiUrl.isBlank()) {
            return Result.failure(IllegalStateException("自定义 AI 服务需要填写接口地址"))
        }

        val song = runCatching { songText.load(track) }.getOrNull()
        val sourceText = song?.text?.takeIf { it.isNotBlank() } ?: track.title
        // 读不到歌词文本时只有标题可用：按纯音乐标题处理，别把歌名当歌词发给模型。
        val isPureMusic = song?.isPureMusic ?: true
        val title = track.title.ifBlank { song?.title.orEmpty() }

        return when (
            val outcome = aiService.generateTheme(
                config = config,
                sourceText = sourceText,
                isPureMusic = isPureMusic,
                songTitle = title.takeIf { it.isNotBlank() },
            )
        ) {
            is AiThemeOutcome.Success -> Result.success(GeneratedTheme(outcome.dualTheme, ThemeOrigin.AI))
            is AiThemeOutcome.Failure -> Result.failure(IllegalStateException(outcome.message))
        }
    }

    private suspend fun extractCoverColors(albumId: Long): List<String> {
        if (albumId < 0) return emptyList()
        return runCatching {
            val bitmap = coverLoader.load(albumId, 64) ?: return emptyList()
            val pixels = IntArray(bitmap.width * bitmap.height)
            bitmap.getPixels(pixels, 0, bitmap.width, 0, 0, bitmap.width, bitmap.height)
            // 推荐色用封面的真实身份色（上游 extractColors）：保留灰阶、不做对比度校正。
            AlbumPalette.extractThemeColors(pixels, count = 4)
        }.getOrDefault(emptyList())
    }

    private suspend fun extractCoverPalette(albumId: Long, count: Int): List<String> {
        if (albumId < 0) return emptyList()
        return runCatching {
            val bitmap = coverLoader.load(albumId, 64) ?: return emptyList()
            val pixels = IntArray(bitmap.width * bitmap.height)
            bitmap.getPixels(pixels, 0, bitmap.width, 0, 0, bitmap.width, bitmap.height)
            // 生成内置双主题用封面的原始身份色（与上游 extractColors(coverUrl, 5) 一致）。
            AlbumPalette.extractThemeColors(pixels, count = count)
        }.getOrDefault(emptyList())
    }

    private companion object {
        const val PREVIEW_MAX_LINES = 24
        const val PREVIEW_LINE_MS = 3200
        const val AUTO_GENERATE_DELAY_MS = 650L
    }

    /**
     * 封面取色的双主题：移植上游 `buildBuiltinDualTheme({ coverColors })`，从封面提取 5 个
     * 代表色推导主导色相、和谐强调色与亮暗底色；没有封面颜色时也会按随机色相生成一份
     * 有主题感的双主题，而不是硬编码的米白 / 纯黑。
     */
    private suspend fun buildCoverDualTheme(albumId: Long): DualTheme {
        val colors = extractCoverPalette(albumId, 5)
        return ThemeSanitizer.sanitizeDualTheme(BuiltinThemeGenerator.generate(colors))
    }
}
