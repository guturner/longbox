plugins {
    alias(libs.plugins.kotlin.multiplatform)
    alias(libs.plugins.compose.multiplatform)
    alias(libs.plugins.compose.compiler)
}

val webVersion = System.getenv("WEB_VERSION") ?: "0.1.0"

// Write Version.kt at configuration time, as :desktopApp does.
val versionKtFile = layout.buildDirectory.file("generated/kotlin/com/guturner/longbox/web/Version.kt").get().asFile
versionKtFile.parentFile.mkdirs()
versionKtFile.writeText("package com.guturner.longbox.web\n\ninternal const val APP_VERSION = \"$webVersion\"\n")

kotlin {
    @OptIn(org.jetbrains.kotlin.gradle.ExperimentalWasmDsl::class)
    wasmJs {
        outputModuleName.set("longbox")
        browser {
            commonWebpackConfig { outputFileName = "longbox.js" }
        }
        binaries.executable()
    }

    sourceSets {
        named("wasmJsMain") {
            kotlin.srcDir(layout.buildDirectory.dir("generated/kotlin"))
            dependencies {
                implementation(project(":shared:ui"))
                implementation(libs.compose.ui)
                implementation(libs.ktor.client.js)
            }
        }
    }
}
