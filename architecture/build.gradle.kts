plugins {
    alias(libs.plugins.kotlin.jvm)
}

kotlin { jvmToolchain(21) }

// Only tests: they import the compiled classes of every JVM-built module and check the Clean
// Architecture rules against them. Android- and web-only code (androidApp, webApp) isn't on a JVM
// classpath, so the desktop app stands in for the client composition roots.
dependencies {
    testImplementation(project(":shared:domain"))
    testImplementation(project(":shared:contract"))
    testImplementation(project(":shared:data"))
    testImplementation(project(":shared:presentation"))
    testImplementation(project(":shared:ui"))
    testImplementation(project(":desktopApp"))
    testImplementation(project(":server"))

    testImplementation(kotlin("test"))
    testImplementation(libs.archunit)
}
