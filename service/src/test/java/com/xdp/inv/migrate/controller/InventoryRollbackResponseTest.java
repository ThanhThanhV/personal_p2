package com.xdp.inv.migrate.controller;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.xdp.inv.migrate.dto.gi.GiRollbackRequest;
import com.xdp.inv.migrate.dto.gr.GrRollbackRequest;
import com.xdp.inv.migrate.dto.grpo.GrPoRollbackRequest;
import com.xdp.inv.migrate.dto.transfer.TransferRollbackRequest;
import com.xdp.inv.migrate.policy.MigrationKeyPolicy;
import com.xdp.inv.migrate.service.gi.GiMigrationService;
import com.xdp.inv.migrate.service.gi.GiStuckApprovalRepairService;
import com.xdp.inv.migrate.service.gr.GrMigrationService;
import com.xdp.inv.migrate.service.grpo.GrPoRetryBatchService;
import com.xdp.inv.migrate.service.grpo.GrPoSyncAuditService;
import com.xdp.inv.migrate.service.inventory.InventoryWorkspaceValidationException;
import com.xdp.inv.migrate.service.transfer.TransferMigrationService;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.http.ResponseEntity;

import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class InventoryRollbackResponseTest {
    @ParameterizedTest
    @ValueSource(strings = {"GR", "GR-PO", "GI", "TRANSFER"})
    void everyRollbackEndpointReturnsHttp400AndKeepsStructuredDetails(String type) {
        Map<String, Object> report = Map.of("readyToMerge", false, "totalErrors", 2,
                "issues", List.of(Map.of("table", "lot_history", "details", List.of(Map.of(
                        "header_code", "GI-JULY", "item_code", "TPS-TEST", "balance_after", "-1")))));
        InventoryWorkspaceValidationException failure = new InventoryWorkspaceValidationException(report,
                "Chưa thể rollback: TPS-TEST tại GI-JULY bị âm tồn trong lot_history.");
        String key = MigrationKeyPolicy.allowedKeys().iterator().next();
        ResponseEntity<?> response;
        if (type.equals("GR")) {
            GrMigrationService service = mock(GrMigrationService.class);
            when(service.rollback(any(), any(GrRollbackRequest.class))).thenThrow(failure);
            response = new GrMigrationController(service).rollback(137L, "test", key,
                    GrRollbackRequest.builder().codes(List.of("GR-JUNE")).check(true).build());
        } else if (type.equals("GR-PO")) {
            GrMigrationService service = mock(GrMigrationService.class);
            when(service.rollback(any(), any(GrPoRollbackRequest.class))).thenThrow(failure);
            GrPoMigrationController controller = new GrPoMigrationController(mock(GrPoSyncAuditService.class),
                    mock(GrPoRetryBatchService.class), service);
            try {
                response = controller.rollback(137L, "test", key,
                        GrPoRollbackRequest.builder().codes(List.of("GR-JUNE")).check(true).build());
            } finally {
                controller.shutdownExecutor();
            }
        } else if (type.equals("GI")) {
            GiMigrationService service = mock(GiMigrationService.class);
            when(service.rollback(any(), any())).thenThrow(failure);
            response = new GiMigrationController(service, mock(GiStuckApprovalRepairService.class))
                    .rollback(137L, "test", key, GiRollbackRequest.builder().code("GI-JUNE").check(true).build());
        } else {
            TransferMigrationService service = mock(TransferMigrationService.class);
            when(service.rollback(any(), any())).thenThrow(failure);
            response = new TransferMigrationController(service).rollback(137L, "test", key,
                    TransferRollbackRequest.builder().codes(List.of("TRN-JUNE")).check(true).build());
        }
        assertThat(response.getStatusCode().value()).isEqualTo(400);
        JsonNode body = new ObjectMapper().valueToTree(response.getBody());
        assertThat(body.path("success").asBoolean()).isFalse();
        assertThat(body.path("code").asText()).isEqualTo(InventoryWorkspaceValidationException.CODE);
        assertThat(body.path("message").asText()).contains("TPS-TEST", "GI-JULY", "lot_history");
        assertThat(body.path("data").path("totalErrors").asInt()).isEqualTo(2);
        assertThat(body.path("data").path("issues").get(0).path("details").get(0)
                .path("balance_after").asText()).isEqualTo("-1");
    }
}
