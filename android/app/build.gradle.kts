plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
}

val isTestBuild = project.hasProperty("testBuild")

android {
    namespace = "com.teacher.englishgradebook"
    compileSdk = 34

    buildFeatures {
        buildConfig = true
    }

    defaultConfig {
        val appVersionCode = if (isTestBuild) 2026121401 else 2026121310
        val appVersionName = if (isTestBuild) "2.3.7-test" else "2.3.7"
        val syncUrl = if (isTestBuild) {
            "https://gradebook-sync-test.ayoubsadok-gradebook.workers.dev"
        } else {
            "https://gradebook-sync.ayoubsadok-gradebook.workers.dev"
        }
        applicationId = if (isTestBuild) "com.teacher.englishgradebook.testing" else "com.teacher.englishgradebook"
        minSdk = 24
        targetSdk = 34
        versionCode = appVersionCode
        versionName = appVersionName
        manifestPlaceholders["appLabel"] = if (isTestBuild) "English Gradebook Test" else "English Gradebook"
        buildConfigField("long", "APP_VERSION_CODE", "${appVersionCode}L")
        buildConfigField("String", "APP_VERSION_NAME", "\"$appVersionName\"")
        buildConfigField("String", "SYNC_URL", "\"$syncUrl\"")
        buildConfigField("String", "CHANNEL", "\"${if (isTestBuild) "testing" else "production"}\"")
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
