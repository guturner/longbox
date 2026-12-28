// Tests only, no production code: the apps' own client stack (AppGraph, :shared:data, the outbox, and the screens
// themselves) against the whole server (Application.module) and a real Postgres, in one JVM. Only Google, Metron and
// eBay are stood in for. Tests on either side stand in for the other; these are where a path, status code or JSON field the
// two disagree on shows up, and where a screen is used the way a person uses it.
plugins {
    alias(libs.plugins.kotlin.jvm)
    alias(libs.plugins.compose.compiler) // the journeys set Compose content
    alias(libs.plugins.compose.multiplatform)
    alias(libs.plugins.kover)
}

kotlin { jvmToolchain(21) }

dependencies {
    testImplementation(project(":server"))
    testImplementation(testFixtures(project(":server")))
    testImplementation(project(":shared:ui")) // AppGraph, the client composition root, and LongboxApp

    testImplementation(project(":shared:testing")) // the contract BoxesAgainstServerTest holds the real repository to

    testImplementation(kotlin("test"))
    testImplementation(libs.kotlinx.coroutines.test)
    testImplementation(libs.ktor.server.test.host)
    testImplementation(libs.ktor.client.mock) // the devices' network, which comes and goes
    testImplementation(libs.ktor.server.netty) // the UI journeys' server, on a real port
    testImplementation(libs.ktor.client.okhttp)

    // The screens run as the desktop app runs them: Skia for this OS, and Dispatchers.Main on Swing.
    testImplementation(compose.desktop.currentOs)
    testImplementation(libs.compose.ui.test)
    testImplementation(libs.kotlinx.coroutines.swing)
    testImplementation(libs.lifecycle.viewmodel.compose)
    testImplementation(libs.lifecycle.runtime.compose)
    testImplementation(libs.zxing.core) // the test platform's QR labels
}
