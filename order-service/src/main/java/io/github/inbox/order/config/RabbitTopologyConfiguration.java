package io.github.inbox.order.config;

import org.springframework.amqp.core.TopicExchange;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Profile;

@Configuration(proxyBeanMethods = false)
@Profile("rabbit")
public class RabbitTopologyConfiguration {

    @Bean
    TopicExchange ordersEventsExchange() {
        return new TopicExchange("orders.events");
    }
}
