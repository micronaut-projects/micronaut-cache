package io.micronaut.cache.docs

import io.micronaut.cache.annotation.CacheConfig
import io.micronaut.cache.annotation.Cacheable
import jakarta.inject.Singleton

object ConditionalService:
  // tag::conditional[]
  case class Id(value: Int)

  // end::conditional[]

@Singleton
@CacheConfig(cacheNames = Array("conditional"))
class ConditionalService:
  import ConditionalService.Id

  private val repository = DocRepo()

  // tag::conditional[]
  @Cacheable(condition = "#{id.value > 5}")
  def get(id: Id): String =
    repository.get(id)
  // end::conditional[]

  // here to make the docs look nice when we extract the function above
  private class DocRepo:
    def get(id: Id): String = s"test ${id.value} ${System.nanoTime()}"
