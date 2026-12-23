// Yumikata fork note: the C build (AAudio fast-path probe) needs NDK 28.2
// and CMake, which are not installed in the Yumikata build environment yet.
// For v0.1.0 this module ships only the Kotlin wrapper; the probe reports
// "unavailable" when the native library is absent.
plugins {
    alias(libs.plugins.android.library)
}

android {
    namespace = "com.yumikata.audioprobe"
    compileSdk = 36

    defaultConfig {
        minSdk = 29

        consumerProguardFiles("consumer-rules.pro")
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    kotlin {
        jvmToolchain(17)
    }
}
