package com.xdp.inv.wms.request.handler.workflow;

import com.xdp.inv.wms.request.model.WmsRequestHeader;
import com.xdp.inv.wms.request.model.WmsRequestLine;
import com.xdp.inv.wms.request.repository.WmsRequestLineRepo;
import com.xdp.inv.wms.request.service.transfer.WmsTransferRequestExecutionService;
import com.xdp.inv.wms.service.WmsConfigService;
import com.xdp.lib.dto.RequestContext;
import com.xdp.lib.exceptions.BusinessException;
import com.xdp.scm_inv.sdk.dto.TenantWmsConfig;
import com.xdp.scm_inv.sdk.utils.ApplicationConstants;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.math.BigDecimal;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.Mockito.when;
import static org.mockito.Mockito.lenient;

@ExtendWith(MockitoExtension.class)
class TransferRequestWorkflowHandlerTest {

    @Mock
    private WmsRequestLineRepo requestLineRepo;

    @Mock
    private WmsTransferRequestExecutionService transferExecutionService;

    @Mock
    private WmsConfigService wmsConfigService;

    private TransferRequestWorkflowHandler handler;
    private RequestContext context;

    @BeforeEach
    void setUp() {
        handler = new TransferRequestWorkflowHandler(
                requestLineRepo,
                transferExecutionService,
                wmsConfigService
        );
        context = RequestContext.of(1L, "tester");
        lenient().when(wmsConfigService.getWmsConfig(context)).thenReturn(
                TenantWmsConfig.builder().enableAllocation(true).build()
        );
    }

    @Test
    void startAcceptsCompleteOneLineTransfer() {
        WmsRequestHeader header = header(ApplicationConstants.STATUS_NEW);
        when(requestLineRepo.findByCompanyIdAndHeaderId(1L, 100L))
                .thenReturn(List.of(validLine()));

        assertDoesNotThrow(() -> handler.onStartRequest(context, header));
    }

    @Test
    void startRejectsMissingTarget() {
        WmsRequestHeader header = header(ApplicationConstants.STATUS_NEW);
        WmsRequestLine invalid = validLine();
        invalid.setToWarehouseId(null);
        when(requestLineRepo.findByCompanyIdAndHeaderId(1L, 100L))
                .thenReturn(List.of(invalid));

        assertThrows(BusinessException.class, () -> handler.onStartRequest(context, header));
    }

    @Test
    void startRejectsWhenAllocationIsDisabled() {
        when(wmsConfigService.getWmsConfig(context)).thenReturn(
                TenantWmsConfig.builder().enableAllocation(false).build()
        );

        assertThrows(
                BusinessException.class,
                () -> handler.onStartRequest(context, header(ApplicationConstants.STATUS_NEW))
        );
    }

    @Test
    void approveMovesRequestToInProgress() {
        WmsRequestHeader header = header(ApplicationConstants.STATUS_PENDING);

        handler.onApprove(context, header);

        assertEquals(ApplicationConstants.STATUS_APPROVED, header.getStatus());
        assertEquals(ApplicationConstants.WmsRequestState.IN_PROGRESS.getCode(), header.getState());
    }

    private WmsRequestHeader header(Integer status) {
        return WmsRequestHeader.builder()
                .id(100L)
                .companyId(1L)
                .code("REQ-TRANSFER-001")
                .type(ApplicationConstants.WmsRequestType.REQ_TRANSFER.getCode())
                .status(status)
                .build();
    }

    private WmsRequestLine validLine() {
        return WmsRequestLine.builder()
                .id(101L)
                .companyId(1L)
                .headerId(100L)
                .headerCode("REQ-TRANSFER-001")
                .itemId(10L)
                .siteId(20L)
                .warehouseId(30L)
                .locationId(40L)
                .lotId(50L)
                .toSiteId(21L)
                .toWarehouseId(31L)
                .toLocationId(41L)
                .reqQuantity(BigDecimal.TEN)
                .executedQuantity(BigDecimal.ZERO)
                .unit("EA")
                .build();
    }
}
