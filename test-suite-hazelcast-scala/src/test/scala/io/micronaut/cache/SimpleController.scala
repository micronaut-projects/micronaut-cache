package io.micronaut.cache

import io.micronaut.http.HttpStatus
import io.micronaut.http.annotation.Controller
import io.micronaut.http.annotation.Get
import io.micronaut.http.annotation.Status

@Controller
class SimpleController(counterService: CounterService):

  @Get("/inc")
  def increment(): Int = counterService.increment("test")

  @Get("/get")
  def get(): Int = counterService.getValue("test")

  @Get("/del")
  @Status(HttpStatus.FOUND)
  def del(): Unit = counterService.reset("test")
