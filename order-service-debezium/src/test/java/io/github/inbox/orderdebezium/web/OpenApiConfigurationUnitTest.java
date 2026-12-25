package io.github.inbox.orderdebezium.web;

import io.swagger.v3.oas.models.OpenAPI;
import io.swagger.v3.oas.models.Operation;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.support.DefaultListableBeanFactory;
import org.springframework.boot.info.BuildProperties;

import static org.assertj.core.api.Assertions.assertThat;

class OpenApiConfigurationUnitTest {

    private final OpenApiConfiguration configuration = new OpenApiConfiguration();

    @Test
    @DisplayName("UT problemResponsesCustomizer() should leave an operation without responses unchanged")
    void problemResponsesCustomizer_whenResponsesAreAbsent_shouldLeaveOperationUnchanged() {
        // given
        Operation operation = new Operation();

        // when
        Operation result = configuration.problemResponsesCustomizer().customize(operation, null);

        // then
        assertThat(result).isSameAs(operation);
        assertThat(result.getResponses()).isNull();
    }

    @Test
    @DisplayName("UT orderOpenAPI() should use the fallback version when build properties are unavailable")
    void orderOpenAPI_whenBuildPropertiesAreAbsent_shouldUseUnknownVersion() {
        // given
        DefaultListableBeanFactory beans = new DefaultListableBeanFactory();

        // when
        OpenAPI document = configuration.orderOpenAPI(beans.getBeanProvider(BuildProperties.class));

        // then
        assertThat(document.getInfo().getVersion()).isEqualTo("unknown");
    }
}
