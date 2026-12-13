plugins {
    alias(libs.plugins.android.library)
}

android {
    namespace = "app.melobox.player"
    compileSdk {
        version = release(37) { minorApiLevel = 2 }
    }

    defaultConfig {
        minSdk = 26
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
}

dependencies {
    api(libs.media3.session)
    implementation(libs.media3.exoplayer)
    // Internet radio: some stations stream HLS.
    implementation(libs.media3.exoplayer.hls)
    implementation(libs.androidx.core.ktx)
    implementation(libs.kotlinx.coroutines.core)
    implementation(libs.datastore.preferences)

    testImplementation(libs.junit)
}
