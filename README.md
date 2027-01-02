# folia-kotlin-android

[![CI](https://github.com/yue784/folia-kotlin-android/actions/workflows/ci.yml/badge.svg)](https://github.com/yue784/folia-kotlin-android/actions/workflows/ci.yml)
[![Version](https://img.shields.io/badge/version-0.1.0-orange)](app/build.gradle.kts)
[![Platform](https://img.shields.io/badge/Platform-Android%208%2B-green.svg?logo=android)](https://developer.android.com/)
[![Kotlin](https://img.shields.io/badge/Kotlin-2.4.0-7F52FF.svg?logo=kotlin)](https://kotlinlang.org/)
[![License: AGPL-3.0](https://img.shields.io/badge/License-AGPL--3.0-blue.svg)](LICENSE)

> **用 Kotlin 复刻上游 Folia 的 Android 原生端。** Kotlin 2.4 + Jetpack Compose 构建界面，Media3 ExoPlayer 驱动解码与输出；以 MediaStore 本地曲库为底座，同时接入网易云、酷狗、QQ、飞牛（fnOS）与洛雪音源。调音链以 Media3 `AudioProcessor` 的形式插在音频输出路径上，不含 native 库。

> [!WARNING]
> **当前为测试版（v0.1.0），尚未正式发布。** 功能与在线接口仍在验证中，可能存在不稳定或未完成的部分，仅供测试与体验，请勿用于生产环境。正式版发布后本提示会移除。

---

## 项目定位

> 项目目前处于**测试阶段**，当前版本 0.1.0（versionCode 14）为测试版，接口与功能持续迭代中。

本项目是用 Kotlin 原生复刻上游 [chthollyphile/folia-major](https://github.com/chthollyphile/folia-major)（PC 端 Folia）的 Android 端。与把 Web 界面装进 WebView 的做法不同，本项目用 Kotlin / Jetpack Compose 重写表现层，用 Media3 ExoPlayer 承接解码、输出与媒体会话。

当前以 `folia-major` 0.8.2 为设计基准，按 [docs/ui-replication/](docs/ui-replication/) 中的施工文档逐步重建。唯一的 WebView 用途是运行用户主动导入的洛雪 JS 音源（只暴露网络与几个工具函数，碰不到文件与账号）。

## 核心特性

### 播放

- 本地曲库：MediaStore 扫描 + 权限处理；在线曲目走统一的取流 / 加密缓存通道
- 播放 / 暂停 / 上一首 / 下一首 / 拖进度 / 音量，队列在引擎侧而非 UI 侧
- **现场持久化**：进程重启后恢复队列、当前下标、播放进度、随机/循环与 FM 来源；位置 5 秒一写，`ON_STOP` 立即落盘
- **私人 FM**：网易云 / 酷狗 / QQ 的平台推荐；飞牛在 NAS 曲库里服务端漫游；洛雪从榜单里挑（无账号，不冒充个性化）
- 缓存开关（默认开）与多音源同时播放；音频设备切换时重建输出流并恢复进度
- 后台播放 + 通知栏 + 锁屏 + 耳机线控（MediaSession + 前台服务 + 音频焦点）

### 音源

| 音源 | 登录方式 | 能力 |
| --- | --- | --- |
| 网易云 / 酷狗 / QQ | 扫码 / 账号 | 搜索、推荐、私人 FM、歌单、歌词 |
| 飞牛音乐（fnOS） | 服务器地址 + 账号密码 | 搜索、播放、歌词、歌单、漫游 FM、红心写回 NAS |
| 洛雪音源 | 免登录；**需导入至少一份启用的音源才显示** | 酷我公开搜索 / 歌词 / 榜单 / 榜单 FM，以及自定义 JS 音源取址 |

飞牛登录支持 FN ID 短码与完整地址，密码以 sha256 传输，串流请求头透传到播放与缓存。洛雪没有账号也没有自带曲库，所以没装音源时它不会出现在歌单墙、推荐页、搜索来源和账户页；设置页仍保留入口供导入第一份音源。

### 解码

| 格式 | 方案 | 说明 |
| --- | --- | --- |
| WAV / FLAC / MP3 / AAC / M4A / OGG / OPUS / AMR | Media3 ExoPlayer | 容器由 ExoPlayer 解析，音频轨交给平台 MediaCodec 或内置解码器 |
| WMA / APE 等冷门格式 | 不支持 | 原生 C++ 引擎已移除，可后续再接 ExoPlayer 扩展 |

### 调音

- **十段图形 EQ**：31 Hz – 16 kHz，±12 dB，Q=1.41；推子就是引擎里的 10 段 PEAK，与「参数」页共用同一份 `Prescription`，不新增落盘字段
- **参数层**：逐段改频率 / 增益 / Q，Canvas 曲线拖节点；与推子双向同步
- **DSP 链**：RG / 前级 / PEQ / 交叉馈送 / 宽度 / 音调 / 响度 / 声道矩阵 / 真峰限幅 / TPDF 抖动，按信号链顺序接入，中性时结构性旁路
- 多套命名方案，整库持久化；配方为单行文本线格式，旧数据自动迁移
- 音频线程上无锁、无分配、无日志；参数经 `AtomicReference` 交接

### 歌单、探索与引导

- **私有歌单**：跨来源聚合，同一个歌单里可以混排本地曲目与网易云 / 酷狗 / QQ / 飞牛的在线曲目。条目按稳定 key 去重（`local:<id>` / `online:<provider>:<media>`），Room 存储 + 位置索引，支持改名、排序、移除；收藏歌单固定存在且不可删除。两套皮肤共用「添加曲目」与「管理曲目」两个面板：墙面书脊态也保留「更多」入口，加完歌不必切回网格就能继续加、继续删
- **`.folia` 歌单文件**：纯文本逐行格式（首行 `#FOLIA-PLAYLIST 1`，字段 URL 编码、制表符分隔），导入导出走 SAF；另兼容 M3U / M3U8（`#EXTINF` + `folia://` 自定义 URI），导入时按文件名与 `标题|歌手` 两级匹配本地曲库，未匹配条目计数提示
- **无缝过渡**：两档策略——淡入淡出用固定时长的等功率交叉（不看拍），自动混音按拍网格对齐入口与窗口（至少 8 拍，没有拍点分析的曲子自动退回淡入淡出）；首尾静音裁剪跟随轻量分析结果；过渡被中途走完时新曲从当前增益用 120 ms 补满，不再一帧跳到满音量
- **在线取流**：队列里在线曲只放 `folia-online://` 占位地址，播到那一首才向平台换真实地址；当前曲播放时就会预解析后面两首（顺序执行，一次只打一个平台接口，顺带把整首落进加密缓存），切歌不再卡在接缝上；解析有 12 秒上限，超时或平台不给地址一律按「跳过下一首」处理，不会整队停住；跳过之后下一首起播成功会自动撤掉错误提示
- **元数据兜底**：占位地址随身带歌名 / 歌手 / 专辑 / 时长，自定义音源取址时靠它回平台匹配；酷狗的云歌单、收藏与榜单常把歌手和专辑裁掉，详情接口一次请求同时补封面、歌手与专辑，列表里不再出现莫名的「未知歌手」
- **探索页**：按「推荐歌单 → 每日推荐 → 私人 FM」组页，支持多音源切换与分区「更多」翻页；平台原生提供 `exploreFeed` 时直接用，否则由本地 `ExploreComposer` 拼装并把封面回填成可直接播放的条目
- **点歌顺序**：探索页点某一首时，把它放在队列首位、其余曲目随机打乱，避免每次都从平台给的顺序听起
- **推荐偏好**：均衡 / 更熟悉 / 多探索三档直接改变分区顺序与推荐歌单配额，每日推荐与私人 FM 的条数也在本端真实生效。平台支持写偏好时落平台，否则落本机设置
- **思索（Ponder）引导**：7 个内建教程覆盖首页 / 播放器 / 搜索 / 歌单 / 探索 / 设置。Android 没有 DOM，因此不做上游那种合成骨架演示，改为在真实界面上用锚点挖洞高亮 + 底部分步字幕；已读记录独立落盘，可随时重置

### 架构

```
app/        Compose 壳、Hilt 组装点、Media3 MediaSessionService   ← 唯一知道具体实现是谁的模块
  ├── domain/   纯 Kotlin：模型 + 契约（import android.* 会编译失败）
  ├── data/     MediaStore 曲库、DataStore 配方/现场、在线平台 API、加密缓存、洛雪音源运行时
  └── engine/   Media3/ExoPlayer 实现 PlayerController + AudioProcessor 调音链
```

---

## 构建环境

| 项 | 版本 / 说明 |
| --- | --- |
| JDK | **17**（AGP 9 / Gradle 9 下限；JDK 20+ 会因 toolchain 解析失败而中断） |
| Android SDK | `platforms;android-35`、`build-tools;36.0.0`、`platform-tools` |
| NDK / CMake / Oboe | **不需要**：引擎已是 Kotlin + Media3，没有 native 代码 |
| Gradle | wrapper 固定 9.1.0 |
| Kotlin | 2.4.0，由 AGP 内置 Kotlin 提供，不单独应用 `kotlin-android` |
| 媒体栈 | androidx.media3 1.5.x，Maven 依赖引入 |
| minSdk / targetSdk | 26 / 35（Android 8.0+） |

本机二选一设置 SDK 路径：

```bash
echo "sdk.dir=/path/to/android-sdk" > local.properties
# 或导出 ANDROID_HOME（scripts/build-android.sh 会写 local.properties）
```

常用命令：

```bash
# 构建
./gradlew :app:assembleDebug
./gradlew :app:assembleRelease

# 全部单测（448 个）
./gradlew :domain:test :data:testDebugUnitTest \
  :engine:testDebugUnitTest :app:testDebugUnitTest

# 封装入口：debug|release|lint|test|clean
scripts/build-android.sh release
```

Release 开启 R8 与资源压缩：`material-icons-extended` 提供 1.1 万个图标类，本应用实际只用 51 个，不混淆会把整库打进 dex。未配置签名 secrets 时回退 debug 签名，产物仍可安装。

> **Robolectric 单测**会用到两份 `android-all-instrumented` jar（SDK 34 / 35）。它们现在由 Gradle 从仓库解析后放到 `app/build/robolectric-sdk/`，Robolectric 只读本地目录；不再让它自己用裸 HTTP 去 Maven Central 拉包（GitHub Actions 共用出口 IP 时容易吃 429）。升级 Robolectric 或改 `@Config(sdk = ...)` 时要同步 `app/build.gradle.kts` 里的两份坐标。

仓库依赖优先级写在 `settings.gradle.kts`：`CI=true` 用官方源，本地开发用国内镜像优先、官方源回退。更多环境与 CI 细节见 [docs/build-and-ci.md](docs/build-and-ci.md)。

## CI

| Job | 做什么 |
| --- | --- |
| `kotlin-unit-tests` | JDK 17 + `:domain:test`，纯 JVM，反馈最快 |
| `android-build` | JDK 17 + SDK 35；编译 Debug / Release，跑 `data` / `engine` / `app` 单测，上传报告与 Debug APK |

发布走 `release.yml`：推 `v*` 标签时构建 Release、校验签名、上传 APK 与 R8 mapping。

早先工作流里有一个 `cmake -S engine` 的主机 C++ 任务，但仓库从没有 `CMakeLists.txt`（引擎早已切到 Media3），导致所有 PR 必红；现已移除。

## 项目状态

当前版本 **0.1.0**（versionCode 14，测试版）。646 个单元测试在本地与 CI 配置下全过，`assembleDebug` / `assembleRelease` 均成功。

- **已验证**：领域契约、数据层映射与编解码、歌单 `.folia` / M3U 往返、推荐偏好清洗与探索页排序、思索已读与门控、Compose 关键屏出图、构建与混淆链路。
- **需真机验证**：飞牛漫游 FM 与红心写回、洛雪自定义音源取址、各平台登录态下的探索页与推荐偏好、歌单里混合本地与在线条目的连续播放。在线接口无法在无账号的构建环境里联调。
- **已知边界**：DSP 交叉馈送为简化版（不建模耳间延迟 / HRTF），限幅无前瞻；洛雪榜单条目没有封面，榜单页用占位块；探索页翻页只支持首屏之后的单分区加载，没有无限滚动。

## 上游与致谢

本项目是对上游 Folia 的复刻与致敬：界面语言、交互结构与功能设计均来自 [chthollyphile/folia-major](https://github.com/chthollyphile/folia-major)（PC 端 Folia）。没有上游原作与社区的开源工作，就不会有这一个项目。

| 项目 / 技术 | 在本项目中的角色 | 协议 |
| --- | --- | --- |
| [chthollyphile/folia-major](https://github.com/chthollyphile/folia-major) | 上游原版：设计语言、界面与功能参照（`main` @ `0.8.2`，只读） | 见上游仓库 |
| [AndroidX Media3](https://github.com/androidx/media) | ExoPlayer 解码/输出、MediaSessionService 会话与通知 | Apache-2.0 |
| Jetpack Compose | 全部界面的声明式 UI 框架 | Apache-2.0 |
| Kotlin / Coroutines | 开发语言与异步运行时 | Apache-2.0 |
| Hilt (Dagger) | 依赖注入 | Apache-2.0 |
| Room / DataStore / WorkManager | 歌单与配方存储、设置与现场持久化、后台分析调度 | Apache-2.0 |
| [Lucide Icons](https://github.com/lucide-icons/lucide) | 线性图标（`icons-lucide` Compose 移植） | ISC |
| [ZXing](https://github.com/zxing/zxing) | 网易云扫码登录的二维码编码 | Apache-2.0 |
| Android MediaCodec | 平台音频解码后端 | Android SDK |

同时感谢所有上游与社区开源项目的作者和贡献者。

## 开源协议

本项目采用 **GNU Affero General Public License v3.0（AGPL-3.0）**，完整文本见 [LICENSE](LICENSE)。

Copyright (c) 2026 yue784

- 第三方组件保持各自原协议，不因本项目协议而改变。
- AGPL-3.0 第 13 条要求：若你基于本项目提供网络服务，需向服务使用者提供对应修改版本的完整源码。

## 文档

- [docs/ui-replication/](docs/ui-replication/) — UI 复刻的施工文档：结构对照、控件清单、模块划分、动效参数、设计 Token、差异登记等。
- [docs/build-and-ci.md](docs/build-and-ci.md) — 构建环境、依赖镜像、CI 任务说明与常见失败排查。

## 贡献

Issue 与 Pull Request 欢迎。提交前跑通 `:domain:test :data:testDebugUnitTest :engine:testDebugUnitTest :app:testDebugUnitTest` 与 `:app:assembleDebug`，并在 PR 中说明真机验证情况。
