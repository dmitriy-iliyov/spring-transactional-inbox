package io.github.inbox.loyalty.support;

import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.context.TestConstructor;

/**
 * Full-service tests share Postgres, Kafka and Redis for the life of the test JVM.
 */
@SpringBootTest
@TestConstructor(autowireMode = TestConstructor.AutowireMode.ALL)
public abstract class ApplicationIntegrationTest extends PostgresIntegrationTest {

    @DynamicPropertySource
    static void infrastructureProperties(DynamicPropertyRegistry registry) {
        Containers.startRedis();
        registry.add("spring.data.redis.host", Containers.REDIS::getHost);
        registry.add("spring.data.redis.port", Containers.REDIS::getFirstMappedPort);
        Containers.startKafka();
        registry.add("spring.kafka.bootstrap-servers", Containers.KAFKA::getBootstrapServers);
    }
}
