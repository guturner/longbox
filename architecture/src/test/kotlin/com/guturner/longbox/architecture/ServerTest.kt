package com.guturner.longbox.architecture

import com.tngtech.archunit.lang.syntax.ArchRuleDefinition.classes
import com.tngtech.archunit.lang.syntax.ArchRuleDefinition.noClasses
import kotlin.test.Test

/**
 * The server's layers within each feature: rest, then services and consumers, which declare the stores they need
 * in ports, implemented by persistence (dependency inversion).
 */
class ServerTest {

    @Test
    fun testRoutesGoThroughServices() {
        // Then
        noClasses().that().resideInAPackage("com.guturner.longbox.server..rest..")
            .should().dependOnClassesThat().resideInAnyPackage(
                "com.guturner.longbox.server..persistence..",
                "com.guturner.longbox.server..ports..",
                "com.guturner.longbox.server..clients..",
            )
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
    fun testCatalogAndMarketplaceClientsAreOnlyReachedThroughDomainInterfaces() {
        // Then
        classes().that().resideInAPackage("com.guturner.longbox.server..clients..")
            .should().onlyHaveDependentClassesThat().resideInAnyPackage("com.guturner.longbox.server..clients..", "com.guturner.longbox.server")
            .because("Metron, ComicVine and eBay are wired in the composition root, and the rest of the server uses them through the domain's interfaces")
            .check(longboxClasses)
    }

    @Test
    fun testServicesKnowNothingOfTheWireFormat() {
        // Then
        noClasses().that().resideInAnyPackage("com.guturner.longbox.server..services..", "com.guturner.longbox.server..consumers..")
            .should().dependOnClassesThat().resideInAPackage(CONTRACT)
            .because("routes map the API's DTOs to domain types, so the services work the same whatever the wire format")
            .check(longboxClasses)
    }

    @Test
    fun testTheDatabaseHasItsOwnFormat() {
        // Then
        noClasses().that().resideInAnyPackage("com.guturner.longbox.server..persistence..", "com.guturner.longbox.server..clients..")
            .should().dependOnClassesThat().resideInAPackage(CONTRACT)
            .because("rows saved in the API's format would turn every change to the API into a data migration")
            .check(longboxClasses)
    }

    @Test
    fun testServicesOwnTheirPorts() {
        // Then
        noClasses().that().resideInAnyPackage("com.guturner.longbox.server..services..", "com.guturner.longbox.server..consumers..")
            .should().dependOnClassesThat().resideInAPackage("com.guturner.longbox.server..persistence..")
            .because("the services declare the stores they need in ports, and persistence implements them (dependency inversion)")
            .check(longboxClasses)
    }

    @Test
    fun testPortsKnowNothingOfTheirImplementations() {
        // Then
        noClasses().that().resideInAPackage("com.guturner.longbox.server..ports..")
            .should().dependOnClassesThat().resideInAnyPackage(
                "com.guturner.longbox.server..persistence..",
                "com.guturner.longbox.server..services..",
                "com.guturner.longbox.server..rest..",
            )
            .check(longboxClasses)
    }
}
