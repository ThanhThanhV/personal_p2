package com.xdp.inv.wms.operation.model;

import com.xdp.lib.dto.RequestContext;
import com.xdp.scm_inv.sdk.utils.ApplicationConstants;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;

import static org.junit.jupiter.api.Assertions.assertEquals;

class WmsPickingExecutionTest {

    @Test
    void createsImmutablePickingReferenceFromActualExecution() {
        RequestContext context = RequestContext.of(1L, "picker");
        WmsTask task = WmsTask.builder().id(10L).build();
        WmsTaskLine line = WmsTaskLine.builder()
                .id(20L)
                .refId(30L)
                .itemId(40L)
                .siteId(50L)
                .warehouseId(60L)
                .unit("EA")
                .build();

        WmsPickingExecution execution = WmsPickingExecution.picked(
                context,
                task,
                line,
                70L,
                80L,
                90L,
                100L,
                BigDecimal.TEN,
                ApplicationConstants.PickingLocationMode.MOVE_TO_STAGING.getCode(),
                "PDA-0001",
                java.util.List.of("SERIAL-01"),
                java.util.List.of("HU-01")
        );

        assertEquals(10L, execution.getTaskId());
        assertEquals(20L, execution.getTaskLineId());
        assertEquals(30L, execution.getInvTransactionId());
        assertEquals(70L, execution.getInvHeaderId());
        assertEquals(80L, execution.getLotId());
        assertEquals(90L, execution.getSourceLocationId());
        assertEquals(100L, execution.getTargetLocationId());
        assertEquals(BigDecimal.TEN, execution.getQuantity());
        assertEquals("PDA-0001", execution.getIdempotencyKey());
        assertEquals("SERIAL-01", execution.getSerialNumbers());
        assertEquals("HU-01", execution.getHandlingUnitCodes());
        assertEquals(
                ApplicationConstants.WmsFulfillmentState.PICKED.name(),
                execution.getState()
        );
    }
}
