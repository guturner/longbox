// What the client modules' tests share: in-memory repositories, and the contract that keeps the container one behaving
// like the real thing. Only ever a test dependency, and not measured by coverage. It's a module because Kotlin
// Multiplatform has no test fixtures, and the contract has to run in modules that can't see each other's tests.
plugins {
    alias(libs.plugins.kotlin.multiplatform)
    alias(libs.plugins.android.kmp.library)
}

kotlin {
    jvmToolchain(21)

    android {
        namespace = "com.guturner.longbox.testing"
        compileSdk = 37
        minSdk = 28
    }
    jvm()
    @OptIn(org.jetbrains.kotlin.gradle.ExperimentalWasmDsl::class)
    wasmJs { browser() }

    sourceSets {
        commonMain.dependencies {
            api(project(":shared:domain"))
            api(kotlin("test"))
            api(libs.kotlinx.coroutines.test)
        }
        jvmMain.dependencies { api(kotlin("test-junit")) } // what @Test in the contract is on the JVM
        androidMain.dependencies { api(kotlin("test-junit")) }
    }
}
