plugins {
    alias(libs.plugins.android.library)
    // 特征档案表用 Room：需要 KSP 生成 DAO 实现。
    alias(libs.plugins.ksp)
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

    // api 而不是 implementation：`FoliaFeatureDatabase` 的父类 RoomDatabase 出现在
    // 它的公开签名里，app 模块要能在编译期解析父类，否则 Dagger 的 provider 签名会报
    // "cannot access class androidx.room.RoomDatabase"。
    api(libs.androidx.room.runtime)
    implementation(libs.androidx.room.ktx)
    ksp(libs.androidx.room.compiler)

    // 后台分析的调度器：Worker 定义在 data 层（它直接操作缓存与 Room），
    // 约束与去重由 WorkManager 负责。
    implementation(libs.androidx.work.runtime.ktx)

    // SCNet 推理。模型文件在 assets/scnet.int8.onnx（13 MB，MIT 许可）。
    implementation(libs.onnxruntime.android)
}

// 导出 schema：以后加字段时靠它做迁移校验，也便于 review「表结构到底改了什么」。
ksp {
    arg("room.schemaLocation", "$projectDir/schemas")
}
