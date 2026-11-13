plugins {
    alias(libs.plugins.android.test)
    alias(libs.plugins.baselineprofile)
}

android {
    namespace = "dev.madusha.sltv.baselineprofile"
    compileSdk = 37

    defaultConfig {
        minSdk = 31
        targetSdk = 36
        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
    }

    // Must mirror :app's flavor dimension so variants pair up (modern/universal).
    flavorDimensions += "target"
    productFlavors {
        create("modern") { dimension = "target" }
        create("universal") { dimension = "target" }
    }

    targetProjectPath = ":app"
}

baselineProfile {
    useConnectedDevices = true
}

dependencies {
    implementation(libs.junit)
    implementation(libs.androidx.benchmark.macro)
}
