import org.jetbrains.kotlin.gradle.dsl.JvmTarget

plugins {
    alias(libs.plugins.android.library)
    alias(libs.plugins.kotlin.android)
    alias(libs.plugins.kotlin.parcelize)
}

// :runtime-android —— 主壳 Linux 能力中介的 Android 绑定层（AIDL + Parcelable 副本）。
// 纯 JVM 的服务器目录 / 状态 / 端口解析留在 :runtime-client。
android {
    namespace = "com.abyss.plugin.phoneserver.runtimeandroid"
    compileSdk = 36

    defaultConfig {
        minSdk = 26
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    buildFeatures {
        aidl = true
    }
}

kotlin {
    compilerOptions {
        jvmTarget.set(JvmTarget.JVM_17)
    }
}

dependencies {
    api(project(":runtime-client"))
    testImplementation(libs.junit)
}
