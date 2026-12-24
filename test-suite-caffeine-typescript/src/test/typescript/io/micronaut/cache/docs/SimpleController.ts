import { HttpStatus } from "java:io.micronaut.http";
import { Controller, Get, Status } from "java:io.micronaut.http.annotation";
import type { int } from "micronaut";
import { CounterService } from "./CounterService";

@Controller
export class SimpleController {

    constructor(private readonly counterService: CounterService) {
    }

    @Get("/inc")
    increment(): int {
        return this.counterService.increment("test");
    }

    @Get("/get")
    get(): int {
        return this.counterService.getValue("test");
    }

    @Get("/del")
    @Status(HttpStatus.FOUND)
    del(): void {
        this.counterService.reset("test");
    }
}
