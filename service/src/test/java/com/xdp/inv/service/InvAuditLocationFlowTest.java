package com.xdp.inv.service;

import com.xdp.inv.dto.request.AuditDetailRequest;
import com.xdp.inv.integration.MdInventoryCatalog;
import com.xdp.md.sdk.dto.WarehouseDTO;
import java.util.Map;
import com.xdp.inv.model.*;
import com.xdp.inv.repository.*;
import com.xdp.inv.service.support.AuditStorageValidator;
import com.xdp.inv.service.workflow.inv_audit.InvAuditWorkflowTestFixture;
import com.xdp.lib.dto.RequestContext;
import com.xdp.lib.exceptions.BusinessException;
import com.xdp.scm_inv.sdk.dto.request.WorkflowRequest;
import com.xdp.workflow.sdk.service.WorkflowService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.*;
import org.mockito.junit.jupiter.MockitoExtension;

import java.math.BigDecimal;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.stream.Stream;

import static org.assertj.core.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

/**
 * Pham vi header va snapshot lot phai khop truoc tao detail/gui/duyet.
 */
@ExtendWith(MockitoExtension.class)
class InvAuditLocationFlowTest {
    @Mock
    InvAuditRepo audits;
    @Mock
    InvAuditDetailRepo details;
    @Mock
    LotMasterRepo lots;
    @Mock
    ItemRepo items;
    @Mock
    LotService lotService;
    @Mock
    MdInventoryCatalog mdCatalog;
    @Mock
    RedisLockService locks;
    @Mock
    AuditStorageValidator storage;
    @Mock
    WorkflowService workflow;
    @InjectMocks
    InvAuditService service;

    @BeforeEach
    void wireWorkflow() {
        InvAuditWorkflowTestFixture.wire(service, this);
    }

    final RequestContext context = RequestContext.of(137L, "test");

    InvAudit audit(int status) {
        return InvAudit.builder().id(10L).companyId(137L).siteId(2L).warehouseId(3L).locationId(4L).status(status)
                .build();
    }

    LotMaster lot(long location) {
        return LotMaster.builder().id(20L).companyId(137L).siteId(2L).warehouseId(3L).locationId(location)
                .itemId(1L).status(1).unit("KG").available(BigDecimal.TEN).unitCost(BigDecimal.ONE).build();
    }

    @Test
    void khongDoiPhamViKhiDaCoDetailNhungChoSuaCungPhamVi() {
        when(details.existsByCompanyIdAndAuditId(137L, 10L)).thenReturn(true);
        assertThatThrownBy(() -> service.validateScopeChange(context, audit(5), 2L, 3L, 99L)).isInstanceOf(
                BusinessException.class);
        assertThatCode(() -> service.validateScopeChange(context, audit(5), 2L, 3L, 4L)).doesNotThrowAnyException();
    }

    @Test
    void taoDetailChanLotKhacViTriVaRetryKhongTaoTrung() {
        when(audits.findByCompanyIdAndId(137L, 10L)).thenReturn(Optional.of(audit(5)));
        assertThatThrownBy(() -> service.createAuditDetailsFromLotMasters(context, audit(5), List.of(lot(99))))
                .isInstanceOf(BusinessException.class);
        verify(details, never()).saveAll(any());
        when(details.findByCompanyIdAndAuditIdOrderById(137L, 10L))
                .thenReturn(List.of(InvAuditDetail.builder().id(11L).lotId(20L).build()));
        when(items.findByCompanyIdAndIds(137L, Set.of(1L)))
                .thenReturn(Stream.of(Item.builder().id(1L).companyId(137L).build()));
        service.createAuditDetailsFromLotMasters(context, audit(5), List.of(lot(4)));
        verify(details).saveAll(argThat(rows -> !rows.iterator().hasNext()));
    }

    @Test
    void chonLoKhongHoatDongHoacTrungIdBiChanTruocKhiLuu() {
        when(audits.findByCompanyIdAndId(137L, 10L)).thenReturn(Optional.of(audit(5)));
        LotMaster inactive = lot(4);
        inactive.setStatus(0);
        assertThatThrownBy(() -> service.createAuditDetailsFromLotMasters(context, audit(5), List.of(inactive)))
                .isInstanceOf(BusinessException.class);
        assertThatThrownBy(() -> service.createAuditDetailsFromLotMasters(context, audit(5), List.of(lot(4), lot(4))))
                .isInstanceOf(BusinessException.class);
        verify(details, never()).saveAll(any());
    }

    @Test
    void webChonMaLoKhongDuyNhatPhaiBaoLoi() {
        when(audits.findByCompanyIdAndId(137L, 10L)).thenReturn(Optional.of(audit(5)));
        when(mdCatalog.warehousesByCodes(context, Set.of("WH")))
                .thenReturn(Map.of("WH", WarehouseDTO.builder().id(3L).build()));
        LotMaster first = lot(4);
        first.setCode("DUP");
        LotMaster second = lot(4);
        second.setId(21L);
        second.setCode("DUP");
        when(lotService.findByCodes(context, Set.of("DUP"))).thenReturn(Stream.of(first, second));
        AuditDetailRequest request = AuditDetailRequest.builder().auditId(10L).warehouseCode("WH")
                .lots(Set.of("DUP")).build();
        assertThatThrownBy(() -> service.createAuditDetail(context, request)).isInstanceOf(BusinessException.class);
        verify(details, never()).saveAll(any());
    }

    @Test
    void webChonLoDungMaNhungSaiViTriPhaiBaoLoiTheoLo() {
        when(audits.findByCompanyIdAndId(137L, 10L)).thenReturn(Optional.of(audit(5)));
        when(mdCatalog.warehousesByCodes(context, Set.of("WH")))
                .thenReturn(Map.of("WH", WarehouseDTO.builder().id(3L).build()));
        LotMaster wrong = lot(99);
        wrong.setCode("LOT-OUTSIDE");
        when(lotService.findByCodes(context, Set.of("LOT-OUTSIDE"))).thenReturn(Stream.of(wrong));
        AuditDetailRequest request = AuditDetailRequest.builder().auditId(10L).warehouseCode("WH")
                .lots(Set.of("LOT-OUTSIDE")).build();
        assertThatThrownBy(() -> service.createAuditDetail(context, request))
                .isInstanceOf(BusinessException.class);
        verify(details, never()).saveAll(any());
    }

    @Test
    void guiDuyetChanDetailCoHangKhongKhopLoDuPhamViDung() {
        when(audits.findByIdAndCompanyId(10L, 137L)).thenReturn(Optional.of(audit(5)));
        when(details.findByCompanyIdAndAuditIdOrderById(137L, 10L)).thenReturn(List.of(
                InvAuditDetail.builder().id(11L).companyId(137L).auditId(10L).itemId(99L).lotId(20L).build()));
        when(lots.findByCompanyIdAndIdIn(eq(137L), eq(Set.of(20L)))).thenReturn(Stream.of(lot(4)));
        when(items.findByCompanyIdAndIds(137L, Set.of(1L)))
                .thenReturn(Stream.of(Item.builder().id(1L).companyId(137L).build()));
        assertThatThrownBy(() -> service.startRequest(context, 10L)).isInstanceOf(BusinessException.class);
        verifyNoInteractions(workflow);
    }

    @Test
    void khongLuuLotTroDenHangKhongConTrongCompany() {
        when(audits.findByCompanyIdAndId(137L, 10L)).thenReturn(Optional.of(audit(5)));
        when(items.findByCompanyIdAndIds(137L, Set.of(1L))).thenReturn(Stream.empty());
        assertThatThrownBy(() -> service.createAuditDetailsFromLotMasters(context, audit(5), List.of(lot(4))))
                .isInstanceOf(BusinessException.class);
        verify(details, never()).saveAll(any());
    }

    @Test
    void guiDuyetKiemCauHinhVaChanDetailNgoaiPhamVi() {
        when(audits.findByIdAndCompanyId(10L, 137L)).thenReturn(Optional.of(audit(5)));
        when(details.findByCompanyIdAndAuditIdOrderById(137L, 10L))
                .thenReturn(List.of(InvAuditDetail.builder().id(11L).lotId(20L).build()));
        when(lots.findByCompanyIdAndIdIn(eq(137L), anySet())).thenReturn(Stream.of(lot(99)));
        assertThatThrownBy(() -> service.startRequest(context, 10L)).isInstanceOf(BusinessException.class);
        verify(storage).resolve(context, null, 2L, null, 3L, null, 4L);
        verifyNoInteractions(workflow);
        verify(audits, never()).save(any());
    }

    @Test
    void callbackPheDuyetCungKiemLaiPhamVi() {
        when(audits.findByCompanyIdAndId(137L, 10L)).thenReturn(Optional.of(audit(2)));
        when(details.findByCompanyIdAndAuditIdOrderById(137L, 10L))
                .thenReturn(List.of(InvAuditDetail.builder().id(11L).lotId(20L).build()));
        when(lots.findByCompanyIdAndIdIn(eq(137L), anySet())).thenReturn(Stream.of(lot(99)));
        assertThatThrownBy(() -> service.finishRequest(context, 1, WorkflowRequest.builder().rootId(10L).build()))
                .isInstanceOf(BusinessException.class);
        verify(audits, never()).save(any());
    }
}
