package io.github.inbox.order.web;

import io.swagger.v3.oas.models.Operation;
import io.swagger.v3.oas.models.responses.ApiResponse;
import io.swagger.v3.oas.models.responses.ApiResponses;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

class OpenApiConfigurationUnitTest {

    @Test
    @DisplayName("UT problemResponsesCustomizer() when a 404 has no content should document the problem schema")
    void problemResponsesCustomizer_whenNotFoundHasNoContent_shouldDocumentProblemSchema() {
        // given
        ApiResponse response = new ApiResponse().description("Not found");
        Operation operation = new Operation().responses(new ApiResponses().addApiResponse("404", response));
        assertThat(response.getContent()).isNull();

        // when
        new OpenApiConfiguration().problemResponsesCustomizer().customize(operation, null);

        // then
        assertThat(response.getContent().get("application/problem+json").getSchema().get$ref())
                .isEqualTo("#/components/schemas/Problem");
    }
}
