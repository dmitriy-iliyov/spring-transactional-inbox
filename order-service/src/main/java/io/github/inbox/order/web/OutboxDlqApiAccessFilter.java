package io.github.inbox.order.web;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;

import java.io.IOException;

/**
 * Hides oncebox's outbox DLQ REST API behind {@code 404} when {@code app.outbox-dlq-api.enabled} is {@code false}
 * (the default in the {@code prod} profile). oncebox's {@code OutboxDlqController} has no enable switch of its own,
 * so this filter blocks {@code /api/outbox-dlq/**} unless an operator explicitly turns the API on.
 */
@Component
@ConditionalOnProperty(prefix = "app.outbox-dlq-api", name = "enabled", havingValue = "false")
public class OutboxDlqApiAccessFilter extends OncePerRequestFilter {

    private static final String DLQ_API_PATH = "/api/outbox-dlq";
    private static final String DLQ_API_PREFIX = DLQ_API_PATH + "/";

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain chain)
            throws ServletException, IOException {
        if (isDlqApiRequest(request.getRequestURI())) {
            response.sendError(HttpServletResponse.SC_NOT_FOUND);
            return;
        }
        chain.doFilter(request, response);
    }

    private static boolean isDlqApiRequest(String uri) {
        return DLQ_API_PATH.equals(uri) || uri.startsWith(DLQ_API_PREFIX);
    }
}
