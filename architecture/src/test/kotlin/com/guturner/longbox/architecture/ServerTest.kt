package com.guturner.longbox.architecture

import com.tngtech.archunit.lang.syntax.ArchRuleDefinition.classes
import com.tngtech.archunit.lang.syntax.ArchRuleDefinition.noClasses
import kotlin.test.Test

/** The server's layers within each feature: rest, then services and consumers, then persistence. */
class ServerTest {

    @Test
    fun testRoutesGoThroughServices() {
        // Then
        noClasses().that().resideInAPackage("com.guturner.longbox.server..rest..")
            .should().dependOnClassesThat().resideInAnyPackage("com.guturner.longbox.server..persistence..", "com.guturner.longbox.server..clients..")
            .check(longboxClasses)
    }

    @Test
    fun testOnlyRoutesDependOnRoutes() {
        // Then
        noClasses().that().resideInAPackage(SERVER).and().resideOutsideOfPackage("com.guturner.longbox.server..rest..")
            .and().resideOutsideOfPackage("com.guturner.longbox.server")
            .should().dependOnClassesThat().resideInAPackage("com.guturner.longbox.server..rest..")
            .because("only the composition root wires routes together")
            .check(longboxClasses)
    }

    @Test
    fun testPersistenceKnowsNothingAboveIt() {
        // Then
        noClasses().that().resideInAPackage("com.guturner.longbox.server..persistence..")
            .should().dependOnClassesThat().resideInAnyPackage(
                "com.guturner.longbox.server..services..",
                "com.guturner.longbox.server..consumers..",
                "com.guturner.longbox.server..events..",
            )
            .check(longboxClasses)
    }

    @Test
    fun testMetronClientIsOnlyReachedThroughDomainInterfaces() {
        // Then
        classes().that().resideInAPackage("com.guturner.longbox.server..clients..")
            .should().onlyHaveDependentClassesThat().resideInAnyPackage("com.guturner.longbox.server..clients..", "com.guturner.longbox.server")
            .because("the rest of the server uses the catalog through the domain's repository interfaces")
            .check(longboxClasses)
    }
}
