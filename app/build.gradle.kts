import java.util.Properties

plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.compose)
}

// Release signing is read from keystore.properties, then from the environment.
// Anything missing falls back to the debug key, so a fresh clone still builds an
// installable APK -- check the signer before publishing one.
val signing = Properties().apply {
    val file = rootProject.file("keystore.properties")
    if (file.exists()) file.inputStream().use { load(it) }
}

fun signingValue(key: String, variable: String): String? =
    signing.getProperty(key) ?: System.getenv(variable)

val storePath = signingValue("storeFile", "CARRIER_IMS_KEYSTORE")
val storeSecret = signingValue("storePassword", "CARRIER_IMS_KEYSTORE_PASSWORD")
val keyName = signingValue("keyAlias", "CARRIER_IMS_KEY_ALIAS")
val keySecret = signingValue("keyPassword", "CARRIER_IMS_KEY_PASSWORD")
val hasReleaseKey = storePath != null && storeSecret != null && keyName != null &&
        keySecret != null && file(storePath).exists()

if (!hasReleaseKey) {
    logger.warn("carrier-ims-xposed: no release keystore configured, release builds use the debug key")
}

android {
    namespace = "io.github.axonex.carrierims"
    compileSdk = 37
    // compose 1.13 (pulled in by miuix) declares minCompileSdk 37.2 in its AAR metadata.
    compileSdkMinor = 2
    buildToolsVersion = "37.0.0"

    defaultConfig {
        applicationId = "io.github.axonex.carrierims"
        minSdk = 26
        targetSdk = 37
        // Bumped only when an APK has to be told apart (a release, or a build the
        // user asks for). Day-to-day commits intentionally keep the same pair.
        versionCode = 1
        versionName = "1.0.0"
    }

    signingConfigs {
        // AGP's stock debug keystore is ~/.android/debug.keystore, outside the
        // project workspace; keep the debug key in the module instead.
        getByName("debug").apply {
            storeFile = file("debug.keystore")
            storePassword = "android"
            keyAlias = "androiddebugkey"
            keyPassword = "android"
        }
        if (hasReleaseKey) {
            create("release") {
                storeFile = file(storePath!!)
                storePassword = storeSecret
                keyAlias = keyName
                keyPassword = keySecret
            }
        }
    }

    buildTypes {
        debug {
        }
        release {
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles("proguard-rules.pro")
            signingConfig = signingConfigs[if (hasReleaseKey) "release" else "debug"]
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    buildFeatures {
        compose = true
        buildConfig = true
    }

    packaging {
        resources {
            // The libxposed entry point descriptors live in src/main/resources and
            // must survive resource merging untouched.
            merges += "META-INF/xposed/*"
        }
    }

    lint {
        abortOnError = false
        checkReleaseBuilds = false
    }
}

dependencies {
    compileOnly(libs.libxposed.api)

    // App-side bridge to the framework daemon: writes the remote preferences group
    // that the injected module reads inside com.android.phone. Manifest-merges the
    // ${applicationId}.XposedService provider, so no manifest entry is needed.
    implementation(libs.libxposed.service)

    implementation(libs.androidx.core.ktx)
    implementation(libs.androidx.activity.compose)
    implementation(libs.androidx.lifecycle.runtime.compose)
    implementation(libs.androidx.compose.ui)
    implementation(libs.androidx.compose.foundation)
    implementation(libs.androidx.compose.animation)
    implementation(libs.kotlinx.coroutines.android)

    implementation(libs.miuix.ui)
    implementation(libs.miuix.preference)
    implementation(libs.miuix.icons.symbol)
    implementation(libs.miuix.nav)
}
