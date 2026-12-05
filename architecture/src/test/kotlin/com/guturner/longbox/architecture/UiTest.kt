package com.guturner.longbox.architecture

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
}
