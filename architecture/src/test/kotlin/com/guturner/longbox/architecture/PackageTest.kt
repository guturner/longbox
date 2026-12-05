package com.guturner.longbox.architecture

import com.tngtech.archunit.core.domain.JavaClass
import com.tngtech.archunit.lang.ArchCondition
import com.tngtech.archunit.lang.ConditionEvents
import com.tngtech.archunit.lang.SimpleConditionEvent
import com.tngtech.archunit.lang.syntax.ArchRuleDefinition.classes
import kotlin.test.Test

/** Package-by-feature naming: com.guturner.longbox.<layer>.<feature>.<role>, all lowercase. */
class PackageTest {

    private val haveLowercasePackageNames = object : ArchCondition<JavaClass>("live in all-lowercase packages") {
        override fun check(
            item: JavaClass,
            events: ConditionEvents,
        ) {
            if (!item.packageName.matches(Regex("[a-z0-9.]+"))) {
                events.add(SimpleConditionEvent.violated(item, "${item.name} is in ${item.packageName}"))
            }
        }
    }

    @Test
    fun testPackagesAreLowercase() {
        // Then
        classes().should(haveLowercasePackageNames).check(longboxClasses)
    }
}
