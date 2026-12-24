plugins {
    id("io.micronaut.build.internal.cache-test-suite")
    id("java-library")
    id("io.micronaut.build.internal.typescript")
}

// The examples of the guide, in TypeScript.
dependencies {
    testImplementation("io.micronaut:micronaut-context-typescript")

    testImplementation(projects.micronautCacheCaffeine)

    testImplementation(mn.micronaut.http.client)
    testImplementation(mn.micronaut.http.server.netty)
    testImplementation(mnSerde.micronaut.serde.jackson)
    testImplementation(mnTest.micronaut.test.junit5)

    testRuntimeOnly(mnTest.junit.jupiter.engine)
    testRuntimeOnly(mnLogging.logback.classic)
    testRuntimeOnly(mnTest.junit.platform.suite)
}
