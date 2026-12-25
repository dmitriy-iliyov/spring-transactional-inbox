package io.github.inbox.order.config;

import io.github.dmitriyiliyov.oncebox.starter.EnableOncebox;
import jakarta.servlet.Filter;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.web.servlet.FilterRegistrationBean;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/**
 * Switches the outbox on. Kept off the application class so that test slices, which do not load configuration
 * classes, do not start it.
 */
@Configuration(proxyBeanMethods = false)
@EnableOncebox
public class OnceboxConfiguration {

    // Oncebox exposes the controller whenever the DLQ is enabled. Keep collecting failed events even
    // when operators cannot manage them over HTTP.
    @Bean
    public FilterRegistrationBean<Filter> hideOutboxDlqApi(@Value("${app.outbox-dlq-api.enabled}") boolean enabled) {
        FilterRegistrationBean<Filter> registration = new FilterRegistrationBean<>();
        registration.addUrlPatterns("/api/outbox-dlq/*");
        registration.setFilter((request, response, chain) ->
                ((HttpServletResponse) response).sendError(HttpServletResponse.SC_NOT_FOUND));
        registration.setEnabled(!enabled);
        return registration;
    }
}
