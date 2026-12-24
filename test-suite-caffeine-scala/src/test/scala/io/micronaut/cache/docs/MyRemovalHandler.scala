package io.micronaut.cache.docs

import com.github.benmanes.caffeine.cache.RemovalCause
import jakarta.inject.Singleton

import scala.collection.mutable.ListBuffer

@Singleton
class MyRemovalHandler:

  private val events = ListBuffer.empty[String]

  def handle(key: String, value: Integer, cause: RemovalCause): Unit = events += s"$key|$value|$cause"

  def removals: List[String] = events.toList
