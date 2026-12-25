package io.github.inbox.orderdebezium.order;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import io.github.inbox.contract.EventTypes;
import io.github.inbox.contract.OrderCancelledEvent;
import io.github.inbox.contract.OrderCreatedEvent;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import java.util.UUID;

/**
 * Appends events to Debezium's outbox in the caller's order transaction.
 * Events for one order share a key, but each needs its own inbox deduplication id.
 */
@Repository
@Transactional(propagation = Propagation.MANDATORY)
public class OrderOutbox {

    private static final String INSERT = """
            INSERT INTO outbox (id, aggregatetype, aggregateid, type, payload)
            VALUES (?, 'order', ?, ?, CAST(? AS jsonb))
            """;

    private final JdbcTemplate jdbc;
    private final ObjectMapper mapper;

    public OrderOutbox(JdbcTemplate jdbc, ObjectMapper mapper) {
        this.jdbc = jdbc;
        this.mapper = mapper;
    }

    public void append(OrderCreatedEvent event) {
        insert(event.orderId(), EventTypes.ORDER_CREATED, event);
    }

    public void append(OrderCancelledEvent event) {
        insert(event.orderId(), EventTypes.ORDER_CANCELLED, event);
    }

    private void insert(Long orderId, String type, Object event) {
        try {
            jdbc.update(INSERT, UUID.randomUUID(), orderId.toString(), type, mapper.writeValueAsString(event));
        } catch (JsonProcessingException e) {
            throw new IllegalStateException("Cannot serialize %s for order %d".formatted(type, orderId), e);
        }
    }
}
