# 25 · 米偌（miro）歌词样式移植记录

> 上游：`folia-major/src/components/visualizer/miro/`（`entry.tsx`、`tuning.ts`、`VisualizerMiro.tsx`、`miroTiming.ts`、`miroPaper.ts`、`MiroSnowNight.tsx`、`MiroSnowFall.ts`、`nebbiaSceneGlsl.ts` 等）
> 本端：`domain/.../lyrics/miro/`（纯 Kotlin） + `app/.../ui/player/lyric/miro/`（Android Canvas + GLES 3.0）
> 原则：按上游源码逐行一比一复刻；平台层确实无法一一对应的地方全部登记在 §5，不臆造、不另加功能。

---

## 1. 实现边界与文件对照

| 上游 | 本端 | 说明 |
|---|---|---|
| `entry.tsx`（`mode:'miro'`、`order:29.25`、`showsBackground`、`renderQuickControls` 三开关） | `LyricVisualStyle.MIRO`、`PanelAppearanceRows.kt` 的 `lyricStyleIcon` / `lyricStyleParams`、`FoliaIcons.StyleMiro` / `Snowflake` | 样式图标按上游 glyph 两段路径复刻；快捷开关 Snowflake / ArrowUpDown / Blend 对应雪夜 / 译文互换 / 背景透明 |
| `tuning.ts`（defaults、normalize、merge） | `MiroTuning.kt`、`LyricVisualStyle.toMiroTuning()`、`LyricStyleSettings.fromSettings`、设置页与快捷开关写入层 | 默认 `{snowNight:false, swapTranslation:false, transparent:false, keywordColors:true, themeColorMix:1}`；`snowNight = snowNight && !transparent`；`themeColorMix` 夹 0..1；打开雪夜先写 `miro_transparent=false`、打开透明先写 `miro_snow_night=false`（对应上游 `merge` 补丁） |
| `miroTiming.ts`（`miroPage`、`miroPageMotion`、`hasWordTiming`、`miroTiming`、`swapMiroLine`） | `MiroTiming.kt` | 全毫秒 Double 口径，逐公式对齐；`hasWordTiming` 保留「与 `LyricTiming.buildTimedWords` 逐项比对」分支；`swapLine` 译文可读且 ≠ 原文时主行换译文、原主行进 translation |
| `VisualizerMiro.tsx`（`palette`、`preparePage`、`draw`、`layout`、CSS 题注/字幕/逐字书写） | `MiroPalette.kt`、`MiroPaperView.kt`、`MiroCanvasView.kt`、`MiroLyrics.kt` | 纸面径向渐变 + 36 条正弦细线在独立纸面层；题注、逐字素书写、行内字幕、透明/雪夜合成、字体解析与时钟推进在歌词层 |
| `miroPaper.ts` | `MiroPaperView.drawPaper` | 1600×900 坐标系：`cx = 800 + 440*cos(0.4*t)`，中心 `(cx,380)` 半径 10 → `(800,450)` 半径 1060；36 条曲线 `y = 615 + 125*sin(x/358 + 0.74t + 0.032k) + 50*sin(x/197 - 0.87t + 0.045k) + 4k + amplitude*cos(x/200 + t)`，振幅 `40 * clamp(power)` |
| `MiroSnowNight.tsx` / `nebbiaSnowFall.ts` / `nebbiaSceneGlsl.ts` | `MiroSnowNightView.kt`、`MiroSnowFlakesView.kt`、`MiroSnowFall.kt`、`MiroSnowShaders.kt` | 雪夜街景 GLES 3.0 + 飘雪 2D 画布，四层叠放与常量逐项对齐 |
| `FontStrokesGlyph` 手写笔画数据 | `MiroStroke.kt` | AnimCJK 中线笔画 + 圆头笔刷逐笔描线；差异见 §5 |
| `LyricSettingsSheet` / `VisualizerShell` / `MiroSnowNight` 挂载 | `LyricStage.kt`、`PlayerScreen.kt`、`ThemeParkScreen.kt` | 整屏分支不套 padding、不叠共享底部字幕；透传 `staticMode`、`isPreviewMode` |
| `PreviewPlaceholder.ts`（`VIS_PLAYGROUND_PREVIEW_PLACEHOLDERS`）/ `useThemeParkPreviewClock.ts` | `domain/.../lyrics/PreviewPlaceholder.kt`、`ThemeParkScreen.kt` | 内置样歌「神文之诗」/「野芝麻」逐字逐词时间轴、译文、罗马音、`loopDuration` 与合成音频功率一比一移植；主题乐园内置示例与米偌截图测试均改读上游样歌数据 |

### 设置项与默认值

| 上游键 | 本端键 | 默认 | 上游文案（zh-CN，逐字一致） |
|---|---|---|---|
| `miro_snow_night` | `LyricStyleKeys.MIRO_SNOW_NIGHT` | `false` | 雾笺 · 雪夜街道 |
| `miro_swap_translation` | `MIRO_SWAP_TRANSLATION` | `false` | 主歌词与译文互换 |
| `miro_transparent` | `MIRO_TRANSPARENT` | `false` | 背景透明 |
| `miro_keyword_colors` | `MIRO_KEYWORD_COLORS` | `true` | 关键字着色 |
| `miro_theme_color_mix` | `MIRO_THEME_COLOR_MIX` | `1` | 主题色占比 |

`resetLyricAppearanceSettings` 同步补齐以上 5 个默认值。

---

## 2. 渲染与时序（逐项对齐）

### 2.1 合成判定

```
desktop      = !isPreviewMode && transparentBackground
snowNight    = tuning.snowNight && !desktop
transparent  = tuning.transparent || desktop || snowNight
color        = snowNight ? 0xFFFFF9EE : palette.ink
frozen       = staticMode
```

`LyricStage` 为米偌传入**原始主题色**（不经 `colors.forLyrics()` 二次混色），以对齐上游 `theme.backgroundColor / accentColor / primaryTextColor / secondaryTextColor`。

### 2.2 调色板

`miroPalette(colors, light, mix)` 按上游 `blend` 语义：

- `center = blend(paper[0], mix(bg, accent, 0.18))`
- `edge = blend(paper[1], bg)`
- `wave = mix(light?0xFF494635:0xFF99E5FF, accent, mix, light?26/255:50/255)`
- `ink = blend(light?0xFF111925:0xFFFFF9EB, primary)`
- `caption = blend(light?0xFF6A5941:0xFFFFDA98, secondary)`

其中 `paperColors(light)`：亮 `{0xFFFFFBEE, 0xFFDBD7C6, 0x1A494635}`，暗 `{0xFF21485A, 0xFF070F20, 0x3299E5FF}`。

### 2.3 页与字素时序

- `page.end = if (next <= line.end + 600ms) next else line.end`；`enter = min(1000/6, span*0.3)`，`exit = min(160, span*0.22)`，`duration = max(1, min(next, endTime) - start)`。
- `opacity = ease(elapsed/enter) * ease((end-time)/exit)`；`lift = still ? 0 : 24*(1-clamp(elapsed*3))^3`；`zoom = still ? 1 : 0.94 + 0.1*clamp(elapsed/duration)`。注意 `pageMotion` 第三参用 `staticMode`（与上游一致，不是 `frozen`）。
- `finish = min(end - min(80, span*0.12), page.end - page.exit - min(40, span*0.05))`；`latestStart = finish - min(120, span*0.4)`；`overlap = max(1.35, glyphs.length*0.22)`；`step = min(span*0.84, finish-start)/(glyphs.length-1+overlap)`；有词轴时 `startTime = max(line.start, min(word.start, latestStart))`，否则 `line.start + i*step`；`writeTime = timed ? max(resolveWriteWindowEnd(start, word.end)-start, min(1, span*overlap/glyphs.length)) : step*overlap`；`duration = max(1, min(writeTime, finish-start))`。
- 逐字绘制：`t < startTime` 跳过；`progress = min(1, (t-startTime)/duration)`；有笔画且 `progress < 1` 时走书写笔画；否则 `globalAlpha = opacity * progress` 绘制字素。
- 页内字距：`advance = measureText(char at 100px)/100 + 0.065`；`fontPx = min(h*0.23, min(h*(snow?0.108:0.136)*lyricsFontScale, w*0.84/max(1,total)))`；从 `-total*fontPx/2` 开始逐个累加。
- 题干位置：`translate(w/2, h*((tracks 非空 ? (snow?0.45:0.475) : 0.5) + lift/900))` + `scale(zoom, zoom)`。

### 2.4 题注与行内字幕

- 常规纸面：`small = min(w/85, h/46)`、`margin = w*0.054`；`500 small sans-serif` + `letterSpacing=0.15em` 写 `FOLIA   /   MIRO` 于 `(margin, h*0.076)` `maxWidth=w*0.36`；右对齐曲名于 `(w-margin, h*0.076)` `maxWidth=w*0.48`；`alpha=0.2` 横线 `y=h*0.122`；左下 `italic small*1.3 serif` 的 `%02d` 序号、`small*4` 横线、`small*1.15 sans` 歌手于 `h*0.92`。
- 雪夜：`italic small*1.55 serif` 居中曲名于 `(w/2, h*0.936)` `maxWidth=w*0.8`，其余常规题注不画。
- 行内字幕：`size = min(h*0.07, small*(snow?2.1:1.85)*subtitleFontScale)`，`italic serif`，颜色 `snow ? 0xFFFFDDA6 : palette.caption`，每行 `y = max(fontPx*0.85, h*(snow?0.165:0.15)) + i*size*1.25`，`maxWidth=w*0.82`；米偌自带行内字幕，不叠 `LyricSubtitleOverlay`。

### 2.5 预览样歌与音频功率

- 主题乐园内置示例与米偌截图直接读取 `PreviewPlaceholder.DEFAULT`（上游 `VIS_PLAYGROUND_PREVIEW_PLACEHOLDERS.default`「神文之诗」）：4 行 0.7–14.4s，逐字/逐词时间轴（字符 `start + duration*i/n`、词 `start + duration*i/tokens`）、译文、罗马音与 `loopDuration = 14.4s`；曲名沿用上游传给视觉器的 `Cappella Preview`、歌手 `Folia`，`previewStartOffset = 0`。`RESERVED`（「野芝麻」）同口径移植。
- `audioPower` 两条口径与上游一致：预览（`useThemeParkPreviewClock` / `useClockTap`）直接用合成帧 `rms = wave(0.2, 0.0024, 0.16, 0.18)`、`audioPowerMax = 1`；播放桥（`usePlaybackVisualizerBridge`）先 `bass^1.8`、`lowMid^2`，再 `((bass + lowMid)/2)^3`，本端以 `RealtimeFrame.mid` 近似 `lowMid`。无实时帧或全零时沿用上游呼吸值 `(sin(now/2000)+1)*20/255`。
- 默认纸面判定：深色内置主题 `MIDNIGHT`（对齐 `DEFAULT_THEME` #09090b / #f4f4f5）在 `themeColorMix = 1` 下是深灰径向渐变 + 乳白波纹；浅色 `DAYLIGHT`（对齐 `DAYLIGHT_THEME` #f5f5f4 / #ea580c）是暖米白纸面 + 橙色波纹。按上游 `drawMiroPaper(ctx, ..., canvas.width/1600, canvas.height/900)` 的 1600×900 非等比缩放，竖屏下波纹会沿纵向拉长，这与上游网页端窄窗口表现一致。

### 2.6 雪夜街景与飘雪

- 叠层顺序与上游一致：`#172236` 底 → GLES 街景（`alpha=0.7`）→ 竖直渐变 `0x40FFF1D8 / 0x33172236 / 0x80101A30` → 2D 飘雪 → 主画布。
- 着色器由上游 `nebbiaSceneGlsl.ts` 抽取，去掉 `bldAt` 与楼群缓存分支，保留 `uDay / uSnowNight / uSnowLight` 与 `snowGround / snowDisc / snowman`；常量 `uFogB=0.048, uBus=0.55, uNeon=1, uSnowNight=1, uDay=0, uSnowLight=0.18, uScenery=15`，`uRes` 取 CSS 宽高（像素宽 / density），与上游 `clientWidth/clientHeight` 一致。
- 时钟：`t = frozen ? 74 : timeMs/1000`；`|dt| < 1/30` 不更新；街景 `fall.step(dt>0 && dt<0.25 ? dt : 0, 1, 0.55)`，雪片 `pack` 用 `previous`（与上游一致）。
- 飘雪两层：`{n:240, r:[0.9,1.7], vy:[45,75], alpha:0.3, p:0.2, sway:[1,3]}`、`{n:70, r:[2,3.2], vy:[95,140], alpha:0.5, p:0.55, sway:[2,5]}`；`k=H/1000`、`slantOf(w) = -0.45*max(0, w*(1+0.5*(w-1)))`、每片 10 float；雪画布逻辑尺寸 `min(1, 1440/cssW, 900/cssH)`。
- 街景调色取 `NebbiaLyrics.paletteOf(colors, wordColors)`（已改为 `internal`），只更新 uniform，不重建着色器。

---

## 3. 横竖屏适配

- 所有米偌公式（纸面 1600×900 缩放、`small = min(w/85, h/46)`、`margin = w*0.054`、`fontPx` 的双轴约束、字幕 `maxWidth = w*0.82`、题注各行百分比定位）直接以视图像素宽高代入，横竖屏各自重算，不是把竖屏拉伸。
- `MiroCanvasView.onSizeChanged` 把 `page = null` 重排当前页（等价上游 `layout()` 里的 `page = null` + `ResizeObserver`）；`MiroSnowNightView.onSurfaceChanged` 按 density 换算 CSS 尺寸并设置 `uRes`；`MiroSnowFlakesView.onDraw` 按当前 CSS 尺寸重算雪画布并重置 `previous`。
- `LyricStage` 整屏分支中米偌走 `Box(fillMaxSize)`，不套列式 padding、不叠共享底部字幕；`PlayerScreen` / `ThemeParkScreen` 的 `staticMode` 与 `isPreviewMode` 透传到 `MiroLyrics`，使预览模式不触发 `desktop` 让位。

---

## 4. 验证

- `JAVA_HOME=/opt/jdk17 ANDROID_HOME=/opt/android-sdk ./gradlew :app:compileDebugKotlin :domain:test :app:testDebugUnitTest` 全部通过（需 `JAVA_TOOL_OPTIONS=-Djava.awt.headless=true` 以运行既有的 AWT 排版预览工具）：domain 935 项、app 222 项，0 失败。
- 新增 `PreviewPlaceholderTest` 2 项：核对默认/备用样歌的标题、循环时长、逐行时间轴、逐词/逐字切分、译文与罗马音与上游 `PreviewPlaceholder.ts` 一致。
- 新增 `MiroTimingTest` 11 项：页边界、淡入淡出/上浮/推近、词轴判定、词色、真实词轴、译文互换、字幕轨、设置解析与 normalize。
- 新增 `LyricStylesPortraitScreenshotTest.miro` / `.miroLight` 与 `LyricStylesLandscapeScreenshotTest.miro` / `.miroLight`（上游样歌「神文之诗」，深色与浅色主题各一张，默认纸面走 Canvas2D，可直接出图）：`build/screenshots/lyric-miro-{portrait,light-portrait,landscape,light-landscape}.png` 均通过，肉眼核对纸面径向渐变、36 条波纹、题注、逐字歌词与行内译文在竖屏 393×852dp / 横屏 852×393dp 下按各自宽高比例排版；并用上游 `drawMiroPaper` 公式独立复现同帧纸面，与本端截图逐像素口径一致。
- `PanelControlLevelsScreenshotTest.stylePreviewIcon` 补 `MIRO -> FoliaIcons.StyleMiro`，测试编译通过。
- 雪夜街景与飘雪走 GLES 3.0 `TextureView`，Robolectric 下无法捕获像素；其横竖屏实际画面需在真机验证。
- 新增 `MiroPaperThrottleTest` 3 项，覆盖首帧必绘、33ms 节流与 seek 回退立即重绘；修复 `lastDrawMs` 溢出后纸面波纹恢复随播放时钟流动，同时保留 30fps 节流与歌词逐帧流畅度。
- 新增 `MiroPaperWaveTest` 2 项：逐点比对 `MiroPaperWave.fillLine` 与上游 `miroPaper.ts` 原式（4 组时刻 × 3 组振幅 × 4 条波纹 × 82 点，误差 < 1e-4），并验证步长 20 折线中点误差 < 0.2px。发布 APK 重新签名产出，`versionCode=201 / versionName=0.2.1` 不变，V2 签名 `CN=Folia` 校验通过。

---

## 5. 平台差异登记（上游无对应入口 / 映射）

| 项 | 上游 | 本端 | 理由 |
|---|---|---|---|
| 手写笔画 | 受限 AI 推理输出的 `FontStrokesGlyph{pens, outlines, brush}`（轮廓 + 笔刷） | `assets/nebbia/strokes.bin`（AnimCJK 中线，1024 格）；按 `FONT_EM=0.78`、`BASELINE=0.8` 映射到字位，用圆头笔刷（`strokeWidth = perEm*0.085`，`Cap.ROUND` / `Join.ROUND`）沿每笔中线逐笔描出，写完保持描线不再跳回填充字体；仅 `isModelChar` 范围内的汉字/假名走笔画（0x4E00..0x9FFF、0x3041..0x3096、0x30A1..0x30FA、0x30FC、0x3005），其余字符走普通淡入 | 不集成受限模型权重（授权不覆盖移植版）；AnimCJK 中线已随包提供。逐笔书写顺序与圆头笔触对齐，但无模型轮廓/笔压变化，呈单线圆头手写体；早先「共用离屏 Bitmap + 逐笔 DST_IN」会在硬件加速下整排同字，随后「字形遮罩裁切」观感较糙，均已改为直接逐笔描线 |
| 字体 | 无自定义字体时 SimSun（雪夜 KaiTi），题注/字幕 `Georgia, serif` | 主题无自定义字体时 SANS 回退到内置「四季春加糖 CJK SC」衬线（SERIF，`monet_serif.ttf`），其余沿用 `fontStyle.toMonetFontFamily()`；字重 `resolveThemeFontWeight` 夹 100..900 按 10 取整；题注/字幕用系统 `serif` 斜体、`sans-serif-medium`、`sans-serif` | Android 无 SimSun / KaiTi / Georgia；内置衬线体比系统无衬线更接近上游纸面手写观感，仍非上游模型字形 |
| 字号滑杆 | 主题 `lyricsFontScale`（默认 1） | 全局 `visuals.fontScale`（默认 1.2，0.7..1.9） | 本端无主题级字号滑杆，与其它样式统一 |
| 音频功率 | 播放桥 `process((bass+lowMid)/2, 3)`（各频带先 `bass^1.8` / `lowMid^2`）；预览 `useThemeParkPreviewClock` 直接给 `audioPower = wave(...)`、`audioPowerMax=1`；静默 `(sin(now/2000)+1)*20` | 预览取合成帧 `rms`，播放取 `((bass^1.8 + mid^2)/2)^3`；无帧或全零时 `(sin(now/2000)+1)*20/255` 换算为 0..1 纸面振幅 | 本端实时帧归一化到 0..1，且 `RealtimeFrame` 无 `lowMid` 字段，以 `mid` 近似 |
| 词轴判定 | 比对 `buildTimedWords` 全等判定是否估算词轴 | 同口径比对 `LyricTiming.buildTimedWords`；`ParsedLyricLine` 无 `estimatedWordTiming / syllables` 字段，故不含 `syllables` 分支 | 数据模型差异 |
| 行内字幕 | `subtitleContentMode` + `showSubtitleTranslation` + `hideTranslationSubtitle` | `SubtitleSettings.contentMode` + `visible`；`resolveMonetSubtitleTracks` 后过滤 `readableMiroText` | 复用本端字幕设置，不另造一套 |
| 雪夜街景 GL 分辨率 | 后备街景画布 `scale = min(0.25, 384/w, 216/h)` | 直接在 `GlTextureView` 全分辨率绘制，无降采样后备缓冲 | 本端 `GlTextureView` 自管 EGL 全屏表面；逻辑与 uniform 一致，仅像素密度不同 |
| 静态模式 / 预览模式 | `staticMode`、`backgroundStaticMode`、`isPreviewMode` | 仅透传 `staticMode`（`frozen=staticMode`）与 `isPreviewMode`（控制 `desktop`） | 本端无独立 `backgroundStaticMode` 入口 |
| 显示项开关 | `emit('showText')` 远端控制 | `MiroSpec.showText = true` | 本端无对应远端开关 |
| 波纹采样步长 | `drawMiroPaper` 每 `x += 10` 取点（163 点/条，36 条共 5868 段） | `x += 20`（82 点/条，2952 段），公式不变 | 折线中点相对上游原式的最大误差 < 0.2px（实测最高频项约 0.06px），肉眼不可分辨，路径光栅化开销减半 |
| 纸面层刷新率 / 时钟订阅 | 单个 `requestAnimationFrame` 循环逐帧画完整纸面 + 歌词 | `MiroPaperView` 独立渲染并按 33ms（约 30fps）节流；`MiroPaperWave` 预计算 `x` 处三角基值并用和角公式展开，每帧三角调用从 36×82×3 降到 36×4+2，采样步长 20 使路径段数减半；径向渐变 Shader 按 8 纸面单位量化缓存（重建次数降约 87%）；`MiroSnowFlakesView` 同样按 33ms 节流，避免 60fps 重复绘制同一帧雪花；`MiroCanvasView` 逐帧（60fps）画题注/歌词；时钟与实时帧只在 `snapshotFlow` 中读取，Compose 组合不订阅每帧状态；`MiroStrokeRenderer` 缓存字形度量与每笔长度；节流判定抽为 `shouldRedrawThrottled`，首帧哨兵用 `-1L`（`Long.MIN_VALUE` 会让 `ms - lastDrawMs` 长整型溢出成负数，导致 `invalidate()` 永不触发、波纹完全静止） | 全屏渐变 + 36 条正弦细线占单帧绘制约 88%，高分屏竖屏下逐帧重绘会掉帧；纸面波形相位速率仅 0.74/0.87 rad/s，30fps 与 60fps 视觉几乎无差，歌词仍逐帧流畅。进一步压低主线程单帧成本后，偶发长任务与由播放时钟跳帧导致的「丢一段书写动画」明显减少 |
