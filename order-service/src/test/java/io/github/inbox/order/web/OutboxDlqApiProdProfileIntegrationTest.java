package io.github.inbox.order.web;

import io.github.inbox.order.support.ApplicationIntegrationTest;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.web.servlet.MockMvc;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@AutoConfigureMockMvc
@ActiveProfiles("prod")
@TestPropertySource(properties = "app.logging.json.enabled=false")
class OutboxDlqApiProdProfileIntegrationTest extends ApplicationIntegrationTest {

    private final MockMvc mockMvc;

    OutboxDlqApiProdProfileIntegrationTest(MockMvc mockMvc) {
        this.mockMvc = mockMvc;
    }

    @Test
    @DisplayName("IT DLQ API in the prod profile should answer 404 by default while other endpoints stay reachable")
    void dlqApi_inProdProfile_shouldAnswerNotFoundByDefault() throws Exception {
        // when / then
        mockMvc.perform(get("/api/outbox-dlq/events/count"))
                .andExpect(status().isNotFound());
        mockMvc.perform(get("/api/outbox-dlq/events/batch")
                        .param("batchNumber", "0")
                        .param("batchSize", "10"))
                .andExpect(status().isNotFound());
        mockMvc.perform(get("/actuator/health"))
                .andExpect(status().isOk());
    }
}
