package com.xdp.inv.service;

import com.xdp.inv.dto.request.AuditQuantityRequest;
import com.xdp.inv.model.InvAudit;
import com.xdp.inv.model.InvAuditDetail;
import com.xdp.inv.repository.InvAuditDetailRepo;
import com.xdp.inv.repository.InvAuditRepo;
import com.xdp.inv.service.workflow.inv_audit.InvAuditWorkflowTestFixture;
import com.xdp.lib.dto.RequestContext;
import com.xdp.lib.exceptions.BusinessException;
import com.xdp.scm_inv.sdk.dto.request.WorkflowRequest;
import com.xdp.scm_inv.sdk.utils.ApplicationConstants;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.mockito.InOrder;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.math.BigDecimal;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.stream.Stream;

import static org.assertj.core.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

/**
 * Phieu kiem ke da duyet la nguon bat bien cua cac ADJ.
 */
@ExtendWith(MockitoExtension.class)
class InvAuditSourceImmutabilityTest {
    @Mock
    InvAuditRepo audits;
    @Mock
    InvAuditDetailRepo details;
    @Mock
    RedisLockService locks;
    @InjectMocks
    InvAuditService service;

    @BeforeEach
    void wireWorkflow() {
        InvAuditWorkflowTestFixture.wire(service, this);
    }

    final RequestContext context = RequestContext.of(137L, "test");

    @Test
    void khongSuaHeaderDaDuyet() {
        when(audits.findByCompanyIdAndId(137L, 10L)).thenReturn(Optional.of(audit(1)));
        assertThatThrownBy(() -> service.update(context, 10L, null)).isInstanceOf(BusinessException.class);
        verify(audits, never()).save(any());
    }

    @Test
    void khongSuaQuantityDaDuyetVaDocAuditTheoBatch() {
        when(details.findAuditIdsByDetailIds(137L, Set.of(11L))).thenReturn(List.of(10L));
        when(details.findByCompanyIdAndIdIn(137L, Set.of(11L))).thenReturn(Stream.of(detail()));
        when(audits.findByCompanyIdAndIdIn(137L, Set.of(10L))).thenReturn(List.of(audit(1)));
        assertThatThrownBy(() -> service.updateAuditQuantity(context,
                List.of(new AuditQuantityRequest(11L, BigDecimal.ONE, "test")))).isInstanceOf(BusinessException.class);
        verify(details, never()).saveAll(any());
        verify(audits, never()).findByCompanyIdAndId(anyLong(), anyLong());
        verify(locks).acquireItemLocksUntilTransactionCompletion(anyList());
        InOrder order = inOrder(details, locks);
        order.verify(details).findAuditIdsByDetailIds(137L, Set.of(11L));
        order.verify(locks).acquireItemLocksUntilTransactionCompletion(anyList());
        order.verify(details).findByCompanyIdAndIdIn(137L, Set.of(11L));
    }

    @Test
    void khongXoaDetailDaDuyet() {
        when(details.findAuditIdsByDetailIds(137L, Set.of(11L))).thenReturn(List.of(10L));
        when(details.findByCompanyIdAndIdIn(137L, Set.of(11L))).thenReturn(Stream.of(detail()));
        when(audits.findByCompanyIdAndIdIn(137L, Set.of(10L))).thenReturn(List.of(audit(1)));
        assertThatThrownBy(() -> service.cancelAuditItem(context, Map.of("ids", Set.of(11L))))
                .isInstanceOf(BusinessException.class);
        verify(details, never()).cancelAudit(anyLong(), anyString(), anySet());
    }

    @Test
    void khongHuyAuditDaDuyet() {
        when(audits.findByIdAndCompanyId(10L, 137L)).thenReturn(Optional.of(audit(1)));
        assertThatThrownBy(() -> service.cancelRequest(context, 3, WorkflowRequest.builder().rootId(10L).build()))
                .isInstanceOf(BusinessException.class);
        verify(audits, never()).save(any());
    }

    @Test
    void callbackKhongGhiLaiAuditDaDuyet() {
        when(audits.findByCompanyIdAndId(137L, 10L)).thenReturn(Optional.of(audit(1)));
        assertThatThrownBy(() -> service.finishRequest(context, 1, WorkflowRequest.builder().rootId(10L).build()))
                .isInstanceOf(BusinessException.class);
        verify(audits, never()).save(any());
    }

    @Test
    void pendingVanNhapQuantityZeroDeKiemKeThieuToanBo() {
        when(details.findAuditIdsByDetailIds(137L, Set.of(11L))).thenReturn(List.of(10L));
        when(details.findByCompanyIdAndIdIn(137L, Set.of(11L))).thenReturn(Stream.of(detail()));
        when(audits.findByCompanyIdAndIdIn(137L, Set.of(10L))).thenReturn(List.of(audit(2)));
        when(details.saveAll(anyList())).thenAnswer(call -> call.getArgument(0));
        List<InvAuditDetail> result = service.updateAuditQuantity(context,
                List.of(new AuditQuantityRequest(11L, BigDecimal.ZERO, "missing")));
        assertThat(result).singleElement()
                .satisfies(row -> assertThat(row.getDiscrepancy()).isEqualByComparingTo("-10"));
    }

    @ParameterizedTest
    @ValueSource(strings = {"1.0000001", "100000000000000000000000000000000"})
    void khongLamTronSoKiemKeKhiLuu(String value) {
        when(details.findAuditIdsByDetailIds(137L, Set.of(11L))).thenReturn(List.of(10L));
        when(details.findByCompanyIdAndIdIn(137L, Set.of(11L))).thenReturn(Stream.of(detail()));
        when(audits.findByCompanyIdAndIdIn(137L, Set.of(10L))).thenReturn(List.of(audit(2)));
        assertThatThrownBy(() -> service.updateAuditQuantity(context,
                List.of(new AuditQuantityRequest(11L, new BigDecimal(value), "test"))))
                .isInstanceOf(BusinessException.class);
        verify(details, never()).saveAll(any());
    }

    @Test
    void soKiemKeCoSoKhongDuVanLuuChinhXac() {
        when(details.findAuditIdsByDetailIds(137L, Set.of(11L))).thenReturn(List.of(10L));
        when(details.findByCompanyIdAndIdIn(137L, Set.of(11L))).thenReturn(Stream.of(detail()));
        when(audits.findByCompanyIdAndIdIn(137L, Set.of(10L))).thenReturn(List.of(audit(2)));
        when(details.saveAll(anyList())).thenAnswer(call -> call.getArgument(0));
        List<InvAuditDetail> result = service.updateAuditQuantity(context,
                List.of(new AuditQuantityRequest(11L, new BigDecimal("1.0000000"), "test")));
        assertThat(result).singleElement().satisfies(row ->
                assertThat(row.getDiscrepancy()).isEqualByComparingTo("-9"));
    }

    @Test
    void khongXoaDongDaKiemKeVaBaoLoiThayViImLang() {
        InvAuditDetail row = detail();
        row.setState(ApplicationConstants.AuditState.MISSING.name());
        when(details.findAuditIdsByDetailIds(137L, Set.of(11L))).thenReturn(List.of(10L));
        when(details.findByCompanyIdAndIdIn(137L, Set.of(11L))).thenReturn(Stream.of(row));
        when(audits.findByCompanyIdAndIdIn(137L, Set.of(10L))).thenReturn(List.of(audit(2)));
        assertThatThrownBy(() -> service.cancelAuditItem(context, Map.of("ids", Set.of(11L))))
                .isInstanceOf(BusinessException.class);
        verify(details, never()).cancelAudit(anyLong(), anyString(), anySet());
    }

    @Test
    void khongXoaNeuSoDongBiXoaKhongDu() {
        InvAuditDetail row = detail();
        row.setState(ApplicationConstants.AuditState.INIT.name());
        when(details.findAuditIdsByDetailIds(137L, Set.of(11L))).thenReturn(List.of(10L));
        when(details.findByCompanyIdAndIdIn(137L, Set.of(11L))).thenReturn(Stream.of(row));
        when(audits.findByCompanyIdAndIdIn(137L, Set.of(10L))).thenReturn(List.of(audit(2)));
        when(details.cancelAudit(137L, ApplicationConstants.AuditState.INIT.name(), Set.of(11L))).thenReturn(0);
        assertThatThrownBy(() -> service.cancelAuditItem(context, Map.of("ids", Set.of(11L))))
                .isInstanceOf(BusinessException.class);
    }

    @Test
    void tuChoiNeuDongDoiAuditTrongLucChoKhoa() {
        InvAuditDetail row = detail();
        row.setAuditId(20L);
        when(details.findAuditIdsByDetailIds(137L, Set.of(11L))).thenReturn(List.of(10L));
        when(details.findByCompanyIdAndIdIn(137L, Set.of(11L))).thenReturn(Stream.of(row));
        assertThatThrownBy(() -> service.updateAuditQuantity(context,
                List.of(new AuditQuantityRequest(11L, BigDecimal.ONE, "test"))))
                .isInstanceOf(BusinessException.class);
        verify(audits, never()).findByCompanyIdAndIdIn(anyLong(), anySet());
        verify(details, never()).saveAll(any());
    }

    @Test
    void callbackTuChoiTrangThaiKhongHopLe() {
        assertThatThrownBy(() -> service.finishRequest(context, 5,
                WorkflowRequest.builder().rootId(10L).build())).isInstanceOf(BusinessException.class);
        verifyNoInteractions(locks, audits);
    }

    private InvAudit audit(int status) {
        return InvAudit.builder().id(10L).companyId(137L).status(status).build();
    }

    private InvAuditDetail detail() {
        return InvAuditDetail.builder().id(11L).companyId(137L).auditId(10L).available(new BigDecimal("10")).build();
    }
}
