import java.util.Properties

plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.plugin.compose")
}

// Der Signaturschlüssel liegt außerhalb des Repos. Ohne ihn wird mit dem Debug-Schlüssel signiert.
val signing = File(System.getProperty("user.home"), ".android/onyx-signing.properties")
val signingProps = Properties().apply { if (signing.exists()) signing.inputStream().use { load(it) } }

android {
    namespace = "io.github.movistt.onyx"
    compileSdk = 37
    defaultConfig {
        applicationId = "io.github.movistt.onyx"
        minSdk = 31
        targetSdk = 36
        versionCode = 17
        versionName = "1.11.2"
    }
    signingConfigs {
        if (signing.exists()) create("onyx") {
            storeFile = File(signing.parentFile, signingProps.getProperty("storeFile"))
            storePassword = signingProps.getProperty("password")
            keyAlias = "onyx"
            keyPassword = signingProps.getProperty("password")
        }
    }
    buildTypes {
        release {
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"))
            signingConfig = signingConfigs.findByName("onyx") ?: signingConfigs.getByName("debug")
        }
    }
    buildFeatures { compose = true }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
}

dependencies {
    implementation(platform("androidx.compose:compose-bom:2026.09.00"))
    implementation("androidx.compose.foundation:foundation")
    implementation("androidx.activity:activity-compose:1.13.1")
    testImplementation("junit:junit:4.13.2")
}
