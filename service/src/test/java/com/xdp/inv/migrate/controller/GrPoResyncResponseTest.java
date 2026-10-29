package com.xdp.inv.migrate.controller;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.xdp.inv.migrate.dto.grpo.GrPoResyncRequest;
import com.xdp.inv.migrate.policy.MigrationKeyPolicy;
import com.xdp.inv.migrate.service.gr.GrMigrationService;
import com.xdp.inv.migrate.service.grpo.GrPoRetryBatchService;
import com.xdp.inv.migrate.service.grpo.GrPoSyncAuditService;
import com.xdp.inv.migrate.service.inventory.InventoryWorkspaceValidationException;
import org.junit.jupiter.api.Test;
import org.springframework.http.ResponseEntity;

import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class GrPoResyncResponseTest {
    @Test
    void invalidPreviewReturnsHttp400FalseSuccessAndAllDetailedIssues() {
        GrMigrationService migration = mock(GrMigrationService.class);
        GrPoMigrationController controller = new GrPoMigrationController(mock(GrPoSyncAuditService.class),
                mock(GrPoRetryBatchService.class), migration);
        Map<String, Object> report = Map.of("readyToMerge", false, "totalErrors", 1,
                "issues", List.of(Map.of("table", "lot_history", "details", List.of(Map.of(
                        "header_code", "GI-TEST", "item_code", "TPS-TEST", "balance_after", "-1")))));
        when(migration.resync(any(), any())).thenThrow(new InventoryWorkspaceValidationException(report,
                "Chưa thể đồng bộ GR-PO: TPS-TEST bị âm tồn tại GI-TEST, lot_history."));
        try {
            ResponseEntity<?> response = controller.resync(137L, "test",
                    MigrationKeyPolicy.allowedKeys().iterator().next(), GrPoResyncRequest.builder().build());
            assertThat(response.getStatusCode().value()).isEqualTo(400);
            JsonNode body = new ObjectMapper().valueToTree(response.getBody());
            assertThat(body.path("code").asText()).isEqualTo(InventoryWorkspaceValidationException.CODE);
            assertThat(body.path("success").isBoolean()).isTrue();
            assertThat(body.path("success").asBoolean()).isFalse();
            assertThat(body.path("message").asText()).contains("TPS-TEST", "GI-TEST", "lot_history");
            assertThat(body.path("data").path("totalErrors").asInt()).isEqualTo(1);
            assertThat(body.path("data").path("issues").size()).isEqualTo(1);
        } finally {
            controller.shutdownExecutor();
        }
    }
}
