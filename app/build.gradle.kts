import com.android.build.api.artifact.SingleArtifact

plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.compose)
}

android {
    namespace = "app.lipstick.tryon"
    compileSdk = 37
    buildToolsVersion = "36.0.0"

    defaultConfig {
        applicationId = "app.lipstick.tryon"
        minSdk = 28 // required by MediaPipe
        targetSdk = 36
        versionCode = 1
        versionName = "0.1.0"
        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
        // 64-bit phones only, which keeps the APK small. Add "x86_64" to use an emulator.
        ndk { abiFilters += "arm64-v8a" }
    }

    // The phone tests use the debug build. With -PtestRelease they check the shrunken one instead.
    val testRelease = providers.gradleProperty("testRelease").isPresent
    if (testRelease) testBuildType = "release"

    buildTypes {
        release {
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
            if (testRelease) proguardFile("proguard-test-rules.pro")
            // Personal installs only. A store release needs its own signing key.
            signingConfig = signingConfigs.getByName("debug")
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

    // Lets the PC tests run code that writes to Android's log.
    testOptions { unitTests.isReturnDefaultValues = true }

    // Stored uncompressed, because the app reads the models straight from its APK.
    androidResources { noCompress += listOf("task", "tflite") }

    // Compressed libraries make the file to share much smaller. Android unpacks them when installing.
    packaging { jniLibs.useLegacyPackaging = true }
}

dependencies {
    implementation(libs.camera.camera2)
    implementation(libs.camera.lifecycle)
    implementation(platform(libs.compose.bom))
    implementation(libs.compose.ui)
    implementation(libs.compose.material3)
    implementation(libs.activity.compose)
    implementation(libs.lifecycle.runtime.compose)
    implementation(libs.mediapipe.vision) {
        // LiteRT can download models through Google Play in the background. Our model ships in the app.
        exclude(group = "com.google.android.play", module = "asset-delivery")
        exclude(group = "com.google.android.play", module = "ai-delivery")
        exclude(group = "androidx.work")
    }
    testImplementation(libs.junit)
    androidTestImplementation(libs.androidx.test.runner)
    androidTestImplementation(libs.androidx.test.junit)
}

/** Fails the build if any library brings network access or background work back into the app. */
abstract class VerifyOfflineTask : DefaultTask() {
    @get:InputFile
    abstract val manifest: RegularFileProperty

    @TaskAction
    fun verify() {
        val text = manifest.get().asFile.readText()
        val found = listOf(
            "android.permission.INTERNET",
            "android.permission.ACCESS_NETWORK_STATE",
            "CctBackendFactory",
            "android.permission.FOREGROUND_SERVICE",
            "android.permission.RECEIVE_BOOT_COMPLETED",
            "android.permission.WAKE_LOCK",
        ).filter { it in text }
        check(found.isEmpty()) { "The app must stay offline and idle when closed, but the merged manifest contains $found" }
    }
}

androidComponents {
    onVariants { variant ->
        val name = variant.name.replaceFirstChar(Char::uppercase)
        val verify = tasks.register<VerifyOfflineTask>("verifyOffline$name") {
            manifest.set(variant.artifacts.get(SingleArtifact.MERGED_MANIFEST))
        }
        tasks.matching { it.name == "assemble$name" }.configureEach { dependsOn(verify) }
    }
}
