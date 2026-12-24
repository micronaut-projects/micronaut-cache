import { RemovalCause, RemovalListener } from "java:com.github.benmanes.caffeine.cache";
import { Singleton } from "java:jakarta.inject";
import type { int } from "micronaut";
import { MyRemovalHandler } from "./MyRemovalHandler";

// tag::clazz[]
@Singleton
export class RemovalListenerImpl implements RemovalListener<string, int> {

    constructor(private readonly handler: MyRemovalHandler) {
    }

    onRemoval(key: string | null, value: int | null, cause: RemovalCause): void {
        this.handler.handle(key, value, cause);
    }
}
// end::clazz[]
