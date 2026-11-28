package io.github.inbox.orderdebezium.events;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class EventPublisherUnitTest {

    private static final Instant NOW = Instant.parse("2026-11-14T10:00:00Z");

    @Mock
    private OutboxRepository outbox;

    private EventPublisher tested;

    @BeforeEach
    void setUp() {
        tested = new EventPublisher(outbox, new ObjectMapper(), Clock.fixed(NOW, ZoneOffset.UTC));
    }

    @Test
    @DisplayName("UT publish() should save an outbox row with a unique UUID and serialized payload")
    void publish_shouldSaveOutboxRowWithUniqueIdAndPayload() {
        // given
        Map<String, Object> payload = Map.of("orderId", 7L, "status", "CREATED");

        // when
        UUID eventId = tested.publish("Order", "7", "order-created", payload);

        // then
        ArgumentCaptor<OutboxEntity> captor = ArgumentCaptor.forClass(OutboxEntity.class);
        verify(outbox).save(captor.capture());
        OutboxEntity saved = captor.getValue();
        assertThat(saved.getId()).isEqualTo(eventId);
        assertThat(saved.getAggregateType()).isEqualTo("Order");
        assertThat(saved.getAggregateId()).isEqualTo("7");
        assertThat(saved.getType()).isEqualTo("order-created");
        assertThat(saved.getPayload()).contains("\"orderId\":7").contains("\"status\":\"CREATED\"");
        assertThat(saved.getCreatedAt()).isEqualTo(NOW);
    }

    @Test
    @DisplayName("UT publish() when serialization fails should throw IllegalStateException without saving")
    void publish_whenSerializationFails_shouldThrowWithoutSaving(@Mock ObjectMapper failingMapper) throws Exception {
        // given
        EventPublisher publisher = new EventPublisher(outbox, failingMapper, Clock.fixed(NOW, ZoneOffset.UTC));
        when(failingMapper.writeValueAsString("bad")).thenThrow(new JsonProcessingException("boom") {});

        // when / then
        assertThatThrownBy(() -> publisher.publish("Order", "1", "order-created", "bad"))
                .isInstanceOf(IllegalStateException.class);
        verifyNoInteractions(outbox);
    }
}
