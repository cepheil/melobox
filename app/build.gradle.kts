import java.util.Properties
import java.util.zip.ZipFile

plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.compose)
}

// Release key of the full build (GitHub / F-Droid, later plugins too). Never in git.
// Locally: keystore.properties in the project root; in CI: MELOBOX_* environment variables.
// Without either the release APK is left unsigned, so CI builds still work.
val fullSigning: Map<String, String>? = run {
    val file = rootProject.file("keystore.properties")
    val props = Properties()
    if (file.isFile) file.inputStream().use(props::load)
    fun value(key: String, env: String): String? =
        props.getProperty(key) ?: providers.environmentVariable(env).orNull
    val values = mapOf(
        "storeFile" to value("storeFile", "MELOBOX_KEYSTORE_FILE"),
        "storePassword" to value("storePassword", "MELOBOX_KEYSTORE_PASSWORD"),
        "keyAlias" to value("keyAlias", "MELOBOX_KEY_ALIAS"),
        "keyPassword" to value("keyPassword", "MELOBOX_KEY_PASSWORD"),
    )
    when {
        values.values.all { it.isNullOrEmpty() } -> null
        values.values.any { it.isNullOrEmpty() } ->
            error("Incomplete signing config: need ${values.keys} in keystore.properties or MELOBOX_* env")
        else -> values.mapValues { it.value!! }
    }
}

android {
    namespace = "app.melobox"
    compileSdk {
        version = release(37) { minorApiLevel = 2 }
    }

    defaultConfig {
        applicationId = "app.melobox"
        minSdk = 26
        targetSdk = 37
        versionCode = 1
        versionName = "0.1.0"
    }

    signingConfigs {
        if (fullSigning != null) {
            create("full") {
                storeFile = rootProject.file(fullSigning.getValue("storeFile"))
                storePassword = fullSigning.getValue("storePassword")
                keyAlias = fullSigning.getValue("keyAlias")
                keyPassword = fullSigning.getValue("keyPassword")
                // minSdk 26 needs no v1 (JAR) signature. v3 keeps the door open for key rotation.
                enableV1Signing = false
                enableV2Signing = true
                enableV3Signing = true
            }
        }
    }

    flavorDimensions += "distribution"
    productFlavors {
        // Google Play build: no plugin code at all (Play forbids loading executable code), ads allowed.
        create("play") {
            dimension = "distribution"
        }
        // GitHub / F-Droid build: plugins, no ads, no proprietary dependencies.
        create("full") {
            dimension = "distribution"
            applicationIdSuffix = ".full"
            // Used by release only: debug and demo build types keep the debug key.
            signingConfigs.findByName("full")?.let { signingConfig = it }
        }
    }

    buildTypes {
        debug {
            buildConfigField("boolean", "DEMO_LIBRARY", "false")
        }
        // Store screenshots on a real phone without the owner's music: installs next to the normal
        // app (own database and settings) and lists only Music/MeloboxDemo/ (see tools/demo-library).
        create("demo") {
            initWith(getByName("debug"))
            applicationIdSuffix = ".demo"
            versionNameSuffix = "-demo"
            buildConfigField("boolean", "DEMO_LIBRARY", "true")
            matchingFallbacks += "debug"
        }
        release {
            buildConfigField("boolean", "DEMO_LIBRARY", "false")
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(
                getDefaultProguardFile("proguard-android-optimize.txt"),
                "proguard-rules.pro",
            )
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

    androidResources {
        // English is the base language (values/), Russian is the translation (values-ru/).
        // Lets users pick the app language in system settings on Android 13+.
        generateLocaleConfig = true
        // Drop translations of other languages shipped by libraries.
        localeFilters += listOf("en", "ru")
    }
}

dependencies {
    implementation(project(":core:model"))
    implementation(project(":core:data"))
    implementation(project(":core:player"))
    implementation(project(":core:transcode"))
    // Plugin support must exist only in the full flavor.
    "fullImplementation"(project(":plugin-api"))

    implementation(libs.androidx.core.ktx)
    implementation(libs.androidx.core.splashscreen)
    implementation(libs.datastore.preferences)
    implementation(libs.haze)
    implementation(libs.haze.blur)
    implementation(libs.reorderable)
    // QR scanner for connecting the cloud: CameraX + ZXing, both open source (F-Droid friendly).
    implementation(libs.camerax.camera2)
    implementation(libs.camerax.lifecycle)
    implementation(libs.camerax.view)
    implementation(libs.zxing.core)
    // Download queue: runs under network conditions, survives restarts.
    implementation(libs.work.runtime)
    // The user's own music folder (SAF).
    implementation(libs.documentfile)
    implementation(libs.okhttp)
    implementation(libs.androidx.activity.compose)
    implementation(platform(libs.compose.bom))
    implementation(libs.compose.material3)
    implementation(libs.compose.ui.tooling.preview)
    debugImplementation(libs.compose.ui.tooling)

    testImplementation(libs.junit)
}

// Guards the core distribution rule: the play APK has no plugin classes, the full APK has them.
// The positive check on full keeps this test from passing vacuously if packages get renamed.
val apkRoot = layout.buildDirectory.dir("outputs/apk")
tasks.register("verifyPlayHasNoPluginCode") {
    group = "verification"
    description = "Fails if plugin classes leak into the play APK (or are missing from the full APK)."
    dependsOn("assemblePlayDebug", "assembleFullDebug")
    val root = apkRoot
    doLast {
        val pluginPackage = "Lapp/melobox/plugin"
        fun containsPluginCode(flavor: String): Boolean {
            val dir = root.get().dir("$flavor/debug").asFile
            val apks = dir.listFiles { f -> f.extension == "apk" }.orEmpty()
            check(apks.isNotEmpty()) { "No $flavor debug APK in $dir" }
            return apks.any { apk ->
                ZipFile(apk).use { zip ->
                    zip.entries().asSequence()
                        .filter { it.name.matches(Regex("classes\\d*\\.dex")) }
                        .any { entry ->
                            // ISO-8859-1 maps bytes 1:1, so the dex string table can be searched as text.
                            zip.getInputStream(entry).readBytes()
                                .toString(Charsets.ISO_8859_1)
                                .contains(pluginPackage)
                        }
                }
            }
        }
        check(!containsPluginCode("play")) { "Plugin code found in the play APK" }
        check(containsPluginCode("full")) { "Plugin code missing from the full APK: check is broken" }
    }
}
