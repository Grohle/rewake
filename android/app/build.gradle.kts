import java.util.Properties

plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
    id("org.jetbrains.kotlin.plugin.compose")
}

// Release signing: create android/keystore.properties (storeFile, storePassword, keyAlias, keyPassword).
// Without it, release builds are signed with the debug key so anyone can build and sideload.
val ksProps = Properties().apply {
    rootProject.file("keystore.properties").takeIf { it.exists() }?.inputStream()?.use { load(it) }
}

android {
    namespace = "app.rewake"
    compileSdk = 35
    buildToolsVersion = "35.0.0"

    defaultConfig {
        applicationId = "app.rewake"
        minSdk = 29
        targetSdk = 34
        versionCode = 3
        versionName = "1.0.0"
        ndk { abiFilters += "arm64-v8a" }
    }
    signingConfigs {
        create("release") {
            if (!ksProps.isEmpty) {
                storeFile = file(ksProps.getProperty("storeFile"))
                storePassword = ksProps.getProperty("storePassword")
                keyAlias = ksProps.getProperty("keyAlias")
                keyPassword = ksProps.getProperty("keyPassword")
            }
        }
    }
    buildTypes {
        release {
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
            signingConfig = signingConfigs.getByName(if (ksProps.isEmpty) "debug" else "release")
        }
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    kotlinOptions { jvmTarget = "17" }
    buildFeatures { compose = true; buildConfig = true }
    // llama-server ships as jniLibs/arm64-v8a/libllama_server.so (built by scripts/build-llama-server.sh)
    // and is executed as a separate process, so native libs must be extracted to disk.
    packaging { jniLibs { useLegacyPackaging = true } }
    packaging { resources { excludes += setOf("/META-INF/{AL2.0,LGPL2.1}", "/META-INF/*.version", "kotlin/**", "DebugProbesKt.bin") } }
    dependenciesInfo { includeInApk = false; includeInBundle = false }
}

dependencies {
    val bom = platform("androidx.compose:compose-bom:2024.12.01")
    implementation(bom)
    implementation("androidx.activity:activity-compose:1.9.3")
    implementation("androidx.compose.ui:ui")
    implementation("androidx.compose.foundation:foundation")
    implementation("androidx.compose.animation:animation")
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-android:1.9.0")
    implementation("com.google.zxing:core:3.5.3")
    // Offline speech recognition (models are downloaded on demand, not bundled)
    implementation("com.alphacephei:vosk-android:0.3.47")
    implementation("net.java.dev.jna:jna:5.13.0@aar")
    // Offline text-to-speech (Piper/VITS voices via sherpa-onnx, static onnxruntime). Fetched by scripts/fetch-sherpa.sh.
    implementation(files("libs/sherpa-onnx-1.13.8.aar"))
    // .tar.bz2 extraction for the downloadable voices
    implementation("org.apache.commons:commons-compress:1.27.1")
}

// Keep the remote-app APK served from assets uncompressed
android.androidResources.noCompress += "apk"

// Bundle the Android remote app so the clock can serve it at /remote.apk (and via the QR code)
val copyRemoteApk by tasks.registering(Copy::class) {
    dependsOn(":remote:assembleRelease")
    from(rootProject.file("remote/build/outputs/apk/release/remote-release.apk"))
    into(file("src/main/assets/web"))
    rename { "remote.apk" }
}
tasks.named("preBuild") { dependsOn(copyRemoteApk) }
