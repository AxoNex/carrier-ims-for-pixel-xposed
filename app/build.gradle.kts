import java.util.Properties
import java.util.concurrent.TimeUnit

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
    namespace = "dev.axonex.carrierims"
    compileSdk = 37
    // compose 1.13 (pulled in by miuix) declares minCompileSdk 37.2 in its AAR metadata.
    compileSdkMinor = 2
    buildToolsVersion = "37.0.0"

    defaultConfig {
        applicationId = "dev.axonex.carrierims"
        minSdk = 26
        targetSdk = 37
        // Bump both numbers with every change: installed builds are told apart by
        // this pair, and a stale APK is what makes hook reports impossible to trust.
        // checkVersionBumped enforces this against HEAD.
        versionCode = 20
        versionName = "1.1.9"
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

// The project rule is "bump versionCode and versionName with every change". This task
// fails a build whose working tree differs from HEAD but kept the HEAD version numbers,
// so a forgotten bump cannot slip into a commit unnoticed. It is a no-op on a clean tree.
val checkVersionBumped = tasks.register("checkVersionBumped") {
    group = "verification"
    description = "Fails when the working tree changed without raising versionCode/versionName."
    doLast {
        fun git(vararg args: String): String? = try {
            val process = ProcessBuilder("git", *args)
                .directory(rootProject.projectDir)
                .redirectErrorStream(true)
                .start()
            // Git is only a convenience here: a hostile sandbox can leave the child blocked on
            // its pipes forever, which used to hang the whole build inside this task.
            if (!process.waitFor(5, TimeUnit.SECONDS)) {
                process.destroyForcibly()
                logger.lifecycle("checkVersionBumped: git ${args.first()} timed out, skipping")
                null
            } else {
                process.inputStream.bufferedReader().use { it.readText() }
            }
        } catch (t: Throwable) {
            null
        }

        val dirty = git("status", "--porcelain")
        if (dirty == null) {
            logger.lifecycle("checkVersionBumped: git unavailable, skipping")
            return@doLast
        }
        if (dirty.isBlank()) return@doLast // nothing changed since HEAD

        val current = file("build.gradle.kts").readText()
        val head = git("show", "HEAD:app/build.gradle.kts")
        if (head.isNullOrBlank()) {
            logger.lifecycle("checkVersionBumped: no committed baseline, skipping")
            return@doLast
        }
        val code = Regex("""versionCode\s*=\s*(\d+)""")
        val name = Regex("""versionName\s*=\s*"([^"]+)"""")
        val currentCode = code.find(current)?.groupValues?.get(1)?.toInt()
            ?: throw GradleException("checkVersionBumped: versionCode missing in app/build.gradle.kts")
        val currentName = name.find(current)?.groupValues?.get(1)
            ?: throw GradleException("checkVersionBumped: versionName missing in app/build.gradle.kts")
        val headCode = code.find(head)?.groupValues?.get(1)?.toIntOrNull() ?: 0
        val headName = name.find(head)?.groupValues?.get(1)
        if (currentCode <= headCode) {
            throw GradleException(
                "checkVersionBumped: versionCode $currentCode must be greater than HEAD's $headCode"
            )
        }
        if (headName != null && currentName == headName) {
            throw GradleException(
                "checkVersionBumped: versionName '$currentName' must differ from HEAD's '$headName'"
            )
        }
    }
}

tasks.matching { it.name == "preBuild" }.configureEach { dependsOn(checkVersionBumped) }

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
