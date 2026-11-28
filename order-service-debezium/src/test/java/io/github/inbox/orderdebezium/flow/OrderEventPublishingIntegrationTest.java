package io.github.inbox.orderdebezium.flow;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import io.github.inbox.contract.EventTypes;
import io.github.inbox.orderdebezium.events.OutboxRepository;
import io.github.inbox.orderdebezium.support.ApplicationIntegrationTest;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;
import org.springframework.test.web.servlet.MockMvc;

import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.reset;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * An order placed or cancelled over HTTP writes the order and a Debezium outbox row in one transaction.
 */
@AutoConfigureMockMvc
class OrderEventPublishingIntegrationTest extends ApplicationIntegrationTest {

    @MockitoSpyBean
    private OutboxRepository outboxRepository;

    private final MockMvc mockMvc;
    private final JdbcTemplate jdbc;
    private final ObjectMapper objectMapper;

    OrderEventPublishingIntegrationTest(MockMvc mockMvc, JdbcTemplate jdbc, ObjectMapper objectMapper) {
        this.mockMvc = mockMvc;
        this.jdbc = jdbc;
        this.objectMapper = objectMapper;
    }

    @AfterEach
    void tearDown() {
        reset(outboxRepository);
    }

    @Test
    @DisplayName("IT create order should write one Debezium outbox row with OrderCreatedEvent payload")
    void createOrder_shouldWriteOneOutboxRow() throws Exception {
        // when
        long orderId = createOrder("jane.doe@example.com");

        // then
        List<Map<String, Object>> rows = jdbc.queryForList(
                "SELECT id, aggregatetype, aggregateid, type, payload::text AS payload, created_at " +
                        "FROM outbox WHERE aggregateid = ?",
                String.valueOf(orderId)
        );
        assertThat(rows).hasSize(1);
        Map<String, Object> row = rows.getFirst();
        assertThat(row.get("id")).isInstanceOf(UUID.class);
        assertThat(row.get("aggregatetype")).isEqualTo("Order");
        assertThat(row.get("aggregateid")).isEqualTo(String.valueOf(orderId));
        assertThat(row.get("type")).isEqualTo(EventTypes.ORDER_CREATED);
        assertThat(row.get("created_at")).isNotNull();

        JsonNode payload = objectMapper.readTree((String) row.get("payload"));
        assertThat(payload.get("orderId").asLong()).isEqualTo(orderId);
        assertThat(payload.get("customerEmail").asText()).isEqualTo("jane.doe@example.com");
        assertThat(payload.get("lines").get(0).get("productId").asText()).isEqualTo("sku-1");
        assertThat(payload.get("createdAt").isTextual()).isTrue();
    }

    @Test
    @DisplayName("IT cancel order should write a new outbox row with OrderCancelledEvent payload")
    void cancelOrder_shouldWriteOutboxRow() throws Exception {
        // given
        long orderId = createOrder("john.doe@example.com");

        // when
        mockMvc.perform(post("/api/v1/orders/{id}/cancel", orderId)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                { "reason": "changed mind" }
                                """))
                .andExpect(status().isOk());

        // then
        List<Map<String, Object>> rows = jdbc.queryForList(
                "SELECT id, type, payload::text AS payload FROM outbox WHERE aggregateid = ? ORDER BY created_at",
                String.valueOf(orderId)
        );
        assertThat(rows).hasSize(2);
        assertThat(rows.get(0).get("id")).isNotEqualTo(rows.get(1).get("id"));
        assertThat(rows.get(1).get("type")).isEqualTo(EventTypes.ORDER_CANCELLED);

        JsonNode payload = objectMapper.readTree((String) rows.get(1).get("payload"));
        assertThat(payload.get("orderId").asLong()).isEqualTo(orderId);
        assertThat(payload.get("reason").asText()).isEqualTo("changed mind");
        assertThat(payload.get("cancelledAt").isTextual()).isTrue();
    }

    @Test
    @DisplayName("IT create order when outbox insert fails should roll back both order and outbox row")
    void createOrder_whenOutboxInsertFails_shouldRollBackBoth() throws Exception {
        // given
        doThrow(new RuntimeException("simulated outbox failure")).when(outboxRepository).save(any());
        Integer ordersBefore = jdbc.queryForObject("SELECT COUNT(*) FROM orders", Integer.class);
        Integer outboxBefore = jdbc.queryForObject("SELECT COUNT(*) FROM outbox", Integer.class);

        // when
        mockMvc.perform(post("/api/v1/orders")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "customerId": 42,
                                  "customerEmail": "rollback@example.com",
                                  "currency": "EUR",
                                  "lines": [
                                    { "productId": "sku-1", "quantity": 1, "unitPrice": 5.00 }
                                  ]
                                }
                                """))
                .andExpect(status().is5xxServerError());

        // then
        Integer ordersAfter = jdbc.queryForObject("SELECT COUNT(*) FROM orders", Integer.class);
        Integer outboxAfter = jdbc.queryForObject("SELECT COUNT(*) FROM outbox", Integer.class);
        assertThat(ordersAfter).isEqualTo(ordersBefore);
        assertThat(outboxAfter).isEqualTo(outboxBefore);
    }

    private long createOrder(String email) throws Exception {
        String body = mockMvc.perform(post("/api/v1/orders")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "customerId": 42,
                                  "customerEmail": "%s",
                                  "currency": "EUR",
                                  "lines": [
                                    { "productId": "sku-1", "quantity": 2, "unitPrice": 10.50 }
                                  ]
                                }
                                """.formatted(email)))
                .andExpect(status().isCreated())
                .andReturn()
                .getResponse()
                .getContentAsString();
        return objectMapper.readTree(body).get("id").asLong();
    }
}
