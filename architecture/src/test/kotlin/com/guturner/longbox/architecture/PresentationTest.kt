package com.guturner.longbox.architecture

import com.tngtech.archunit.base.DescribedPredicate
import com.tngtech.archunit.core.domain.JavaMethodCall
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

    @Test
    fun testViewModelsChangeDataOnlyThroughUseCases() {
        // Then: they may read a repository (observe, refresh, search, find...), but every change is a use case
        val reads = Regex("^(observe|refresh|search|find|is|cached|preferred|get)[A-Za-z]*$|^[a-z][A-Za-z]*Link$")
        noClasses().that().resideInAPackage("com.guturner.longbox.presentation..views..")
            .should().callMethodWhere(
                DescribedPredicate.describe("a repository method that changes data") { call: JavaMethodCall ->
                    call.targetOwner.packageName.matches(Regex("""com\.guturner\.longbox\.domain\..*\.repositories""")) && !reads.matches(call.sourceName())
                },
            )
            .because("a use case is where a change's rules live, so the apps and any later client share them")
            .check(longboxClasses)
    }

    /** The method's name in the source: Kotlin adds "-hash" for value-class parameters and "$default" for default arguments. */
    private fun JavaMethodCall.sourceName(): String = name.substringBefore('-').substringBefore('$')
}
