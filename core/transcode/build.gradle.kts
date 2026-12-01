plugins {
    alias(libs.plugins.android.library)
}

android {
    namespace = "app.melobox.transcode"
    compileSdk {
        version = release(37) { minorApiLevel = 2 }
    }

    // libopus is compiled from the submodule in src/main/cpp/opus (F-Droid builds native code from source).
    ndkVersion = "30.0.16248370"

    defaultConfig {
        minSdk = 26
        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
        ndk {
            abiFilters += listOf("arm64-v8a", "armeabi-v7a", "x86_64")
        }
        externalNativeBuild {
            cmake {
                arguments += listOf("-DANDROID_STL=none")
                cFlags += listOf("-O2")
            }
        }
    }

    externalNativeBuild {
        cmake {
            path = file("src/main/cpp/CMakeLists.txt")
            version = "4.1.2"
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
}


dependencies {
    // ALAC decoder and the same Media3 extractors the player uses.
    implementation(project(":core:player"))
    implementation(libs.media3.exoplayer)
    implementation(libs.media3.inspector)
    implementation(libs.kotlinx.coroutines.core)

    testImplementation(libs.junit)
    androidTestImplementation(libs.androidx.test.runner)
    androidTestImplementation(libs.androidx.test.junit)
    androidTestImplementation(libs.kotlinx.coroutines.core)
}
