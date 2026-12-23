// Yumikata fork note: the C++ build (MNN LLM / OCR packs) needs NDK 28.2
// and CMake, which are not installed in the Yumikata build environment yet.
// For v0.1.0 this module ships only the Kotlin wrappers; the native library
// is absent and every optional MNN feature reports itself as unavailable.
plugins {
    alias(libs.plugins.android.library)
}

android {
    namespace = "com.yumikata.mnn"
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
        compilerOptions {
            freeCompilerArgs.add("-Xannotation-default-target=param-property")
        }
    }

    packaging {
        resources {
            excludes += "/META-INF/{AL2.0,LGPL2.1}"
        }
    }
}

dependencies {
    implementation(libs.androidx.core.ktx)
    implementation(libs.kotlinx.coroutines.android)
}
