#!/usr/bin/env bash
# 本机构建入口：固化环境变量与常用任务，避免每次手敲。
#
# 前置：
#   - JDK 17（未设置 JAVA_HOME 时自动探测；JDK 20+ 会因 toolchain 解析失败而中断）
#   - Android SDK：platforms;android-35、build-tools;36.0.0、platform-tools
#   - local.properties 里写 sdk.dir（或导出 ANDROID_HOME）
#
# 用法：scripts/build-android.sh [debug|release|lint|test|clean]

set -euo pipefail

REPO_ROOT="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"
cd "$REPO_ROOT"

# 允许用环境变量覆盖；没设置时从常见位置挑一个 JDK 17，最后再从 PATH 反推。
if [ -z "${JAVA_HOME:-}" ]; then
  for candidate in /opt/jdk-17 /opt/jdk17 /usr/lib/jvm/java-17-openjdk-amd64; do
    if [ -x "$candidate/bin/java" ]; then
      JAVA_HOME="$candidate"
      break
    fi
  done
  if [ -z "${JAVA_HOME:-}" ] && command -v java >/dev/null 2>&1; then
    JAVA_HOME="$(dirname "$(dirname "$(readlink -f "$(command -v java)")")")"
  fi
fi
export JAVA_HOME
export ANDROID_HOME="${ANDROID_HOME:-/opt/android-sdk}"
export ANDROID_SDK_ROOT="${ANDROID_SDK_ROOT:-$ANDROID_HOME}"
export PATH="$JAVA_HOME/bin:$ANDROID_HOME/platform-tools:$PATH"

if [ ! -x "$JAVA_HOME/bin/java" ]; then
  echo "找不到 JDK：$JAVA_HOME（需要 JDK 17，请设置 JAVA_HOME）" >&2
  exit 1
fi
if ! "$JAVA_HOME/bin/java" -version 2>&1 | head -1 | grep -q '17\.'; then
  echo "JDK 版本不是 17：$JAVA_HOME（AGP 9 / Gradle 9 需要 JDK 17）" >&2
  exit 1
fi

"$JAVA_HOME/bin/java" -version 2>&1 | head -1
echo "sdk.dir=$ANDROID_HOME" > local.properties

TASK="${1:-debug}"
case "$TASK" in
  debug)   ./gradlew :app:assembleDebug --console=plain ;;
  release) ./gradlew :app:assembleRelease --console=plain ;;
  lint)    ./gradlew :app:lintDebug --console=plain ;;
  test)    ./gradlew :domain:test :data:testDebugUnitTest :engine:testDebugUnitTest :app:testDebugUnitTest --console=plain ;;
  clean)   ./gradlew clean --console=plain ;;
  *)
    echo "未知任务：$TASK（可选 debug|release|lint|test|clean）" >&2
    exit 2
    ;;
esac

echo
echo "产物："
find app/build/outputs/apk -name '*.apk' -printf '%p  %k KB\n' 2>/dev/null || true
