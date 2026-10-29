package com.xdp.inv.wms.request.handler.workflow;

import com.xdp.inv.wms.request.model.WmsRequestHeader;
import com.xdp.inv.wms.request.service.allocation.WmsRequestAllocationService;
import com.xdp.inv.wms.service.WmsConfigService;
import com.xdp.lib.dto.RequestContext;
import com.xdp.lib.exceptions.BusinessException;
import com.xdp.scm_inv.sdk.dto.TenantWmsConfig;
import com.xdp.scm_inv.sdk.utils.ApplicationConstants;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.api.Test;
import org.mockito.junit.jupiter.MockitoExtension;
import org.mockito.Mock;
import org.mockito.Mockito;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class OutboundRequestWorkflowHandlerTest {

    @Mock
    private WmsRequestAllocationService allocationService;

    @Mock
    private WmsConfigService wmsConfigService;

    private OutboundRequestWorkflowHandler handler;
    private RequestContext context;
    private WmsRequestHeader header;

    @BeforeEach
    void setUp() {
        handler = new OutboundRequestWorkflowHandler(allocationService, wmsConfigService);
        context = RequestContext.of(1L, "tester");
        header = WmsRequestHeader.builder()
                .id(100L)
                .companyId(1L)
                .type(ApplicationConstants.WmsRequestType.REQ_GI.getCode())
                .build();
    }

    @Test
    void startReservesWhenAllocationIsEnabled() {
        when(wmsConfigService.getWmsConfig(context)).thenReturn(
                TenantWmsConfig.builder().enableAllocation(true).build()
        );

        assertDoesNotThrow(() -> handler.onStartRequest(context, header));

        verify(allocationService).reserve(context, header);
    }

    @Test
    void startRejectsWithoutReservingWhenAllocationIsDisabled() {
        when(wmsConfigService.getWmsConfig(context)).thenReturn(
                TenantWmsConfig.builder().enableAllocation(false).build()
        );

        assertThrows(BusinessException.class, () -> handler.onStartRequest(context, header));

        verifyNoInteractions(allocationService);
    }

    @Test
    void approvalFailsBeforeChangingStatusWhenLotsAreUnavailable() {
        header.setStatus(ApplicationConstants.STATUS_PENDING);
        Mockito.doThrow(new BusinessException(ApplicationConstants.ValidationCode.lot_master_validate_not_enough_quantity))
                .when(allocationService).validateRequestLots(context, header);

        assertThrows(BusinessException.class, () -> handler.onApprove(context, header));

        Assertions.assertEquals(ApplicationConstants.STATUS_PENDING, header.getStatus());
    }
}
