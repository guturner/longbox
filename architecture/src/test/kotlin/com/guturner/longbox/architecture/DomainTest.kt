package com.guturner.longbox.architecture

import com.tngtech.archunit.lang.syntax.ArchRuleDefinition.classes
import com.tngtech.archunit.lang.syntax.ArchRuleDefinition.noClasses
import kotlin.test.Test

/** The innermost ring: entities and use cases in plain Kotlin, with repository interfaces for the outside to implement. */
class DomainTest {

    @Test
    fun testDomainIsPlainKotlin() {
        // Then
        noClasses().that().resideInAPackage(DOMAIN)
            .should().dependOnClassesThat(outside(DOMAIN, "kotlin..", "kotlinx.coroutines..", "java..", "org.jetbrains.annotations.."))
            .because("the domain uses no frameworks, so any of them can be swapped out around it")
            .check(longboxClasses)
    }

    @Test
    fun testRepositoriesAreInterfaces() {
        // Then
        classes().that().resideInAPackage("com.guturner.longbox.domain..repositories..").and().areTopLevelClasses()
            .should().beInterfaces()
            .andShould().haveSimpleNameEndingWith("Repository")
            .because("the domain declares what it needs and the data layer and server implement it")
            .check(longboxClasses)
    }

    @Test
    fun testUseCasesAreNamedUseCase() {
        // Then
        classes().that().resideInAPackage("com.guturner.longbox.domain..usecases..").and().areTopLevelClasses()
            .should().haveSimpleNameEndingWith("UseCase")
            .check(longboxClasses)
    }

    @Test
    fun testOnlyUseCasesDependOnUseCases() {
        // Then
        noClasses().that().resideInAPackage(DOMAIN).and().resideOutsideOfPackage("com.guturner.longbox.domain..usecases..")
            .should().dependOnClassesThat().resideInAPackage("com.guturner.longbox.domain..usecases..")
            .check(longboxClasses)
    }

    @Test
    fun testEntitiesKnowNothingOfRepositories() {
        // Then
        noClasses()
            .that().resideInAnyPackage(
                "com.guturner.longbox.domain..entities..",
                "com.guturner.longbox.domain..constants..",
                "com.guturner.longbox.domain..results..",
                "com.guturner.longbox.domain.common..",
            )
            .should().dependOnClassesThat().resideInAPackage("com.guturner.longbox.domain..repositories..")
            .check(longboxClasses)
    }

    @Test
    fun testDomainHasNoMutableGlobalsOrDispatchers() {
        // Then: Flow and suspend functions only; who holds state and on which thread is the outer rings' choice
        noClasses().that().resideInAPackage(DOMAIN)
            .and().resideOutsideOfPackage("com.guturner.longbox.domain.logging..")
            .should().dependOnClassesThat().haveFullyQualifiedName("kotlinx.coroutines.flow.MutableStateFlow")
            .orShould().dependOnClassesThat().haveFullyQualifiedName("kotlinx.coroutines.flow.MutableSharedFlow")
            .orShould().dependOnClassesThat().haveFullyQualifiedName("kotlinx.coroutines.Dispatchers")
            .orShould().dependOnClassesThat().haveFullyQualifiedName("kotlinx.coroutines.GlobalScope")
            .because("AppLogger (domain.logging) is the one known exception, to move out of the domain")
            .check(longboxClasses)
    }
}
