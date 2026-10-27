package com.xdp.inv.service.workflow.inv_header;

import com.xdp.inv.handler.transaction.adjust.AdjustAuditTransactionBusiness;
import com.xdp.inv.model.InvHeader;
import com.xdp.inv.model.InvTransaction;
import com.xdp.inv.model.LotTransaction;
import com.xdp.inv.service.RedisLockService;
import com.xdp.inv.service.ConfigService;
import com.xdp.inv.service.header.InvHeaderDocumentReader;
import com.xdp.inv.service.workflow.inv_header.InvHeaderWorkflowLockService.LockPlan;
import com.xdp.inv.wms.operation.model.WmsTaskLine;
import com.xdp.inv.wms.operation.service.WmsTaskService;
import com.xdp.inv.wms.operation.service.outbound.PickingLocationMovementService;
import com.xdp.inv.wms.service.WmsGiExecutionPolicyService;
import com.xdp.lib.dto.RequestContext;
import com.xdp.lib.exceptions.BusinessException;
import com.xdp.scm_inv.sdk.utils.ApplicationConstants;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.ObjectProvider;

import java.util.List;

import static com.xdp.inv.service.RedisLockService.LockKeyBuilder.*;
import static org.assertj.core.api.Assertions.*;
import static org.mockito.Mockito.*;

class InvHeaderWorkflowLockPlanTest {
    final InvHeaderDocumentReader documents = mock(InvHeaderDocumentReader.class);
    final RedisLockService redis = mock(RedisLockService.class);
    final AdjustAuditTransactionBusiness audit = mock(AdjustAuditTransactionBusiness.class);
    final WmsGiExecutionPolicyService policy = mock(WmsGiExecutionPolicyService.class);
    @SuppressWarnings("unchecked")
    final ObjectProvider<WmsGiExecutionPolicyService> policies = mock(ObjectProvider.class);
    final WmsTaskService tasks = mock(WmsTaskService.class);
    @SuppressWarnings("unchecked")
    final ObjectProvider<WmsTaskService> taskProvider = mock(ObjectProvider.class);
    final InvHeaderWorkflowLockService service =
            new InvHeaderWorkflowLockService(documents, redis, audit, policies, taskProvider,
                    mock(ConfigService.class), mock(PickingLocationMovementService.class));
    final RequestContext context = RequestContext.of(137L, "tester");
    final InvTransaction row = InvTransaction.builder().id(101L).itemId(1L).siteId(2L).warehouseId(3L)
            .locationId(4L).lotId(5L).refId(11L).refHeaderCode("REQ-1").prdOrdId(20L)
            .useManualLot(true).selectedLotCatalogId(6L).build();

    @Test
    void grManualKhoaNguonLotBindingVaTonViTriKhongDocTheoTungDong() {
        header("GR", null, "WMS_REQUEST");
        when(documents.findInvTransactions(context, 100L)).thenReturn(List.of(row, row));
        LockPlan plan = service.plan(context, 1, 100L);
        assertThat(plan.keys()).containsExactlyInAnyOrder(
                wmsSourceHeader(137L, "REQ-GR", "REQ-1"), wmsSourceLine(137L, "REQ-GR", 11L),
                itemSite(137L, 1L, 2L), itemWarehouse(137L, 1L, 2L, 3L, 4L),
                lotCatalog(137L, 6L), lotBinding(137L, 6L, 1L, 2L, 3L, 4L),
                itemLocation(137L, 2L, 3L, 4L, 1L, 5L), wmsRequest(137L, 100L), invHeader(137L, 100L), lot(137L, 5L));
        verify(documents, times(1)).findInvTransactions(context, 100L);
        verifyNoInteractions(redis);
    }

    @Test
    void giLocalKhoaDongNguonTaskVaHaiViTriPicking() {
        InvHeader header = header("GI", null, "WMS_REQUEST");
        when(policies.getObject()).thenReturn(policy);
        when(policy.requiresLocalPicking(context, header)).thenReturn(true);
        when(documents.findInvTransactions(context, 100L)).thenReturn(List.of(row));
        when(documents.findWmsTaskLinesByRefHeaderCode(context, "HEADER-1")).thenReturn(List.of(
                WmsTaskLine.builder().taskId(9L).itemId(1L).siteId(2L).warehouseId(3L)
                        .lotId(5L).fromLocationId(4L).toLocationId(8L).build()));
        assertThat(service.plan(context, 1, 100L).keys()).containsExactlyInAnyOrder(
                wmsSourceLine(137L, "REQ-GI", 11L), itemSite(137L, 1L, 2L),
                itemWarehouse(137L, 1L, 2L, 3L, 4L), wmsTask(137L, 9L),
                itemLocation(137L, 2L, 3L, 4L, 1L, 5L), itemLocation(137L, 2L, 3L, 8L, 1L, 5L),
                wmsRequest(137L, 100L), invHeader(137L, 100L), lot(137L, 5L));
        verify(documents, times(1)).findWmsTaskLinesByRefHeaderCode(context, "HEADER-1");
    }

    @Test
    void transferKhoaCaNguonDichNhungChiKhoaDongRequestNguon() {
        header("TRANSFER", null, "WMS_REQUEST");
        when(documents.findInvTransactions(context, 100L)).thenReturn(List.of(row));
        when(documents.findLotTransactions(context, 100L)).thenReturn(List.of(
                LotTransaction.builder().lotId(5L).itemId(1L).siteId(2L).warehouseId(3L).locationId(4L)
                        .refType(ApplicationConstants.TransferType.SOURCE.getValue()).refId(11L).build(),
                LotTransaction.builder().lotId(7L).itemId(1L).siteId(2L).warehouseId(4L).locationId(9L)
                        .refType(ApplicationConstants.TransferType.TARGET.getValue()).refId(77L).build()));
        LockPlan plan = service.plan(context, 1, 100L);
        assertThat(plan.transfer()).isTrue();
        assertThat(plan.keys()).containsExactlyInAnyOrder(
                itemSite(137L, 1L, 2L), itemWarehouse(137L, 1L, 2L, 3L, 4L),
                invHeader(137L, 100L), lot(137L, 5L), lot(137L, 7L),
                itemWarehouse(137L, 1L, 2L, 4L, 9L), wmsSourceLine(137L, "REQ-TRANSFER", 11L),
                wmsRequest(137L, 100L));
        verify(documents, times(1)).findLotTransactions(context, 100L);
    }

    @Test
    void phieuSanXuatDungKhoaLsxCungVoiTonKho() {
        InvHeader header = header("GI", "GI-MATERIAL", "DIRECT");
        when(policies.getObject()).thenReturn(policy);
        when(policy.requiresLocalPicking(context, header)).thenReturn(false);
        when(documents.findInvTransactions(context, 100L)).thenReturn(List.of(row));
        assertThat(service.plan(context, 1, 100L).keys()).containsExactlyInAnyOrder(
                productionOrder(137L, 20L), itemSite(137L, 1L, 2L),
                itemWarehouse(137L, 1L, 2L, 3L, 4L), wmsRequest(137L, 100L), invHeader(137L, 100L), lot(137L, 5L));
    }

    @Test
    void coreKhongCoDongVanLayKhoaPhieuQuaRedis() {
        InvHeader header = header("GI", "GI-OTHER", "DIRECT");
        when(policies.getObject()).thenReturn(policy);
        when(policy.requiresLocalPicking(context, header)).thenReturn(false);
        LockPlan plan = service.plan(context, 1, 100L);
        assertThat(plan.keys()).containsExactlyInAnyOrder(invHeader(137L, 100L), wmsRequest(137L, 100L));
        when(redis.executeMultiLock(eq(plan.keys()), any(), eq(2), eq(100L))).thenReturn("done");
        assertThat(service.execute(plan, () -> "done")).isEqualTo("done");
        verify(redis).executeMultiLock(eq(plan.keys()), any(), eq(2), eq(100L));
        verify(documents).findInvTransactions(context, 100L);
        verify(documents).findLotTransactions(context, 100L);
    }

    @Test
    void grHuyKhoaTaskCuaPhieuNguon() {
        InvHeader header = header("GR", null, "DIRECT");
        header.setRefType("DOCUMENT-CANCEL");
        header.setRefCode("GR-SOURCE");
        when(documents.findInvTransactions(context, 100L)).thenReturn(List.of());
        when(documents.findWmsTaskLinesByRefHeaderCode(context, "GR-SOURCE"))
                .thenReturn(List.of(WmsTaskLine.builder().taskId(9L).build()));
        assertThat(service.plan(context, 1, 100L).keys()).containsExactlyInAnyOrder(
                wmsTask(137L, 9L), wmsRequest(137L, 100L), invHeader(137L, 100L));
    }

    @Test
    void auditTuChoiStatusKhongHoTroTruocKhiDocDong() {
        InvHeader header = header("ADJ-IN", "ADJ-IN", "DIRECT");
        header.setType("AUDIT");
        assertThatThrownBy(() -> service.plan(context, 2, 100L)).isInstanceOf(BusinessException.class);
        verify(documents, never()).findInvTransactions(context, 100L);
        verifyNoInteractions(redis);
    }

    @Test
    void startGiSanXuatTuRequestChiDocDongMotLanDeGomCaHaiLoaiKhoa() {
        InvHeader header = header("GI", "GI-MATERIAL", "WMS_REQUEST");
        when(policies.getObject()).thenReturn(policy);
        when(policy.requiresLocalPicking(context, header)).thenReturn(true);
        when(documents.findInvTransactions(context, 100L)).thenReturn(List.of(row, row));
        assertThat(service.planStart(context, 100L).keys()).containsExactlyInAnyOrder(
                productionOrder(137L, 20L), wmsSourceLine(137L, "REQ-GI", 11L), wmsRequest(137L, 100L),
                invHeader(137L, 100L), lot(137L, 5L), itemSite(137L, 1L, 2L), itemWarehouse(137L, 1L, 2L, 3L, 4L));
        verify(documents, times(1)).findInvTransactions(context, 100L);
    }

    @Test
    void startTransferKhoaHaiPhiaVaNguonRequestDocMoiLoaiDongMotLan() {
        header("TRANSFER", null, "WMS_REQUEST");
        when(documents.findLotTransactions(context, 100L)).thenReturn(List.of(
                LotTransaction.builder().lotId(5L).itemId(1L).siteId(2L).warehouseId(3L).locationId(4L)
                        .refType("source").refId(11L).build()));
        LockPlan plan = service.planStart(context, 100L);
        assertThat(plan.transfer()).isTrue();
        assertThat(plan.keys()).containsExactlyInAnyOrder(invHeader(137L, 100L), lot(137L, 5L),
                itemSite(137L, 1L, 2L), itemWarehouse(137L, 1L, 2L, 3L, 4L),
                wmsSourceLine(137L, "REQ-TRANSFER", 11L), wmsRequest(137L, 100L));
        verify(documents, times(1)).findInvTransactions(context, 100L);
        verify(documents, times(1)).findLotTransactions(context, 100L);
    }

    @Test
    void cancelTransferDaReleaseGiuKhoaTaskVaKhongLayNhamKhoaReqGi() {
        InvHeader header = header("TRANSFER", null, "WMS_REQUEST");
        header.setStatus(ApplicationConstants.STATUS_APPROVED);
        header.markWmsTransferExecutionState(InvHeader.WMS_TRANSFER_RELEASED);
        when(documents.findInvTransactions(context, 100L)).thenReturn(List.of(row));
        when(documents.findLotTransactions(context, 100L)).thenReturn(List.of(
                LotTransaction.builder().lotId(5L).itemId(1L).siteId(2L).warehouseId(3L).locationId(4L)
                        .refType("source").refId(11L).build()));
        when(taskProvider.getObject()).thenReturn(tasks);
        when(tasks.buildTransferCancellationLockKeys(context, "HEADER-1")).thenReturn(List.of(wmsTask(137L, 9L)));
        LockPlan plan = service.planCancel(context, 100L);
        assertThat(plan.keys()).containsExactlyInAnyOrder(invHeader(137L, 100L), lot(137L, 5L),
                itemSite(137L, 1L, 2L), itemWarehouse(137L, 1L, 2L, 3L, 4L),
                wmsSourceLine(137L, "REQ-TRANSFER", 11L), wmsRequest(137L, 100L), wmsTask(137L, 9L));
        verify(documents, times(1)).findInvTransactions(context, 100L);
        verify(documents, times(1)).findLotTransactions(context, 100L);
    }

    private InvHeader header(String transaction, String transType, String source) {
        when(taskProvider.getObject()).thenReturn(tasks);
        InvHeader header = InvHeader.builder().id(100L).companyId(137L).code("HEADER-1").transaction(transaction)
                .transType(transType).requestSourceType(source).build();
        when(documents.findById(context, 100L)).thenReturn(header);
        return header;
    }
}
