pluginManagement {
    repositories {
        // GitHub Actions 等海外 CI：官方源优先。
        // 原因：国内镜像（阿里云/腾讯云）在海外环境访问不稳定，会导致 Gradle
        // 连 Plugin Portal 上存在的 KSP marker 都解析失败，CI 全部挂掉。
        if (System.getenv("CI") == "true") {
            google()
            gradlePluginPortal()
            mavenCentral()
        } else {
            // 本地开发（国内网络）：国内镜像优先，官方源作回退。
            maven { url = uri("https://maven.aliyun.com/repository/gradle-plugin") }
            maven { url = uri("https://maven.aliyun.com/repository/google") }
            maven { url = uri("https://mirrors.cloud.tencent.com/nexus/repository/maven-public/") }
            google()
            mavenCentral()
            gradlePluginPortal()
        }
    }
}

dependencyResolutionManagement {
    repositoriesMode.set(RepositoriesMode.FAIL_ON_PROJECT_REPOS)
    repositories {
        if (System.getenv("CI") == "true") {
            // 海外 CI 用官方源
            google()
            mavenCentral()
            gradlePluginPortal()
        } else {
            // 本地开发用国内镜像优先
            maven { url = uri("https://maven.aliyun.com/repository/google") }
            maven { url = uri("https://maven.aliyun.com/repository/central") }
            maven { url = uri("https://mirrors.cloud.tencent.com/nexus/repository/maven-public/") }
            google()
            mavenCentral()
        }
    }
}

rootProject.name = "folia-native"

include(":app")
include(":gl")
include(":domain")
include(":data")
include(":engine")
