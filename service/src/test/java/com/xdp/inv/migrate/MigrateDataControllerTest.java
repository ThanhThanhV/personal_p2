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
    private GrMigrationService grMigrationService;
    private MigrateDataController controller;

    @BeforeEach
    void setUp() {
        giMigrationService = mock(GiMigrationService.class);
        grMigrationService = mock(GrMigrationService.class);
        controller = new MigrateDataController(
                mock(GrPoSyncAuditService.class),
                mock(GrPoRetryBatchService.class),
                grMigrationService,
                giMigrationService,
                mock(TransferMigrationService.class),
                mock(WacMigrationService.class),
                mock(InventoryV2MergeService.class));
    }

    @Test
    void grPoEndpointsUseCommonGrMigrationFacade() {
        MigrateRequest.CheckRequest check = MigrateRequest.CheckRequest.builder().build();
        MigrateRequest.SyncRequest sync = MigrateRequest.SyncRequest.builder()
                .key("vip.hieuboy").build();
        MigrateRequest.ResyncRequest resync = MigrateRequest.ResyncRequest.builder()
                .key("vip.hieuboy").build();
        MigrateRequest.AdjustGrRequest adjust = MigrateRequest.AdjustGrRequest.builder()
                .key("vip.hieuboy").code("GR-PO-001").build();
        MigrateRequest.RollbackRequest rollback = MigrateRequest.RollbackRequest.builder()
                .key("vip.hieuboy").codes(java.util.List.of("GR-PO-001")).build();
        when(grMigrationService.checkData(any(), same(check))).thenReturn(java.util.List.of());
        when(grMigrationService.syncData(any(), same(sync))).thenReturn(Map.of());
        when(grMigrationService.resyncData(any(), same(resync))).thenReturn(Map.of());
        when(grMigrationService.adjustData(any(), same(adjust))).thenReturn(Map.of());
        when(grMigrationService.rollbackData(any(), same(rollback))).thenReturn(java.util.List.of());

        controller.check(137L, "tester", check);
        controller.sync(137L, "tester", null, sync);
        controller.resync(137L, "tester", null, resync);
        controller.adjustGrPo(137L, "tester", null, adjust);
        controller.rollback(137L, "tester", null, rollback);

        verify(grMigrationService).checkData(any(), same(check));
        verify(grMigrationService).syncData(any(), same(sync));
        verify(grMigrationService).resyncData(any(), same(resync));
        verify(grMigrationService).adjustData(any(), same(adjust));
        verify(grMigrationService).rollbackData(any(), same(rollback));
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
