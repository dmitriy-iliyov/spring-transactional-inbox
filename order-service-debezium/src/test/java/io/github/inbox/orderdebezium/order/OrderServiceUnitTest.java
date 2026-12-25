package io.github.inbox.orderdebezium.order;

import io.github.inbox.orderdebezium.api.CancelOrderRequest;
import io.github.inbox.orderdebezium.persistence.OrderEntity;
import io.github.inbox.orderdebezium.persistence.OrderRepository;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.orm.ObjectOptimisticLockingFailureException;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

class OrderServiceUnitTest {

    @Test
    @DisplayName("UT cancel() when another cancellation wins should not append an event")
    void cancel_whenAnotherCancellationWins_shouldNotAppendEvent() {
        // given
        OrderRepository orders = mock(OrderRepository.class);
        OrderOutbox outbox = mock(OrderOutbox.class);
        Clock clock = Clock.fixed(Instant.parse("2026-11-14T10:00:00Z"), ZoneOffset.UTC);
        OrderService service = new OrderService(orders, new OrderMapper(), outbox, clock);
        OrderEntity order = new OrderEntity(42L, "jane@example.com", "EUR", List.of(), clock.instant());
        when(orders.findById(7L)).thenReturn(Optional.of(order));
        doThrow(new ObjectOptimisticLockingFailureException(OrderEntity.class, 7L)).when(orders).flush();

        // when / then
        assertThatThrownBy(() -> service.cancel(7L, new CancelOrderRequest("second")))
                .isInstanceOf(OrderAlreadyCancelledException.class);
        verifyNoInteractions(outbox);
    }
}
