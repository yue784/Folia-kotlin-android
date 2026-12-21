package dev.folia.domain.repository

import dev.folia.domain.model.DualTheme
import dev.folia.domain.model.ThemeMode
import dev.folia.domain.model.ThemeSource
import kotlinx.coroutines.flow.Flow

/**
 * 主题偏好的只读契约。UI 只认这个接口，不关心持久化实现。
 * 与 PresetRepository 同构：换存储实现只改 DI 组装点。
 */
interface ThemeRepository {
    val mode: Flow<ThemeMode>
    suspend fun setMode(mode: ThemeMode)

    /** 用户自定义双主题（主题乐园「自定义」目标保存）。 */
    val customTheme: Flow<DualTheme?>
    suspend fun setCustomTheme(theme: DualTheme?)

    /** 最近一次按歌曲生成的双主题（封面取色；主题乐园「歌曲主题」目标保存与自动主题应用）。 */
    val generatedTheme: Flow<DualTheme?>
    suspend fun setGeneratedTheme(theme: DualTheme?)

    /** 当前生效的主题来源：默认内置 / 歌曲生成 / 自定义。 */
    val activeSource: Flow<ThemeSource>
    suspend fun setActiveSource(source: ThemeSource)

    /**
     * 按歌曲持久化的主题（上游 `dual_theme_<songKey>`）：封面生成、主题乐园保存与封面回退
     * 都会写一份；切歌时「按歌曲自动切换主题」据此恢复，重启后仍然有效。
     * 键用 [dev.folia.domain.model.Track.stableId]，不要用会随媒体库重建重排的 `Track.id`。
     */
    suspend fun songTheme(songKey: String): DualTheme?

    /** 写入或清除某首歌的主题；null 表示清除。 */
    suspend fun setSongTheme(songKey: String, theme: DualTheme?)
}
