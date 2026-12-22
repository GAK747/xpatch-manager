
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

fun releaseValue(propKey: String, envKey: String): String? =
    ((findProperty(propKey) as String?)
        ?: System.getenv(envKey)
        ?: releaseProps.getProperty(propKey))
        ?.takeIf { it.isNotBlank() }

val releaseStorePath = releaseValue("xp.release.storeFile", "XP_RELEASE_STORE_FILE")
val releaseStorePassword = releaseValue("xp.release.storePassword", "XP_RELEASE_STORE_PASSWORD")
val releaseKeyAlias = releaseValue("xp.release.alias", "XP_RELEASE_KEY_ALIAS")
val releaseKeyPassword =
    releaseValue("xp.release.keyPassword", "XP_RELEASE_KEY_PASSWORD") ?: releaseStorePassword
val releaseSigningConfigured =
    releaseStorePath != null &&
        releaseStorePassword != null &&
        releaseKeyAlias != null &&
        file(releaseStorePath).isFile

android {
    namespace = "io.xpatch"
    compileSdk = 37
    buildToolsVersion = "37.0.0"
    ndkVersion = "30.0.16248370"
    testBuildType = "release"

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
            if (releaseSigningConfigured) {
                storeFile = file(releaseStorePath!!)
                storePassword = releaseStorePassword
                keyAlias = releaseKeyAlias
                keyPassword = releaseKeyPassword
                storeType = "PKCS12"
            }
            enableV2Signing = true
            enableV3Signing = true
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
            if (releaseSigningConfigured) {
                signingConfig = signingConfigs.getByName("release")
            }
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
        jniLibs {
            useLegacyPackaging = false
        }
    }

    androidResources {
        noCompress += "so"
    }
}

android.sourceSets.getByName("main").assets.directories.add(
    layout.buildDirectory.dir("generated/xp-assets").get().asFile.absolutePath,
)

dependencies {
    implementation(libs.androidx.core.ktx)
    implementation(libs.androidx.activity.compose)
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
    implementation(libs.shizuku.api)
    implementation(libs.shizuku.provider)
    implementation(libs.miuix.ui)
    implementation(libs.miuix.blur)
    implementation(libs.miuix.material)
    implementation(libs.miuix.preference)
    implementation(libs.miuix.glass)
    implementation(libs.miuix.icons.symbol)
    testImplementation(libs.junit)
}

configurations.all {
    exclude(group = "androidx.compose.material3", module = "material3")
    exclude(group = "androidx.compose.material3", module = "material3-window-size-class")
    exclude(group = "org.jetbrains.compose.material3", module = "material3-window-size-class")
}
