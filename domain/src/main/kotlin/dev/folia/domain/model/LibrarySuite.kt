package dev.folia.domain.model

/**
 * 资料库界面（sonnet 的 Library Suite）：用户口中的「网格主题 / bravais 主题」。
 *
 * ## 并列关系（契约 11 号的核心不变量）
 * 两套 suite 是**平级**的，不存在「bravais 是 grid 的子模式」这类包含 / 继承关系：
 *  - 每套独立实现同一组 surface（home / collection / artist / account）；
 *  - 某一套没实现的 surface 由默认 suite（[GRID]）兜底渲染——兜底 ≠ 包含；
 *  - 两套共享同一条切换机制（[dev.folia.domain.library.SwitchLibrarySuite]）。
 *
 * ## 与 sonnet 的差异（有意为之）
 * sonnet 用 `string + 运行时 registry` 是为了「构建期裁剪 + 第三方注入」。原生单应用
 * 没有这个需求，用枚举固定全集，换来 when 穷尽与编译期安全；「本构建里可用的集合」
 * 由 [LibrarySuiteIndex.available] 表达。
 *
 * ## 已移除：TUI（文本界面）
 * 2026-12-05 按产品决定移除纯文本终端套件（`LibraryTuiView` 那套等宽列表）：本端定位是
 * 触摸端，文本列表没有对应交互形态。持久化里旧值 `"TUI"` 会被 [DataStoreLibrarySuiteRepository]
 * 解析不到、回落初始选择，不需要迁移。
 */
enum class LibrarySuiteId(
    /** 设置页分段控件上的短标签。 */
    val label: String,
    /** 设置页的说明文案（选中时展示，解释这套界面长什么样）。 */
    val summary: String,
) {
    GRID(
        label = "网格",
        summary = "六边形网格墙：整面墙缓缓漂移，中心卡片放大，适合按封面浏览。",
    ),
    BRAVAIS(
        label = "Bravais 墙面",
        summary = "砖石墙面：卡片嵌在墙洞里，左侧竖排入口，信息条从墙缝裂开。",
    ),
}

/** 本构建可用的 suite，**默认 suite 必须排在最前**（sonnet：默认 suite 排最前）。 */
val DEFAULT_LIBRARY_SUITE_AVAILABLE: List<LibrarySuiteId> =
    listOf(LibrarySuiteId.GRID, LibrarySuiteId.BRAVAIS)

/**
 * 首次安装、用户还没主动选过时展示的 suite（sonnet `LIBRARY_SUITE_INITIAL_CHOICE_FALLBACK`）。
 * 注意它 **不是** 默认 suite：默认 suite 是兜底渲染者（grid），初始选择是首次观感（bravais）。
 */
val LIBRARY_SUITE_INITIAL_CHOICE: LibrarySuiteId = LibrarySuiteId.BRAVAIS

/**
 * suite 索引：可用集合 + 默认 suite + id 解析。
 *
 * 「默认 suite」「初始选择」「生效 suite」是三个必须分清的量：
 *  - 默认（[defaultSuite]）：某套没实现某个 surface 时，画面归谁画（grid）；
 *  - 初始选择（[LIBRARY_SUITE_INITIAL_CHOICE]）：没选过的人先看到哪套（bravais）；
 *  - 生效（[resolveId]）：存的选择不可用时回退默认——UI 展示一律用它。
 */
data class LibrarySuiteIndex(
    val available: List<LibrarySuiteId> = DEFAULT_LIBRARY_SUITE_AVAILABLE,
    val defaultSuite: LibrarySuiteId = LibrarySuiteId.GRID,
) {
    init {
        require(available.isNotEmpty()) { "可用 suite 集合不能为空" }
        require(defaultSuite in available) { "默认 suite 必须出现在可用集合内" }
        require(available.distinct().size == available.size) { "可用 suite 不得重复" }
    }

    fun has(id: LibrarySuiteId): Boolean = id in available

    /**
     * 把「存的选择」解析成「实际生效的 suite」。
     * 存的选择可能是本构建里没有的（旧版本记录、引导里出现过但被裁剪），此时生效默认 suite。
     */
    fun resolveId(id: LibrarySuiteId): LibrarySuiteId = if (id in available) id else defaultSuite
}

/**
 * 交接能力（契约 18 号 §4.6 D6）：bravais 声明 `stageWallHandoff: true`（进/出 Lattice 时两面墙
 * 短暂同时挂载、翻牌交接），grid 不声明。
 *
 * 本期 Lattice（队列拼贴）不在范围内，所以交接以「整层淡入淡出」代替（契约允许的降级），
 * 但能力位保留：将来 Lattice 落地时直接读它决定是否走完整交接。
 */
fun LibrarySuiteId.stageWallHandoff(): Boolean = this == LibrarySuiteId.BRAVAIS

/** 激活判断：suite 之外只有这一处判断「当前是不是哪套」（对应 sonnet `*LibraryActive.ts`）。 */
fun isGridActive(activeSuiteId: LibrarySuiteId): Boolean = activeSuiteId == LibrarySuiteId.GRID

fun isBravaisActive(activeSuiteId: LibrarySuiteId): Boolean = activeSuiteId == LibrarySuiteId.BRAVAIS

/** 当前浏览会话 key：集合页 / 歌手页是那一层的 collectionKey，首页是 [HOME]。 */
object LibrarySessionKeys {
    const val HOME = "home"
}
