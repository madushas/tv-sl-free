import java.util.Properties

plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.compose)
    alias(libs.plugins.kotlin.serialization)
    alias(libs.plugins.ksp)
    alias(libs.plugins.baselineprofile)
}

// Optional release signing: create keystore.properties (git-ignored) with
// storeFile / storePassword / keyAlias / keyPassword.
val keystoreProps = Properties().apply {
    rootProject.file("keystore.properties").takeIf { it.exists() }?.inputStream()?.use { load(it) }
}

// Device uid used for "Mac" sign-in, set per machine in ~/.gradle/gradle.properties.
// Only embedded in DEBUG builds: a release APK carrying a registered uid ships a
// silent-sign-in credential. Release installs pair via the official app or enter the
// uid once in the device-ID sign-in flow.
val seededId = (project.findProperty("DIALOGTV_DEVICE_ID") as String?) ?: ""

android {
    namespace = "dev.madusha.sltv"
    compileSdk = 37

    defaultConfig {
        applicationId = "dev.madusha.sltv"
        targetSdk = 36
        versionCode = 28
        versionName = "0.7.0-preview"

    }

    // One codebase, two APKs. Install ONE of them (same applicationId).
    //  modern    -> Android 12+ (API 31)  : larger buffers, up to 4K
    //  universal -> Android 7+  (API 24)  : 1080p cap, smaller buffers for weak SoCs
    flavorDimensions += "target"
    productFlavors {
        create("modern") {
            dimension = "target"
            minSdk = 31
            versionNameSuffix = "-a12"
        }
        create("universal") {
            dimension = "target"
            minSdk = 24
            versionNameSuffix = "-a7"
        }
    }

    signingConfigs {
        if (!keystoreProps.isEmpty) {
            create("release") {
                storeFile = rootProject.file(keystoreProps.getProperty("storeFile"))
                storePassword = keystoreProps.getProperty("storePassword")
                keyAlias = keystoreProps.getProperty("keyAlias")
                keyPassword = keystoreProps.getProperty("keyPassword")
            }
        }
    }

    buildTypes {
        debug {
            buildConfigField("String", "DEFAULT_DEVICE_ID", "\"$seededId\"")
        }
        release {
            if (seededId.isNotBlank()) {
                logger.warn(
                    "DIALOGTV_DEVICE_ID is set but is ignored for release builds: " +
                        "a registered device uid must not ship inside a release APK.",
                )
            }
            buildConfigField("String", "DEFAULT_DEVICE_ID", "\"\"")
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
            signingConfig = signingConfigs.findByName("release")
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
        isCoreLibraryDesugaringEnabled = true // java.time on API 24/25
    }

    // The UI languages the app ships: drops the other locales AndroidX/Compose/Media3 bundle
    // (smaller APK, faster install) without losing the app's own translations.
    androidResources {
        localeFilters += listOf("en", "si", "ta")
    }

    buildFeatures {
        compose = true
        buildConfig = true
    }

    packaging {
        resources.excludes += "/META-INF/{AL2.0,LGPL2.1}"
    }

    testOptions {
        // Media3 Format/TrackGroup normalize labels through android.text.TextUtils; unit tests run on the JVM.
        unitTests.isReturnDefaultValues = true
    }
}

kotlin {
    compilerOptions {
        freeCompilerArgs.addAll(
            "-opt-in=androidx.tv.material3.ExperimentalTvMaterial3Api",
        )
    }
}

// Profile is generated on a device (see docs/BASELINE_PROFILE.md) and committed under src/main/generated.
baselineProfile {
    automaticGenerationDuringBuild = false
    saveInSrc = true
    mergeIntoMain = true
    filter { include("dev.madusha.sltv.**") }
}

ksp {
    arg("room.schemaLocation", "$projectDir/schemas")
}

dependencies {
    coreLibraryDesugaring(libs.desugar.jdk.libs)

    implementation(libs.androidx.core.ktx)
    implementation(libs.androidx.core.splashscreen)
    implementation(libs.androidx.activity.compose)
    implementation(libs.androidx.lifecycle.runtime.compose)
    implementation(libs.androidx.lifecycle.viewmodel.compose)

    implementation(platform(libs.androidx.compose.bom))
    implementation(libs.androidx.compose.ui)
    implementation(libs.androidx.compose.foundation)
    implementation(libs.androidx.compose.material.icons.core)
    implementation(libs.androidx.tv.material)
    debugImplementation(libs.androidx.compose.ui.tooling)

    implementation(libs.androidx.media3.exoplayer)
    implementation(libs.androidx.media3.session)
    implementation(libs.androidx.media3.exoplayer.dash)
    implementation(libs.androidx.media3.exoplayer.hls)
    implementation(libs.androidx.media3.datasource.okhttp)
    implementation(libs.androidx.media3.ui)

    implementation(libs.okhttp)
    implementation(libs.kotlinx.serialization.json)
    implementation(libs.kotlinx.coroutines.android)
    implementation(libs.coil.compose)
    implementation(libs.coil.network.okhttp)

    implementation(libs.androidx.room.runtime)
    implementation(libs.androidx.room.ktx)
    ksp(libs.androidx.room.compiler)
    implementation(libs.androidx.datastore.preferences)
    implementation(libs.androidx.profileinstaller)
    baselineProfile(project(":baselineprofile"))

    testImplementation(libs.junit)
    testImplementation(libs.kotlinx.coroutines.test)
}
