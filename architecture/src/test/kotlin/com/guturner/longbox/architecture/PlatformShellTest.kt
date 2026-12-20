package com.guturner.longbox.architecture

import com.tngtech.archunit.lang.syntax.ArchRuleDefinition.noClasses
import java.io.File
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/**
 * The app shells (Android, desktop, web) only hand AppGraph what their platform has: an HTTP engine, storage,
 * sign-in. They never reach the repositories, the wire format or the server behind it.
 */
class PlatformShellTest {

    private val shells = arrayOf(ANDROID, DESKTOP, "com.guturner.longbox.web..")
    private val offLimits = arrayOf("com.guturner.longbox.data..repositories..", "com.guturner.longbox.data..clients..", CONTRACT, SERVER)

    @Test
    fun testTheAndroidAppIsImported() {
        // Then: imported from its build directory, so a moved directory fails here instead of passing every rule on nothing
        assertTrue(longboxClasses.containPackage(ANDROID.removeSuffix("..")), "Nothing imported from $androidClassesDir")
    }

    @Test
    fun testShellsOnlyProvideThePlatform() {
        // Then
        noClasses().that().resideInAnyPackage(*shells)
            .should().dependOnClassesThat().resideInAnyPackage(*offLimits)
            .because("AppGraph is the client composition root; the shells give it the platform's engine, storage and sign-in")
            .check(longboxClasses)
    }

    @Test
    fun testTheWebAppOnlyProvidesThePlatform() {
        // Given: Kotlin/Wasm leaves no bytecode to import, so its imports are read from the source
        val sources = File(checkNotNull(System.getProperty("longbox.webSources")))
        val imports = sources.walkTopDown().filter { it.extension == "kt" }
            .flatMap { file -> file.readLines().filter { it.startsWith("import com.guturner.longbox.") }.map { file.name to it.removePrefix("import ") } }
            .toList()

        // Then
        assertTrue(imports.isNotEmpty(), "No web sources read from $sources")
        val reaching = imports.filter { (_, name) -> offLimits.any { pattern -> name.matchesPackage(pattern) } }
        assertEquals(emptyList(), reaching, "the web app reaches past AppGraph")
    }

    /** An ArchUnit-style package pattern ("a.b..c..") against a class name, for the few the web test needs. */
    private fun String.matchesPackage(pattern: String): Boolean {
        val regex = pattern.removeSuffix("..").split("..").joinToString("""\.(?:[a-z0-9]+\.)*""") { Regex.escape(it) }
        return Regex("^$regex\\..*").matches(this)
    }
}
