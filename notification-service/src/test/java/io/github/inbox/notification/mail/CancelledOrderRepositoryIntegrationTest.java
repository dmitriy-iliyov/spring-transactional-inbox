package io.github.inbox.notification.mail;

import io.github.inbox.notification.support.PostgresIntegrationTest;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.boot.test.autoconfigure.jdbc.AutoConfigureTestDatabase;
import org.springframework.boot.test.autoconfigure.orm.jpa.DataJpaTest;
import org.springframework.test.context.TestConstructor;

import java.time.Instant;

import static org.assertj.core.api.Assertions.assertThat;

@DataJpaTest
@AutoConfigureTestDatabase(replace = AutoConfigureTestDatabase.Replace.NONE)
@TestConstructor(autowireMode = TestConstructor.AutowireMode.ALL)
class CancelledOrderRepositoryIntegrationTest extends PostgresIntegrationTest {

    private final CancelledOrderRepository tested;

    CancelledOrderRepositoryIntegrationTest(CancelledOrderRepository tested) {
        this.tested = tested;
    }

    @Test
    @DisplayName("IT insertIfAbsent() when an order is cancelled again should keep the original cancellation")
    void insertIfAbsent_whenCancellationIsRepeated_shouldKeepOriginalTime() {
        // given
        Instant cancelledAt = Instant.parse("2026-11-14T10:00:00Z");
        tested.insertIfAbsent(7L, cancelledAt);

        // when
        tested.insertIfAbsent(7L, cancelledAt.plusSeconds(60));

        // then
        assertThat(tested.findById(7L)).hasValueSatisfying(order -> {
            assertThat(order.getOrderId()).isEqualTo(7L);
            assertThat(order.getCancelledAt()).isEqualTo(cancelledAt);
        });
    }
}
