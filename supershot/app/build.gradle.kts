plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
}

android {
    namespace = "com.supershot.app"
    compileSdk = 34

    defaultConfig {
        applicationId = "com.supershot.app"
        minSdk = 29
        targetSdk = 34
        versionCode = 1
        versionName = "1.0"
    }

    signingConfigs {
        create("supershot") {
            storeFile = file("keystore/supershot.jks")
            storePassword = "supershot"
            keyAlias = "supershot"
            keyPassword = "supershot"
        }
    }

    buildTypes {
        debug {
            signingConfig = signingConfigs.getByName("supershot")
        }
        release {
            signingConfig = signingConfigs.getByName("supershot")
            isMinifyEnabled = false
            proguardFiles(
                getDefaultProguardFile("proguard-android-optimize.txt"),
                "proguard-rules.pro",
            )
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
    implementation("androidx.core:core-ktx:1.12.0")
    implementation("androidx.appcompat:appcompat:1.6.1")
    implementation("androidx.activity:activity-ktx:1.8.2")
}
