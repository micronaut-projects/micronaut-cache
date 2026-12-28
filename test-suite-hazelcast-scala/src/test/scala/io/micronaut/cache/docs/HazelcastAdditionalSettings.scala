package io.micronaut.cache.docs

import io.micronaut.cache.hazelcast.HazelcastClientConfiguration
import io.micronaut.context.event.BeanCreatedEvent
import io.micronaut.context.event.BeanCreatedEventListener
import jakarta.inject.Singleton

// tag::clazz[]
@Singleton
class HazelcastAdditionalSettings extends BeanCreatedEventListener[HazelcastClientConfiguration]:

  override def onCreated(event: BeanCreatedEvent[HazelcastClientConfiguration]): HazelcastClientConfiguration =
    val configuration = event.getBean
    // Set anything on the configuration
    configuration.setClusterName("dev")
    configuration
// end::clazz[]
