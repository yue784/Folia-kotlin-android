plugins {
    alias(libs.plugins.android.library)
}

android {
    namespace = "dev.folia.data"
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

// 只实现 domain 里的接口：上层永远不 import dev.folia.data.*
// 换存储（DataStore → Room → proto 文件）不改任何调用方。
dependencies {
    implementation(project(":domain"))
    testImplementation(libs.junit)
    // 单测里要用真的 org.json：android.jar 里的是桩，JSONObject() 直接抛 Stub!
    testImplementation("org.json:json:20240303")
    implementation(libs.kotlinx.coroutines.android)
    implementation(libs.androidx.datastore.preferences)
}
