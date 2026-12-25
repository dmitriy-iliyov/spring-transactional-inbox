package io.github.inbox.orderdebezium.flow;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import io.github.inbox.contract.EventTypes;
import io.github.inbox.contract.OrderCancelledEvent;
import io.github.inbox.contract.OrderCreatedEvent;
import io.github.inbox.contract.OrderLine;
import io.github.inbox.orderdebezium.api.OrderResponse;
import io.github.inbox.orderdebezium.order.OrderOutbox;
import io.github.inbox.orderdebezium.web.Problem;
import io.github.inbox.orderdebezium.web.ProblemTypes;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIf;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.testcontainers.service.connection.ServiceConnection;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.TestConstructor;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.transaction.IllegalTransactionStateException;
import org.testcontainers.DockerClientFactory;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest
@AutoConfigureMockMvc
@Testcontainers
@EnabledIf("dockerAvailableOrCi")
@TestConstructor(autowireMode = TestConstructor.AutowireMode.ALL)
class OrderOutboxIntegrationTest {

    private static final String ORDERS = "/api/v1/orders";
    private static final String REQUEST = """
            {"customerId":42,"customerEmail":"jane@example.com","currency":"EUR",
             "lines":[{"productId":"sku-1","quantity":2,"unitPrice":10.50}]}
            """;

    @Container
    @ServiceConnection
    static final PostgreSQLContainer<?> POSTGRES = new PostgreSQLContainer<>("postgres:18.7");

    private final MockMvc mvc;
    private final JdbcTemplate jdbc;
    private final ObjectMapper mapper;
    private final OrderOutbox outbox;

    OrderOutboxIntegrationTest(MockMvc mvc, JdbcTemplate jdbc, ObjectMapper mapper, OrderOutbox outbox) {
        this.mvc = mvc;
        this.jdbc = jdbc;
        this.mapper = mapper;
        this.outbox = outbox;
    }

    static boolean dockerAvailableOrCi() {
        return System.getenv("CI") != null || DockerClientFactory.instance().isDockerAvailable();
    }

    @AfterEach
    void cleanUp() {
        jdbc.execute("ALTER TABLE outbox DROP CONSTRAINT IF EXISTS reject_new_events");
        jdbc.execute("TRUNCATE order_lines, orders, outbox");
    }

    @Test
    @DisplayName("IT create() should commit one order and one Debezium row with the contract payload")
    void create_whenValid_shouldCommitOneOrderAndEvent() throws Exception {
        // when
        OrderResponse order = createOrder();

        // then
        mvc.perform(get(ORDERS + "/{id}", order.id()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("CREATED"))
                .andExpect(jsonPath("$.totalAmount").value(21.0));
        assertThat(countEvents()).isOne();
        OrderCreatedEvent expected = new OrderCreatedEvent(order.id(), 42L, "jane@example.com",
                List.of(new OrderLine("sku-1", 2, new BigDecimal("10.50"))),
                new BigDecimal("21.00"), "EUR", order.createdAt());
        assertEvent(order.id(), EventTypes.ORDER_CREATED, expected);
    }

    @Test
    @DisplayName("IT cancel() should keep the order key, use a new event id and reject a second cancellation")
    void cancel_whenRepeated_shouldCommitOnlyOneCancellation() throws Exception {
        // given
        OrderResponse order = createOrder();
        UUID createdId = eventId(EventTypes.ORDER_CREATED);

        // when
        MvcResult result = mvc.perform(post(ORDERS + "/{id}/cancel", order.id())
                        .contentType(MediaType.APPLICATION_JSON).content("{\"reason\":\"duplicate\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("CANCELLED"))
                .andReturn();

        // then
        OrderResponse cancelled = mapper.readValue(result.getResponse().getContentAsByteArray(), OrderResponse.class);
        mvc.perform(post(ORDERS + "/{id}/cancel", order.id())
                        .contentType(MediaType.APPLICATION_JSON).content("{}"))
                .andExpect(status().isConflict());
        assertThat(countEvents()).isEqualTo(2);
        assertThat(eventId(EventTypes.ORDER_CREATED)).isEqualTo(createdId);
        assertThat(eventId(EventTypes.ORDER_CANCELLED)).isNotEqualTo(createdId);
        assertEvent(order.id(), EventTypes.ORDER_CANCELLED,
                new OrderCancelledEvent(order.id(), 42L, "duplicate", cancelled.cancelledAt()));
    }

    @Test
    @DisplayName("IT create() when PostgreSQL rejects the outbox insert should roll back the order and its lines")
    void create_whenOutboxInsertFails_shouldRollBackOrderAndLines() throws Exception {
        // given
        rejectNewEvents();

        // when
        MvcResult result = mvc.perform(post(ORDERS).contentType(MediaType.APPLICATION_JSON).content(REQUEST))
                .andExpect(status().isInternalServerError())
                .andReturn();

        // then
        assertRejectedInsert(result);
        assertThat(jdbc.queryForObject("SELECT count(*) FROM orders", Long.class)).isZero();
        assertThat(jdbc.queryForObject("SELECT count(*) FROM order_lines", Long.class)).isZero();
        assertThat(countEvents()).isZero();
    }

    @Test
    @DisplayName("IT cancel() when PostgreSQL rejects the outbox insert should leave the original order intact")
    void cancel_whenOutboxInsertFails_shouldRollBackCancellation() throws Exception {
        // given
        OrderResponse order = createOrder();
        UUID createdId = eventId(EventTypes.ORDER_CREATED);
        rejectNewEvents();

        // when
        MvcResult result = mvc.perform(post(ORDERS + "/{id}/cancel", order.id())
                        .contentType(MediaType.APPLICATION_JSON).content("{}"))
                .andExpect(status().isInternalServerError())
                .andReturn();

        // then
        assertRejectedInsert(result);
        mvc.perform(get(ORDERS + "/{id}", order.id()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("CREATED"))
                .andExpect(jsonPath("$.cancelledAt").doesNotExist());
        assertThat(countEvents()).isOne();
        assertThat(eventId(EventTypes.ORDER_CREATED)).isEqualTo(createdId);
    }

    @Test
    @DisplayName("IT append() without an order transaction should refuse to write")
    void append_whenOutsideTransaction_shouldRefuseToWrite() {
        // given
        OrderCancelledEvent event = new OrderCancelledEvent(7L, 42L, null, Instant.EPOCH);

        // when / then
        assertThatThrownBy(() -> outbox.append(event)).isInstanceOf(IllegalTransactionStateException.class);
        assertThat(countEvents()).isZero();
    }

    @Test
    @DisplayName("IT create() when a line is invalid should report the field and write nothing")
    void create_whenLineIsInvalid_shouldRejectOrder() throws Exception {
        // given
        String invalid = REQUEST.replace("\"quantity\":2", "\"quantity\":0");

        // when
        MvcResult result = mvc.perform(post(ORDERS).contentType(MediaType.APPLICATION_JSON).content(invalid))
                .andExpect(status().isBadRequest())
                .andReturn();

        // then
        Problem problem = mapper.readValue(result.getResponse().getContentAsByteArray(), Problem.class);
        assertThat(problem.type()).isEqualTo(ProblemTypes.VALIDATION_FAILED);
        assertThat(problem.status()).isEqualTo(400);
        assertThat(problem.path()).isEqualTo(ORDERS);
        assertThat(problem.errors()).containsExactly(
                new Problem.ProblemFieldError("lines[0].quantity", "quantity must be positive"));
        assertThat(jdbc.queryForObject("SELECT count(*) FROM orders", Long.class)).isZero();
        assertThat(countEvents()).isZero();
    }

    @Test
    @DisplayName("IT get() when an id is invalid or missing should distinguish 400 from 404")
    void get_whenIdIsInvalidOrMissing_shouldIdentifyTheProblem() throws Exception {
        // when / then
        mvc.perform(get(ORDERS + "/0"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errors[0].field").value("id"));
        mvc.perform(get(ORDERS + "/7"))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.detail").value("Order 7 not found"));
    }

    @Test
    @DisplayName("IT cancel() when the reason is too long should name the field and write no event")
    void cancel_whenReasonIsTooLong_shouldRejectRequest() throws Exception {
        // given
        OrderResponse order = createOrder();
        String body = "{\"reason\":\"%s\"}".formatted("x".repeat(501));

        // when / then
        mvc.perform(post(ORDERS + "/{id}/cancel", order.id()).contentType(MediaType.APPLICATION_JSON).content(body))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errors[0].field").value("reason"));
        assertThat(countEvents()).isOne();
    }

    @Test
    @DisplayName("IT create() when JSON is malformed should return a problem with the request path")
    void create_whenBodyIsMalformed_shouldReportRequestPath() throws Exception {
        // when / then
        mvc.perform(post(ORDERS).contentType(MediaType.APPLICATION_JSON).content("{"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.path").value(ORDERS));
        assertThat(countEvents()).isZero();
    }

    @Test
    @DisplayName("IT api-docs should describe the order response and problem details")
    void apiDocs_whenRequested_shouldDocumentOrderAndProblem() throws Exception {
        // when / then
        mvc.perform(get("/v3/api-docs"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.paths['/api/v1/orders'].post.responses['201'].content['*/*'].schema.$ref")
                        .value("#/components/schemas/OrderResponse"))
                .andExpect(jsonPath("$.paths['/api/v1/orders/{id}'].get.responses['404']"
                        + ".content['application/problem+json'].schema.$ref").value("#/components/schemas/Problem"));
    }

    private OrderResponse createOrder() throws Exception {
        MvcResult result = mvc.perform(post(ORDERS).contentType(MediaType.APPLICATION_JSON).content(REQUEST))
                .andExpect(status().isCreated())
                .andReturn();
        OrderResponse order = mapper.readValue(result.getResponse().getContentAsByteArray(), OrderResponse.class);
        assertThat(result.getResponse().getHeader("Location"))
                .isEqualTo("http://localhost" + ORDERS + "/" + order.id());
        return order;
    }

    private void assertEvent(Long orderId, String type, Object expected) throws Exception {
        assertThat(eventId(type)).isNotNull();
        String payload = jdbc.queryForObject("""
                SELECT payload::text FROM outbox
                 WHERE aggregatetype = 'order' AND aggregateid = ? AND type = ? AND created_at IS NOT NULL
                """, String.class, orderId.toString(), type);
        JsonNode expectedJson = mapper.readTree(mapper.writeValueAsString(expected));
        assertThat(mapper.readTree(payload)).isEqualTo(expectedJson);
    }

    private UUID eventId(String type) {
        return jdbc.queryForObject("SELECT id FROM outbox WHERE type = ?", UUID.class, type);
    }

    private long countEvents() {
        return jdbc.queryForObject("SELECT count(*) FROM outbox", Long.class);
    }

    private void rejectNewEvents() {
        // NOT VALID leaves the committed creation event in place when testing a failed cancellation.
        jdbc.execute("ALTER TABLE outbox ADD CONSTRAINT reject_new_events CHECK (false) NOT VALID");
    }

    private static void assertRejectedInsert(MvcResult result) {
        assertThat(result.getResolvedException())
                .isInstanceOf(DataIntegrityViolationException.class)
                .hasStackTraceContaining("reject_new_events");
    }
}
