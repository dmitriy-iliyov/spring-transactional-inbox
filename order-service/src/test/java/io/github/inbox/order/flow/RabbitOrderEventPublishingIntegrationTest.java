package io.github.inbox.order.flow;

import com.fasterxml.jackson.databind.ObjectMapper;
import io.github.inbox.contract.EventTypes;
import io.github.inbox.order.support.Containers;
import io.github.inbox.order.support.PostgresIntegrationTest;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.amqp.core.AmqpAdmin;
import org.springframework.amqp.core.BindingBuilder;
import org.springframework.amqp.core.Message;
import org.springframework.amqp.core.Queue;
import org.springframework.amqp.core.TopicExchange;
import org.springframework.amqp.rabbit.core.RabbitTemplate;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.context.TestConstructor;
import org.springframework.test.web.servlet.MockMvc;

import java.util.UUID;

import static io.github.inbox.order.support.Await.awaitAtMost;
import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("rabbit")
@TestConstructor(autowireMode = TestConstructor.AutowireMode.ALL)
class RabbitOrderEventPublishingIntegrationTest extends PostgresIntegrationTest {

    private static final String EVENT_ID_HEADER = "oncebox_event_id";
    private static final String EVENT_TYPE_HEADER = "oncebox_event_type";

    private final MockMvc mockMvc;
    private final JdbcTemplate jdbc;
    private final ObjectMapper objectMapper;
    private final RabbitTemplate rabbitTemplate;
    private final AmqpAdmin amqpAdmin;
    private final TopicExchange ordersEventsExchange;

    private String testQueueName;

    RabbitOrderEventPublishingIntegrationTest(MockMvc mockMvc,
                                              JdbcTemplate jdbc,
                                              ObjectMapper objectMapper,
                                              RabbitTemplate rabbitTemplate,
                                              AmqpAdmin amqpAdmin,
                                              TopicExchange ordersEventsExchange) {
        this.mockMvc = mockMvc;
        this.jdbc = jdbc;
        this.objectMapper = objectMapper;
        this.rabbitTemplate = rabbitTemplate;
        this.amqpAdmin = amqpAdmin;
        this.ordersEventsExchange = ordersEventsExchange;
    }

    @DynamicPropertySource
    static void rabbitProperties(DynamicPropertyRegistry registry) {
        Containers.startRabbitMQ();
        registry.add("spring.rabbitmq.host", Containers.RABBITMQ::getHost);
        registry.add("spring.rabbitmq.port", Containers.RABBITMQ::getAmqpPort);
        registry.add("spring.rabbitmq.username", Containers.RABBITMQ::getAdminUsername);
        registry.add("spring.rabbitmq.password", Containers.RABBITMQ::getAdminPassword);
    }

    @BeforeEach
    void setUp() {
        testQueueName = "order-created-test-" + UUID.randomUUID();
        Queue queue = new Queue(testQueueName, false, false, true);
        amqpAdmin.declareQueue(queue);
        amqpAdmin.declareBinding(
                BindingBuilder.bind(queue).to(ordersEventsExchange).with(EventTypes.ORDER_CREATED));
    }

    @AfterEach
    void tearDown() {
        if (testQueueName != null) {
            amqpAdmin.deleteQueue(testQueueName);
        }
    }

    @Test
    @DisplayName("IT create order when Rabbit profile is active should publish logged event headers")
    void createOrder_whenRabbitProfileIsActive_shouldPublishEventWithLoggedHeaders() throws Exception {
        String response = mockMvc.perform(post("/api/v1/orders")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(order("jane.doe@example.com")))
                .andExpect(status().isCreated())
                .andReturn().getResponse().getContentAsString();
        long orderId = objectMapper.readTree(response).get("id").asLong();

        UUID eventId = loggedEventId(orderId);
        Message message = awaitAtMost().until(
                () -> rabbitTemplate.receive(testQueueName),
                received -> received != null);

        assertThat(message.getMessageProperties().getHeaders())
                .containsEntry(EVENT_ID_HEADER, eventId.toString())
                .containsEntry(EVENT_TYPE_HEADER, EventTypes.ORDER_CREATED);
    }

    private UUID loggedEventId(long orderId) {
        return jdbc.queryForObject(
                "SELECT id FROM published_events WHERE event_type = ? AND payload::jsonb ->> 'orderId' = ?",
                UUID.class, EventTypes.ORDER_CREATED, String.valueOf(orderId));
    }

    private static String order(String email) {
        return """
                {"customerId": 42, "customerEmail": "%s", "currency": "EUR",
                 "lines": [{"productId": "sku-1", "quantity": 2, "unitPrice": 10.50}]}
                """.formatted(email);
    }
}
