
import java.util.Properties

plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.compose)
    id("io.xpatch.build")
}

val releaseProps = Properties().apply {
    val f = rootProject.file("local.properties")
    if (f.isFile) f.inputStream().use { load(it) }
}


android {
    namespace = "io.xpatch"
    compileSdk = 37
    buildToolsVersion = "37.0.0"
    ndkVersion = "30.0.16248370"

    val appVersionCode = rootProject.extra["appVersionCode"] as Int
    val appVersionName = rootProject.extra["appVersionName"] as String

    defaultConfig {
        applicationId = "io.xpatch"
        minSdk = 29
        targetSdk = 37
        versionCode = appVersionCode
        versionName = appVersionName
    }

    signingConfigs {
        create("release") {
            fun pick(propKey: String, envKey: String): String? =
                (findProperty(propKey) as String?)
                    ?: System.getenv(envKey)
                    ?: releaseProps.getProperty(propKey)

            val storePath = pick("xp.release.storeFile", "XP_RELEASE_STORE_FILE")
            val storePass = pick("xp.release.storePassword", "XP_RELEASE_STORE_PASSWORD")
            val alias = pick("xp.release.alias", "XP_RELEASE_KEY_ALIAS")
            val keyPass = pick("xp.release.keyPassword", "XP_RELEASE_KEY_PASSWORD") ?: storePass

            require(storePath != null && storePass != null && alias != null) {
                "缺少发布签名配置：需提供 xp.release.storeFile / xp.release.storePassword / xp.release.alias（local.properties 或环境变量 XP_RELEASE_*）"
            }
            val store = file(storePath)
            require(store.isFile) { "发布密钥不存在：${store.absolutePath}" }

            storeFile = store
            storePassword = storePass
            keyAlias = alias
            keyPassword = keyPass
            storeType = "PKCS12"
        }
    }

    buildTypes {
        release {
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(
                getDefaultProguardFile("proguard-android-optimize.txt"),
                "proguard-rules.pro",
            )
            signingConfig = signingConfigs.getByName("release")
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    buildFeatures {
        compose = true
        buildConfig = true
        aidl = true
    }

    packaging {
        resources.excludes += "/META-INF/{AL2.0,LGPL2.1}"
        dex {
            useLegacyPackaging = true
        }
    }
}

android.sourceSets.getByName("main").assets.directories.add(
    layout.buildDirectory.dir("generated/xp-assets").get().asFile.absolutePath,
)

dependencies {
    implementation(libs.androidx.core.ktx)
    implementation(libs.androidx.activity.compose)
    implementation(libs.androidx.lifecycle.runtime.ktx)
    implementation(libs.androidx.lifecycle.runtime.compose)
    implementation(libs.androidx.lifecycle.viewmodel.compose)
    implementation(libs.androidx.lifecycle.viewmodel.ktx)
    implementation(libs.androidx.compose.ui)
    implementation(libs.androidx.compose.foundation)
    implementation(libs.androidx.compose.runtime)
    implementation(libs.androidx.compose.animation)
    implementation(libs.androidx.compose.material.icons.extended)
    implementation(libs.androidx.graphics.shapes)
    implementation(libs.apksig)
    implementation(libs.backdrop)
    implementation(libs.shapes)
    implementation(libs.shizuku.api)
    implementation(libs.shizuku.provider)
    implementation(libs.miuix.ui)
    implementation(libs.miuix.preference)
    testImplementation(libs.junit)
}

configurations.all {
    exclude(group = "androidx.compose.material3", module = "material3")
    exclude(group = "androidx.compose.material3", module = "material3-window-size-class")
    exclude(group = "org.jetbrains.compose.material3", module = "material3-window-size-class")
}


