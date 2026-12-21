package dev.folia.player.ui.settings

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import dev.folia.domain.lyrics.LyricParsers
import dev.folia.domain.lyrics.ParsedLyrics
import dev.folia.domain.model.AlbumPalette
import dev.folia.domain.model.BuiltinThemeGenerator
import dev.folia.domain.model.DualTheme
import dev.folia.domain.model.ThemeMode
import dev.folia.domain.model.ThemeSanitizer
import dev.folia.domain.model.ThemeSource
import dev.folia.domain.model.builtinDualTheme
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
    val generatedTheme: DualTheme?,
    val activeSource: ThemeSource,
)

/** 主题生成状态（主题乐园 / 外观页展示进度与错误）。 */
data class ThemeGenerationState(
    val generating: Boolean = false,
    val message: String? = null,
    val error: String? = null,
)

/**
 * 主题的唯一持有者：读偏好、写偏好、驱动「按歌曲自动切换 / 自动生成」与封面取色主题生成。
 *
 * 按歌曲生成的主题只来自封面取色（[BuiltinThemeGenerator]）；主题乐园仍可
 * 手动编辑双主题、词色与图标。自动流程只在「歌曲 / 相关设置 / 自定义主题是否存在」变化时
 * 触发，不监听 activeSource / generatedTheme：显式保存、重置、切换来源后不会被自动逻辑改回去。
 */
@HiltViewModel
class ThemeViewModel @Inject constructor(
    private val repo: ThemeRepository,
    private val player: PlayerController,
    private val coverLoader: CoverLoader,
    private val settings: SettingsRepository,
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

    val generatedTheme: StateFlow<DualTheme?> = repo.generatedTheme.stateIn(
        viewModelScope,
        SharingStarted.WhileSubscribed(5000),
        null,
    )

    val activeSource: StateFlow<ThemeSource> = repo.activeSource.stateIn(
        viewModelScope,
        SharingStarted.WhileSubscribed(5000),
        ThemeSource.DEFAULT,
    )

    /** 首次读盘后的主题快照；null = DataStore 还没读完。 */
    val snapshot: StateFlow<ThemeSnapshot?> = combine(
        repo.mode,
        repo.customTheme,
        repo.generatedTheme,
        repo.activeSource,
    ) { mode, custom, generated, source ->
        ThemeSnapshot(mode = mode, customTheme = custom, generatedTheme = generated, activeSource = source)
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
        generatedTheme,
    ) { source, custom, generated ->
        when (source) {
            ThemeSource.CUSTOM -> custom
            ThemeSource.SONG -> generated
            ThemeSource.DEFAULT -> null
        }
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), null)

    val currentTrack = player.snapshot
        .map { it.currentTrack }
        .distinctUntilChanged()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), null)

    /** 当前歌曲封面取出的主色（主题乐园推荐色用）；null = 还没取到。 */
    private val _coverColors = MutableStateFlow<List<String>>(emptyList())
    val coverColors: StateFlow<List<String>> = _coverColors.asStateFlow()

    private val _generation = MutableStateFlow(ThemeGenerationState())
    val generation: StateFlow<ThemeGenerationState> = _generation.asStateFlow()

    /** 本会话已自动尝试过生成的歌曲（稳定 ID）：失败也不在同会话反复重试。 */
    private val attemptedSongKeys = HashSet<String>()

    /** 保证同一时刻只有一次生成在跑；连续切歌不会并发读多份封面。 */
    private val generationMutex = Mutex()

    /** 最近一次自动流程处理过的 (歌曲, 开关快照)，避免同一状态重复触发。 */
    private var lastAutoKey: String? = null

    init {
        // 自定义主题始终有一份默认值（内置亮/暗主题包装），首次启动就写入。
        viewModelScope.launch {
            val existing = runCatching { repo.customTheme.first() }.getOrNull()
            if (existing == null) {
                runCatching {
                    repo.setCustomTheme(ThemeSanitizer.sanitizeDualTheme(builtinDualTheme("Custom")))
                }
            }
            // 启动时若偏好是「优先自定义主题」，生效来源应是自定义。
            val values = runCatching { settings.values.first() }.getOrNull() ?: return@launch
            if (values["prefer_custom_theme"] != "true") return@launch
            val custom = runCatching { repo.customTheme.first() }.getOrNull() ?: return@launch
            repo.setActiveSource(ThemeSource.CUSTOM)
        }

        // 1) 当前曲目封面主色：供主题乐园推荐色使用。
        viewModelScope.launch {
            currentTrack.collect { track ->
                _coverColors.value = extractCoverColors(track?.albumId ?: -1L)
            }
        }

        // 2) 自动切换 / 自动生成：只在歌曲、设置或自定义主题存在性变化时重新评估。
        viewModelScope.launch {
            combine(
                currentTrack,
                settings.values,
                customTheme,
            ) { track, values, custom ->
                AutoKey(
                    track = track,
                    autoSwitch = values["auto_switch_song_theme"] != "false",
                    autoGenerate = values["auto_generate_song_theme"] != "false",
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
        val customPreferred: Boolean,
        val hasCustom: Boolean,
    ) {
        val songKey: String? get() = track?.stableId

        fun autoKey(): String =
            listOf(songKey, autoSwitch, autoGenerate, customPreferred, hasCustom).joinToString("|")
    }

    private suspend fun handleAuto(state: AutoKey) {
        val key = state.autoKey()
        if (key == lastAutoKey) return
        lastAutoKey = key

        // 「优先自定义主题」开启时不做自动切换；生效来源由设置开关和启动流程负责。
        if (state.customPreferred) return
        if (!state.autoSwitch) return
        val track = state.track ?: return
        val songKey = track.stableId

        // 这首歌生成过的主题（持久化）在换歌时恢复。
        val cached = runCatching { repo.songTheme(songKey) }.getOrNull()
        if (cached != null) {
            if (activeSource.value != ThemeSource.SONG || generatedTheme.value != cached) {
                applyDual(cached, respectCustomPreference = false)
                _generation.value = ThemeGenerationState(
                    message = "已应用该歌曲的主题「${cached.light.name} / ${cached.dark.name}」",
                )
            }
            return
        }
        if (!state.autoGenerate) return
        if (attemptedSongKeys.contains(songKey)) return

        // 防抖：快速切歌时不生成；被取消的尝试不占用「已试过」。
        delay(AUTO_GENERATE_DELAY_MS)
        if (currentTrack.value?.stableId != songKey) return
        val values = runCatching { settings.values.first() }.getOrNull() ?: return
        if (values["auto_switch_song_theme"] == "false") return
        if (values["auto_generate_song_theme"] == "false") return
        if (values["prefer_custom_theme"] == "true") return
        generateForTrack(track, manual = false)
    }

    // ---- 外部动作 ----

    fun setMode(mode: ThemeMode) = viewModelScope.launch { repo.setMode(mode) }

    /** 选择主题来源：缺少对应主题时忽略（不画假控件）。 */
    fun selectSource(source: ThemeSource) {
        viewModelScope.launch {
            when (source) {
                ThemeSource.DEFAULT -> repo.setActiveSource(ThemeSource.DEFAULT)
                ThemeSource.SONG -> if (generatedTheme.value != null) repo.setActiveSource(ThemeSource.SONG)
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

    /** 主题乐园「歌曲主题」目标保存并应用（同时写入当前曲目的按曲缓存）。 */
    fun saveGeneratedTheme(dualTheme: DualTheme) {
        val sanitized = ThemeSanitizer.sanitizeDualTheme(dualTheme)
        viewModelScope.launch {
            currentTrack.value?.stableId?.let { songKey ->
                runCatching { repo.setSongTheme(songKey, sanitized) }
            }
            // 显式保存歌曲主题是用户动作：即使勾了优先自定义，也切到歌曲主题显示刚保存的这份。
            applyDual(sanitized, respectCustomPreference = false)
            _generation.value = ThemeGenerationState(
                message = "已更新歌曲主题「${sanitized.light.name} / ${sanitized.dark.name}」",
            )
        }
    }

    /** 清空生成的主题并回到内置默认主题（不清按曲缓存 / 已尝试记录，对应上游 reset）。 */
    fun resetTheme() {
        viewModelScope.launch {
            repo.setGeneratedTheme(null)
            repo.setActiveSource(ThemeSource.DEFAULT)
            _generation.value = ThemeGenerationState(message = "已恢复默认主题")
        }
    }

    /** 手动为当前歌曲生成封面取色主题（外观页调用）。 */
    fun generateCurrentSongTheme() {
        val track = currentTrack.value ?: run {
            _generation.value = ThemeGenerationState(error = "当前没有正在播放的歌曲")
            return
        }
        viewModelScope.launch { generateForTrack(track, manual = true) }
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
                append(
                    String.format(
                        java.util.Locale.US,
                        "[%02d:%02d.%02d]%s\n",
                        (index * PREVIEW_LINE_MS) / 60000,
                        (index * PREVIEW_LINE_MS % 60000) / 1000,
                        (index * PREVIEW_LINE_MS % 1000) / 10,
                        line,
                    ),
                )
            }
        }
        return runCatching { LyricParsers.parseLrc(lrc) }.getOrNull()
    }

    // ---- 内部：封面取色生成 ----

    private suspend fun generateForTrack(
        track: dev.folia.domain.model.Track,
        manual: Boolean,
    ) {
        val songKey = track.stableId
        if (manual) {
            if (!generationMutex.tryLock()) {
                _generation.value = ThemeGenerationState(error = "正在生成主题，请稍候")
                return
            }
        } else {
            generationMutex.lock()
        }
        try {
            if (!manual) {
                if (currentTrack.value?.stableId != songKey) return
                if (!autoGenerationStillEnabled()) return
                if (!attemptedSongKeys.add(songKey)) return
            }
            _generation.value = ThemeGenerationState(generating = true, message = "正在生成歌曲主题…")
            val theme = try {
                buildCoverDualTheme(track.albumId)
            } catch (error: CancellationException) {
                throw error
            } catch (error: Exception) {
                _generation.value = ThemeGenerationState(error = error.message ?: "生成主题失败")
                return
            }
            runCatching { repo.setSongTheme(songKey, theme) }
            val stillCurrent = currentTrack.value?.stableId == songKey
            val stillWanted = manual || autoGenerationStillEnabled()
            if (stillCurrent && stillWanted) {
                val applied = applyDual(theme, respectCustomPreference = true)
                val name = "「${theme.light.name} / ${theme.dark.name}」"
                _generation.value = ThemeGenerationState(
                    message = if (applied) "已应用封面取色主题$name" else "已更新封面取色主题$name（当前优先显示自定义主题）",
                )
            } else if (!stillCurrent) {
                _generation.value = ThemeGenerationState(
                    message = "已为「${track.title}」生成主题，切回该曲时自动应用",
                )
            } else {
                _generation.value = ThemeGenerationState(message = "已生成主题，但自动生成已关闭，未应用")
            }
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
     * 写入最近生成的主题；[respectCustomPreference] 为 true 且用户开启了「优先自定义主题」时不切
     * 来源（只更新生成主题备用）。返回是否真的切换了生效来源。
     */
    private suspend fun applyDual(
        dual: DualTheme,
        respectCustomPreference: Boolean = true,
    ): Boolean {
        repo.setGeneratedTheme(dual)
        val customPreferred = respectCustomPreference &&
            runCatching { settings.values.first()["prefer_custom_theme"] == "true" }.getOrDefault(false) &&
            runCatching { repo.customTheme.first() != null }.getOrDefault(false)
        if (!customPreferred) repo.setActiveSource(ThemeSource.SONG)
        return !customPreferred
    }

    /** 主题乐园打开时的种子主题（对应上游 getThemeParkSeedTheme）。 */
    fun themeParkSeedTheme(): DualTheme {
        val custom = customTheme.value
        if (activeSource.value == ThemeSource.CUSTOM && custom != null) return custom
        generatedTheme.value?.let { return it }
        return builtinDualTheme("Custom")
    }

    /** 自定义目标重置时回到的四色基线（上游 `BASE_DUAL_THEME`）。 */
    fun defaultCustomTheme(): DualTheme = builtinDualTheme("Custom")

    /** 供主题乐园预览加载当前歌曲封面（与播放页共用 CoverLoader）。 */
    suspend fun loadCoverBitmap(albumId: Long, size: Int): android.graphics.Bitmap? {
        if (albumId < 0) return null
        return runCatching { coverLoader.load(albumId, size) }.getOrNull()
    }

    private suspend fun extractCoverColors(albumId: Long): List<String> {
        if (albumId < 0) return emptyList()
        return runCatching {
            val bitmap = coverLoader.load(albumId, 64) ?: return emptyList()
            val pixels = IntArray(bitmap.width * bitmap.height)
            bitmap.getPixels(pixels, 0, bitmap.width, 0, 0, bitmap.width, bitmap.height)
            AlbumPalette.extractThemeColors(pixels, count = 4)
        }.getOrDefault(emptyList())
    }

    private suspend fun extractCoverPalette(albumId: Long, count: Int): List<String> {
        if (albumId < 0) return emptyList()
        return runCatching {
            val bitmap = coverLoader.load(albumId, 64) ?: return emptyList()
            val pixels = IntArray(bitmap.width * bitmap.height)
            bitmap.getPixels(pixels, 0, bitmap.width, 0, 0, bitmap.width, bitmap.height)
            AlbumPalette.extractThemeColors(pixels, count = count)
        }.getOrDefault(emptyList())
    }

    private companion object {
        const val PREVIEW_MAX_LINES = 24
        const val PREVIEW_LINE_MS = 3200L
        const val AUTO_GENERATE_DELAY_MS = 650L
    }

    /**
     * 封面取色的双主题：从封面提取 5 个代表色推导主导色相、和谐强调色与亮暗底色；没有封面
     * 颜色时也会按随机色相生成一份有主题感的双主题，而不是硬编码的米白 / 纯黑。
     */
    private suspend fun buildCoverDualTheme(albumId: Long): DualTheme {
        val colors = extractCoverPalette(albumId, 5)
        return ThemeSanitizer.sanitizeDualTheme(BuiltinThemeGenerator.generate(colors))
    }
}
