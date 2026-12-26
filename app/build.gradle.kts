import org.jetbrains.kotlin.gradle.dsl.JvmTarget

plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.android)
    alias(libs.plugins.kotlin.compose)
}

android {
    namespace = "com.abyss.plugin.phoneserver"
    compileSdk = 36

    defaultConfig {
        applicationId = "com.abyss.plugin.phoneserver"
        minSdk = 26
        // targetSdk 钉 28：组织统一红线（主壳 ADR-003 同款决策）；运行环境由
        // abyss-plugin-linux 仓承载，升 target 属 breaking，另册评估。
        targetSdk = 28
        // 版本单一事实源 = 仓库根 plugin.json "version"（CI 门禁校验一致）。
        val manifestJson = runCatching { file("../plugin.json").readText() }.getOrDefault("{}")
        val version = Regex("\"version\"\\s*:\\s*\"([^\"]+)\"")
            .find(manifestJson)?.groupValues?.getOrNull(1) ?: "0.1.0"
        versionName = version
        versionCode = 1
    }

    signingConfigs {
        create("release") {
            val storeFile = System.getenv("ABYSS_PLUGIN_KEYSTORE_FILE")
            if (storeFile != null) {
                this.storeFile = file(storeFile)
                storeType = "PKCS12"
                storePassword = System.getenv("ABYSS_PLUGIN_KEYSTORE_PASSWORD")
                keyAlias = System.getenv("ABYSS_PLUGIN_KEY_ALIAS")
                keyPassword = System.getenv("ABYSS_PLUGIN_KEY_PASSWORD")
            }
        }
    }

    buildTypes {
        release {
            isMinifyEnabled = false
            if (System.getenv("ABYSS_PLUGIN_KEYSTORE_FILE") != null) {
                signingConfig = signingConfigs.getByName("release")
            }
        }
    }

    buildFeatures {
        compose = true
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    lint {
        disable += "ExpiredTargetSdkVersion"
    }
}

kotlin {
    compilerOptions {
        jvmTarget.set(JvmTarget.JVM_17)
    }
}

dependencies {
    implementation(project(":runtime-client"))
    implementation(project(":runtime-android"))

    // Material 3 界面（Compose BOM 与主仓同线）
    implementation(platform(libs.compose.bom))
    implementation(libs.compose.material3)
    implementation(libs.compose.ui)
    implementation(libs.compose.foundation)
    implementation("androidx.compose.material:material-icons-core")
    implementation(libs.activity.compose)
    implementation(libs.androidx.core.ktx)
    // 局域网访问地址的二维码（纯 Java，无原生库）
    implementation("com.google.zxing:core:3.5.3")

    testImplementation(kotlin("test"))
}
