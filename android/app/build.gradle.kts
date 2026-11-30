import java.io.FileInputStream
import java.util.Properties

plugins {
    id("com.android.application")
}

// 本地签名配置：存在 keystore.properties 就用它，否则退回 SDK 的 debug 签名。
// keystore.properties 由 build.ps1 首次构建时生成，不进入版本库。
val keystorePropertiesFile = rootProject.file("keystore.properties")
val keystoreProperties = Properties()
if (keystorePropertiesFile.exists()) {
    FileInputStream(keystorePropertiesFile).use { keystoreProperties.load(it) }
}

android {
    namespace = "com.chatdemo.mobile"
    compileSdk = 35

    defaultConfig {
        applicationId = "com.chatdemo.mobile"
        minSdk = 26
        targetSdk = 35
        versionCode = 2
        versionName = "1.0.1"
    }

    buildFeatures {
        buildConfig = true
    }

    signingConfigs {
        if (keystorePropertiesFile.exists()) {
            create("release") {
                storeFile = rootProject.file(keystoreProperties.getProperty("storeFile"))
                storePassword = keystoreProperties.getProperty("storePassword")
                keyAlias = keystoreProperties.getProperty("keyAlias")
                keyPassword = keystoreProperties.getProperty("keyPassword")
            }
        }
    }

    buildTypes {
        debug {
            applicationIdSuffix = ".debug"
            versionNameSuffix = "-debug"
        }
        release {
            // 壳 + 本地静态资源，混淆收益很小；关闭以保证首版行为可预测。
            isMinifyEnabled = false
            isShrinkResources = false
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
            signingConfig = if (keystorePropertiesFile.exists()) {
                signingConfigs.getByName("release")
            } else {
                signingConfigs.getByName("debug")
            }
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    packaging {
        resources.excludes += setOf("META-INF/LICENSE*", "META-INF/*.version")
    }

    lint {
        abortOnError = false
    }
}

dependencies {
    // 只为一个依赖：WebViewAssetLoader（安全源）+ WebViewCompat（按 origin 锁定的 JS 通道）
    implementation("androidx.webkit:webkit:1.12.1")
}