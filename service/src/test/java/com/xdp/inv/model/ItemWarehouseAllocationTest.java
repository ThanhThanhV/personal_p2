package com.xdp.inv.model;

import com.xdp.inv.wms.request.model.WmsRequestLine;
import com.xdp.lib.dto.RequestContext;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;

import static org.junit.jupiter.api.Assertions.*;

class ItemWarehouseAllocationTest {
    @Test
    void createsReqGiParentAllocation() {
        ItemWarehouse stock = ItemWarehouse.builder()
                .id(10L)
                .locationId(null)
                .locationType("WAREHOUSE")
                .build();
        WmsRequestLine line = WmsRequestLine.builder()
                .id(20L)
                .headerId(30L)
                .itemId(40L)
                .siteId(50L)
                .warehouseId(60L)
                .locationId(70L)
                .reqQuantity(BigDecimal.TEN)
                .build();
        ItemWarehouseAllocation a = ItemWarehouseAllocation.ofRequestGI(RequestContext.of(1L, "test"), stock, line, BigDecimal.TEN);
        assertEquals("REQ_GI", a.getType());
        assertEquals(30L, a.getHeaderId());
        assertEquals(20L, a.getTransactionId());
        assertEquals(BigDecimal.TEN, a.getRemainingQuantity());
        assertEquals("HOLD", a.getState());
        assertNull(a.getLocationId());
    }
}
