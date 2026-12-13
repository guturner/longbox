// DEBT-6: writes a gradle.lockfile for every project, listing what each of its configurations resolves to,
// so OSV-Scanner can check every dependency for known vulnerabilities. Only CI uses it; the build itself
// doesn't lock its dependencies, and without this script Gradle ignores the lockfiles it leaves behind.
//
//   ./gradlew --init-script scripts/lock-all-dependencies.init.gradle.kts resolveAndLockAll --write-locks --no-configuration-cache
//
// Build tooling (the plugins' own classpath) isn't listed: it never ships in the apps or the server.

allprojects {
    dependencyLocking {
        lockAllConfigurations()
    }

    val projectConfigurations = configurations
    val projectPath = path
    val writingLocks = gradle.startParameter.isWriteDependencyLocks

    tasks.register("resolveAndLockAll") {
        group = "verification"
        description = "Resolves every configuration so --write-locks records all of its dependencies (DEBT-6)."
        notCompatibleWithConfigurationCache("Resolves the project's configurations while it runs")

        doLast {
            require(writingLocks) { "Run resolveAndLockAll with --write-locks, or there's nothing to scan." }
            val skipped = mutableListOf<String>()
            projectConfigurations.filter { it.isCanBeResolved }.forEach { configuration ->
                // The dependency graph is enough for the lockfile; no need to download the jars.
                runCatching { configuration.incoming.resolutionResult.allComponents }
                    .onFailure { skipped += "${configuration.name} (${it.message?.lineSequence()?.firstOrNull()})" }
            }
            // Some configurations aren't meant to be resolved on their own (Kotlin and Android metadata ones).
            // They're listed so a real gap in what's scanned shows in the log rather than passing quietly.
            skipped.forEach { println("::warning title=Dependency scan::$projectPath couldn't resolve $it, so it isn't scanned") }
        }
    }
}
