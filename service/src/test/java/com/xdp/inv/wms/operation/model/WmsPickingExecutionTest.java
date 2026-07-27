package com.xdp.inv.wms.operation.model;

import com.xdp.lib.dto.RequestContext;
import com.xdp.scm_inv.sdk.utils.ApplicationConstants;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;

import static org.junit.jupiter.api.Assertions.assertEquals;

class WmsPickingExecutionTest {

    @Test
    void keepsOfficialStockSeparateFromPhysicalPickingLocation() {
        RequestContext context = RequestContext.of(1L, "picker");
        WmsTask task = WmsTask.builder().id(10L).build();
        WmsTaskLine line = WmsTaskLine.builder()
                .id(20L)
                .requestHeaderId(30L)
                .refId(40L)
                .requestAllocationId(50L)
                .inventoryStockId(60L)
                .inventoryLocationId(70L)
                .itemId(80L)
                .siteId(90L)
                .warehouseId(100L)
                .unit("EA")
                .build();

        WmsPickingExecution execution = WmsPickingExecution.pickedFromRequest(
                context,
                task,
                line,
                110L,
                120L,
                null,
                BigDecimal.TEN,
                ApplicationConstants.PickingLocationMode.CONFIRM_ONLY.getCode(),
                "REQ-PICK-01",
                null,
                null
        );

        assertEquals(30L, execution.getRequestHeaderId());
        assertEquals(40L, execution.getRequestLineId());
        assertEquals(50L, execution.getRequestAllocationId());
        assertEquals(60L, execution.getInventoryStockId());
        assertEquals(70L, execution.getInventoryLocationId());
        assertEquals(120L, execution.getSourceLocationId());
        assertEquals(BigDecimal.ZERO, execution.getIssuedQuantity());
    }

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
