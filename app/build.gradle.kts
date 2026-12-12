import java.util.Properties

plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.android)
    alias(libs.plugins.kotlin.compose)
}

// The app's version lives in version.properties (one place for the whole app); every
// version is logged in CHANGELOG.md
val appVersion = Properties().apply { rootProject.file("version.properties").inputStream().use { load(it) } }

// Release signing: the key and its passwords live outside the repo, in ~/keystores/, so they
// can never be committed. arksms.properties holds storeFile, storePassword, keyAlias and
// keyPassword. Without it, assembleRelease still builds, but unsigned.
val signingFile = File(System.getProperty("user.home"), "keystores/arksms.properties")
val signing = Properties().apply { if (signingFile.exists()) signingFile.inputStream().use { load(it) } }

android {
    namespace = "com.ironveil.arksms"
    compileSdk = 35

    defaultConfig {
        applicationId = "com.ironveil.arksms"
        minSdk = 26
        targetSdk = 35
        versionCode = appVersion.getProperty("versionCode").toInt()
        versionName = appVersion.getProperty("versionName")
    }
    signingConfigs {
        if (signingFile.exists()) {
            create("release") {
                storeFile = File(signing.getProperty("storeFile").replaceFirst("~", System.getProperty("user.home")))
                storePassword = signing.getProperty("storePassword")
                keyAlias = signing.getProperty("keyAlias")
                keyPassword = signing.getProperty("keyPassword")
            }
        }
    }
    buildTypes {
        release {
            // No shrinking: serialization would need keep rules, and size isn't a concern for
            // a sideloaded personal app
            isMinifyEnabled = false
            signingConfig = signingConfigs.findByName("release")
        }
    }
    buildFeatures { compose = true }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
}

kotlin {
    compilerOptions { jvmTarget.set(org.jetbrains.kotlin.gradle.dsl.JvmTarget.JVM_17) }
}

dependencies {
    implementation(project(":shared"))
    implementation(libs.androidx.core.ktx)
    implementation(libs.androidx.activity.compose)
}
