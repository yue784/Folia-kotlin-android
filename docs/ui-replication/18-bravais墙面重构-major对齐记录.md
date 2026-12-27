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

### 2.6 弹窗组件迁移（歌单相关 4 个）
- 组件库新增 `ui/kit/FoliaListRow.kt`：`FoliaListGroup`（弹窗列表卡片：圆角 12、`card` 底、1px `line` 描边）、
  `FoliaListRow`（56 高、前置/标题/副标题/尾部槽、弱化禁用、点击走 `foliaTap`）、`FoliaCheckbox`
  （18dp/圆角 5、accent 勾，major `OrderCheck` 风格；可只显示也可作 `Role.Checkbox`）。均为新增 API，不改旧签名。
- `FoliaSheet`：打开时在遮罩根布局套 `WindowInsets.safeDrawing`（状态栏 / 导航手势区 / 刘海 / 软键盘），
  面板宽高按安全区后的可用尺寸计算；遮罩仍铺满窗口。API 不变，现有 `PlaylistNameDialog` / `PlaylistExportDialog` /
  `RecommendationPreferencesDialog` 自动获得安全区与 IME 避让（它们原先没有自己再套 inset）。
- `AddTracksDialog`：整屏自绘 `Dialog` → `FoliaSheet size=M fill`（标题/副标题、右上 X、底部取消+添加 N 首）；
  本地/在线换 `FoliaSegmented`，音源换 `FoliaChipRow`，搜索换 `FoliaTextField` + `FoliaButton`，列表换
  `FoliaListGroup` + `FoliaListRow` + `FoliaCheckbox`，空/加载/错误换 `FoliaEmptyState` / `FoliaLoadingState`。
- `PlaylistTrackEditorDialog`：整屏 `Dialog` → `FoliaSheet size=L fill`（对齐 major `FoliaPlaylistOrderDialog`），
  行内序号+32dp 封面+标题/歌手+上移/下移/移除 32dp 图标钮，底部「完成」；空态 `FoliaEmptyState`。
- `PlaylistImportDialog`：导入方式选择 → `FoliaThemedDialog size=S`（说明 + 卡片列表行 + 取消）；
  在线导入 → `FoliaSheet size=M fill`（平台 `FoliaChipRow`、歌单 `FoliaListRow`、《导入》`FoliaButton`、空/加载/错误态）。
- `PlaylistPickerDialog`：`AlertDialog` + 手写输入框/列表 → `FoliaThemedDialog size=M`，歌单 >6 时出现搜索框（对齐
  major `PlaylistSelectionDialog`），歌单卡片列表（我喜欢的音乐红心、其余封面/列表图标 + 首数 + 加号），
  底部整宽「新建歌单」；新建就地换单行输入 + 取消/创建（没有歌单时直接进新建）。回调签名不变。
- 调用方（`MainActivity`、`PlaylistDetailScreen`、`BravaisPlaylistScreen`、`PlaylistActionsHost`）未改动。

### 2.7 命令面板 CommandPalette
- 只改 `ui/screen/command/CommandPalette.kt`，`CommandEntry` / 命令目录 / `CommandSearch` / 各 command surface / 调用方均未动。
- 壳：保留“顶部居中浮层”形态（major palette 不是带标题的居中 Sheet，没有硬套 `FoliaSheet`）；遮罩改为
  major 同款（深 `.52` / 浅 `rgba(24,18,12,.36)`）、圆角 16、`window` 底、`line2` 描边、24dp 投影；
  浮层根套 `WindowInsets.safeDrawing`。宽屏仍 900 宽双栏（右侧 320 预览），窄屏 92%；竖屏 top 72dp，
  `maxHeight < 480dp`（横屏/小屏）top 16dp，总高不超过安全区高度减 8；点遮罩 / Esc / 系统返回关闭。
- 搜索：`BasicTextField` → kit `FoliaTextField`（40 高、Search 前置图标、自动聚焦并弹键盘、IME Go 执行）；
  有输入时多加 kit `FoliaIconButton` 清空；结果数保留。
- 列表：手写行壳 → `FoliaListGroup` + `FoliaListRow`（标题/说明、选中行 primary 8% 圆角高亮、尾部 kit
  `FoliaTextButton`「预览」+ Return 图标；点行即执行）；section 分组标题保留；空结果用 `FoliaEmptyState`。
- 键盘：搜索行 `onPreviewKeyEvent` 处理 ↑↓ 循环选中、Enter 执行当前选中；面板层 Esc 关闭；方向键只在焦点位于搜索行时
  拦截（焦点进预览面板的滑杆等控件后方向键仍归 surface）；选中项随 `LazyListState.animateScrollToItem` 滚回视野；
  IME Go 后若命令不关面板会补聚焦。点「预览」只切换选中，不执行；Enter 从“执行第一条”改为“执行当前选中”
  （默认选中第一条带 surface 的命令，与旧预览高亮一致）。底部提示显示当前作用域（分组名）、结果数与键位。
- 与 major 的差距：Kotlin 没有 `--flag` 语法补全（`AppCommand` 无 syntax 字段），作用域提示用分组名代替；
  major 的 capsule 生长动画 / 全部命令列表 / 搜索历史不在本轮范围。

### 2.8 墙面工具与安全区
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
- 2026-12-23 弹窗迁移轮：AddTracks / TrackEditor / Import / Picker 四个弹窗与 CommandPalette 改完后
  `:app:compileDebugKotlin` 以最终构建为准；运行态（小屏横竖屏、软键盘避让、CommandPalette 浮层高度）未做真机验证。

## 5. 与 major 的差距（2026-12-23 补全后）

> PR66 原始未完成清单已逐项落地，细节分别见 19（Chrome/工具/队列）、20（集合/歌单/探索）、21（首页标签/批量/在线专辑/登录/横竖屏）。
> 本节只保留**结构性差异**（本端没有对应数据/接口，不伪造）与已明确的技术限制；不再保留“还没做”的旧条目。

### 已补
- Chrome：定位按钮（当前墙内展开 + 居中，不在墙上报「这里没有」）、墙右下独立 48dp 工具钮 + 左滑命令面板、
  首页返回播放页、空墙 `BravaisWallHint` 大字；队列浮岛搜索 / 存歌单 / 长按拖拽排序 / 行操作 / 键盘 / 清空两步确认。
- 首页：真实在线平台名分组（歌单 / 推荐 / 专辑按真实数据出二级页）、Folia「标签」页真实标签卡（速记簿标签数据）、
  wideAccount、隐藏管理（SharedPreferences 持久化、管理隐藏 / 只看隐藏 / 置灰）、墙内直接键入过滤、空墙大字、
  首页内批量面板（平铺多选 + 播放 / 入队 / 建歌单）。
- 集合 / 歌单 / 探索：缝内表单（改名 / 删除确认 / 加入歌单）、删除模式（草稿 + 撤销 / 重做 + 提交）、
  真实喜欢星标（平台 likes + 本地收藏，失败回滚）、收藏到速记簿 / 歌单、重新拉取（保留旧曲目不整屏 loading）、
  补页 / 排序 / 本地文件夹排序、专辑 / 歌手海报（POSTER + −10°）。
- 弹窗：`AddTracksDialog`、`PlaylistTrackEditorDialog`、`PlaylistImportDialog`（含在线导入）、`PlaylistPickerDialog`、
  `CommandPalette`、`LoginWindow` 迁到 kit / FoliaSheet；`LoginWindow` 平台列 / 平台排改列表行 / Chip。
- 收藏 / 加入歌单：集合 / 歌单 / 探索的聚焦卡接真实 `canCollect / canSaveToPlaylist / canLike`；首页集合卡不伪造。

### 结构性差异 / 技术限制
1. 首页目录树：本端本地曲库是 MediaStore 直读，没有导入根 / 忽略目录 / 重扫根；批量用平铺多选，全屏目录继续复用
   `DirectoryScreen`（见 21 §2）。不伪造目录树。
2. 在线专辑：只对真实实现 `favoriteAlbums / albumSongs` 的平台开启（本端 Navidrome）；QQ / 酷狗 / 网易云这版 provider
   没有可直连的收藏专辑接口，`capabilities.albums` 保持 false，首页不出空「专辑」页（见 21 §3）。
3. 每日推荐日期步进 / 每日风格：平台接口在本端没有日期 / 风格参数，不做假日期 UI（见 21 §9）。
4. 队列只读态：本端没有 major 的 `activePlaybackContext === 'stage'` 等价状态；`queueReadOnly/readOnly` 保留能力但
   `HomePlayerBar` 不传假值。工具面板是 `Popup(focusable)`，打开时右下工具钮等同点外部关闭，面板开着时不能左滑开
   命令面板（19 §4）。
5. 出图 / 真机：本机 aarch64 的 Robolectric native 不可用；x86_64 JRE + qemu-user 直接跑 JUnit 也被 qemu 以
   "Too many errors, abort" 终止。`HomeSurfaceScreenshotTest` 场景已补编译但未生成 PNG；横竖屏 / 挖孔 / 软键盘 /
   系统返回需真机或在 x86_64 机器上跑截图测试核对。
6. 专辑 / 歌手海报、登录二维码、`LoginDoneMark` 等视觉由 Compose 复刻，存在像素级差异；二维码仍按图片绘制（不是控件）。

## 6. 动效 / 物理 / 惯性重制（对齐 major 0.8.6）

> 参照：`src/library/suites/bravais/**`、`src/components/wall/**`、`motion-dom@13.4.2` 的 `inertia/spring/calcGeneratorDuration`。
> 原则：纯数值与判定下沉到 `domain` 并单测；app 层只做接线，不保留旧的近似公式。

### 6.1 domain（新增 / 重写）
- `BravaisMotion`：上游全部时长 / 缓动 / 错开 / 倾斜角常量（翻牌 150/210/360、18ms/格/420 上限/400 张、
  波次 90px/0.88/30ms/340/280/420/620、倾斜 0.12/0.95/0.5、降级 180/90、9 组缓动数组、透视 1400）；
  `resolveTiltPage/resolveTiltDeg/TiltPage`、`resolveReducedTransitions(lattice, collectionMorph)`、
  `isTurningIn/tiltDurationMs/tiltDelayMs`。
- `WallReflowMotion`：framer `spring()` 解析解（under/critically/overdamped 三分支与 granular 阈值）、
  `calcGeneratorDuration`、`wallReflowSettleMs`、`createWallReflowCurve`（`linear()` 点集与 `ease`）；
  `BravaisReflowMotion.REFLOW_DISTANCE = 12×136−8 = 1624`、`REFLOW_MS = wallReflowSettleMs(1624)`（约 600–700ms）。
- `WallPanMotion`：framer `inertia()` 精确模型（`target = origin + power·velocity`、`delta = −amplitude·e^(−t/τ)`、
  `|delta| ≤ 0.5` 落定、越界接弹簧）、`createInertia/projectedDistance/inertiaDistance/inertiaDone`；
  滚轮分类器 `WallWheelClassifier`、`wallWheelDelta`、`stepWallWheel`（80ms 时间常数 / 50ms 帧夹 / 0.5 落定）。
- `WallTransition`：`planFlip/getFlipDelay/planWallWave/getWaveStagger/resolveTileTransition/entranceDelayMs`；
  翻牌与波次都按「离起点距离 / 离视口左上角对角线」排序，超出上限或屏外直接 swap。
- `BravaisFrame`：删除上游没有的 `cameraOpenWidth`；`anchorX != null` 时 `openWidth = 0` 也按几何算（保留 pivot）。
- `BravaisTiltGeometry`：`rotateAround`、`posterSafeArea`、`tiltPivotX`、`reanchorLift/liftForPivotShift`、
  `tiltEdgeRoom/seamPlanEdge`、`seamTiltInsets`、`getTiltReach`、`planOpening/blockSeamPlan(Y)/planPosterOpening`、
  `tiltedScreenBox/solve/resolveTiltedRevealCenter`、`resolveRevealCenter`（`revealRect.ts` 移植）、`wallHintSpan`。
- 测试：新增 `WallReflowMotionTest`、`WallPanMotionTest`、`WallTransitionTest`、`BravaisTiltGeometryTest`，
  重写 `BravaisMotionTest`，更新 `BravaisFrameTest`（共 972 项通过）。

### 6.2 app（`BravaisStage` / `BravaisSeamCommon` / 三屏）
- **相机**：视图中心 + `tweenTo`（420ms `[.22,1,.36,1]`、两轴差 <0.5 不启动、降级直接到）；拖动 / 惯性 / 滚轮都写它，
  新操作打断补间（停在当前插值处）。
- **缝开口**：360ms `[.65,0,.35,1]`、`<0.5` 或降级直接落定；换方向先合上再按新方向 `planOpening` 张开。
- **倾斜**：`resolveTiltDeg` 全条件；转入 120ms 延迟 / 950ms、回正 500ms、`[.45,0,.2,1]`；`reanchorLift` 换锚点垫片 +
  `settleLift` 500ms 补间回 0；`tiltSettled` 时转轴按设备像素取整；倾斜竖缝 40vh 出血 + `seamTiltInsets` 内容内缩 +
  `getTiltReach` 放宽裁剪；海报 40vh 出血 + `posterSafeArea` 只作用于 UI 层。
- **让位**：点击展开改为逐轨 `buildReflowTargets/planReflowTracks/sampleReflowTrack`（每格世界矩形线性插值），
  时长 `BravaisReflowMotion.REFLOW_MS`、缓动用 `linear()` 曲线 `ease()`；底板窗位随同一矩形逐帧重算。
- **翻牌 / 波次**：换页面走 `planWallWave`（抬起 90 / 0.88 / 淡出 → gap → 420ms 落回）；同页换档走 `planFlip`
  （150ms 转出 `[.55,0,.9,.45]` + 210ms 转进 `[.2,.7,.25,1]`，方向按起点）；未安排 / 屏外 / 超额直接换；
  `reducedTransitions` 时 180ms 原地淡出淡入。
- **缝翻牌**：`BravaisSeamShell` 竖缝绕 Y、横缝绕 X；转出 `[.42,0,1,1]` 160ms、转进 `[.2,.7,.25,1]` 240ms、透视 1400；
  降级 90+90ms ease-in/ease-out；转出半圈旧内容拒绝指针并清语义（`inert` 等价）；同 key 数据更新就地刷新。
- **手势**：去掉 app 层旧 `WallPanMotion`（含自造公式），阈值 7px；惯性用 `WallPanMotion.createInertia` + `next(t)`，
  `STALE_RELEASE 80ms` / 降级 / 速度不足不滑行；补齐滚轮：分类器区分鼠标滚轮与触控板，`wallWheelDelta` 换算，
  触控板直接跟手（连同未走完的 pending），鼠标滚轮 `stepWallWheel` 每帧指数趋近；新指针手势取消滚轮 / 惯性。
- **降级分离**：`reducedMotion`（lattice）管相机 / 开口 / 倾斜 / 让位；`reducedTransitions`（lattice ‖ collectionMorph ‖
  本端 reduce_motion_transition_overlay）管翻牌 / 波次 / 缝翻牌。
- **定位 / 自动展开**：改用 `resolveRevealCenter` / `resolveTiltedRevealCenter`（最小显影、缝尽量留屏内、定位居中）。
- **三屏转场**：删除自造 `HANDOFF_IN_MS/HANDOFF_OUT_MS` 引用，改用降级常量 `REDUCED_FADE_MS = 180`。
- **捏合缩放**：按用户要求保留为安卓端适配（`BravaisPinchMotion`：0.45–2.6 倍率、24px 最小指距、180ms settle），
  物理量不再与上游混放。

### 6.3 仍存在的结构性差异
1. 有限拼贴相机范围（`bravaisFiniteWall` / `finiteWall` 的 `getFiniteCameraRange`、`rubberBand(0.35)`、`settle()`）未接：
   本端尚无 `homeFinite` 的有限排布实现，`homeFinite` 目前只用于倾斜判定。
2. 整墙入场（`planEntrance` / `entrance` 参数）未接：本端 `BravaisStage` 没有上游的导航 `depth / origin` 数据，
   无法区分「进入新层」与首次挂载。
3. 封面飞行（`bravaisCoverFlight`）与 `wallHandoff` 状态机仍不在本轮范围（三屏仅按降级口径统一 180ms 淡入）。
4. 验证：`:app:compileDebugKotlin` 通过、`:domain:test` 972 项通过；真机上的动效手感 / 滚轮（鼠标与触控板）/
   倾斜缝出血与海报安全区尚未验证。
