plugins {
    alias(libs.plugins.kotlin.jvm)
    alias(libs.plugins.kotlin.serialization)
    alias(libs.plugins.ktor)
    alias(libs.plugins.kover)
    application
    // TestDatabase and FakeMetron, shared with :e2e, which runs the apps' client code against this server.
    `java-test-fixtures`
}

group = "com.guturner.longbox"
version = "0.1.0"

kotlin { jvmToolchain(21) }

application {
    mainClass.set("com.guturner.longbox.server.ApplicationKt")
}

dependencies {
    implementation(project(":shared:contract")) // brings :shared:domain

    implementation(libs.ktor.server.core)
    implementation(libs.ktor.server.netty)
    implementation(libs.ktor.server.auth)
    implementation(libs.ktor.server.content.negotiation)
    implementation(libs.ktor.server.status.pages)
    implementation(libs.ktor.server.call.logging)
    implementation(libs.ktor.server.call.id)
    implementation(libs.ktor.server.rate.limit)
    implementation(libs.ktor.server.cors)
    implementation(libs.ktor.server.hsts)
    implementation(libs.ktor.server.default.headers)
    implementation(libs.ktor.server.forwarded.header)
    implementation(libs.ktor.serialization.kotlinx.json)

    implementation(libs.ktor.client.core)
    implementation(libs.ktor.client.okhttp)
    implementation(libs.ktor.client.content.negotiation)

    implementation(libs.google.api.client) // GoogleIdTokenVerifier
    implementation(libs.postgresql)
    implementation(libs.hikari)
    implementation(libs.flyway.core)
    implementation(libs.flyway.postgres)
    implementation(libs.logback)
    implementation(libs.snakeyaml) // integrations.yml (FEAT-45)

    // DEBT-6: newer versions of transitive dependencies than the libraries ask for, past known vulnerabilities.
    // Jackson comes in through Flyway, Guava through google-api-client. Drop each once those catch up.
    implementation(platform(libs.jackson.bom))
    constraints {
        implementation(libs.guava) { because("33.3.1, which google-api-client asks for, has GHSA-xxph-c9ww-hj94") }
    }

    testImplementation(kotlin("test"))
    testImplementation(libs.ktor.server.test.host)
    testImplementation(libs.ktor.client.mock)
    testImplementation(libs.kotlinx.coroutines.test)
    // Real Postgres for the JDBC store tests; they skip themselves when Docker isn't running.
    testImplementation(libs.testcontainers.postgresql)

    testFixturesImplementation(project(":shared:contract"))
    testFixturesImplementation(libs.kotlinx.serialization.json)
    testFixturesImplementation(libs.kotlinx.coroutines.core)
    testFixturesImplementation(libs.ktor.client.mock)
    testFixturesImplementation(libs.ktor.client.content.negotiation)
    testFixturesImplementation(libs.ktor.serialization.kotlinx.json)
    testFixturesImplementation(libs.testcontainers.postgresql)
    testFixturesImplementation(libs.kotlin.test.junit) // org.junit.Assume, to skip without a database
}

// Image is built from server/Dockerfile (see docs/SYNOLOGY.md); `./gradlew :server:buildFatJar` makes the jar.
