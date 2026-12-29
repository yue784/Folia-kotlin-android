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
- **有限墙 / 有限态 / 入场 / 缝内动效（补全，对齐 major 0.8.6）**：
  - `BravaisFiniteWall`（新）：`rankSlots` / `indexRanks`（竖排权重 0.9、面积奖励 0.35、严格 rank）、
    `planFiniteWall` / `planBravaisFinite` / `canReuseFinitePlan`（最少整块、覆盖视口、保留位、超容量）、
    `getFiniteWallBlocks` / `getRankedContentBounds` / `viewWorldBounds`、`getFiniteCameraRange` /
    `resolveFiniteCameraRange`（pad 60、锚点 / 缝中线 / 安全边距）、`clampToCameraRange`、`rubberBand(0.35)` /
    `rubberBandToRange`、`seamPointOf`。
  - `BravaisLook`（新）：`BravaisWallMode`（INFINITE / FINITE）、`resolveReservedPerBlock`、`resolveEmptySlotKind`
    （有限 + 透光档空 slot 是窗）、`isSeeThroughFace`、`faceKey`。
  - `BravaisDisplayRules`：新增 `HomeVisibility` / `HomeWallSpec` / `resolveHomeWallMode`（逐行对齐
    `resolveHomeWallMode`：批量 / 只看隐藏 / 过滤恒有限，否则受限 `finiteOnly`；`filterKey` 拼接含 section）。
  - `CollectionNavigation`：新增 `CollectionOrigin.isEntranceSource`（仅 SEARCH / PLAYER，对齐 `isSourceOrigin`）。
  - `BravaisMotion`：新增 `SeamPopParams` / `seamPopParams`（180ms `[.2,.7,.25,1]` / 退场 120ms（降级 90ms）easeIn、
    scale 0.94→1 / 退场 0.96、y ±8 / ±4、origin 0.5 与 1|0）、`seamRevealParams`（200ms / 降级 180ms、
    退场 90ms、y 6）、`seamPopAnchorFor`（横缝在视口上半 → BELOW，其余 ABOVE）。
  - 测试：新增 `BravaisFiniteWallTest`、`BravaisLookTest`、`WallDisplayTransitionTest`、`BravaisSeamMotionTest`、
    `BravaisDisplayRulesTest`（含 `resolveHomeWallMode` 全分支）；`CollectionNavigationTest` 补入场来源用例。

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
- **有限墙（本轮补齐）**：
  - 三屏接线：首页按 `resolveHomeWallMode` 得 `mode/filterKey`（批量 / 只看隐藏 / 过滤 / 管理恒有限；
    `finiteOnly = (homeFinite || bounded) && 有卡`，`bounded` 只给 Folia「标签」页签）；`planCount = visibleCards.size`
    （隐藏视图过滤后、查询过滤前，对齐上游 `visibleItems.length`）；layerKey 对齐 `home:folia` / `home:local` /
    `home:<页签>` / `home:explore`。集合：`query` 非空才有限、`planCount = resolved.size`、`layerKey = collectionKey`；
    歌单：`query` 非空或删除模式有限、`planCount = playableTracks.size`（剔除移除 / 提交中的可见列）、
    `layerKey = playlist|<id>`；探索恒无限。首页「⋯」菜单加「有限墙模式」开关（`bounded` 页不给）。
  - Stage：`BravaisFiniteWall` 有限排布 + 相机范围（`resolveFiniteCameraRange`）；进入有限或范围变化立即
    `clampToCameraRange` 并 `tweenCameraTo` 落定；拖动 / 滚轮 / 惯性请求超出范围时橡皮筋或钳制，松手落定；
    离开有限态清空范围。
  - 横竖屏 / 缩放：`view` 由视口宽高与当前 scale 组成，视口或 scale 变化即按新视口重规划有限墙
    （`planBravaisFinite` / `canReuseFinitePlan`，同层换轴 `keepAcrossAxis` 沿用旧规划）；相机范围随之重算并立即钳制。
- **整墙入场（本轮补齐）**：
  - `CollectionNavController.entrancePending`（仅内存、不进快照持久化）：只在 `openRoot` 且来源 `isEntranceSource`
    （SEARCH / PLAYER）置位；`push` / `back` / `popTo` / `clear` / `restore` 一律清除。
  - `CollectionSurfaceHost` 仅在深度 1 读取一次并 `consumeEntrance()`，传给 `BravaisCollectionScreen` →
    `BravaisStage.entranceOnMount`（Stage 首次 `remember` 只排一次 `planEntranceFor`）。
  - 首页 / 目录打开集合、打开歌单、进入探索都不播入场；旋转 / 分屏重组（快照恢复但 pending 不持久化）、
    切后台回来（组合不重建、Stage 不重新挂载）不重播。
- **缝内动效（本轮补齐）**：
  - 菜单 pop：`FoliaMenu` 对 `BravaisHome` / `BravaisSeam` 样式接 `bravaisPopMotion`（进场 180ms 淡入 + 缩放 + 位移，
    退场 120ms（降级 90ms）easeIn，退场期间屏蔽指针并保留最后一次非空条目，符合 `AnimatePresence` 语义）；
    `Kit` / `BravaisFocus` 保持即时显示不播。
  - 弹出方向：`BravaisStage` 在横 / 竖缝的 seam 容器里 `provide LocalBravaisSeamPopAnchor`（值来自
    `seamPopAnchorFor(frame.axis, frame.seamScreenY, heightDp)`）；`HomeRowDock` 与集合 `QuickActionsRow` 改用
    `seamMenuAnchor`（横缝在视口上半向下弹、下半向上；竖缝恒向上）；首页列缝 / 宽信息条 / 海报菜单锚点不变。
  - 小块 reveal：新增 `BravaisSeamReveal`（对齐 `bravaisRevealMotion` + `AnimatePresence initial={false}`：初次可见不播、
    出现 200ms（降级 180ms）淡入 + 自下 6dp 升起、消失 90ms 淡出且不位移、退场沿用最后值），接到首页竖缝 / 横条 /
    宽信息条的 scan（本端有 scan 的形态）、`HomeManageBar`、过滤输入位，以及 `SeamFilterField` 首页匹配数行。
- **缝内缺口补齐（本轮一次性补全）**：
  - 菜单选中态：`FoliaMenuEntry` 新增 `checked`（默认 `false`），`BravaisMenuItem` 新增 `pressed`；首页
    `finite-wall`（`wallLook.homeFinite`）、`manage-hidden`（`manageActive`）、`home-batch`（`batchActive`）及窄条
    `pageTools` 全部透传。视觉按上游「`.bravais-seam-menu.is-home button.is-pressed`」：强调色字 + 12% 强调色底，
    图标不被压暗；无勾号图标（上游 CSS 本身无勾），另加语义 `stateDescription = "已选中"`。
  - `notice` 提示：新增 `BravaisSeamNoticeTone`（INFO / ERROR）、`BravaisSeamNotice`、
    `BravaisCollectionSeamModel.notice`、`BravaisHomeBatchPanelUi.notice`；`BravaisMotion.NOTICE_MS = 4200`；
    `BravaisSeamNoticeState`（`show` 递增 seq 并重开计时器，到期仅当 seq 未变才清空；`clear` 取消并清空）委托
    `rememberCoroutineScope`；`BravaisSeamNoticeView` 包在 `BravaisSeamReveal` 中（初次不播、出现淡入升起、消失淡出），
    `fontSize 12sp` / `lineHeight 18sp` / 圆角 10dp / 10% 同色底 / error 色 `lerp(#F87171, text, 0.2)` / `liveRegion`。
    渲染点：集合缝 `FullVerticalSeam`、`FullRowWide`、`FullRowCompact`、海报动作行下方，以及首页批量面板底部。
    真实数据来源：`PlaylistViewModel` 捕获所有写操作（`create` / `createWithEntries` / `rename` / `delete` /
    `addEntries` / `addOnlineSong` / `removeEntry` / `removeEntries` / `moveEntry`）异常 → `PlaylistNotice`
    （`没有成功 · detail` 或 `没有成功`，`seq` 递增使相同文案可重复触发），集合页 / 歌单页经 `noticeState.show` 投影；
    首页批量建歌单经 `createWithEntries(onResult)` 回传结果；在线集合 `OnlineCollectionViewModel.refresh(onFailed)`
    重拉失败回调。成功提示仍走 `PlaylistViewModel.message` Toast，未伪造成功 notice。
  - `scan`：`HomeRowSeam`（仅 `!compact`，tabs 后、sections 前，11sp 单行 ellipsis，`maxWidth 260dp`）与
    `HomeWideSeam`（heading 后、sections 前，12sp，`lineHeight 12*1.4`，水平 padding 10dp）均包 `BravaisSeamReveal`。
  - 二级页签旋转进场：新增 `BravaisSeamActiveLabel(animateIn)`（rotateY `-90°→0°`，240ms，降级 120ms，
    `perspective 1400px`，opacity `0→1`，非激活标签直接消失无 exit）；`HomeSeamSections` 用首帧后置位的 `entered`
    保证首次挂载不播（对应上游 `AnimatePresence initial={false}`）；一级页签未加动画。
  - 翻字：新增 `BravaisSeamFlipText(flipKey, axis, ...)`（只转进半圈，`-90°→0°`，240ms，`ease [.2,.7,.25,1]`，
    透视 1400px，默认 X 轴；降级 90ms 仅 opacity 淡入 `ease-out`；`firstRun` 跳过首次挂载）。接到：首页竖缝 status（Y）、
    横条 status（本轮补渲染，X）、宽信息条 status（Y）、集合缝 `FullVertical` / `FullRowWide` / `FullRowCompact`
    status、`SpineVerticalSeam.meta`（Y）、`SpineRowSeam.meta`（X）、`SeamMetaText` 两分支、海报 meta/status、
    `SeamFilterField` 非 home 与 home 匹配数、首页批量面板 summary、探索缝 meta。

### 6.3 仍存在的结构性差异
1. 有限墙：上游 `periodCount` 含补页周期数，本端集合 / 歌单无分页，`planCount` 用全量条目数（集合 `resolved.size`、
   歌单 `playableTracks.size`）；集合页无删除模式；`ItemCount` / `deleteHidden` / `committing` 的中间态本端不存在。
   菜单 `pressed` / `checked` 选中态已按上游补齐（见上）。
2. 整墙入场：`CollectionOrigin.PLAYER` 规则已覆盖，但 `MainActivity` 目前只有 HOME / SEARCH / DIRECTORY 的打开入口，
   尚无「播放页打开集合」的调用点（未擅自新增入口）。
3. 缝内动效剩余差异：集合面板 `PanelSeam`（列表页）的 notice 位置未单独放置，notice 按集合完整缝 / 横缝 /
   海报与批量面板现有渲染点；其余（整块翻牌、二级页签位置滑动、CSS 关键帧入场）已于 6.4 补齐。
4. 封面飞行与墙交接已于 6.4 补齐。
5. 验证：`:app:compileDebugKotlin` 通过（本机 SDK 包为 `android-37.0`，AGP 把 `compileSdk = 37` 解析为 `android-37`，
   验证时临时改 `compileSdkVersion("android-37.0")`，已还原）；`:domain:test` 仅既有
   `NebbiaLayoutPreviewTest > 生成排版预览图`（无显示环境 AWT）失败，Bravais / navigation 全部通过；
   真机上的有限墙横竖屏切换 / 橡皮筋手感 / 入场 / 缝内动效 / 菜单选中态 / notice 自动消失 / 翻字尚未验证。

### 6.4 剩余动效一次性补齐（2026-12-29）
- **整块翻牌与位置滑动**：`BravaisSeamFlip`（160ms ease-in 转出到 90° → 换内容从 -90° 240ms 转回，降级 90ms 淡出/淡入）
  接到集合缝表单与动作翻格；`HomeSeamSections` 激活标签加 240ms 位置滑动（对齐 `layout='position'`，降级不滑）。
- **CSS 关键帧入场**：新增 `BravaisSeamEntrance`（`rememberSeamEntrance` / `seamSlideIn` / `seamScaleIn` / `seamFadeIn` /
  `seamRuleIn`），补规则线、面包屑（层展开 `crumbsExpanded` 时逐项左入）、二级页签细线、表单错误文案、聚焦卡控件行
  （`WALL_REFLOW_CONTROLS_REVEAL`）、专辑海报纸 / 网纹 / 水印大字 / 胶带 / 标题逐词 / 色块等等级联入场。
- **专辑封面飞行（`bravaisCoverFlight`）**：domain `BravaisCoverFlight`（`lerpQuad` 角度走最近边、`easeInOut`、`lift`、
  `scale`、硬阴影 alpha、`project`、`sameCover`）；UI `BravaisCoverFlightState` + `BravaisCoverFlightOverlay`
  挂在 `MainActivity` 导航根、跨首页墙与专辑海报存活；`BravaisStage` 磁贴 `onGloballyPositioned` 记录窗口 quad
  并在点集合卡时 `noteSource`；`BravaisSeamPoster` 挂载 `takeSource` 发去程（海报封面先藏、落地同帧露出），
  卸载 `noteBackOrigin` 并发回程（等上一层墙量到原格再起飞，落地 200ms 淡掉）；降级时不飞。
- **墙交接与 quickOut（`useBravaisWallHandoff`）**：domain `BravaisWallHandoff`（角色 / 阶段 / 波次延迟与方向 /
  格点对齐 / `handoffCloseWaitMs`）；UI `BravaisHandoffController` + `LocalBravaisHandoff` 接入 `MainActivity`
  的 Bravais 屏 ↔ Lattice 切换（CLOSING 缝合上 + 窗盖 veil + 倾斜 quickOut 回正 → FLIPPING 逐格按到起点距离错开
  翻出半圈 → 换屏翻进；降级 180ms 淡入淡出）；`BravaisStage` 消费 `seamClosed` / `veilOn` / `hold` / `quickOut`，
  `BravaisTileFace` 按 `BravaisWallHandoff.spot` 排半圈翻牌。
- **导航 shift 与 push origin（`bravaisShift` / `bravaisTransitions`）**：domain `BravaisPendingOrigin` +
  `recordBravaisPushOrigin` / `takeBravaisPushOrigin`，单测 `BravaisShiftTest` 4 项；`CollectionNavController`
  持有 `pendingOrigin` / `lastShiftKind` 与 `notePushOrigin` / `takePushOrigin` / `resetTransitions`，在
  `openRoot` / `push` / `back` / `popTo` / `clear` 按 `resolveBravaisShiftKind` 更新；`BravaisStage` 点集合卡 /
  聚焦卡链接记下起点 slot，换层从该格翻牌（没有则用缝中心）；切 suite 清掉未消费起点。
- **验证**：`:domain:test --tests "dev.folia.domain.model.*" --tests "dev.folia.domain.navigation.*"` 与
  `:app:compileDebugKotlin`、`:app:assembleRelease` 全部通过；`apksigner verify` 通过
  （SHA-256 `771bb7c6…479c1ddd`）。

### 6.5 跨屏交接黑屏修复（真机反馈）

真机反馈 Bravais 墙 ↔ Lattice 切换不顺畅、出现整屏深底黑屏（仅剩外层返回 / 悬浮按钮与播放条）。根因是本端一次只挂一屏，
却照搬上游「两面墙同时挂载」的时间表与角色判定：

1. `wallState()` 固定把当前墙当 `Side.HOME`，导致 TO_LATTICE 后新挂的 Lattice 墙仍被判为 OUT，`veilOn` 实色铺满、
   `seamClosed` 一直为真，且 `BravaisTileFace` 把 `spin` 翻到 ±90° 后没有复位，磁贴侧视为零宽；
2. `start()` 在 FLIPPING 等满 `FLIP_MAX_DELAY_MS(420) + 150 = 570ms` 才换屏，又在 OPENING 多等 630ms 才清 `session`，
   中间出现近 1.8 秒空窗；`FROM_LATTICE` 还先瞬移 90° 再干等；
3. Lattice 侧同时叠了「整屏 ±90°」与「墙内每格 ±90°」两层旋转，初期叠加成 180°。

修复：

- `BravaisHandoffController.wallState(side)` 按真实身份解析角色；只给出场（OUT）一侧合缝 / 盖 veil，进场（IN）一律不遮挡；
  `start()` 压缩为 `closing(≤360ms) → 翻出(150+60ms) → 换屏 → 翻进(210ms)`，无论正常结束还是被打断都在 `finally`
  复位 `session` / `latticeRotationY` / `latticeAlpha` 并保证换屏落位；降级淡入淡出不再把 alpha 降到 0。
- `BravaisStage` / `WallLayer` / `BravaisTileFace` 增加 `handoffSide`，`LatticeBravaisWall` 传 `Side.LATTICE`；
  仅资料库墙按格翻出 / 翻进，Lattice 侧由整屏翻出 + 轻淡入负责（不叠双层旋转）；交接结束或被打断时
  `LaunchedEffect(handoffSession?.id)` 强制把 `spin` / `wavePhase` / `fadeAlpha` 归位。
- `MainActivity` 整屏旋转只作用于 `displayedBase == Screen.Lattice`；连续切换打断上一次交接时直接落位到最新屏。
- 验证：`:app:compileDebugKotlin`、`:app:assembleRelease` 通过，签名 APK
  `/workspace/folia-release-0.2.1-handoff.apk`（SHA-256 `8a103252…b9cb3`）。

### 6.6 跨屏交接节奏放缓（真机反馈「闪一下就切换」）

上一版为了避免空窗把错开和等待压得过短，手机上翻牌几乎一帧扫完。按单端挂载的实际观感重排节奏，总时长约 1.16s，
两个方向对称，波浪可见、结尾不截断：

- `BravaisMotion`：交接错开放大到 `HANDOFF_STAGGER_MS_PER_CELL = 56` / 上限 `HANDOFF_MAX_DELAY_MS = 220`，
  配合 `HANDOFF_FLIP_OUT_MS = 150`、`HANDOFF_FLIP_IN_MS = 210`；新增整屏翻牌边界
  `HANDOFF_SCREEN_OUT_DEG = 76`、`HANDOFF_SCREEN_IN_DEG = 72`、`HANDOFF_SCREEN_OUT_ALPHA = 0.62`、
  `HANDOFF_SCREEN_IN_ALPHA = 0.78`。
- `BravaisHandoffController.start()`：`closing(≤360ms) → 翻出(wave+150=370ms) → 换屏 → 翻进(wave+150+210=580ms)`。
  `inWait` 补足「最远一格 `spot.inAt` + 翻进」，避免 `finally` 的强制归位提前截断最后几格；
  `TO_LATTICE` 换屏前先摆好 `-72° / 0.78` 起始值再翻回 0，Lattice 不再只靠淡入接班；
  `FROM_LATTICE` 整屏翻出到 `76° / 0.62` 而不转到 ±90° 全侧视；降级淡入淡出补完 90ms 淡入，不再瞬跳到 1。
- `MainActivity`：整屏 `alpha` 与 `rotationY` 一同限定在 `displayedBase == Screen.Lattice`，
  提前摆好的起始透明度不会压暗离开的那面墙。
- 验证：`:domain:test --tests "dev.folia.domain.model.*" --tests "dev.folia.domain.navigation.*"`、
  `:app:assembleRelease` 通过；`apksigner verify`（v2）通过，签名 APK
  `/workspace/folia-release-0.2.1-handoff-paced.apk`（SHA-256 `16793f97…c4f3`）。

### 6.7 翻牌过程被吞 / 前段卡住修复（真机反馈）

真机反馈「前面卡着不动，然后突然就一个翻页过去了，翻页的过程直接被整没了」。根因不在速度，而在两段静止与遮挡：

1. `start()` 串行等 `closeWait`（360ms）缝合 / 回正落定才进 FLIPPING，且 `FROM_LATTICE` 的
   `animateLatticeOut(wave)` 只转 220ms、却要等 `outWait = wave + outMs` 才换屏，中间又停一段；
2. `wallState` 在 CLOSING 与 FLIPPING 全程 `veilOn = true`，把 WINDOW 磁贴填成 `colors.background`
   实色，逐格翻的变成纯色块，翻牌过程被整屏吞掉；
3. 单格翻出 150ms + ease-in（先顿一下再甩到 90°），观感更像「闪一下」。

修复：

- `BravaisMotion`：`HANDOFF_CLOSING_LEAD_MS = 100`，`HANDOFF_FLIP_OUT_MS = 240`、`HANDOFF_FLIP_IN_MS = 300`、
  `HANDOFF_MAX_DELAY_MS = 200`；`start()` 只领跑 `closeWait.coerceAtMost(100)`，缝合 / quickOut 回正与翻牌并行；
  `FROM_LATTICE` 的 `animateLatticeOut` 与 `outWait` 同长，转到位即换屏，两个方向都约 1.28s 且全程有翻转。
- `BravaisHandoffController.wallState()` 不再盖实色 veil（本端一次只挂一屏，离开侧背后不会露出新屏）；
  `BravaisTileFace` 的交接翻出改用起步即转的 `TileFlipInEase`。
- 验证：`:domain:test`、`:app:assembleRelease` 通过，`apksigner verify`（v2）通过，签名 APK
  `/workspace/folia-release-0.2.1-handoff-flip.apk`（SHA-256 `286f6b71…07cf5`）。

### 6.8 恢复双墙同挂、逐格翻满 180°（真机反馈「翻到 90° 就跳页」）

单端挂载只能让旧屏翻到 90°，换屏时新屏整块出现，缺了从 −90° 接回来的后半圈，观感是突兀跳转。
回归上游「两面墙同时挂载」的时间表，但用已修好的角色判定 / 无 veil / 无整屏双层旋转兜底：

- `BravaisHandoffController.start()` 新增 `onFlipStart` / `onFinish`：CLOSING 领跑 100ms 后进入 FLIPPING，
  宿主同时挂上离开侧与进来侧，两面墙共用同一个 `startedAt` / `origin`，等 `wave + outMs + inMs`（740ms）
  整段波浪落位后再撤掉离开侧；打断或结束时 `finishHook` 保证撤掉离开侧。
- `BravaisStage` 两面墙都按 `BravaisWallHandoff.spot` 逐格接力：离开侧在 `spot.outAt` 转 `0→90°·dir`，
  进来侧首帧即侧立零宽，在 `spot.inAt = outAt + outMs` 从 `−90°·dir→0°`，同一位置严丝合缝翻满 180°。
- 新增 `LocalBravaisHandoffIncoming`：进来侧在 FLIPPING 期间根背景、墙面底色 / 光晕 / 暗角、缝面板与
  Lattice 暗角 / chrome 全部先不画，只让逐格翻进的卡面透出来；落位后自动恢复。交接期间顶层吞掉点击。
- `MainActivity` 把 base 屏分支收成 `baseContent(screen)`，按 `handoffFrom` 叠放两面墙，移除整屏
  `rotationY` / `alpha`（避免父子双层旋转发黑）。
- 验证：`:domain:test`、`:app:assembleRelease` 通过，`apksigner verify`（v2）通过，签名 APK
  `/workspace/folia-release-0.2.1-handoff-180.apk`（SHA-256 `737f21ff…c40704`）。

### 6.9 消除交接闪屏与队列拼贴重排（真机反馈）

双墙同挂初版把 `displayedBase` 放进 `if/else` 的两个分支：交接结束时 `if` 分支被移除、主屏在 `else`
分支重新插入，等于把刚翻进来的屏（常是队列拼贴 Lattice）卸载重挂一次——于是闪一帧，且 `BravaisStage`
的相机 / 墙布局状态全部重建，触发一次不必要的重排。

修复：

- `MainActivity` 改用 `layerA` / `layerB` 两个固定 composition 调用点交替承载主屏与交接层，
  `primaryIsA` 标记哪一层是主层；`onFlipStart` 把进来侧挂到空闲层、离开侧留在原层，
  `onFinish` 只撤掉离开侧那层并翻转主层标记。这样切换过程中没有任何一屏被搬动调用点。
  两层用 `zIndex` 保证离开侧在下、进来侧在上（zIndex 只改绘制顺序，不改 composition 位置）。
- `BravaisHandoffController` 的 `finally` / `finish()` 改为先 `session = null` 让进来侧落位并恢复背景，
  再通知宿主撤掉离开侧，避免中间夹一帧空底。
- 验证：`:domain:test`、`:app:assembleRelease` 通过，`apksigner verify`（v2）通过，签名 APK
  `/workspace/folia-release-0.2.1-handoff-stable.apk`（SHA-256 `c9b32d4e…9bb346`）。

### 6.10 修复固定调用点收尾把两层清空导致的长时间黑屏（真机反馈）

§6.9 的 `onFinish` 与 `BravaisHandoffController.start()` 的 `finally → doSwitch()`（即 `onSwitch = setPrimary(to)`）
在 FLIP 模式下互相打架：`setPrimary(to)` 把 `to` 装到原主层并清空空闲层，紧接着 `onFinish` 仍按旧的
`primaryIsA` 把原主层设为 `null`，结果 `layerA` 与 `layerB` 全为 `null`——没有一屏被挂载，
且 `base` 未再变化不会重触发 `LaunchedEffect`，表现为长时间黑屏。

- FLIP 模式的 `onSwitch` 改为空实现；换屏完全由 `onFlipStart`（进来侧挂空闲层）与 `onFinish`
  （只撤离开侧、翻转 `primaryIsA`、进来侧留在原调用点成为新主层）两步完成，FADE 仍走 `setPrimary(to)`。
- 验证：`:domain:test`、`:app:assembleRelease` 通过，`apksigner verify`（v2）通过，签名 APK
  `/workspace/folia-release-0.2.1-handoff-noblack.apk`（SHA-256 `2a55dc06…c1e4b9b`）。
