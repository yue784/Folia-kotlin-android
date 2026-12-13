plugins {
    alias(libs.plugins.android.library)
}

/**
 * `:gl` —— 歌词 GL 样式的公共底座。
 *
 * 结构分两层：
 *  1. `com.otaliastudios.opengl.*`：vendor 自 natario1/Egloo v0.6.1（MIT，见 `licenses/`），
 *     已把 KMP 的 `expect/actual` 合并为普通 Kotlin，只保留 Android 平台实现，便于自行维护。
 *  2. `dev.folia.gl.*`：本项目在 Egloo 之上补的薄层 —— FBO ping-pong 池、精灵批、
 *     文字图集、全屏后处理链、GL 能力探测与渲染质量档位、场景宿主约定。
 *
 * 本模块只依赖 Android 平台 GLES API，不依赖 app/domain，避免把歌词样式绑到播放页。
 */
android {
    namespace = "dev.folia.gl"
    compileSdk = 35

    defaultConfig {
        minSdk = 26
        consumerProguardFiles("consumer-rules.pro")
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    // vendor 源码来自 Kotlin 多平台工程，显式 API 已由源码本身保证；
    // 这里不开 explicitApi，避免给后续扩展代码增加无意义的可见性标注负担。
}

kotlin {
    compilerOptions {
        jvmTarget.set(org.jetbrains.kotlin.gradle.dsl.JvmTarget.JVM_17)
        // vendor 源码用无符号类型表达 GL 常量/句柄（与 Egloo 原工程一致），
        // 普通 JVM 工程需要显式 opt-in。
        optIn.add("kotlin.ExperimentalUnsignedTypes")
    }
}

dependencies {
    // vendor 源码用到 RequiresApi / ColorInt 注解；api 是为了让下游也拿到同样的注解语义。
    api(libs.androidx.annotation)

    testImplementation(libs.junit)
}
