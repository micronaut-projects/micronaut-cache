package io.micronaut.cache.docs

import com.github.benmanes.caffeine.cache.RemovalCause
import com.github.benmanes.caffeine.cache.RemovalListener
import jakarta.inject.Singleton

// tag::clazz[]
@Singleton
class RemovalListenerImpl(handler: MyRemovalHandler) extends RemovalListener[String, Integer]:

  override def onRemoval(key: String, value: Integer, cause: RemovalCause): Unit =
    handler.handle(key, value, cause)
// end::clazz[]
