package com.xdp.inv.wms.request.dto;

import com.xdp.inv.model.LotMaster;
import com.xdp.inv.wms.request.model.WmsRequestLine;
import com.xdp.scm_inv.sdk.dto.ItemDTO;
import com.xdp.scm_inv.sdk.dto.WarehouseDTO;
import com.xdp.scm_inv.sdk.dto.WarehouseLocationDTO;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;

import static org.junit.jupiter.api.Assertions.assertEquals;

class WmsRequestLineDtoMappingTest {

    @Test
    void mapsSourceMasterIdsTogetherWithCodes() {
        WmsRequestLine line = WmsRequestLine.builder()
                .id(1L)
                .headerId(2L)
                .headerCode("REQ-GI-001")
                .itemId(10L)
                .siteId(20L)
                .warehouseId(30L)
                .locationId(40L)
                .lotId(50L)
                .toSiteId(60L)
                .toWarehouseId(70L)
                .toLocationId(80L)
                .reqQuantity(BigDecimal.TEN)
                .executedQuantity(new BigDecimal("8"))
                .cancelledQuantity(BigDecimal.ONE)
                .build();

        WmsRequestLineDTO dto = WmsRequestLineDTO.detailed(
                line,
                1,
                ItemDTO.builder().id(10L).code("ITEM-001").build(),
                "SITE-HCM",
                WarehouseDTO.builder().id(30L).code("WH-HCM").build(),
                WarehouseLocationDTO.builder().id(40L).code("A-01").build(),
                "SITE-HN",
                WarehouseDTO.builder().id(70L).code("WH-HN").build(),
                WarehouseLocationDTO.builder().id(80L).code("B-01").build(),
                LotMaster.builder().id(50L).code("LOT-001").build()
        );

        assertEquals(10L, dto.getItemId());
        assertEquals("ITEM-001", dto.getItemCode());
        assertEquals(20L, dto.getSiteId());
        assertEquals("SITE-HCM", dto.getSiteCode());
        assertEquals(30L, dto.getWarehouseId());
        assertEquals("WH-HCM", dto.getWarehouseCode());
        assertEquals(40L, dto.getLocationId());
        assertEquals("A-01", dto.getLocationCode());
        assertEquals(50L, dto.getLotId());
        assertEquals("LOT-001", dto.getLotCode());
        assertEquals(60L, dto.getToSiteId());
        assertEquals("SITE-HN", dto.getToSiteCode());
        assertEquals(70L, dto.getToWarehouseId());
        assertEquals("WH-HN", dto.getToWarehouseCode());
        assertEquals(80L, dto.getToLocationId());
        assertEquals("B-01", dto.getToLocationCode());
        assertEquals(8D, dto.getExecutedQuantity());
        assertEquals(8D, dto.getUsedQuantity());
        assertEquals(1D, dto.getCancelledQuantity());
        assertEquals(1D, dto.getRemainingQuantity());
    }

    @Test
    void detailDoesNotReturnNegativeRemainingQuantity() {
        WmsRequestLine line = WmsRequestLine.builder()
                .reqQuantity(BigDecimal.TEN)
                .executedQuantity(new BigDecimal("8"))
                .cancelledQuantity(new BigDecimal("3"))
                .build();

        WmsRequestLineDTO dto = WmsRequestLineDTO.detailed(
                line,
                1,
                null,
                null,
                null,
                null,
                null,
                null,
                null,
                null
        );

        assertEquals(0D, dto.getRemainingQuantity());
    }
}
