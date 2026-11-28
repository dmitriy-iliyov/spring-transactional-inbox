package io.github.inbox.orderdebezium.events;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.util.UUID;

/**
 * Writes an event to the Debezium {@code outbox} table in the caller's transaction so the row exists
 * if and only if the business change commits.
 */
@Component
public class EventPublisher {

    private final OutboxRepository outbox;
    private final ObjectMapper objectMapper;
    private final Clock clock;

    public EventPublisher(OutboxRepository outbox, ObjectMapper objectMapper, Clock clock) {
        this.outbox = outbox;
        this.objectMapper = objectMapper;
        this.clock = clock;
    }

    /**
     * @param aggregateType Debezium {@code aggregatetype}, e.g. {@code "Order"}
     * @param aggregateId   Debezium {@code aggregateid}, used as the Kafka message key
     * @param eventType     event type name, e.g. {@code "order-created"}
     * @param payload       the event object serialized as JSON
     * @return the generated event id
     */
    @Transactional(propagation = Propagation.MANDATORY)
    public UUID publish(String aggregateType, String aggregateId, String eventType, Object payload) {
        UUID eventId = UUID.randomUUID();
        String json = serialize(payload);
        outbox.save(new OutboxEntity(eventId, aggregateType, aggregateId, eventType, json, clock.instant()));
        return eventId;
    }

    private String serialize(Object payload) {
        try {
            return objectMapper.writeValueAsString(payload);
        } catch (JsonProcessingException e) {
            throw new IllegalStateException("Failed to serialize outbox payload", e);
        }
    }
}
