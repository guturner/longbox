package com.guturner.longbox.architecture

import com.tngtech.archunit.core.domain.JavaClass
import com.tngtech.archunit.lang.ArchCondition
import com.tngtech.archunit.lang.ConditionEvents
import com.tngtech.archunit.lang.SimpleConditionEvent
import com.tngtech.archunit.lang.syntax.ArchRuleDefinition.classes
import kotlin.test.Test

/** Package-by-feature naming: com.guturner.longbox.<layer>.<feature>.<role>, all lowercase. */
class PackageTest {

    /** The roles a feature's code can take in each layer. A layer not listed (ui, and the app shells) is grouped by feature only. */
    private val roles = mapOf(
        "domain" to setOf("constants", "entities", "repositories", "results", "usecases"),
        "contract" to setOf("dtos", "mappers"),
        "data" to setOf("clients", "constants", "entities", "mappers", "repositories", "stores"),
        "presentation" to setOf("constants", "states", "views"),
        "server" to setOf("clients", "consumers", "entities", "events", "mappers", "persistence", "ports", "rest", "services"),
    )

    private val liveInARolePackage = object : ArchCondition<JavaClass>("live in com.guturner.longbox.<layer>.<feature>.<role>") {
        override fun check(
            item: JavaClass,
            events: ConditionEvents,
        ) {
            val parts = item.packageName.removePrefix("com.guturner.longbox.").split('.')
            val allowed = roles[parts.first()] ?: return
            // Code every feature shares, and the server's composition root, have no feature of their own.
            if (parts.getOrNull(1) == "common" || item.packageName == SERVER.removeSuffix("..")) return
            if (parts.size < 3 || parts[2] !in allowed) {
                events.add(SimpleConditionEvent.violated(item, "${item.name} is in ${item.packageName}, not a ${allowed.sorted()} package of a feature"))
            }
        }
    }

    @Test
    fun testCodeLivesInItsFeaturesRolePackages() {
        // Then
        classes().should(liveInARolePackage).check(longboxClasses)
    }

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
