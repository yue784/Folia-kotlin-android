package dev.folia.domain.ponder

/**
 * 「思索」（Ponder）——本端重新定义过的引导系统。
 *
 * 上游 folia-major 的思索是一套**合成演示**：按 DOM 锚点生成骨架截图，再用光标、按键、
 * 字幕演一遍操作。Android 没有 DOM，也没有稳定的「同一套画面」可合成，照搬只会做出
 * 一堆与真实界面脱节的假截图。
 *
 * 所以本端把边界改在「真实界面 + 字幕」：
 *  - 每一个可教控件在 Compose 里登记一个锚点（[dev.folia.player.ui.feature.ponder.PonderAnchors]）；
 *  - 教程步骤只说两件事：**讲什么**（[PonderStep.text]）和**指哪里**（[PonderStep.anchorId]）；
 *  - 覆盖层用真实布局矩形挖洞高亮，不画第二套界面。
 *
 * 这样同一个教程在手机、平板、横屏上都成立，也不会因为改了一个按钮的位置而整段失效——
 * 锚点找不到时只是不挖洞，字幕照样能读。
 *
 * 本文件的类型全部是纯数据 + 纯函数，可单测，UI 只是渲染它们。
 */

/** 教程分类。目录页按这个顺序分组；未列入的顺序保持枚举定义顺序。 */
enum class PonderCategory(val label: String) {
    BASICS("入门"),
    PLAYBACK("播放"),
    LIBRARY("曲库"),
    ONLINE("在线"),
    SETTINGS("设置"),
}

/**
 * 教程的一步。
 *
 * [anchorId] 指向 Compose 侧登记的锚点；为 null 表示这一步只是在讲一件事，不指向具体控件。
 * 锚点找不到（控件被设置隐藏、当前不在这一屏）时退化为纯字幕，不报错——
 * 教程不该因为用户关掉了某个入口就整段打不开。
 */
data class PonderStep(
    val text: String,
    val anchorId: String? = null,
)

/** 一章：一个独立的小主题，通常 2～5 步。章节之间可以跳着看。 */
data class PonderChapter(
    val id: String,
    val title: String,
    val steps: List<PonderStep>,
) {
    init {
        require(steps.isNotEmpty()) { "思索章节不能没有步骤：$id" }
    }
}

/** 一个可教目标：某个页面或某组控件。 */
data class PonderTarget(
    val id: String,
    val title: String,
    val summary: String,
    val category: PonderCategory,
    val chapters: List<PonderChapter>,
) {
    init {
        require(id.isNotBlank()) { "思索目标 id 不能为空" }
        require(chapters.isNotEmpty()) { "思索目标不能没有章节：$id" }
    }

    /** 全部步骤数：目录页显示「N 步」。 */
    val stepCount: Int get() = chapters.sumOf { it.steps.size }
}

/**
 * 教程的可用上下文。
 *
 * 只放「决定教程讲不讲得通」的事实，不放任何 Android 类型：没有登录时，讲「私人 FM」
 * 的教程会指着一个点开必然失败的入口，那种教程不如不出现。
 */
data class PonderContext(
    val signedInProviderIds: Set<String> = emptySet(),
) {
    fun isSignedIn(providerId: String): Boolean = providerId in signedInProviderIds
}

/** 提示的显示策略。取值与上游 `ponder_hint_visibility` 一致（always / unseen / off）。 */
enum class PonderHintVisibility {
    ALWAYS,
    UNSEEN,
    OFF;

    companion object {
        fun of(raw: String?): PonderHintVisibility = when (raw?.trim()?.lowercase()) {
            "always" -> ALWAYS
            "off" -> OFF
            // 读坏了按 unseen：过度提示只是啰嗦，错误地当成「关掉」会让功能对用户彻底消失。
            else -> UNSEEN
        }
    }
}

/**
 * 「已看过哪些教程」的编解码。
 *
 * 容错方向与上游一致：**读坏了当作没看过**。反过来（读坏当成看过）会让引导对一个新安装
 * 直接消失，而且用户没有任何办法把它找回来。
 */
object PonderSeenCodec {
    private const val SEPARATOR = ","
    private const val MAX_ENTRIES = 128

    fun parse(raw: String?): Set<String> {
        if (raw.isNullOrBlank()) return emptySet()
        return raw.split(SEPARATOR)
            .map { it.trim() }
            .filter { it.isNotEmpty() }
            .take(MAX_ENTRIES)
            .toSet()
    }

    fun serialize(seen: Set<String>): String =
        seen.asSequence().filter { it.isNotBlank() }.take(MAX_ENTRIES).joinToString(SEPARATOR)

    /** 加入一项；已存在返回 null（调用方据此省掉一次磁盘写）。 */
    fun plus(seen: Set<String>, targetId: String): Set<String>? {
        if (targetId.isBlank() || targetId in seen) return null
        val next = LinkedHashSet(seen)
        next.add(targetId)
        if (next.size > MAX_ENTRIES) {
            // 超出上限时淘汰最早的一批：这些是早就看过的，重看的概率最低。
            val trimmed = next.toList().takeLast(MAX_ENTRIES)
            return LinkedHashSet(trimmed)
        }
        return next
    }
}

/** 提示门控：这个控件现在要不要冒「长按查看教程」的胶囊。 */
object PonderHintGate {
    fun shouldHint(
        visibility: PonderHintVisibility,
        seen: Set<String>,
        targetId: String,
    ): Boolean = when (visibility) {
        PonderHintVisibility.ALWAYS -> true
        PonderHintVisibility.OFF -> false
        PonderHintVisibility.UNSEEN -> targetId !in seen
    }
}
