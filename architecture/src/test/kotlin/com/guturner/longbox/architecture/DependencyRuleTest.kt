package com.guturner.longbox.architecture

import com.tngtech.archunit.library.Architectures.layeredArchitecture
import com.tngtech.archunit.library.dependencies.SlicesRuleDefinition.slices
import kotlin.test.Test
import kotlin.test.assertTrue

/** The Dependency Rule between modules, and between features within a module. */
class DependencyRuleTest {

    @Test
    fun testEveryLayerIsImported() {
        // Then: an empty import would let every rule pass without checking anything
        for (layer in listOf(DOMAIN, CONTRACT, DATA, PRESENTATION, UI, SERVER, DESKTOP, ANDROID)) {
            assertTrue(longboxClasses.containPackage(layer.removeSuffix("..")), "Nothing imported from $layer")
        }
    }

    @Test
    fun testLayersOnlyDependInward() {
        // Then
        layeredArchitecture()
            .consideringOnlyDependenciesInLayers()
            .layer("Domain").definedBy(DOMAIN)
            .layer("Contract").definedBy(CONTRACT)
            .layer("Data").definedBy(DATA)
            .layer("Presentation").definedBy(PRESENTATION)
            .layer("UI").definedBy(UI)
            .layer("Server").definedBy(SERVER)
            .layer("Desktop").definedBy(DESKTOP)
            .layer("Android").definedBy(ANDROID)
            .whereLayer("Domain").mayNotAccessAnyLayer()
            .whereLayer("Contract").mayOnlyAccessLayers("Domain")
            .whereLayer("Data").mayOnlyAccessLayers("Contract", "Domain")
            .whereLayer("Presentation").mayOnlyAccessLayers("Domain")
            .whereLayer("UI").mayOnlyAccessLayers("Presentation", "Data", "Domain")
            .whereLayer("Server").mayOnlyAccessLayers("Contract", "Domain")
            .whereLayer("Desktop").mayOnlyAccessLayers("UI", "Presentation", "Data", "Domain")
            .whereLayer("Android").mayOnlyAccessLayers("UI", "Presentation", "Data", "Domain")
            .check(longboxClasses)
    }

    @Test
    fun testFeaturesDoNotDependOnEachOtherInCycles() {
        // Then: e.g. domain.sorting may use domain.collecting, but then never the other way round
        slices()
            .matching("com.guturner.longbox.(*).(*)..")
            .namingSlices("$1.$2")
            .should().beFreeOfCycles()
            .because("each feature should be removable or changeable without untangling the others")
            .check(longboxClasses)
    }
}
