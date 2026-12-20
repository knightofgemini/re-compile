plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
    id("org.jetbrains.kotlin.plugin.compose")
}

// Build number: set by the publishing workflow (0 = local or test build, no update notice).
val appBuild = (System.getenv("APP_BUILD") ?: "0").toInt()
val versionCodeEnv = (System.getenv("VC") ?: "1").toInt()

android {
    namespace = "io.github.knightofgemini.recompile"
    compileSdk = 35

    defaultConfig {
        // Same id and same key as the previous app, so this version installs over it.
        applicationId = "io.github.knightofgemini.recompile"
        minSdk = 26
        targetSdk = 35
        versionCode = versionCodeEnv
        versionName = "2.0.$versionCodeEnv"
        buildConfigField("int", "APP_BUILD", appBuild.toString())
    }

    signingConfigs {
        create("fixed") {
            storeFile = rootProject.file("android-keys/debug.keystore")
            storePassword = "android"
            keyAlias = "androiddebugkey"
            keyPassword = "android"
        }
    }

    buildTypes {
        getByName("debug") { signingConfig = signingConfigs.getByName("fixed") }
        getByName("release") {
            isMinifyEnabled = false
            signingConfig = signingConfigs.getByName("fixed")
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    kotlinOptions { jvmTarget = "17" }
    buildFeatures {
        compose = true
        buildConfig = true
    }
}

dependencies {
    val composeBom = platform("androidx.compose:compose-bom:2024.12.01")
    implementation(composeBom)
    implementation("androidx.compose.ui:ui")
    implementation("androidx.compose.foundation:foundation")
    implementation("androidx.compose.material3:material3")
    implementation("androidx.compose.animation:animation")
    implementation("androidx.activity:activity-compose:1.9.3")
    implementation("androidx.core:core-ktx:1.15.0")
    implementation("androidx.lifecycle:lifecycle-runtime-ktx:2.8.7")
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-android:1.9.0")
    implementation("com.tom-roush:pdfbox-android:2.0.27.0") // reads the Compile Codex PDF chosen by the user
    testImplementation("junit:junit:4.13.2")
}
