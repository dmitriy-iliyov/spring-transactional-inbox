package io.github.inbox.orderdebezium.web;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.core.MethodParameter;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.ProblemDetail;
import org.springframework.http.ResponseEntity;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.validation.ObjectError;
import org.springframework.validation.method.ParameterErrors;
import org.springframework.web.ErrorResponseException;
import org.springframework.web.context.request.ServletWebRequest;
import org.springframework.web.method.annotation.HandlerMethodValidationException;

import java.net.URI;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class GlobalExceptionHandlerUnitTest {

    private static final String PATH = "/api/v1/orders";
    private static final Instant NOW = Instant.parse("2026-11-14T10:00:00Z");

    private final GlobalExceptionHandler handler = new GlobalExceptionHandler(Clock.fixed(NOW, ZoneOffset.UTC));
    private final ServletWebRequest request = new ServletWebRequest(new MockHttpServletRequest("POST", PATH));

    @Test
    @DisplayName("UT method validation should name the body parameter for an object-level error")
    void handleHandlerMethodValidationException_whenBodyHasGlobalError_shouldUseParameterName() {
        // given
        MethodParameter parameter = mock(MethodParameter.class);
        when(parameter.getParameterName()).thenReturn("request");
        ParameterErrors body = mock(ParameterErrors.class);
        when(body.getMethodParameter()).thenReturn(parameter);
        when(body.getGlobalErrors()).thenReturn(List.of(new ObjectError("order", "inconsistent order")));
        HandlerMethodValidationException exception = mock(HandlerMethodValidationException.class);
        when(exception.getParameterValidationResults()).thenReturn(List.of(body));

        // when
        ResponseEntity<Object> response = handler.handleHandlerMethodValidationException(
                exception, new HttpHeaders(), HttpStatus.BAD_REQUEST, request);

        // then
        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.BAD_REQUEST);
        ProblemDetail problem = (ProblemDetail) response.getBody();
        assertThat(problem.getProperties()).containsEntry("errors",
                List.of(new CommonProblems.FieldError("request", "inconsistent order")));
    }

    @Test
    @DisplayName("UT handleExceptionInternal() should stamp a framework problem and keep its custom properties")
    void handleExceptionInternal_whenErrorResponseProvidesBody_shouldPreserveAndStampIt() {
        // given
        ErrorResponseException exception = new ErrorResponseException(HttpStatus.BAD_REQUEST);
        exception.getBody().setProperty("code", "invalid-order");

        // when
        ResponseEntity<Object> response = handler.handleExceptionInternal(
                exception, null, new HttpHeaders(), HttpStatus.BAD_REQUEST, request);

        // then
        ProblemDetail problem = (ProblemDetail) response.getBody();
        assertThat(problem.getInstance()).isEqualTo(URI.create(PATH));
        assertThat(problem.getProperties())
                .containsEntry("code", "invalid-order")
                .containsEntry("path", PATH)
                .containsEntry("timestamp", NOW);
    }

    @Test
    @DisplayName("UT handleExceptionInternal() should preserve an empty response when no problem is supplied")
    void handleExceptionInternal_whenExceptionHasNoBody_shouldKeepResponseEmpty() {
        // when
        ResponseEntity<Object> response = handler.handleExceptionInternal(
                new IllegalArgumentException(), null, new HttpHeaders(), HttpStatus.BAD_REQUEST, request);

        // then
        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.BAD_REQUEST);
        assertThat(response.getBody()).isNull();
    }
}
