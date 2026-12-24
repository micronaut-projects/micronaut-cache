import { HttpStatus } from "java:io.micronaut.http";
import { Controller, Get, Status } from "java:io.micronaut.http.annotation";
import type { int } from "micronaut";
import { CounterService } from "./CounterService";

@Controller
export class SimpleController {

    constructor(private readonly counterService: CounterService) {
    }

    @Get("/inc")
    async increment(): Promise<int> {
        return this.counterService.increment("test");
    }

    @Get("/get")
    async get(): Promise<int> {
        return this.counterService.getValue("test");
    }

    @Get("/del")
    @Status(HttpStatus.FOUND)
    async del(): Promise<void> {
        await this.counterService.reset("test");
    }
}
