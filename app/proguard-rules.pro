# 崩溃日志要靠 行号 + 源文件名 定位，R8 默认会把它们抹掉。
-keepattributes SourceFile,LineNumberTable
-renamesourcefileattribute SourceFile

# 保留注解信息：Hilt / Compose 的运行时依赖注解可见性。
-keepattributes *Annotation*, InnerClasses, Signature, EnclosingMethod

# Hilt 生成的组件通过类名反射查找（Hilt_ 前缀与 _Factory/_MembersInjector 后缀）。
-keep class **_HiltComponents { *; }
-keep class **_Hilt_* { *; }
-keep class **_Factory { *; }
-keep class **_MembersInjector { *; }
-keep class dagger.hilt.** { *; }

# 音频服务被系统通过 <service android:name> 实例化，混淆后类名仍会重写，
# 但清单里的名字由 AGP 同步改写，这里只需保证不被裁掉。
-keep class dev.folia.player.service.PlaybackService { *; }

# HanabiLucide 按主题给的名字反射取 lucide 图标：Class.forName("...<Name>Kt")
# 再 getMethod("get<Name>", Lucide.class)。R8 看不见这个调用方，图标顶层扩展类
# 会被裁掉、getter 也会被改名——debug 包正常、release 包却全部回退成五瓣花。
# 这里保留整个 lucide 包的顶层扩展类与 Lucide  receiver 类型。
-keep class com.composables.icons.lucide.**Kt { *; }
-keep class com.composables.icons.lucide.Lucide { *; }

# 反射读取 BuildConfig 之外的元数据时用到：保留本应用的数据模型字段名，
# 便于后续 Media3 迁移期按字段名调试。
-keepclassmembers class dev.folia.domain.model.** { *; }

# WebView 的 JS 桥：R8 认不出 @JavascriptInterface 的调用方（调用发生在 JS 里），
# 不显式保留就会被改名/裁掉，表现为「脚本永远等不到 inited」。
-keepclassmembers class * {
    @android.webkit.JavascriptInterface <methods>;
}
-keep class dev.folia.data.online.lx.LxScriptRuntime$Bridge { *; }

# ONNX Runtime 通过 JNI 回调 Java 层，R8 看不出这些调用方（调用发生在 native 代码里）。
# 不保留会被改名/裁掉，表现为「Session 创建成功但 run() 抛 UnsatisfiedLinkError」。
-keep class ai.onnxruntime.** { *; }
-keepclasseswithmembernames class * {
    native <methods>;
}
