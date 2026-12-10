# 10 · 网格主题（hex 六边形墙）复刻约束契约

> 版本：v1.0（2026-12-04）
> 设计参照：`yue784/folia-sonnet` `src/library/suites/grid/**`（本轮通读，源文件见 §1）
> 目标：把「网格主题」——**六边形（hex）卡片墙**——完整复刻到 Android 原生（Jetpack Compose），本文是唯一施工契约。
> 关联文档：01（结构）、03（模块划分）、05（动效）、06（Token）、08（换算）。本文是 06 号之后、针对网格墙的**专属规格**，数值以本文为准。

---

## 0. 先读：两个必须分清的「网格」

仓库里有两套完全不同的网格，**命名上极容易混**，复刻前先钉死边界：

| | A. 首页横滑卡流（Grid3DSlider） | B. 网格主题（hex 墙，本文对象） |
|---|---|---|
| 源文件 | `grid/home/Grid3DSlider.tsx` | `grid/collection/GridView.tsx`、`grid/home/Grid3D.tsx`、`grid/artist/ArtistGridView.tsx` |
| 维度 | **1D 线性**（横向 LazyRow） | **2D 六边形**（无限平面自由拖拽） |
| 已落地 | ✅ `ui/feature/home/GridSlider.kt` | ❌ 未复刻（当前 `CollectionScreen.kt` 是 LazyColumn 列表占位） |
| 几何 | 距视口中心 `t=dist/600dp` | 立方体坐标 + 螺旋排布（§2） |
| 卡片 | `GridCard`（polaroid/image） | `PolaroidCard`（polaroid/fullBleed，§7） |

**结论**：现有 `FoliaGrid` Token 属于 A（滑轨）。B 需要一组全新 Token（§13），不要复用、不要混写进 `FoliaGrid`。

---

## 1. 源文件索引与依赖方向

sonnet 侧网格主题核心文件（路径相对 `src/library/suites/grid/`）：

| 文件 | 职责 | 行数 |
|---|---|---|
| `shared/hexViewport.ts` | 立方体坐标、螺旋排布、可见下标解析（**纯数学，无 React**） | 209 |
| `utils/hexCardFalloff.ts`（在 `src/utils/`） | 卡片距离衰减帧计算 + 出厂常量（**纯数学**） | 152 |
| `shared/hexCardTransform.ts` | 帧 → DOM style 的桥（含 style 缓存） | 74 |
| `shared/gridCardLayout.ts` | 方卡盒换算（**纯数学**） | 32 |
| `shared/useFoliaHexViewport.ts` | 视口状态：坐标生成、可见下标缓存 | 130 |
| `shared/PolaroidCard.tsx` + `polaroidCardParts.tsx` | 卡片视觉（两种布局） | 401 + 266 |
| `shared/ActiveGridMarker.tsx` | 转场标记（可后置） | 28 |
| `shared/gridViewRestore.ts` | 布局恢复唯一真源 | 114 |
| `collection/useGridViewLayout.ts` | 断点表、裁剪/渲染半径 | 164 |
| `collection/useGridViewViewport.ts` | 相机：拖拽/滚轮/居中/恢复 | 297 |
| `collection/useGridViewCards.tsx` | 卡片组装 + rAF 帧循环 | 431 |
| `collection/useGridViewKeyboard.ts` | Escape 阶梯 + 方向键最近邻 | 191 |
| `collection/GridViewChrome.tsx` | 顶部返回/标题/同步胶囊 | 143 |
| `collection/GridView.tsx` | 宿主：组装 + 拖拽手势 | 2318 |
| `transitions/gridMorphContract.ts` | morph 转场 DOM 属性名（可后置） | 49 |

**sonnet 自己的依赖铁律**（对应 03 号文档）：
- 纯数学（`hexViewport`/`hexCardFalloff`/`gridCardLayout`）不 import React、不 import store。
- `hexCardFalloff` 的出厂常量被设置页复用，故放在 `utils/` 而不是 suite 内——**Kotlin 侧同样要把「可调的默认值/边界」与「计算逻辑」分开**。

---

## 2. 坐标系统契约（六边形几何，纯数学）

### 2.1 数据模型

```
CubeCoord   { x: Int, y: Int, z: Int }      // 恒满足 x + y + z = 0
HexGridCoord{ index: Int, cube: CubeCoord, baseX: Float, baseY: Float }
```

### 2.2 立方体坐标 → 屏幕坐标（卡片锚点，即卡盒左上/中心参考位）

```
baseX = cube.x * spacingX + (cube.z * spacingX) / 2
baseY = cube.z * spacingY
```

> 这是「尖顶朝上」（pointy-top）六边形布局的经典轴向映射。卡片锚点在**卡片中心**（帧计算以 `baseX/baseY` 为卡片中心，见 §4）。

### 2.3 屏幕坐标 → 立方体坐标（反向，用于视口中心求最近环）

```
z = worldY / spacingY
x = (worldX - (z * spacingX) / 2) / spacingX
y = -x - z
→ roundCube(x, y, z)
```

`roundCube`：对 `(x,y,z)` 四舍五入，比较三个分量的舍入误差，误差最大的那一个分量用 `-(另两个之和)` 反推（保证回到 x+y+z=0）；`-0` 归一化为 `0`。

### 2.4 螺旋排布（稳定、可增量）

`getHexCubicAtIndex(index)` 用 **O(1)** 直接算第 `index` 个螺旋坐标，不重建前缀；方向表固定为：

```
dirs = [(0,1,-1), (-1,1,0), (-1,0,1), (0,-1,1), (1,-1,0), (1,0,-1)]
```

- 环 `r` 的起点是 `(r, -r, 0)`，环内沿 6 条边各走 `r` 步。
- 环容量：第 r 环有 `6r` 个，`index` 落在 `[1 + 3(r-1)r, 1 + 3r(r+1))`。
- `resizeHexGridCoords(prev, count, sx, sy)`：只**追加/裁剪**稳定前缀；`sx/sy` 变化时整个重建（因为 `baseX/baseY` 依赖 spacing）。

### 2.5 可见下标解析

`resolveVisibleHexIndexes(centerCube, ringRadius, coordByKey, coords, worldX, worldY, pixelRadius)`：
1. 枚举 `centerCube` 周围 `ringRadius` 环内所有立方体；
2. 用 `toCubeKey`（`"x:y:z"`）在 `coordByKey` 里查下标；
3. 再按**像素距离** `(baseX-worldX)² + (baseY-worldY)² ≤ pixelRadius²` 二次过滤；
4. 结果**升序排序**。

> 关键：ring 过滤保证「只扫附近环」，像素过滤保证「只留真在视口圆内的卡」。两层缺一不可——只 ring 会漏（矩形视口角落），只像素会全量扫。

---

## 3. 布局断点契约（卡片盒 + 裁剪/渲染半径）

### 3.1 四档断点表（`resolveGridViewCardBox(width)`）

| 视口宽 | cardWidth | cardHeight | spacingX | spacingY | maxDistance | lodStart | lodEnd |
|---|---|---|---|---|---|---|---|
| `< 768` | 180 | 280 | 205 | 270 | 420 | 280 | 320 |
| `< 1440` | 220 | 330 | 250 | 320 | 500 | 340 | 385 |
| `< 2000` | 250 | 375 | 285 | 365 | 580 | 400 | 450 |
| `≥ 2000` | 280 | 420 | 320 | 410 | 660 | 450 | 510 |

> 单位：CSS px。Kotlin 侧按 08 号规范 **1 px = 1 dp**。`cardWidth/Height` 是宝丽来卡**基础盒**（含相框文字区），不是纯封面尺寸。

### 3.2 半径派生（顺序固定，后项依赖前项）

```
viewportRadius = sqrt((containerW/2)² + (containerH/2)²)
cardRadius     = sqrt(cardWidth² + cardHeight²) / 2
clipRadius     = viewportRadius + cardRadius + 200        // 200px 防快速拖拽 pop-in
renderRadius   = clipRadius + max(spacingX, spacingY) * 0.75
renderRing     = ceil(renderRadius / min(spacingX, spacingY)) + 1
cardVisibilityBuffer = 96                                  // 常量 GRID_VIEW_CARD_VISIBILITY_BUFFER
renderBufferFactor   = 0.75                                // 常量 GRID_VIEW_RENDER_BUFFER_FACTOR
```

### 3.3 方卡选项（`squareCards`）

`squareGridCardBox`：`side = round(sqrt(cardWidth * cardHeight))`；`spacingX` 乘 `(side/cardWidth)`、`spacingY` 乘 `(side/cardHeight)`（两个比例相乘 = 1，径向密度不变，`maxDistance/lodStart/lodEnd` **不需要调整**）。

---

## 4. 卡片衰减契约（帧计算，纯数学）

### 4.1 出厂常量与可调边界

| 常量 | 值 | 可调范围 | 说明 |
|---|---|---|---|
| `HEX_CARD_CENTER_SCALE` | **1.1** | 固定 | 视口中心卡片的缩放 |
| `HEX_CARD_MIN_SCALE_DEFAULT` | **0.45** | `[0.2, 1.1]` | 最远端可见卡的缩放下限 |
| `HEX_CARD_MIN_OPACITY_DEFAULT` | **0.4** | `[0, 1]` | 最远端可见卡的透明度下限 |

> `minScale/minOpacity` 是**用户可调**项，默认值即出厂衰减；设置页夹取到上面边界。Kotlin 侧：默认值放「几何常量」、边界放「设置契约」，二者分文件。

### 4.2 `computeHexCardFrame(coord, dx, dy, options)` 输出

`(dx, dy)` 是相机位移（§5），卡片中心相对视口中心 = `(baseX+dx, baseY+dy)`。

```
centerX = baseX + dx
centerY = baseY + dy
distance = sqrt(centerX² + centerY²)
progress = min(distance / maxDistance, 1)          // maxDistance 取 max(...,1) 防除零

scale   = 1.1 - (1.1 - minScale) * progress
opacity = visible ? 1 - (1 - minOpacity) * progress : 0
zIndex  = round(50 - 49 * progress)                 // 中心 50 → 远端 1
transform = translate3d(baseX, baseY, 0) scale(scale)
```

**可见性**（两条同时成立）：
```
inRadius   = distance <= clipRadius
inViewport = |centerX| <= viewportW/2 + cardWidth/2  + visibilityBuffer
          && |centerY| <= viewportH/2 + cardHeight/2 + visibilityBuffer
visible    = inRadius && inViewport
```

**队列按钮渐隐**（`--queue-opacity` / `--queue-pe`）：
```
distance < lodStart                 → opacity 1, pointer auto
lodStart ≤ distance ≤ lodEnd        → opacity 1 - (distance-lodStart)/(lodEnd-lodStart)
distance > lodEnd（或 lodEnd≤lodStart）→ opacity 0, pointer none
```

**播放按钮渐显**（`--play-opacity` / `--play-scale` / `--play-pe`）：
```
distance < 40 → playProgress = distance/40
                playOpacity = 1 - playProgress
                playScale   = 1 - 0.2*playProgress   // 0.8 → 1
                pointer auto
否则          → opacity 0, scale 0.8, pointer none
```

> 数值格式：`opacity` 3 位小数、坐标 3 位、scale 4 位，`|v|<0.00001` 或 `-0` 输出 `"0"`。

---

## 5. 视口 / 相机契约（拖拽 + 滚轮 + 居中 + 恢复）

### 5.1 状态模型（禁止 boolean 拼状态，03 号文档红线）

```
相机位移 dragX/dragY   —— 世界坐标 = -dragX / -dragY（视口中心在墙上的位置）
焦点     focusedIndex  —— 拖拽帧期间只写 ref，停下才提交 state（§6）
```

### 5.2 拖拽边界 `dragBounds`

遍历全部 `baseCoords` 求 `minX/maxX/minY/maxY`：
```
bufferX = max(0, containerW/2 - 2*spacingX)
bufferY = max(0, containerH/2 - 2*spacingY)
left = -maxX - bufferX ; right = -minX + bufferX
top  = -maxY - bufferY ; bottom = -minY + bufferY
```

### 5.3 居中动画 `centerOnIndex(index, snap)`

```
target = ( -baseCoords[index].baseX, -baseCoords[index].baseY )
snap=true  → spring { stiffness: 220, damping: 28 }
snap=false → 直接 set（瞬移）
```

### 5.4 滚轮平移（桌面；触屏可省略但保留换算）

```
deltaScale = (deltaMode==1 ? 32 : deltaMode==2 ? max(containerH,1) : 1) * 2.8
horizontalDelta = shiftKey && |deltaX|<1 ? deltaY : deltaX
verticalDelta   = shiftKey && |deltaX|<1 ? 0     : deltaY
target = wheelTarget - delta * deltaScale，再 clamp 到 dragBounds
spring { stiffness: 560, damping: 48, mass: 0.65 }
→ scheduleFocusedIndexCommit(240)
```

### 5.5 焦点提交节流

- `commitFocusedIndex(index)`：立即写 `focusedIndexRef` + `setState`。
- `scheduleFocusedIndexCommit(delayMs=180)`：去抖；拖拽结束 50ms 后调用 `scheduleFocusedIndexCommit(140)`。
- 拖拽开始：清掉挂起的提交定时器。

### 5.6 布局恢复（真源在 `gridViewRestore.ts`）

```
存储键 = "folia_gridview_state:v2:" + collectionKey        // sessionStorage 语义
记录体 = { focusedEntryKey?, focusedIndex, dragX, dragY }
```

恢复优先级（`resolveGridRestoreIndex`）：
1. `entryKey`（跨 renderer 的语义焦点）→ `findEntryIndex(entryKey)`，若命中再经 `matchIndexes` 映射到筛选后下标；
2. 否则回退 `fallbackIndex`（夹紧到 `[0, itemCount-1]`）；
3. 都不成 → `-1`。

**首次定位只允许一次**（`shouldApplyInitialGridFocus`）：`itemCount>0 && !hasAppliedInitialFocus && !restoreApplied && !restorePending`——因为歌手页专辑是分页追加的，按 `length` 触发会把相机瞬移回介绍卡（bug 源）。

---

## 6. 渲染循环契约（rAF 帧循环，性能关键）

**单一集中式帧循环**，不在每张卡上订阅 transform：

1. 订阅 `dragX/dragY` 的 change，用 `requestAnimationFrame` 合并到一帧。
2. 每帧顺序：
   - `updateRenderedIndexesForViewport(dx, dy)`（§2.5，有 `centerKey` 去重）；
   - 遍历 `renderedIndexes`：`computeHexCardFrame` → `applyHexCardFrameStyles`（**只写变化过的 style 值**，用缓存比对，避免冗余 DOM 写）；
   - 追踪 `distanceSq` 最小的卡 → 写入 `focusedIndexRef`（**不 setState**）。
3. 挂载时立即跑一次给全部已挂卡定初始帧。

Kotlin/Compose 落地要点：
- Compose 没有「每帧改 DOM style」的等价物，**不要逐卡 `graphicsLayer` + 全量重组**。正确做法：相机位移用 `Animatable`/`animate` 驱动，卡片的 `scale/alpha/zIndex` 由**纯函数** `computeHexCardFrame` 直接算出，只在 `renderedIndexes` 集合上重组；拖拽帧用 `withFrameNanos` 合并，帧内只写 `Animatable` 的 value，不让每张卡订阅相机。
- 窗口化渲染（只挂 `renderedIndexes` 附近的卡）是硬要求：5000 首歌不能全量挂载。

---

## 7. 卡片渲染契约（PolaroidCard 两种布局）

### 7.1 数据模型 `GridItem`

```
GridItem {
  id: String|Long
  name: String
  searchText?: String
  coverUrl?: String
  subtitle?: String
  description?: String
  rawTrack?: Track          // mode='tracks' 时指向曲目
  rawTrackIndex?: Int
  rawCollection?: Any       // mode='collection' 时指向集合
}
mode: 'collection' | 'tracks'
```

### 7.2 两种布局

**A. polaroid（默认）**：圆角边框卡 + 上方**方形封面**（`aspect-ratio: 1`）+ 下方文字区（标题/描述/专辑·时长/按钮）。高度自适应文字。

**B. fullBleed（满幅封面）**：封面铺满整卡，文字压在**渐变 scrim** 上；卡片盒固定尺寸（`cardWidth×cardHeight`），保证整墙封面等距整齐。

### 7.3 文字自适应缩放（polaroid 独有）

```
textLength = name.length + subtitle.length + description.length (+ tracks 模式 album.name.length)
> 100 → scaleFactor 1.18
>  65 → 1.12
>  35 → 1.06
否则 → 1.0
dynamicWidth/Height = cardWidth/Height * scaleFactor
```
> fullBleed 恒 `scaleFactor = 1.0`（文字夹在固定盒上，不用放大卡）。

### 7.4 卡内元素与尺寸（从源码逐条提取）

| 元素 | 位置/尺寸 | 样式 |
|---|---|---|
| 卡根 | `rounded-xl`（12px）+ 1px 边框 + `shadow-lg`，hover `shadow-2xl` | `theme-polaroid-card` |
| 封面 | polaroid：方形、`rounded-lg`；fullBleed：铺满 | `object-cover` |
| 封面占位 | `Disc` 图标，`opacity-20`，加载中 `animate-spin`（3s） | 底色 `zinc-300/40`（暗 `zinc-700/40`） |
| 标题 | `text-sm` bold，`line-clamp-3/4`，`tracking-tight` | — |
| 描述/艺术家 | `text-[10px]`，`opacity-55`，可点击（歌手链接） | — |
| 专辑名 | `text-[9px]` `opacity-35`，`font-mono`，可点击 | — |
| 时长 | `text-[9px]` `font-mono`，格式 `m:ss` | — |
| 播放键 | 右下角 `w-9 h-9`（36px）圆 | 仅 tracks 模式 |
| 入队键 | 播放键旁 `w-9 h-9` 圆 | 仅 tracks 模式 |
| 速记簿/收藏 | 封面右上角 `w-9 h-9` 圆，`bg-black/55` 白字 | hover 出现，触屏聚焦卡常驻 |
| 不可用徽章 | 整卡 `bg-black/40` + 红 `bg-red-500/80` 药丸 | 大写标签 |
| 删除键 | 编辑模式，右上 `w-7 h-7` 红底 X | scale 0→1 弹出 |

### 7.5 卡片交互（点击路由，优先级严格）

```
handleCardClick:
  isEditMode                  → 吞掉（stopPropagation）
  openWhenFocusedOnCardClick && isFocused → onSelect()   // 焦点卡点击 = 播放/打开
  否则                         → onCenter()              // 非焦点卡点击 = 居中
双击封面（仅 tracks && !editMode）→ onSelect()
```

---

## 8. 交互契约（手势 / 键盘）

### 8.1 拖拽手势（指针）

- 仅主键（左键 / 主指针）；命中 `button/input/a/textarea/glass-panel` 不拖；命中卡片内 `cursor-pointer`（歌手/专辑链接）不拖。
- 拖动参数：`dragElastic = 0.05`，`dragTransition = { power: 0.16, timeConstant: 220 }`（惯性衰减）。
- 拖拽开始：清挂起提交；拖拽结束 50ms 后解除拖拽态并 `scheduleFocusedIndexCommit(140)`。
- `touchAction: none`（触屏完全交给墙）。

### 8.2 键盘（桌面；移动端软键盘场景保留逻辑，不绑实体键）

**方向键**：在六边形坐标里找「方向带 + 最近邻」：
```
Left:  dx < -50  && |dy| < 180
Right: dx >  50  && |dy| < 180
Up:    dy < -50  && |dx| < 200
Down:  dy >  50  && |dx| < 200
命中者取 dx²+dy² 最小 → centerOnIndex(best, true)
```

**Enter**：tracks → `onSelectTrack`；collection → `onSelectCollection`（编辑/筛选/面板开时不响应）。

**Escape 阶梯**（自上而下只触发一级）：`筛选词 → 侧栏 → 切入面板 → onBack`。

---

## 9. Chrome 与页面布局契约（位置）

### 9.1 集合网格页（GridView）层级

```
根（相对定位，overflow hidden）
├─ 网格画布（absolute inset-0，承载全部卡片 + 拖拽）
├─ 中间标题（absolute left-1/2 top-5 -translate-x-1/2，z-70）
├─ 返回键（absolute left-6 top-5，w-10 h-10 圆，z-70）
└─ 右上同步/重试胶囊（absolute right-6 top-5，z-70）
```

### 9.2 关键样式值

| 元素 | 值 |
|---|---|
| 返回键底 | `isDaylight ? rgba(0,0,0,0.05) : rgba(255,255,255,0.08)` + `backdrop-blur 8px` |
| 标题/胶囊底 | `color-mix(in srgb, var(--bg-color) 65%, transparent)`（标题 20%） |
| 标题字号 | `text-lg` bold，副标题 `text-xs` `opacity-50` `line-clamp-2` |
| 卡片帧 | `transformOrigin: center center`，`perspective: 1200px`，`contain: layout style` |

### 9.3 首页（Grid3D）结构（仅本地库形态，对齐现有 `HomeScreen.kt`）

```
页头：左「Folia」标题 + 设置钮 + 扫描进度胶囊 | 中页签胶囊 | 右搜索框
主体：本地 section 页签（文件夹/专辑/歌手）+ 卡片区
底部：账户切换药丸（移动端 = 悬浮播放条）
```

> 在线音源/Navidrome/Stage/队列拼贴入口按已有差异表 D1/D5 判定不适用。

---

## 10. 颜色与主题契约

映射到现有 `FoliaColors`（`ui/theme/FoliaColors.kt`，勿新造语义色）：

| sonnet 语义 | Kotlin 落地 |
|---|---|
| `isDaylight` | `!FoliaColors.isDark` |
| `var(--text-primary)` | `FoliaColors.primary` |
| `var(--bg-color)` | `FoliaColors.background` |
| `bg-zinc-300/40`（封面占位亮） | `FoliaColors.coverPlaceholder` 亮分支 |
| `bg-zinc-700/40`（占位暗） | `FoliaColors.coverPlaceholder` 暗分支 |
| 标题 opacity-90/55/35 | `primary.copy(alpha=…)`（沿用现有 `textSecondary/textTertiary` 层级） |
| 不可用徽章红 | `FoliaColors.error` |
| 删除键红 | `FoliaColors.error` |

**满幅 scrim 渐变**（`fullBleedScrim`，硬编码按亮暗）：
```
亮: linear-gradient(180deg, rgb(255 255 255/0%) 26%, /30% 50%, /74% 74%, /93% 100%)
暗: linear-gradient(180deg, rgb(0 0 0/0%)     26%, /30% 50%, /74% 74%, /93% 100%)
```

> 卡片框、边框、阴影统一走 `FoliaColors.line2`（1px）+ 现有阴影 Token；不要为 hex 墙单独发明颜色。

---

## 11. 数据契约与状态恢复

| 概念 | sonnet | Kotlin 落地 |
|---|---|---|
| 集合入口卡 | `GridItem.rawCollection` | `HomeCard`（已有）→ 打开后解析曲目 |
| 曲目卡 | `GridItem.rawTrack`（`SongResult`） | `domain.model.Track` |
| 集合/曲目模式 | `mode: 'collection'\|'tracks'` | 枚举 `GridMode` |
| 布局恢复 | `sessionStorage` `folia_gridview_state:v2:*` | `PreferencesPort`/`rememberSaveable`（进程级） |
| 语义焦点（看到哪首） | 浏览会话 `setFocusedEntry` | `HomeViewModel`/新 `GridState` 持有 |

**硬要求**：相机位置（`dragX/dragY`）、焦点 `focusedIndex`、筛选词**必须放状态持有者**（ViewModel/StateHolder），不放 `rememberSaveable`——否则配置变更/进程重建即丢失，且无法做跨 renderer 恢复（这是 sonnet 明确花代码防的 bug）。

---

## 12. 转场契约（可后置）

morph「移形换影」依赖 DOM 属性名握手（`gridMorphContract.ts`）：`data-folia-morph-frame`、`data-folia-grid-item-id`、`data-folia-active-grid`、`data-folia-leaving-grid` 等。**复刻第一阶段不实现 morph**，但卡片根节点**预留稳定 id 语义**（`GRID_CARD_ITEM_ID_ATTR` = `data-folia-grid-item-id`），避免二期做转场时推倒重来。卡片入场动画（`opacity 0→1, scale 0.98→1, rotateY -90→0`，0.42s ease `[0.22,1,0.36,1]`）与退场（0.36s ease `[0.4,0,0.2,1]`）已在 05 号文档覆盖。

---

## 13. 模块化与耦合规范（落到 Kotlin）

### 13.1 允许的耦合（正常交互，保留）

1. `screen → feature → kit → token` 单向向下（03 号已有）。
2. `feature.hexgrid` 依赖 `state` 的**只读快照**（`GridUiState`）+ **事件 lambda**，不依赖 `ViewModel` 具体类型。
3. `state` 依赖 `integration`（`CoverLoader`/`LibraryCatalog`）与 `domain` 契约——已有，保持。
4. 纯几何函数（§2/§4）**只依赖 `Double/Float` 与数据类**，无 Compose 依赖，可单测。

### 13.2 禁止的耦合 / 必须修的缺陷（本轮实测发现）

| # | 缺陷 | 位置 | 处置 |
|---|---|---|---|
| D1 | **`FoliaSize` 重名冲突**：token 里 `iconButton=32.dp`，`CollectionScreen.kt` 私有对象又定义 `36.dp` | `ui/screen/home/CollectionScreen.kt:161` | 删私有对象，统一用 token |
| D2 | **feature 依赖 state 具体类型**：`GridCard/GridSlider` 直接吃 `state.home.HomeCard` | `ui/feature/home/*` | 改为 feature 自有不可变 UI 模型（`GridCardUi`），screen 层做映射 |
| D3 | **`FoliaGrid` Token 语义混淆**：现在放的是 Grid3DSlider（A）参数 | `ui/theme/FoliaTokens.kt` | 拆成 `FoliaCardRail`（A）+ 新建 `FoliaHexGrid`（B），互不混用 |
| D4 | **焦点/相机状态放 UI 层**：`LocalSectionState` 用 `rememberSaveable` | `ui/screen/home/HomeScreen.kt` | 相机/焦点移入 ViewModel/StateHolder（§11） |
| D5 | **逐卡 `produceState` 取封面**：无法做视口预加载，千卡必卡 | `ui/feature/home/GridCard.kt` | hex 墙改为「按 `renderedIndexes` 预加载」的封面缓存层 |
| D6 | **文案硬编码**（"播放全部/返回/文件夹/专辑…"）未走 i18n | `CollectionScreen.kt` 等 | 提取文案键（对齐 sonnet `t()`） |

### 13.3 目标包结构（新增部分，不新建 Gradle 模块）

```
ui/feature/hexgrid/
  geometry/   HexCoord.kt        // CubeCoord/HexGridCoord + 螺旋 + roundCube（纯 Kotlin）
              HexFalloff.kt      // computeHexCardFrame + 默认值/边界（纯 Kotlin）
              GridBreakpoint.kt  // 四档断点表 + 半径派生（纯 Kotlin）
  view/       HexGridView.kt     // 宿主：画布 + 拖拽手势
              HexCardFrame.kt    // 单卡 frame 的 Compose 封装（scale/alpha/zIndex）
              PolaroidCard.kt    // 两种布局卡片
              GridChrome.kt      // 返回/标题/同步胶囊
  state/      HexGridState.kt    // 相机(dx,dy) + 焦点 + 可见下标 + 恢复
ui/theme/     FoliaHexGrid.kt    // B 套专属 Token（spacing/断点/衰减常量）
```

### 13.4 质量门禁（新增，并入 03 号 §6 的 `check_ui.sh`）

- 几何/衰减文件 `grep -rn "Compose|androidx.compose"` → **0 命中**（纯函数）。
- `FoliaHexGrid` 与 `FoliaCardRail` 常量交叉引用 → 0 命中。
- 卡片帧计算只用 `computeHexCardFrame`，禁止在 Composable 里重写 `scale/alpha/zIndex` 公式。
- 相机/焦点状态不出现在 `ui/feature/hexgrid/**` 的可变状态里（只读 + 事件）。

---

## 14. 与现有 folia-kotlin-android 的衔接

| 现有代码 | 处置 |
|---|---|
| `ui/feature/home/GridSlider.kt` + `GridCard.kt` | **保留**（A 套，首页横滑卡流） |
| `ui/screen/home/CollectionScreen.kt` | **替换**：由 LazyColumn 列表改为 hex 墙（B 套）宿主；返回/标题/播放全部按 §9 |
| `ui/theme/FoliaTokens.kt` | 拆 `FoliaGrid` → `FoliaCardRail`（迁移现有引用），新增 `FoliaHexGrid` |
| `state/home/HomeViewModel.kt` + `LocalHomeModel.kt` | 保留；新增 `GridState`（相机/焦点/恢复）与按视口预加载的封面接口 |
| `domain/Track`、`integration/CoverLoader`、`di/AppModule` | **不动**；封面预加载只在 app 层扩展 `CoverLoader` 的批量能力 |

---

## 附：一页速查（施工时贴在旁边）

```
断点(<768) card 180×280  spacing 205×270  maxDist 420  lod 280→320
断点(<1440) card 220×330  spacing 250×320  maxDist 500  lod 340→385
断点(<2000) card 250×375  spacing 285×365  maxDist 580  lod 400→450
断点(≥2000) card 280×420  spacing 320×410  maxDist 660  lod 450→510
baseX = x*SX + z*SX/2 ; baseY = z*SY
clipRadius = viewportR + cardR + 200 ; renderRadius = clipRadius + max(S)*0.75
scale = 1.1 - (1.1-minScale)*t ; opacity = 1-(1-minOpacity)*t ; zIndex = round(50-49t)
center spring(220,28) ; wheel spring(560,48,0.65) ; drag elastic 0.05, power 0.16, tc 220
play 渐显 distance<40 ; queue 渐隐 lodStart..lodEnd ; 焦点提交 180ms
```

---

## 15. 落地记录（v1.0，2026-12-04）

按本契约完成第一轮 Compose 复刻，包结构即 §13.3：

| 文件 | 行数 | 契约对应 |
|---|---|---|
| `ui/feature/hexgrid/geometry/HexCoord.kt` | 187 | §2 坐标/螺旋/可见下标（纯 Kotlin，已单测验证 31 项全过） |
| `ui/feature/hexgrid/geometry/HexFalloff.kt` | 120 | §4 衰减帧计算（纯 Kotlin） |
| `ui/feature/hexgrid/geometry/GridBreakpoint.kt` | 140 | §3 断点/半径派生/dragBounds（纯 Kotlin） |
| `ui/theme/FoliaHexGrid.kt` | 160 | §13.3 B 套专属 Token（出厂值/边界/Chrome/卡片尺寸/scrim 停靠点） |
| `ui/feature/hexgrid/state/HexGridState.kt` | 132 | §5.1/§11 HexGridCameraState（Saver 恢复）+ HexCoverCache（D5 预加载） |
| `ui/feature/hexgrid/view/HexCardFrame.kt` | 97 | §6 offset/graphicsLayer 延迟读取 + zIndex 离散派生 |
| `ui/feature/hexgrid/view/HexGridView.kt` | 394 | §5/§6/§8 宿主：两层过滤窗口化、拖拽/惯性/居中、首次定位一次性 |
| `ui/feature/hexgrid/view/PolaroidCard.kt` | 350 | §7 两种布局 + HexGridItemUi（D2）+ scrim（§10） |
| `ui/feature/hexgrid/view/GridChrome.kt` | 118 | §9 返回/标题/胶囊 |
| `ui/screen/home/CollectionScreen.kt` | 157 | §14 重写为 hex 墙宿主（tracks/fullBleed），删除私有 FoliaSize（D1） |
| `ui/theme/FoliaTokens.kt` | — | D3：`FoliaGrid` → `FoliaCardRail`（A 套），GridSlider 引用已迁移 |

**门禁结果（§13.4）**：geometry 层 0 Compose/Android 命中；两套 Token 零常量交叉；帧公式只在 `computeHexCardFrame`。

**已知差异 / 二期项**：
- 滚轮平移（§5.4）、方向键最近邻与 Escape 阶梯（§8.2）桌面交互未绑定（移动端判定不适用，差异表 H3）；
- `dragElastic 0.05` 以硬边界 clamp 表达（无越界回弹）；惯性 timeConstant 220ms 为帧级指数衰减实现；
- morph 转场（§12）未实现；卡片入场 0.42s ease 动画待接入；
- polaroid 布局已实现但集合页当前走 fullBleed（tracks 模式）；collection 模式接入时切换 `layoutMode`；
- 文案硬编码（D6 i18n）为全局后续项；最小/最大衰减（minScale/minOpacity）尚未接设置页（Token 已留边界常量）。
