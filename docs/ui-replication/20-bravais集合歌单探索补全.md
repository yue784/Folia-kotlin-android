# 20 · Bravais 集合 / 歌单 / 探索补全记录

> 日期：2026-12-23
> 范围：`docs/ui-replication/18-bravais墙面重构-major对齐记录.md` §5 中集合 / 歌单 / 探索的缺口
> 参考：`chthollyphile/folia-major` 0.8.4（`BravaisCollection.tsx`、`BravaisSeamCollection.tsx`、`BravaisSeamFormView.tsx`、`bravaisFormModel.ts`、`useBravaisCollectionForms.ts`、`bravaisDeleteSession.ts`、`useBravaisDeleteMode.ts`、`BravaisListPanel.tsx`、`BravaisTileQuickActions.tsx`、`BravaisFocusCardBody.tsx`、`BravaisHomeExplore.tsx`、`bravaisSeamTarget.ts`、`bravaisCollection.css` 等）
> 说明：18 号记录未被本文件覆盖；Chrome / 首页 / 弹窗迁移的记录各自在 19 号与对应文档中。

## 1. 本轮完成项

### 1.1 缝的表单态（`BravaisSeamFormView`）
- domain `BravaisSeamVariant` 新增 `FORM`；`resolveTarget(surface != HOME, formOpen = true)` 返回 `FORM / 竖缝 X / 300dp`，`axisFor(FORM)` 固定 X（对应 major `bravaisSeamTarget.ts` 的 `form` 分支）；`BravaisSeamTest` 新增「表单态总是竖缝 300」用例（含表单优先于面板、首页不占整条缝）。
- `BravaisCollectionSeam.kt` 新增 `BravaisSeamFormUi`（`Rename` / `ConfirmDelete` / `PickPlaylist`）与 `SeamFormView`：在缝内渲染标题、说明、输入框、可选歌单列表、新建歌单输入、错误行；按钮走 `SeamActionButton`（44 高 / 15sp，主按钮 16% 底，删除确认主按钮 26% 错误色底，对应 major `.is-danger.is-primary`）；输入框复用 kit `FoliaTextField`，不另画控件。
- 歌单页（`BravaisPlaylistScreen`）：
  - 「重命名」→ 缝内 `Rename` 表单，提交调用 `PlaylistViewModel.rename`；空名在表单内提示、不提交。
  - 「删除歌单」→ 缝内 `ConfirmDelete` 表单（说明「删除后不能恢复」），确认后调用 `PlaylistViewModel.delete` 并离开这一层；不再走全屏 / 弹窗确认。
  - 「加入歌单」→ 缝内 `PickPlaylist` 表单（选已有歌单 / 新建歌单），把当前歌单的条目引用整批 `addEntries` 到目标歌单；新建输入框在同一个表单内展开，返回 / Esc 先收起新建再撤销整个表单（`formCreating` 由宿主管理，对应 `bravaisFormModel` 的 cancel）。
  - 「我喜欢的音乐」不提供重命名 / 删除（仓储对收藏歌单的 rename 会忽略，避免假动作）；加入歌单仍可用。
  - 返回键阶梯：表单 → 删除模式 → 列表面板 → 过滤 → 折叠恢复 → 离层（对应 major Esc 阶梯，Stage 左上角返回同样先撤销表单）。
- 集合页（`BravaisCollectionScreen`）：「⋯」菜单新增「加入歌单」→ 缝内 `PickPlaylist` 表单，把集合当前（未过滤）整列写入目标歌单；在线集合按 `OnlineSong` 写在线引用，本地集合写本地引用。
- 每日风格的 `pick-daily-style` **未做**：Kotlin 数据层没有 `dailyStyleGroups / dailyStyleSelection / setDailyStyle`（见 §2）。

### 1.2 收藏 / 加入歌单快捷按钮（聚焦卡右上角）
- `BravaisCollectionScreen` / `BravaisPlaylistScreen` / `BravaisExploreScreen` 的曲目卡设置 `canCollect = true`、`canSaveToPlaylist = <有数据能力>` 并接上 `BravaisStage.onCollectItem / onSaveToPlaylistItem`（`BravaisFocusCard` 原有按钮 + `FoliaIconButton` 不变）。
  - 集合：本地曲目都能保存；在线集合只有能从 `OnlineCollectionViewModel.songOf` 还原出平台歌（能写回在线引用）时才给星标，不能还原时保持 `false`，不假装本地歌。
  - 歌单：本地 / 在线条目都能保存；写入时按条目引用类型选择 `PlaylistAddTarget.Local` 或 `PlaylistAddTarget.Online(entry.toOnlineSong())`。
  - 探索：只有歌曲卡（`ExploreItem.Song`）给两个按钮；集合卡保持 `false`。
  - `BravaisFocusCard` 增加 `!card.unavailable` 门槛（对应 major `BravaisTileQuickActions` 只给 `kind === 'track' && !unavailable`）。
- 动作真实接线、复用现有弹窗/存储：
  - 「收藏到速记簿」：屏幕内复用 `ScratchpadSheet` + `PlayerViewModel.scratchpadNotes/noteFlow/saveNote`；探索里的在线歌按 `online:平台:媒体 id` 生成显示曲目写速记，与播放队列的 Track id 同一规则。上层可通过可选参数 `onCollectTrack` / `onCollectSong` 接管。
  - 「收藏到歌单」：屏幕内复用现有 `PlaylistPickerDialog` + `PlaylistViewModel.add/create`；上层可通过 `onSaveToPlaylist` / `onSaveToPlaylistSong` 接管。写入结果（已加入 / 已在歌单 / 已新建 / 重复数）由 `PlaylistViewModel.message` 经 Toast 反馈；集合 / 探索页新增对同一条 message 的收集与清理。
- 状态说明：major 的两颗快捷按钮本身**没有持久「已收藏」active 态**（点击即打开速记簿 / 歌单选择器）；本轮保持同样语义，不伪造星标点亮。在线歌单 / 专辑的「收藏星标（订阅）」见 §2。

### 1.3 歌单删除模式（`bravaisDeleteSession` / `useBravaisDeleteMode`）
- 位置：歌单页「⋯」菜单「移除歌曲」/ 列表面板底部「移除歌曲」进入；进入时打开列表面板（若原本收起），记住进入前面板是否已开，退出时只收起自己打开的面板。
- 行为：
  - 进入后墙与列表的歌曲卡带 `removable`（磁贴右上角 X 由 `BravaisStage` 现有 `onRemoveItem` 驱动；行末 X 由 `BravaisCollectionSeam` 面板行渲染），点磁贴不展开聚焦卡、双击照常播放（Stage 现有语义）。
  - 按 X 只记进草稿（条目 key），被移出的条目立刻从墙 / 列表 / 元数据计数隐藏；草稿去重；再移出时清空 redo。
  - 面板模式栏（`BravaisDeleteModeUi`）：标题 + 「已移出 N 首 / 提示」+ 撤销（`FoliaIcons.Undo`）+ 重做（`FoliaIcons.Redo`）+ 完成（`FoliaIcons.Check`）；按钮走 `SeamIconButton` / `SeamActionButton`。
  - 视图「完成」→ `exitDeleteMode`：草稿成为一批提交，调用新增的 `PlaylistViewModel.removeEntries(playlistId, entryKeys, onDone)`（逐条 `repository.removeEntry`，全部完成后刷新详情并弹「已移出 N 首」；单条汇总提示走 `_message`）；提交期间这批 key 留在 `committingKeys` 里继续隐藏（成功时刷新后自然消失，失败由仓储异常时 `finally` 放开并在下一次刷新重新显示）。`onDone` 在写入与刷新后回调，放开 `committingKeys`。
  - 退出路径：模式栏「完成」、菜单「完成移除」、Esc / 返回键（不离开这一层）、面板返回 / 折叠（关闭面板并提交）、Stage 左上角返回（提交后离层）、进入前已开面板时退出保留面板；面板关闭即退出并提交（与 major 的 effect 一致）。
  - 删除模式中聚焦卡不展开，故 `focusMenu` 不返回「从歌单移除」；退出后恢复。
- 数据能力边界：只移出歌单条目，不删本地文件、不动曲库、不动播放队列；未提供「集合 / 专辑」删除模式（本地文件删除、在线歌单条目移除在本端仓库没有接口，未做假按钮）。

### 1.4 重新拉取 / 补页 / 排序
- 重新拉取（集合 / 每日推荐 / 在线歌单）：元数据行是按钮（`BravaisMetaReloadUi`，计数 + 刷新图标，对应 major `BravaisSeamMetaLine`）；在线集合调用新增的 `OnlineCollectionViewModel.refresh(providerId, playlistId)`：**保留旧曲目、不进入整屏 loading**，成功后替换为新一批并结束 `refreshing`，失败保留旧内容并结束 `refreshing`；`BravaisCollectionScreen` 的 pending 读 `state.refreshing`，不卸载屏幕、不丢缝状态。`reload` 语义不变（首载 / 错误重试用），`CollectionSurfaceHost` 未改。
- 补页：
  - 探索：`ExploreViewModel.loadMore(sectionId)` 在选中分区变化时（含首次进入）自动触发一次；分区末尾有 `moreCursor` 时追加一页（原有 `onSelectTab` 的调用合并到 `LaunchedEffect(selected?.id)`，避免重复）。
  - 集合 / 歌单：本端没有游标 / 分页接口（在线集合一次拉 1000 首、本地与歌单一次全读），未做假「加载更多」。
- 本地文件夹排序：集合为 `FOLDER` / `ALL_SONGS` 时在列表面板显示排序工具（`FoliaSelect` 排序项 + 升 / 降序图标 `ArrowUpNarrowWide` / `ArrowDownWideNarrow`），写回与宿主共用的 `local_track_sort_field` / `local_track_sort_direction` 设置；`BravaisCollectionScreen` 同时按同一规则排 `resolved`，保证立即生效。专辑 / 歌单保持原有顺序，不显示排序工具。
- 探索「换一批」：`ExploreViewModel.reload` 已有；刷新中（`state.refreshing`）把换一批按钮置灰，避免连点。
- 日期步进 / 每日风格：见 §2。
- 专辑 / 歌手海报（-10°）：见 §2。

### 1.5 其他对齐 / 修复
- 聚焦卡右上角：收藏 / 收藏到歌单 / ⋯ 仍走 `FoliaIconButton`（44dp、圆角 12、深色 38% / 日光 78% 底）；标题（44 / 48–82、76% 宽、2 行）、歌手·专辑·时长行（17sp、gap 6×10、上边距 7）、动作行（gap 8、上边距 26）与 major `bravais.css` 的数值一致；`topSafeDp` 继续按状态栏下移。
- 「已在队列」：歌单页 `items` 之前没有传 `queueTrackIds`，本轮补上（集合 / 探索原本已传），聚焦卡的「✓ 已在队列 / 加入队列」在三个屏幕都由队列 id 驱动，未回退。
- 过滤输入位图标从 `Tune` 改为 major 的 `ListFilter`（`BravaisSeamCommon.SeamFilterField`）。
- 定位钮接线：三个屏幕都按 Chrome 负责人接口创建 `rememberBravaisWallLocateState()`，同时传 `BravaisStage(..., wallLocate = ...)` 与 `HomePlayerBar(..., wallToolsMode = HomePlayerBarToolsMode.Standalone, wallLocate = ...)`；`horizontal = 16dp / vertical = 8dp`。集合 / 歌单 / 探索空态仍用 `FoliaEmptyState`，不传 `wallHint`。
- 图标：`FoliaIcons` 新增 `Undo` / `Redo` / `ArrowUpNarrowWide` / `ArrowDownWideNarrow`（`Undo2` / `Redo2` / `ArrowUpNarrowWide` / `ArrowDownWideNarrow`）。
- 歌单页不再使用 `PlaylistNameDialog` / `FoliaConfirmDialog`（改名 / 删除确认改成缝内表单）；`AddTracksDialog`、`PlaylistTrackEditorDialog`、`PlaylistExportDialog`、`PlaylistPickerDialog` 仍按原样复用（迁移归弹窗记录 / dialogs-kit）。

## 2. 补全后的状态（2026-12-23 更新）

> 本节原列的「海报 / 收藏星标 / 弹窗 / 面板定位 / 速记簿」已在后续轮次补齐或改由其它记录覆盖；
> 保留结构性差异，不再保留已完成的旧缺口。

### 后续已补（详见 18 / 21）
- **专辑 / 歌手海报（−10°）**：`BravaisSeamVariant.POSTER` + `BravaisSeamSpec.posterWidth/posterOpenWidth`；
  `BravaisSeamPoster`（凝彩纸、斜贴封面、深色标题块、热门曲目）；专辑集合默认 FULL 海报（surface=ARTIST → −10°），
  歌手集合在 Bravais 主题下也走 `BravaisCollectionScreen` 海报；`CollectionSurfaceHost` 仅网格主题保留 `ArtistCollectionScreen`。
- **真实喜欢星标**：`PlayerViewModel.toggleFavorite(track)` / `ensureLikesLoaded(track)`；`BravaisStage` 的
  `likedCardIds / canLikeItem / onLikeItem` + 聚焦卡第三颗心，集合 / 歌单 / 探索接真实 `favoriteIds`（平台不支持或离线不点亮）。
- **弹窗**：`AddTracksDialog`、`PlaylistTrackEditorDialog`、`PlaylistImportDialog`、`PlaylistPickerDialog`、`CommandPalette`、
  `LoginWindow` 已迁到 kit / FoliaSheet（见 18 §2.6–2.7、21 §4）；歌单页不再用旧改名 / 删除弹窗。
- **收藏到速记簿 / 歌单**：三个屏幕的 `onCollect* / onSaveToPlaylist*` 用现有 `ScratchpadSheet` / `PlaylistPickerDialog`
  兜底，可选回调仍保留给上层；聚焦卡「已在队列」/ `queueTrackIds` 已修。
- **分页 / 补页**：探索选中分区自动 `loadMore`、换一批 `refreshing` 置灰；在线集合重拉 `refresh` 保留旧曲目。
- **面板行定位**：`BravaisStage` 已有 `wallLocate`；集合 / 歌单 / 探索定位前清过滤、不在墙时由 Stage 写「这里没有」状态行。
  面板行单击仍是播放（没有改成「单击定位 / 双击播放」），因为这个交互会改变现有面板点击手感。

### 仍存的结构性差异
1. **每日推荐日期步进与每日风格**：本端 `OnlineRecommendationProvider.dailySongs()` 没有日期 / 风格参数，
   `OnlineMusicFacade` 也没有 `dailyDate / dailyHistoryDates / dailyStyleGroups` 等接口；不做假日期 UI。
2. **在线歌单 / 专辑订阅星标**：`OnlineMusicFacade` 没有 subscribe / unsubscribe 接口；只有歌曲 like 有真实通道，
   已在聚焦卡接好；集合级星标不做假状态。
3. **集合级「收进速记簿」**：本端速记簿是「每首一段文本 + 标签」，没有整列收进语义；保留单曲收藏到速记簿。
4. **在线集合的移除 / 取消收藏 / 平台歌单管理**：没有平台写接口；不做假按钮。歌单删除模式只作用于本地歌单草稿。
5. **上层回调统一**：`onCollect* / onSaveToPlaylist* / onReload` 可选参数仍保留；`MainActivity` / `CollectionSurfaceHost`
   未统一接管，当前由屏幕内复用应用现有弹窗，功能可用。
6. **提交后撤销**：撤销 / 重做只作用于退出删除模式之前的草稿；提交后不能撤销（与 major 一致）。
7. **视觉验证**：本机 aarch64 无 Robolectric native，真机/截图未核对；表单 `top=76dp` 叠加安全区后需真机确认。

## 3. 修改文件清单

- `domain/src/main/kotlin/dev/folia/domain/model/BravaisSeam.kt`：`BravaisSeamVariant.FORM`、`axisFor`、`resolveTarget` 表单分支。
- `domain/src/test/kotlin/dev/folia/domain/model/BravaisSeamTest.kt`：表单态竖缝 300 用例。
- `app/src/main/kotlin/dev/folia/player/ui/feature/bravais/BravaisCollectionSeam.kt`：表单 UI + 渲染；面板删除模式栏 / 行 X / 底部移除入口；元数据重新拉取；本地排序工具；面板列 key；表单 / 删除 / 排序 / reload UI 模型。
- `app/src/main/kotlin/dev/folia/player/ui/feature/bravais/BravaisSeamCommon.kt`：过滤输入位图标 `ListFilter`；`SeamActionButton` 增加 `danger`。
- `app/src/main/kotlin/dev/folia/player/ui/feature/bravais/BravaisFocusCard.kt`：快捷按钮 `!unavailable` 门槛。
- `app/src/main/kotlin/dev/folia/player/ui/screen/home/BravaisCollectionScreen.kt`：收藏 / 歌单快捷动作与内部弹窗兜底、加入歌单缝内表单、在线重新拉取（`refresh`）、本地文件夹排序、队列 id 传参、`onReload / onCollectTrack / onSaveToPlaylist` 可选参数。
- `app/src/main/kotlin/dev/folia/player/ui/screen/home/BravaisPlaylistScreen.kt`：缝内改名 / 删除确认 / 加入歌单、删除模式（草稿 + 撤销 / 重做 / 完成提交）、收藏 / 歌单快捷动作与内部弹窗兜底、已在队列补 `queueTrackIds`、返回阶梯、定位接线。
- `app/src/main/kotlin/dev/folia/player/ui/screen/home/BravaisExploreScreen.kt`：收藏 / 歌单快捷动作与内部弹窗兜底、选中分区补一页、换一批 refreshing 置灰、定位接线。
- `app/src/main/kotlin/dev/folia/player/ui/icons/FoliaIcons.kt`：`Undo` / `Redo` / `ArrowUpNarrowWide` / `ArrowDownWideNarrow`。
- `app/src/main/kotlin/dev/folia/player/ui/feature/playlist/PlaylistViewModel.kt`：`removeEntries(playlistId, entryKeys, onDone)`。
- `app/src/main/kotlin/dev/folia/player/state/collection/OnlineCollectionViewModel.kt`：`State.refreshing`、`refresh(providerId, playlistId)`。

与其它负责人的边界：未改 `BravaisStage.kt`、`HomePlayerBar.kt`、`BravaisSeamModels.kt`、`BravaisCard.kt`、`BravaisHome*`、`ui/kit/**`；`BravaisCard.kt` 里的 `canCollect / canSaveToPlaylist` 由首页负责人维护，本轮直接使用。

## 4. 验证

- 最终整合验证（2026-12-23，Lead 复跑）：
  - `:app:compileDebugKotlin :app:compileDebugUnitTestKotlin :domain:test` **全部通过**（最终日志 `round7.log` / `round8.log`）。
  - `:domain:test` **893 tests / 0 failed / 0 skipped**；`BravaisSeamTest` 19 个用例（含表单 / 海报 / 横屏规则）。
  - 专辑海报、真实喜欢星标、面板定位清过滤、`createWithEntries` 合并提示已在后续轮次接入并编译通过（见 21 号）。
  - Debug APK / 截图 / 真机交互未验证（Robolectric aarch64 不支持，x86 qemu 也启动失败；见 21 §8）。
- 本轮自检的静态风险点（若编译报错优先看）：
  - `BravaisCollectionSeam.kt`：`ColumnScope.SeamFormPickPlaylist` 扩展函数、`FoliaTextField(onDone = ...)`、`FoliaSelect(contentDescription = ...)`、`SeamActionButton(danger = ...)`。
  - `BravaisPlaylistScreen.kt`：`rememberSaveable { mutableStateOf(arrayListOf<String>()) }`、`PlaylistEntryRef.Online.toOnlineSong()`、`PlaylistViewModel.removeEntries` 回调。
  - `BravaisExploreScreen.kt`：`ScratchpadSheet` 的在线曲目显示 Track 转换、`refreshEnabled` 属性。
  - `FoliaIcons.kt`：新图标使用全限定名 `com.composables.icons.lucide.Undo2` 等；若顶层 import 重复只会是 unused 警告。
- 手动走查建议：歌单页 → 改名（空名 / 保存）/ 删除确认（先取消再确认）/ 加入歌单（新建）；移除歌曲（X → 撤销 → 重做 → 完成；滚出面板提交中不闪回）；聚焦卡收藏到速记簿 / 收藏到歌单（Toast）；集合在线歌单元数据重新拉取不整屏 loading；本地文件夹面板排序；探索选中分区加载更多 / 换一批置灰；三个屏幕定位钮。
