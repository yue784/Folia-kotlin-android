package dev.folia.data

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.MutablePreferences
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import dev.folia.domain.model.LibraryWallLook
import dev.folia.domain.model.LibraryWallLookRules
import dev.folia.domain.model.LibraryWallLookState
import dev.folia.domain.model.LibraryWallSeamDirection
import dev.folia.domain.model.LibraryWallSeamStyle
import dev.folia.domain.repository.LibraryWallLookRepository
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.emitAll
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.map

private val Context.libraryWallDataStore: DataStore<Preferences> by preferencesDataStore("library_wall")

/**
 * Bravais 墙面偏好存储（对应 sonnet `useLibraryWallLookStore`，键名前缀 `library_wall_`）。
 *
 * 实现里集中处理三件容易出 bug 的事（契约 11 号 §3 关键规则 + 已知迁移陷阱）：
 *  1. 方向 reverse 迁移**只折一次**，带迁移标记；旧开关只读不写、迁完即删；
 *  2. 窗数从字符串读，非数字回默认 3，越界钳到边界（9 → 6）；
 *  3. `seamClear` 开着时 `seamStyle` 不生效但保留原值——存储层永远保存原值，判断交给规则层。
 */
class DataStoreLibraryWallLookRepository(private val context: Context) : LibraryWallLookRepository {

    private object Keys {
        val LOOK = stringPreferencesKey("library_wall_look")
        val WINDOWS = stringPreferencesKey("library_wall_windows_per_block")
        val STACK_EDGES = booleanPreferencesKey("library_wall_stack_edges")
        val SEAM_CLEAR = booleanPreferencesKey("library_wall_seam_clear")
        val SEAM_STYLE = stringPreferencesKey("library_wall_seam_style")
        val SEAM_DIRECTION = stringPreferencesKey("library_wall_seam_direction")
        val HOME_FINITE = booleanPreferencesKey("library_wall_home_finite")
        val HOME_WIDE_SEAM = booleanPreferencesKey("library_wall_home_wide_seam")
        val COLLECTION_TILT = booleanPreferencesKey("library_wall_collection_tilt")

        /** 旧版独立开关：只翻 auto 那一支（只读，迁移后删除）。 */
        val SEAM_REVERSE_LEGACY = booleanPreferencesKey("library_wall_seam_direction_reverse")

        /** 迁移标记：写过一次就再也不折，避免用户在新界面选「自动」后又被折回「自动（反向）」。 */
        val SEAM_DIRECTION_MIGRATED = booleanPreferencesKey("library_wall_seam_direction_migrated")

        val LYRICS = booleanPreferencesKey("library_wall_backdrop_lyrics")
        val BLUR = booleanPreferencesKey("library_wall_backdrop_blur")
    }

    override val state: Flow<LibraryWallLookState> = flow {
        migrateSeamDirectionOnce()
        emitAll(context.libraryWallDataStore.data.map(::decode))
    }

    override suspend fun setLook(look: LibraryWallLook) = write { it[Keys.LOOK] = look.name }

    override suspend fun setWindowsPerBlock(count: Int) = write {
        it[Keys.WINDOWS] = LibraryWallLookRules.clampWindowsPerBlock(count).toString()
    }

    override suspend fun setCollectionStackEdges(enabled: Boolean) = write {
        it[Keys.STACK_EDGES] = enabled
    }

    override suspend fun setSeamClear(enabled: Boolean) = write { it[Keys.SEAM_CLEAR] = enabled }

    override suspend fun setSeamStyle(style: LibraryWallSeamStyle) = write {
        it[Keys.SEAM_STYLE] = style.name
    }

    override suspend fun setSeamDirection(direction: LibraryWallSeamDirection) = write {
        it[Keys.SEAM_DIRECTION] = direction.name
        // 用户在新界面显式选过方向：视为已迁移，防止旧开关再次折返。
        it[Keys.SEAM_DIRECTION_MIGRATED] = true
    }

    override suspend fun setHomeFinite(enabled: Boolean) = write { it[Keys.HOME_FINITE] = enabled }

    override suspend fun setHomeWideSeam(enabled: Boolean) = write { it[Keys.HOME_WIDE_SEAM] = enabled }

    override suspend fun setCollectionTilt(enabled: Boolean) = write { it[Keys.COLLECTION_TILT] = enabled }

    override suspend fun setBackdropLyrics(enabled: Boolean) = write { it[Keys.LYRICS] = enabled }

    override suspend fun setBackdropBlur(enabled: Boolean) = write { it[Keys.BLUR] = enabled }

    private suspend fun write(block: suspend (MutablePreferences) -> Unit) {
        context.libraryWallDataStore.edit(block)
    }

    private fun decode(prefs: Preferences): LibraryWallLookState {
        val defaults = LibraryWallLookState()
        return LibraryWallLookState(
            look = prefs[Keys.LOOK].toEnumOr(defaults.look) { name ->
                LibraryWallLook.entries.firstOrNull { it.name == name }
            },
            windowsPerBlock = prefs[Keys.WINDOWS]
                ?.toIntOrNull()
                ?.let(LibraryWallLookRules::clampWindowsPerBlock)
                ?: defaults.windowsPerBlock,
            collectionStackEdges = prefs[Keys.STACK_EDGES] ?: defaults.collectionStackEdges,
            seamClear = prefs[Keys.SEAM_CLEAR] ?: defaults.seamClear,
            seamStyle = prefs[Keys.SEAM_STYLE].toEnumOr(defaults.seamStyle) { name ->
                LibraryWallSeamStyle.entries.firstOrNull { it.name == name }
            },
            seamDirection = prefs[Keys.SEAM_DIRECTION].toEnumOr(defaults.seamDirection) { name ->
                LibraryWallSeamDirection.entries.firstOrNull { it.name == name }
            },
            homeFinite = prefs[Keys.HOME_FINITE] ?: defaults.homeFinite,
            homeWideSeam = prefs[Keys.HOME_WIDE_SEAM] ?: defaults.homeWideSeam,
            collectionTilt = prefs[Keys.COLLECTION_TILT] ?: defaults.collectionTilt,
            backdropLyrics = prefs[Keys.LYRICS] ?: defaults.backdropLyrics,
            backdropBlur = prefs[Keys.BLUR] ?: defaults.backdropBlur,
        )
    }

    /**
     * 方向 reverse 迁移：旧版是「方向三选一 + 独立 reverse 开关（只翻 auto 那一支）」，
     * 新版把反向折成 `AUTO_REVERSE`。带标记保证只折一次，迁完删除旧键。
     */
    private suspend fun migrateSeamDirectionOnce() {
        val prefs = context.libraryWallDataStore.data.first()
        if (prefs[Keys.SEAM_DIRECTION_MIGRATED] == true) return

        val legacyReverse = prefs[Keys.SEAM_REVERSE_LEGACY] == true
        // 新版默认「自动」（major 0.8.4）：旧安装里没存过方向的人迁移后也应落到 AUTO；
        // 只有旧版独立 reverse 开关曾经开着时，才把 AUTO 折成 AUTO_REVERSE。
        val current = prefs[Keys.SEAM_DIRECTION]
            ?.let { raw -> LibraryWallSeamDirection.entries.firstOrNull { it.name == raw } }
            ?: LibraryWallSeamDirection.AUTO
        val folded = if (legacyReverse && current == LibraryWallSeamDirection.AUTO) {
            LibraryWallSeamDirection.AUTO_REVERSE
        } else {
            current
        }
        context.libraryWallDataStore.edit { prefsToWrite ->
            prefsToWrite[Keys.SEAM_DIRECTION] = folded.name
            prefsToWrite[Keys.SEAM_DIRECTION_MIGRATED] = true
            prefsToWrite.remove(Keys.SEAM_REVERSE_LEGACY)
        }
    }

    private inline fun <T> String?.toEnumOr(default: T, parse: (String) -> T?): T =
        this?.let(parse) ?: default
}
