package io.github.inbox.order.events;

import io.github.dmitriyiliyov.oncebox.core.OnceboxHeaders;
import io.github.dmitriyiliyov.oncebox.core.outbox.OutboxEvent;
import io.github.dmitriyiliyov.oncebox.core.outbox.SenderResult;
import io.github.inbox.contract.EventTypes;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.amqp.core.Message;
import org.springframework.amqp.core.MessageDeliveryMode;
import org.springframework.amqp.core.ReturnedMessage;
import org.springframework.amqp.rabbit.connection.CorrelationData;
import org.springframework.amqp.rabbit.core.RabbitTemplate;

import java.time.Duration;
import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.doReturn;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;

class ConfirmedRabbitOutboxSenderUnitTest {

    private static final String EXCHANGE = "orders.events";

    @Test
    @DisplayName("UT Rabbit sender rejects a template without mandatory publishing")
    void constructor_whenTemplateIsNotMandatory_shouldFailFast() {
        RabbitTemplate rabbitTemplate = mock(RabbitTemplate.class);
        doReturn(Boolean.FALSE).when(rabbitTemplate).isMandatoryFor(any(Message.class));

        assertThatThrownBy(() -> new ConfirmedRabbitOutboxSender(rabbitTemplate, Duration.ofSeconds(1)))
                .isInstanceOf(IllegalStateException.class)
                .hasMessage("RabbitTemplate must be configured with mandatory=true");
    }

    @Test
    @DisplayName("UT returned Rabbit event is failed even when the broker confirms it")
    void sendEvents_whenEventIsReturned_shouldRetryItInsteadOfMarkingItProcessed() {
        RabbitTemplate rabbitTemplate = mock(RabbitTemplate.class);
        doReturn(Boolean.TRUE).when(rabbitTemplate).isMandatoryFor(any(Message.class));
        doAnswer(invocation -> {
            String exchange = invocation.getArgument(0);
            String routingKey = invocation.getArgument(1);
            Message message = invocation.getArgument(2);
            CorrelationData correlation = invocation.getArgument(3);
            if (EventTypes.ORDER_CANCELLED.equals(routingKey)) {
                correlation.setReturned(new ReturnedMessage(message, 312, "NO_ROUTE", exchange, routingKey));
            }
            correlation.getFuture().complete(new CorrelationData.Confirm(true, "ack"));
            return null;
        }).when(rabbitTemplate).send(anyString(), anyString(), any(Message.class), any(CorrelationData.class));

        UUID routedId = UUID.randomUUID();
        UUID returnedId = UUID.randomUUID();
        OutboxEvent routed = new OutboxEvent(routedId, EventTypes.ORDER_CREATED, "OrderCreated", "{}");
        OutboxEvent returned = new OutboxEvent(returnedId, EventTypes.ORDER_CANCELLED, "OrderCancelled", "{}");

        SenderResult result = new ConfirmedRabbitOutboxSender(rabbitTemplate, Duration.ofSeconds(1))
                .sendEvents(EXCHANGE, List.of(routed, returned));

        assertThat(result.processedIds()).containsExactly(routedId);
        assertThat(result.failedIds()).containsExactly(returnedId);

        ArgumentCaptor<String> routingKeys = ArgumentCaptor.forClass(String.class);
        ArgumentCaptor<Message> messages = ArgumentCaptor.forClass(Message.class);
        verify(rabbitTemplate, times(2)).send(eq(EXCHANGE), routingKeys.capture(), messages.capture(),
                any(CorrelationData.class));
        assertThat(routingKeys.getAllValues())
                .containsExactly(EventTypes.ORDER_CREATED, EventTypes.ORDER_CANCELLED);
        String eventIdHeader = messages.getAllValues().get(0).getMessageProperties()
                .getHeader(OnceboxHeaders.EVENT_ID.getValue());
        String eventTypeHeader = messages.getAllValues().get(0).getMessageProperties()
                .getHeader(OnceboxHeaders.EVENT_TYPE.getValue());
        assertThat(eventIdHeader).isEqualTo(routedId.toString());
        assertThat(eventTypeHeader).isEqualTo(EventTypes.ORDER_CREATED);
        String payloadTypeHeader = messages.getAllValues().get(0).getMessageProperties()
                .getHeader(OnceboxHeaders.EVENT_PAYLOAD_TYPE.getValue());
        assertThat(payloadTypeHeader).isEqualTo("OrderCreated");
        assertThat(messages.getAllValues().get(0).getMessageProperties().getDeliveryMode())
                .isEqualTo(MessageDeliveryMode.PERSISTENT);
    }

    @Test
    @DisplayName("UT negatively acknowledged Rabbit event is retryable")
    void sendEvents_whenEventIsNacked_shouldRetryIt() {
        RabbitTemplate rabbitTemplate = mock(RabbitTemplate.class);
        doReturn(Boolean.TRUE).when(rabbitTemplate).isMandatoryFor(any(Message.class));
        doAnswer(invocation -> {
            CorrelationData correlation = invocation.getArgument(3);
            correlation.getFuture().complete(new CorrelationData.Confirm(false, "nack"));
            return null;
        }).when(rabbitTemplate).send(anyString(), anyString(), any(Message.class), any(CorrelationData.class));

        UUID eventId = UUID.randomUUID();
        OutboxEvent event = new OutboxEvent(eventId, EventTypes.ORDER_CREATED, "OrderCreated", "{}");

        SenderResult result = new ConfirmedRabbitOutboxSender(rabbitTemplate, Duration.ofSeconds(1))
                .sendEvents(EXCHANGE, List.of(event));

        assertThat(result.processedIds()).isEmpty();
        assertThat(result.failedIds()).containsExactly(eventId);
    }

    @Test
    @DisplayName("UT unconfirmed Rabbit event is retryable after the emergency timeout")
    void sendEvents_whenConfirmationTimesOut_shouldRetryIt() {
        RabbitTemplate rabbitTemplate = mock(RabbitTemplate.class);
        doReturn(Boolean.TRUE).when(rabbitTemplate).isMandatoryFor(any(Message.class));
        UUID eventId = UUID.randomUUID();
        OutboxEvent event = new OutboxEvent(eventId, EventTypes.ORDER_CREATED, "OrderCreated", "{}");

        SenderResult result = new ConfirmedRabbitOutboxSender(rabbitTemplate, Duration.ZERO)
                .sendEvents(EXCHANGE, List.of(event));

        assertThat(result.processedIds()).isEmpty();
        assertThat(result.failedIds()).containsExactly(eventId);
    }
}
