package dev.folia.player.ui.theme

import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/**
 * 尺寸 / 圆角 / 间距 / 字号 / 动效 Token 单一真源（设计文档 06 号 §4–9）。
 *
 * 换算规范（08 号 §2）：1 CSS px = 1.dp；字号用 sp（跟随系统字体缩放）。
 * UI 代码禁止出现裸 `16.dp` / `13.sp` / `Color(0xFF…)` / `300` 等魔法数——
 * 一律引用这里的常量（本文件是唯一允许出现字面量的地方）。
 */
object FoliaSpacing {
    /** 4dp */
    val xs: Dp = 4.dp

    /** 8dp */
    val sm: Dp = 8.dp

    /** 12dp */
    val md: Dp = 12.dp

    /** 16dp */
    val lg: Dp = 16.dp

    /** 24dp */
    val xl: Dp = 24.dp

    /** 32dp */
    val xxl: Dp = 32.dp
}

object FoliaRadius {
    /** 6dp 标签 */
    val sm: Dp = 6.dp

    /** 8dp 图标钮 */
    val md: Dp = 8.dp

    /** 10dp 行 / 输入 */
    val lg: Dp = 10.dp

    /** 12dp 卡片 */
    val xl: Dp = 12.dp

    /** 16dp 设置窗 */
    val window: Dp = 16.dp

    /** 全圆角（胶囊 / 页签） */
    val pill: RoundedCornerShape = RoundedCornerShape(percent = 50)
}

object FoliaSize {
    /** 48dp 开关跑道宽（kit/Toggle.tsx:38 `w-12`） */
    val toggleWidth: Dp = 48.dp

    /** 24dp 开关跑道高（Toggle.tsx:38 `h-6`） */
    val toggleHeight: Dp = 24.dp

    /** 4dp 开关跑道内边距（Toggle.tsx:38 `p-1`） */
    val togglePadding: Dp = 4.dp

    /** 16dp 开关拇指（Toggle.tsx:43 `w-4 h-4`） */
    val toggleThumb: Dp = 16.dp

    /** 24dp 拇指行程（Toggle.tsx:43 `translate-x-6` = 48 − 4×2 − 16） */
    val toggleTravel: Dp = 24.dp

    /** 32dp 页头图标钮 */
    val iconButton: Dp = 32.dp

    /** 48dp 播放键（FloatingPlayerControls 展开态） */
    val playButton: Dp = 48.dp

    /** 40dp 队列行（浮岛） */
    val queueRow: Dp = 40.dp

    /** 48dp 最小触控热区（Android 无障碍规范） */
    val touchTarget: Dp = 48.dp
}

object FoliaType {
    /** 13sp/20sp 设置行主文字 */
    val row: TextUnit = 13.sp
    val rowLineHeight: TextUnit = 20.sp

    /** 14sp/20sp 设置行强调 */
    val rowEmphasis: TextUnit = 14.sp

    /** 12sp/18sp 行说明 */
    val hint: TextUnit = 12.sp
    val hintLineHeight: TextUnit = 18.sp

    /** 12sp/19sp 行注释 */
    val note: TextUnit = 12.sp
    val noteLineHeight: TextUnit = 19.sp

    /** 11sp/18sp 行标签 */
    val tag: TextUnit = 11.sp
    val tagLineHeight: TextUnit = 18.sp

    /** 13sp/19sp 队列标题 */
    val queueTitle: TextUnit = 13.sp
    val queueTitleLineHeight: TextUnit = 19.sp

    /** 12sp/17sp 队列副标题 */
    val queueSubtitle: TextUnit = 12.sp
    val queueSubtitleLineHeight: TextUnit = 17.sp

    /** 13sp/20sp 设置分组标题（Group.tsx:37 `text-[13px] leading-5`） */
    val groupTitle: TextUnit = 13.sp
    val groupTitleLineHeight: TextUnit = 20.sp

    /** 13sp 侧栏分类项（SettingsSideList.tsx:46 `text-[13px]`） */
    val sideItem: TextUnit = 13.sp

    /** 12sp/18sp 侧栏分组名（SettingsSideList.tsx:67 `text-xs leading-[18px]`） */
    val sideGroupLabel: TextUnit = 12.sp
    val sideGroupLabelLineHeight: TextUnit = 18.sp

    /** 13sp 下划线 tab（Tabs.tsx:96 `text-[13px]`） */
    val tab: TextUnit = 13.sp

    /** 13sp 面板页签 */
    val panelTab: TextUnit = 13.sp

    /** 15sp 页面主标题 */
    val title: TextUnit = 15.sp

    /** 20sp/32sp 页面大标题（PageHeader.tsx:37 `text-xl leading-8`） */
    val headline: TextUnit = 20.sp
    val headlineLineHeight: TextUnit = 32.sp

    /** 24sp 首页标题（text-2xl） */
    val homeTitle: TextUnit = 24.sp

    /** 14sp 首页卡片标题（Grid3DSlider text-sm bold） */
    val cardTitle: TextUnit = 14.sp

    /** 12sp 首页卡片副标题（text-xs） */
    val cardSubtitle: TextUnit = 12.sp

    /** 12sp 一级页签（手机档 text-xs；PC md 档 14sp 用 homeTabLg） */
    val homeTab: TextUnit = 12.sp
    val homeTabLg: TextUnit = 14.sp
}

object FoliaMotion {
    /** 120ms 颜色 / 控件应答 / tooltip */
    const val fastMs = 120

    /** 220ms 短程位移（开关拇指、选项标记、页入场） */
    const val moveMs = 220

    /** 300ms 行 / 折叠组开合 */
    const val unfoldMs = 300

    /** 480ms 展开 / 跨位移动 */
    const val showMs = 480

    /** 2200ms 落位行描边闪现 */
    const val flashMs = 2200

    /** 400ms tooltip 悬停延迟 */
    const val tooltipDelayMs = 400

    /** 1600ms 「已完成」确认停留 */
    const val confirmMs = 1600
}

object FoliaEase {
    /** cubic-bezier(.22, 1, .36, 1) —— 出场快、落定软 */
    val out = androidx.compose.animation.core.CubicBezierEasing(0.22f, 1f, 0.36f, 1f)

    /** cubic-bezier(.4, 0, .2, 1) —— 两端均匀（颜色用） */
    val standard = androidx.compose.animation.core.CubicBezierEasing(0.4f, 0f, 0.2f, 1f)

    /** cubic-bezier(.65, 0, .35, 1) —— 两端慢（位移落位用） */
    val inOut = androidx.compose.animation.core.CubicBezierEasing(0.65f, 0f, 0.35f, 1f)
}

/** 响应式断点宽度（08 号 §10）：compact / medium / expanded。 */
object FoliaBreakpoint {
    const val mediumMinDp = 600
    const val expandedMinDp = 840
}

/**
 * 首页横滑卡流几何（Grid3DSlider.tsx 逐条提取；08 号 §2：世界/布局几何按 1 CSS px = 1 dp）。
 *
 * A 套（1D 线性滑轨）专属，与 `FoliaHexGrid`（B 套 hex 六边形墙）互不引用、互不混用
 * （契约 10 号 §0/§13.4）。原 `FoliaGrid` 更名而来，避免与 B 套语义混淆（§13.2 D3）。
 */
object FoliaCardRail {
    /** 48px 卡间距（GRID3D_CARD_GAP） */
    val cardGap: Dp = 48.dp

    /** 192px 封面：窄视口档（<768px 手机竖屏） */
    val coverCompact: Dp = 192.dp

    /** 218px 封面：普通桌面档（768–1439）；平板映射到本档 */
    val coverRegular: Dp = 218.dp

    /** 312px 封面：大桌面档（≥1440px）；平板横屏映射到本档 */
    val coverLarge: Dp = 312.dp

    /** 96px 滑轨上下留白（py-24） */
    val verticalPadding: Dp = 96.dp

    /** 600px 变换作用距离：超出此距离的卡片缩到最小档（maxDist） */
    val transformRange: Dp = 600.dp

    /** 缩放峰值：card 样式 1.2 / image 样式 1.25（grid3dCardStyle 分支） */
    const val peakScaleCard = 1.2f
    const val peakScaleImage = 1.25f

    /** 0.5 最远端缩放（minScale） */
    const val minScale = 0.5f

    /** 0.15 最远端透明度（Math.max(0.15, 1 - 0.85t)） */
    const val minOpacity = 0.15f
    const val opacityFalloff = 0.85f

    /** 6px 焦点卡上浮（y = -6 * (1 - t)） */
    val focusLift: Dp = 6.dp

    /** 10 − 9t 的 z 序（10 近端 / 1 远端） */
    const val maxZ = 10f
    const val zFalloff = 9f
}

/** 首页页签胶囊（Grid3DHomeTabs.tsx / GridViewTabs.tsx 逐条提取）。 */
object FoliaTab {    /** 容器 p-1（4px）与 rounded-3xl（24px） */
    val containerPadding: Dp = 4.dp
    val containerRadius: Dp = 24.dp

    /** 一级页签项 px-4 / py-1.5 */
    val itemPaddingH: Dp = 16.dp
    val itemPaddingV: Dp = 6.dp

    /** 一级页签最宽文本截断（max-w-[9rem]） */
    val itemMaxLabelWidth: Dp = 144.dp

    /** 二级 section 胶囊：容器 h-7 p-0.5，项 h-6 px-3 */
    val sectionHeight: Dp = 28.dp
    val sectionPadding: Dp = 2.dp
    val sectionItemHeight: Dp = 24.dp
    val sectionItemPaddingH: Dp = 12.dp

    /** 2px 焦点卡描边（image 样式 ring-2） */
    val focusRing: Dp = 2.dp

    /** M60：选中胶囊滑块 spring(stiffness 460, damping 36, mass 0.9) → dampingRatio = 36/(2·√460·0.9) ≈ 0.885 */
    const val snapDampingRatio = 0.885f
    const val snapStiffness = 460f
}

/**
 * 设置页控件几何（sonnet `components/modal/settings/kit` 逐条提取）。
 *
 * 与页面级 Token 分开放：这些值只服务 [dev.folia.player.ui.kit] 里的通用控件，
 * 业务页面不直接引用，避免把「控件长相」散到各处。
 */
object FoliaControl {
    // ---- Segmented ----

    /** 32dp 分段容器整高（Segmented.tsx:128 `min-h-8`） */
    val segmentHeight: Dp = 32.dp

    /** 2dp 分段容器内边距（Segmented.tsx:128 `p-0.5`） */
    val segmentInset: Dp = 2.dp

    /** 28dp 分段项高（Segmented.tsx:150 `h-7`） */
    val segmentItemHeight: Dp = 28.dp

    /** 8dp 分段容器圆角（Segmented.tsx:128 `rounded-lg`） */
    val segmentRadius: Dp = 8.dp

    /** 6dp 分段项圆角（Segmented.tsx:150 `rounded-md`） */
    val segmentItemRadius: Dp = 6.dp

    /** 12dp 分段项左右留白·不铺满（Segmented.tsx:150 `px-3`） */
    val segmentItemPaddingH: Dp = 12.dp

    /** 6dp 分段项左右留白·铺满（Segmented.tsx:150 `px-1.5`，fill 分支） */
    val segmentItemPaddingHFill: Dp = 6.dp

    // ---- 其它控件 ----

    /** 30dp 胶囊小标签高度（SelectItem 仍在用，见契约 §7.4） */
    val chipHeight: Dp = 30.dp

    /** 图片选项的色样高度 */
    val picturePreviewHeight: Dp = 44.dp

    /** 选中描边宽度 */
    val selectionBorder: Dp = 2.dp

    // ---- 设置卡片与行（Group.tsx / Row.tsx / kit.css）----

    /** 12dp 卡片圆角（Group.tsx:11 `rounded-xl`） */
    val cardRadius: Dp = 12.dp

    /** 卡片行间距：sonnet 行紧贴，靠 hairline 分隔（kit.css:70） */
    val groupGap: Dp = 0.dp

    /** 28dp 组间距（Group.tsx:14 `mt-7`） */
    val groupTopGap: Dp = 28.dp

    /** 20dp 页内首组间距（Group.tsx:14 `first:mt-5`） */
    val groupFirstTopGap: Dp = 20.dp

    /** 24dp 分组标题行高（Group.tsx:36 `min-h-6`） */
    val groupTitleMinHeight: Dp = 24.dp

    /** 8dp 分组标题与卡片间距（Group.tsx:36 `mb-2`） */
    val groupTitleGap: Dp = 8.dp

    /** 4dp 分组标题左右缩进（Group.tsx:36 `px-1`） */
    val groupTitlePaddingH: Dp = 4.dp

    /** 56dp 行最小高（Row.tsx:99 `min-h-14`） */
    val rowMinHeight: Dp = 56.dp

    /** 10dp 行上下留白（Row.tsx:99 `py-2.5`） */
    val rowPaddingV: Dp = 10.dp

    /** 16dp 行左缩进（Row.tsx:99 `pl-4`） */
    val rowPaddingStart: Dp = 16.dp

    /** 40dp 子行左缩进（Row.tsx:99 `pl-10`） */
    val rowPaddingStartSub: Dp = 40.dp

    /** 16dp 行右缩进（Row.tsx:99 `pr-4`） */
    val rowPaddingEnd: Dp = 16.dp

    /** 24dp 标签与控件间距（Row.tsx:99 `gap-x-6`） */
    val rowGap: Dp = 24.dp

    /** 1dp hairline（kit.css:70 `.st-row::before`） */
    val hairline: Dp = 1.dp

    // ---- 页头与 tab（PageHeader.tsx / Tabs.tsx）----

    /** 36dp tab 高（Tabs.tsx:96 `h-9`） */
    val tabHeight: Dp = 36.dp

    /** 18dp tab 间距（Tabs.tsx:81 `gap-[18px]`） */
    val tabGap: Dp = 18.dp

    /** 4dp tab 左右内缩（Tabs.tsx:96 `px-1` / 下划线 `inset-x-1`） */
    val tabInsetX: Dp = 4.dp

    /** 2dp 选中下划线高（Tabs.tsx:107 `h-0.5`） */
    val tabIndicator: Dp = 2.dp

    /** 16dp 页头左缩进（PageHeader.tsx:36 `pl-4`） */
    val pageHeaderPaddingStart: Dp = 16.dp

    /** 12dp 页头右缩进（PageHeader.tsx:36 `pr-3`） */
    val pageHeaderPaddingEnd: Dp = 12.dp

    /** 16dp 页头上留白（PageHeader.tsx:36 `pt-4`） */
    val pageHeaderPaddingTop: Dp = 16.dp

    // ---- 紧凑档顶栏 / 抽屉（SettingsCompactNav.tsx / SettingsSideList.tsx）----

    /** 48dp 顶栏高（h-8 按钮 + py-2） */
    val topBarHeight: Dp = 48.dp

    /** 12dp 顶栏左右留白（SettingsCompactNav.tsx:102 `px-3`） */
    val topBarPaddingH: Dp = 12.dp

    /** 8dp 顶栏上下留白（`py-2`） */
    val topBarPaddingV: Dp = 8.dp

    /** 32dp 顶栏图标按钮（`h-8 w-8`） */
    val topBarButton: Dp = 32.dp

    /** 8dp 顶栏按钮圆角（`rounded-lg`） */
    val topBarButtonRadius: Dp = 8.dp

    /** 16dp 顶栏图标（`size={16}`） */
    val topBarIcon: Dp = 16.dp

    /** 32dp 搜索框高（SettingsSearchField.tsx:40 `h-8`） */
    val searchFieldHeight: Dp = 32.dp

    /** 8dp 搜索框圆角（`rounded-lg`） */
    val searchFieldRadius: Dp = 8.dp

    /** 10dp 搜索框左右留白（`px-2.5`） */
    val searchFieldPaddingH: Dp = 10.dp

    /** 14dp 搜索图标（`size={14}`） */
    val searchIcon: Dp = 14.dp

    /** 248dp 抽屉宽（SettingsCompactNav.tsx:159 `w-[248px]`） */
    val drawerWidth: Dp = 248.dp

    /** 抽屉最宽占窗口 82%（`max-w-[82%]`） */
    const val drawerMaxWidthFraction = 0.82f

    /** 32dp 侧栏分类项高（SettingsSideList.tsx:46 `h-8`） */
    val sideItemHeight: Dp = 32.dp

    /** 10dp 侧栏分类项左右留白（`px-2.5`） */
    val sideItemPaddingH: Dp = 10.dp

    /** 8dp 侧栏分类项圆角（`rounded-lg`） */
    val sideItemRadius: Dp = 8.dp

    /** 10dp 侧栏左右留白（SettingsSideList.tsx:55 `px-2.5`） */
    val sidePaddingH: Dp = 10.dp

    /** 14dp 侧栏上留白（`pt-3.5`） */
    val sidePaddingTop: Dp = 14.dp

    /** 10dp 侧栏下留白（`pb-2.5`） */
    val sidePaddingBottom: Dp = 10.dp

    /** 14dp 侧栏分组名上留白（SettingsSideList.tsx:67 `pt-3.5`） */
    val sideGroupLabelPaddingTop: Dp = 14.dp

    /** 4dp 侧栏分组名下留白（`pb-1`） */
    val sideGroupLabelPaddingBottom: Dp = 4.dp

    // ---- 设置窗口（SettingsModal.tsx:1146,1158,1212）----

    /** 桌面档窗口最大宽 960dp（`md:w-[960px]`） */
    val windowMaxWidth: Dp = 960.dp

    /** 桌面档左栏 212dp（`md:grid-cols-[212px_…]`） */
    val windowSideWidth: Dp = 212.dp

    /** 手机档窗口高占屏 90%（`h-[90vh]`） */
    const val windowHeightFraction = 0.90f

    /** 16dp 窗口圆角（`rounded-2xl`） */
    val windowRadius: Dp = 16.dp

    /** 16dp 遮罩左右留白（`px-4`） */
    val overlayPaddingH: Dp = 16.dp

    /** 32dp 遮罩上下留白（`py-8`） */
    val overlayPaddingV: Dp = 32.dp

    /** 16dp 内容区左右留白（SettingsModal.tsx:1212 `px-4`） */
    val contentPaddingH: Dp = 16.dp

    /** 48dp 内容区底部留白（`pb-12`） */
    val contentPaddingBottom: Dp = 48.dp

    /** 28dp 内容区顶部留白（分组 `mt-7` 前的呼吸，取 PageHeader 下沿） */
    val contentPaddingTop: Dp = 0.dp
}

/**
 * 登录窗口与登录入口的几何（sonnet `components/shared/Sheet.tsx` / `login/` 逐条提取）。
 *
 * 与 [FoliaControl] 分开：那一套服务设置窗口与通用控件，这一套只服务扫码登录，
 * 两者尺寸来源不同（设置窗 960、登录窗 772），混在一起会让「改设置窗顺手改了登录窗」。
 */
object FoliaAuth {
    // ---- 窗口（Sheet.tsx:48 `side: min-h-[min(420px,100%)] w-[772px]`）----

    /** 772dp 窗口宽（Sheet.tsx:48 `w-[772px]`） */
    val windowWidth: Dp = 772.dp

    /** 420dp 静止高（Sheet.tsx:48 `min-h-[min(420px,100%)]`；上限仍是 720） */
    val windowRestHeight: Dp = 420.dp

    /** 16dp 窗口圆角（Sheet.tsx:392 `rounded-2xl`） */
    val windowRadius: Dp = 16.dp

    /** 16dp 遮罩四周留白（Sheet.tsx:361 `p-4`） */
    val overlayPadding: Dp = 16.dp

    /** 24dp 窗口页头左缩进（Sheet.tsx:433 `pl-6`） */
    val headerPaddingStart: Dp = 24.dp

    /** 16dp 窗口页头右缩进（Sheet.tsx:433 `pr-4`） */
    val headerPaddingEnd: Dp = 16.dp

    /** 16dp 窗口页头上留白（Sheet.tsx:433 `pt-4`） */
    val headerPaddingTop: Dp = 16.dp

    /** 32dp 关闭钮（Sheet.tsx:452 `h-8 w-8`） */
    val closeButton: Dp = 32.dp

    /** 24dp 标题前的平台记号（LoginWindow.tsx:24 `LEAD = 24`） */
    val titleLead: Dp = 24.dp

    /** 8dp 标题前记号与标题的间距（LoginWindow.tsx:435 `gap-2.5` 的近似，标题行内） */
    val titleLeadGap: Dp = 10.dp

    /** 8dp 关闭钮圆角（`rounded-lg`） */
    val closeButtonRadius: Dp = 8.dp

    /** 16dp 关闭图标（`<X size={16} />`） */
    val closeIcon: Dp = 16.dp

    /** 24dp 窗口内左右留白（Sheet.tsx:459 `px-6`） */
    val bodyPaddingH: Dp = 24.dp

    /** 12dp 窗口内上留白（`pt-3`） */
    val bodyPaddingTop: Dp = 12.dp

    /** 20dp 窗口内下留白（`pb-5`） */
    val bodyPaddingBottom: Dp = 20.dp

    /** 16dp 窄版面纵向间距（LoginWindow.tsx:162 `gap-4`） */
    val narrowGap: Dp = 16.dp

    // ---- 二维码那一块（LoginTile.tsx:127）----

    /** 200dp 二维码块（`h-[200px] w-[200px]`） */
    val tileSize: Dp = 200.dp

    /** 176dp 二维码图（`h-[176px] w-[176px]`） */
    val codeSize: Dp = 176.dp

    /** 12dp 二维码块圆角（`rounded-xl`） */
    val tileRadius: Dp = 12.dp

    /** 56dp 块内的平台记号（LoginTile.tsx:91 `size={56}`） */
    val tileMark: Dp = 56.dp

    /** 88dp 块内的账号头像（LoginTile.tsx:86 `size={88}`） */
    val tilePicture: Dp = 88.dp

    /** 54dp 「正在取码」的转圈（LoginTile.tsx:121 `h-[54px] w-[54px]`） */
    val tileRing: Dp = 54.dp

    /** 30dp 转圈里的平台记号（`size={30}`） */
    val tileRingMark: Dp = 30.dp

    // ---- 右侧的话（LoginMessage.tsx）----

    /** 6dp 标题与说明间距（LoginMessage.tsx:130 `mt-1.5`） */
    val noteTopGap: Dp = 6.dp

    /** 16dp 说明与按钮间距（LoginMessage.tsx:139 `mt-4`） */
    val actionTopGap: Dp = 16.dp

    /** 8dp 按钮行间距（`gap-2`） */
    val actionGap: Dp = 8.dp

    /** 32dp 窗口内按钮高（SheetButton `h-8`） */
    val actionButtonHeight: Dp = 32.dp

    /** 12dp 窗口内按钮左右留白（`px-3`） */
    val actionButtonPaddingH: Dp = 12.dp

    /** 8dp 窗口内按钮圆角（`rounded-lg`） */
    val actionButtonRadius: Dp = 8.dp

    // ---- 首页登录入口（HomeLoginPanel.tsx:59 / SwitcherPill.tsx:121-137）----

    /** 26dp 胶囊圆角（SwitcherPill.tsx:121 `rounded-[26px]`） */
    val switcherRadius: Dp = 26.dp

    /** 1dp 细边（窗口 / 码块描边） */
    val hairline: Dp = 1.dp

    /**
     * 6dp 账号胶囊投影（SwitcherPill.tsx:121 `shadow-lg`）。
     *
     * 日光主题下胶囊是白底、首页也是浅底，没有投影就只剩一个白块贴在白墙上。
     */
    val switcherShadow: Dp = 6.dp

    /** 2dp 转圈描边（`login-arc::after` 的 `border: 2px`） */
    val ringStroke: Dp = 2.dp

    /** 6dp 胶囊内边距（`p-1.5`） */
    val switcherPadding: Dp = 6.dp

    /** 40dp 头像 / 平台记号（SwitcherPill.tsx:131-132 `size={40}`） */
    val switcherMark: Dp = 40.dp

    /** 10dp 名字左留白（`pl-2.5`） */
    val switcherLabelStart: Dp = 10.dp

    /** 12dp 名字右留白（`pr-3`） */
    val switcherLabelEnd: Dp = 12.dp

    /**
     * 96dp 名字最宽（`SwitcherPill.tsx:134` 是 `max-w-[180px]`，那是桌面档；
     * 手机页头还有标题、搜索框与设置钮，按 180 会把搜索框挤没，收到 96 仍能看清两三个字）。
     */
    val switcherLabelMaxWidth: Dp = 96.dp

    // ---- 字号（Sheet.tsx / LoginMessage.tsx）----

    /** 16sp 窗口标题（Sheet.tsx:435 `text-base`） */
    val sheetTitle: TextUnit = 16.sp

    /** 32sp 窗口标题行高（`leading-8`） */
    val sheetTitleLineHeight: TextUnit = 32.sp

    /** 20sp 右侧大标题（LoginMessage.tsx:129 `text-xl`） */
    val messageTitle: TextUnit = 20.sp

    /** 28sp 右侧大标题行高（`leading-7`） */
    val messageTitleLineHeight: TextUnit = 28.sp

    /** 13sp 右侧说明（`text-[13px]`） */
    val messageNote: TextUnit = 13.sp

    /** 20sp 右侧说明行高（`leading-5`） */
    val messageNoteLineHeight: TextUnit = 20.sp

    /** 13sp 窗口内按钮文字（Sheet.tsx:493 `text-[13px]`） */
    val actionText: TextUnit = 13.sp

    /**
     * 酷狗记号色（`kugouProvider.ts:1237` `mark: { letter: 'K', color: '#2563eb' }`）。
     *
     * 写死而不是取主题色：这是平台自己的颜色，两种主题里都一样；
     * 画在它上面的字固定白（对比度算过，蓝底白字）。
     */
    val kugouMark: Color = Color(0xFF2563EB)
}

/**
 * 播放页玻璃面板专用色（契约 20 号 §2.1）。
 *
 * 放在 token 文件里，UI 代码因此不需要出现裸色值。
 * 注意：Android 无 CSS `backdrop-blur`，玻璃底以高不透明度近似（见偏差登记 D9），
 * 所以这里的 alpha 比 sonnet 的 `.8` 略高，保证叠在封面上仍能读清文字。
 */
object FoliaPanelColors {
    /** 暗色玻璃底（rgba(28,28,31,.8) 的基色）。 */
    val glassDark = Color(0xFF1C1C1F)

    /** 日光玻璃底（rgba(244,244,245,.8) 的基色）。 */
    val glassLight = Color(0xFFF4F4F5)

    /** 暗色面板描边 rgba(255,255,255,.09)。 */
    val edgeDark = Color(0x17FFFFFF)

    /** 日光面板描边 rgba(0,0,0,.06)。 */
    val edgeLight = Color(0x0F000000)

    /** 喜欢心（暗）。 */
    val likeDark = Color(0xFFF2607A)

    /** 喜欢心（日光）。 */
    val likeLight = Color(0xFFE0354F)

    /** 面板内抬升层（--st-raise 覆写，暗）。 */
    val raiseDark = Color(0x2EFFFFFF)

    /** 面板玻璃底不透明度：暗色无模糊需略高。 */
    const val GLASS_ALPHA_DARK = 0.92f

    /** 面板玻璃底不透明度：日光。 */
    const val GLASS_ALPHA_LIGHT = 0.95f

    /**
     * 播放胶囊玻璃底色（capsuleGlass.ts:11-13）：
     * 深色 `bg-black/40`、浅色 `bg-white/60`。
     */
    val capsuleDark = Color(0xFF000000)
    val capsuleLight = Color(0xFFFFFFFF)

    /** 胶囊底色不透明度：sonnet 靠 backdrop-blur 呈现，Android 无该效果（见契约 §9/§12.6）。 */
    const val CAPSULE_ALPHA_DARK = 0.40f
    const val CAPSULE_ALPHA_LIGHT = 0.60f
}
