plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
    id("org.jetbrains.kotlin.plugin.compose")
}

android {
    namespace = "com.novabox.tv"
    compileSdk = 35
    buildToolsVersion = "35.0.0"

    defaultConfig {
        applicationId = "com.novabox.tv"
        minSdk = 23
        targetSdk = 35
        versionCode = 75
        versionName = "2.14.0"
        // The Lodestar Web server that keeps sync codes, offered until the user types another.
        // Kept out of the repo: set LODESTAR_SYNC_SERVER when building a release.
        buildConfigField("String", "SYNC_SERVER", "\"" + (System.getenv("LODESTAR_SYNC_SERVER") ?: "") + "\"")
        // The OpenSubtitles key a build comes with. Kept out of the source: set LODESTAR_SUBS_KEY when building
        // a release. It can be read out of the APK. A TV that ran a build with a key keeps it through later updates.
        buildConfigField("String", "SUBS_KEY", "\"" + (System.getenv("LODESTAR_SUBS_KEY") ?: "") + "\"")
    }

    // Every NovaBox build must be signed with the same key, or Android refuses to
    // install an update over the existing app. Set NOVABOX_KEYSTORE to the project's
    // keystore; without it the local debug key (~/.android/debug.keystore) is used.
    signingConfigs {
        create("novabox") {
            val ks = System.getenv("NOVABOX_KEYSTORE")?.let { file(it) }
                ?: file(System.getProperty("user.home") + "/.android/debug.keystore")
            storeFile = ks
            storePassword = "android"
            keyAlias = "androiddebugkey"
            keyPassword = "android"
        }
    }

    buildTypes {
        release {
            isMinifyEnabled = true
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
            signingConfig = signingConfigs.getByName("novabox")
        }
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    kotlinOptions { jvmTarget = "17" }
    buildFeatures { compose = true; buildConfig = true }
    testOptions {
        unitTests.isReturnDefaultValues = true
        unitTests.isIncludeAndroidResources = true
        unitTests.all { test ->
            // Use a pre-downloaded Robolectric runtime when one is present (offline CI / sandboxed builds).
            val deps = System.getenv("ROBOLECTRIC_DEPS_DIR")
            if (deps != null) {
                test.systemProperty("robolectric.offline", "true")
                test.systemProperty("robolectric.dependency.dir", deps)
            }
        }
    }
}

dependencies {
    val composeBom = platform("androidx.compose:compose-bom:2024.12.01")
    implementation(composeBom)
    implementation("androidx.core:core-ktx:1.15.0")
    implementation("androidx.activity:activity-compose:1.9.3")
    implementation("androidx.lifecycle:lifecycle-viewmodel-compose:2.8.7")
    implementation("androidx.lifecycle:lifecycle-runtime-compose:2.8.7")
    implementation("androidx.compose.ui:ui")
    implementation("androidx.compose.foundation:foundation")
    implementation("androidx.compose.material3:material3")
    implementation("androidx.compose.material:material-icons-core")
    implementation("androidx.compose.material:material-icons-extended")
    implementation("androidx.tv:tv-material:1.0.0")
    implementation("androidx.media3:media3-exoplayer:1.5.1")
    implementation("androidx.media3:media3-exoplayer-hls:1.5.1")
    implementation("androidx.media3:media3-exoplayer-dash:1.5.1")
    implementation("androidx.media3:media3-datasource-okhttp:1.5.1")
    implementation("androidx.media3:media3-ui:1.5.1")
    implementation("androidx.media3:media3-effect:1.5.1")
    // Software audio decoders (AC-3, E-AC-3, DTS, TrueHD…) for files the TV can't decode itself (2.0.4).
    implementation("org.jellyfin.media3:media3-ffmpeg-decoder:1.5.0+1")
    implementation("com.squareup.okhttp3:okhttp:4.12.0")
    implementation("io.coil-kt:coil-compose:2.7.0")
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-android:1.9.0")

    testImplementation("junit:junit:4.13.2")
    testImplementation("com.squareup.okhttp3:mockwebserver:4.12.0")
    testImplementation("org.json:json:20240303")
    testImplementation("org.jetbrains.kotlinx:kotlinx-coroutines-test:1.9.0")
    testImplementation("org.robolectric:robolectric:4.14.1")
    testImplementation("androidx.compose.ui:ui-test-junit4")
    debugImplementation("androidx.compose.ui:ui-test-manifest")
}
