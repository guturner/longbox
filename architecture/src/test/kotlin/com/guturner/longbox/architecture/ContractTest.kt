package com.guturner.longbox.architecture

import com.tngtech.archunit.lang.syntax.ArchRuleDefinition.classes
import com.tngtech.archunit.lang.syntax.ArchRuleDefinition.noClasses
import kotlin.test.Test

/** The wire format shared by the server and the apps. */
class ContractTest {

    @Test
    fun testContractUsesOnlySerialization() {
        // Then
        noClasses().that().resideInAPackage(CONTRACT)
            .should().dependOnClassesThat(outside(CONTRACT, DOMAIN, "kotlin..", "kotlinx.serialization..", "java..", "org.jetbrains.annotations.."))
            .because("the server and every client share the contract, so it can't bring a client or server framework along")
            .check(longboxClasses)
    }

    @Test
    fun testDtosAreSerializable() {
        // Then
        classes().that().resideInAPackage("com.guturner.longbox.contract..dtos..").and().areTopLevelClasses()
            .should().beAnnotatedWith("kotlinx.serialization.Serializable")
            .check(longboxClasses)
    }

    @Test
    fun testMappersAreNamedMapper() {
        // Then
        classes().that().resideInAPackage("com.guturner.longbox.contract..mappers..").and().areTopLevelClasses()
            .should().haveSimpleNameEndingWith("Mapper")
            .check(longboxClasses)
    }

    @Test
    fun testDtosDoNotDependOnMappers() {
        // Then
        noClasses().that().resideInAPackage("com.guturner.longbox.contract..dtos..")
            .should().dependOnClassesThat().resideInAPackage("com.guturner.longbox.contract..mappers..")
            .check(longboxClasses)
    }

    @Test
    fun testDtosKnowNothingOfTheDomain() {
        // Then: only the mappers see both sides
        noClasses().that().resideInAPackage("com.guturner.longbox.contract..dtos..")
            .should().dependOnClassesThat().resideInAPackage(DOMAIN)
            .because("the wire format mustn't change when an entity does")
            .check(longboxClasses)
    }
}
