package com.guturner.longbox.architecture

import com.tngtech.archunit.base.DescribedPredicate
import com.tngtech.archunit.core.domain.JavaClass
import com.tngtech.archunit.core.domain.JavaClasses
import com.tngtech.archunit.core.importer.ClassFileImporter
import com.tngtech.archunit.core.importer.ImportOption

const val DOMAIN = "com.guturner.longbox.domain.."
const val CONTRACT = "com.guturner.longbox.contract.."
const val DATA = "com.guturner.longbox.data.."
const val PRESENTATION = "com.guturner.longbox.presentation.."
const val UI = "com.guturner.longbox.ui.."
const val SERVER = "com.guturner.longbox.server.."
const val DESKTOP = "com.guturner.longbox.desktop.."

/** The production classes of every module on this classpath; imported once and shared by all the tests. */
val longboxClasses: JavaClasses by lazy {
    ClassFileImporter()
        .withImportOption(ImportOption.DoNotIncludeTests())
        .importPackages("com.guturner.longbox")
}

/**
 * Classes from outside [allowedPackages]. Primitives and arrays are left out: every class uses
 * them, and an array's element type is checked as a dependency of its own.
 */
fun outside(vararg allowedPackages: String): DescribedPredicate<JavaClass> = DescribedPredicate
    .not(JavaClass.Predicates.resideInAnyPackage(*allowedPackages))
    .and(DescribedPredicate.describe("aren't primitives or arrays") { javaClass: JavaClass -> !javaClass.isPrimitive && !javaClass.isArray })
