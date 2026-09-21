package com.xdp.inv.migrate.controller;

import com.xdp.inv.migrate.dto.common.MigrationKeyRequest;
import com.xdp.inv.migrate.dto.text.InvalidCharacterDetail;
import com.xdp.inv.migrate.dto.text.TextSanitizationCleanResponse;
import com.xdp.inv.migrate.dto.text.TextSanitizationIssue;
import com.xdp.inv.migrate.dto.text.TextSanitizationRequest;
import com.xdp.inv.migrate.dto.text.TextSanitizationScanResponse;
import com.xdp.inv.migrate.service.text.TextSanitizationMigrationService;
import com.xdp.lib.dto.RequestContext;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.responses.ApiResponses;
import org.junit.jupiter.api.Test;

import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.lang.reflect.Modifier;
import java.util.Arrays;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.argThat;
import static org.mockito.ArgumentMatchers.same;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class TextSanitizationMigrationControllerTest {

    @Test
    void scanPropagatesQueryKeyAndTenantContext() {
        TextSanitizationMigrationService service = mock(TextSanitizationMigrationService.class);
        TextSanitizationMigrationController controller = new TextSanitizationMigrationController(service);
        TextSanitizationRequest request = TextSanitizationRequest.builder()
                .tableName("item")
                .columns(List.of("name"))
                .build();
        when(service.scan(org.mockito.ArgumentMatchers.any(), same(request)))
                .thenReturn(TextSanitizationScanResponse.builder()
                        .tableName("item")
                        .columns(List.of("name"))
                        .issues(List.of())
                        .build());

        controller.scan(137L, "tester", "zimji", request);

        assertThat(request.getKey()).isEqualTo("zimji");
        verify(service).scan(
                argThat(context -> expectedContext(context, 137L, "tester")),
                same(request));
    }

    @Test
    void swaggerContractDocumentsEndpointsAndEveryDtoField() throws NoSuchMethodException {
        assertOperation("scan", "scanInvalidTextCharacters", TextSanitizationScanResponse.class);
        assertOperation("clean", "cleanInvalidTextCharacters", TextSanitizationCleanResponse.class);

        List.of(
                        MigrationKeyRequest.class,
                        TextSanitizationRequest.class,
                        TextSanitizationScanResponse.class,
                        TextSanitizationCleanResponse.class,
                        TextSanitizationIssue.class,
                        InvalidCharacterDetail.class)
                .forEach(this::assertAllFieldsDocumented);
    }

    private void assertOperation(String methodName, String operationId, Class<?> successSchema)
            throws NoSuchMethodException {
        Method method = TextSanitizationMigrationController.class.getDeclaredMethod(
                methodName, Long.class, String.class, String.class, TextSanitizationRequest.class);
        Operation operation = method.getAnnotation(Operation.class);
        assertThat(operation).isNotNull();
        assertThat(operation.operationId()).isEqualTo(operationId);
        assertThat(operation.summary()).isNotBlank();
        assertThat(operation.description()).isNotBlank();

        ApiResponses responses = method.getAnnotation(ApiResponses.class);
        assertThat(responses).isNotNull();
        assertThat(Arrays.stream(responses.value()).map(response -> response.responseCode()))
                .containsExactlyInAnyOrder("200", "400", "403", "500");
        assertThat(Arrays.stream(responses.value())
                .filter(response -> "200".equals(response.responseCode()))
                .findFirst().orElseThrow()
                .content()[0].schema().implementation()).isEqualTo(successSchema);
    }

    private void assertAllFieldsDocumented(Class<?> dtoClass) {
        assertThat(dtoClass.getAnnotation(Schema.class))
                .as("Class %s must have @Schema", dtoClass.getSimpleName())
                .isNotNull();
        for (Field field : dtoClass.getDeclaredFields()) {
            if (field.isSynthetic() || Modifier.isStatic(field.getModifiers())) {
                continue;
            }
            Schema schema = field.getAnnotation(Schema.class);
            assertThat(schema)
                    .as("Field %s.%s must have @Schema", dtoClass.getSimpleName(), field.getName())
                    .isNotNull();
            assertThat(schema.description())
                    .as("Field %s.%s must describe its meaning", dtoClass.getSimpleName(), field.getName())
                    .isNotBlank();
        }
    }

    private boolean expectedContext(RequestContext context, Long companyId, String requester) {
        return context != null
                && companyId.equals(context.getCompanyId())
                && requester.equals(context.getRequester());
    }
}
