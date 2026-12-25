package io.github.inbox.orderdebezium.order;

import io.github.inbox.orderdebezium.api.CancelOrderRequest;
import io.github.inbox.orderdebezium.api.CreateOrderRequest;
import io.github.inbox.orderdebezium.api.OrderResponse;
import io.github.inbox.orderdebezium.persistence.OrderEntity;
import io.github.inbox.orderdebezium.persistence.OrderRepository;
import io.github.inbox.orderdebezium.persistence.OrderStatus;
import org.springframework.dao.OptimisticLockingFailureException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;

@Service
public class OrderService {

    private final OrderRepository orders;
    private final OrderMapper mapper;
    private final OrderOutbox outbox;
    private final Clock clock;

    public OrderService(OrderRepository orders, OrderMapper mapper, OrderOutbox outbox, Clock clock) {
        this.orders = orders;
        this.mapper = mapper;
        this.outbox = outbox;
        this.clock = clock;
    }

    @Transactional
    public OrderResponse create(CreateOrderRequest request) {
        OrderEntity order = orders.save(new OrderEntity(
                request.customerId(),
                request.customerEmail(),
                request.currency(),
                mapper.toLineEntities(request.lines()),
                clock.instant()
        ));
        outbox.append(mapper.toCreatedEvent(order));
        return mapper.toResponse(order);
    }

    @Transactional(readOnly = true)
    public OrderResponse get(Long orderId) {
        return mapper.toResponse(find(orderId));
    }

    @Transactional
    public OrderResponse cancel(Long orderId, CancelOrderRequest request) {
        OrderEntity order = find(orderId);
        if (order.getStatus() == OrderStatus.CANCELLED) {
            throw new OrderAlreadyCancelledException(orderId);
        }

        order.cancel(request.reason(), clock.instant());
        try {
            // Check the version before writing the event if two cancellations race.
            orders.flush();
        } catch (OptimisticLockingFailureException e) {
            throw new OrderAlreadyCancelledException(orderId);
        }
        outbox.append(mapper.toCancelledEvent(order));
        return mapper.toResponse(order);
    }

    private OrderEntity find(Long orderId) {
        return orders.findById(orderId).orElseThrow(() -> new OrderNotFoundException(orderId));
    }
}
