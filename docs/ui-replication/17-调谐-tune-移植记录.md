# 17 · 调谐（tune）歌词样式移植记录

> 上游：`folia-major/src/components/visualizer/tune/`（22 个 TS/TSX 文件 + `fonts/README.md` + `fonts/fusion-pixel-10px.fpx`）
> 本端：`domain/.../lyrics/tune/`（纯 Kotlin） + `app/.../ui/player/lyric/tune/`（GLES 3.0 表面）
> 原则：逐行按源码移植；平台层无法一一对应的地方全部登记在 §4，不臆测。

---

## 1. 实现边界与文件对照

| 上游 | 本端 | 说明 |
|---|---|---|
| `fonts.ts` / `lyrics.ts`（pixelFont、prepareLyrics、wrapLine、planLyrics、layoutLyrics、clearLyrics、sungLeft） | `TuneFont.kt`、`TuneLyrics.kt` | FPX1 字体解析（两行像素合一块，块码 1 上 / 2 下 / 3 整格）；缺字走 Canvas 回退、再缺画 10 宽盒子；空白 / 格式字符宽 0，空格 4；三车道排版与 GAP=4 |
| `keywords.ts`、`wordColoring.ts`、`utils/themeColorMath.ts`、`oklab.ts` | `TuneKeywords.kt`、`TuneColorMath.kt` | 关键字匹配与着色；OKLCH 调明度保证对纸色对比度 ≥ 3 |
| `runtime.ts`（palette、feel/pace/frame/tick/refresh/swap、canvasGlyphs、reserveTop、weight、scale） | `TuneRuntime.kt` | 两个时钟（场景 30fps 整格推进、横幅逐帧滑动）；换场景 800ms `wipe` 溶解；网格尺寸/字重/顶部留白变化时重建 |
| `mood.ts` | `TuneMood.kt` | idle/nod/step/jump/wave/sit；MIN_HOLD 1.5s；有节拍表走 heard 时钟，否则低音起音估拍；hype/quiet 迟滞 |
| `pet.ts` | `TunePet.kt` | 31 种小动作、权重/冷却/关键词偏好；mulberry32 随机，种子由歌曲种子派生 |
| `tricks.ts` | `TuneTricks.kt` | 31 种动作姿态补丁与 `perform` 合并 |
| `actor.ts` | `TuneActor.kt`、`TuneCanvas.kt` | 原版 48×48 像素小人与道具锚点；浅纸面 1px 墨色 40% 描边 |
| `portraits.ts` | `TunePortraits.kt` | 7 个 persona 调色板、发型/翅膀/尾巴/饰品/手臂/眼睛/嘴逐行描画 |
| `props.ts` | `TuneProps.kt`（`TunePropPainter`） | 书、杯、溜溜球、纸飞机、伞、花、猫、墨镜、鸟、鱼等 17 种道具 |
| `effects.ts` | `TuneEffects.kt` | 睡觉 Z、哼歌、气泡、抓头、左右看、纸飞机、蝴蝶、灯/炊烟/唱片机音符、星光、月亮、接雪、风筝、比心、萤火虫 |
| `decorations.ts` | `TuneDecorations.kt` | 各角色标志性小装饰（音符、月牙、星星等） |
| `stage.ts` | `TuneStage.kt` | 场景停点表、走路循环、相机 8 采样、`hillGround`、`actAt` |
| `landscape.ts`、`scenes.ts` | `TuneLandscape.kt`、`TuneScenes.kt` | 飞行/山丘/屋里/雪地四套场景（天空、山脊、地面、树、云、雪、雨窗、家具字符画） |
| `display.ts` | `TuneView.kt` 片元着色器 | 与上游 GLSL 逐行一致：RGBA8 字符网格 + 128×12 ASCII 图集、粗字重向右加粗 / 细字重裁边、块码、gemini 棱镜色、透明背景 |
| `lyricLayer.ts` | `TuneView.kt` 横幅层 + `TuneBannerPainter.kt` | `SCALE=4`，真实颜色整像素不透明；已唱/未唱两块 UV 裁剪；未唱按 `light` 整块 alpha；逐帧小数格位置 |
| `VisualizerTune.tsx`、`entry.tsx`、`tuning.ts`、`TuneSettingsPanel.tsx` | `TuneLyrics.kt`、`TuneTuning.kt`、`PanelLyricsTab.kt` | 样式入口、默认调谐 `{original, auto, keywordColors=true}`、四场景片段、角色网格（静息姿态按上游裁剪框放大） |

## 2. 渲染与几何

- 网格几何：`cell = max(w/380, h/360, min(w,h)*scale/120)`，`cols = round(w/cell)`，`rows = round(h/(2*cell))`；`floor = floor(rows*0.74)`，`horizon = floor(rows*0.56)`。随视图宽高实时重算，因此横竖屏都会得到不同网格（横屏列多、竖屏行多），不是把竖屏布局拉伸。
- 三层绘制顺序与上游一致：全屏字符网格（不混合）→ 48×48 角色 sprite（预乘 alpha）→ 歌词横幅 sprite。GL 表面见 `TuneView.kt`，沿用 `GlTextureView` + `GlSpriteBatch`（顶点 x,y,u,v,rgba，RGBA8 最近邻纹理）；整屏 pass 用 `gl_VertexID` 全屏三角。
- 字号：横幅像素图 `rows = 2*font.height`、`SCALE=4`，水平按 `cellWidth/SCALE`、垂直按 `cellHeight/2/SCALE` 缩放，使一个横幅像素正好是 `cellWidth` 见方（终端格 1:2）。

## 3. 横竖屏适配

- 网格、角色 sprite 尺寸（`min(w,h)/115`）、字符格宽高、字幕安全区（`LyricStage` GL 分支：横屏 76dp / 竖屏 124dp）都随宽高变化。
- `TuneView.onSurfaceChanged` 记录新宽高；每帧 `glViewport(0,0,w,h)`；`TuneGrid` / `planLyrics` 在 `refreshIfNeeded` 里按新的 `cols/rows` 重建并递增 `lyricGeneration`，横幅贴图缓存随之清空重建。
- 挂载冒烟测试覆盖竖屏 `w393dp-h852dp-xxhdpi` 与横屏 `w852dp-h393dp-xxhdpi` 两类（`LyricStylesScreenshotTest` 的 `tune()`）。

## 4. 平台差异登记（上游无对应入口 / 映射）

| 项 | 上游 | 本端 | 理由 |
|---|---|---|---|
| 音频能量 | 分析器频段均值再 `pow(value/255, boost)*255` | `RealtimeFrame` 0..1 ×255：`power = rms*255`、`bass = bass*255`；无信号（rms/bass/mid/treble/bands 全 0）时 `breath=(sin(wall/2000)+1)*20` | 本端实时帧已是归一化能量；`data:audio` 的静音判定用 `!silent` 对应上游 `!spectrum || spectrum.length > 0` |
| 节拍 | `beat_this` 事件 + `beatFxLive` 就绪保持 1500ms | 沿用本端先例：`visuals.beatReactive` 开关，强度 `clamp(beatIntensity*2, 0, 2)`；`beatsMs/downbeatsMs` 合并；切歌保持 1500ms；无节拍时走低音起音 | 与 Diorama 的节拍时钟映射保持一致 |
| 透明背景 | `background.transparent` / 主界面视频 | `transparentBackground` 传入 `uStyle.w`；`PlayerScreen` 对 TUNE 不挂 `MonetBackdrop`（上游 `background:false`） | 本端透明背景选项 |
| 顶部和声预留 | 有和声行时 `reserveTop` | `0` | 本端暂无和声字幕实现 |
| 字号 | 主题 `lyricsFontScale`，运行时夹到 0.65..1.35 | 沿用全局字号滑杆 `visuals.fontScale`（默认 1.2，0.7..1.9），引擎内同样夹到 0.65..1.35 | 本端只有全局字号设置；>1.35 与默认 1.2 的差异已在 `TuneLyrics.kt` 注释说明 |
| 字重 | `resolveThemeFontWeight(theme, 500)` | `FoliaTheme.fontWeight` 经 `resolveTuneFontWeight(raw, 500)` 归一 | 主题字段已有 |
| 静态模式 / 主歌词显隐 | 独立开关 | `staticMode=false`、`showText=true` | 本端无独立入口 |
| 字体回退 | 页面自带字体/无则盒子 | Android `Canvas` + `Typeface.SANS_SERIF`，alpha>110 视为点亮，bit15 最左 | `TuneGlyphFallback` 由 app 提供 |
| 字体许可 | `public/licenses/tune/*.txt` | `app/src/main/assets/licenses/tune/*.txt` 并登记 `THIRD-PARTY.md` | 随 APK 分发保留许可 |

## 5. 验证

- `GRADLE_USER_HOME=<home> gradle :domain:test :app:compileDebugKotlin` 通过（环境需 JDK 17 与 Android SDK 35 / Build-Tools 36）。
- 新增 `TuneDomainTest` 5 项：真实 `.fpx` 解析与缺字回退；种子哈希与场景选择；调色/字重归一；引擎竖屏→横屏→切雪地→换 gemini 角色的推进；暂停时网格不重画但歌词按播放头重排。
- 新增横竖屏 Robolectric 挂载用例：`LyricStylesPortraitScreenshotTest.tune`、`LyricStylesLandscapeScreenshotTest.tune` 均通过。
- 测试发现并修复：`TuneLyrics.OPENING` 正则字符类内 `[` 未转义（Java 正则报 `PatternSyntaxException`，上游 JS 合法），已改为 `[\\[\\({（【「『《〈]`。
