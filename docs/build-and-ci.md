# 构建环境与 CI

本文说明本仓库需要的本机环境、Gradle 任务、依赖镜像策略，以及 CI 上几个「看起来像代码坏了的红」到底是什么原因。

## 1. 本机环境

| 依赖 | 要求 | 备注 |
| --- | --- | --- |
| JDK | 17 | AGP 9 / Gradle 9 的下限。JDK 20+ 会因 Java toolchain 解析失败直接中断 |
| Android SDK Platform | 35 | `compileSdk = 35` |
| Android SDK Build-Tools | 36.0.0 | Release 打包与 `apksigner` |
| platform-tools | 任意近期版本 | adb |
| Gradle | wrapper 9.1.0 | 用 `./gradlew`，不要用手装的版本 |
| Kotlin | 2.4.0 | AGP 内置 Kotlin 提供，顶层插件只额外应用 Compose / Hilt / KSP |
| NDK / CMake / Oboe | **不需要** | 引擎已是 Kotlin + Media3 ExoPlayer，仓库里没有 native 代码 |

SDK 路径二选一：

```bash
echo "sdk.dir=/path/to/android-sdk" > local.properties
# 或导出 ANDROID_HOME，scripts/build-android.sh 会写 local.properties
```

## 2. 构建与测试

```bash
# Debug / Release
./gradlew :app:assembleDebug
./gradlew :app:assembleRelease

# 全部单测（448 个）
./gradlew :domain:test :data:testDebugUnitTest \
  :engine:testDebugUnitTest :app:testDebugUnitTest

# 只跑某一类
./gradlew :domain:test                    # 纯 Kotlin 契约层
./gradlew :data:testDebugUnitTest         # DataStore / 飞牛 / 洛雪解析
./gradlew :engine:testDebugUnitTest       # 播放器状态机
./gradlew :app:testDebugUnitTest          # ViewModel / Compose 出图 / DataStore

# 封装脚本（自动设置 JDK 17 与 SDK 路径）
scripts/build-android.sh [debug|release|lint|test|clean]
```

产物：

- APK：`app/build/outputs/apk/{debug,release}/app-*.apk`
- 截图：`app/build/screenshots/*.png`（Robolectric + `decorView.draw(Canvas)`，用于视觉校对）
- 测试报告：`*/build/test-results/`

改版本号同时改 `app/build.gradle.kts` 里的 `versionCode` 和 `versionName`；本版是 1 / 0.0.1（测试版）。

## 3. 依赖仓库策略

`settings.gradle.kts` 按环境分流：

- `CI=true`（GitHub Actions）：Google / Maven Central / Gradle Plugin Portal，海外直连稳定；
- 本地开发：阿里云 / 腾讯云镜像优先，官方源回退。

增加依赖时优先用 `gradle/libs.versions.toml` 的 version catalog，不要在各模块里写散落的版本号。

## 4. Robolectric 的 android-all jar（曾经的 CI 红）

症状：`:app:testDebugUnitTest` 里所有 Robolectric 用例一起失败，堆栈里有：

```
java.lang.AssertionError: Failed to fetch maven artifact
org.robolectric:android-all-instrumented:15-robolectric-12650502-i7
Caused by: java.io.IOException: Server returned HTTP response code: 429
  for URL: https://repo1.maven.org/maven2/...
```

原因是 Robolectric 默认用裸 `HttpURLConnection` 去 Maven Central 下载 SDK jar，没有重试。GitHub Actions 的 runner 出口 IP 是共享的，很容易被限流；跟代码无关（本地往往因为有缓存而全绿）。

现在的做法：`app/build.gradle.kts` 增加两个独立 configuration，让 **Gradle** 解析两份 jar（有仓库镜像、缓存与重试），`prepareRobolectricSdk` 任务把它们拷到 `app/build/robolectric-sdk/`，再以 `robolectric.dependency.dir` 交给 Robolectric，测试阶段完全不联网。

- SDK 34 → `14-robolectric-10818077-i7`（`MediaCacheToggleTest`）
- SDK 35 → `15-robolectric-12650502-i7`（出图与 DataStore 用例）

**升级 Robolectric 或改 `@Config(sdk = ...)` 时，必须同步这两个坐标。** 两个版本各放一个 configuration，不能合并：Gradle 会按坐标做冲突解析，只留高版本，SDK 34 的用例会找不到 jar。

验证方式：临时把 `~/.m2/repository/org/robolectric` 改名，再跑 `:app:testDebugUnitTest`，应当仍然全绿。

## 5. CI 任务

`.github/workflows/ci.yml`：

| Job | 触发 | 内容 |
| --- | --- | --- |
| `kotlin-unit-tests` | push main / PR / 手动 | JDK 17，跑 `:domain:test`，上传报告 |
| `android-build` | 同上 | JDK 17 + SDK 35，编译 Debug / Release，跑 `data` / `engine` / `app` 单测，上传报告与 Debug APK |

`release.yml` 在推 `v*` 标签时构建 Release、用仓库 secrets 解 keystore（未配置则 debug 签名）、`apksigner verify`、上传 APK + R8 mapping、生成发布说明。

### 已修掉的两个历史问题

1. **`cmake -S engine` 必红**：仓库从没有 `CMakeLists.txt`，引擎早在切 Media3 时就删除了 C++ 层。旧 CI 的 `host-tests` 任务在每个 PR（包括 main 自己的合并提交）上都失败；已移除，README 也不再声称有主机 C++ 单测。
2. **CI 漏跑 `:data:testDebugUnitTest`**：飞牛 / 洛雪的解析与编解码测试以前只在本地跑；现已接入 `android-build`。

> 判断「是不是这次 PR 弄红的」：看 `gh run list --workflow ci.yml`，如果 main 与 dependabot 的历史 run 同样失败，就是基线 CI 配置问题。

## 6. 发布构建注意

- R8 + 资源压缩必须开：`material-icons-extended` 有约 1.1 万个图标类，本应用只用 51 个。
- WebView 的 JS 桥（`LxScriptRuntime.Bridge`）由 R8 从 JS 侧调用，静态分析认不出来，`proguard-rules.pro` 里有对应的 `-keep`；改桥方法名时别把规则删了。
- Release 缺省用 debug 签名也只是「能安装」，正式分发要在仓库 secrets 配 keystore。

---

## 5. 本机（ARM64 手机 proot）构建环境

本仓库可以在无 Root 的 Android 手机 Ubuntu（arm64 proot）里构建，但与常规 x86_64 桌面不同：
Android SDK 自带的 `aapt2` / `zipalign` 是 **x86_64 ELF**，arm64 不能直接执行。本机验证通过的做法：

```bash
# 1) JDK 17（Android Gradle Plugin 9 要求；JDK 20+ 会因 toolchain 解析失败中断）
sudo apt-get install -y openjdk-17-jdk-headless

# 2) SDK：直接用 Google 的组件包（sdkmanager 在本机偶发清单下载失败，可绕过）
#    platform-35_r02.zip / build-tools_r36_linux.zip / platform-tools_r37.0.4-linux.zip
#    解压到 $ANDROID_HOME/{platforms/android-35, build-tools/36.0.0, platform-tools}

# 3) x86_64 运行库给 qemu（libc6 / libgcc-s1 / libstdc++6），解到 /opt/x86root 并补 merged-usr 链接
dpkg --add-architecture amd64
apt-get download libc6:amd64 libgcc-s1:amd64 libstdc++6:amd64
for f in *.deb; do dpkg-deb -x "$f" /opt/x86root; done
ln -sfn usr/lib /opt/x86root/lib; ln -sfn usr/lib64 /opt/x86root/lib64

# 4) aapt2 包装脚本（名字必须以 aapt2 结尾，AGP 会检查）
mkdir -p toolchain toolchain-bin
cp $ANDROID_HOME/build-tools/36.0.0/aapt2 toolchain/aapt2-real
cat > toolchain-bin/aapt2 <<'SH'
#!/bin/sh
exec /usr/bin/qemu-x86_64-static -L /opt/x86root /path/to/toolchain/aapt2-real "$@"
SH
chmod +x toolchain-bin/aapt2
```

构建时传入 override（`$ANDROID_HOME` 为 SDK 路径，`repo` 为该仓库根）：

```bash
./gradlew :app:assembleDebug \
  -Dorg.gradle.jvmargs="-Xmx2g -Dfile.encoding=UTF-8" \
  -Dkotlin.compiler.execution.strategy=in-process \
  -Pandroid.aapt2FromMavenOverride="$repo/toolchain-bin/aapt2"
```

注意：

- 内存较小时把 `-Xmx2g` 调低、加 `--no-parallel --max-workers=2`；`org.gradle.jvmargs` 在
  `gradle.properties` 里是 3g，命令行 `-D` 可覆盖。
- `:app:generateDebugRFile` / `assembleDebug` 会经过 qemu 跑 aapt2，首次比桌面慢数倍，属正常。
- 若 `sdkmanager` 报 `IO exception while downloading manifest`，直接下组件 zip 即可；许可证用
  `yes | sdkmanager --licenses` 一次接受。
- 签名：`keystore.properties`（仓库根，已 gitignore）或环境变量 `FOLIA_KEYSTORE_*`；
  找不到时 release 回退 debug 签名。**不要**把 keystore 与密码提交进仓库。

验证环境的最小命令：

```bash
./gradlew :domain:test
./gradlew :app:compileDebugKotlin
./gradlew :app:assembleDebug
```
