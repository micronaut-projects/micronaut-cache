import { HazelcastClientConfiguration } from "java:io.micronaut.cache.hazelcast";
import { BeanCreatedEvent, BeanCreatedEventListener } from "java:io.micronaut.context.event";
import { Singleton } from "java:jakarta.inject";

// tag::clazz[]
@Singleton
export class HazelcastAdditionalSettings implements BeanCreatedEventListener<HazelcastClientConfiguration> {

    onCreated(event: BeanCreatedEvent<HazelcastClientConfiguration>): HazelcastClientConfiguration {
        const configuration = event.getBean();
        // Set anything on the configuration
        configuration.setClusterName("dev");

        return configuration;
    }
}
// end::clazz[]
