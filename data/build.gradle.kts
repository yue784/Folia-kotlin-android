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

    testOptions {
        // Robolectric 跑 Room 的时候要找到 library 的 manifest，否则建不上 Application。
        unitTests.isIncludeAndroidResources = true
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
    testImplementation(libs.robolectric)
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

// Robolectric 跑 Room 需要 android-all jar。默认它会自己去 repo1.maven.org 下，共用
// runner IP 时容易吃 429，所以和 app 模块一样改由 Gradle 解析到本地目录再交给它读。
// data 侧只用一个 SDK 版本（Room 不涉及图形，不存在 app 那边多 sandbox 的 native
// runtime 冲突），所以一个 configuration 就够。
val robolectricSdk35 by configurations.creating
dependencies {
    add("robolectricSdk35", "org.robolectric:android-all-instrumented:15-robolectric-12650502-i7")
}
val prepareRobolectricSdk by tasks.registering(org.gradle.api.tasks.Sync::class) {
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
