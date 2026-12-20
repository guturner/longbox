package com.guturner.longbox.architecture

import com.tngtech.archunit.base.DescribedPredicate
import com.tngtech.archunit.core.domain.JavaClass
import com.tngtech.archunit.core.domain.JavaClasses
import com.tngtech.archunit.core.importer.ClassFileImporter
import com.tngtech.archunit.core.importer.ImportOption
import com.tngtech.archunit.core.importer.Location
import com.tngtech.archunit.core.importer.Locations
import java.nio.file.Path
import java.nio.file.Paths

const val DOMAIN = "com.guturner.longbox.domain.."
const val CONTRACT = "com.guturner.longbox.contract.."
const val DATA = "com.guturner.longbox.data.."
const val PRESENTATION = "com.guturner.longbox.presentation.."
const val UI = "com.guturner.longbox.ui.."
const val SERVER = "com.guturner.longbox.server.."
const val DESKTOP = "com.guturner.longbox.desktop.."
const val ANDROID = "com.guturner.longbox.android.."

/** Where the build put the Android app's compiled classes (see build.gradle.kts). */
val androidClassesDir: Path = Paths.get(
    checkNotNull(System.getProperty("longbox.androidClasses")) {
        "Run through Gradle, which compiles the Android app first"
    },
)

/**
 * The production classes of every module on this classpath, and of the Android app from its build directory;
 * imported once and shared by all the tests.
 */
val longboxClasses: JavaClasses by lazy {
    ClassFileImporter()
        .withImportOption(ImportOption.DoNotIncludeTests())
        .importLocations(Locations.ofPackage("com.guturner.longbox") + Location.of(androidClassesDir))
}

/**
 * Classes from outside [allowedPackages]. Primitives and arrays are left out: every class uses
 * them, and an array's element type is checked as a dependency of its own.
 */
fun outside(vararg allowedPackages: String): DescribedPredicate<JavaClass> = DescribedPredicate
    .not(JavaClass.Predicates.resideInAnyPackage(*allowedPackages))
    .and(DescribedPredicate.describe("aren't primitives or arrays") { javaClass: JavaClass -> !javaClass.isPrimitive && !javaClass.isArray })
