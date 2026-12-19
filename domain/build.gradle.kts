plugins {
    alias(libs.plugins.kotlin.jvm)
}

kotlin {
    jvmToolchain(17)
}

// 纯 Kotlin 模块：不依赖 Android，UI 与引擎都只依赖这里的契约。
// 这条约束是"无耦合"的物理保证——domain 想 import android.* 会直接编译失败。
dependencies {
    implementation(libs.kotlinx.coroutines.core)
    testImplementation(libs.junit)
    testImplementation(libs.kotlinx.coroutines.test)
    // 桌面单测用完整 ICU（泰/老/柬词典、字素簇），与线上浏览器 Intl.Segmenter 词边界一致。
    testImplementation("com.ibm.icu:icu4j:74.2")
}
