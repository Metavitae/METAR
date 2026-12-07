plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
}

android {
    namespace = "com.metavitae.metar"
    compileSdk = 34
    defaultConfig {
        applicationId = "com.metavitae.metar"
        minSdk = 26
        targetSdk = 34
        versionCode = 11
        versionName = "0.4.3"
        ndk { abiFilters += listOf("arm64-v8a") }
    }
    // Test-only key (not a release key) kept in the repo so every build installs over the last one.
    signingConfigs {
        getByName("debug") {
            storeFile = file("metar-debug.jks")
            storePassword = "android"
            keyAlias = "metar"
            keyPassword = "android"
        }
    }
    buildTypes { getByName("debug") { signingConfig = signingConfigs.getByName("debug") } }
    buildFeatures { buildConfig = true }
    compileOptions { sourceCompatibility = JavaVersion.VERSION_17; targetCompatibility = JavaVersion.VERSION_17 }
}
kotlin { compilerOptions { jvmTarget.set(org.jetbrains.kotlin.gradle.dsl.JvmTarget.JVM_17) } }

dependencies {
    implementation(project(":engine"))
    implementation("com.google.ar:core:1.44.0")
}
