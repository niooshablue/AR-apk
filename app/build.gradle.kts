plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
}

android {
    namespace = "com.arbook.viewer"
    compileSdk = 34

    defaultConfig {
        applicationId = "com.arbook.viewer"
        minSdk = 24
        targetSdk = 34
        versionCode = 1
        versionName = "1.0"
    }

    buildTypes {
        release {
            isMinifyEnabled = false
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    kotlinOptions {
        jvmTarget = "17"
    }

    // ویدیوها باید بدون فشرده‌سازی در APK بمانند تا MediaPlayer بتواند از assets بخواند
    androidResources {
        noCompress.addAll(listOf("mp4", "obj"))
    }
}

dependencies {
    implementation("com.google.ar:core:1.44.0")
    implementation("androidx.appcompat:appcompat:1.7.0")
    implementation("androidx.core:core-ktx:1.13.1")
}
