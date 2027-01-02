import groovy.json.JsonSlurper

plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.plugin.compose")
    id("org.jetbrains.kotlin.plugin.serialization")
}

/*
 * One version for the whole project: "version" in ../../buildspec.json (the OBS plugin's
 * build spec). versionCode is derived from it: MAJOR * 10000 + MINOR * 100 + PATCH, so
 * 1.4.2 -> 10402. A pre-release suffix (0.2.0-beta1) keeps the same code as its release.
 */
val buildspec = JsonSlurper().parse(rootProject.file("../buildspec.json")) as Map<*, *>
val appVersion = buildspec["version"] as String
val versionParts = appVersion.substringBefore('-').split('.').map { it.toInt() }
val appVersionCode = versionParts[0] * 10000 + versionParts[1] * 100 + versionParts[2]

/*
 * Release signing: the app's one permanent key, from CI secrets. Updates install over the old
 * version only when both are signed with the same key, so a release is never signed with a
 * throwaway debug key: without the key the release APK is left unsigned, and CI refuses to
 * publish it (see .github/workflows/android.yaml).
 */
/*
 * Automatic captions' native part (src/main/cpp) fetches whisper.cpp while it is built. To build with no network, point
 * at its unpacked source: -PwhisperSource=<folder> or the OBSD_WHISPER_SOURCE environment variable.
 */
val whisperSource: String? = (findProperty("whisperSource") as String?) ?: System.getenv("OBSD_WHISPER_SOURCE")
/*
 * Second captions' translator (src/main/cpp/translate) fetches its sources the same way. Without a network:
 * OBSD_TRANSLATE_SOURCE (a mozilla/translations checkout with its submodules) and OBSD_PCRE2_SOURCE (unpacked PCRE2).
 */
val translateSource: String? = System.getenv("OBSD_TRANSLATE_SOURCE")
val pcre2Source: String? = System.getenv("OBSD_PCRE2_SOURCE")

val keystorePath: String? = System.getenv("ANDROID_KEYSTORE_PATH")
val hasReleaseKey = !keystorePath.isNullOrBlank() && file(keystorePath).exists()

android {
    testOptions { unitTests.isIncludeAndroidResources = true } // SHOTS-TEMP
    namespace = "dev.sharptalons.obsdirector"
    // the licence texts the Licences page shows are the repository's own
    sourceSets.named("main") { assets.srcDir("../../docs/licenses") }
    ndkVersion = "28.2.13676358"
    compileSdk {
        version = release(37) { minorApiLevel = 1 }
    }

    defaultConfig {
        applicationId = "dev.sharptalons.obsdirector"
        minSdk = 29
        targetSdk = 35
        versionCode = appVersionCode
        versionName = appVersion
        buildConfigField("String", "GITHUB_REPO", "\"SharpTalons/OBS-Director\"")
        externalNativeBuild {
            cmake {
                // our own library for 64-bit ARM only; this leaves the other libraries' ABIs as they are
                abiFilters += "arm64-v8a"
                targets += listOf("captions_v8", "captions_dot", "translate")
                arguments += "-DANDROID_STL=c++_static"
                whisperSource?.let { arguments += "-DFETCHCONTENT_SOURCE_DIR_WHISPER=$it" }
                translateSource?.let { arguments += "-DFETCHCONTENT_SOURCE_DIR_MOZT=$it" }
                pcre2Source?.let { arguments += "-DFETCHCONTENT_SOURCE_DIR_PCRE2=$it" }
            }
        }
    }
    // the captions tests that run the real native code on a computer (src/test/cpp says how); skipped without these
    testOptions {
        unitTests.all { test ->
            test.systemProperty("obsd.test.captions.lib", System.getenv("OBSD_CAPTIONS_HOST_LIB").orEmpty())
            test.systemProperty("obsd.test.captions.models", System.getenv("OBSD_CAPTIONS_MODELS").orEmpty())
            test.systemProperty("obsd.test.translate.lib", System.getenv("OBSD_TRANSLATE_HOST_LIB").orEmpty())
            test.systemProperty("obsd.test.translate.models", System.getenv("OBSD_TRANSLATE_MODELS").orEmpty())
        }
    }
    externalNativeBuild {
        cmake {
            path = file("src/main/cpp/CMakeLists.txt")
            version = "3.31.6"
        }
    }

    signingConfigs {
        if (hasReleaseKey) {
            create("release") {
                storeFile = file(keystorePath!!)
                storePassword = System.getenv("ANDROID_KEYSTORE_PASSWORD")
                keyAlias = System.getenv("ANDROID_KEY_ALIAS")
                keyPassword = System.getenv("ANDROID_KEY_PASSWORD")
            }
        }
    }

    buildTypes {
        release {
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
            signingConfig = if (hasReleaseKey) signingConfigs.getByName("release") else null
        }
        debug {
            applicationIdSuffix = ".debug"
            versionNameSuffix = "-debug"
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
        resources.excludes += "/META-INF/{AL2.0,LGPL2.1}"
        // compressed in the APK: the update download stays small
        jniLibs.useLegacyPackaging = true
    }
    // the person detector's model is read straight from the APK
    androidResources.noCompress += "tflite"
}

// released for phones (ARM): the detector's x86 code is left out; there the app runs without subject tracking
androidComponents {
    onVariants(selector().withBuildType("release")) {
        it.packaging.jniLibs.excludes.addAll("**/x86/libmediapipe_tasks_jni.so", "**/x86_64/libmediapipe_tasks_jni.so")
    }
}

kotlin {
    compilerOptions {
        jvmTarget.set(org.jetbrains.kotlin.gradle.dsl.JvmTarget.JVM_17)
    }
}

dependencies {
    val composeBom = platform("androidx.compose:compose-bom:2026.12.00")
    implementation(composeBom)
    implementation("androidx.compose.ui:ui")
    implementation("androidx.compose.ui:ui-tooling-preview")
    implementation("androidx.compose.material3:material3")
    implementation("androidx.compose.material:material-icons-extended")
    implementation("androidx.activity:activity-compose:1.13.0")
    implementation("androidx.core:core-ktx:1.19.1")
    implementation("androidx.lifecycle:lifecycle-runtime-compose:2.11.1")
    implementation("androidx.lifecycle:lifecycle-process:2.11.1")
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-android:1.11.0")
    implementation("org.jetbrains.kotlinx:kotlinx-serialization-json:1.13.0")
    // the browser link as a QR code in Settings (encoding only)
    implementation("com.google.zxing:core:3.5.3")
    // Clip Studio: photos and a clip's sound made into an MP4 on the phone
    implementation("androidx.media3:media3-transformer:1.8.0")
    implementation("androidx.media3:media3-effect:1.8.0")
    implementation("androidx.media3:media3-common:1.8.0")
    // Clip Studio's preview: the parts and the song played as they will sound
    implementation("androidx.media3:media3-exoplayer:1.8.0")
    // subject tracking: finds people in the video, on the phone (Apache-2.0)
    implementation("com.google.mediapipe:tasks-vision:0.10.35")
    debugImplementation("androidx.compose.ui:ui-tooling")
    testImplementation("junit:junit:4.13.2")
    testImplementation("org.robolectric:robolectric:4.18.1") // SHOTS-TEMP
    testImplementation(composeBom) // SHOTS-TEMP
    testImplementation("androidx.compose.ui:ui-test-junit4") // SHOTS-TEMP
    debugImplementation("androidx.compose.ui:ui-test-manifest") // SHOTS-TEMP
}
