package com.xdp.inv.wms.operation.model;

import com.xdp.inv.model.ItemLocation;
import com.xdp.inv.model.ItemWarehouseAllocation;
import com.xdp.inv.wms.request.model.WmsRequestLine;
import com.xdp.lib.dto.RequestContext;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;

import static org.junit.jupiter.api.Assertions.assertEquals;

class WmsTaskLineRequestPickingPlanTest {

    @Test
    void keepsRequestTargetSeparateFromSelectedPhysicalSource() {
        RequestContext context = RequestContext.of(1L, "picker");
        WmsRequestLine requestLine = WmsRequestLine.builder()
                .id(10L)
                .headerId(11L)
                .headerCode("REQ-GI-001")
                .siteId(20L)
                .warehouseId(30L)
                .toSiteId(20L)
                .toWarehouseId(30L)
                .toLocationId(900L)
                .itemId(40L)
                .unit("EA")
                .build();
        ItemWarehouseAllocation allocation = ItemWarehouseAllocation.builder()
                .id(50L)
                .itemWarehouseId(60L)
                .locationId(null)
                .build();
        ItemLocation physicalStock = ItemLocation.builder()
                .locationId(700L)
                .lotId(80L)
                .build();

        WmsTaskLine result = WmsTaskLine.requestPickingPlan(
                context,
                100L,
                requestLine,
                allocation,
                physicalStock,
                new BigDecimal("25")
        );

        assertEquals(700L, result.getFromLocationId());
        assertEquals(900L, result.getToLocationId());
        assertEquals(60L, result.getInventoryStockId());
        assertEquals(new BigDecimal("25"), result.getQuantity());
    }
}
