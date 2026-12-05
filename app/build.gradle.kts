plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.android)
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

    kotlinOptions {
        jvmTarget = "17"
    }

    buildTypes {
        release {
            isMinifyEnabled = false
        }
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
