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

    /** 40dp 紧凑胶囊播放键 / 挂件位 */
    val playButtonCompact: Dp = 40.dp

    /** 胶囊收起态进度线（3dp） */
    val capsuleProgressLine: Dp = 3.dp

    /** 胶囊展开态进度圆点（12dp） */
    val progressThumb: Dp = 12.dp

    /** 槽位图标 20dp / 展开标题行 30dp / 进度行 22dp / 时间标签宽 34dp / 进度线圆角 2dp */
    val slotIcon: Dp = 20.dp
    val capsuleTitleRow: Dp = 30.dp
    val capsuleProgressRow: Dp = 22.dp
    val capsuleTimeWidth: Dp = 34.dp
    val capsuleLineRadius: Dp = 2.dp

    /** 面板内操作钮 32dp（SongActions / QuickTile） */
    val panelAction: Dp = 32.dp

    /** 面板页签行高（36dp）与分段内缩（2dp） */
    val panelDock: Dp = 36.dp
    val panelDockInset: Dp = 2.dp

    /** 面板页签项圆角（8dp）与容器圆角（10dp） */
    val panelDockRadius: Dp = 10.dp
    val panelDockItemRadius: Dp = 8.dp
    val panelTabPaddingH: Dp = 10.dp
    val panelTabGap: Dp = 2.dp
    val panelTabIcon: Dp = 16.dp
    /** 页签图标与文字间距（Segments `gap-1.5` = 6dp）。 */
    val panelTabIconGap: Dp = 6.dp
    val railTabIcon: Dp = 18.dp
    val panelTabShadow: Dp = 1.dp

    /** 大封面页歌曲标题/歌手/专辑行高（26 / 20 / 18） */
    val songTitle: Dp = 26.dp
    val songArtist: Dp = 20.dp
    val songAlbum: Dp = 18.dp

    /** 音量百分比宽 38dp（tabler 对齐） */
    val volumePercent: Dp = 38.dp

    /** 快捷格最小高 64dp */
    val quickTileMinHeight: Dp = 64.dp

    /** 面板外手柄图标 20dp */
    val handleIcon: Dp = 20.dp
    val panelLine: Dp = 1.dp
    val panelElevation: Dp = 28.dp
    val panelRow: Dp = 40.dp
    val quickTileIcon: Dp = 18.dp
    val quickTileChevron: Dp = 14.dp
    val panelGroupLineInset: Dp = 4.dp
    val panelGroupLineGap: Dp = 8.dp
    val panelNavIcon: Dp = 17.dp
    val topChromeMargin: Dp = 6.dp

    /** 40dp 队列行（浮岛） */
    val queueRow: Dp = 40.dp

    /** 36dp 选择器图标列（上游 `PickerSurfaceView` `h-9 w-9`） */
    val pickerGlyph: Dp = 36.dp

    /** 时间轴：圆点 12dp（`w-3 h-3`）、竖线 2dp（`w-[2px]`）、左侧留白 24dp（`left-6`）、
     *  行间距 80dp（`mb-20`）、激活圆点光晕 20dp（`boxShadow 0 0 20px`）。 */
    val timelineDot: Dp = 12.dp
    val timelineLine: Dp = 2.dp
    /** 竖线距左边 6dp（上游 `max-md:left-[6px]`），圆点在 0 处 */
    val timelineLineInset: Dp = 6.dp
    val timelineGutter: Dp = 24.dp
    val timelineRowGap: Dp = 80.dp
    val timelineGlow: Dp = 20.dp

    /** 48dp 最小触控热区（Android 无障碍规范） */
    val touchTarget: Dp = 48.dp

    /** 胶囊竖向拖拽微调范围（dp）：上移不超过 24、下移不超过 200。 */
    val capsuleDragMin: Float = -24f
    val capsuleDragMax: Float = 200f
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

    /** 18sp/26sp 面板大封面页歌曲标题（SongCredits h2 text-lg） */
    val songTitle: TextUnit = 18.sp
    val songTitleLineHeight: TextUnit = 26.sp

    /** 13sp/20sp 大封面页歌手行 */
    val songArtist: TextUnit = 13.sp
    val songArtistLineHeight: TextUnit = 20.sp

    /** 13sp/16sp 紧凑胶囊歌名（text-[13px] leading-4） */
    val capsuleTitle: TextUnit = 13.sp
    val capsuleTitleLineHeight: TextUnit = 16.sp

    /** 15sp 页面主标题 */
    val title: TextUnit = 15.sp

    /** 18sp/24sp text-lg（贡献者品牌标题 / 目标名字） */
    val large: TextUnit = 18.sp
    val largeLineHeight: TextUnit = 24.sp

    /** 16sp/24sp text-base（时间轴激活行） */
    val body: TextUnit = 16.sp
    val bodyLineHeight: TextUnit = 24.sp

    /** 22sp/26sp 贡献者头像首字（`contributors.css` `.contributor-portrait` 22px/600） */
    val portraitInitial: TextUnit = 22.sp
    val portraitInitialLineHeight: TextUnit = 26.sp

    /** 10sp/12sp 贡献者头像编号（`contributors.css` `small` 10px monospace） */
    val portraitNumber: TextUnit = 10.sp
    val portraitNumberLineHeight: TextUnit = 12.sp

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

    /** 10dp 设置行「图标 + 文字」间距（`iconLabel.tsx` `gap-2.5`） */
    val iconLabelGap: Dp = 10.dp

    /** 紧凑下拉触发钮宽（`Select.tsx`：最小 136、最大 240） */
    val selectMinWidth: Dp = 136.dp
    val selectMaxWidth: Dp = 240.dp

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
 * 播放页 / 墙面工具面板 / 底部胶囊的表面材质色——全部照抄上游真值，不做任何「近似档」：
 *
 * - 面板 `PanelShell.tsx`：`bg-[var(--pn-glass)]`(80%) + `backdrop-blur-[40px]` + `backdrop-saturate-[1.3]`；
 * - 胶囊 `FloatingPlayerControls.tsx`：展开暗 `bg-black/40`、日 `bg-white/60`，收起暗 `bg-black/20`、日 `bg-white/40`，
 *   配 `backdrop-blur-xl`(24px) 与 `border-white/5` / `border-white/20`；
 * - 浮层 `capsuleGlass.ts`：与展开胶囊同底，边沿用面板的 1px 线；
 * - 墙工具面板 `WallToolsButton.css`：暗 `rgb(0 0 0 / 40%)`、日 `rgb(255 255 255 / 62%)`，`blur(24px)`；
 * - 圆形工具钮 `SlideActionButton` / `PanelHandle`：暗 `bg-black/40`、日 `bg-white/70`，`backdrop-blur-md`(12px)。
 *
 * 拿不到背景模糊（Android 11 及以下没有 RenderEffect，或独立窗口拿不到背景源）时退回上游的实色窗底
 * `--st-win`（[solidDark] / [solidLight]），而不是自己调高不透明度。
 */
object FoliaPanelColors {
    /** `--st-win` 实色窗底（无模糊时的实色兜底）：暗 `#1a1a1d` / 日 `#f3f3f4`。 */
    val solidDark = Color(0xFF1A1A1D)
    val solidLight = Color(0xFFF3F3F4)

    /** 暗色玻璃底（`--pn-glass` = rgba(28,28,31,.8) 的基色）。 */
    val glassDark = Color(0xFF1C1C1F)

    /** 日光玻璃底（`--pn-glass` = rgba(244,244,245,.8) 的基色）。 */
    val glassLight = Color(0xFFF4F4F5)

    /** 暗色面板描边 rgba(255,255,255,.09)（`panelEdgeColor(false)`）。 */
    val edgeDark = Color(0x17FFFFFF)

    /** 日光面板描边 rgba(0,0,0,.06)（`panelEdgeColor(true)`）。 */
    val edgeLight = Color(0x0F000000)

    /** 喜欢心（暗 `#f2607a` / 日 `#e0354f`，`--pn-like`）。 */
    val likeDark = Color(0xFFF2607A)
    val likeLight = Color(0xFFE0354F)

    /** 面板内抬升层（暗：`panelTokens` 的 `--st-raise` = rgba(255,255,255,.18)；日：`--st-raise` = #ffffff）。 */
    val raiseDark = Color(0x2EFFFFFF)
    val raiseLight = Color(0xFFFFFFFF)

    /** `--pn-glass` 不透明度：暗 / 日都是 .8。 */
    const val GLASS_ALPHA_DARK = 0.80f
    const val GLASS_ALPHA_LIGHT = 0.80f

    /** 上游 backdrop blur 半径（dp）；面板另有 `backdrop-saturate-[1.3]`。 */
    const val PANEL_BLUR_DP = 40f
    const val WALL_BLUR_DP = 24f
    const val CAPSULE_BLUR_DP = 24f
    const val ROUND_BLUR_DP = 12f
    const val PANEL_SATURATE = 1.3f

    /** 胶囊底色（`bg-black/40`、`bg-white/60` 的基色）。 */
    val capsuleDark = Color(0xFF000000)
    val capsuleLight = Color(0xFFFFFFFF)

    /** 胶囊不透明度：展开暗 40% / 日 60%，收起暗 20% / 日 40%。 */
    const val CAPSULE_ALPHA_DARK = 0.40f
    const val CAPSULE_ALPHA_LIGHT = 0.60f
    const val CAPSULE_ALPHA_DARK_REST = 0.20f
    const val CAPSULE_ALPHA_LIGHT_REST = 0.40f

    /** 胶囊描边：暗 `border-white/5`、日 `border-white/20`。 */
    val capsuleEdgeDark = Color(0x0DFFFFFF)
    val capsuleEdgeLight = Color(0x33FFFFFF)

    /** 墙面工具面板 / 队列浮岛（`WallToolsButton.css`）：暗 `rgb(0 0 0 / 40%)`、日 `rgb(255 255 255 / 62%)`。 */
    val wallFillDark = Color(0xFF000000)
    val wallFillLight = Color(0xFFFFFFFF)
    const val WALL_FILL_ALPHA_DARK = 0.40f
    const val WALL_FILL_ALPHA_LIGHT = 0.62f
    val wallEdgeDark = Color(0x14FFFFFF)
    val wallEdgeLight = Color(0x12000000)

    /** 圆形工具钮（`SlideActionButton` / `PanelHandle` 非 docked）：暗 `bg-black/40`、日 `bg-white/70`。 */
    const val ROUND_ALPHA_DARK = 0.40f
    const val ROUND_ALPHA_LIGHT = 0.70f
}

/**
 * 贡献者页（上游 `components/contributors/contributors.css` + `ContributorsPage.tsx`）的场景色与几何。
 *
 * 这个页面像上游一样自带一块独立的深色场景（不随应用主题变化），薄荷绿 / 琥珀色高亮也来自
 * 上游 CSS 的固定色值；逐条集中在这里，页面内只引用这些具名常量与 `ui/kit` 组件，不再散落
 * `Color(0xFF…)` / 裸 dp / 裸 sp。1 CSS px = 1 dp。
 */
object FoliaContributor {
    // ---- 场景底色与文字 ----
    val scene = Color(0xFF0B121C)
    val sceneGlow = Color(0xFF253B47)
    val ink = Color(0xFFF6FAFC)
    val mint = Color(0xFFBFFBE0)
    val mintSoft = Color(0xFFCCFFE9)
    val mintBright = Color(0xFFA0FFDF)
    val mintDeep = Color(0xFF0E413D)
    val amber = Color(0xFFFFE5A0)
    val amber200 = Color(0xFFFDE68A)

    // ---- 浮层玻璃（品牌胶囊 / 目标条 / 反馈条 / 关闭钮）----
    val brandFill = Color(0xAD0A1728)
    val promptFill = Color(0xCF0A1828)
    val promptBorder = Color(0x42FFFFFF)
    val brandBorder = Color(0x30FFFFFF)
    val closeFill = Color(0x73000000)
    val closeBorder = Color(0x40FFFFFF)
    val targetFill = Color(0xFF162735)
    val tileLine = Color(0x20FFFFFF)

    // ---- 头像首字渐变（`hsl(hue 46% 48%) → hsl(hue+40 54% 20%)`，hue = index × 137.5）----
    const val hueStep = 137.5f
    const val hueOffset = 40f
    const val satA = 0.46f
    const val satB = 0.54f
    const val lightA = 0.48f
    const val lightB = 0.20f

    // ---- 品牌胶囊 ----
    val brandShape = RoundedCornerShape(topStart = 30.dp, topEnd = 30.dp, bottomEnd = 30.dp, bottomStart = 8.dp)
    val brandPaddingH = 21.dp
    val brandPaddingHCompact = 15.dp
    val brandPaddingV = 12.dp
    val brandPaddingVCompact = 7.dp
    val brandGap = 13.dp
    val brandIcon = 25.dp
    val brandTracking: TextUnit = 3.2.sp
    val progressIcon = 12.dp
    val progressGap = 8.dp
    val progressTop = 4.dp

    // ---- 响应式断点（上游 `@media (max-width: 520px), (max-height: 560px)`）----
    val compactMaxWidth = 520.dp
    val compactMaxHeight = 560.dp

    // ---- HUD ----
    val hudPadding = 16.dp
    val closeSize = 40.dp
    val closeIcon = 19.dp

    // ---- 底部控制台 ----
    val consoleMaxWidth = 500.dp
    val consoleMinWidth = 262.dp
    val consoleGap = 9.dp
    val consoleSidePadding = 12.dp
    val consoleBottom = 18.dp
    val consoleBottomCompact = 12.dp
    val promptShape = RoundedCornerShape(topStart = 26.dp, topEnd = 50.dp, bottomEnd = 50.dp, bottomStart = 26.dp)
    val promptPaddingStart = 16.dp
    val promptPaddingEnd = 28.dp
    val promptPaddingV = 12.dp
    val promptPaddingVCompact = 8.dp
    val promptGap = 21.dp
    val promptGapCompact = 12.dp
    val promptMinHeight = 82.dp
    val promptMinHeightCompact = 64.dp
    val targetSize = 84.dp
    val targetSizeCompact = 64.dp
    val targetBorder = 3.dp
    val targetRotation = -7f
    val targetShadow = 6.dp
    val findGap = 4.dp
    val feedbackShape = RoundedCornerShape(30.dp)
    val feedbackPaddingH = 17.dp
    val feedbackPaddingV = 7.dp
    val feedbackGap = 8.dp
    val moveIcon = 15.dp
    val checkIcon = 17.dp
    val doneIcon = 18.dp
    val replayIcon = 18.dp
    val profileIcon = 15.dp

    // ---- 头像墙 ----
    val wallCellMinWidth = 76.dp
    val wallColumnsMin = 4
    val wallColumnsMax = 12
    val wallGap = 6.dp
    val wallPaddingH = 10.dp
    val wallTopReserve = 84.dp
    val wallTopReserveCompact = 60.dp
    val wallBottomReserve = 152.dp
    val wallBottomReserveCompact = 112.dp
    val tileBorder = 1.dp
    val tileBorderActive = 3.dp
    val tileBadgeInset = 5.dp
    val tileBadgePadding = 4.dp
    val tileStar = 18.dp
    val tileStarRoster = 13.dp
    val wallAvatarPxLarge = 192
    val wallAvatarPx = 160
    val rosterAvatarPx = 128
    val rosterAvatarSize = 40.dp
    val hintFlashMs = 2200L
}
