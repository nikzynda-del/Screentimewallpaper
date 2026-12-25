plugins {
    id("com.android.application") version (8.1.0)
    id("org.jetbrains.kotlin.android")
}

android {
    namespace = "app.screentimewall"
    compileSdk = 35

    defaultConfig {
        applicationId = "app.screentimewall"
        minSdk = 29
        targetSdk = 35
        versionCode = 1
        versionName = "1.0"
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    kotlinOptions {
        jvmTarget = "17"
    }
}
