plugins {
    alias(libs.plugins.kotlin.jvm)
}

kotlin { jvmToolchain(21) }

// Only tests: they import the compiled classes of every JVM-built module and check the Clean
// Architecture rules against them. The Android app isn't on a JVM classpath, so its compiled classes
// are imported from its build directory (below). The web app compiles to Wasm, with no bytecode to
// import, so PlatformShellTest checks its imports in the source instead.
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

// The Android app's compiled Kotlin, imported by path (see Fixtures.kt). AGP's directory, not an API: if it
// moves, testAndroidAppIsImported fails rather than every Android rule passing on nothing.
val androidClasses = rootProject.layout.projectDirectory.dir("androidApp/build/intermediates/built_in_kotlinc/debug/compileDebugKotlin/classes")
val webSources = rootProject.layout.projectDirectory.dir("webApp/src")

// Every module's tests, read as source: ArchUnit only sees the code they test.
val testSources = fileTree(rootProject.layout.projectDirectory) {
    include("**/src/test/**/*.kt", "**/src/testFixtures/**/*.kt", "**/src/*Test/**/*.kt", "shared/testing/src/**/*.kt")
    exclude("**/build/**")
}

tasks.test {
    dependsOn(":androidApp:compileDebugKotlin")
    inputs.dir(androidClasses).withPathSensitivity(PathSensitivity.RELATIVE)
    inputs.dir(webSources).withPathSensitivity(PathSensitivity.RELATIVE)
    inputs.files(testSources).withPathSensitivity(PathSensitivity.RELATIVE)
    systemProperty("longbox.androidClasses", androidClasses.asFile.absolutePath)
    systemProperty("longbox.webSources", webSources.asFile.absolutePath)
    systemProperty("longbox.testSources", rootProject.layout.projectDirectory.asFile.absolutePath)
}
