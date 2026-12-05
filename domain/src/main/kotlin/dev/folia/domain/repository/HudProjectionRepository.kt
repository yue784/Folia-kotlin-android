package dev.folia.domain.repository

import kotlinx.coroutines.flow.Flow

/**
 * HUD 投影开关的持久化（键 `folia_hdr_projection`，与 sonnet 同名）。
 *
 * 只存"是否生效"，不存倒计时：倒计时是这一次开启的过程状态，进程死了就该重来。
 */
interface HudProjectionRepository {
    val enabled: Flow<Boolean>

    suspend fun setEnabled(enabled: Boolean)
}
