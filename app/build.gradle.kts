plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.compose)
    alias(libs.plugins.hilt)
    alias(libs.plugins.ksp)
}

android {
    namespace = "dev.folia.player"
    compileSdk = 35

    defaultConfig {
        applicationId = "dev.folia.player"
        minSdk = 26
        targetSdk = 35
        versionCode = 1
        versionName = "0.0.1"

        // 只保留 arm64-v8a。32 位 armeabi-v7a 设备已基本绝迹（Google Play 2021 起强制 64 位），
        // 去掉后能省约 11 MB 的 ONNX Runtime so。x86/x86_64 只有模拟器会用，同样不打包。
        // 注意：libonnxruntime.so 已用 --include_ops_by_config 按 SCNet 模型裁剪过算子，
        // 见 data 模块的裁剪版 so（jniLibs/arm64-v8a）。
        ndk {
            abiFilters += listOf("arm64-v8a")
        }
    }

    packaging {
        jniLibs {
            // 压缩 so 以控制下载体积。裁剪版 ORT 后单 so 约 5 MB，压缩收益变小，
            // 但保留 useLegacyPackaging 以维持既有安装行为。
            useLegacyPackaging = true
            // onnxruntime-android AAR 自带完整版 libonnxruntime.so（34 MB）；
            // 我们用 include_ops_by_config 裁剪版（仅 SCNet 算子）放到 app/src/main/jniLibs，
            // pickFirst 让本地裁剪版胜出，避免打包进完整版。
            pickFirsts += listOf("lib/arm64-v8a/libonnxruntime.so")
        }
    }

    buildFeatures {
        compose = true
        // 只为 TUI 套件的 debug/release 分流（`BuildConfig.DEBUG`）开这一项；
        // AGP 8 默认不生成 BuildConfig，不开就引用不到。
        buildConfig = true
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    // 正式签名由环境变量注入（CI 从仓库 secrets 解出 keystore）；缺省时回退 debug 签名，
    // 保证 `assembleRelease` 的产物始终可安装，而不是一个装不上的 unsigned 包。
    val releaseKeystore = System.getenv("FOLIA_KEYSTORE_PATH")
    signingConfigs {
        if (releaseKeystore != null) {
            create("release") {
                storeFile = file(releaseKeystore)
                storePassword = System.getenv("FOLIA_KEYSTORE_PASSWORD")
                keyAlias = System.getenv("FOLIA_KEY_ALIAS")
                keyPassword = System.getenv("FOLIA_KEY_PASSWORD")
            }
        }
    }

    buildTypes {
        release {
            // 开启 R8 与资源压缩：material-icons-extended 提供 1.1 万个图标类，
            // 本应用实际只用 51 个，不混淆会把整库打进 dex。
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(
                getDefaultProguardFile("proguard-android-optimize.txt"),
                "proguard-rules.pro",
            )
            signingConfig = signingConfigs.getByName(if (releaseKeystore != null) "release" else "debug")
        }
    }
}

android {
    testOptions {
        // Robolectric 要读 res / theme，单测里才能渲染 Compose。
        unitTests.isIncludeAndroidResources = true
    }
}

kotlin {
    compilerOptions {
        jvmTarget.set(org.jetbrains.kotlin.gradle.dsl.JvmTarget.JVM_17)
    }
}

// 唯一知道"具体实现是谁"的模块：组装 domain 契约 + data/engine 实现。
// 其余模块之间只认接口。
dependencies {
    implementation(project(":domain"))
    implementation(project(":data"))
    implementation(project(":engine"))

    implementation(platform(libs.androidx.compose.bom))
    implementation(libs.androidx.compose.ui)
    implementation(libs.androidx.compose.material3)
    implementation(libs.androidx.compose.material.icons.extended)
    // 图标风格对齐 sonnet：原版用 lucide（线性、stroke 2），这里引同一套路径数据。
    implementation(libs.lucide.icons)
    implementation(libs.androidx.compose.ui.tooling.preview)
    implementation(libs.androidx.activity.compose)
    implementation(libs.androidx.lifecycle.runtime.compose)
    implementation(libs.androidx.lifecycle.viewmodel.compose)

    implementation(libs.hilt.android)
    ksp(libs.hilt.compiler)
    implementation(libs.hilt.navigation.compose)

    implementation(libs.androidx.media3.session)
    implementation(libs.androidx.media3.common)
    implementation(libs.androidx.core.ktx)
    implementation(libs.kotlinx.coroutines.android)

    // 扫码登录：把 qrUrl 编成二维码位图。
    implementation(libs.zxing.core)

    testImplementation(libs.junit)
    // 界面出图：Robolectric 原生图形 + Compose 测试规则，把关键屏渲染成 PNG 做视觉校对。
    testImplementation(libs.robolectric)
    testImplementation(libs.androidx.compose.ui.test.junit4)
    testImplementation(libs.androidx.test.core)
    debugImplementation(libs.androidx.compose.ui.test.manifest)
}

// Robolectric 跑测试时会自己拿 HttpURLConnection 去 repo1.maven.org 下 android-all jar：
// 没有重试、共用 runner IP 时很容易吃 429，CI 上 23 个界面/DataStore 测试会一起红
// （见 PR #30）。改由 Gradle 解析这两份 jar（有仓库镜像、缓存与重试），再交给
// Robolectric 从本地目录读。升级 Robolectric 或 @Config(sdk) 时同步这里。
// 两个版本必须各放一个 configuration：同一个 configuration 里 Gradle 会按坐标
// 做冲突解析，只留版本较高的那份，SDK 34 的测试就找不到 jar 了。
val robolectricSdk34 by configurations.creating
val robolectricSdk35 by configurations.creating
dependencies {
    add("robolectricSdk34", "org.robolectric:android-all-instrumented:14-robolectric-10818077-i7") // @Config(sdk = 34)
    add("robolectricSdk35", "org.robolectric:android-all-instrumented:15-robolectric-12650502-i7") // @Config(sdk = 35)
}
val prepareRobolectricSdk by tasks.registering(org.gradle.api.tasks.Sync::class) {
    from(configurations.named("robolectricSdk34"))
    from(configurations.named("robolectricSdk35"))
    into(layout.buildDirectory.dir("robolectric-sdk"))
}
tasks.withType<org.gradle.api.tasks.testing.Test>().configureEach {
    dependsOn(prepareRobolectricSdk)
    systemProperty(
        "robolectric.dependency.dir",
        layout.buildDirectory.dir("robolectric-sdk").get().asFile.absolutePath,
    )
}
