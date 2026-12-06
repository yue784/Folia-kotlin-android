# folia-kotlin

[![CI](https://github.com/yue784/folia-kotlin/actions/workflows/ci.yml/badge.svg)](https://github.com/yue784/folia-kotlin/actions/workflows/ci.yml)
[![Version](https://img.shields.io/badge/version-0.1.10-orange)](app/build.gradle.kts)
[![Platform](https://img.shields.io/badge/Platform-Android%208%2B-green.svg?logo=android)](https://developer.android.com/)
[![Kotlin](https://img.shields.io/badge/Kotlin-2.4.0-7F52FF.svg?logo=kotlin)](https://kotlinlang.org/)
[![License: AGPL-3.0](https://img.shields.io/badge/License-AGPL--3.0-blue.svg)](LICENSE)

> **Folia 风格的安卓原生音乐播放器。** Kotlin 2.4 + Jetpack Compose 构建界面层，C++20 编写实时音频引擎，以 MediaStore 本地曲库为数据源，不依赖任何在线音源服务。

---

## 项目定位

本项目是 [chthollyphile/folia-major](https://github.com/chthollyphile/folia-major)（PC 端 Folia）设计语言的 Android 原生移植。与把 Web 界面装进 WebView 的做法不同，本项目用原生 Kotlin/Compose 重写表现层，并用 C++20 + Oboe 实现低延迟音频链路。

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
| WAV / FLAC / MP3 | [dr_libs](https://github.com/mackron/dr_libs) | 单文件解码器编入 `libfolia.so`，主机上有真解码单测 |
| AAC / M4A / OGG / OPUS / AMR | Android MediaCodec | 通过 NDK 调用系统解码器 |
| WMA / APE 等 | 可选 FFmpeg | 桌面构建若 `pkg-config` 找到库则自动启用；Android 侧需自行提供预编译产物 |

### 调音

- **双层调音 UI**：简单层（直通 / 预设 / 低音 / 高音 / 交叉 / 宽度 / 前级）与高级层（PEQ 逐段 + Canvas 图形 EQ 拖节点）共享同一份 `Prescription`，切换不丢参数
- **注册表驱动的 DSP 链**：RG / 前级 / PEQ / 交叉馈送 / 宽度 / 音调 / 响度 / 声道矩阵 / 真峰限幅 / TPDF 抖动，按信号链顺序接入，中性时结构性旁路
- **参数平滑**：`rt::SmoothedValue` 一处实现、全链复用，消除拖动与切方案时的咔哒声
- **多套调音方案**：命名、新建、重命名、删除、切换；整库持久化，旧单配方数据自动迁移为"默认方案"
- 配方以 proto3 单一线格式编解码，Kotlin 编码 / C++ 解码同一份字节

### 架构

```
app/        Compose 壳、Hilt 组装点、前台服务、MediaSession   ← 唯一知道具体实现是谁的模块
  ├── domain/   纯 Kotlin：模型 + 契约（import android.* 会编译失败）
  ├── data/     MediaStore 曲库 + DataStore 配方存储
  └── engine/   JNI 实现 PlayerController + CMake/C++20 引擎
```

引擎内部依赖只能单向：`rt / model ← dsp ← core ← bridge`，`decode` 只经 `audio_source.h` 向上暴露。实时路径纪律：音频回调内无锁、无分配、无系统调用、无日志、无 JNI，只做原子读写与内存拷贝。

## 快速开始

环境要求：JDK 17、Android SDK（compileSdk 35）、build-tools 36.0.0（AGP 9 默认值）、NDK 27。Gradle 由 wrapper 固定为 9.1.0；Kotlin 2.4.0 由 AGP 内置 Kotlin 提供，无需单独应用 `kotlin-android` 插件。Oboe 通过 Maven prefab 引入，无需 vcpkg。

```bash
echo "sdk.dir=/path/to/android-sdk" > local.properties
./gradlew :app:assembleDebug
./gradlew :app:assembleRelease   # 开启 R8 + 资源压缩，产物约 5MB
```

> Release 构建依赖两项配置，改动时别关掉：`app.ndkVersion` 必须声明，否则 AGP 找不到
> strip 工具，会把带完整调试符号的 `.so` 打进包（单 `libfolia.so` 就从 374KB 涨到 3.05MB）；
> `isMinifyEnabled` 必须为 true，否则 `material-icons-extended` 的 1.1 万个图标类会全部进 dex
> （本应用实际只用 51 个）。

主机侧验证（不需要 NDK / Android）：

```bash
cmake -S engine -B engine/build-host -G Ninja -DCMAKE_BUILD_TYPE=Debug
cmake --build engine/build-host
./engine/build-host/tests/folia_tests

./gradlew :domain:test
./gradlew :engine:test
```

解码测试用 ffmpeg 现场生成 FLAC / MP3 / M4A 素材，不把二进制塞进仓库；没有 ffmpeg 时只跑自造 WAV 的用例。

本机实测结果：

```
BUILD SUCCESSFUL
app-debug.apk 13 MB
lib/{arm64-v8a,armeabi-v7a}/libfolia.so  +  liboboe.so
JNI 导出 20 个符号，与 Kotlin external 声明逐一对齐
```

## 项目状态

当前版本 **0.1.10**（versionCode 11），处于公开开发阶段。

- **已实证**：C++ 引擎与解码在主机上真编译、真跑、真解码（含 seek、EOF、单声道映射、字节级比对）；APK 完整构建，native 库打进两个 ABI，JNI 符号与 Kotlin 声明一致。
- **未实证**：真机运行。MediaCodec 解码路径、Oboe 输出、通知与音频焦点仅做到"编译正确 + 逻辑自洽"。请在真机上验证后再决定是否合入下游。
- **尚未实现**：Vulkan 舞台 / MSDF 歌词 / 封面（阶段 5）、FIR 卷积与 HRTF/SOFA 空间处理、ReplayGain 自动扫描、SAF 目录 / 网络流。

已知边界：不做重采样；5.1 / 7.1 只取前两路；AAC 末尾按帧对齐可能多出几十毫秒静音；曲库只扫 MediaStore。

## 上游与致谢

| 项目 | 关系 | 协议 |
| --- | --- | --- |
| [chthollyphile/folia-major](https://github.com/chthollyphile/folia-major) | PC 原版与设计参照（`main` @ `0.8.2`，只读）；UI 结构、交互与设计语言的唯一基准 | 见上游仓库 |
| [furry-maimai-fork/folia-sonnet](https://github.com/furry-maimai-fork/folia-sonnet) | 早期 Android 参考实现，UI 结构曾借鉴 | 见上游仓库 |
| [mackron/dr_libs](https://github.com/mackron/dr_libs) | 内置 WAV / FLAC / MP3 单文件解码 | Public Domain (Unlicense) 或 MIT-0 |
| [Google Oboe](https://github.com/google/oboe) | Android 低延迟音频输出 | Apache-2.0 |
| [FFmpeg](https://ffmpeg.org/) | 可选桌面兜底解码，不随仓库分发 | LGPL / GPL，取决于构建方式 |
| Android MediaCodec | 系统级 AAC / M4A / OGG / OPUS / AMR 解码 | Android SDK |

同时感谢 Kotlin、Jetpack Compose、AndroidX、Hilt、Djinni、protobuf 等开源项目。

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
