# 19 · Bravais Chrome / 墙面工具 / 队列浮岛（对齐 major 0.8.4）

> 日期：2026-12-22
> 参照：`chthollyphile/folia-major` 0.8.4 —— `src/library/suites/bravais/BravaisStageChrome.tsx`、`BravaisStage.tsx`、`BravaisWallHint.tsx`、`bravaisFrame.ts`（wallHintSpan / wallHintRowSpan）、`bravaisBack.ts`、`bravaisHelp.ts`、`useBravaisLocate.ts`、`useBravaisChromeActions.ts`、`useBravaisFocus.ts`；`src/components/wall/WallToolsButton.tsx/.css`、`WallToolsRows.tsx`、`WallToolsDock.tsx`、`WallToolsQueueIsland.tsx/.css`、`WallToolsQueueIslandHeader.tsx`、`WallToolsQueueRow.tsx`、`queueDragGeometry.ts`、`useQueueDragReorder.ts`、`useWallToolsCommonActions.ts`、`WallBackButton.tsx/.css`；`src/components/app/playing-song-locator/GridLocateButton.tsx`；`src/components/app/lattice/LatticeFocusButton.tsx`；`src/components/shared/SlideActionButton.tsx`；`src/components/floating-player/bottomDock.css`；`src/components/wall/bravais.css`、`bravaisSeamRow.css`；`src/i18n/locales/zh-CN.ts` 的 `wallTools.*` / `libraryBravaisHome.wallHint.*`。
> 目标：补 18 号文档 §5 的第 1 条（Chrome 定位 / 独立工具钮 / 左滑命令面板 / 首页返回）、第 4 条（队列浮岛）与第 5 条里的工具面板 `above`、首页空墙 `BravaisWallHint`；沿用 Folia kit，不自绘开关/菜单/按钮。

## 1. 文件与 API

### 新增
- `ui/feature/bravais/BravaisChrome.kt`
  - `data class BravaisWallHint(title, body?)`：空墙说明文案。
  - `class BravaisWallLocateState` + `rememberBravaisWallLocateState()`：定位的共享状态（Stage 写 `visible/isHere` 并执行；`HomePlayerBar` 画按钮并调用 `locate()`）。
  - `WallLocateButton(isHere, onClick)`：40dp 圆形定位钮（`FoliaIconButton` + `Crosshair`，玻璃底，当前曲在墙上时强调色点亮，否则禁用并写明「正在播放的歌曲不在当前墙」）。
  - `BravaisWallHintOverlay(...)`：空墙大字层，样式/位置/显隐对齐 `bravais.css .bravais-wall-hint` 与 `bravaisSeamRow.css`（竖缝取两侧较宽一边、横缝取上下较高一边；竖缝留白 72/112、横缝 32/96；标题 `clamp(24, 3.2vw, 48)`、正文 `clamp(13, 1.1vw, 16)`、22% / 36% 前景色；淡入 0.32s + 文本上浮 6px 0.5s；淡出保留上一条；降级动效时不动画）。

### 修改
- `ui/feature/bravais/BravaisStage.kt`
  - 新增参数（都有默认值，不影响 Lattice）：
    - `wallHint: BravaisWallHint? = null`：`items` 为空时显示空墙大字；`null` 不画。
    - `wallLocate: BravaisWallLocateState? = null`：传入时 Stage 负责「当前曲在不在墙上」与「展开 + 镜头居中」；不传 = 该墙没有定位功能（Lattice 保持原样）。
  - 定位：监听 `wallLocate.request`，按 `currentCardId` 找磁贴（屏幕上已有的优先，否则 `BravaisWall.nearestSlotFor`），展开成聚焦卡（`expandedSlotKey`），相机对准展开后 6×6 的矩形中心（复用 `BravaisReflow.expandedRect` 与现有 `panFrom/panTarget` 补间，从此刻画面位置起步）；当前墙没有这首时什么也不动。每帧把 `visible = currentCardId != null`、`isHere = items.any { it.id == currentCardId }` 写回共享状态。
  - 空墙：`BravaisWallHintOverlay` 画在两半墙之上、返回按钮与缝之下（不接指针）；`items` 空时淡入、恢复内容时淡出。
  - 返回：保持 18 号已有的 40dp 圆形 `onBack`（画在墙与手势层之上、缝之下），未改动。
- `ui/screen/home/HomePlayerBar.kt`
  - 新增参数：
    - `wallToolsMode: HomePlayerBarToolsMode = Embedded`（默认值保证网格页 / 集合页 / Lattice 行为不变；Bravais 墙传 `Standalone`）。
    - `wallLocate: BravaisWallLocateState? = null`（仅 Standalone 用）。
    - `queueReadOnly: Boolean = false`（外部舞台播放只读；当前没有等价状态，宿主默认 false）。
  - `Embedded`：原样——40dp `WallToolsButton` 作播放胶囊 `trailing`。
  - `Standalone`：胶囊不带 trailing；Row 底对齐；右侧 48dp `WallToolsStandaloneButton`（点按开合面板、向左滑 `LocalAppChrome.openSearch` 打开命令面板），其正上方 40dp `WallLocateButton`（与 major `.lattice-tools.has-above` 一样右对齐、间距 12）。面板/浮岛底边让开工具钮（+ 定位钮）：`nav + 8 + 48 + 16`（无定位）或 `+ 12 + 40`（有定位）。
  - 外侧加横屏挖孔左右安全区（`WindowInsets.displayCutout.only(Horizontal)`）；Dock 的 `endInset = 16dp + 右侧挖孔宽度`，与按钮右缘对齐。
  - 快捷排「主题」接现有 `ThemeViewModel`（`generateCurrentSongTheme` + `generation.generating`）；队列行点击改接 `PlayerViewModel.playQueueAt`（新方法，见下）。
  - 队列行「下一首 / 移到末尾 / 移除 / 清空 / 拖拽」全部走现有 `PlayerViewModel`（`moveToNext / moveToEnd / removeAt / clearQueue / reorder`）。
  - 存为本地歌单：`PlaylistViewModel.create(name) { id -> addEntries(id, refs) }`；`refs` 由队列 `Track` 生成：`OnlineTrackUri.parse(uri)` 成功的走 `PlaylistEntryRef.Online`（带歌名/歌手/专辑/封面/时长/平台附加数据），本地曲走 `PlaylistEntryRef.Local(id)`；解析不出且 id 以 `online:` 开头的没有来源、不进歌单（`canSaveQueue` 需至少一条可存）。
  - `WALL_HELP_ROWS` 增加「定位正在播放 / 点按定位钮」「打开命令面板 / 左滑工具钮」。
- `ui/feature/walltools/WallToolsDock.kt`
  - 新增参数：`onMoveToEnd`、`onMove`、`themeBusy`、`canGenerateTheme`、`onGenerateTheme`、`canSaveQueue`、`onSaveQueueAsPlaylist`、`queueReadOnly`、`endInset`。原有参数语义不变。
  - 宽度统一由 Dock 计算（`min(296, 视口宽 - 16 - endInset)`）并传给面板/浮岛；原 Panel/Island 各自再扣一次 32 的宽度偏差一并修掉（窄屏时面板不再比 major 窄 16dp）。
  - 小高度 / 横屏：`topReserve = max(48, 状态栏 + 12)`；`stackMax = 视口高 - bottomInset - topReserve`；浮岛开着时先给面板留出浮岛最小高 112 + 间距，溢出的高度由面板内部滚动承担；浮岛在本列剩余空间内压缩（`weight(fill = false)` + 自身 112 下限），不会被顶出屏幕。
  - 键与焦点：打开时焦点进 Popup 根（Esc 关面板；系统返回走 Popup 的 `onDismissRequest`）；浮岛内部（拖拽 → 命名 → 搜索 → 清空待确认）先在浮岛根的 `onPreviewKeyEvent` 里消费 Esc，不关面板。
  - 队列浮岛重做（`WallToolsQueueIsland`）：
    - **搜索**：头部放大镜把标题行换成 `FoliaTextField`（自动聚焦），对标题 / 歌手 / 专辑做小写多词全匹配；按队列下标映射行动作，禁止拖拽；搜索词变化回到顶部，关闭后把当前曲滚回中间；搜索框 Enter 播第一首匹配；关闭按钮。
    - **存为歌单**：头部软盘进内联命名框（`FoliaTextField`，Enter 提交，空名不提交，× 取消）；保存结果由 `HomePlayerBar` 弹 Toast；只读 / 队列空时不画。
    - **拖拽排序**：手柄长按后拖动（major 的 4px 门槛由长按阈值覆盖）；落点 = 指针相对列表视口所在行，越界夹到首/末行；其余行按 `queueRowShift` 让位并 140ms 动画；被拖行跟随手指；指针在上下 32dp 内每帧自动滚 12dp 并重算落点；松手按队列下标调 `onMove(from, to)`（`PlayerViewModel.reorder`，语义 = 移动完成后所在下标，已核对 `CrossfadeEngine.reorder`）；落点变动 / 生效都经 live region 播报「已移到第 N 首」。拖拽中 Esc 只撤拖拽；搜索/只读没有手柄。
    - **只读态** `readOnly`：只能点行播放；没有手柄、保存、清空、行操作；头部挂锁图标与原因描述。
    - **行操作**：下一首播放、移到末尾、从队列移除；正在播放的一行只有「移到末尾」（不能移除 / 下一首，对应 major 的保护）。
    - **清空**：3 秒两步确认（第一次点变「再点一次清空」强调色胶囊并播报；400ms 内连点不算确认）；队列空自动复位。
    - **键盘 / 可访问性**：行主按钮可聚焦（`FoliaTextField` 之外的 `clickable` 默认 Enter/Space 语义），Enter 播、Delete 移除（只读 / 当前行也消费）、Alt+↑↓ 挪一位；当前行 `stateDescription = "正在播放"`；手柄 / 头部按钮 / 行操作都有中文可访问名；`liveRegion = Polite` 的隐藏 1dp 文本承担 aria-live 播报。
    - 高度 `2 + 36 + min(n, 8) × 40`、最小 112（与 major `queueIslandHeight` 同）；列表 `weight(1f)`，外部压缩时自己滚动。
  - 新增公开组件：
    - `WallToolsStandaloneButton`（48dp 独立圆钮；左滑手势在 pointer Initial pass 上接管，横滑超过 touchSlop 才接管、向左 36dp 且横向占优触发，拖时按钮跟手最多 44dp、背后露出 96dp 滑轨 + `Command` 图标；接管后消费移动以取消内层 `FoliaIconButton` 的点按）。
    - 原 `WallToolsButton`（内嵌 40dp）保留。
- `ui/feature/walltools/WallToolsPanel.kt`
  - 快捷排按 major 固定顺序 6 列：洗牌 / 主题 / 队列 / 去处 / 播放器 / 设置（缺的留空）；主题格 `busy` 时图标呼吸、不可再点、`keepOpen`；其他格 `keepOpen` / 动作后收起面板逻辑不变。
  - 新增 `themeBusy`、`canGenerateTheme`、`onGenerateTheme`、`maxHeight` 参数；面板改为 `fillMaxWidth`（宽度由 Dock 给），`maxHeight` 时内部 `verticalScroll`。
  - 其余（音量、墙面外观/透光循环、叠色、开灯关灯、操作提示）保留原实现。
- `ui/PlayerViewModel.kt`（范围外的最小接口）
  - 新增 `fun playQueueAt(index: Int) = queueController.playAt(index)`：队列浮岛点行播放用（队列下标；不重装队列、不退出 FM）。原有 `playAt` 是曲库下标、`playQueue` 会重装队列，都不适合。
- `ui/feature/bravais/BravaisCard.kt`、`BravaisStage.kt`（隐藏管理的最小视觉，Lead 安排）
  - `BravaisCardUi` 新增 `val dimmed: Boolean = false`；Stage 的 `BravaisTileFace` 对 `dimmed` 的磁贴整张去饱和（ColorMatrix saturation 0，经 saveLayer）+ 0.45 alpha。供首页「管理隐藏 / 批量未选中」投影使用；布局不动。

## 2. 屏幕接线（已完成最小接线）

`HomePlayerBar` 默认 `Embedded`，Lattice 不改；Bravais 墙的 4 个屏幕已按 Lead 安排由 chrome-tools 先做最小接线（只加参数 / imports / 空态让位，业务逻辑留给 home-seam、collection-parity）：

- `BravaisHomeScreen.kt`：`val wallLocate = rememberBravaisWallLocateState()`；`val playerViewModel = hiltViewModel()` + `snapshot.map { it.currentTrack }.distinctUntilChanged()`（只在换歌时 recompose，不跟播放进度刷整面墙）→ `hasCurrentSong`；`BravaisHomeSurface(..., wallLocate, hasCurrentSong)`；`HomePlayerBar(..., wallToolsMode = Standalone, wallLocate, padding horizontal 16 / vertical 8)`；删掉 `isEmpty -> FoliaEmptyState`（只留 Loading，空态由空墙大字 + 缝状态承担，避免叠字；home-seam 后续可在缝里补「重新扫描」等）。
- `BravaisHomeSurface.kt`：新增 `wallLocate`、`wallHint`、`hasCurrentSong` 参数；`resolvedWallHint`：`totalCards` 空时按当前组给兜底文案（online → 未连在线平台；local / 无组 → 未导入本地；Folia → 不画；过滤后为空不画），传了 `wallHint` 则用宿主给的（home-seam 可按真实登录 / 过期原因覆盖）；`BravaisStage(..., wallLocate, wallHint, onBack = if (hasCurrentSong) onOpenPlayer else null, backContentDescription = "回到播放页")`。
- `BravaisCollectionScreen.kt` / `BravaisPlaylistScreen.kt` / `BravaisExploreScreen.kt`：`val wallLocate = rememberBravaisWallLocateState()`；`BravaisStage(..., wallLocate = wallLocate)`；`HomePlayerBar(..., wallToolsMode = HomePlayerBarToolsMode.Standalone, wallLocate = wallLocate, padding horizontal 16 / vertical 8)`；不传 `wallHint`（各自的 `FoliaEmptyState` 保留）。
- `LatticeScreen.kt`、网格 `HomeScreen.kt`、`CollectionScreen.kt`：无需改动（默认 Embedded，不传 wallLocate）。
- 接口名与包：`HomePlayerBarToolsMode { Embedded, Standalone }` 在 `dev.folia.player.ui.screen.home`；`BravaisWallLocateState` / `rememberBravaisWallLocateState()` / `BravaisWallHint` / `BravaisWallHintOverlay` 在 `dev.folia.player.ui.feature.bravais`。

## 3. 验证

- `./gradlew :app:compileDebugKotlin --offline`：**通过**（Lead 在主工作区跑通，日志 `/root/workspace/changed-compile3.log`：`BUILD SUCCESSFUL in 4m 24s`）。首轮编译暴露并由 Lead 修掉的接口差异：
  - 本版 Compose 的 `LayoutCoordinates` 没有 `rootToLocal`：`listViewportY` 改为 `list.localPositionOf(handle, pointer).y`；`graphicsLayer` 里 `translationY` 与同名的局部变量重名，写成 `this.translationY = translationY`；
  - `InfiniteTransition.animateFloat` 是扩展函数：`WallToolsPanel.kt` 补 `import androidx.compose.animation.core.animateFloat`；
  - `FoliaIcons.kt` 里另一任务的图标 `Undo2/Redo2/ArrowUpNarrowWide/ArrowDownWideNarrow` 在该版本 lucide 图标库不存在（不在本任务范围，已由对应负责人/Lead 处理）。
- 最终整合验证（2026-12-23）：`:app:compileDebugKotlin :app:compileDebugUnitTestKotlin :domain:test` 全部通过；
  `:domain:test` 893 tests / 0 failed；`WallToolsDock` 遮罩的无障碍修正与定位 `attempt/status` 调整已包含在最终编译中。
- 运行时 / 真机截图：**未验证**（无可用设备通道；Robolectric 在 aarch64 不支持，x86_64 qemu 用户态 JVM 也启动失败，见 21 号 §8）。
  拖拽排序、左滑手势、面板高度压缩、定位展开 / 居中、空墙大字、首页返回的视觉与手势手感均需 x86_64 / 桌面出图或真机走查。
- 定位：`BravaisStage` 已按 `attempt` 展开当前卡；找不到时写 `BRAVAIS_LOCATE_NOT_HERE` 到 `BravaisWallLocateState.status`，
  集合 / 歌单缝的状态行已接；定位前集合 / 歌单会清当前过滤。首页当前页没有当前曲时不画定位钮。
- 逻辑自查：`reorder(from, to)` 语义对照 `CrossfadeEngine.reorder`（removeAt + add(to)）；`QueueController.playAt` 语义对照接口注释（`playQueueAt` 直接调用它）；Android 图标 `Lock / Save / GripVertical / ListEnd / Trash2` 走 `Lucide.*`；`FoliaIconButton` / `FoliaTextField` / `FoliaButton` / `FoliaSlider` / `FoliaSegmented` / `FoliaToggle` 均走 kit。

## 4. 已知差距 / 风险

1. **只读态没有真实信号**：Kotlin 端没有 major 的 `activePlaybackContext === 'stage'` 等价状态。浮岛与 `HomePlayerBar` 保留 `queueReadOnly/readOnly` 参数与完整只读 UI，但 `HomePlayerBar` 目前固定传 false；若以后有外部舞台播放状态，在 `HomePlayerBar` 调用处接入即可（不为此另造全局状态）。
2. **存歌单的提示**：现有 `PlaylistViewModel` 没有「存队列为歌单并返回结果」的合并接口。当前用 `create` + `addEntries`，成功提示由 `HomePlayerBar` 弹 Toast；但 `PlaylistViewModel` 自身的 `message` 仍会被首页的 `PlaylistActionsHost` 消费并再弹 Toast（首页可能连续弹「已新建歌单」「已加入 N 首」「已存为歌单」）。建议后续在 `PlaylistViewModel` 加合并方法（如 `saveQueueAsPlaylist(name, refs)` 返回结果 / 单独 message 键），或让 `PlaylistActionsHost` 支持静默。保存是乐观提示（创建/写入失败时不重试、不纠正 Toast）。
3. **弹出层的限制**：面板/浮岛在 `Popup(focusable)` 里，打开时整屏被 Popup 覆盖；此时右下工具按钮在遮罩之下，点它等于点外部关闭（不会「点开/收起」切换），面板打开时也无法在按钮上左滑开命令面板。major 的按钮在 root 内保持可点。要完全对齐需把面板/浮岛改为非独立窗口的 overlay（会牵动各屏布局），本轮未做。
4. **返回键 / Esc 分层**：硬件 Esc 在浮岛内按「拖拽 → 命名 → 搜索 → 清空待确认 → 面板」逐级消耗；但系统返回键由 Popup 直接收起整个面板（关搜索/命名/清空待确认不保留），因为 Compose Popup 的返回不走 Activity 的 `BackHandler`。需要逐级返回时后续可把 Popup 换成同层 overlay 或 `Dialog` + BackHandler 组合。
5. **定位**：已按 attempt/status 做墙面定位：当前曲不在墙上时按钮可点，Stage 写「这里没有正在播放的歌」到状态行；集合 / 歌单定位前清过滤。仍没有 major 的全局定位器 store（跨页等待 / 列表未读完的「尚未读完」状态行）；探索缝暂未显示这句状态文字。
6. **队列浮岛拖拽**：用长按（`detectDragGesturesAfterLongPress`）进入拖拽，major 是按下后移动 4px 即开始；拖拽时没有「从边缘区开始拖则先抑制那一侧自动滚动」的细节（顶/底行起拖会立刻尝试自动滚，滚到尽头自然停）；没有悬停态（触屏上行动作与手柄常显）；键盘 ↑↓ 在行间移焦未做（Tab 可移焦，Enter 播放、Delete 移除、Alt+↑↓ 挪位已做）；没有 major 的「被拖歌曲中途被移除 / 队列变化按 song key 复核」——松手只校验下标仍在范围内。
7. **主题格**：只用 `ThemeViewModel` 的 `generation.generating` 做忙碌态与禁用；生成成功 / 失败的具体提示不在墙上面板显示（错误只在设置/主题园可见，`ThemeViewModel._generation.error` 未在面板提示）。
8. **空墙说明**：`BravaisWallHint` 只在 `items` 为空且传了 `wallHint` 时显示；首页已移除与它重叠的 `FoliaEmptyState`（只留 Loading），空态由空墙大字 + 缝状态承担；`BravaisHomeSurface` 目前按组兜底给 hint（未连在线平台 / 未导入本地，不区分登录过期 vs 未登录；home-seam 可按真实原因覆盖 `wallHint` 并用登录状态决定是否显示「连接在线平台」）。`text-wrap: balance/pretty` 未实现；`max-width: 28em/30em` 用 448/480dp 近似；竖缝/横缝取边跟随由 Compose 帧更新（与 major 每帧写 left/top 等价）。
9. **HomePlayerBar 水平留白**：四个 Bravais 屏幕已统一 `horizontal = 16dp`（`FoliaSpacing.lg`），与 Dock 右留白 `16 + 挖孔` 对齐；若以后有屏幕用 12dp，面板/浮岛会比工具按钮靠右 4dp（不精确但不遮挡）。
10. **Lattice / 网格**：默认 `Embedded`，没有定位钮，不受本轮改动影响；`WallToolsQueueIsland` / `WallToolsDock` / `WallToolsPanel` 的签名变化只影响 `HomePlayerBar` 内部调用点。若别处（探针 / 测试）直接调用 `WallToolsDock`，需要补新参数（都有默认值，`onMove` / `onMoveToEnd` 为必填——目前仅 `HomePlayerBar` 调用）。
