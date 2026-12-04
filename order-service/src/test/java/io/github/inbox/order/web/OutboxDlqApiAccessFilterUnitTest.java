package io.github.inbox.order.web;

import jakarta.servlet.FilterChain;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;

class OutboxDlqApiAccessFilterUnitTest {

    private final OutboxDlqApiAccessFilter filter = new OutboxDlqApiAccessFilter();

    @Test
    @DisplayName("UT doFilter() when request targets a DLQ sub-path should answer 404 without calling the chain")
    void doFilter_whenRequestTargetsDlqSubPath_shouldAnswerNotFound() throws Exception {
        // given
        MockHttpServletRequest request = new MockHttpServletRequest("GET", "/api/outbox-dlq/events/count");
        MockHttpServletResponse response = new MockHttpServletResponse();
        FilterChain chain = mock(FilterChain.class);

        // when
        filter.doFilter(request, response, chain);

        // then
        assertThat(response.getStatus()).isEqualTo(404);
        verifyNoInteractions(chain);
    }

    @Test
    @DisplayName("UT doFilter() when request targets the DLQ base path should answer 404 without calling the chain")
    void doFilter_whenRequestTargetsDlqBasePath_shouldAnswerNotFound() throws Exception {
        // given
        MockHttpServletRequest request = new MockHttpServletRequest("GET", "/api/outbox-dlq");
        MockHttpServletResponse response = new MockHttpServletResponse();
        FilterChain chain = mock(FilterChain.class);

        // when
        filter.doFilter(request, response, chain);

        // then
        assertThat(response.getStatus()).isEqualTo(404);
        verifyNoInteractions(chain);
    }

    @Test
    @DisplayName("UT doFilter() when request targets another endpoint should pass through to the chain")
    void doFilter_whenRequestTargetsOtherEndpoint_shouldPassThrough() throws Exception {
        // given
        MockHttpServletRequest request = new MockHttpServletRequest("GET", "/api/v1/orders");
        MockHttpServletResponse response = new MockHttpServletResponse();
        FilterChain chain = mock(FilterChain.class);

        // when
        filter.doFilter(request, response, chain);

        // then
        assertThat(response.getStatus()).isEqualTo(200);
        verify(chain).doFilter(request, response);
    }
}
