# 参与贡献

感谢你对 Folia 的兴趣！本文档说明如何搭建环境、理解代码结构并提交改动。

## 开发环境

- JDK 17（Temurin 或同版本）
- Android Studio（AGP 8.7.3，compileSdk 35，NDK 27.0.12077973，CMake 3.22.1）
- 最低支持 Android 8.0（API 26）

仓库的 `settings.gradle.kts` 已按环境区分仓库源：本地开发优先使用国内镜像，CI 使用官方源。一般无需改动。

## 代码结构

| 模块 | 说明 |
|------|------|
| `domain/` | 纯 Kotlin/JVM 模块，定义契约与领域模型，不依赖 Android |
| `data/` | DataStore / MediaStore 实现，只依赖 domain 接口 |
| `engine/` | C++ 音频引擎 + JNI 桥接，Oboe 输出 |
| `app/` | Android UI（Compose）、DI（Hilt）、组装各模块 |

**分层原则**：上层依赖下层的接口，不直接 import 实现（例如 UI 不 import `dev.folia.data.*`）。domain 不允许 `import android.*`。

## 本地验证

```bash
# C++ 引擎单测
cmake -S engine -B build-host -G Ninja -DCMAKE_BUILD_TYPE=Release -DFOLIA_BUILD_TESTS=ON
cmake --build build-host --parallel
ctest --test-dir build-host --output-on-failure

# Kotlin 领域层单测
./gradlew :domain:test
```

CI 会自动运行以上两项。当前应用仍在开发中，打包 job 暂未启用。

## 提交 Pull Request

1. 从 `main` 切出分支，例如 `feature/xxx` 或 `fix/xxx`。
2. 保持改动聚焦，一个 PR 做一件事。
3. 提交前跑通本地验证命令。
4. 填写 PR 模板（变更说明、类型、测试）。
5. PR 需要至少 1 人 review 且两项 CI 检查通过才能合并；`main` 已开启分支保护。

## 提交信息

推荐 Conventional Commits 风格：

```
feat: 新增均衡器预设
fix: 修复切歌时的崩溃
docs: 更新贡献指南
chore: 升级依赖版本
```

## 行为准则

参与本项目即表示你同意遵守 [行为准则](CODE_OF_CONDUCT.md)。

## 许可证

本项目采用 AGPL-3.0 许可证，详见 [LICENSE](LICENSE)。
