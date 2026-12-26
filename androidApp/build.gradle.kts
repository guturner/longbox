import java.util.Properties
import java.util.zip.ZipFile

plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.compose.compiler)
    // Measures local unit tests (src/test) only; on-device tests can't be instrumented by Kover.
    alias(libs.plugins.kover)
}

// local.properties is gitignored — safe place for the dev machine's LAN IP.
val localProps = Properties().also { props ->
    rootProject.file("local.properties").takeIf { it.exists() }?.inputStream()?.use { props.load(it) }
}

android {
    namespace = "com.guturner.longbox.android"
    compileSdk = 37

    // CI sets ANDROID_KEYSTORE_PATH; local debug builds use the default debug signing.
    signingConfigs {
        create("release") {
            val keystorePath = System.getenv("ANDROID_KEYSTORE_PATH")
            if (keystorePath != null) {
                storeFile = file(keystorePath)
                storePassword = System.getenv("ANDROID_KEYSTORE_PASSWORD")
                keyAlias = System.getenv("ANDROID_KEY_ALIAS")
                keyPassword = System.getenv("ANDROID_KEY_PASSWORD")
            }
        }
    }

    defaultConfig {
        applicationId = "com.guturner.longbox"
        minSdk = 28
        targetSdk = 37
        versionCode = System.getenv("ANDROID_VERSION_CODE")?.toIntOrNull() ?: 1
        versionName = System.getenv("ANDROID_VERSION_NAME") ?: "0.1.0"

        // Not secrets: OAuth client ids are public identifiers (RFC 8252 §8.5).
        buildConfigField("String", "GOOGLE_WEB_CLIENT_ID", "\"${providers.gradleProperty("longbox.googleWebClientId").getOrElse("")}\"")
    }

    buildFeatures {
        compose = true
        buildConfig = true
    }

    buildTypes {
        // Debug always targets the local dev server. URL comes from local.properties
        // (longbox.serverUrl) so each dev machine can set its own LAN IP without touching VCS.
        debug {
            val localUrl = localProps.getProperty("longbox.serverUrl", "http://192.168.1.236:8080")
            buildConfigField("String", "LONGBOX_SERVER_URL", "\"$localUrl\"")
        }
        // Release always targets production — hard-coded so test data can never reach prod.
        release {
            buildConfigField("String", "LONGBOX_SERVER_URL", "\"https://oraclenas.tailb0675e.ts.net\"")
            isMinifyEnabled = true
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"))
            if (System.getenv("ANDROID_KEYSTORE_PATH") != null && System.getenv("ANDROID_KEYSTORE_PASSWORD") != null) {
                signingConfig = signingConfigs.getByName("release")
            }
        }
    }

    // Robolectric reads the merged manifest and resources, so the app's own composables and drawing run in unit tests.
    testOptions { unitTests.isIncludeAndroidResources = true }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_21
        targetCompatibility = JavaVersion.VERSION_21
    }

    // shared:ui's commonMain Compose resources assembled with the namespace prefix the CMP runtime
    // expects. Required because com.android.kotlin.multiplatform.library doesn't wire them into
    // the asset pipeline (see shared/ui/build.gradle.kts: assembleAndroidMainComposeResources).
    sourceSets["main"].assets.directories.add(
        "../shared/ui/build/generated/compose/resourceGenerator/assembledResources/androidMain",
    )
}

// Ensure the resource assembly runs before any Android task that reads the assets source set
// (merge assets, lint model generation, lint analysis, etc.).
tasks.named("preBuild") {
    dependsOn(":shared:ui:assembleAndroidMainComposeResources")
}

// Verify that the debug APK contains the CMP resources assembled above.
// Guards against regressions where the packaging pipeline stops including them.
// Run explicitly: ./gradlew :androidApp:verifyApkComposeResources
tasks.register("verifyApkComposeResources") {
    dependsOn("assembleDebug")
    val apk = layout.buildDirectory.file("outputs/apk/debug/androidApp-debug.apk")
    inputs.file(apk)
    doLast {
        val expectedEntries = listOf(
            "assets/composeResources/longbox.shared.ui.generated.resources/drawable/longbox_logo.png",
        )
        ZipFile(apk.get().asFile).use { zip ->
            for (entry in expectedEntries) {
                requireNotNull(zip.getEntry(entry)) {
                    "Compose resource missing from APK: $entry\n" +
                        "Check assembleAndroidMainComposeResources in shared/ui/build.gradle.kts " +
                        "and the sourceSets[\"main\"].assets.srcDirs wiring in androidApp/build.gradle.kts."
                }
            }
        }
        logger.lifecycle("APK resource check passed: ${expectedEntries.size} entries verified.")
    }
}

kotlin { jvmToolchain(21) }

dependencies {
    implementation(project(":shared:ui"))
    implementation(libs.androidx.activity.compose)
    implementation(libs.androidx.fragment)
    implementation(libs.lifecycle.runtime.compose) // LocalLifecycleOwner for CameraX binding
    implementation(libs.ktor.client.okhttp)
    debugImplementation(libs.okhttp.logging)

    implementation(libs.camerax.camera2)
    implementation(libs.camerax.lifecycle)
    implementation(libs.camerax.view)
    // ZXing reads the EAN-5 add-on; ML Kit's barcode API does not list add-ons among its formats.
    implementation(libs.zxing.core)

    implementation(libs.androidx.credentials)
    implementation(libs.androidx.credentials.play)
    implementation(libs.googleid)

    testImplementation(libs.kotlin.test.junit)
    testImplementation(libs.robolectric)
    testImplementation(libs.androidx.compose.ui.test.junit4)
    // The empty activity Compose's test rule hosts composables in. Debug builds only, as Compose's testing guide sets
    // it up, so release APKs never carry it.
    debugImplementation(libs.androidx.compose.ui.test.manifest)
}
