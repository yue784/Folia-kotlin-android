package dev.folia.player.ui.feature.online

/**
 * 在线音源的可选项（界面只认 id 与展示名）。
 *
 * 探索页、添加曲目的「在线」来源、在线歌单导入共用这一份：三处都是「一排音源 pill +
 * 按 id 取数据」，各写一个只差字段名的 data class 没有意义。
 */
data class ProviderOption(val id: String, val name: String)
