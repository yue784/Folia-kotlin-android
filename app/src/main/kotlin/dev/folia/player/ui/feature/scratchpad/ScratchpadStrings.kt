package dev.folia.player.ui.feature.scratchpad

/**
 * 速记簿界面的全部中文文案（与 major `zh-CN.ts` 的 `scratchpad` / `songNotes` 对齐）。
 *
 * 本端只在壳里用中文，不做多语言，所以直接放常量表，界面按 key 取。
 */
object ScratchpadStrings {
    const val title = "速记簿"
    const val history = "播放历史"
    const val queue = "播放队列"
    const val commentsTitle = "时刻"
    const val hint = "先存着，待会再听或整理。不影响播放队列。"
    const val historyHint = "最近 7 天放过的歌，一天一组，新的在上。"
    const val historyListHint = "点一首插进队列播放；展开整页后能框选、从播放历史删除。"
    const val queueHint = "正在播的这份队列。点一首就播它；展开后能多选、拖动排序。"
    const val historyEmpty = "最近 7 天还没放过歌。"
    const val queueEmpty = "播放队列是空的。"
    const val emptyNotes = "还是空的。在歌曲卡片、曲目列表或搜索结果上点「加入速记簿」，或用命令面板记下正在播的歌。"
    const val today = "今天"
    const val yesterday = "昨天"
    const val originHistory = "播放历史"
    const val originQueue = "播放队列"
    const val originSearch = "搜索"
    const val sourceLocal = "本地"

    const val open = "打开速记簿"
    const val close = "收起速记簿"
    const val expandCanvas = "展开整页"
    const val collapseCanvas = "收回侧栏"
    const val expandPage = "展开整页"
    const val overview = "四行总览"

    const val play = "插进队列播放"
    const val playFromQueue = "播放这首"
    const val enqueue = "加入队列"
    const val addToPlaylist = "加入歌单…"
    const val remove = "移出速记簿"
    const val enqueueAll = "全部入队"
    const val replaceQueue = "替换队列播放"
    const val clear = "清空"
    const val confirmClear = "再点一次清空"
    const val saveAllToPlaylist = "整本存成歌单…"
    const val collect = "加入速记簿"
    const val alreadyInOne = "这首已在速记簿里"
    const val selectGroup = "选中本组"
    const val enqueueGroup = "本组全部入队"
    const val addGroupToPlaylist = "本组加入歌单…"
    const val removeSelected = "移出速记簿"
    const val clearSelection = "取消选择"
    const val shuffleQueue = "打乱队列"
    const val nowPlaying = "正在播放"
    const val playNext = "下一首播放"
    const val moveToEnd = "移到末尾"
    const val removeFromQueue = "移出队列"
    const val cannotRemoveCurrent = "正在播放的这首不能移出队列"
    const val deleteFromHistory = "从播放历史删除"
    const val jumpTo = "跳到"
    const val tipsTitle = "操作"
    const val locateCurrent = "定位正在播放"
    const val tipMarqueeKey = "拖空白"
    const val tipMarquee = "框选"
    const val tipAdd = "加选"
    const val tipReorderKey = "拖卡片"
    const val tipReorderGroup = "组内重排"
    const val tipReorder = "重排"
    const val tipPlayKey = "双击"
    const val tipPlay = "播放"
    const val tipOpenKey = "单击卡片"
    const val tipOpen = "看这首的评论"
    const val tipTagKey = "组头"
    const val tipTag = "整理标签"
    const val tipDelete = "删记录"
    const val tipEsc = "取消选择"
    const val overviewRemove = "移除"
    const val overviewRemoveQueueHint = "队列里的歌到「播放队列」那一页移出"
    const val overviewHelpLabel = "操作说明"
    const val overviewHelp = "空白处拖动框选（可以跨行），按住 Ctrl 加选；双击播放；点信息条上的「展开整页」看全部、拖动重排"
    const val historyBandHint = "按时间排 · 不能拖动重排 · 双击播放"

    fun count(n: Int) = "$n 首"
    fun selectedCount(n: Int) = "已选 $n 首"
    fun overviewMore(n: Int) = "还有 $n 首"
    fun overviewQueueMore(n: Int) = "接下来还有 $n 首"
    fun playedHidden(n: Int) = "已播放 $n 首 · 已收起，点开"
    fun playedShown(n: Int) = "已播放 $n 首 · 点一下收起"
    fun crumb(page: String) = "展开 › $page"
    const val crumbOverview = "速记簿 › 展开"

    // ---- 评论「时刻」 ----
    const val songNotesHint = "给歌打标签、写评论、在时间轴上留记号。从速记簿移除一首歌，它的评论还在。"
    const val idleHint = "现在没在播歌。点一首最近评论过的看看，或放一首歌再来写。"
    const val viewing = "在看"
    const val backToPlaying = "回到正在播放"
    const val addTag = "标签"
    const val tagPlaceholder = "输入标签，Enter 加上"
    const val sortWritten = "按写的时间"
    const val sortTimeline = "按时间轴"
    const val markOnlyShort = "（只留了标记）"
    const val untimedGroup = "没挂时刻的"
    const val noComments = "这首还没写过评论。在下面写第一条吧。"
    const val emptyComments = "还没有评论。放一首歌，在这里写几句、打个标签，或用命令面板的「记下这个时刻」记下一个时刻。"
    const val edit = "编辑"
    const val edited = "改过"
    const val delete = "删除"
    const val confirmDelete = "再点一次删除"
    const val composerPlaceholder = "写点什么……"
    const val composerHint = "Enter 记下 · Shift + Enter 换行"
    const val pinAt = "挂在"
    const val pinHint = "这条评论挂在按下「记下」那一刻的位置"
    const val pinUnavailable = "只有正在播的这首能挂时刻"
    const val submit = "记下"
    const val untagged = "未加标签"
    const val searchPlaceholder = "搜歌名、歌手、标签、评论"
    const val searchEmpty = "没有搜到。换个词试试。"
    const val playGroup = "播放这一组"
    const val collectGroup = "这一组加入速记簿"
    const val manageTag = "整理标签"
    const val renameTag = "改名"
    const val merge = "合并"
    const val cancel = "取消"
    const val moveTagEarlier = "往前挪"
    const val moveTagLater = "往后挪"
    const val deleteTag = "删除标签"
    const val confirmDeleteTag = "再点一次删除（评论不受影响）"
    const val batchTag = "打标签"
    const val batchTagApply = "打上"
    const val batchTagPresent = "这些歌上的标签（点了去掉）"
    const val removeFromTag = "移出这个标签"
    const val openComments = "看评论与标签"
    const val recent = "最近评论"

    fun mergeAsk(tag: String) = "已经有标签 #$tag，合并过去？"
    fun tagEditorTitle(tag: String) = "整理标签 #$tag"
    fun removeTag(tag: String) = "去掉标签「$tag」"
    fun seekTo(at: String) = "跳到 $at"
    fun markOnly(at: String) = "标记在 $at"
    fun tagsOnly(n: Int) = "只有标签 · $n 个"
    fun catalogNumber(n: String) = "No. $n"
    fun batchTagTitle(n: Int) = "给 $n 首打标签"
    fun batchTagPlaceholder() = "输入标签，Enter 打上"
    fun removeTagFromSelection(tag: String) = "从选中的歌上去掉 #$tag"
    fun historyDeleted(n: Int) = "已从播放历史删除 $n 首"
    fun addedOne() = "已加入速记簿"
    fun addedMany(n: Int) = "$n 首已加入速记簿"

    // 问候（长版 6 句 / 短版 4 句）
    val greetingLong: Map<GreetingSlot, List<String>> = mapOf(
        GreetingSlot.LATE_NIGHT to listOf("夜深了，还醒着听歌呢。", "这么晚了，再听一首就睡吧。", "夜里安静，每个音都听得更清楚。", "熬夜的人，都有自己的歌单。", "月亮还没下班，你也是。", "深夜电台，只为你一个人开着。"),
        GreetingSlot.DAWN to listOf("早安，天才刚亮。", "起得真早，窗外的鸟还在试音。", "天边泛白了，来点轻的吧。", "清晨的空气，适合配一首新歌。", "早起的人，先听为敬。", "太阳刚醒，你已经在听歌了。"),
        GreetingSlot.MORNING to listOf("上午好，今天从哪首开始？", "上午好，给今天定个调子。", "一首歌，一杯咖啡，开工。", "上午的状态，交给节奏来带。", "早上好，今天也要好好听歌。", "新的一天，换个口味试试？"),
        GreetingSlot.NOON to listOf("中午好，歇一会儿吧。", "午饭吃了吗？边吃边听。", "午休时间，闭上眼听一首。", "中午好，阳光正好，歌也正好。", "半天过去了，放首喜欢的犒劳一下。", "饭后一首歌，下午不犯困。"),
        GreetingSlot.AFTERNOON to listOf("下午好，来杯茶配首歌。", "下午有点困？换首提神的。", "下午好，离收工又近了一点。", "午后的光斜斜的，歌也慢下来。", "下午茶时间，今天配什么歌？", "再撑一撑，听几首就到傍晚了。"),
        GreetingSlot.EVENING to listOf("晚上好，今天辛苦了。", "晚上好，耳机留给自己。", "一天结束了，听点喜欢的吧。", "晚饭后的时间，属于音乐。", "晚上好，今天过得怎么样？", "灯亮起来了，歌也该换一首。"),
        GreetingSlot.NIGHT to listOf("夜里好，放首慢一点的吧。", "准备睡了吗？来首安静的。", "夜色正好，适合单曲循环。", "今天就到这里，听完这首再说。", "关灯之前，再听一首。", "说晚安之前，留一首给明天。"),
    )
    val greetingShort: Map<GreetingSlot, List<String>> = mapOf(
        GreetingSlot.LATE_NIGHT to listOf("夜深了", "还醒着呢", "深夜好", "夜猫子你好"),
        GreetingSlot.DAWN to listOf("早安", "天刚亮", "起得真早", "清晨好"),
        GreetingSlot.MORNING to listOf("上午好", "早上好", "开工啦", "新的一天"),
        GreetingSlot.NOON to listOf("中午好", "午休一下", "午餐时间", "歇会儿吧"),
        GreetingSlot.AFTERNOON to listOf("下午好", "午后时光", "喝杯茶吧", "再撑一撑"),
        GreetingSlot.EVENING to listOf("晚上好", "今天辛苦了", "收工啦", "晚间时光"),
        GreetingSlot.NIGHT to listOf("夜里好", "准备睡了吗", "夜色正好", "晚安时间"),
    )
}
