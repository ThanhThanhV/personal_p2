package com.xdp.inv.migrate;

import com.xdp.lib.dto.RequestContext;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.util.Map;

import static org.mockito.ArgumentMatchers.argThat;
import static org.mockito.ArgumentMatchers.same;
import static org.mockito.Mockito.*;

class MigrateDataControllerTest {

    private GiMigrationService giMigrationService;
    private MigrateDataController controller;

    @BeforeEach
    void setUp() {
        giMigrationService = mock(GiMigrationService.class);
        controller = new MigrateDataController(
                mock(GrPoMigrationService.class),
                mock(GrPoSyncAuditService.class),
                mock(GrPoRetryBatchService.class),
                mock(GrMigrationService.class),
                giMigrationService,
                mock(TransferMigrationService.class),
                mock(WacMigrationService.class),
                mock(InventoryV2MergeService.class));
    }

    @AfterEach
    void tearDown() {
        controller.shutdownExecutor();
    }

    @Test
    void giMaintenanceEndpointsPropagateQueryKeyIntoRequest() {
        MigrateRequest.RegenerateGiRequest regenerate = MigrateRequest.RegenerateGiRequest.builder()
                .code("GI-001").build();
        MigrateRequest.DeleteGiRequest delete = MigrateRequest.DeleteGiRequest.builder()
                .code("GI-002").build();
        MigrateRequest.AdjustGiRequest adjust = MigrateRequest.AdjustGiRequest.builder()
                .code("GI-003").build();
        when(giMigrationService.regenerateGiData(any(), same(regenerate))).thenReturn(Map.of());
        when(giMigrationService.deleteGi(any(), same(delete))).thenReturn(Map.of());
        when(giMigrationService.adjustGiData(any(), same(adjust))).thenReturn(Map.of());

        controller.regenerateGi(137L, "tester", "vip.hieuboy", regenerate);
        controller.deleteGi(137L, "tester", "vip.hieuboy", delete);
        controller.adjustGi(137L, "tester", "vip.hieuboy", adjust);

        verify(giMigrationService).regenerateGiData(
                argThat(context -> isExpectedContext(context, 137L, "tester")), same(regenerate));
        verify(giMigrationService).deleteGi(
                argThat(context -> isExpectedContext(context, 137L, "tester")), same(delete));
        verify(giMigrationService).adjustGiData(
                argThat(context -> isExpectedContext(context, 137L, "tester")), same(adjust));
        org.assertj.core.api.Assertions.assertThat(regenerate.getKey()).isEqualTo("vip.hieuboy");
        org.assertj.core.api.Assertions.assertThat(delete.getKey()).isEqualTo("vip.hieuboy");
        org.assertj.core.api.Assertions.assertThat(adjust.getKey()).isEqualTo("vip.hieuboy");
    }

    private boolean isExpectedContext(RequestContext context, Long companyId, String requester) {
        return context != null && companyId.equals(context.getCompanyId())
                && requester.equals(context.getRequester());
    }
}
