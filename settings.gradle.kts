// 手机变服务器插件（abyss-plugin-phone-server）—— 独立 Android Gradle 工程。
// 工具链与主壳 Abyss-Tools 整组对齐（AGENTS.md 纪律：勿单独升降）：
//   Kotlin 2.3.21 / AGP 8.13.2 / Gradle 8.14 / JDK 17 / compileSdk 36 /
//   minSdk 26 / targetSdk 28（钉 28，组织统一红线，同 ADR-003）。
pluginManagement {
    repositories {
        google()
        mavenCentral()
        gradlePluginPortal()
    }
}
dependencyResolutionManagement {
    repositoriesMode.set(RepositoriesMode.FAIL_ON_PROJECT_REPOS)
    repositories {
        google()
        mavenCentral()
    }
}

rootProject.name = "abyss-plugin-phone-server"
include(":app")
// ── 瘦客户端模块 ─────────────────────────────────────────────────────
// :runtime-client  服务器目录 / 启动参数 / 配置文件 / 端口解析（纯 JVM）
// :runtime-android 主壳中介契约的客户端侧副本 + 绑定层（AIDL + Parcelize）
include(":runtime-client")
include(":runtime-android")
