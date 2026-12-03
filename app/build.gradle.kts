plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
}

android {
    namespace = "com.deskdock.app"
    compileSdk = 36

    defaultConfig {
        applicationId = "com.deskdock.app"
        minSdk = 26
        targetSdk = 35
        ndk { abiFilters += listOf("arm64-v8a") } // Poco F1 (Snapdragon 845) é 64 bits: APK ~metade do tamanho
        versionCode = 64
        versionName = "3.17.0"
    }

    buildTypes {
        release {
            isMinifyEnabled = false
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
        }
    }
    compileOptions { sourceCompatibility = JavaVersion.VERSION_17; targetCompatibility = JavaVersion.VERSION_17 }
    kotlinOptions { jvmTarget = "17" }
}

dependencies {
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-android:1.10.2")
    testImplementation("junit:junit:4.13.2")
    implementation("org.videolan.android:libvlc-all:3.6.5")
}

// Rebuild DeskDock 3.8 APK.
