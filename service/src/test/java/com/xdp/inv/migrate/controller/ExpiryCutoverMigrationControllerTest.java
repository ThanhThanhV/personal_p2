package com.xdp.inv.migrate.controller;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.xdp.inv.migrate.dto.expiry.ExpiryCutoverRequest;
import com.xdp.inv.migrate.dto.expiry.ExpiryCutoverSchemaRequest;
import com.xdp.inv.migrate.service.expiry.ExpiryCutoverMigrationService;
import com.xdp.inv.migrate.service.expiry.ExpiryCutoverSchemaService;
import com.xdp.lib.utils.ResponseUtils;
import org.junit.jupiter.api.Test;
import org.mockito.MockedStatic;
import org.springframework.http.ResponseEntity;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.argThat;
import static org.mockito.ArgumentMatchers.same;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.mockStatic;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;

class ExpiryCutoverMigrationControllerTest {

    @Test
    void schemaEndpointRequiresKeyAndDefaultsToCheckOnly() throws Exception {
        ExpiryCutoverSchemaService schema = mock(ExpiryCutoverSchemaService.class);
        ExpiryCutoverMigrationController controller = new ExpiryCutoverMigrationController(
                mock(ExpiryCutoverMigrationService.class), schema);
        ExpiryCutoverSchemaRequest request = new ObjectMapper().readValue("{}", ExpiryCutoverSchemaRequest.class);
        assertThat(request.getCheck()).isTrue();
        assertThat(request.getWritesPausedConfirmed()).isFalse();
        try (MockedStatic<ResponseUtils> responses = mockStatic(ResponseUtils.class)) {
            responses.when(() -> ResponseUtils.handlerException(any(Exception.class)))
                    .thenReturn(ResponseEntity.badRequest().build());
            assertThat(controller.schema(137L, "test", "invalid", request).getStatusCode().value()).isEqualTo(400);
            verifyNoInteractions(schema);
            request.setKey("vip.hieuboy");
            controller.schema(137L, "test", "invalid", request);
            verify(schema).prepare(argThat(context -> context.getCompanyId().equals(137L)), same(request));
        }
    }

    @Test
    void requiresMigrationKeyAndPassesAuthorizedTenantContextWithBodyKeyPrecedence() {
        ExpiryCutoverMigrationService service = mock(ExpiryCutoverMigrationService.class);
        ExpiryCutoverMigrationController controller = new ExpiryCutoverMigrationController(service, mock(ExpiryCutoverSchemaService.class));
        ExpiryCutoverRequest request = new ExpiryCutoverRequest();
        try (MockedStatic<ResponseUtils> responses = mockStatic(ResponseUtils.class)) {
            responses.when(() -> ResponseUtils.handlerException(any(Exception.class)))
                    .thenReturn(ResponseEntity.badRequest().build());
            assertThat(controller.sync(137L, "test", "invalid", request).getStatusCode().value()).isEqualTo(400);
            verifyNoInteractions(service);
            request.setKey("zimji");
            controller.sync(137L, "test", "invalid", request);
            verify(service).sync(argThat(context -> context.getCompanyId().equals(137L)
                    && context.getRequester().equals("test")), same(request));
        }
    }

    @Test
    void queryKeyIsForwardedInThePayloadForTheMdSdkCall() {
        ExpiryCutoverMigrationService service = mock(ExpiryCutoverMigrationService.class);
        ExpiryCutoverMigrationController controller = new ExpiryCutoverMigrationController(
                service, mock(ExpiryCutoverSchemaService.class));
        ExpiryCutoverRequest request = new ExpiryCutoverRequest();
        try (MockedStatic<ResponseUtils> responses = mockStatic(ResponseUtils.class)) {
            controller.sync(137L, "test", "hieuboy", request);
            verify(service).sync(any(), same(request));
            assertThat(request.getKey()).isEqualTo("hieuboy");
        }
    }

    @Test
    void omittedFieldsDefaultToReadOnlyWithBoundedPages() throws Exception {
        ExpiryCutoverRequest request = new ObjectMapper().readValue("{}", ExpiryCutoverRequest.class);
        assertThat(request.getCheck()).isTrue();
        assertThat(request.getWritesPausedConfirmed()).isFalse();
        assertThat(request.getItemAfterId()).isZero();
        assertThat(request.getTransactionAfterId()).isZero();
        assertThat(request.getBatchSize()).isEqualTo(1000);
        assertThat(request.getIssueLimit()).isEqualTo(100);
    }
}
