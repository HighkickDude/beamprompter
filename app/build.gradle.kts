import java.util.Properties

plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
    id("org.jetbrains.kotlin.plugin.compose")
}

// The cloud build passes its run number, so every published build is newer than the last.
val buildNumber = System.getenv("BUILD_NUMBER")?.toIntOrNull() ?: 1
val githubRepo = System.getenv("GITHUB_REPOSITORY") ?: "HighkickDude/beamprompter"

// Updates only install over a build signed with the same key. The cloud build gets the key from
// repository secrets; locally it's read from keystore/keystore.properties (not in git).
val keystoreProps = Properties().apply {
    rootProject.file("keystore/keystore.properties").takeIf { it.exists() }?.inputStream()?.use { load(it) }
}
val keystorePath = System.getenv("BEAM_KEYSTORE_FILE") ?: keystoreProps.getProperty("storeFile")?.let { rootProject.file("keystore/$it").path }
val keystorePassword = System.getenv("BEAM_KEYSTORE_PASSWORD") ?: keystoreProps.getProperty("storePassword")
val keyAliasName = System.getenv("BEAM_KEY_ALIAS") ?: keystoreProps.getProperty("keyAlias")
val hasReleaseKey = keystorePath != null && file(keystorePath).exists() && keystorePassword != null && keyAliasName != null

android {
    namespace = "com.beamprompter"
    compileSdk = 35

    defaultConfig {
        applicationId = "com.beamprompter"
        minSdk = 26
        targetSdk = 35
        versionCode = buildNumber
        versionName = "1.0.$buildNumber"
        buildConfigField("String", "GITHUB_REPO", "\"$githubRepo\"")

        ndk {
            // Galaxy Tab S8+ (Snapdragon 8 Gen 1) is 64-bit ARM; this keeps the other ABIs out of the APK.
            abiFilters += listOf("arm64-v8a")
        }
    }

    signingConfigs {
        if (hasReleaseKey) {
            create("beam") {
                storeFile = file(keystorePath!!)
                storePassword = keystorePassword
                keyAlias = keyAliasName
                keyPassword = System.getenv("BEAM_KEY_PASSWORD") ?: keystoreProps.getProperty("keyPassword") ?: keystorePassword
            }
        }
    }

    buildTypes {
        release {
            // Off: sherpa-onnx's Kotlin classes are reached from native code and must keep their names.
            isMinifyEnabled = false
            signingConfig = if (hasReleaseKey) signingConfigs.getByName("beam") else signingConfigs.getByName("debug")
        }
    }

    androidResources {
        // If a model is bundled (local builds), store it uncompressed so it loads straight from the APK.
        noCompress += listOf("onnx", "txt")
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
    testOptions {
        unitTests.isReturnDefaultValues = true
    }
}

dependencies {
    // Fetched by scripts/fetch-deps.sh (the cloud build runs it for you).
    implementation(files("libs/sherpa-onnx.aar"))

    implementation(platform("androidx.compose:compose-bom:2025.01.00"))
    implementation("androidx.compose.ui:ui")
    implementation("androidx.compose.ui:ui-graphics")
    implementation("androidx.compose.material3:material3")
    implementation("androidx.compose.material:material-icons-extended")
    implementation("androidx.activity:activity-compose:1.10.0")
    implementation("androidx.lifecycle:lifecycle-viewmodel-compose:2.8.7")
    implementation("androidx.lifecycle:lifecycle-runtime-compose:2.8.7")
    implementation("androidx.core:core-ktx:1.15.0")
    val cameraVersion = "1.4.2"
    implementation("androidx.camera:camera-camera2:$cameraVersion")
    implementation("androidx.camera:camera-lifecycle:$cameraVersion")
    implementation("androidx.camera:camera-video:$cameraVersion")
    implementation("androidx.camera:camera-view:$cameraVersion")
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-android:1.9.0")

    testImplementation("junit:junit:4.13.2")
    // The real org.json, so JSON parsing can be unit tested off-device.
    testImplementation("org.json:json:20240303")
}
