# 18 · Bravais 墙面重构 · 对齐 major 0.8.4 记录

> 日期：2026-12-22
> 参照：`chthollyphile/folia-major` main @ `0.8.4`（`src/library/suites/bravais/**`、`src/components/wall/**`、`src/components/modal/settings/kit/**`、`src/components/shared/**`）
> 目标：本轮只做 **Bravais 墙面**（首页 / 集合 / 歌单 / 探索的墙与缝、聚焦卡、磁贴、菜单、弹窗、墙面工具与安全区/横竖屏），
> 通用控件改成与 major 组件库一致的实现，**不复用旧 Kotlin 自绘控件**；旧实现（`BravaisSeam.kt` 等）删除。

## 1. 结构（按 major 的层级）

```
BravaisStage
├─ 背景（实色档光晕 / 暗角；透光档透明）
├─ 世界层（竖缝：左/右两半；横缝：上/下两半）—— 底板与磁贴同一层共享 transform
│   ├─ 块底板（透光档）
│   └─ 磁贴：content / wall / window；叠页边、歌手双色调、类型/序号徽标、当前描边、熄灯、隐藏/删除/选中标记
├─ 聚焦卡（6×6 展开）：标题 + 歌手·专辑·时长 + 播放/暂停/进入/加入队列 + 收藏/歌单 + ⋯ 菜单
├─ 缝（竖缝 / 横条；开口等级 FULL / SPINE / HIDDEN；纸色 + 8 种材质预设；换内容翻牌）
│   ├─ 首页缝：页头「书库」+ 折叠 + 一级组页签 + 二级切换 + 直达入口 + 本页工具 + 账户 + 2×2 固定工具 + ⋯ 菜单
│   │   ├─ 竖窄缝 120 / 竖书脊 64
│   │   ├─ 横向窄缝 72 / 横向书脊 52（手机竖屏 default：AUTO → 横向）
│   │   ├─ 宽信息条 272（≥1100dp 且开启「首页宽信息条」；书背 + 目录页）
│   │   └─ 搜索形态（整条缝换成搜索框）
│   ├─ 集合缝：完整 300 / 书脊 64（竖）；完整 212 / 书脊 52（横）
│   │   ├─ 面包屑 + 过滤位 + 标题区（点收起）+ 分隔线 + 元数据 + 描述 + 状态 + 播放全部|随机 + 加入队列 + 动作格 + ⋯ 更多
│   │   ├─ 列表面板（min(420, 视口−52)，行高 44）
│   │   └─ 书脊：返回 / 折叠 / 标题 / 计数 / 过滤中图标 / 播放 / 随机 / 展开
│   └─ 探索缝（独立屏）：分区页签 + 返回 + 播放全部|随机 + 换一批 + 推荐偏好（竖/横、完整/书脊）
└─ 边缘标签（hidden 或拖出屏）：点它恢复 / 在当前视口重开
```

## 2. 关键改动

### 2.1 领域层（可单测）
- `BravaisSeamSpec`：`HOME_WIDE` / `PANEL` / `SEARCH` 变体、`resolveTarget`（等级、过滤临时展开、面板、宽缝、横竖轴）、
  `resolveAxis`、`panelWidth`、`usesWideHomeSeam`、`rowTitleSize`、`effectiveLevel`、`axisFor`。
- `BravaisFrame`：支持横竖两种缝——`axis`、`first/second` 两半 transform、`seamLeft/Top/Width/Height`；
  `nearestSeamBoundaryY`、`isFirstHalf`；横缝不倾斜（`tiltPivot` 为 0）。
- `LibraryWallLookState` 默认值对齐 major：`seamDirection = AUTO`、`homeWideSeam = true`、`collectionTilt = true`、`homeFinite = false`；
  存储补齐 `homeFinite / homeWideSeam / collectionTilt`；方向迁移默认由 `AUTO_REVERSE` 改为 `AUTO`。
- `BravaisMetrics.scaleFor(BRAVAIS)` → `0.52 / 0.64 / 0.76`（major `getBravaisScale`）。
- 测试：`BravaisFrameTest`（横缝 / 边界）、`BravaisSeamTest`（target / 横竖 / 宽缝 / 面板 / 过滤）、
  `LibraryWallLookRulesTest`（默认值）、`BravaisWallTest`（缩放）。

### 2.2 首页
- `BravaisHomeSurface`：两级分组（Folia / 在线 / 本地）与二级（在线歌单·推荐、本地文件夹·专辑·歌手）；
  状态：组/二级/等级/过滤/搜索；按 `resolveTarget` 算 target；`contentKey = variant|axis|groupKey`（同组二级不翻）；
  过滤按名称/副标题收窄；菜单含过滤当前页、回到播放页、命令面板及组级动作。
- `BravaisHomeSeam.kt`（新）：竖窄缝/竖书脊/宽信息条/横向窄缝/横向书脊/搜索；工具格 2×2（搜索/设置、队列/⋯）；
  窄横条里账户、本页工具、直达入口自动收进「⋯」；书脊点「⋯」先展开再自动打开菜单。
  竖缝的竖直分配按 major：页头贴顶、中段（扫描/二级/状态）在剩余空间居中、直达入口贴中段底部；
  直达入口是横排文字、一行一个、上下排列居中（不是并排两列）；折叠/账户/展开与工具格统一 36dp（书脊）；
  二级切换的激活侧线绝对定位，图标与竖排字保持居中。账户入口用在线平台连接图标（`Plug`），宽信息条里 Folia 也给账户入口。
- `BravaisHomeScreen`：真实数据投影 kind / 歌手 / 专辑 / 时长 / 特殊集合；pageTools（新建/导入/刷新/目录）、
  直达（我喜欢的音乐/私人 FM/每日推荐/探索/全部歌曲）；`HomeViewModel` 拆出 `onlineCards`（不再混入 `foliaCards`），Grid 首页保持原显示。
- Chrome：`BravaisStage` 增加左上角 40dp 圆形返回（集合 / 歌单 / 探索，画在墙与手势层之上、缝之下；竖缝开在左上角时让缝自己的返回在上面）。

### 2.3 集合 / 歌单 / 探索
- `BravaisCollectionSeam.kt`（新）：竖完整/书脊、横完整/书脊、列表面板；⋯ 菜单自动追加「折叠到侧边」；
  书脊上 query 有值时显示漏斗图标，点击让缝临时展开成完整条。
- `BravaisCollectionScreen`：过滤、列表、面板、HIDDEN 折叠与恢复、Back 阶梯（面板→过滤→折叠→退出）；
  聚焦卡播放/暂停/继续、单曲入队、进入播放、「✓ 已在队列」（队列 id 集合与播放状态接自 `PlayerViewModel`）；
  播放/随机/入队作用于未过滤整列（按原下标定位）。
- `BravaisPlaylistScreen`：⋯ 菜单改为歌单动作（过滤/添加曲目/管理曲目/导出/重命名/删除歌单），
  删除走 `FoliaConfirmDialog`；不再使用 `PlaylistManageDialog`（保留给网格屏）；聚焦卡「⋯」含「从歌单移除」。
- `BravaisExploreScreen`：自建轻量探索缝（竖/横、完整/书脊；分区页签、播放全部|随机、换一批、推荐偏好），
  聚焦卡、入队；接入 `onEnqueueSongs`。

### 2.4 焦点卡 / 磁贴 / 熄灯
- 新 `BravaisFocusCard.kt`：大标题（44 / 48–82，宽 76%、2 行）+ 17sp/650 歌手·专辑·时长链接行 +
  44dp 动作行（播放/暂停、进入、加入队列/已在队列）+ 右上 44dp 收藏/歌单 + 44dp ⋯ 菜单（`FoliaMenu` BravaisFocus）。
- 新 `BravaisTileVisuals.kt`：叠页边（3/6dp + 发丝线，受 `collectionStackEdges`）、歌手双色调、类型/序号/特殊徽标、
  当前描边（2dp accent + 1px 黑 52% + inset 柔光）、眼睛/删除 X/选中勾、熄灯改黑 82%（日光也黑；
  current/聚焦卡/悬停豁免；CLEAR 档只压标题/徽标到 0.28）。
- `BravaisStage`：横竖缝布局、安全区边距、聚焦卡双击/按钮语义、Lattice 的 `expandedChrome/autoExpand/SCATTER` 保持。

### 2.5 组件库（ui/kit）
- 重写：`FoliaToggle`（40×24、拇指 18、accent；新增 Compact 30×18）、`FoliaSegmented`（32/8/28/6、raise+阴影滑动、
  不加粗；新增 Pill）、`FoliaSlider`（4dp 轨道、16 白拇指、accent；Compact/值/marks/keys）、`FoliaTextField`
  （32/8/fill→焦点 accent、onCommit）、`FoliaSelect`（行高 30/菜单圆角 10/选中不粗体）、`FoliaButton`（fill/primary/quiet +
  图标）与兼容的 `FoliaTextButton`；`FoliaIconButton` 增加 `corner` / `minTouchTarget`。
- 新增：`FoliaMenu`（Kit / BravaisHome / BravaisSeam / BravaisFocus 四种外观 + 锚点）、
  `FoliaSheet`（`FoliaSheet` / `FoliaThemedDialog` / `FoliaConfirmDialog` / `FoliaTextInputDialog` / `FoliaSheetButton`）。
- 迁移：`PlaylistNameDialog`/`PlaylistCreateDialog`、`PlaylistExportDialog`、`RecommendationPreferencesDialog` 改走新弹窗。

### 2.6 墙面工具与安全区
- `WallToolsPanel`：去掉自绘 ToggleSwitch/LightsToggle/VolumeTrack/QuickCell，改用 kit 控件（FoliaToggle Compact、
  FoliaSlider Compact、FoliaSegmented Pill、FoliaIconButton、FoliaButton）；动作行默认收起，keepOpen（洗牌/透光/队列）保留；
  `WallToolsDock` 的队列浮岛开合状态提升到 `HomePlayerBar`（rememberSaveable）。
- **安全区**：`BravaisSeamShell` 用 `LocalPhoneInsets` 给竖缝加状态栏/手势区 padding、横条加左右刘海 padding；
  `BravaisStage` 的缝边距按安全区抬高（横缝不会开进状态栏/手势区）；聚焦卡右上快捷键按状态栏下移；
  弹窗/工具面板继续走既有 inset；`ProvidePhoneInsets` 的 bypass（平板/手机横屏）语义不变。

## 3. 旧实现处置
- 删除 `ui/feature/bravais/BravaisSeam.kt`（旧竖栏/旧缝实现，已无引用）。
- 删除首页旧 7 页签 / 本地四行 / 动作磁贴；`BravaisViewTab`、`BravaisSection`、`BravaisCardAction` 的动作分支清理。
- 删除旧 86dp 播放大胶囊、旧 18% 熄灯覆盖、旧缝自绘按钮/旧工具面板自绘控件。
- `PlaylistManageDialog` 仍被网格 `/` 使用，保留；Bravais 路径不再引用。

## 4. 验证
- `./gradlew :app:compileDebugKotlin :domain:test --offline`：通过（domain 含新增用例）。
- `./gradlew :app:assembleDebug --offline`：通过（Debug APK 可打包）。
- `./gradlew :app:compileDebugUnitTestKotlin --offline`：通过。
- 可运行的纯 JVM 测试（settings / command / theme / state 等）通过。
- **Robolectric 截图测试未能在本机执行**：本机为 Linux aarch64，Robolectric NATIVE 不支持；
  `HomeSurfaceScreenshotTest` 已改为新 API 并新增 4 个场景（手机默认 AUTO 横条书脊 / 手机竖书脊 / 1600×1200 宽信息条 /
  900×1200 关宽版 120 窄缝），需在 x86_64 CI 或桌面出图核对。本机同时无可用手机安装通道，未做真机截图。

## 5. 与 major 仍存的差距（后续轮次）
1. Chrome：返回已补；仍缺工具按钮上方定位按钮、墙右下独立 48dp 工具按钮 + 左滑命令面板、首页「回到播放页」的返回。
2. 首页：Folia「标签」页、真实在线平台名作组名、宽版 wideAccount、管理隐藏、目录树面板 / 批量模式、在线 albums、Navidrome；
   墙内直接打字过滤、空墙 `BravaisWallHint` 大字。
3. 集合：表单态（缝内改名 / 删除确认 / 选歌单 / 每日风格）、删除模式（多选移出 + 撤销/重做）、收藏星标、补页、日期步进、
   重新拉取、排序、专辑/歌手海报（-10°）。
4. 队列浮岛：搜索、存本地歌单、拖拽排序、只读模式、键盘与 aria-live；工具面板 `above` 等。
5. 仍未迁移的弹窗：`AddTracksDialog`、`PlaylistTrackEditorDialog`、`PlaylistImportDialog`、`PlaylistPickerDialog`、
   `LoginWindow`、命令面板（仍是旧实现）。
   本轮之后已接：聚焦卡暂停/继续与「已在队列」由 `PlayerViewModel` 驱动；Folia「我喜欢的音乐」直达；宽信息条账户入口；
   集合 / 歌单 / 探索左上角 40dp 返回按钮（`BravaisStage.onBack`）。
6. 收藏/加入歌单快捷按钮（`canCollect` / `canSaveToPlaylist`）数据未接（聚焦卡「已在队列」已接队列数据）。
7. 视觉合成未验证（截图）；部分间距（如窄横条资源挤占）用了简化缩减策略，非 major 的完整逐级测量阶梯。
8. 首页 Folia 的「我喜欢的音乐」直达入口、隐藏集合、目录树批量选择、墙内直接打字过滤、空墙大字提示仍未做。
