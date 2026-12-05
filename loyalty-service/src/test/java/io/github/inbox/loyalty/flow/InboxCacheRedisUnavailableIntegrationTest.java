package io.github.inbox.loyalty.flow;

import io.github.dmitriyiliyov.oncebox.core.inbox.IdempotentConsumer;
import io.github.dmitriyiliyov.oncebox.starter.inbox.TransactionalConsumer;
import io.github.inbox.loyalty.support.ApplicationIntegrationTest;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.TestPropertySource;

import java.util.UUID;
import java.util.concurrent.atomic.AtomicInteger;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Verifies that when Redis is unreachable, the inbox cache fails open and {@code loyalty-service} still consumes
 * and deduplicates events against PostgreSQL.
 */
@TestPropertySource(properties = {
        "spring.kafka.listener.auto-startup=false",
        "spring.data.redis.host=127.0.0.1",
        "spring.data.redis.port=1",
        "spring.data.redis.timeout=200ms"
})
class InboxCacheRedisUnavailableIntegrationTest extends ApplicationIntegrationTest {

    private final IdempotentConsumer inbox;
    private final JdbcTemplate jdbc;

    InboxCacheRedisUnavailableIntegrationTest(@TransactionalConsumer IdempotentConsumer inbox, JdbcTemplate jdbc) {
        this.inbox = inbox;
        this.jdbc = jdbc;
    }

    @Test
    @DisplayName("IT inbox when Redis is unreachable should fall back to Postgres and still deduplicate")
    void inbox_whenRedisIsUnreachable_shouldFallBackToPostgresAndDeduplicate() {
        // given
        UUID eventId = UUID.randomUUID();
        AtomicInteger executions = new AtomicInteger();

        // when
        inbox.consume(eventId, executions::incrementAndGet);
        inbox.consume(eventId, executions::incrementAndGet);

        // then
        assertThat(executions.get()).isEqualTo(1);
        Long rows = jdbc.queryForObject("SELECT count(*) FROM inbox_events WHERE id = ?", Long.class, eventId);
        assertThat(rows).isEqualTo(1L);
    }
}
