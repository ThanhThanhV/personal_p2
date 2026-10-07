package com.xdp.inv.wms.request.dto;

import com.xdp.inv.model.LotMaster;
import com.xdp.inv.wms.request.model.WmsRequestLine;
import com.xdp.scm_inv.sdk.dto.ItemDTO;
import com.xdp.scm_inv.sdk.dto.WarehouseDTO;
import com.xdp.scm_inv.sdk.dto.WarehouseLocationDTO;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class WmsRequestLineRefDtoMappingTest {

    @Test
    void mapsSourceMasterIdsTogetherWithCodes() {
        WmsRequestLine line = WmsRequestLine.builder()
                .id(1L)
                .itemId(10L)
                .siteId(20L)
                .warehouseId(30L)
                .locationId(40L)
                .lotId(50L)
                .reqQuantity(BigDecimal.TEN)
                .executedQuantity(BigDecimal.ONE)
                .unit("EA")
                .unitPrice(new BigDecimal("25000.50"))
                .amount(new BigDecimal("250005.00"))
                .build();

        WmsRequestLineRefDTO dto = WmsRequestLineRefDTO.fromSource(
                line,
                ItemDTO.builder().id(10L).code("ITEM-001").build(),
                "SITE-HCM",
                WarehouseDTO.builder().id(30L).code("WH-HCM").build(),
                WarehouseLocationDTO.builder()
                        .id(40L)
                        .code("A-01")
                        .name("Kệ A - ô 01")
                        .build(),
                LotMaster.builder().id(50L).code("LOT-001").build(),
                9D
        );

        assertEquals(10L, dto.getItemId());
        assertEquals("ITEM-001", dto.getItemCode());
        assertEquals(20L, dto.getSiteId());
        assertEquals("SITE-HCM", dto.getSiteCode());
        assertEquals(30L, dto.getWarehouseId());
        assertEquals("WH-HCM", dto.getWarehouseCode());
        assertEquals(40L, dto.getLocationId());
        assertEquals("A-01", dto.getLocationCode());
        assertEquals("Kệ A - ô 01", dto.getLocationName());
        assertEquals(40L, dto.getFromLocationId());
        assertEquals("A-01", dto.getFromLocationCode());
        assertEquals("Kệ A - ô 01", dto.getFromLocationName());
        assertEquals("LOCATION", dto.getInventoryLevel());
        assertTrue(dto.getInventoryLocationRequired());
        assertEquals(40L, dto.getInventoryLocationId());
        assertEquals("A-01", dto.getInventoryLocationCode());
        assertEquals(50L, dto.getLotId());
        assertEquals("LOT-001", dto.getLotCode());
        assertEquals(25000.50D, dto.getUnitPrice());
        assertEquals(250005.00D, dto.getAmount());
    }

    @Test
    void marksWarehouseLevelReferenceSoGiDoesNotMapPhysicalPickingLocation() {
        WmsRequestLine line = WmsRequestLine.builder()
                .id(1L)
                .itemId(10L)
                .siteId(20L)
                .warehouseId(30L)
                .locationId(null)
                .reqQuantity(BigDecimal.TEN)
                .executedQuantity(BigDecimal.ZERO)
                .unit("EA")
                .build();

        WmsRequestLineRefDTO dto = WmsRequestLineRefDTO.fromSource(
                line,
                ItemDTO.builder().id(10L).code("ITEM-001").build(),
                "SITE-HCM",
                WarehouseDTO.builder().id(30L).code("WH-HCM").build(),
                null,
                null,
                10D
        );

        assertEquals("WAREHOUSE", dto.getInventoryLevel());
        assertFalse(dto.getInventoryLocationRequired());
        assertNull(dto.getInventoryLocationId());
        assertNull(dto.getInventoryLocationCode());
    }

    @Test
    void mapsTransferSourceAndTargetFromOneRequestLine() {
        WmsRequestLine line = WmsRequestLine.builder()
                .id(1L)
                .itemId(10L)
                .siteId(20L)
                .warehouseId(30L)
                .locationId(40L)
                .lotId(50L)
                .toSiteId(60L)
                .toWarehouseId(70L)
                .toLocationId(80L)
                .reqQuantity(BigDecimal.TEN)
                .executedQuantity(BigDecimal.ONE)
                .unit("EA")
                .build();

        WmsRequestLineRefDTO dto = WmsRequestLineRefDTO.fromTransfer(
                line,
                ItemDTO.builder().id(10L).code("ITEM-001").lotManaged(true).build(),
                "SITE-HCM",
                WarehouseDTO.builder().id(30L).code("WH-HCM").build(),
                WarehouseLocationDTO.builder().id(40L).code("A-01").build(),
                LotMaster.builder().id(50L).code("LOT-001").build(),
                "SITE-HN",
                WarehouseDTO.builder().id(70L).code("WH-HN").build(),
                WarehouseLocationDTO.builder()
                        .id(80L)
                        .code("B-01")
                        .name("Khu chờ xuất 01")
                        .build(),
                9D
        );

        assertEquals(1L, dto.getId());
        assertEquals(60L, dto.getToSiteId());
        assertEquals("SITE-HN", dto.getToSiteCode());
        assertEquals(70L, dto.getToWarehouseId());
        assertEquals("WH-HN", dto.getToWarehouseCode());
        assertEquals(80L, dto.getToLocationId());
        assertEquals("B-01", dto.getToLocationCode());
        assertEquals("Khu chờ xuất 01", dto.getToLocationName());
        assertEquals(9D, dto.getAvailableQuantity());
        assertTrue(dto.getLotManaged());
        assertTrue(dto.getLotSelectionRequired());
    }
}
