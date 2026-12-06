plugins {
    alias(libs.plugins.android.library)
}

android {
    namespace = "dev.folia.engine"
    compileSdk = 35
    // 固定 NDK：不追最新，升级是显式动作而不是"某天突然变了"
    ndkVersion = "27.0.12077973"

    buildFeatures {
        // Oboe 以 prefab 包形式提供，CMake 侧直接 find_package(oboe)
        prefab = true
    }

    defaultConfig {
        minSdk = 26  // AAudio 起点；也是 Oboe 的最低要求
        ndk {
            // 阶段 0 验收：一键构建双 ABI
            abiFilters += listOf("arm64-v8a", "armeabi-v7a")
        }
        externalNativeBuild {
            cmake {
                arguments += listOf("-DANDROID_STL=c++_shared", "-DCMAKE_BUILD_TYPE=Release")
                cppFlags += listOf("-std=c++20")
            }
        }
    }

    externalNativeBuild {
        cmake {
            path = file("CMakeLists.txt")
            version = "3.22.1"
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

}

kotlin {
    compilerOptions {
        jvmTarget.set(org.jetbrains.kotlin.gradle.dsl.JvmTarget.JVM_17)
    }
}

// 引擎只暴露 domain 的 PlayerController 实现；Kotlin 侧不出现任何 C++ 类型
dependencies {
    implementation(project(":domain"))
    implementation(libs.kotlinx.coroutines.android)
    // 必须 api：prefab 的 CMake 配置要传给 native 构建
    api(libs.oboe)

    testImplementation(libs.junit)
}

// Kotlin codec 的字节格式是三方契约（proto / C++ / Kotlin）的一环，
// 用纯 JVM 单测锁住固定字节，避免它悄悄漂移而 C++ 侧金标测试看不见 Kotlin 那半边。
android {
    testOptions {
        unitTests.isIncludeAndroidResources = false
    }
}
