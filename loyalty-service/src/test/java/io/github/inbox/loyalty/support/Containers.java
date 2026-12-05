package io.github.inbox.loyalty.support;

import org.testcontainers.containers.GenericContainer;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.kafka.KafkaContainer;
import org.testcontainers.utility.DockerImageName;

/**
 * One container per engine for the whole test JVM. Spring caches a context across test classes, so a container
 * stopped at the end of one class would leave the next class with a context pointing at a dead port.
 */
public final class Containers {

    public static final int REDIS_PORT = 6379;

    public static final PostgreSQLContainer<?> POSTGRES =
            new PostgreSQLContainer<>(DockerImageName.parse("postgres:18.6"))
                    .withDatabaseName("loyalty")
                    .withUsername("inbox")
                    .withPassword("inbox");

    public static final KafkaContainer KAFKA = new KafkaContainer(DockerImageName.parse("apache/kafka:4.3.1"));

    @SuppressWarnings("resource")
    public static final GenericContainer<?> REDIS =
            new GenericContainer<>(DockerImageName.parse("redis:7.4-alpine"))
                    .withExposedPorts(REDIS_PORT);

    private Containers() {
    }

    public static void startPostgres() {
        if (!POSTGRES.isRunning()) {
            POSTGRES.start();
        }
    }

    public static void startKafka() {
        if (!KAFKA.isRunning()) {
            KAFKA.start();
        }
    }

    public static void startRedis() {
        if (!REDIS.isRunning()) {
            REDIS.start();
        }
    }
}
