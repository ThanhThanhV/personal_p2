package com.xdp.inv.mobile.service;

import com.xdp.inv.mobile.dto.request.AuditDetailMobileRequest;
import com.xdp.inv.model.InvAudit;
import com.xdp.inv.model.LotMaster;
import com.xdp.inv.service.InvAuditService;
import com.xdp.inv.service.LotService;
import com.xdp.lib.dto.RequestContext;
import com.xdp.lib.exceptions.BusinessException;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.util.List;
import java.util.Set;
import java.util.stream.Stream;

import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.*;

/** Mobile chon lo theo ID, sau do dung chung guard pham vi va trang thai lot voi Web. */
@ExtendWith(MockitoExtension.class)
class InvAuditMobileDetailSelectionTest {
    @Mock InvAuditService audits;
    @Mock LotService lotService;
    @InjectMocks InvAuditMobileService service;

    final RequestContext context = RequestContext.of(137L, "test");

    @Test
    void mobileKhongChoChonTapLoRongHoacIdSai() {
        assertThatThrownBy(() -> service.createAuditDetail(context,
                AuditDetailMobileRequest.builder().auditId(10L).warehouseId(3L).build()))
                .isInstanceOf(BusinessException.class);
        assertThatThrownBy(() -> service.createAuditDetail(context,
                AuditDetailMobileRequest.builder().auditId(10L).warehouseId(3L).lots(Set.of(-1L)).build()))
                .isInstanceOf(BusinessException.class);
        verifyNoInteractions(audits, lotService);
    }

    @Test
    void mobileTaiLoTheoTenantVaChuyenSangGuardChung() {
        InvAudit audit = InvAudit.builder().id(10L).companyId(137L).siteId(2L).warehouseId(3L)
                .locationId(4L).status(5).build();
        LotMaster lot = LotMaster.builder().id(20L).companyId(137L).siteId(2L)
                .warehouseId(3L).locationId(4L).status(1).build();
        when(audits.findLockedEditableAudit(context, 10L)).thenReturn(audit);
        when(lotService.findByIdsMobile(context, Set.of(20L))).thenReturn(Stream.of(lot));
        service.createAuditDetail(context, AuditDetailMobileRequest.builder().auditId(10L)
                .warehouseId(3L).lots(Set.of(20L)).build());
        verify(audits).createAuditDetailsFromLotMasters(context, audit, List.of(lot));
    }
}
