import { RemovalCause } from "java:com.github.benmanes.caffeine.cache";
import { OneObject } from "java:io.micronaut.context.typescript";
import { Singleton } from "java:jakarta.inject";
import type { int } from "micronaut";

@OneObject
@Singleton
export class MyRemovalHandler {

    private readonly removals: string[] = [];

    handle(key: string | null, value: int | null, cause: RemovalCause): void {
        this.removals.push(`${key}|${value}|${cause}`);
    }

    getRemovals(): string[] {
        return this.removals;
    }
}
