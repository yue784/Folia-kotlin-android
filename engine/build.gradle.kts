plugins {
    alias(libs.plugins.android.library)
}

android {
    namespace = "dev.folia.engine"
    compileSdk = 35

    defaultConfig {
        minSdk = 26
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

// 播放实现层：只暴露 domain 的 PlayerController / QueueController 实现。
// 引擎已从「C++ 解码 + Oboe 输出」整体切换到 Media3 ExoPlayer；
// 调音链改由 FoliaDspAudioProcessor（media3 AudioProcessor）在 Kotlin 侧完成。
dependencies {
    implementation(project(":domain"))
    implementation(libs.kotlinx.coroutines.android)

    implementation(libs.androidx.media3.exoplayer)
    implementation(libs.androidx.media3.common)

    testImplementation(libs.junit)
}
