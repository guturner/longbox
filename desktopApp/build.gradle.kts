plugins {
    alias(libs.plugins.kotlin.multiplatform)
    alias(libs.plugins.compose.multiplatform)
    alias(libs.plugins.compose.compiler)
    alias(libs.plugins.kover)
}

val desktopVersion = System.getenv("DESKTOP_VERSION") ?: "0.1.0"
val desktopVendor = "Guy Turner"

// Write Version.kt at configuration time — simpler than a task and avoids config-cache issues.
val versionKtFile = layout.buildDirectory.file("generated/kotlin/com/guturner/longbox/desktop/Version.kt").get().asFile
versionKtFile.parentFile.mkdirs()
versionKtFile.writeText("package com.guturner.longbox.desktop\n\ninternal const val APP_VERSION = \"$desktopVersion\"\n")

kotlin {
    jvmToolchain(21)
    jvm("desktop")

    sourceSets {
        named("desktopMain") {
            kotlin.srcDir(layout.buildDirectory.dir("generated/kotlin"))
            dependencies {
                implementation(project(":shared:ui"))
                implementation(compose.desktop.currentOs)
                implementation(libs.kotlinx.coroutines.swing)
                implementation(libs.ktor.client.okhttp)
                implementation(libs.java.keyring) // Windows Credential Manager
                implementation(libs.lifecycle.viewmodel.compose)
                implementation(libs.zxing.core) // QR code generation for container labels
            }
        }
        named("desktopTest") {
            dependencies {
                implementation(kotlin("test"))
                implementation(libs.compose.ui.test)
                implementation(libs.kotlinx.coroutines.test)
                implementation(libs.ktor.client.mock) // Google's token endpoint, in the loopback sign-in tests
            }
        }
    }
}

compose.desktop {
    application {
        mainClass = "com.guturner.longbox.desktop.MainKt"
        nativeDistributions {
            // No targetFormats: packageInstaller below makes the MSI, from the app image these settings describe.
            modules("jdk.httpserver") // loopback OAuth redirect listener
            packageName = "Longbox"
            packageVersion = desktopVersion
            description = "Longbox" // what Task Manager calls it
            vendor = desktopVendor
            windows {
                iconFile.set(project.file("src/desktopMain/resources/icon.ico"))
            }
        }
    }
}

// ── Windows installer (FEAT-56) ─────────────────────────────────────────────
// Compose's own packageMsi can't make it: it empties jpackage's resource folder on every run, so installer/ would never be
// read, and it goes from jars to MSI in one step, leaving no moment to sign Longbox.exe before it's packed.
//
//   ./gradlew :desktopApp:packageInstaller      builds build/installer/Longbox-<version>.msi (Windows only)
//
// To sign Longbox.exe, run createDistributable, sign it, then packageInstaller with `-x :desktopApp:createDistributable`:
// Gradle would otherwise see the signed file as changed and build it afresh (see .github/workflows/release.yml).
val isWindows = System.getProperty("os.name").startsWith("Windows")

tasks.register<Exec>("packageInstaller") {
    group = "compose desktop"
    description = "Builds the Windows installer, with Longbox's own pages from installer/."
    enabled = isWindows

    val installerDir = layout.projectDirectory.dir("installer").asFile
    val appImage = layout.buildDirectory.dir("compose/binaries/main/app/Longbox").get().asFile
    val outputDir = layout.buildDirectory.dir("installer").get().asFile
    // Compose downloads WiX, unless WIX_PATH says where one is.
    val ownWix = System.getenv("WIX_PATH")
    val wixDir = ownWix ?: rootProject.layout.buildDirectory.dir("wix311").get().asFile.path

    dependsOn("createDistributable")
    if (isWindows && ownWix == null) dependsOn(":unzipWix")
    inputs.dir(installerDir)
    inputs.dir(appImage)
    inputs.property("version", desktopVersion)
    outputs.dir(outputDir)

    // The JDK the app is built with: installer/main.wxs is made from that version's template.
    val jdk = javaToolchains.launcherFor { languageVersion = JavaLanguageVersion.of(21) }
    executable = jdk.get().metadata.installationPath.file("bin/jpackage.exe").asFile.path
    // Windows spells it "Path"; a second variable named "PATH" might not be the one that's read.
    val pathVariable = environment.keys.firstOrNull { it.equals("PATH", ignoreCase = true) } ?: "PATH"
    environment(pathVariable, wixDir + File.pathSeparator + environment[pathVariable])
    environment("LONGBOX_INSTALLER_DIR", installerDir.path) // read by installer/main.wxs

    args("--type", "msi", "--name", "Longbox", "--app-version", desktopVersion, "--vendor", desktopVendor)
    args("--description", "Your comic book collection, on a server you own")
    args("--about-url", "https://github.com/guturner/longbox")
    args("--app-image", appImage.path, "--resource-dir", installerDir.path, "--dest", outputDir.path)
    args("--win-per-user-install") // no admin rights needed
    args("--win-dir-chooser", "--win-menu", "--win-shortcut", "--win-shortcut-prompt")
    // Never change this: it's how Windows knows a new version replaces the old one.
    args("--win-upgrade-uuid", "6f1d3c4e-5c1b-4d8e-9a59-1f0b3b8f2a10")

    doFirst { outputDir.deleteRecursively() } // jpackage won't overwrite an MSI
}
