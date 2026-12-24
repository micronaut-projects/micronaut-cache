plugins {
    id("io.micronaut.build.internal.cache-test-suite")
    id("java-library")
    id("io.micronaut.build.internal.typescript")
}

// The examples of the guide, in TypeScript.
dependencies {
    // The Java test helper (the @ContextConfigurer starting the Hazelcast container) is processed by javac
    testAnnotationProcessor(mn.micronaut.inject.java)

    testImplementation("io.micronaut:micronaut-context-typescript")

    testImplementation(projects.micronautCacheHazelcast)

    testImplementation(mn.micronaut.http.client)
    testImplementation(mn.micronaut.http.server.netty)
    testImplementation(mnSerde.micronaut.serde.jackson)
    testImplementation(mnTest.micronaut.test.junit5)
    testImplementation(platform(mnTestResources.boms.testcontainers))
    testImplementation(libs.testcontainers.junit)

    testRuntimeOnly(mnTest.junit.jupiter.engine)
    testRuntimeOnly(mnLogging.logback.classic)
    testRuntimeOnly(mnTest.junit.platform.suite)
}

tasks.withType<Test>().configureEach {
    systemProperty("hazelcastVersion", libs.versions.managed.hazelcast.get())
}
