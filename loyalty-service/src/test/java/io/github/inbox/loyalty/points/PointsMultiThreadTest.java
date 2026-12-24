package io.github.inbox.loyalty.points;

import io.github.dmitriyiliyov.oncebox.core.inbox.IdempotentConsumer;
import io.github.dmitriyiliyov.oncebox.starter.inbox.TransactionalConsumer;
import io.github.inbox.contract.OrderCreatedEvent;
import io.github.inbox.contract.OrderLine;
import io.github.inbox.loyalty.support.ApplicationIntegrationTest;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.RepeatedTest;
import org.junit.jupiter.api.Timeout;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.orm.ObjectOptimisticLockingFailureException;
import org.springframework.test.context.TestPropertySource;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicLong;

import static java.util.concurrent.TimeUnit.SECONDS;
import static org.assertj.core.api.Assertions.assertThat;

@TestPropertySource(properties = {
        "spring.kafka.listener.auto-startup=false",
        "spring.datasource.hikari.maximum-pool-size=8",
        // Oncebox logs a full stack trace for each expected version conflict.
        "logging.level.io.github.dmitriyiliyov.oncebox.core.inbox.AbstractIdempotentConsumer=OFF"
})
@Timeout(value = 60, threadMode = Timeout.ThreadMode.SEPARATE_THREAD)
class PointsMultiThreadTest extends ApplicationIntegrationTest {

    private static final int WORKERS = 4;
    private static final AtomicLong IDS = new AtomicLong(10_000);
    private static final Instant NOW = Instant.parse("2026-11-14T10:00:00Z");

    private final IdempotentConsumer inbox;
    private final PointsService points;
    private final CustomerPointsRepository balances;
    private final JdbcTemplate jdbc;

    PointsMultiThreadTest(@TransactionalConsumer IdempotentConsumer inbox, PointsService points,
                          CustomerPointsRepository balances, JdbcTemplate jdbc) {
        this.inbox = inbox;
        this.points = points;
        this.balances = balances;
        this.jdbc = jdbc;
    }

    @RepeatedTest(20)
    @DisplayName("MT consume() when the same event arrives concurrently should accrue points once")
    void consume_whenSameEventArrivesConcurrently_shouldAccrueOnce() throws Exception {
        // given
        long customerId = IDS.incrementAndGet();
        UUID eventId = UUID.randomUUID();
        OrderCreatedEvent event = order(customerId);
        AtomicInteger handled = new AtomicInteger();

        // when
        runConcurrently(() -> inbox.consume(eventId, () -> {
            handled.incrementAndGet();
            points.accrue(event);
        }));

        // then
        assertThat(handled).as("deliveries admitted by the inbox").hasValue(1);
        assertThat(inboxRows(eventId)).isEqualTo(1);
        assertThat(ledgerOrders(customerId)).containsExactly(event.orderId());
        assertThat(points.balance(customerId).balance()).isEqualTo(10);
    }

    @RepeatedTest(20)
    @DisplayName("MT consume() when different orders race for one balance should accrue every order after redelivery")
    void consume_whenDifferentOrdersRaceForOneBalance_shouldAccrueEveryOrderAfterRedelivery() throws Exception {
        // given
        long customerId = IDS.incrementAndGet();
        // Start with an existing row so concurrent updates compete on its version.
        balances.saveAndFlush(new CustomerPointsEntity(customerId, NOW));
        CountDownLatch allUpdated = new CountDownLatch(WORKERS);
        AtomicInteger firstAttemptCommits = new AtomicInteger();

        // when
        runConcurrently(() -> {
            UUID eventId = UUID.randomUUID();
            OrderCreatedEvent event = order(customerId);
            int attempts = consumeWithRedelivery(eventId, event, allUpdated);
            assertThat(inboxRows(eventId)).as("committed inbox rows for %s", eventId).isEqualTo(1);
            if (attempts == 1) {
                firstAttemptCommits.incrementAndGet();
            }
        });

        // then
        assertThat(firstAttemptCommits).as("updates committed against the initial version").hasValue(1);
        assertThat(ledgerOrders(customerId)).hasSize(WORKERS).doesNotHaveDuplicates();
        assertThat(points.balance(customerId).balance()).isEqualTo(WORKERS * 10L);
    }

    private int consumeWithRedelivery(UUID eventId, OrderCreatedEvent event, CountDownLatch allUpdated) {
        for (int attempt = 1; ; attempt++) {
            try {
                inbox.consume(eventId, () -> {
                    points.accrue(event);
                    // Hold the first commits until every transaction has read the same balance version.
                    allUpdated.countDown();
                    await(allUpdated);
                });
                return attempt;
            } catch (ObjectOptimisticLockingFailureException conflict) {
                // Each conflict means a different order committed. Redeliver the same id as Kafka would.
                if (attempt == WORKERS) {
                    throw conflict;
                }
            }
        }
    }

    private static void runConcurrently(Runnable delivery) throws Exception {
        CountDownLatch ready = new CountDownLatch(WORKERS);
        CountDownLatch start = new CountDownLatch(1);
        try (ExecutorService pool = Executors.newFixedThreadPool(WORKERS)) {
            List<Future<?>> results = new ArrayList<>();
            for (int i = 0; i < WORKERS; i++) {
                results.add(pool.submit(() -> {
                    ready.countDown();
                    await(start);
                    delivery.run();
                }));
            }
            await(ready);
            start.countDown();
            for (Future<?> result : results) {
                result.get(30, SECONDS);
            }
        }
    }

    private static void await(CountDownLatch latch) {
        try {
            assertThat(latch.await(15, SECONDS)).as("all workers reached the gate").isTrue();
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new AssertionError(e);
        }
    }

    private long inboxRows(UUID eventId) {
        return jdbc.queryForObject("SELECT count(*) FROM inbox_events WHERE id = ?", Long.class, eventId);
    }

    private List<Long> ledgerOrders(long customerId) {
        return jdbc.queryForList("SELECT order_id FROM points_ledger WHERE customer_id = ?", Long.class, customerId);
    }

    private static OrderCreatedEvent order(long customerId) {
        return new OrderCreatedEvent(IDS.incrementAndGet(), customerId, "jane.doe@example.com",
                List.of(new OrderLine("sku-1", 1, BigDecimal.TEN)), BigDecimal.TEN, "EUR", NOW);
    }
}
