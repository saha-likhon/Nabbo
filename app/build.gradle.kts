import java.util.Properties

plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.android)
    alias(libs.plugins.kotlin.compose)
    alias(libs.plugins.ksp)
}

// Release signing credentials live OUTSIDE the repository, in
// ~/workspace/tools/yoink-keystore.properties (keys: storeFile, storePassword,
// keyAlias, keyPassword). The file is optional: when it is absent (fresh clone,
// CI without secrets) configuration still succeeds and debug builds work; the
// release build then simply has no signing config assigned.
val yoinkKeystorePropsFile = listOf(
    File(System.getenv("HOME") ?: "", "workspace/tools/yoink-keystore.properties"),
    File(System.getProperty("user.home"), "workspace/tools/yoink-keystore.properties")
).firstOrNull { it.exists() } ?: File(
    System.getProperty("user.home"),
    "workspace/tools/yoink-keystore.properties"
)
val yoinkKeystoreProps = Properties().apply {
    if (yoinkKeystorePropsFile.exists()) {
        yoinkKeystorePropsFile.inputStream().use { load(it) }
    }
}
val hasReleaseSigning = yoinkKeystorePropsFile.exists() &&
    !yoinkKeystoreProps.getProperty("storeFile").isNullOrBlank()

android {
    namespace = "com.sahalikhon.yoink"
    compileSdk = 35

    defaultConfig {
        applicationId = "com.sahalikhon.yoink"
        minSdk = 26
        targetSdk = 35
        versionCode = 17
        versionName = "0.2.4-beta"

        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
        vectorDrawables.useSupportLibrary = true
    }

    // One APK per ABI plus a universal APK. The yt-dlp/Python/FFmpeg native
    // bundles are large, so per-ABI APKs are much smaller.
    splits {
        abi {
            isEnable = true
            reset()
            include("armeabi-v7a", "arm64-v8a", "x86", "x86_64")
            isUniversalApk = true
        }
    }

    signingConfigs {
        if (hasReleaseSigning) {
            create("release") {
                storeFile = file(yoinkKeystoreProps.getProperty("storeFile"))
                storePassword = yoinkKeystoreProps.getProperty("storePassword")
                keyAlias = yoinkKeystoreProps.getProperty("keyAlias")
                keyPassword = yoinkKeystoreProps.getProperty("keyPassword")
            }
        }
    }

    buildTypes {
        release {
            if (hasReleaseSigning) {
                signingConfig = signingConfigs.getByName("release")
            }
            // beta.5 size reduction: R8 + resource shrinking ON for release.
            // beta.1 crashed on open because R8 renamed the coroutines
            // ServiceLoader registrations; proguard-rules.pro now keeps those
            // (and the other reflection/ServiceLoader surfaces) by real name.
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(
                getDefaultProguardFile("proguard-android-optimize.txt"),
                "proguard-rules.pro"
            )
        }
        debug {
            // Minified debug: R8 strips the huge unused icon/compose surface
            // (dex was ~20 MB compressed). Still debuggable/installable.
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(
                getDefaultProguardFile("proguard-android-optimize.txt"),
                "proguard-rules.pro"
            )
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    kotlinOptions {
        jvmTarget = "17"
    }

    buildFeatures {
        compose = true
        buildConfig = true
    }

    packaging {
        jniLibs {
            // Required by youtubedl-android: native libs (python, ffmpeg) must be
            // extracted to disk (matches android:extractNativeLibs="true").
            useLegacyPackaging = true
            // Shipped ARM ABIs use the core-only FFmpeg native bundle in
            // src/main/jniLibs (avcodec/avformat/avfilter/avutil/swscale/
            // swresample with x264/vpx/aom/dav1d/mp3lame/opus/webp linked in)
            // instead of the 0.18.1 AAR's full Termux bundle, and a Python
            // bundle without the static QuickJS archive / CPython test
            // modules. The yt-dlp/Python/QuickJS fetching engine is unchanged,
            // so this size cut cannot slow fetching. See jniLibs/README.md.
            pickFirsts += setOf(
                "lib/arm64-v8a/libffmpeg.so",
                "lib/arm64-v8a/libffprobe.so",
                "lib/arm64-v8a/libffmpeg.zip.so",
                "lib/arm64-v8a/libpython.zip.so",
                "lib/armeabi-v7a/libffmpeg.so",
                "lib/armeabi-v7a/libffprobe.so",
                "lib/armeabi-v7a/libffmpeg.zip.so",
                "lib/armeabi-v7a/libpython.zip.so"
            )
        }
        resources {
            excludes += setOf(
                "/META-INF/{AL2.0,LGPL2.1}",
                "/META-INF/LICENSE*",
                "/META-INF/NOTICE*",
                "/META-INF/DEPENDENCIES"
            )
        }
    }

    lint {
        abortOnError = false
    }
}

kotlin {
    jvmToolchain(17)
}

ksp {
    arg("room.schemaLocation", "$projectDir/schemas")
    arg("room.incremental", "true")
    arg("room.generateKotlin", "true")
}

dependencies {
    // Core / AppCompat (AppCompat is used for per-app language on all API levels)
    implementation(libs.androidx.core.ktx)
    implementation(libs.androidx.appcompat)
    implementation(libs.androidx.documentfile)

    // Compose + Material 3
    implementation(platform(libs.androidx.compose.bom))
    implementation(libs.androidx.compose.ui)
    implementation(libs.androidx.compose.ui.graphics)
    implementation(libs.androidx.compose.material3)
    implementation(libs.androidx.compose.material.icons.extended)
    implementation(libs.androidx.activity.compose)

    // Lifecycle
    implementation(libs.androidx.lifecycle.runtime.ktx)
    implementation(libs.androidx.lifecycle.runtime.compose)
    implementation(libs.androidx.lifecycle.viewmodel.compose)
    implementation(libs.androidx.lifecycle.service)

    // Navigation
    implementation(libs.androidx.navigation.compose)

    // Room (history) via KSP
    implementation(libs.androidx.room.runtime)
    implementation(libs.androidx.room.ktx)
    ksp(libs.androidx.room.compiler)

    // DataStore (settings)
    implementation(libs.androidx.datastore.preferences)

    // Coroutines
    implementation(libs.kotlinx.coroutines.android)

    // Images (thumbnails)
    implementation(libs.coil.compose)

    // Download engine: yt-dlp wrapper + FFmpeg (Maven Central, version 0.18.1)
    implementation(libs.youtubedl.library)
    implementation(libs.youtubedl.ffmpeg)

    testImplementation(libs.junit)
}
