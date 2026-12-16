package io.github.inbox.order.flow;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import io.github.dmitriyiliyov.oncebox.core.outbox.EventStatus;
import io.github.dmitriyiliyov.oncebox.core.outbox.dlq.DlqStatus;
import io.github.dmitriyiliyov.oncebox.core.outbox.dlq.OutboxDlqEvent;
import io.github.dmitriyiliyov.oncebox.core.outbox.dlq.OutboxDlqManager;
import io.github.inbox.contract.EventTypes;
import io.github.inbox.contract.OrderCreatedEvent;
import io.github.inbox.contract.OrderLine;
import io.github.inbox.contract.Topics;
import io.github.inbox.order.support.ApplicationIntegrationTest;
import io.github.inbox.order.support.Containers;
import io.github.inbox.order.support.RecordingKafkaConsumer;
import org.apache.kafka.clients.consumer.ConsumerRecord;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.http.MediaType;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.web.servlet.MockMvc;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import static io.github.inbox.order.support.Await.awaitAtMost;
import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.hasItem;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * Dead-lettered outbox events inspected and retried over {@code /api/outbox-dlq/events}.
 */
@AutoConfigureMockMvc
@TestPropertySource(properties = {
        "oncebox.outbox.dlq.transfer-from.polling.type=fixed",
        "oncebox.outbox.dlq.transfer-from.polling.initial-delay=200ms",
        "oncebox.outbox.dlq.transfer-from.polling.fixed-delay=200ms"
})
class OutboxDlqApiIntegrationTest extends ApplicationIntegrationTest {

    private static final String DLQ_API = "/api/outbox-dlq/events";
    private static final String EVENT_ID_HEADER = "oncebox_event_id";
    private static final String EVENT_TYPE_HEADER = "oncebox_event_type";
    private static final Instant NOW = Instant.parse("2026-11-14T10:00:00Z");

    private final MockMvc mockMvc;
    private final OutboxDlqManager dlqManager;
    private final ObjectMapper objectMapper;
    private RecordingKafkaConsumer kafka;

    OutboxDlqApiIntegrationTest(MockMvc mockMvc, OutboxDlqManager dlqManager, ObjectMapper objectMapper) {
        this.mockMvc = mockMvc;
        this.dlqManager = dlqManager;
        this.objectMapper = objectMapper;
    }

    @BeforeEach
    void setUp() {
        kafka = new RecordingKafkaConsumer(Containers.KAFKA.getBootstrapServers(), Topics.ORDER_EVENTS);
    }

    @AfterEach
    void tearDown() {
        kafka.close();
    }

    @Test
    @DisplayName("IT DLQ API when an event is in the DLQ should list it in batch and include it in count")
    void dlqApi_whenEventIsInDlq_shouldListInBatchAndIncludeInCount() throws Exception {
        // given
        UUID eventId = UUID.randomUUID();
        dlqManager.saveBatch(List.of(dlqEvent(eventId, 9001L)));

        // when / then
        String countBody = mockMvc.perform(get(DLQ_API + "/count")
                        .param("status", "MOVED")
                        .param("eventType", EventTypes.ORDER_CREATED))
                .andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString();
        assertThat(Long.parseLong(countBody.trim())).isGreaterThanOrEqualTo(1L);

        mockMvc.perform(get(DLQ_API + "/batch")
                        .param("status", "MOVED")
                        .param("eventType", EventTypes.ORDER_CREATED)
                        .param("batchNumber", "0")
                        .param("batchSize", "100"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[*].id", hasItem(eventId.toString())));
    }

    @Test
    @DisplayName("IT DLQ API when status is patched to TO_RETRY should deliver the event to Kafka under its original id")
    void dlqApi_whenPatchedToRetry_shouldDeliverToKafkaUnderOriginalId() throws Exception {
        // given
        UUID eventId = UUID.randomUUID();
        long orderId = 9002L;
        dlqManager.saveBatch(List.of(dlqEvent(eventId, orderId)));

        // when
        mockMvc.perform(patch(DLQ_API + "/{id}", eventId)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"status\": \"TO_RETRY\"}"))
                .andExpect(status().isNoContent());

        // then
        ConsumerRecord<String, String> record = awaitAtMost()
                .until(() -> kafka.findByHeader(EVENT_ID_HEADER, eventId.toString()), Optional::isPresent)
                .orElseThrow();
        assertThat(RecordingKafkaConsumer.header(record, EVENT_TYPE_HEADER)).isEqualTo(EventTypes.ORDER_CREATED);
        JsonNode payload = objectMapper.readTree(record.value());
        assertThat(payload.get("orderId").asLong()).isEqualTo(orderId);
        assertThat(payload.get("customerEmail").asText()).isEqualTo("dlq@example.com");
    }

    private OutboxDlqEvent dlqEvent(UUID eventId, long orderId) throws Exception {
        OrderCreatedEvent payload = new OrderCreatedEvent(
                orderId,
                42L,
                "dlq@example.com",
                List.of(new OrderLine("sku-1", 1, new BigDecimal("10.00"))),
                new BigDecimal("10.00"),
                "EUR",
                NOW
        );
        return new OutboxDlqEvent(
                eventId,
                EventStatus.FAILED,
                EventTypes.ORDER_CREATED,
                OrderCreatedEvent.class.getName(),
                objectMapper.writeValueAsString(payload),
                5,
                NOW,
                NOW,
                NOW,
                DlqStatus.MOVED,
                null
        );
    }
}
