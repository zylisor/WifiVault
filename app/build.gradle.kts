plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
    id("org.jetbrains.kotlin.plugin.compose")
}

// The Android versions live here, in one place, so they are easy to bump later.
val appCompileSdk = 36
val appTargetSdk = 36
val appMinSdk = 29

// Optional signing key that CI restores from repository secrets. With it, every build carries the
// same signature, so a new APK installs straight over the previous one. Without it the normal
// debug key is used, and each build gets a different signature (Android then refuses to update).
val pinnedStoreFile = (project.findProperty("wifiSigningStoreFile") as String?)?.takeIf { it.isNotBlank() }

android {
    namespace = "com.wifivault.app"
    compileSdk = appCompileSdk

    defaultConfig {
        applicationId = "com.wifivault.app"
        minSdk = appMinSdk
        targetSdk = appTargetSdk
        versionCode = 23
        versionName = "2.12"

        // CameraX / ML Kit ship a separate native library copy for each phone processor type.
        // Real phones use armeabi-v7a or arm64-v8a; x86 and x86_64 are only for computer
        // emulators, so dropping them shrinks the APK with no effect on any real phone.
        ndk {
            abiFilters.addAll(setOf("armeabi-v7a", "arm64-v8a"))
        }
    }

    signingConfigs {
        if (pinnedStoreFile != null) {
            create("vaultPinned") {
                storeFile = file(pinnedStoreFile)
                storeType = "PKCS12"
                storePassword = (project.findProperty("wifiSigningStorePassword") as String?) ?: ""
                keyAlias = (project.findProperty("wifiSigningKeyAlias") as String?) ?: "wifivault"
                keyPassword = (project.findProperty("wifiSigningKeyPassword") as String?) ?: ""
            }
        }
    }

    buildTypes {
        release {
            isMinifyEnabled = false
        }
        getByName("debug") {
            if (pinnedStoreFile != null) {
                signingConfig = signingConfigs.getByName("vaultPinned")
            }
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    buildFeatures {
        compose = true
    }

    packaging {
        resources {
            excludes += "/META-INF/{AL2.0,LGPL2.1}"
        }
    }
}

kotlin {
    compilerOptions {
        jvmTarget.set(org.jetbrains.kotlin.gradle.dsl.JvmTarget.JVM_17)
    }
}

dependencies {
    val composeBom = platform("androidx.compose:compose-bom:2025.04.01")
    implementation(composeBom)
    implementation("androidx.compose.ui:ui")
    implementation("androidx.compose.foundation:foundation")
    implementation("androidx.compose.material3:material3")

    implementation("androidx.activity:activity-compose:1.10.1")
    implementation("androidx.core:core-ktx:1.15.0")
    implementation("androidx.lifecycle:lifecycle-viewmodel-compose:2.8.7")
    implementation("androidx.lifecycle:lifecycle-runtime-ktx:2.8.7")
    implementation("androidx.documentfile:documentfile:1.0.1")

    val cameraX = "1.4.2"
    implementation("androidx.camera:camera-core:$cameraX")
    implementation("androidx.camera:camera-camera2:$cameraX")
    implementation("androidx.camera:camera-lifecycle:$cameraX")
    implementation("androidx.camera:camera-view:$cameraX")

    // ML Kit with the models bundled inside the app, so everything works offline.
    implementation("com.google.mlkit:barcode-scanning:17.3.0")
    implementation("com.google.mlkit:text-recognition:16.0.1")

    implementation("com.google.zxing:core:3.5.3")

    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-android:1.9.0")
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-play-services:1.9.0")

    // Lets the app run the automatic backup on a schedule, even if the app is closed.
    implementation("androidx.work:work-runtime-ktx:2.10.0")

    testImplementation("junit:junit:4.13.2")
    // The same org.json that Android has built in, so the release JSON parser can be tested on the computer.
    testImplementation("org.json:json:20240303")
}
