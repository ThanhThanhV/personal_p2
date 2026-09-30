package com.xdp.inv.mobile.controller;

import com.xdp.inv.wms.operation.dto.WmsTaskDTO;
import com.xdp.inv.wms.operation.dto.WmsTaskExecutionDTO;
import com.xdp.inv.wms.operation.service.WmsTaskService;
import com.xdp.inv.wms.request.service.WmsRequestService;
import com.xdp.lib.dto.RequestContext;
import com.xdp.lib.exceptions.BusinessException;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.util.List;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.*;
import static org.junit.jupiter.api.Assertions.assertThrows;

class WmsTransferMobileControllerTest {
    private final WmsRequestService requests = mock(WmsRequestService.class);
    private final WmsTaskService tasks = mock(WmsTaskService.class);
    private final WmsTransferMobileController controller =
            new WmsTransferMobileController(requests, tasks);

    @Test
    void scanUsesExistingTransferExecutionWithIdempotencyKey() {
        when(tasks.getTaskHeader(any(RequestContext.class), eq(10L)))
                .thenReturn(WmsTaskDTO.builder().taskType("TRANSFER").build());
        WmsTaskExecutionDTO scan = WmsTaskExecutionDTO.builder()
                .taskLineId(20L).actualQuantity(BigDecimal.ONE)
                .idempotencyKey("PDA-TRANSFER-001").build();

        controller.execute(1L, "picker", 10L, List.of(scan));

        verify(tasks).executeTask(any(RequestContext.class), eq(10L), eq(List.of(scan)));
    }

    @Test
    void scanRouteRejectsTaskOfAnotherType() {
        assertThrows(BusinessException.class, () ->
                WmsTransferMobileController.validateTransferTask(
                        WmsTaskDTO.builder().taskType("PICKING").build()));
    }
}
