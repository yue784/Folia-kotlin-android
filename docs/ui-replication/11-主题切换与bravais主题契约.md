# 11 · 主题切换与 bravais 主题复刻契约

> 版本：v1.0（2026-12-04）
> 设计参照：`yue784/folia-sonnet`（本轮通读 `library/core/suite/**`、`library/app/switchLibrarySuite.ts`、`library/suites/bravais/**`、`utils/libraryWallLook*.ts`、`components/modal/settings/pages/HomePage.tsx` / `BravaisWallGroup.tsx`）
> 目标：把「主题」这件事钉死——**资料库界面（grid / bravais 并列）如何切换** + **bravais 主题的专属参数（Wall Look）**，并给出可落地的 Kotlin 契约与移植顺序。
> 契约代码真源：[`contract/ThemeSwitching.kt`](contract/ThemeSwitching.kt)
> 关联：10 号（网格主题 hex 墙专属规格，已落地第一轮）、03（模块划分）、06（Token）、08（换算）。

---

## 0. 先读：三个「主题」必须分清，且 grid / bravais 是并列

sonnet 里叫「主题」的有三层，**正交、不可混写**。用户口中的「网格主题 vs bravais 主题」指的是第 1 层。

| 层 | sonnet 术语 | 取值 | 已有 / 缺失 |
|---|---|---|---|
| 1. 资料库界面 | Library Suite | `grid`（默认）/ `bravais` / `tui`（开发版） | **缺失，本契约主体** |
| 2. 颜色主题 | Theme + ThemeMode | 午夜墨染 / 日光素白 / 自定义 / AI | ✅ 已有（`FoliaTheme`/`ThemeViewModel`） |
| 3. 墙面偏好 | Wall Look（bravais 专属） | look / 窗数 / 缝材质 / 缝方向… | **缺失，本契约第二部分** |

### 并列关系（核心不变量）

> **grid 与 bravais 是平级的、并列的 suite，谁也不是谁的子模式。**

- 每套 suite 独立实现同一组 surface：`home / collection / artist / account`（sonnet `suite.contract.ts`）。
- 某一套没实现的 surface，由默认 suite（grid）**兜底渲染**。兜底是「画面归谁画」的解析规则，**不是类型继承**。
- 三套走同一条切换机制（`switchLibrarySuite`），切换时比较「实际生效的 suite」。
- 每个 suite 专属的参数（bravais 的 Wall Look、grid 的卡片样式）**只被自己读**，不写进共同的颜色主题（否则就变成「包含」）。

sonnet 的 bravais entry 正是这样声明的：`surfaces` 里只声明了 `home/collection/artist`（account 回退 grid），`stage` + `stageWallHandoff` + `chromeActions` 是 bravais 自有的。grid entry 声明了全部 4 个 surface 并额外有 `cardRail`。二者互不 import。

---

## 1. 源文件索引（sonnet 侧，本轮通读）

| 文件 | 职责 |
|---|---|
| `library/core/suite/suite.contract.ts` | surface / action / manifest 类型契约 |
| `library/core/suite/librarySuites.ts` | 建索引、默认 suite、初始选择、回退规则（纯规则） |
| `library/core/suite/useLibrarySuiteStore.ts` | suite 选择持久化（`library_suite`） |
| `library/registry.ts` | 发现 suite + 解析 surface / stage（原生无运行时注册） |
| `library/app/switchLibrarySuite.ts` | **切换编排唯一入口** |
| `library/app/librarySuiteChoice.ts` | 设置/命令面板/引导的选项与激活判断 |
| `library/app/bravaisLibraryActive.ts` / `gridLibraryActive.ts` | 「当前是不是这套」的唯一判断 |
| `library/suites/bravais/entry.ts` | bravais 声明（surface/stage/chromeActions/layout） |
| `library/suites/grid/entry.ts` | grid 声明（默认 suite，全 surface） |
| `library/suites/bravais/bravaisConstants.ts` | bravais 几何与开口常量 |
| `library/suites/bravais/bravaisStageStore.ts` | 层栈（home / top）与待用起点 |
| `utils/libraryWallLook.ts` / `libraryWallSeamDirection.ts` / `libraryWallSeamStyle.ts` | Wall Look 取值 + 纯规则 |
| `stores/useLibraryWallLookStore.ts` | Wall Look 持久化 + 迁移 |
| `components/modal/settings/pages/HomePage.tsx` | 设置页「主页与歌单」布局（suite 切换 + 分组） |
| `components/modal/settings/pages/BravaisWallGroup.tsx` | bravais 专属设置分组 |

---

## 2. 主题切换契约（第 1 层）

完整 Kotlin 契约见 [`ThemeSwitching.kt`](contract/ThemeSwitching.kt)，本节只讲设计决策与不变量。

### 2.1 数据：`LibrarySuiteId` 用枚举（有意偏离 sonnet 的 string）

sonnet 用 `string + 运行时 registry` 是为「第三方 suite 运行时注入」。原生单应用无此需求，改用 **`enum class LibrarySuiteId`**：

| 决策 | 理由 |
|---|---|
| 用 enum 固定全集 | when 穷尽（03 号红线「状态可穷尽」），编译期安全 |
| `available: List<LibrarySuiteId>` 表达可用集合 | 代替 sonnet 的 `available=false` 构建裁剪（tui 正式构建不含） |
| `defaultSuite = GRID` | 对应 sonnet `DEFAULT_LIBRARY_SUITE_ID = 'grid'` |

### 2.2 三个必须分清的量（sonnet 里最易混，已踩坑）

| 概念 | 含义 | 对应 |
|---|---|---|
| **默认 suite**（default） | 兜底渲染的 suite，`grid` | `DEFAULT_LIBRARY_SUITE_ID` |
| **初始选择**（initial choice） | 没选过的人先看到哪套，`bravais` | `LIBRARY_SUITE_INITIAL_CHOICE_FALLBACK` |
| **生效 suite**（active） | `resolveId(store.suite)`：存的选择不可用时回退默认 | `resolveActiveLibrarySuiteId` |

> 展示「当前 suite」一律用**生效 suite**，不读 store 原值——否则「存的是 bravais 但本构建没有，实际显示 grid」时 UI 会标错。

### 2.3 切换编排（唯一入口）

```kotlin
suspend fun switch(sessionKey: String, target: LibrarySuiteId) {
    if (!index.has(target)) return                    // 目标不可用
    val active = index.resolveId(repository.selection.first())
    if (active == target) return                      // 画面不变不算一次选择
    flushSession(sessionKey)                          // ① 把焦点写回浏览会话
    resetTransitions.forEach { it() }                 // ② 丢掉各 suite 未用的转场计划
    repository.select(target)                         // ③ 写入持久化
}
```

`flushSession` + `resetTransitions` 是 sonnet `switchLibrarySuite` 的两步前置动作，对应 §7 的「允许的交互耦合」。

### 2.4 持久化

| 项 | 键 | 默认 | 说明 |
|---|---|---|---|
| suite 选择 | `library_suite` | 初始选择（bravais） | 只在用户主动选择时写；`resolveId` 兜底 |
| Wall Look（8 项） | `library_wall_*` | 见 §3 | bravais 专属 |

---

## 3. Wall Look 契约（第 3 层，bravais 专属）

数据形状与纯规则见 [`ThemeSwitching.kt`](contract/ThemeSwitching.kt) 的 `LibraryWallLookState` / `LibraryWallLookRules`。参数汇总：

| 参数 | 取值 | 默认 | sonnet 键 |
|---|---|---|---|
| `look` 透光档位 | solid / partial / clear | solid | `library_wall_look` |
| `windowsPerBlock` 每块窗数 | 1..6（块 = 12 slot） | 3 | `library_wall_windows_per_block` |
| `collectionStackEdges` 叠页边 | bool | true | `library_wall_stack_edges` |
| `seamClear` 缝始终透明 | bool | true | `library_wall_seam_clear` |
| `seamStyle` 缝实色预设 | paper/white/black/frost/dots/hatch/contour/check | paper | `library_wall_seam_style` |
| `seamDirection` 缝方向 | auto / auto-reverse / vertical / horizontal | auto-reverse | `library_wall_seam_direction` |
| `backdropLyrics` 墙后歌词文字 | bool | false | `library_wall_backdrop_lyrics` |
| `backdropBlur` 墙后模糊 | bool | false | `library_wall_backdrop_blur` |

**关键规则**（sonnet 花代码防的 bug，落地必须保留）：
1. `seamClear` 开着时 `seamStyle` 不生效但**保留原值**（关掉后回到之前预设）。
2. `windowsPerBlock` 只在 `look == partial` 时生效，其它档位保留原值。
3. 越界窗数钳到边界（9 → 6），非法值回默认 3。
4. **方向 reverse 迁移只折一次**（详见 .kt 尾部「已知迁移陷阱」）。
5. `look` / `windowsPerBlock` 是用户决定不进外观配置导入导出的视觉偏好。

---

## 4. bravais 主题核心概念（渲染概览，二期专项契约的骨架）

> ⚠️ **勘误（2026-12-04）**：本节只列概念与常量，但「墙 / 卡片」的**层级关系**此前理解有误——墙与卡片不是两层叠加，而是同一「世界层」，叠加感来自墙后透出的播放页背景。正确结构以 **[12 号修正契约](12-bravais墙面渲染层修正契约.md)** 为准，本节常量仍有效。
>
> 本节只给「概念 + 关键常量」以便切换契约有上下文；bravais 墙面的完整几何/动效规格，是二期专属文档（对应 10 号之于网格墙），本期不展开。

| 概念 | 说明 | 关键常量（sonnet `bravaisConstants.ts`） |
|---|---|---|
| **stage 舞台** | 一套 suite 常驻在首页与集合层之间的整面墙，横跨 surface；各 surface 只推「层描述」给 stage store，不自己画画面 | — |
| **seam 缝/信息条** | 墙面裂开的一道缝，承载页面信息与操作；三级开口 | full 300px / home 120px / spine 64px |
| **seam 横向** | 缝从块行横缝裂开，墙上下分开 | full 212 / home 72 / spine 52（高） |
| **poster 海报** | 歌手/专辑页的缝（宽度 46% 视口） | 520..680px |
| **wall 墙** | 由块（block = 12 slot）组成；格子 128、缝隙 8（与 Lattice 相同） | `cellSize 128, gap 8` |
| **tilt 倾斜** | 整层绕缝右缘倾斜 | home 0° / collection -4° / poster -10° |
| **层栈** | 只有两位：home 层 + top 层（导航栈顶那一层集合 surface） | `BravaisLayerSlot = home | top` |
| **相机缩放** | 视口宽度分档 | <640 → 0.44，<1100 → 0.54，否则 0.65 |
| **裁剪** | 视口外多渲染 + 重新裁剪边距 | overscan 420 / cull margin 160 |

---

## 5. UI 布局与位置契约（设置页「主页与歌单」）

对应 sonnet `HomePage.tsx` 的分组顺序（自上而下）。**分组条件渲染**是「并列关系」在 UI 上的直接体现：

```
设置 → 主页与歌单
├─ [资料库界面] 分组        ← 仅当 available.size > 1 时出现
│    └─ 一行：FoliaSegmented(value=activeSuite, options=availableSuites)
├─ [Bravais 墙面] 分组      ← 仅当 isBravaisActive() 时出现（BravaisWallGroup）
│    ├─ 透光档位：FoliaSegmented(solid/partial/clear)
│    ├─ 每块窗数：FoliaSegmented(1..6)           ← Reveal：仅 look==partial
│    ├─ 叠页边：FoliaToggle
│    ├─ 信息条方向：FoliaSegmented(4 档)
│    ├─ 始终透明：FoliaToggle
│    ├─ 实色预设：FoliaPictureChoice(8 种)        ← disabled：seamClear 开着时
│    ├─ 墙后歌词文字：FoliaToggle
│    └─ 墙后模糊：FoliaToggle
├─ [首页显示] 分组          ← 通用（每套 suite 都读）
│    ├─ 页签：FoliaChip 组（歌单/电台/探索/专辑/本地）
│    └─ [仅 grid] 卡片样式 PictureChoice + 记住位置 Toggle
├─ [网格卡片] 分组          ← 仅当 isGridActive() 时出现
│    ├─ 满幅封面 Toggle
│    ├─ 方形卡片 Toggle      ← Reveal：仅满幅封面开
│    ├─ 最小缩放 Slider（0.2..1.1）
│    └─ 最小不透明度 Slider（0..1）
└─ [速记簿] 分组            ← 通用
```

> **位置要点**：`资料库界面` 分组是「主页与歌单」页的**第一个**分组（`bare` 样式，无标题装饰）；bravais 分组紧随其后、grid 分组在「首页显示」之后。这是 sonnet `HomePage.tsx` 的既有顺序，复刻时保持，别把 bravais 分组塞进 grid 分组里（那会重蹈「包含」的语义错误）。

---

## 6. 交互契约（切换触发点）

| 触发点 | 行为 | sonnet |
|---|---|---|
| 设置页 Segmented | 点某套 → `chooseLibrarySuite(id)` → `switchLibrarySuite` | `HomePage.tsx` |
| 命令面板 picker | 同上 | `librarySuitePickerSurface.ts` |
| 首启引导 | 问 grid / bravais（rhine 未来），关闭时 `confirmOnboardingLibrarySuite` 记生效值 | `LibrarySuiteOnboardingOptions.tsx` |
| 切换前置 | 先 `flushSession(sessionKey)` 再 `resetTransitions` 再写入 | `switchLibrarySuite.ts` |
| 会话 key | 集合/歌手页 = 栈顶 collectionKey；首页 = `"home"` | `resolveCurrentLibrarySessionKey` |

**切换前后画面不闪**：切换后生效 suite 的 stage/surface 由 registry 解析，bravais 回退 grid 的 surface 与 grid 自己的解析共用同一份组件引用（sonnet `resolvedCache`），Kotlin 侧用同构的「解析结果缓存」保证组件引用稳定。

---

## 7. 耦合规范（用户明确要求：允许交互耦合，禁止会出 bug 的耦合）

### 7.1 允许（交互层需要的，保留）

1. **切换编排的协调**：`flushSession` + `resetTransitions` 在 `SwitchLibrarySuite` 里编排（§2.3）。这是切 suite 必须的清理，通过注入 lambda 协作，不 import 具体 suite。
2. **设置页条件渲染**：设置页读 `isGridActive / isBravaisActive` 来决定分组显隐——这是并列关系的正常 UI 表达。
3. **激活判断共享**：`isGridActive / isBravaisActive` 被设置页、命令面板、思索共用（同一口径，比较「生效 suite」）。
4. `screen → feature → kit → token` 单向向下（03 号已有）。

### 7.2 禁止（会出 bug / 破坏并列）

| # | 禁止 | 后果 |
|---|---|---|
| B1 | grid 读取 Wall Look（`LibraryWallLookState`/`LibraryWallLookRules`） | bravais 参数泄漏进 grid → 语义「包含」 |
| B2 | suite 之间互相 import（bravais import grid 组件或反之） | 03 号红线 + 循环依赖 |
| B3 | 把 Wall Look 合并进 `FoliaTheme` / `FoliaColors` | 换颜色主题会误重置墙面参数；grid「包含」bravais |
| B4 | 自绘按钮 / 单选 / 分段控件（现有 `SettingsScreen.kt` 的 radio 列表是自绘） | 违反 A3 红线，应改用 kit |
| B5 | Wall Look 状态放 `rememberSaveable` | 配置变更 / 进程重建丢失，且换 suite 后无法恢复 |
| B6 | 用多个 boolean 拼 suite 状态 | 03 号红线「状态可穷尽」，用 enum |
| B7 | 读 `store.suite` 原值做展示（不 `resolveId`） | 存了构建里没有的 suite 时 UI 标错 |

---

## 8. 组件库映射（不自绘，直接用 kit）

现有 kit：`FoliaButton / FoliaIconButton / FoliaToggle / FoliaCover / FoliaProgressBar / FoliaStateViews / FoliaInteraction`。**本契约需要补齐以下 kit**（设置页切换与 Wall Look 全依赖它们）：

| 需要的 kit | 对应 sonnet | 用途 |
|---|---|---|
| `FoliaSegmented` | `Segmented` | 资料库界面、透光档位、窗数、缝方向 |
| `FoliaChip` / `FoliaChips` | `Chips` | 首页页签 |
| `FoliaSlider` | `Slider` | grid 最小缩放 / 不透明度 |
| `FoliaPictureChoice` | `PictureChoice` | 缝预设（8 种带色样）、卡片样式 |
| `FoliaSettingsGroup` / `FoliaSettingRow` | `Group` / `Row` | 设置分组外壳（替换现有自绘分组） |

> 红线：设置页里的选项**不得再用手写 `Row + clickable + 自绘圆点`**（现 `SettingsScreen.kt` 的 `AppearanceSection` 即为此，需改造为 `FoliaSegmented` 或 `FoliaSettingRow + FoliaToggle`）。玻璃/卡片等表面走 `FoliaColors` 已有语义色，不新造。

---

## 9. 目标包结构（新增，不新建 Gradle 模块）

```
app/.../ui/
  theme/
    FoliaSuite.kt              // LibrarySuiteId + LibrarySuiteIndex + isGrid/isBravaisActive
    FoliaWallLook.kt           // LibraryWallLook* 枚举 + LibraryWallLookState + Rules（纯 Kotlin）
  state/
    suite/LibrarySuiteViewModel.kt     // 持有生效 suite，暴露选项 + select
    suite/LibraryWallLookViewModel.kt  // 持有 Wall Look，暴露 8 个 setter
  kit/
    FoliaSegmented.kt  FoliaChip.kt  FoliaSlider.kt  FoliaPictureChoice.kt
    FoliaSettingsGroup.kt  FoliaSettingRow.kt
  screen/settings/
    HomeAndPlaylistPage.kt    // 「主页与歌单」页：suite 切换 + bravais 分组 + grid 分组
integration/
  LibrarySuiteRepository.kt   // interface（domain 侧）+ 实现（DataStore/SharedPreferences）
  LibraryWallLookRepository.kt
```

> 契约代码（数据 + 状态 + 逻辑）已落在 [`contract/ThemeSwitching.kt`](contract/ThemeSwitching.kt)；落地时 `LibrarySuiteId/LibrarySuiteIndex/WallLook*` 从契约平移进 `ui/theme/`，仓储接口平移进 `integration/`，不改动契约语义。

---

## 10. 质量门禁（并入 03 号 §6 `check_ui.sh`）

- `ui/theme/FoliaSuite.kt`、`FoliaWallLook.kt` 中 `grep "Compose|androidx.compose|ViewModel"` → 0 命中（纯数据 + 纯规则）。
- `LibraryWallLookState` / `LibraryWallLookRules` 被 grid 相关代码 import → 0 命中（B1）。
- suite 之间 `import dev.folia.player.ui.feature.*` 交叉 → 0 命中（B2）。
- 设置页选项 `clickable + 自绘圆点`（手写 radio 模式）→ 0 命中（B4，改用 kit）。
- 展示当前 suite 处出现 `store.suite` 原值（未过 `resolveId`）→ 0 命中（B7）。

---

## 11. 与现有 folia-kotlin-android 的衔接

| 现有代码 | 处置 |
|---|---|
| `ui/theme/FoliaTheme.kt` / `FoliaColors.kt` / `ui/theme/FoliaTokens.kt` | **保留**；`FoliaSuite` / `FoliaWallLook` 作为新文件**并列**，不并入 `FoliaTheme`（B3） |
| `ui/settings/SettingsScreen.kt` + `ThemeViewModel.kt` | `ThemeViewModel` 保留（颜色主题，正交）；`SettingsScreen` 的**外观页自绘 radio 改造为 kit**，并新增「主页与歌单」页 |
| `domain/model/FoliaTheme.kt` + `ThemeRepository.kt` | 保留；`LibrarySuiteRepository` / `LibraryWallLookRepository` 作为**新接口**并列加入 domain/repository |
| `ui/feature/hexgrid/**`（10 号已落地） | **不动**；它是 grid suite 的渲染实现，suite 切换只是「选不选它」 |
| `di/AppModule.kt` | 只加新仓储的 `@Provides`，不重构 |

---

## 12. 移植顺序建议（回答「先做设置？有没有更好计划」）

> 结论：**对，先做设置 + 切换状态 + kit 组件**，bravais 墙面渲染放二期。理由：切换与设置是可独立闭环的最小交付，且「不自绘」要求 kit 先行。

| 步骤 | 交付 | 依赖 | 说明 |
|---|---|---|---|
| ① kit 补齐 | `FoliaSegmented/FoliaChip/FoliaSlider/FoliaPictureChoice/FoliaSettingsGroup/FoliaSettingRow` | 无 | 切换 UI 与 Wall Look UI 的硬前提（B4） |
| ② suite 状态与切换 | `LibrarySuiteId/Index`、`LibrarySuiteRepository`、`SwitchLibrarySuite`、`LibrarySuiteViewModel` | ① | 纯数据 + 仓储，可单测，无 UI |
| ③ 设置页「资料库界面」 | `HomeAndPlaylistPage` 的 suite Segmented + 分组壳 | ①② | 复用 kit，切换真实生效 |
| ④ Wall Look 状态与设置 | `LibraryWallLookState/Rules`、`LibraryWallLookRepository`、`LibraryWallLookViewModel` + Bravais 分组 UI | ①③ | bravais 专属参数闭环（含迁移陷阱） |
| ⑤ bravais 墙面渲染（二期） | stage / seam / wall / tile / poster（专项契约，对应 10 号） | ④ | 大工程，另起文档 |

**为什么这个顺序**：①—④ 交付的是一个「能切换、能记住、能配置」的主题框架，bravais 的墙还没画也不影响它在 grid 与 bravais 之间切换（bravais 未实现时回退 grid 兜底）。⑤ 再在这个框架上填 bravais 的真实画面。这样每一步都可验收，且不会出现「先画墙、再回头改切换」的返工。

---

## 附：一页速查

```
Suite 并列：GRID(默认/兜底) | BRAVAIS | TUI(开发)   —— enum，无继承
生效 = resolveId(store.suite)  ；初始选择 bravais，键 library_suite
切换 = has? → resolveId 比较 → flushSession → resetTransitions → select

WallLook（仅 bravais）：
  look solid/partial/clear(默认 solid)   windowsPerBlock 1..6(默认3,块=12slot)
  seamDirection auto/auto-reverse/vertical/horizontal(默认 auto-reverse)
  seamStyle paper/white/black/frost/dots/hatch/contour/check(默认 paper)
  seamClear(默认开)  collectionStackEdges(默认开)  backdropLyrics/Blur(默认关)
  seamClear 开时 seamStyle 保留不生效；方向 reverse 迁移只折一次

设置页顺序：资料库界面(Segmented) → Bravais墙面(仅bravais) → 首页显示 → 网格卡片(仅grid) → 速记簿
禁自绘控件；禁 grid 读 WallLook；禁 WallLook 入 FoliaTheme；禁 suite 互 import
```

---

## 13. 落地记录（v1.1，2026-12-04）

> 本节记录实际落地与契约的对应关系、两处**登记过的偏差**、以及验收命令。
> 若与 §9 的「目标包结构」冲突，以本节为准（原因见 13.2）。

### 13.1 交付清单

| 契约步骤 | 交付 | 文件 |
|---|---|---|
| ① kit 补齐 | 分段 / 胶囊 / 滑杆 / 图片选项 / 分组 / 瀑布墙 | `ui/kit/FoliaSegmented.kt`、`FoliaChip.kt`、`FoliaSlider.kt`、`FoliaPictureChoice.kt`、`FoliaSettingsGroup.kt`、`FoliaMasonryWall.kt` |
| ② suite 状态与切换 | 数据 + 纯规则 + 切换编排 + 仓储 | `domain/model/LibrarySuite.kt`、`domain/library/LibrarySuiteSwitch.kt`、`domain/repository/LibrarySuiteRepository.kt`、`data/DataStoreLibrarySuiteRepository.kt` |
| ③ 设置页「资料库界面」 | 分组顺序 + 条件渲染 + 外观页去自绘 | `ui/screen/settings/HomeAndPlaylistPage.kt`、`ui/settings/SettingsScreen.kt` |
| ④ Wall Look | 状态 / 规则 / 仓储（含迁移）/ 设置 UI | `domain/model/LibraryWallLook.kt`、`domain/repository/LibraryWallLookRepository.kt`、`data/DataStoreLibraryWallLookRepository.kt`、`ui/state/suite/LibraryWallLookViewModel.kt` |
| ⑤ bravais 首页（首版） | 墙面背景 + 竖栏 + 瀑布卡片墙 | `ui/feature/bravais/BravaisWallBackdrop.kt`、`BravaisRail.kt`、`BravaisHomeSurface.kt`、`ui/screen/home/BravaisHomeScreen.kt` |
| 分流 | 外壳只做 suite 选择，不碰 suite 参数 | `ui/screen/home/HomeScreen.kt` |

### 13.2 两处登记偏差（语义不变）

1. **类型落在 domain 而不是 `ui/theme/`**。`LibrarySuiteId` / `LibraryWallLookState` / 规则 /
   仓储接口放进 `domain`，DataStore 实现放 `data`——与现有 `ThemeRepository` 同构，
   好处是纯逻辑可单测、`data` 能实现接口、domain 仍然零 Android 依赖。
   §9 的 `ui/theme/FoliaSuite.kt` 只作为「概念归属」，实际坐标以本节为准。
2. **「网格卡片」分组本轮不做**。满幅封面 / 方形卡片 / 最小缩放 / 最小不透明度需要
   `HexGridView` 先接受这些入参（10 号专项）。在渲染层没有参数入口时先放控件，
   就是「点了没反应」的假设置；按 B4 的口径，宁可不做，也不做假控件。
   分组顺序仍保留：资料库界面在最前、Bravais 墙面紧随其后。

### 13.3 不变量自检（对应 §10 门禁）

| 门禁 | 结果 |
|---|---|
| 纯逻辑层不含 Compose / ViewModel | 0 命中（`domain/**/LibrarySuite*`、`LibraryWallLook*`） |
| grid 侧（`feature/home`、`feature/hexgrid`、`grid 首页体`）引用 Wall Look | 0 命中（Wall Look 只在 `BravaisHomeScreen` 订阅） |
| suite 之间互相 import | 0 命中 |
| 设置页自绘 radio（18dp 圆点 + clickable） | 0 命中 |
| 展示当前 suite 读存储原值 | 0 命中（UI 只读 `LibrarySuiteViewModel.active`，已过 `resolveId`） |

### 13.4 验收命令（本机已通过）

```bash
export ANDROID_HOME=<sdk>
./gradlew :domain:test          # LibrarySuiteTest / LibraryWallLookRulesTest
./gradlew :app:assembleDebug    # 产出 app/build/outputs/apk/debug/app-debug.apk
```

### 13.5 bravais 首版与 sonnet 的差距（二期专项契约要补的）

> ⚠️ **勘误（2026-12-04）**：下表「首版做法」这一列是**错误实现**——「砖块墙 + 瀑布流卡片墙」把墙与卡片做成了两层叠加，且墙被错画成砖块纹理。已由 **[12 号修正契约](12-bravais墙面渲染层修正契约.md)** 判废并给出正确结构，本节仅作错误留档，不再作为前进依据。

| 项 | 首版做法（已作废） | sonnet 完整形态 |
|---|---|---|
| 墙面底色 | 主题底色的纵向渐变（原生暂无整幅壁纸） | 根节点纯色底 + 两团主题光晕 |
| 砖块 | 168×118dp 错缝块 + 8dp 圆角 | slot 网格（block = 12 slot，cell 128 / gap 8），无砖块 |
| 缝（seam） | 两条静态贯穿线 + 8 种实色预设 | 三级开口（full/home/spine）、随层倾斜裂开 |
| 卡片墙 | 逐列堆叠的瀑布墙，8 档高度轮转 | 磁贴 = 墙上的 slot，与墙同一世界层 |
| 层栈 / 倾斜 / 相机 | 无（单层 home） | home/top 两层、-4°/-10° 倾斜、视口缩放分档 |

> 这一版的目标是「切换真实生效 + 墙面观感成立 + 设置闭环」；上表右侧属于 ⑤ 的深水区，
> 按 12 号修正契约的 §9 分两步推进（先做「同层」骨架，再谈缝与倾斜）。

### 13.6 勘误（2026-12-04）· 竖栏与「点歌单」两处，见 13 号

> §13.1 交付清单里把 `BravaisRail.kt` 当作「bravais 首页」的竖栏交付，§13.2 又说「网格卡片分组本轮不做」。
> 这两处对「书脊」与「导航」的理解有误，已由 **[13 号契约](13-bravais书脊(seam)同层与suite内导航契约.md)** 修正：

1. **左侧竖栏不是侧边栏，是墙裂开的缝（seam）**——与墙同层、同材质、同倾斜。`BravaisRail`（52dp 独立竖栏 + 自造单字入口）判废，由 `BravaisSeam` 取代。
2. **点歌单不切主题**——surface（home/collection/artist/account）是一套主题内部的层。bravais 声明了 collection，点歌单进入 bravais 的集合墙（-4° 倾斜），不落回 grid；当前 `MainActivity.Screen.Collection` 恒渲染 grid 集合页，判废。

> 后续以 13 号为准。
