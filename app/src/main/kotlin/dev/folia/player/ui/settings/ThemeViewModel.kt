package dev.folia.player.ui.settings

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import dev.folia.domain.ai.AiConnectionResolver
import dev.folia.domain.ai.AiSettingsKeys
import dev.folia.domain.lyrics.LyricParsers
import dev.folia.domain.lyrics.ParsedLyrics
import dev.folia.domain.model.AlbumPalette
import dev.folia.domain.model.BuiltinThemeGenerator
import dev.folia.domain.model.builtinDualTheme
import dev.folia.domain.model.AnimationIntensity
import dev.folia.domain.model.DualTheme
import dev.folia.domain.model.ThemeLimits
import dev.folia.domain.model.ThemeMode
import dev.folia.domain.model.ThemeSanitizer
import dev.folia.domain.model.ThemeSource
import dev.folia.domain.model.ThemeSpec
import dev.folia.domain.repository.AiErrorKind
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
import kotlinx.coroutines.sync.withLock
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

/**
 * 主题的唯一持有者：读偏好、写偏好、驱动「按歌曲自动切换 / 自动生成」与 AI 主题生成。
 *
 * 数据来源：
 *  - [ThemeRepository]：明暗模式、自定义双主题、最近 AI 双主题、当前生效来源；
 *  - [SettingsRepository]：`auto_switch_song_theme` / `auto_generate_song_theme` /
 *    `theme_generation_source` / `prefer_custom_theme` / `theme_preset` 与 AI 连接；
 *  - [AiServiceRepository]：AI 主题生成；
 *  - [ThemeSongTextSource]：当前歌曲歌词文本；
 *  - [CoverLoader] + [AlbumPalette]：封面取色与无密钥/AI 失败时的回退。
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

    /** 本会话内按歌曲缓存生成的双主题（切回同一首直接用，不重复花钱）。 */
    private val songThemeCache = LinkedHashMap<String, DualTheme>()

    /** 本会话已自动尝试过生成的歌曲：失败也不反复打 AI（对应上游 attemptedSongKeysRef）。 */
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
        }

        // 1) 当前曲目封面主色：供推荐色与封面回退使用。
        viewModelScope.launch {
            currentTrack.collect { track ->
                _coverColors.value = extractCoverColors(track?.albumId ?: -1L)
            }
        }

        // 2) 自动切换 / 自动生成：曲目变化或相关设置变化时重新评估。
        viewModelScope.launch {
            combine(
                currentTrack,
                settings.values,
                customTheme,
                aiTheme,
                activeSource,
            ) { track, values, custom, ai, source ->
                AutoKey(
                    trackId = track?.id ?: track?.uri,
                    track = track,
                    autoSwitch = values["auto_switch_song_theme"] == "true",
                    autoGenerate = values["auto_generate_song_theme"] == "true",
                    source = values["theme_generation_source"] ?: "ai",
                    customPreferred = values["prefer_custom_theme"] == "true",
                    hasCustom = custom != null,
                    hasAi = ai != null,
                    active = source,
                )
            }
                .distinctUntilChanged { old, new ->
                    old.autoKey() == new.autoKey()
                }
                .collect { state -> handleAuto(state) }
        }
    }

    private data class AutoKey(
        val trackId: String?,
        val track: dev.folia.domain.model.Track?,
        val autoSwitch: Boolean,
        val autoGenerate: Boolean,
        val source: String,
        val customPreferred: Boolean,
        val hasCustom: Boolean,
        val hasAi: Boolean,
        val active: ThemeSource,
    ) {
        fun autoKey(): String =
            listOf(trackId, autoSwitch, autoGenerate, source, customPreferred, hasCustom, hasAi, active).joinToString("|")
    }

    private suspend fun handleAuto(state: AutoKey) {
        val key = state.autoKey()
        if (key == lastAutoKey) return
        lastAutoKey = key

        if (state.customPreferred && state.hasCustom) {
            if (state.active != ThemeSource.CUSTOM) repo.setActiveSource(ThemeSource.CUSTOM)
            return
        }
        if (!state.autoSwitch) return
        val track = state.track ?: return

        // 本会话已有该曲的生成结果：直接应用。
        val cached = songThemeCache[track.id]
        if (cached != null) {
            if (state.active != ThemeSource.AI || !state.hasAi) {
                applyDual(cached, track.id)
            }
            return
        }
        if (!state.autoGenerate) return
        // 每首歌只自动试一次，失败也不反复请求；上游还带 650ms 防抖，避免快速切歌时打多个请求。
        if (!attemptedSongKeys.add(track.id)) return
        delay(650)
        if (currentTrack.value?.id != track.id) return
        generateForTrack(track, sourceSetting = state.source, manual = false)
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

    /** 主题乐园「AI」目标保存并应用（同时写入当前曲目的会话缓存）。 */
    fun saveAiTheme(dualTheme: DualTheme) {
        val sanitized = ThemeSanitizer.sanitizeDualTheme(dualTheme)
        viewModelScope.launch {
            // 显式保存 AI 主题是用户动作：即使勾了优先自定义，也切到 AI 显示刚保存的这份。
            applyDual(sanitized, currentTrack.value?.id, respectCustomPreference = false)
            _generation.value = ThemeGenerationState(
                message = "已更新 AI 主题「${sanitized.light.name} / ${sanitized.dark.name}」",
            )
        }
    }

    /** 清空 AI 主题并回到内置默认主题。 */
    fun resetTheme() {
        viewModelScope.launch {
            repo.setAiTheme(null)
            repo.setActiveSource(ThemeSource.DEFAULT)
            songThemeCache.clear()
            attemptedSongKeys.clear()
            lastAutoKey = null
            _generation.value = ThemeGenerationState(message = "已恢复默认主题")
        }
    }

    /** 手动为当前歌曲生成 AI 主题（外观页 / 主题乐园 AI 面板调用）。 */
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
                    isPureMusic = song?.isPureMusic ?: false,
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

    /** 供主题乐园「AI 生成」按钮：基于草稿/当前曲目手动生成一次（不改已保存主题，只回传草稿）。 */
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
                _generation.value = ThemeGenerationState(generating = true, message = "正在生成 AI 主题…")
                val result = generateDual(track, sourceSetting = "ai", allowFallback = false)
                result.fold(
                    onSuccess = { dual ->
                        _generation.value = ThemeGenerationState(message = "已生成主题草稿")
                        onResult(Result.success(dual))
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
        if (!generationMutex.tryLock()) return
        try {
            _generation.value = ThemeGenerationState(generating = true, message = "正在生成歌曲主题…")
            val result = generateDual(track, sourceSetting, allowFallback = true)
            result.fold(
                onSuccess = { dual ->
                    songThemeCache[track.id] = dual
                    applyDual(dual, track.id)
                    _generation.value = ThemeGenerationState(message = "已应用主题「${dual.light.name} / ${dual.dark.name}」")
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

    private suspend fun applyDual(
        dual: DualTheme,
        songKey: String?,
        respectCustomPreference: Boolean = true,
    ) {
        repo.setAiTheme(dual)
        val customPreferred = respectCustomPreference &&
            runCatching { settings.values.first()["prefer_custom_theme"] == "true" }.getOrDefault(false)
        if (!customPreferred) repo.setActiveSource(ThemeSource.AI)
        if (songKey != null) songThemeCache[songKey] = dual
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
    ): Result<DualTheme> {
        val values = settings.values.first()
        if (sourceSetting == "cover") {
            return Result.success(buildCoverDualTheme(track.albumId))
        }
        val config = AiConnectionResolver.resolve(values)
        if (!config.hasKey) {
            if (!allowFallback) return Result.failure(IllegalStateException("尚未配置 AI 服务：请在设置 → 连接 → AI 服务填写 API 密钥"))
            return Result.success(buildCoverDualTheme(track.albumId))
                .also { _generation.value = ThemeGenerationState(message = "未配置 AI 密钥，已改用封面取色") }
        }
        if (config.adapterId == "custom" && config.apiUrl.isBlank()) {
            if (!allowFallback) return Result.failure(IllegalStateException("自定义 AI 服务需要填写接口地址"))
            return Result.success(buildCoverDualTheme(track.albumId))
        }

        val song = runCatching { songText.load(track) }.getOrNull()
        val sourceText = song?.text?.takeIf { it.isNotBlank() } ?: track.title
        val isPureMusic = song?.isPureMusic ?: sourceText.isBlank()
        val title = track.title.ifBlank { song?.title.orEmpty() }

        return when (
            val outcome = aiService.generateTheme(
                config = config,
                sourceText = sourceText,
                isPureMusic = isPureMusic,
                songTitle = title.takeIf { it.isNotBlank() },
            )
        ) {
            is AiThemeOutcome.Success -> Result.success(outcome.dualTheme)
            is AiThemeOutcome.Failure -> {
                if (allowFallback && outcome.kind == AiErrorKind.CONFIG) {
                    Result.success(buildCoverDualTheme(track.albumId))
                } else {
                    Result.failure(IllegalStateException(outcome.message))
                }
            }
        }
    }

    private suspend fun extractCoverColors(albumId: Long): List<String> {
        if (albumId < 0) return emptyList()
        return runCatching {
            val bitmap = coverLoader.load(albumId, 64) ?: return emptyList()
            val pixels = IntArray(bitmap.width * bitmap.height)
            bitmap.getPixels(pixels, 0, bitmap.width, 0, 0, bitmap.width, bitmap.height)
            val dark = runCatching { repo.mode.first() == ThemeMode.DARK }.getOrDefault(false)
            AlbumPalette.extractMany(pixels, darkTheme = dark, count = 4)
        }.getOrDefault(emptyList())
    }

    private suspend fun extractCoverPalette(albumId: Long, count: Int): List<String> {
        if (albumId < 0) return emptyList()
        return runCatching {
            val bitmap = coverLoader.load(albumId, 64) ?: return emptyList()
            val pixels = IntArray(bitmap.width * bitmap.height)
            bitmap.getPixels(pixels, 0, bitmap.width, 0, 0, bitmap.width, bitmap.height)
            AlbumPalette.extractMany(pixels, darkTheme = false, count = count)
        }.getOrDefault(emptyList())
    }

    private companion object {
        const val PREVIEW_MAX_LINES = 24
        const val PREVIEW_LINE_MS = 3200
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
