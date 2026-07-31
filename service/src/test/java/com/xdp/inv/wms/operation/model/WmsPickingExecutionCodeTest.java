package com.xdp.inv.wms.operation.model;

import com.xdp.lib.dto.RequestContext;
import com.xdp.scm_inv.sdk.utils.ApplicationConstants;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;

class WmsPickingExecutionCodeTest {

    @Test
    void createsNormalizedSerialAuditFromPickingExecution() {
        RequestContext context = RequestContext.of(1L, "tester");
        WmsPickingExecution execution = WmsPickingExecution.builder()
                .id(10L)
                .companyId(1L)
                .taskId(20L)
                .taskLineId(30L)
                .itemId(40L)
                .lotId(50L)
                .build();

        WmsPickingExecutionCode code = WmsPickingExecutionCode.of(
                context,
                execution,
                ApplicationConstants.PickingExecutionCodeType.SERIAL,
                "  SERIAL-001  "
        );

        assertEquals("SERIAL-001", code.getCode());
        assertEquals("SERIAL", code.getCodeType());
        assertEquals(ApplicationConstants.WmsFulfillmentState.PICKED.name(), code.getState());
        assertEquals(execution.getId(), code.getExecutionId());
    }
}
