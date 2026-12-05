package dev.folia.data.online

import dev.folia.domain.model.OnlineAuthSession

/**
 * 登录会话的落盘位置。
 *
 * 单独抽一个接口而不是在 [KugouAuth] 里直接开 DataStore：
 * 登录态要能被「退出登录」清掉、被启动时读回，测试里也需要一个不碰磁盘的替身。
 */
interface OnlineAuthStore {

    suspend fun read(providerId: String): OnlineAuthSession?

    /** 写 null 即清除该平台的会话。 */
    suspend fun write(providerId: String, session: OnlineAuthSession?)
}

/** 不落盘（测试 / 未接入存储时）。 */
object InMemoryOnlineAuthStore : OnlineAuthStore {

    private val sessions = HashMap<String, OnlineAuthSession>()

    override suspend fun read(providerId: String): OnlineAuthSession? = sessions[providerId]

    override suspend fun write(providerId: String, session: OnlineAuthSession?) {
        if (session == null) sessions.remove(providerId) else sessions[providerId] = session
    }
}
