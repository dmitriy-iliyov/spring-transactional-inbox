package io.github.inbox.order.events;

import io.github.dmitriyiliyov.oncebox.core.OnceboxHeaders;
import io.github.dmitriyiliyov.oncebox.core.outbox.OutboxEvent;
import io.github.dmitriyiliyov.oncebox.core.outbox.OutboxSender;
import io.github.dmitriyiliyov.oncebox.core.outbox.SenderResult;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.amqp.AmqpException;
import org.springframework.amqp.core.Message;
import org.springframework.amqp.core.MessageDeliveryMode;
import org.springframework.amqp.core.MessageProperties;
import org.springframework.amqp.core.ReturnedMessage;
import org.springframework.amqp.rabbit.connection.CorrelationData;
import org.springframework.amqp.rabbit.connection.CorrelationData.Confirm;
import org.springframework.amqp.rabbit.core.RabbitTemplate;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Profile;
import org.springframework.stereotype.Component;

import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;

@Component
@Profile("rabbit")
public class ConfirmedRabbitOutboxSender implements OutboxSender {

    private static final Logger log = LoggerFactory.getLogger(ConfirmedRabbitOutboxSender.class);

    private final RabbitTemplate rabbitTemplate;
    private final Duration emergencyTimeout;

    public ConfirmedRabbitOutboxSender(
            @Qualifier("rabbitTemplate") RabbitTemplate rabbitTemplate,
            @Value("${oncebox.outbox.sender.emergency-timeout:120s}") Duration emergencyTimeout) {
        if (!Boolean.TRUE.equals(rabbitTemplate.isMandatoryFor(new Message(new byte[0])))) {
            throw new IllegalStateException("RabbitTemplate must be configured with mandatory=true");
        }
        this.rabbitTemplate = rabbitTemplate;
        this.emergencyTimeout = emergencyTimeout;
    }

    @Override
    public SenderResult sendEvents(String exchange, List<OutboxEvent> events) {
        if (events.isEmpty()) {
            return SenderResult.empty();
        }

        Set<UUID> processedIds = new HashSet<>();
        Set<UUID> failedIds = new HashSet<>();
        List<PendingEvent> pending = new ArrayList<>(events.size());
        for (OutboxEvent event : events) {
            CorrelationData correlation = new CorrelationData(event.getId().toString());
            try {
                rabbitTemplate.send(exchange, event.getEventType(), message(event), correlation);
                pending.add(new PendingEvent(event.getId(), correlation));
            } catch (AmqpException e) {
                failedIds.add(event.getId());
                log.error("Could not send Rabbit outbox event {} to exchange {}", event.getId(), exchange, e);
            }
        }

        long deadline = System.nanoTime() + emergencyTimeout.toNanos();
        for (int index = 0; index < pending.size(); index++) {
            PendingEvent event = pending.get(index);
            long remaining = deadline - System.nanoTime();
            if (remaining <= 0) {
                failPending(pending, index, failedIds);
                log.error("RabbitMQ did not confirm outbox events within {}", emergencyTimeout);
                break;
            }

            try {
                Confirm confirm = event.correlation().getFuture().get(remaining, TimeUnit.NANOSECONDS);
                ReturnedMessage returned = event.correlation().getReturned();
                if (!confirm.isAck()) {
                    failedIds.add(event.eventId());
                    log.error("RabbitMQ negatively acknowledged outbox event {}: {}",
                            event.eventId(), confirm.getReason());
                } else if (returned != null) {
                    failedIds.add(event.eventId());
                    log.error("RabbitMQ returned outbox event {} from exchange {} with routing key {}: {} ({})",
                            event.eventId(), returned.getExchange(), returned.getRoutingKey(),
                            returned.getReplyText(), returned.getReplyCode());
                } else {
                    processedIds.add(event.eventId());
                }
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                failPending(pending, index, failedIds);
                log.error("Interrupted while waiting for RabbitMQ to confirm outbox events", e);
                break;
            } catch (ExecutionException e) {
                failedIds.add(event.eventId());
                log.error("Could not confirm Rabbit outbox event {}", event.eventId(), e.getCause());
            } catch (TimeoutException e) {
                failPending(pending, index, failedIds);
                log.error("RabbitMQ did not confirm outbox events within {}", emergencyTimeout, e);
                break;
            }
        }

        return new SenderResult(processedIds, failedIds);
    }

    private static Message message(OutboxEvent event) {
        MessageProperties properties = new MessageProperties();
        properties.setDeliveryMode(MessageDeliveryMode.PERSISTENT);
        properties.setHeader(OnceboxHeaders.EVENT_ID.getValue(), event.getId().toString());
        properties.setHeader(OnceboxHeaders.EVENT_TYPE.getValue(), event.getEventType());
        properties.setHeader(OnceboxHeaders.EVENT_PAYLOAD_TYPE.getValue(), event.getPayloadType());
        return new Message(event.getPayload().getBytes(StandardCharsets.UTF_8), properties);
    }

    private static void failPending(List<PendingEvent> pending, int start, Set<UUID> failedIds) {
        for (int index = start; index < pending.size(); index++) {
            failedIds.add(pending.get(index).eventId());
        }
    }

    private record PendingEvent(UUID eventId, CorrelationData correlation) {
    }
}
