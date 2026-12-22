package dev.folia.domain.repository

import dev.folia.domain.model.LibraryWallLook
import dev.folia.domain.model.LibraryWallLookState
import dev.folia.domain.model.LibraryWallSeamDirection
import dev.folia.domain.model.LibraryWallSeamStyle
import kotlinx.coroutines.flow.Flow

/**
 * Bravais 墙面偏好的持久化契约（对应 sonnet `useLibraryWallLookStore`）。
 *
 * 实现负责：缺省值、越界钳制、方向 reverse 迁移（只折一次，见契约 11 号「已知迁移陷阱」）。
 * 调用方只看到合法的 [LibraryWallLookState]，不需要自己再校验。
 */
interface LibraryWallLookRepository {
    val state: Flow<LibraryWallLookState>

    suspend fun setLook(look: LibraryWallLook)

    /** 内部钳到 1..6；越界取边界，不报错。 */
    suspend fun setWindowsPerBlock(count: Int)

    suspend fun setCollectionStackEdges(enabled: Boolean)

    suspend fun setSeamClear(enabled: Boolean)

    suspend fun setSeamStyle(style: LibraryWallSeamStyle)

    suspend fun setSeamDirection(direction: LibraryWallSeamDirection)

    /** 首页有限墙（不循环重复）。 */
    suspend fun setHomeFinite(enabled: Boolean)

    /** 首页宽信息条（书背 + 目录页）。 */
    suspend fun setHomeWideSeam(enabled: Boolean)

    /** 集合页信息条倾斜。 */
    suspend fun setCollectionTilt(enabled: Boolean)

    suspend fun setBackdropLyrics(enabled: Boolean)

    suspend fun setBackdropBlur(enabled: Boolean)
}
