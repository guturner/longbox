// Shared Compose Multiplatform UI for Android, Windows (JVM desktop) and Web (Wasm).
plugins {
    alias(libs.plugins.kotlin.multiplatform)
    alias(libs.plugins.android.kmp.library)
    alias(libs.plugins.compose.multiplatform)
    alias(libs.plugins.compose.compiler)
    alias(libs.plugins.kotlin.serialization) // type-safe navigation routes
    alias(libs.plugins.kover) // per-module report only; not in the root (Codecov) aggregate
}

kotlin {
    jvmToolchain(21)

    android {
        namespace = "com.guturner.longbox.ui"
        compileSdk = 37
        minSdk = 28
    }
    jvm("desktop")
    @OptIn(org.jetbrains.kotlin.gradle.ExperimentalWasmDsl::class)
    wasmJs { browser() }

    sourceSets {
        commonMain.dependencies {
            api(project(":shared:presentation"))
            api(project(":shared:data")) // only AppGraph (the client composition root) touches it

            api(libs.compose.runtime)
            api(libs.compose.foundation)
            api(libs.compose.material3)
            api(libs.compose.material.icons.extended)
            api(libs.compose.ui)

            implementation(libs.lifecycle.viewmodel.compose)
            implementation(libs.lifecycle.runtime.compose)
            implementation(libs.navigation.compose)
            implementation(libs.coil.compose)
            implementation(libs.coil.network.ktor3)
            implementation(libs.kotlinx.serialization.json)
            implementation(libs.compose.components.resources)
        }
        // Compose UI tests run on the desktop JVM target, which needs Skia for the current OS.
        named("desktopTest") {
            dependencies {
                implementation(kotlin("test"))
                implementation(libs.compose.ui.test)
                implementation(compose.desktop.currentOs)
                // Dispatchers.Main for the view models screens are tested with, as the desktop app has.
                implementation(libs.kotlinx.coroutines.swing)
            }
        }
    }
}

// com.android.kotlin.multiplatform.library does not wire commonMain Compose resources into the
// Android AAR asset pipeline — CopyResourcesToAndroidAssetsTask has an unconfigured outputDirectory
// for this plugin combination. This task bridges the gap: it assembles commonMain resources into
// the namespace-qualified path the CMP runtime expects. androidApp picks up the output as assets.
tasks.register<Sync>("assembleAndroidMainComposeResources") {
    from(layout.buildDirectory.dir("generated/compose/resourceGenerator/preparedResources/commonMain/composeResources"))
    into(layout.buildDirectory.dir("generated/compose/resourceGenerator/assembledResources/androidMain/composeResources/longbox.shared.ui.generated.resources"))
    dependsOn("prepareComposeResourcesTaskForCommonMain")
}

// Compose UI tests run only on the desktop target (above); :webApp is the wasm executable.
tasks.matching { it.name == "checkComposeUiTestConfigurationForWasmJs" }
    .configureEach { enabled = false }
