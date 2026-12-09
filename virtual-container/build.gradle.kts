plugins {
    id("com.android.application") version "8.2.2" apply false
    id("org.jetbrains.kotlin.android") version "1.9.22" apply false
}

extra["targetSdkVersion"] = 34
extra["compileSdkVersion"] = 30
extra["buildToolsVersion"] = "30.0.3"
extra["blackReflection"] = "1.1.2"
