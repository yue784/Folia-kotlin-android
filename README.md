# folia-kotlin

[![CI](https://github.com/yue784/folia-kotlin/actions/workflows/ci.yml/badge.svg)](https://github.com/yue784/folia-kotlin/actions/workflows/ci.yml)
[![Version](https://img.shields.io/badge/version-0.1.10-orange)](app/build.gradle.kts)
[![Platform](https://img.shields.io/badge/Platform-Android%208%2B-green.svg?logo=android)](https://developer.android.com/)
[![Kotlin](https://img.shields.io/badge/Kotlin-2.4.0-7F52FF.svg?logo=kotlin)](https://kotlinlang.org/)
[![License: AGPL-3.0](https://img.shields.io/badge/License-AGPL--3.0-blue.svg)](LICENSE)

> **Folia 风格的安卓原生音乐播放器。** Kotlin 2.4 + Jetpack Compose 构建界面层，Media3 ExoPlayer 驱动解码与输出，以 MediaStore 本地曲库为数据源，不依赖任何在线音源服务。

---

## 项目定位

本项目是 [chthollyphile/folia-major](https://github.com/chthollyphile/folia-major)（PC 端 Folia）设计语言的 Android 原生移植。与把 Web 界面装进 WebView 的做法不同，本项目用原生 Kotlin/Compose 重写表现层，用 Media3 ExoPlayer 承接解码、输出与媒体会话，调音链以 media3 `AudioProcessor` 的形式插在音频输出路径上。

早期 UI 曾参考 [furry-maimai-fork/folia-sonnet](https://github.com/furry-maimai-fork/folia-sonnet) 的结构；当前以 `folia-major` 0.8.2 为唯一设计基准，按 [docs/ui-replication/](docs/ui-replication/) 中的施工文档逐步重建。

## 核心特性

### 播放

- 本地曲库：MediaStore 扫描 + 权限处理
- 播放 / 暂停 / 上一首 / 下一首 / 拖进度 / 音量，队列在引擎侧而非 UI 侧
- 后台播放 + 通知栏 + 锁屏 + 耳机线控（MediaSession + 前台服务 + 音频焦点）
- 音频设备切换：接入或拔出蓝牙、耳机时，引擎投递边沿事件，上层重建输出流并恢复进度与状态，避免"播放中却无声"

### 解码

| 格式 | 方案 | 说明 |
| --- | --- | --- |
| WAV / FLAC / MP3 / AAC / M4A / OGG / OPUS / AMR | Media3 ExoPlayer | 渐进式容器由 ExoPlayer 解析，音频轨交给平台 MediaCodec（或 ExoPlayer 内置解码器）解码 |
| WMA / APE 等冷门格式 | 不支持 | 原生引擎已移除；如确有需要，后续可另接 ExoPlayer 扩展解码模块 |

解码与输出不再经过 `libfolia.so`：ExoPlayer 的 `DataSource` 直接读 `content://` / `file://`，无需再把 URI 换成 fd。

### 调音

- **双层调音 UI**：简单层（直通 / 预设 / 低音 / 高音 / 交叉 / 宽度 / 前级）与高级层（PEQ 逐段 + Canvas 图形 EQ 拖节点）共享同一份 `Prescription`，切换不丢参数
- **注册表驱动的 DSP 链**：RG / 前级 / PEQ / 交叉馈送 / 宽度 / 音调 / 响度 / 声道矩阵 / 真峰限幅 / TPDF 抖动，按信号链顺序接入，中性时结构性旁路
- **media3 实现**：整条链接在一个 `AudioProcessor` 里（`FoliaDspAudioProcessor`），由 `DefaultAudioSink` 在写 AudioTrack 前调用；直通时逐字节拷贝，不做逐样本运算
- **参数平滑**：`rt::SmoothedValue` 一处实现、全链复用，消除拖动与切方案时的咔哒声
- **多套调音方案**：命名、新建、重命名、删除、切换；整库持久化，旧单配方数据自动迁移为"默认方案"
- 配方以单行文本线格式（`~` 分隔）编解码，由 `DataStorePresetRepository` 纯 Kotlin 实现；旧 8 段数据缺新段时回落默认值，升级不丢配置

### 架构

```
app/        Compose 壳、Hilt 组装点、Media3 MediaSessionService   ← 唯一知道具体实现是谁的模块
  ├── domain/   纯 Kotlin：模型 + 契约（import android.* 会编译失败）
  ├── data/     MediaStore 曲库 + DataStore 配方存储 + 在线歌落盘缓存
  └── engine/   Media3/ExoPlayer 实现 PlayerController + AudioProcessor 调音链
```

引擎内部的纪律：`Media3Player` 把队列映射到 ExoPlayer 播放列表，所有播控收敛到应用主线程；
`FoliaDspAudioProcessor` 在音频线程上无锁、无分配、无日志，只做标量运算与内存拷贝；参数经 `AtomicReference` 交接，不阻塞实时路径。

## 快速开始

环境要求：JDK 17、Android SDK（compileSdk 35）。Gradle 由 wrapper 固定为 9.1.0；Kotlin 2.4.0 由 AGP 内置 Kotlin 提供，无需单独应用 `kotlin-android` 插件；播放栈为 Media3 ExoPlayer 1.5.x，由 Maven 依赖引入，不需要 NDK / CMake / Oboe。

```bash
echo "sdk.dir=/path/to/android-sdk" > local.properties
./gradlew :app:assembleDebug
./gradlew :app:assembleRelease
```

也可以直接走封装好的脚本（自动设置 JDK 17 与 SDK 路径，可选 `debug|release|lint|test|clean`）：

```bash
scripts/build-android.sh release
```

> Release 构建仍开启 R8 与资源压缩：`material-icons-extended` 提供 1.1 万个图标类，
> 本应用实际只用 51 个，不混淆会把整库打进 dex。

纯 JVM 侧验证：

```bash
./gradlew :domain:test
```

解码与调音不再有主机侧 C++ 单测：链路改由 media3 `AudioProcessor` 实现，正确性以真机听感与
`dumpDiagnostics()` 的欠载/错误读数为主。APK 不再包含 `libfolia.so` / `liboboe.so`。

## 项目状态

当前版本 **0.1.10**（versionCode 11），处于公开开发阶段。

- **已实证**：`domain` 契约与测试在纯 JVM 上通过；`app` 的 Compose / Hilt / Media3 组装为单一 ExoPlayer 实例，MediaSessionService 复用同一播放器。
- **未实证**：真机听感。ExoPlayer 解码路径、AudioProcessor 调音链、媒体通知与音频焦点需在真机上逐项验证后再决定是否合入下游。
- **已知边界**：DSP 交叉馈送为简化版（不建模耳间延迟/HRTF）；限幅无前瞻；参数在缓冲区边界切换，极端快速拖动可能有极轻微阶跃。
- **尚未实现**：Vulkan 舞台 / MSDF 歌词 / 封面（阶段 5）、FIR 卷积与 HRTF/SOFA 空间处理、ReplayGain 自动扫描、SAF 目录 / 网络流。

## 上游与致谢

| 项目 | 关系 | 协议 |
| --- | --- | --- |
| [chthollyphile/folia-major](https://github.com/chthollyphile/folia-major) | PC 原版与设计参照（`main` @ `0.8.2`，只读）；UI 结构、交互与设计语言的唯一基准 | 见上游仓库 |
| [furry-maimai-fork/folia-sonnet](https://github.com/furry-maimai-fork/folia-sonnet) | 早期 Android 参考实现，UI 结构曾借鉴 | 见上游仓库 |
| [AndroidX Media3](https://github.com/androidx/media) | ExoPlayer 解码/输出、MediaSessionService 会话与通知 | Apache-2.0 |
| Android MediaCodec | 平台音频解码后端 | Android SDK |

同时感谢 Kotlin、Jetpack Compose、AndroidX、Hilt、DataStore 等开源项目。

## 开源协议

本项目采用 **GNU Affero General Public License v3.0（AGPL-3.0）**，完整文本见 [LICENSE](LICENSE)。

Copyright (c) 2026 yue784

- 第三方组件保持各自原协议，不因本项目协议而改变。
- AGPL-3.0 第 13 条要求：若你基于本项目提供网络服务，需向服务使用者提供对应修改版本的完整源码。

## 文档

- [docs/ui-replication/](docs/ui-replication/) — UI 复刻的九份施工文档：阶段索引、UI 结构对照、按钮与控件清单、模块划分与依赖图、功能接通方案、动效参数表、设计 Token 表、差异与决策登记表、技术栈与换算规范、接口缺口说明。
- [engine/third_party/README.md](engine/third_party/README.md) — 内置第三方解码库的来源与许可说明。

## 贡献

Issue 与 Pull Request 欢迎。提交前请先跑通主机侧单测与 `:app:assembleDebug`，并在 PR 中说明真机验证情况。真机运行是当前最需要社区帮助的部分。
