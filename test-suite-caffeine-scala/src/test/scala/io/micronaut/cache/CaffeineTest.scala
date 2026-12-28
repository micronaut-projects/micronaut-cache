package io.micronaut.cache

import io.micronaut.cache.docs.ConditionalService
import io.micronaut.cache.docs.ConditionalService.Id
import io.micronaut.cache.docs.MyRemovalHandler
import io.micronaut.context.BeanContext
import io.micronaut.context.annotation.Property
import io.micronaut.http.client.HttpClient
import io.micronaut.http.client.annotation.Client
import io.micronaut.test.extensions.junit5.annotation.MicronautTest
import jakarta.inject.Inject
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

import scala.compiletime.uninitialized

@MicronautTest
@Property(name = "micronaut.caches.counter.initial-capacity", value = "10")
@Property(name = "micronaut.caches.counter.test-mode", value = "true")
@Property(name = "micronaut.caches.counter.maximum-size", value = "20")
@Property(name = "micronaut.caches.counter.listen-to-removals", value = "true")
class CaffeineTest:

  @Inject
  @Client("/")
  var httpClient: HttpClient = uninitialized

  @Inject
  var ctx: BeanContext = uninitialized

  @Test
  def simpleTest(): Unit =
    val client = httpClient.toBlocking
    val handler = ctx.getBean(classOf[MyRemovalHandler])

    assertEquals(1, client.retrieve("/inc", classOf[Integer]))
    assertTrue(handler.removals.isEmpty)

    assertEquals(2, client.retrieve("/inc", classOf[Integer]))
    assertEquals(List("test|1|REPLACED"), handler.removals)

    assertEquals(2, client.retrieve("/get", classOf[Integer]))

    client.exchange("/del")
    assertEquals(List("test|1|REPLACED", "test|2|EXPLICIT"), handler.removals)

  @Test
  def conditionalTest(): Unit =
    val service = ctx.getBean(classOf[ConditionalService])

    // Get the same thing twice, ids > 5 are cached
    val first = (1 to 10).map(i => service.get(Id(i)))
    val second = (1 to 10).map(i => service.get(Id(i)))

    assertTrue(first.take(5).zip(second.take(5)).forall(_ != _))
    assertEquals(first.drop(5), second.drop(5))
