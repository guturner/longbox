package com.guturner.longbox.architecture

import com.tngtech.archunit.core.domain.JavaClass
import com.tngtech.archunit.lang.syntax.ArchRuleDefinition.classes
import com.tngtech.archunit.lang.syntax.ArchRuleDefinition.noClasses
import kotlin.test.Test

/** The client adapters: repositories over the Longbox API and on-device storage. */
class DataTest {

    @Test
    fun testRepositoriesImplementDomainRepositories() {
        // Then
        classes().that().resideInAPackage("com.guturner.longbox.data..repositories..").and().haveSimpleNameEndingWith("Repository")
            .should().implement(JavaClass.Predicates.resideInAPackage("com.guturner.longbox.domain..repositories.."))
            .check(longboxClasses)
    }

    @Test
    fun testDataUsesNoUiFramework() {
        // Then
        noClasses().that().resideInAPackage(DATA)
            .should().dependOnClassesThat().resideInAnyPackage("androidx.compose..", "org.jetbrains.compose..", "androidx.lifecycle..")
            .check(longboxClasses)
    }

    @Test
    fun testDomainPortsAreImplementedInRepositoriesPackages() {
        // Then
        noClasses().that().resideInAPackage(DATA).and().resideOutsideOfPackage("com.guturner.longbox.data..repositories..")
            .should().implement(JavaClass.Predicates.resideInAPackage("com.guturner.longbox.domain..repositories.."))
            .because("every adapter for a domain port is found in one place per feature")
            .check(longboxClasses)
    }
}
