package com.xdp.inv.wms.operation.model;

import com.xdp.inv.model.Item;
import com.xdp.inv.model.LotMaster;
import com.xdp.inv.model.WarehouseLocation;
import com.xdp.inv.wms.operation.dto.WmsTaskLineDTO;
import com.xdp.lib.dto.RequestContext;
import com.xdp.scm_inv.sdk.dto.ItemDTO;
import com.xdp.scm_inv.sdk.dto.SiteDTO;
import com.xdp.scm_inv.sdk.dto.WarehouseDTO;
import com.xdp.scm_inv.sdk.dto.WarehouseLocationDTO;
import com.xdp.scm_inv.sdk.utils.ApplicationConstants;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;

import static org.junit.jupiter.api.Assertions.assertEquals;

class WmsTaskLineDescriptionTest {

    @Test
    void keepsLocationIdsWhenClientDoesNotSendLocationCodes() {
        WmsTaskLineDTO request = WmsTaskLineDTO.builder()
                .siteId(10L)
                .warehouseId(20L)
                .fromLocationId(70L)
                .toLocationId(80L)
                .quantity(BigDecimal.TEN)
                .unit("EA")
                .build();

        WmsTaskLine line = WmsTaskLine.of(
                RequestContext.of(1L, "tester"),
                90L,
                request,
                Item.builder().id(50L).build(),
                null,
                null,
                null
        );

        assertEquals(70L, line.getFromLocationId());
        assertEquals(80L, line.getToLocationId());
    }

    @Test
    void putAwayAlwaysPersistsGrReferenceType() {
        WmsTaskLineDTO request = WmsTaskLineDTO.builder()
                .siteId(10L)
                .warehouseId(20L)
                .quantity(BigDecimal.TEN)
                .unit("EA")
                .build();

        WmsTaskLine line = WmsTaskLine.of(
                RequestContext.of(1L, "tester"),
                90L,
                request,
                Item.builder().id(50L).build(),
                null,
                null,
                null
        );
        line.normalizeReferenceType(ApplicationConstants.WmsTaskType.PUT_AWAY.getCode());

        assertEquals(ApplicationConstants.WmsRefType.GR.getCode(), line.getRefType());
    }

    @Test
    void keepsDescriptionAndReferenceLineAcrossEntityAndDto() {
        WmsTaskLineDTO request = WmsTaskLineDTO.builder()
                .siteId(10L)
                .warehouseId(20L)
                .quantity(BigDecimal.TEN)
                .unit("EA")
                .refType("GI")
                .refHeaderCode("GI-001")
                .refLineId(30L)
                .refId(40L)
                .description("Lấy đúng handling unit đã chỉ định")
                .build();
        Item item = Item.builder().id(50L).build();
        LotMaster lot = LotMaster.builder().id(60L).code("LOT-001").build();
        WarehouseLocation from = WarehouseLocation.builder()
                .id(70L)
                .code("A-01")
                .build();
        WarehouseLocation to = WarehouseLocation.builder()
                .id(80L)
                .code("STAGING-01")
                .build();

        WmsTaskLine line = WmsTaskLine.of(
                RequestContext.of(1L, "tester"),
                90L,
                request,
                item,
                lot,
                from,
                to
        );
        WmsTaskLineDTO response = line.toDTO(
                ItemDTO.builder().id(50L).code("ITEM-001").build(),
                SiteDTO.builder().id(10L).code("SITE-HCM").build(),
                WarehouseDTO.builder().id(20L).code("WH-HCM").build(),
                lot,
                WarehouseLocationDTO.builder()
                        .id(70L)
                        .code("A-01")
                        .name("Kệ A - ô 01")
                        .build(),
                WarehouseLocationDTO.builder()
                        .id(80L)
                        .code("STAGING-01")
                        .name("Khu chờ xuất")
                        .build()
        );

        assertEquals(30L, response.getRefLineId());
        assertEquals(40L, response.getRefId());
        assertEquals(50L, response.getItemId());
        assertEquals("SITE-HCM", response.getSiteCode());
        assertEquals("WH-HCM", response.getWarehouseCode());
        assertEquals(60L, response.getLotId());
        assertEquals(70L, response.getFromLocationId());
        assertEquals("Kệ A - ô 01", response.getFromLocationName());
        assertEquals(80L, response.getToLocationId());
        assertEquals("Khu chờ xuất", response.getToLocationName());
        assertEquals(
                "Lấy đúng handling unit đã chỉ định",
                response.getDescription()
        );
    }
}
