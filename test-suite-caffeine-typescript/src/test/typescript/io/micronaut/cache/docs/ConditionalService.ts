import { CacheConfig, Cacheable } from "java:io.micronaut.cache.annotation";
import { Introspected } from "java:io.micronaut.core.annotation";
import { Singleton } from "java:jakarta.inject";
import { System } from "java:java.lang";
import type { int } from "micronaut";

// tag::conditional[]
@Introspected
export class Id {
    constructor(readonly value: int) {
    }
}
// end::conditional[]

// here to make the docs look nice when we extract the method below
class DocRepo {
    get(id: Id): string {
        return `test ${id.value} ${System.nanoTime()}`;
    }
}

@Singleton
@CacheConfig({ cacheNames: ["conditional"] })
export class ConditionalService {

    private readonly repository = new DocRepo();
    // tag::conditional[]

    @Cacheable({ condition: "#{id.value > 5}" })
    get(id: Id): string {
        return this.repository.get(id);
    }
    // end::conditional[]
}
