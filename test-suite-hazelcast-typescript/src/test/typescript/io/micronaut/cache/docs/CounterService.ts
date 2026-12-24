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
    async increment(name: string): Promise<int> {
        const value = (this.counters.get(name) ?? 0) + 1;
        this.counters.set(name, value);
        return value;
    }

    @Cacheable
    async getValue(name: string): Promise<int> {
        return this.counters.get(name) ?? 0;
    }

    @CacheInvalidate
    async reset(name: string): Promise<void> {
        this.counters.delete(name);
    }
}
