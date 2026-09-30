package com.xdp.inv.migrate.controller;

import com.xdp.inv.migrate.service.gi.GiMigrationService;
import com.xdp.inv.migrate.service.gi.GiStuckApprovalRepairService;
import com.xdp.inv.migrate.service.gr.GrMigrationService;
import com.xdp.inv.migrate.service.grpo.GrPoRetryBatchService;
import com.xdp.inv.migrate.service.grpo.GrPoSyncAuditService;
import com.xdp.inv.migrate.service.inventory.InventoryV2MergeService;
import com.xdp.inv.migrate.service.transfer.TransferMigrationService;
import com.xdp.inv.migrate.service.wac.WacMigrationService;

import com.xdp.inv.migrate.dto.gi.GiAdjustRequest;
import com.xdp.inv.migrate.dto.gi.GiDeleteRequest;
import com.xdp.inv.migrate.dto.gi.GiRegenerateRequest;
import com.xdp.inv.migrate.dto.gi.GiStuckApprovalRepairRequest;
import com.xdp.inv.migrate.dto.grpo.GrPoAdjustRequest;
import com.xdp.inv.migrate.dto.grpo.GrPoCheckRequest;
import com.xdp.inv.migrate.dto.grpo.GrPoResyncRequest;
import com.xdp.inv.migrate.dto.grpo.GrPoRollbackRequest;
import com.xdp.inv.migrate.dto.grpo.GrPoSyncRequest;
import com.xdp.inv.migrate.dto.transfer.TransferSyncRequest;

import com.xdp.lib.dto.RequestContext;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.argThat;
import static org.mockito.ArgumentMatchers.same;
import static org.mockito.Mockito.*;

class MigrationControllerTest {

    private GiMigrationService giMigrationService;
    private GiStuckApprovalRepairService giStuckApprovalRepairService;
    private GrMigrationService grMigrationService;
    private GrPoMigrationController grPoController;
    private GiMigrationController giController;
    private TransferMigrationService transferMigrationService;
    private TransferMigrationController transferController;

    @BeforeEach
    void setUp() {
        giMigrationService = mock(GiMigrationService.class);
        giStuckApprovalRepairService = mock(GiStuckApprovalRepairService.class);
        grMigrationService = mock(GrMigrationService.class);
        grPoController = new GrPoMigrationController(
                mock(GrPoSyncAuditService.class),
                mock(GrPoRetryBatchService.class),
                grMigrationService);
        giController = new GiMigrationController(giMigrationService,
                giStuckApprovalRepairService);
        transferMigrationService = mock(TransferMigrationService.class);
        transferController = new TransferMigrationController(transferMigrationService);
    }

    @Test
    void grPoEndpointsUseCommonGrMigrationFacade() {
        GrPoCheckRequest check = GrPoCheckRequest.builder().build();
        GrPoSyncRequest sync = GrPoSyncRequest.builder()
                .key("vip.hieuboy").build();
        GrPoResyncRequest resync = GrPoResyncRequest.builder()
                .key("vip.hieuboy").build();
        GrPoAdjustRequest adjust = GrPoAdjustRequest.builder()
                .key("vip.hieuboy").code("GR-PO-001").build();
        GrPoRollbackRequest rollback = GrPoRollbackRequest.builder()
                .key("vip.hieuboy").codes(java.util.List.of("GR-PO-001")).build();
        when(grMigrationService.check(any(), same(check))).thenReturn(java.util.List.of());
        when(grMigrationService.sync(any(), same(sync))).thenReturn(Map.of());
        when(grMigrationService.resync(any(), same(resync))).thenReturn(Map.of());
        when(grMigrationService.adjust(any(), same(adjust))).thenReturn(Map.of());
        when(grMigrationService.rollback(any(), same(rollback))).thenReturn(java.util.List.of());

        grPoController.check(137L, "tester", check);
        grPoController.sync(137L, "tester", null, sync);
        grPoController.resync(137L, "tester", null, resync);
        grPoController.adjust(137L, "tester", null, adjust);
        grPoController.rollback(137L, "tester", null, rollback);

        verify(grMigrationService).check(any(), same(check));
        verify(grMigrationService).sync(any(), same(sync));
        verify(grMigrationService).resync(any(), same(resync));
        verify(grMigrationService).adjust(any(), same(adjust));
        verify(grMigrationService).rollback(any(), same(rollback));
    }

    @AfterEach
    void tearDown() {
        grPoController.shutdownExecutor();
    }

    @Test
    void giMaintenanceEndpointsPropagateQueryKeyIntoRequest() {
        GiRegenerateRequest regenerate = GiRegenerateRequest.builder()
                .code("GI-001").build();
        GiDeleteRequest delete = GiDeleteRequest.builder()
                .code("GI-002").build();
        GiAdjustRequest adjust = GiAdjustRequest.builder()
                .code("GI-003").build();
        when(giMigrationService.regenerate(any(), same(regenerate))).thenReturn(Map.of());
        when(giMigrationService.delete(any(), same(delete))).thenReturn(Map.of());
        when(giMigrationService.adjust(any(), same(adjust))).thenReturn(Map.of());

        giController.regenerate(137L, "tester", "vip.hieuboy", regenerate);
        giController.delete(137L, "tester", "vip.hieuboy", delete);
        giController.adjust(137L, "tester", "vip.hieuboy", adjust);

        verify(giMigrationService).regenerate(
                argThat(context -> isExpectedContext(context, 137L, "tester")), same(regenerate));
        verify(giMigrationService).delete(
                argThat(context -> isExpectedContext(context, 137L, "tester")), same(delete));
        verify(giMigrationService).adjust(
                argThat(context -> isExpectedContext(context, 137L, "tester")), same(adjust));
        org.assertj.core.api.Assertions.assertThat(regenerate.getKey()).isEqualTo("vip.hieuboy");
        org.assertj.core.api.Assertions.assertThat(delete.getKey()).isEqualTo("vip.hieuboy");
        org.assertj.core.api.Assertions.assertThat(adjust.getKey()).isEqualTo("vip.hieuboy");
    }

    @Test
    void stuckGiEndpointSeparatesPreviewFromRepair() {
        var preview = new GiStuckApprovalRepairRequest("vip.hieuboy", java.util.List.of(10L), true);
        var repair = new GiStuckApprovalRepairRequest("vip.hieuboy", java.util.List.of(10L), false);
        when(giStuckApprovalRepairService.check(any(), any())).thenReturn(java.util.List.of());
        when(giStuckApprovalRepairService.repair(any(), any())).thenReturn(java.util.List.of());

        giController.repairStuckApproval(137L, "tester", preview);
        giController.repairStuckApproval(137L, "tester", repair);

        verify(giStuckApprovalRepairService).check(
                argThat(context -> isExpectedContext(context, 137L, "tester")),
                org.mockito.ArgumentMatchers.eq(java.util.List.of(10L)));
        verify(giStuckApprovalRepairService).repair(
                argThat(context -> isExpectedContext(context, 137L, "tester")),
                org.mockito.ArgumentMatchers.eq(java.util.List.of(10L)));
    }

    @Test
    void stuckGiEndpointRequiresExplicitCheckOnly() {
        var request = new GiStuckApprovalRepairRequest("vip.hieuboy", java.util.List.of(10L), null);

        assertThrows(IllegalArgumentException.class,
                () -> GiMigrationController.validateRepairRequest(request));

    }

    @Test
    void transferSyncEndpointPropagatesKeyAndContext() {
        TransferSyncRequest request = TransferSyncRequest.builder()
                .codes(java.util.List.of("TRF-001")).build();
        when(transferMigrationService.sync(any(), same(request))).thenReturn(Map.of());

        transferController.sync(137L, "tester", "vip.hieuboy", request);

        verify(transferMigrationService).sync(
                argThat(context -> isExpectedContext(context, 137L, "tester")), same(request));
        org.assertj.core.api.Assertions.assertThat(request.getKey()).isEqualTo("vip.hieuboy");
    }

    private boolean isExpectedContext(RequestContext context, Long companyId, String requester) {
        return context != null && companyId.equals(context.getCompanyId())
                && requester.equals(context.getRequester());
    }
}
