import { CacheConfig, Cacheable } from "java:io.micronaut.cache.annotation";
import { Singleton } from "java:jakarta.inject";
import { System } from "java:java.lang";
import type { int } from "micronaut";

// here to make the docs look nice when we extract the method below
class DocRepo {
    get(id: int): string {
        return `test ${id} ${System.nanoTime()}`;
    }
}

@Singleton
@CacheConfig({ cacheNames: ["conditional"] })
export class ConditionalService {

    private readonly repository = new DocRepo();

    // tag::conditional[]
    @Cacheable({ condition: "#{id > 5}" })
    get(id: int): string {
        return this.repository.get(id);
    }
    // end::conditional[]
}
