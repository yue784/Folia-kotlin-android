# 22 · 网格主题（Grid suite）· 对齐 major 0.8.4 记录

> 日期：2026-12-25
> 参照：`chthollyphile/folia-major` v0.8.4（`src/library/suites/grid/**`、`src/components/shared/pillChrome.ts`、`src/components/modal/settings/{kit,pages/HomePage.tsx,pages/pictures.tsx,GridViewSettingsSection.tsx}`）
> 基线：Kotlin `master` @ `75d81d1`（PR66 收尾）
> 范围：网格主题的**首页、集合（六边形墙）、歌手页、目录 GridMap、网格参数设置与相关通用控件**；Bravais 墙面不动。

## 0. 本轮口径

- **唯一视觉/交互基准是 major 0.8.4 的 grid suite**，不再沿用契约 10/11 里基于 sonnet 的近似（旧 `hex` 实现是 Sonnet 版，和 major 已有差异）。
- 用户明确：**可以按比例缩小布局来做 Android 适配**，不要求绝对照抄；绝对照抄在手机上会导致看不到、点不到。因此：
  - 优先使用 major 自己的响应式分支（如 Grid3D 的 `<960` 紧凑档、Grid3DSlider 的容器宽高断点）；
  - major 没有移动端对应的地方，按视口宽度/高度等比缩放；触控目标不小于 44dp；
  - 不通过改衰减常量、覆盖 `maxDistance` 等「让手机好看」的补丁来适配（本轮把此前的 0.62/0.7 与 maxDistance 覆盖改回 major 出厂值/公式）。
- **控件不自绘**：按钮、开关、输入框、滑杆、菜单、弹窗、加载指示走 `ui/kit`；缺失的通用控件补进 kit，不在各屏私有手写。Canvas 不用于按钮/进度环等控件。
- 不伪造数据、接口、平台或空页；缺能力就不画该按钮/页，并在差异清单里登记。
- 完成标准：`./gradlew :app:compileDebugKotlin :domain:test --offline` 通过；静态审计与对照清单见 `docs/grid-audit/`。

## 1. 源文件映射

| major | Kotlin（本轮） | 状态 |
|---|---|---|
| `home/Grid3D.tsx`、`Grid3DHomeTabs.tsx`、`GridViewTabs.tsx`、`DesktopGrid3DSurface.tsx`、`LocalGrid3DView.tsx`、`FoliaGrid3DView.tsx`、`OnlineGridTabs.tsx`、`NavidromeGrid3DView.tsx`、`HomeNoticePanel.tsx`、`HomeSearchHistory.tsx` | `ui/screen/home/HomeScreen.kt`、`ui/feature/home/**`、`state/home/**` | 进行中（home） |
| `collection/GridView.tsx`、`shared/PolaroidCard.tsx`、`polaroidCardParts.tsx`、`gridViewRestore.ts`、`useFoliaHexViewport.ts` | `ui/screen/home/CollectionScreen.kt`、`CollectionInfoPanel.kt`、`ui/feature/hexgrid/**` | 进行中（collection） |
| `artist/ArtistGridView.tsx`、`GridArtistSurface.tsx`、`ArtistGridInfoCutInPanel.tsx`、`ArtistHeaderPillButton.tsx`、`ArtistPicture.tsx` | `ui/screen/home/ArtistCollectionScreen.kt`、`ui/feature/hexgrid/view/ArtistIntroCards.kt` | 进行中（artist-directory） |
| `directory/GridMap.tsx`、`GridMapBatchPanel.tsx`、`GridMapBatchItemList.tsx`、`gridMapNavigation.ts`、`gridMapCardText.ts` | `ui/screen/home/DirectoryScreen.kt` | 进行中（artist-directory） |
| `components/modal/settings/pages/HomePage.tsx`（GRID 组）、`GridCardsPreview`、`GridViewSettingsSection.tsx`、`utils/hexCardFalloff.ts` | `ui/screen/settings/HomeAndPlaylistPage.kt`、`GridCardsPreview.kt`、`ui/theme/FoliaHexGrid.kt`、`SettingsSchema.kt` | 本轮（lead） |

## 2. 通用组件（ui/kit）

本轮新增（均为 major 公共形态的 Kotlin 端口，供多屏复用）：

- `FoliaPillButton` / `FoliaCircleIconButton`：网格页头、信息面板、侧栏、动作行的胶囊/圆钮；Primary / Glass / Danger / Bare，小号 28、标准 40，保证 44dp 触控热区。
- `FoliaSearchField`：40dp 玻璃胶囊搜索框（首页页头、紧凑档整条搜索层、集合/目录过滤），前置放大镜/加载指示，可替换返回箭头，带 `onFocusChange` / `focusRequester`。
- `FoliaSpinner`：小号加载指示（Material3 `CircularProgressIndicator`，不是 Canvas 旋转弧），替换首页扫描环/集合加载的自绘弧。
- `FoliaSettingsGroup` 扩展 `action` / `preview` / `foot`：对齐 major `Group.tsx`，供设置页「网格卡片」组使用。
- `FoliaCheckbox` 增加 `indeterminate`：目录批选「全选」的三态（全选/半选/未选，半选 accent 20% 底 + 60% 边 + 减号），对齐 major `GridMapBatchPanel`。
- `GridCardSettingsContent`（`ui/screen/settings/GridCardsSettings.kt`）：网格卡片外观控件**唯一实现**，设置页「网格卡片」与命令面板「网格外观」共用，消除两套边界/默认值/控件；命令面板不再手写 Material3 Slider/Toggle 与硬编码范围。

## 3. 参数与默认值

- `grid_view_full_bleed_cover` 默认 `false`；`grid_view_square_card` 默认 `false`（仅全出血时显示）。
- `grid_view_min_card_scale` 默认 **0.45**（0.2–1.1，步进 0.01）；`grid_view_min_card_opacity` 默认 **0.4**（0–1，步进 0.01）。
- `grid3d_card_style` 默认 **card**（`card` / `image`）。
- 设置页「网格卡片」组：实时预览（与墙共用 `computeHexCardFrame`）、卡片样式、全出血、方形、两条衰减滑杆、标题行右端「恢复默认衰减」。仅在生效 suite 为 GRID 时显示。
- 设置搜索仍按 `SettingsSchema` 命中网格卡片项；这些项由 `customRenderedSpecIds` 从通用 SpecList 排除，避免重复控件。

## 4. 本轮改动（施工中，最终以 git diff 为准）

### 4.0 共享与去重（用户红线）
- 首页主题无关投影抽到 `state/home/HomeProjection.kt`：在线平台先后/回退名、标签卡模型、`HomeCardType` 文案与种类、文件夹标题、secondary/summary 文本；`BravaisHomeScreen` 与 grid 首页共用，不再各写一份 `ONLINE_PROVIDER_ORDER` / 标签卡投影。
- 首页新增 `HomeContent.Ready.providerOrder / exploreProviderIds / HomeCard.creator` 都来自真实 `OnlineMusicFacade` 数据（provider 注册表、playlist.creator），两套首页共用。
- 网格外观设置控件合并为 `GridCardSettingsContent`；默认值/边界只留 `FoliaHexGrid` 一处；命令面板回落值也引用它。
- 搜索历史复用 `SettingsRepository` 的 `search_history` + domain `SearchHistory`（首页与搜索页同一份），首页只加读写方法；首页上次组/页用本机键 `last_home_view_tab` / `last_home_section`。
- 集合/歌手/目录共用 `CollectionSurfaceHost` 的 `tracks / orderedCard`、`PlayerViewModel / PlaylistViewModel`、`LocalCollections`、统一 `CoverLoader`；没有为网格另建曲库读取或索引。歌手页的网格外观参数由 host 统一读取透传。

### 4.1 首页（`GridHomeScreen`）
- 旧 `GridHome`/`HomeBody`/`HomeTab`/`LocalSectionTabs` 删除；`HomeScreen` 只负责 grid/bravais 分流，grid 分支委托 `GridHomeScreen`，Bravais 调用参数未动。
- 页头：宽屏三栏（Folia 标题/设置/扫描状态 · 一级组胶囊 · 搜索框 224→288）；<960 紧凑档（导航菜单收组、居中当前组名、搜索钮→整条搜索层、搜索历史面板）；左右留白按 major `px-4 md:px-8`（16/32）；搜索历史/标题都用 kit（`FoliaSearchField`/`FoliaMenu`/`FoliaIconButton`/`FoliaSpinner`）。
- 一级组：Folia / 各真实在线平台 / 本地 / Navidrome（有真实数据才成组，不造空组）；组页签激活件白胶囊滑动、未激活 60% 文字。
- 二级页：Folia 歌单/标签（标签卡来自共享 `buildHomeTagCards`，点开同一个 `ScratchpadSheet`）；在线 歌单/推荐/探索/专辑（按真实数据与 `exploreProviderIds`）；本地 地图 + 文件夹/专辑/歌手（可见性沿用现有设置）；激活项图标+文字、未激活有图标只显示图标、地图与探索为 door。
- 动作：Folia 新建歌单/导入歌单/打开速记簿（标签页只留速记簿）；本地/ Navidrome 刷新；极窄视口动作行 `dense`。**未做「调整歌单顺序」**（无 order 字段/重排接口，不画假按钮）。
- 滑轨：`Grid3DSlider` 的宽+高双条件封面尺寸（192/208/218/312/360）、48 间距、1.2/1.25 峰值、0.5 下限、≥0.15 透明度、上浮 6、z 序、click 非焦点居中/焦点打开、`hasFloatingPlayer` 高度阈值、5 张骨架；`grid3d_card_style=image|card` 两套卡片真实读取（无值按 card）；卡片文字/布局按 major（文件夹路径折叠、在线歌单创建者/摘要、`summary` 字段）。
- 搜索：提交记共享历史（`search_history`，与搜索页同一份），再走现有 `onOpenSearch`；紧凑搜索层 autoFocus、返回先收搜索层。
- 空库：`重新扫描` + 未登录时`登录在线平台`（kit 按钮）；无本地内容时仍保留组与空态。
- 扫描：只有 `scanning` 布尔 → `FoliaSpinner` +「扫描中」胶囊，不伪造百分比。
- 默认/记忆：默认优先在线歌单组，其次 Folia/本地；`last_home_view_tab`/`last_home_section` 与 `remember_home_card_position` 的 `home_focus_<section>` 共用设置存储。
- 账户：底部唯一 `HomePlayerBar`（AccountOrb）；不叠 SwitcherPill；guest/accountless/resolving 面板未做。
- 去重：新增 `GridHomeModel`（只做网格结构）；共享平台顺序/回退名/标签卡/文案/文本在 `HomeProjection`，Bravais 已改用它。

### 4.2 集合页（`CollectionScreen` + `ui/feature/hexgrid`）
- Chrome：单胶囊标题+副标题+开合箭头；`safeDrawing` Top+Horizontal 安全区；窄屏三段 Row / 宽屏居中+两侧 20% 避让；右上只保留在线刷新中的 `GridSyncPill`；**删除**此前的「歌手 / 播放全部」胶囊（播放全部在信息面板，歌手在信息面板/卡片）。
- 背景：第一首曲目封面 `scale 1.1 + 30dp blur` + 0.88/0.82 遮罩；空集/空墙仍可读。
- 卡片 `PolaroidCard`：两套布局按 major（12dp 内边距、full-bleed 描述 0.70 / 专辑时长 0.55、polaroid 左对齐 16sp 4 行 / 0.55/0.35、minHeight 绕中心生长、bg 95% / 边框 5%→焦点 32%）；右下播放+入队 36dp kit 圆钮，按帧 `playOpacity/playScale/queueOpacity` 渐显/渐隐；聚焦卡右上收进速记簿/收藏到歌单；编辑模式 28dp 红叉；播放/暂停/继续；当前播放 2dp accent 描边（Android 保留项）；双击选择去掉；`openWhenFocusedOnCardClick=false`（点卡只居中，播放走右下钮）。
- 信息面板：封面、标题（可改名时铅笔）、计数、专辑艺人、描述、分隔线；按钮按真实回调显隐（播放全部、随机、入队、收藏到歌单（屏内真实写入）、在线重新拉取、改名/编辑/删除/管理曲目/整批速记——宿主传了才画）；短视口动态阈值整面板可滚；底部让出播放条 80dp；面板消费指针不穿透墙。
- 曲目侧栏 `GridTrackPanel`：右下 48dp 列表 FAB（上方 40dp 定位钮）、60dp 行、聚焦高亮、播放/入队/收藏/编辑移除、排序方向+字段菜单、定位、关闭；与信息面板在窄视口互斥（<704dp）。
- 返回阶梯：左上返回圆钮与系统返回统一为 侧栏→信息面板→编辑模式→退出（Android 有意统一，major 圆钮直接退出）。
- 修正：`maxDistance` 回断点表；`minScale/minOpacity` 0.45/0.4；`square` 只在 fullBleed；`renderRing` 用 ceil；方卡边长/间距取整；新增 `fitGridViewCardBoxToViewport`（800×360 等矮视口整只卡盒等比缩到焦点卡 ≤ 视口高 70%，不覆盖 maxDistance）。
- **未做**：集合内搜索 / FAB 左滑（无命令面板 filter 通道，最大缺口）；不可播放徽标/来源标签/listenCount（Track 无字段）；订阅星/播放量/创建者/日推/专辑元数据（无数据）；整批速记（无接口）；重扫/整理/导出/设封面/编辑实体/删除/改名（无写链路，按回调）；右上错误重试态；侧栏更多菜单/两段式滚动；入场动画 clamp/移除翻转动画（后续）；播放图标线性 vs 实心、polaroid inner shadow（P2）。

### 4.3 歌手页 / 目录页
- 歌手页 `ArtistCollectionScreen` 重写 + `GridArtistChrome`/`GridArtistInfoPanel`/`GridArtistSheets`：返回 +「热门歌曲加入队列」「全部歌曲」胶囊、居中标题胶囊（开合箭头、单击开信息、长按命令面板）、右上重试胶囊；左切信息面板（宽 `min(320, 视口−32)`、顶避标题、底让播放条、可滚）；头像/简介/热门/专辑 hex 墙；背景模糊封面、major 水印字；右下「查看专辑」→ 专辑列表+搜索 Sheet；简介全文 Sheet；返回阶梯 简介→专辑列表→信息面板→退出；默认 POLAROID、方卡仅 fullBleed、方卡取整、衰减引用 `FoliaHexGrid`；设置由 host 透传；800×360 时整只异构卡盒按 viewport 高度 70% 等比缩（与集合页同一 `fitGridViewCardBoxToViewport`），坐标用缩放后的 spacing 重建；复用 `HomePlayerBar`（FAB 抬到 80dp 上方）。
- 目录页 `DirectoryScreen` 重写 + `GridMapBatchSheet`/`GridMapListSheet`/`GridMapCardText`：删除旧「选择」胶囊/底部批选条/BasicTextField/AlertDialog；Header 复用 `HexGridChrome`（标题点开合批选、长按命令、右上重试/清除筛选）；批选 FoliaSheet（三态全选、显式清空、逐条复选、播放/入队/建歌单，`FoliaTextInputDialog` 建歌单）；右下列表 FAB → 搜索/列表 Sheet；筛选/批选作用域「可见 ∩ 选中」；FAB/信息面板让出播放条；复用 `HomePlayerBar`。
- 缺数据不画：隐藏歌单/只看隐藏、目录树、重扫/移除根、忽略目录、删除、歌手编辑实体/别名/热门度/分页；命令面板筛选歌曲/专辑未接（仅专辑 Sheet 内搜索）；目录批选用 FoliaSheet 而非左侧 320 cut-in（按 lead 指示 + 手机全宽）；`loadError/onReload` 为宿主可注入可选能力，默认不画。
- 文案差异：标题副题「歌手」、统计「N 首歌 • M 张专辑」沿用 app 约定（major zh-CN 为「艺术家」/「首•专辑」）。

### 4.4 设置
- 设置 → 主页与歌单：新增「网格卡片」组（仅 GRID 生效时显示）。卡片样式（卡片/图片）、全出血、方形（仅全出血显示）、最小缩放/透明度滑杆、实时预览（七张卡、与墙共用 `computeHexCardFrame`）、标题行右端「恢复默认衰减」。
- `grid3d_card_style` 默认改回 **card**；`grid_view_min_card_scale/opacity` 默认回到 0.45/0.4；`FoliaHexGrid` 恢复 major 出厂值。
- 这些项从通用 SpecList 排除（`SettingsSchema.customRenderedSpecIds`）避免重复控件；设置搜索仍能命中。

## 5. 验证

- `:domain:test --offline`：**893 tests / 0 failed / 0 skipped**。
- **最终**：`./gradlew :app:compileDebugKotlin :app:compileDebugUnitTestKotlin :domain:test :app:testDebugUnitTest --tests SettingsSchemaTest --tests GridBreakpointTest --tests HomeProjectionTest --offline -Pandroid.aapt2FromMavenOverride=/root/android-toolchain/aapt2` → **BUILD SUCCESSFUL / EXIT=0**。日志见 `docs/grid-audit/compile.log`。
- `:domain:test`：893 tests / 0 failed / 0 skipped；app 目标 3 类：19 tests / 0 failed（SettingsSchema 6、GridBreakpoint 7、HomeProjection 6）。`GridBreakpointTest` 的面积断言按 major 取整改为「<0.5% 取整误差 + 精确 269/306/261」。
- 额外做过的单元：`GridBreakpointTest` 覆盖 ceil renderRing、方卡取整、矮视口整盒缩放；`HomeProjectionTest` 覆盖共享文本/平台名/全量卡片顺序。
- 本机 aarch64 的 Robolectric 截图/真机不可用；未做真机截图，横竖屏结论来自代码审查与比例计算，标记为「未真机验证」。
- QA 审计：`docs/grid-audit/01-差距清单.md`；最终验收报告 `docs/grid-audit/02-验收报告.md`。

## 6. 与 major 的差距（最终以 QA 报告与代码为准）

已知、尚未覆盖的结构性项：
- 首页「调整顺序」（歌单重排）：仓库没有歌单 order 字段/重排接口，不做假按钮。
- 首页在线组/本地组/标签页的独立可见性设置键：本轮不新增，沿用现有本地三页 + 地图开关（避免与旧 `show_home_tab_albums` 语义撞名）。
- 在线平台 guest / accountless 账户态面板：本端没有 per-provider 账户态数据，沿用 HomePlayerBar 账户入口 + 空库登录引导。
- 歌手页 / 目录页未挂 `HomePlayerBar`（旧实现也没有；与右下列表 FAB、信息面板的布局需要单独适配）。
- 网格探索页与 Folia 歌单详情页本轮未按 major 重做；歌单点击仍进现有 `PlaylistDetailScreen` 列表。
- 封面读取仍存在 `AppCoverLoader` / `RemoteCoverLoader` / `HexCoverCache` / `FoliaCover` 多个入口；统一的 CoverRepository 是后续重构项（本轮没有扩大该问题，也未完成合并）。
- 首页搜索 query 仍由 MainActivity 与首页各自持有（历史已统一到 `search_history`）。
- 首页首帧可能有一帧未居中（不触发焦点上报，之后瞬时/平滑居中），真机观感待验证。
- 一级组多平台超出单行时当前横向滚动，major 折行；P2 已知差异。
- 集合内搜索 / FAB 左滑、探索页/Folia 歌单详情页重做、首页「调整歌单顺序」、在线 guest/accountless 面板、可见性设置键均未覆盖（详见各节与 QA 报告）。
- 无真机/截图验证；列表分页、目录树/隐藏歌单/重扫根/删除等依赖数据或写接口的能力未画假按钮。
