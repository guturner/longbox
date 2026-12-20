package com.guturner.longbox.architecture

import com.tngtech.archunit.core.domain.JavaClass
import com.tngtech.archunit.lang.syntax.ArchRuleDefinition.methods
import com.tngtech.archunit.lang.syntax.ArchRuleDefinition.noClasses
import kotlin.test.Test

/** The shared Compose screens. */
class UiTest {

    @Test
    fun testOnlyTheAppGraphReachesTheDataLayer() {
        // Then: screens get repositories as domain interfaces, never as the data classes behind them
        noClasses().that().resideInAPackage(UI).and().haveNameNotMatching("""com\.guturner\.longbox\.ui\.AppGraph(\$.*)?""")
            .should().dependOnClassesThat().resideInAnyPackage(DATA, "io.ktor..")
            .because("AppGraph is the client composition root")
            .check(longboxClasses)
    }

    @Test
    fun testScreensGetViewModelsNotPortsOrUseCases() {
        // Then: AppGraph builds every ViewModel, so a screen never calls a repository or use case itself
        noClasses().that().resideInAPackage(UI).and().haveNameNotMatching("""com\.guturner\.longbox\.ui\.AppGraph(\$.*)?""")
            .should().dependOnClassesThat().resideInAnyPackage("com.guturner.longbox.domain..repositories..", "com.guturner.longbox.domain..usecases..")
            .because("screens are humble views: what they show and do comes through their ViewModels")
            .check(longboxClasses)
    }

    @Test
    fun testTheAppGraphHandsOutNoDataLayerTypes() {
        // Then: a screen calling an AppGraph getter would otherwise hold a data class without importing one
        methods().that().areDeclaredIn("com.guturner.longbox.ui.AppGraph").and().areNotPrivate()
            .should().notHaveRawReturnType(JavaClass.Predicates.resideInAPackage(DATA))
            .because("AppGraph gives the screens ViewModels and the shells domain ports, never the data layer behind them")
            .check(longboxClasses)
    }
}
