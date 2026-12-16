package io.github.inbox.loyalty.support;

import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.context.TestConstructor;

/**
 * Base of the tests that start the whole service: the shared Postgres, Kafka and Redis containers, one context for
 * every class extending it.
 */
@SpringBootTest
@TestConstructor(autowireMode = TestConstructor.AutowireMode.ALL)
public abstract class ApplicationIntegrationTest extends PostgresIntegrationTest {

    @DynamicPropertySource
    static void kafkaAndRedisProperties(DynamicPropertyRegistry registry) {
        Containers.startKafka();
        Containers.startRedis();
        registry.add("spring.kafka.bootstrap-servers", Containers.KAFKA::getBootstrapServers);
        registry.add("spring.data.redis.host", Containers.REDIS::getHost);
        registry.add("spring.data.redis.port", () -> Containers.REDIS.getMappedPort(Containers.REDIS_PORT));
    }
}
