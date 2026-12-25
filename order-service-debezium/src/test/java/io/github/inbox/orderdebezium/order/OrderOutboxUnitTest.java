package io.github.inbox.orderdebezium.order;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import io.github.inbox.contract.OrderCancelledEvent;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;

import java.time.Instant;

import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

class OrderOutboxUnitTest {

    @Test
    @DisplayName("UT append() when JSON serialization fails should propagate an unchecked failure before the insert")
    void append_whenSerializationFails_shouldThrowBeforeInsert() throws Exception {
        // given
        JdbcTemplate jdbc = mock(JdbcTemplate.class);
        ObjectMapper mapper = mock(ObjectMapper.class);
        OrderOutbox outbox = new OrderOutbox(jdbc, mapper);
        OrderCancelledEvent event = new OrderCancelledEvent(7L, 42L, null, Instant.EPOCH);
        JsonProcessingException failure = new JsonProcessingException("serialization failed") { };
        when(mapper.writeValueAsString(event)).thenThrow(failure);

        // when / then
        assertThatThrownBy(() -> outbox.append(event))
                .isInstanceOf(IllegalStateException.class)
                .hasCause(failure);
        verifyNoInteractions(jdbc);
    }
}
