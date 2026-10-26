package com.xdp.inv.service.workflow.inv_header;

import com.xdp.inv.model.InvHeader;
import com.xdp.inv.model.InvTransaction;
import com.xdp.inv.model.LotTransaction;
import com.xdp.inv.service.RedisLockService;
import com.xdp.inv.service.ConfigService;
import com.xdp.inv.service.header.InvHeaderDocumentReader;
import com.xdp.inv.service.header.InvHeaderWriter;
import com.xdp.inv.service.workflow.inv_header.InvHeaderWorkflowLockService.LockPlan;
import com.xdp.inv.wms.service.WmsGiExecutionPolicyService;
import com.xdp.lib.dto.RequestContext;
import com.xdp.lib.exceptions.BusinessException;
import com.xdp.scm_inv.sdk.dto.request.WorkflowRequest;
import com.xdp.workflow.sdk.service.WorkflowService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.springframework.beans.factory.ObjectProvider;

import java.util.List;

import static com.xdp.inv.service.RedisLockService.LockKeyBuilder.invHeader;
import static com.xdp.inv.service.RedisLockService.LockKeyBuilder.itemSite;
import static com.xdp.inv.service.RedisLockService.LockKeyBuilder.itemWarehouse;
import static com.xdp.inv.service.RedisLockService.LockKeyBuilder.lot;
import static com.xdp.inv.service.RedisLockService.LockKeyBuilder.wmsRequest;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * Kiểm tra khóa dùng chung cho Core, kể cả gửi duyệt/hủy và trường hợp đổi bucket trong lúc chờ.
 */
class InvHeaderWorkflowCoreLockTest {
    private final InvHeaderDocumentReader documents = mock(InvHeaderDocumentReader.class);
    private final RedisLockService redis = mock(RedisLockService.class);
    private final WmsGiExecutionPolicyService policy = mock(WmsGiExecutionPolicyService.class);
    private final ConfigService configuration = mock(ConfigService.class);
    @SuppressWarnings("unchecked")
    private final ObjectProvider<WmsGiExecutionPolicyService> policies = mock(ObjectProvider.class);
    private final InvHeaderWorkflowLockService service =
            new InvHeaderWorkflowLockService(documents, redis, null, policies, null, configuration, null);
    private final RequestContext context = RequestContext.of(137L, "approver");

    @BeforeEach
    void prepare() {
        when(policies.getObject()).thenReturn(policy);
        when(documents.findInvTransactions(context, 100L)).thenReturn(List.of(row(3L), row(3L)));
        when(documents.findLotTransactions(context, 100L)).thenReturn(List.of(
                LotTransaction.builder().itemId(1L).siteId(2L).warehouseId(8L).locationId(9L).lotId(5L).build()));
    }

    @ParameterizedTest
    @CsvSource({"GI,start", "GI,cancel", "GI,finish", "GR,start", "GR,cancel", "GR,finish",
            "ADJ-IN,start", "ADJ-IN,cancel", "ADJ-IN,finish", "ADJ-OUT,start", "ADJ-OUT,cancel", "ADJ-OUT,finish"})
    void coreDungCungKhoaHeaderTonVaLotChoMoiLenh(String transaction, String command) {
        header(transaction);
        LockPlan plan = switch (command) {
            case "start" -> service.planStart(context, 100L);
            case "cancel" -> service.planCancel(context, 100L);
            default -> service.plan(context, 1, 100L);
        };
        assertThat(plan.keys()).contains(invHeader(137L, 100L), wmsRequest(137L, 100L),
                itemSite(137L, 1L, 2L), itemWarehouse(137L, 1L, 2L, 3L, null),
                itemWarehouse(137L, 1L, 2L, 8L, 9L), lot(137L, 5L)).doesNotHaveDuplicates();
        verify(documents).findInvTransactions(context, 100L);
        verify(documents).findLotTransactions(context, 100L);
    }

    @Test
    void coreDoiBucketTrongLucChoPhaiDungTruocKhiTinhTon() {
        header("GI");
        LockPlan plan = service.plan(context, 1, 100L);
        when(documents.findInvTransactions(context, 100L)).thenReturn(List.of(row(99L)));
        assertThatThrownBy(() -> service.validateLockedSnapshot(context, plan)).isInstanceOf(BusinessException.class);
    }

    @Test
    void coreDoiLotTrongLucChoPhaiDungTruocKhiTinhTon() {
        header("GI");
        LockPlan plan = service.plan(context, 1, 100L);
        when(documents.findLotTransactions(context, 100L)).thenReturn(List.of(
                LotTransaction.builder().itemId(1L).siteId(2L).warehouseId(3L).lotId(99L).build()));
        assertThatThrownBy(() -> service.validateLockedSnapshot(context, plan)).isInstanceOf(BusinessException.class);
    }

    @Test
    void giReleasedChuaGhiSoVanDuocHuyVaLuuHeaderMotLan() {
        InvHeader released = header("GI");
        released.setStatus(1);
        released.markWmsGiExecutionState(InvHeader.WMS_GI_RELEASED);
        InvHeaderWriter writer = mock(InvHeaderWriter.class);
        InvHeaderWorkflowResources resources = mock(InvHeaderWorkflowResources.class);
        InvHeaderCancellationService cancellation = new InvHeaderCancellationService(documents, writer,
                null, null, null, mock(WorkflowService.class), resources, null);
        cancellation.cancel(context, 4, WorkflowRequest.builder().rootId(100L).build());
        assertThat(released.getStatus()).isEqualTo(4);
        verify(resources).rollbackGoodsIssueReservation(context, released);
        verify(writer).update(context, released);
    }

    @Test
    void phieuChuaCoDongVanPhaiKhoaHeader() {
        header("GI");
        when(documents.findInvTransactions(context, 100L)).thenReturn(List.of());
        when(documents.findLotTransactions(context, 100L)).thenReturn(List.of());
        assertThat(service.plan(context, 1, 100L).keys())
                .containsExactlyInAnyOrder(invHeader(137L, 100L), wmsRequest(137L, 100L));
    }

    private InvHeader header(String transaction) {
        InvHeader header = InvHeader.builder().id(100L).companyId(137L)
                .transaction(transaction).transType(transaction).requestSourceType("DIRECT").build();
        when(documents.findById(context, 100L)).thenReturn(header);
        return header;
    }

    @Test
    void companyPricingPhaiKhoaSiteKhongChoHaiNhaMayDungChungGia() {
        header("GI");
        when(configuration.isCompany(context)).thenReturn(true);
        assertThat(service.plan(context, 1, 100L).keys()).contains(itemSite(137L, 1L, 0L));
        verify(configuration).isCompany(context);
    }

    private InvTransaction row(Long warehouseId) {
        return InvTransaction.builder().id(101L).itemId(1L).siteId(2L).warehouseId(warehouseId).build();
    }
}
