package io.github.inbox.order.flow;

import com.fasterxml.jackson.databind.ObjectMapper;
import io.github.dmitriyiliyov.oncebox.core.outbox.EventStatus;
import io.github.dmitriyiliyov.oncebox.core.outbox.dlq.DlqStatus;
import io.github.dmitriyiliyov.oncebox.core.outbox.dlq.OutboxDlqEvent;
import io.github.dmitriyiliyov.oncebox.core.outbox.dlq.OutboxDlqManager;
import io.github.inbox.contract.EventTypes;
import io.github.inbox.contract.OrderCancelledEvent;
import io.github.inbox.contract.Topics;
import io.github.inbox.order.support.ApplicationIntegrationTest;
import io.github.inbox.order.support.Containers;
import io.github.inbox.order.support.RecordingKafkaConsumer;
import org.apache.kafka.clients.consumer.ConsumerRecord;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.http.MediaType;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.web.servlet.MockMvc;

import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import static io.github.inbox.order.support.Await.awaitAtMost;
import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@AutoConfigureMockMvc
@ActiveProfiles("prod")
@TestPropertySource(properties = {
        "app.outbox-dlq-api.enabled=true",
        "app.logging.json.enabled=false",
        "oncebox.outbox.dlq.transfer-from.polling.initial-delay=1s",
        "oncebox.outbox.dlq.transfer-from.polling.max-fixed-delay=1s"
})
class OutboxDlqIntegrationTest extends ApplicationIntegrationTest {

    private static final String EVENTS = "/api/outbox-dlq/events";

    private final MockMvc mockMvc;
    private final OutboxDlqManager dlq;
    private final ObjectMapper objectMapper;

    OutboxDlqIntegrationTest(MockMvc mockMvc, OutboxDlqManager dlq, ObjectMapper objectMapper) {
        this.mockMvc = mockMvc;
        this.dlq = dlq;
        this.objectMapper = objectMapper;
    }

    @Test
    @DisplayName("IT DLQ when enabled in prod should list, count and retry an event under its original id")
    void outboxDlq_whenEnabledInProd_shouldListCountAndRetryWithOriginalId() throws Exception {
        // given
        UUID id = UUID.randomUUID();
        Instant now = Instant.parse("2026-11-14T10:00:00Z");
        String payload = objectMapper.writeValueAsString(new OrderCancelledEvent(7L, 42L, "Ordered by mistake", now));
        dlq.saveBatch(List.of(new OutboxDlqEvent(id, EventStatus.FAILED, EventTypes.ORDER_CANCELLED,
                OrderCancelledEvent.class.getName(), payload, 5, now, now, now, DlqStatus.MOVED, null)));

        mockMvc.perform(get(EVENTS + "/batch").param("batchNumber", "0").param("batchSize", "10")
                        .param("status", "MOVED").param("eventType", EventTypes.ORDER_CANCELLED))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[0].id").value(id.toString()));
        mockMvc.perform(get(EVENTS + "/count").param("status", "MOVED").param("eventType", EventTypes.ORDER_CANCELLED))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$").value(1));

        // when
        mockMvc.perform(patch(EVENTS + "/{id}", id)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"status\":\"TO_RETRY\"}"))
                .andExpect(status().isNoContent());

        // then
        try (RecordingKafkaConsumer kafka =
                     new RecordingKafkaConsumer(Containers.KAFKA.getBootstrapServers(), Topics.ORDER_EVENTS)) {
            ConsumerRecord<String, String> record = awaitAtMost().until(
                    () -> kafka.findByHeader("oncebox_event_id", id.toString()), Optional::isPresent).orElseThrow();
            assertThat(RecordingKafkaConsumer.header(record, "oncebox_event_type"))
                    .isEqualTo(EventTypes.ORDER_CANCELLED);
            assertThat(record.value()).isEqualTo(payload);
        }
    }
}
