import { CacheConfig, CacheInvalidate, CachePut, Cacheable } from "java:io.micronaut.cache.annotation";
import { OneObject } from "java:io.micronaut.context.typescript";
import { Singleton } from "java:jakarta.inject";
import type { int } from "micronaut";

@OneObject
@Singleton
@CacheConfig({ cacheNames: ["counter"] })
export class CounterService {

    private readonly counters = new Map<string, int>();

    @CachePut
    increment(name: string): int {
        const value = (this.counters.get(name) ?? 0) + 1;
        this.counters.set(name, value);
        return value;
    }

    @Cacheable
    getValue(name: string): int {
        return this.counters.get(name) ?? 0;
    }

    @CacheInvalidate
    reset(name: string): void {
        this.counters.delete(name);
    }
}
