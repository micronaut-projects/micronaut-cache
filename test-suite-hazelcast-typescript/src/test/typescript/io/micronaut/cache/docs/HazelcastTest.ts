import { HazelcastCacheManager } from "java:io.micronaut.cache.hazelcast";
import { HttpClient } from "java:io.micronaut.http.client";
import { Client } from "java:io.micronaut.http.client.annotation";
import { MicronautTest } from "java:io.micronaut.test.extensions.junit5.annotation";
import { Inject } from "java:jakarta.inject";
import { Integer } from "java:java.lang";
import { Assertions, Test } from "java:org.junit.jupiter.api";

// The Hazelcast container address is supplied by io.micronaut.cache.support.HazelcastTestConfigurer for the
// "hazelcast" environment
@MicronautTest({ environments: ["hazelcast"] })
export class HazelcastTest {

    @Inject
    @Client("/")
    private client!: HttpClient;

    @Inject
    private cacheManager!: HazelcastCacheManager;

    @Test
    async simpleTest(): Promise<void> {
        const counters = this.cacheManager.getCache("counter").async();

        Assertions.assertEquals("1", await this.client.retrieve("/inc"));
        Assertions.assertEquals("2", await this.client.retrieve("/inc"));
        // read before /get, which would put the value in the cache itself
        const cached = await counters.get("test", Integer);
        Assertions.assertEquals(2, cached.get());

        // a value that only the cache holds
        await counters.put("test", 5);
        Assertions.assertEquals("5", await this.client.retrieve("/get"));

        await this.client.exchange("/del");

        const removed = await counters.get("test", Integer);
        Assertions.assertTrue(removed.isEmpty());
    }
}
