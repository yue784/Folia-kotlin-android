# Egloo（vendor 说明）

本目录下的 `Egloo-MIT.txt` 是 Egloo 的原始许可文本，随源码一并保留。

| 项 | 值 |
|---|---|
| 上游 | https://github.com/natario1/Egloo |
| 版本 | v0.6.1（`library/build.gradle.kts` 的 `versionName`） |
| 提交 | `2c13ab2`（2021-09-23，最后一条提交） |
| 许可 | MIT，Copyright (c) 2019 Mattia Iavarone |
| 引入位置 | `gl/src/main/java/com/otaliastudios/opengl/` |

## 为什么 vendor 而不是依赖 Maven

上游自 2021 年后停更，release 产物停留在 v0.6.1；而本项目的 GL 底座需要在它上面继续加
FBO 池、精灵批、文字图集与上下文恢复。直接依赖 Maven 会导致无法修改底层实现，
因此把 MIT 源码纳入本仓库自行维护，许可与署名按 MIT 要求保留。

## 做了哪些改动

只做「让 KMP 源码在普通 Android library 模块里编译」所必需的结构调整，**没有改任何 API 行为**：

1. 合并 `commonMain` 与 `androidJvmMain` 两个 source set，去掉 Kotlin Multiplatform 的
   `expect` / `actual` 关键字，只保留 Android 实现（`EglCore`、`EglSurface`、
   `EglWindowSurface`、`GlFlatProgram`、`internal/egl.kt`、`internal/gl.kt`、
   `internal/misc.kt`、`types/buffers.kt`、`geometry`）。
2. 删除 `commonMain/core/EglNativeCore.kt` 末尾仅用于 KMP 的
   `expect class EglCore : EglNativeCore` 声明；Android 实现由 `core/EglCore.kt` 提供。
3. 包名、类名、公开 API 全部保持原样，便于对照上游文档与后续升级。
4. `internal/annotations.kt` 的 `AndroidJvmRequiresApi` 保留为 `typealias RequiresApi`。

## 维护约定

- 升级上游时，先 diff `library/src/commonMain` 与 `library/src/androidJvmMain`，
  再按上述规则重新合并；不要直接覆盖整目录，否则会丢掉 common 里的具体基类
  （`EglNativeSurface`、`EglNativeWindowSurface`、`GlNativeFlatProgram`、`Buffer.dispose`）。
- 本项目新增的能力放在 `dev.folia.gl` 包，不要改 `com.otaliastudios.opengl` 的语义。
