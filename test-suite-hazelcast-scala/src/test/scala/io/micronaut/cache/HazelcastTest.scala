package io.micronaut.cache

import io.micronaut.cache.hazelcast.HazelcastCacheManager
import io.micronaut.http.client.HttpClient
import io.micronaut.http.client.annotation.Client
import io.micronaut.test.extensions.junit5.annotation.MicronautTest
import io.micronaut.test.support.TestPropertyProvider
import jakarta.inject.Inject
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.testcontainers.containers.GenericContainer
import org.testcontainers.junit.jupiter.Container
import org.testcontainers.junit.jupiter.Testcontainers

import java.util
import scala.compiletime.uninitialized

class HazelcastContainer
    extends GenericContainer[HazelcastContainer](s"hazelcast/hazelcast:${System.getProperty("hazelcastVersion")}")

@MicronautTest
@Testcontainers
class HazelcastTest extends TestPropertyProvider:

  @Container
  val hazelcast: HazelcastContainer = HazelcastContainer().withExposedPorts(5701)

  @Inject
  @Client("/")
  var httpClient: HttpClient = uninitialized

  @Inject
  var cacheManager: HazelcastCacheManager = uninitialized

  @Test
  def simpleTest(): Unit =
    val client = httpClient.toBlocking

    assertEquals(1, client.retrieve("/inc", classOf[Integer]))
    assertEquals(2, client.retrieve("/inc", classOf[Integer]))
    assertEquals(2, client.retrieve("/get", classOf[Integer]))
    assertEquals(2, cacheManager.getCache("counter").get("test", classOf[Integer]).get)

    client.exchange("/del")
    assertTrue(cacheManager.getCache("counter").get("test", classOf[Integer]).isEmpty)

  override def getProperties: util.Map[String, String] =
    util.Map.of("hazelcast.client.network.addresses", s"${hazelcast.getHost}:${hazelcast.getFirstMappedPort}")
