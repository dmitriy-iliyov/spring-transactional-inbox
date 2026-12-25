package io.github.inbox.order.web;

import io.github.inbox.order.support.ApplicationIntegrationTest;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.web.servlet.MockMvc;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@AutoConfigureMockMvc
@ActiveProfiles("prod")
@TestPropertySource(properties = "app.logging.json.enabled=false")
class OutboxDlqProdIntegrationTest extends ApplicationIntegrationTest {

    private final MockMvc mockMvc;

    OutboxDlqProdIntegrationTest(MockMvc mockMvc) {
        this.mockMvc = mockMvc;
    }

    @Test
    @DisplayName("IT DLQ in prod should hide reads and writes by default and leave the orders API available")
    void outboxDlq_whenInProdByDefault_shouldHideOnlyDlqEndpoints() throws Exception {
        // when / then
        mockMvc.perform(get("/api/outbox-dlq/events/count")).andExpect(status().isNotFound());
        mockMvc.perform(get("/api/outbox-dlq/events/batch")).andExpect(status().isNotFound());
        mockMvc.perform(patch("/api/outbox-dlq/events/batch")).andExpect(status().isNotFound());
        mockMvc.perform(delete("/api/outbox-dlq/events/batch")).andExpect(status().isNotFound());
        mockMvc.perform(get("/api/v1/orders/0")).andExpect(status().isBadRequest());
    }
}
