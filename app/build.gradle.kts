import com.android.build.api.artifact.SingleArtifact
import java.util.Properties
import java.util.zip.ZipFile

plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.compose)
}

android {
    namespace = "app.lipstick.tryon"
    compileSdk = 37
    buildToolsVersion = "36.0.0"

    defaultConfig {
        applicationId = "io.github.saifullahjalwathee.lipcognito" // can never change after the first release
        minSdk = 28 // required by MediaPipe
        targetSdk = 36
        versionCode = 1
        versionName = "1.0.0"
        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
        // 64-bit phones only, which keeps the APK small. Add "x86_64" to use an emulator.
        ndk { abiFilters += "arm64-v8a" }
    }

    // The release key stays outside the project. Without it, a release is signed with this PC's debug key.
    val signing = Properties().apply {
        val file = File(System.getProperty("user.home"), ".android/lipcognito/signing.properties")
        if (file.exists()) file.inputStream().use(::load)
    }
    if (!signing.isEmpty) {
        signingConfigs.create("release") {
            storeFile = file(signing.getProperty("storeFile"))
            storePassword = signing.getProperty("password")
            keyAlias = signing.getProperty("alias")
            keyPassword = signing.getProperty("password")
        }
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
            // On a line of its own, because F-Droid removes it and signs the app itself.
            val key = signingConfigs.findByName("release") ?: signingConfigs.getByName("debug")
            signingConfig = key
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

    // Leaves out a list of libraries that only Google Play can read. F-Droid does not accept it.
    dependenciesInfo {
        includeInApk = false
        includeInBundle = false
    }

    // Compressed libraries make the file to share much smaller. Android unpacks them when installing.
    packaging { jniLibs.useLegacyPackaging = true }
}

/** Libraries that bring the licences of everything they contain. */
val notices: Configuration by configurations.creating { isTransitive = false }

dependencies {
    notices("com.google.mediapipe:tasks-core:${libs.versions.mediapipe.get()}@aar")
    notices("com.google.ai.edge.litert:litert:${libs.versions.litert.get()}@aar")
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
        // Reports usage to Google. See com.google.android.datatransport in this project's code.
        exclude(group = "com.google.android.datatransport")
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

/** Puts all licences into one text, for the page under Settings. */
abstract class LicencesTask : DefaultTask() {
    @get:InputFiles
    abstract val own: ConfigurableFileCollection

    @get:InputFiles
    abstract val libraries: ConfigurableFileCollection

    @get:OutputDirectory
    abstract val output: DirectoryProperty

    @TaskAction
    fun write() {
        val texts = own.files.map { it.readText() } + libraries.files.map { library ->
            ZipFile(library).use { zip ->
                val notice = checkNotNull(zip.getEntry("META-INF/NOTICE") ?: zip.getEntry("THIRD_PARTY_NOTICE.txt")) {
                    "${library.name} has no licences in it"
                }
                "# ${library.name}\n\n" + zip.getInputStream(notice).reader().readText()
            }
        }
        output.file("licences.txt").get().asFile.writeText(texts.joinToString("\n\n") { it.replace("\r\n", "\n").trim() })
    }
}

androidComponents {
    onVariants { variant ->
        val name = variant.name.replaceFirstChar(Char::uppercase)
        val verify = tasks.register<VerifyOfflineTask>("verifyOffline$name") {
            manifest.set(variant.artifacts.get(SingleArtifact.MERGED_MANIFEST))
        }
        val licences = tasks.register<LicencesTask>("licences$name") {
            own.from(rootProject.file("THIRD_PARTY.md"), rootProject.file("LICENSE"))
            libraries.from(notices)
        }
        variant.sources.assets?.addGeneratedSourceDirectory(licences, LicencesTask::output)
        tasks.matching { it.name == "assemble$name" }.configureEach { dependsOn(verify) }
    }
}
