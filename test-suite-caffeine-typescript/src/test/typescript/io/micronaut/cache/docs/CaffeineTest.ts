import { Property } from "java:io.micronaut.context.annotation";
import { HttpClient } from "java:io.micronaut.http.client";
import { Client } from "java:io.micronaut.http.client.annotation";
import { MicronautTest } from "java:io.micronaut.test.extensions.junit5.annotation";
import { Inject } from "java:jakarta.inject";
import { Assertions, Test } from "java:org.junit.jupiter.api";
import { ConditionalService, Id } from "./ConditionalService";
import { MyRemovalHandler } from "./MyRemovalHandler";

@MicronautTest
@Property({ name: "micronaut.caches.counter.initial-capacity", value: "10" })
@Property({ name: "micronaut.caches.counter.test-mode", value: "true" })
@Property({ name: "micronaut.caches.counter.maximum-size", value: "20" })
@Property({ name: "micronaut.caches.counter.listen-to-removals", value: "true" })
export class CaffeineTest {

    @Inject
    @Client("/")
    private client!: HttpClient;

    @Inject
    private removalHandler!: MyRemovalHandler;

    @Inject
    private conditionalService!: ConditionalService;

    @Test
    async simpleTest(): Promise<void> {
        Assertions.assertEquals("1", await this.client.retrieve("/inc"));
        Assertions.assertEquals("", this.removals());

        Assertions.assertEquals("2", await this.client.retrieve("/inc"));
        Assertions.assertEquals("test|1|REPLACED", this.removals());

        Assertions.assertEquals("2", await this.client.retrieve("/get"));

        await this.client.exchange("/del");

        Assertions.assertEquals("test|1|REPLACED, test|2|EXPLICIT", this.removals());
    }

    @Test
    conditionalTest(): void {
        // Get the same thing twice, ids > 5 are cached
        for (let i = 1; i <= 10; i++) {
            const first = this.conditionalService.get(new Id(i));
            const second = this.conditionalService.get(new Id(i));
            if (i > 5) {
                Assertions.assertEquals(first, second);
            } else {
                Assertions.assertNotEquals(first, second);
            }
        }
    }

    private removals(): string {
        return this.removalHandler.getRemovals().join(", ");
    }
}
