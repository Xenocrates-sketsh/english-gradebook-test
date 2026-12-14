plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
}

android {
    namespace = "com.teacher.englishgradebook"
    compileSdk = 34

    buildFeatures {
        buildConfig = true
    }

    defaultConfig {
        applicationId = "com.teacher.englishgradebook.testing"
        minSdk = 24
        targetSdk = 34
        versionCode = 2026121401
        versionName = "2.3.7-test"
        manifestPlaceholders["appLabel"] = "English Gradebook Test"
        buildConfigField("long", "APP_VERSION_CODE", "2026121401L")
        buildConfigField("String", "APP_VERSION_NAME", "\"2.3.7-test\"")
        buildConfigField("String", "SYNC_URL", "\"https://gradebook-sync-test.ayoubsadok-gradebook.workers.dev\"")
        buildConfigField("String", "CHANNEL", "\"testing\"")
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
}

dependencies {
    implementation("androidx.core:core-ktx:1.13.1")
    implementation("androidx.appcompat:appcompat:1.7.0")
    implementation("androidx.activity:activity-ktx:1.9.2")
    implementation("androidx.work:work-runtime-ktx:2.9.0")
}
