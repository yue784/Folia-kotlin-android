package dev.folia.player.state.home

import android.content.Context
import android.content.SharedPreferences
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow

/**
 * 首页目录的隐藏项（major `core/collection/useHiddenCollectionsStore` + `core/directory/directoryVisibility`）。
 *
 * 语义对齐 major：
 * - 只有「歌单类」卡片可隐藏：本地自建歌单（含「我喜欢的音乐」）、在线歌单、在线专辑、私人 FM、每日推荐；
 *   本地文件夹 / 专辑 / 歌手 / 「全部歌曲」不可隐藏。
 * - 隐藏按来源作用域记：Folia 歌单与本地同一作用域 `local`，在线按 `online:<providerId>`；
 *   同一个 id 在不同作用域互不影响。
 * - 隐藏只影响首页目录的展示：不删除、不改上游、不影响搜索与已打开的集合。
 *
 * 持久化：SharedPreferences 的字符串集合（作用域 → id），进程重启后仍在；与 major 的
 * localStorage `hidden_grid_playlists` 一样是纯展示状态，不进视觉配置导入导出。
 */
class HomeHiddenStore(context: Context) {
    private val prefs: SharedPreferences =
        context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    private val _hiddenByScope = MutableStateFlow(readAll())

    /** 作用域 → 隐藏的卡片 id（空作用域不出现）。 */
    val hiddenByScope: StateFlow<Map<String, Set<String>>> = _hiddenByScope

    /** 切换一张卡在当前作用域的隐藏状态；调用方先用 [HomeHiddenRules.scopeOf] 把关。 */
    fun toggle(scope: String, id: String) {
        val ids = _hiddenByScope.value[scope].orEmpty()
        setHidden(scope, id, id !in ids)
    }

    /** 设置隐藏 / 取消隐藏；状态没变时不写盘、不通知。 */
    fun setHidden(scope: String, id: String, hidden: Boolean) {
        val current = _hiddenByScope.value
        val ids = current[scope].orEmpty()
        if ((id in ids) == hidden) return
        val next = if (hidden) ids + id else ids - id
        val editor = prefs.edit()
        if (next.isEmpty()) editor.remove(KEY_PREFIX + scope) else editor.putStringSet(KEY_PREFIX + scope, next)
        editor.apply()
        _hiddenByScope.value = if (next.isEmpty()) current - scope else current + (scope to next)
    }

    private fun readAll(): Map<String, Set<String>> = buildMap {
        prefs.all.forEach { (key, value) ->
            if (!key.startsWith(KEY_PREFIX) || value !is Set<*>) return@forEach
            val scope = key.removePrefix(KEY_PREFIX)
            val ids = value.filterIsInstance<String>().toSet()
            if (scope.isNotEmpty() && ids.isNotEmpty()) put(scope, ids)
        }
    }

    companion object {
        /** 共享偏好文件名（只在首页层使用，不进设置导入导出）。 */
        const val PREFS_NAME = "bravais_home_hidden"
        private const val KEY_PREFIX = "scope:"
    }
}

/**
 * 隐藏规则的纯函数（可单测、无 Android 依赖）：哪张卡可隐藏、属于哪个作用域、此刻是否隐藏。
 */
object HomeHiddenRules {
    /** Folia 歌单沿用本地作用域（它们从本地歌单迁来，卡片 id 没变）。 */
    const val LOCAL_SCOPE = "local"

    /** 没有 providerId 的在线卡落在的默认作用域（major 的 `default`）。 */
    const val DEFAULT_SCOPE = "default"

    /** 在线平台的作用域：`online:<providerId>`（major `onlineHiddenScope`）。 */
    fun onlineScope(providerId: String): String = "online:$providerId"

    /** 这张卡属于哪个隐藏作用域；null = 不可隐藏（文件夹 / 专辑 / 歌手 / 全部歌曲）。 */
    fun scopeOf(card: HomeCard): String? = when (card.type) {
        HomeCardType.PLAYLIST -> LOCAL_SCOPE
        HomeCardType.ONLINE_PLAYLIST, HomeCardType.ONLINE_ALBUM, HomeCardType.PERSONAL_FM, HomeCardType.ONLINE_DAILY ->
            card.providerId?.takeIf { it.isNotBlank() }?.let(::onlineScope) ?: DEFAULT_SCOPE
        HomeCardType.ALL_SONGS, HomeCardType.FOLDER, HomeCardType.ALBUM, HomeCardType.ARTIST -> null
    }

    fun isHideable(card: HomeCard): Boolean = scopeOf(card) != null

    /** 这张卡在给定隐藏表里是否处于隐藏状态（不可隐藏的卡永远不隐藏）。 */
    fun isHidden(card: HomeCard, hiddenByScope: Map<String, Set<String>>): Boolean {
        val scope = scopeOf(card) ?: return false
        return card.id in hiddenByScope[scope].orEmpty()
    }

    /** 一个作用域此刻的隐藏 id 集合。 */
    fun hiddenIds(hiddenByScope: Map<String, Set<String>>, scope: String): Set<String> =
        hiddenByScope[scope].orEmpty()
}
