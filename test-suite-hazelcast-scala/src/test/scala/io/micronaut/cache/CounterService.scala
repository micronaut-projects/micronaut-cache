package io.micronaut.cache

import io.micronaut.cache.annotation.CacheConfig
import io.micronaut.cache.annotation.CacheInvalidate
import io.micronaut.cache.annotation.CachePut
import io.micronaut.cache.annotation.Cacheable
import jakarta.inject.Singleton

import scala.collection.mutable

@Singleton
@CacheConfig(cacheNames = Array("counter"))
class CounterService:

  private val counters = mutable.Map.empty[String, Int].withDefaultValue(0)

  @CachePut
  def increment(name: String): Int =
    counters(name) += 1
    counters(name)

  @Cacheable
  def getValue(name: String): Int = counters(name)

  @CacheInvalidate
  def reset(name: String): Unit = counters.remove(name)

  @CacheInvalidate(parameters = Array("name"))
  def set(name: String, value: Int): Unit = counters(name) = value
