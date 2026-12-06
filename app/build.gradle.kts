plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.compose)
    alias(libs.plugins.hilt)
    alias(libs.plugins.ksp)
}

android {
    namespace = "dev.folia.player"
    compileSdk = 35
    // 必须声明：AGP 的 stripReleaseDebugSymbols 依赖本模块的 NDK 定位 strip 工具，
    // 缺省时任务会把未裁剪的 .so 原样打进 APK（libfolia 3.05MB → 374KB 的差距）。
    ndkVersion = "27.0.12077973"

    defaultConfig {
        applicationId = "dev.folia.player"
        minSdk = 26
        targetSdk = 35
        versionCode = 11
        versionName = "0.1.10"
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
    implementation(libs.androidx.compose.ui.tooling.preview)
    implementation(libs.androidx.activity.compose)
    implementation(libs.androidx.lifecycle.runtime.compose)
    implementation(libs.androidx.lifecycle.viewmodel.compose)

    implementation(libs.hilt.android)
    ksp(libs.hilt.compiler)
    implementation(libs.hilt.navigation.compose)

    implementation(libs.androidx.media)
    implementation(libs.androidx.core.ktx)
    implementation(libs.kotlinx.coroutines.android)

    testImplementation(libs.junit)
}
