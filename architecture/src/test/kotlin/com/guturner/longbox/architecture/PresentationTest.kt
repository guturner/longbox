package com.guturner.longbox.architecture

import com.tngtech.archunit.lang.syntax.ArchRuleDefinition.classes
import com.tngtech.archunit.lang.syntax.ArchRuleDefinition.noClasses
import kotlin.test.Test

/** ViewModels and their UI state: shared by every client, so no Compose and no networking. */
class PresentationTest {

    @Test
    fun testPresentationUsesOnlyViewModelsAndCoroutines() {
        // Then
        noClasses().that().resideInAPackage(PRESENTATION)
            .should().dependOnClassesThat(
                outside(PRESENTATION, DOMAIN, "kotlin..", "kotlinx.coroutines..", "androidx.lifecycle..", "java..", "org.jetbrains.annotations.."),
            )
            .check(longboxClasses)
    }

    @Test
    fun testViewModelsLiveInViewsPackages() {
        // Then
        classes().that().areAssignableTo("androidx.lifecycle.ViewModel").and().resideInAPackage(PRESENTATION)
            .should().resideInAPackage("com.guturner.longbox.presentation..views..")
            .andShould().haveSimpleNameEndingWith("ViewModel")
            .check(longboxClasses)
    }

    @Test
    fun testStatesDoNotDependOnViewModels() {
        // Then
        noClasses().that().resideInAPackage("com.guturner.longbox.presentation..states..")
            .should().dependOnClassesThat().resideInAPackage("com.guturner.longbox.presentation..views..")
            .check(longboxClasses)
    }
}
