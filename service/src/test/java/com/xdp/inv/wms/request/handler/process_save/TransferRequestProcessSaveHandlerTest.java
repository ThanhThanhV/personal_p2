package com.xdp.inv.wms.request.handler.process_save;

import com.xdp.md.sdk.dto.ItemDTO;
import com.xdp.md.sdk.dto.SiteDTO;
import com.xdp.md.sdk.dto.WarehouseDTO;
import com.xdp.inv.model.LotMaster;
import com.xdp.md.sdk.dto.WarehouseLocationDTO;
import com.xdp.inv.wms.request.dto.WmsReference;
import com.xdp.inv.wms.request.dto.WmsRequestHeaderDTO;
import com.xdp.inv.wms.request.dto.WmsRequestLineDTO;
import com.xdp.lib.dto.RequestContext;
import com.xdp.lib.exceptions.BusinessException;
import com.xdp.scm_inv.sdk.dto.InfoMessageDTO;
import com.xdp.scm_inv.sdk.utils.ApplicationConstants;
import org.junit.jupiter.api.Test;

import java.util.HashMap;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class TransferRequestProcessSaveHandlerTest {

    private final TransferRequestProcessSaveHandler handler = new TransferRequestProcessSaveHandler();

    @Test
    void acceptsOneLineWithCompleteSourceAndTarget() {
        WmsReference reference = reference();
        WmsRequestLineDTO line = validLine();
        Map<Long, List<InfoMessageDTO>> messages = new HashMap<>();

        handler.validateLineCustom(
                RequestContext.of(1L, "tester"),
                WmsRequestHeaderDTO.builder().type("REQ-TRANSFER").build(),
                line,
                reference,
                1L,
                messages,
                true
        );

        assertTrue(messages.isEmpty());
    }

    @Test
    void acceptsRequestWithoutSpecificLotSoTransferCanSelectItLater() {
        WmsRequestLineDTO line = validLine();
        line.setLotCode(null);
        Map<Long, List<InfoMessageDTO>> messages = new HashMap<>();

        handler.validateLineCustom(RequestContext.of(1L, "tester"),
                WmsRequestHeaderDTO.builder().type("REQ-TRANSFER").build(),
                line, reference(), 1L, messages, true);

        assertTrue(messages.isEmpty());
    }

    @Test
    void rejectsWarehouseToLocationTransfer() {
        WmsRequestLineDTO line = validLine();
        line.setLocationCode(null);
        Map<Long, List<InfoMessageDTO>> messages = new HashMap<>();

        handler.validateLineCustom(
                RequestContext.of(1L, "tester"),
                WmsRequestHeaderDTO.builder().type("REQ-TRANSFER").build(),
                line,
                reference(),
                1L,
                messages,
                true
        );

        assertTrue(messages.containsKey(1L));
    }

    @Test
    void rejectsClientSuppliedExecutedQuantity() {
        WmsRequestLineDTO line = validLine();
        line.setExecutedQuantity(1D);

        assertThrows(BusinessException.class, () -> handler.preProcess(
                RequestContext.of(1L, "tester"),
                WmsRequestHeaderDTO.builder().type("REQ-TRANSFER").build(),
                List.of(line)
        ));
    }

    private WmsRequestLineDTO validLine() {
        return WmsRequestLineDTO.builder()
                .itemCode("ITEM-01")
                .siteCode("SITE-A")
                .warehouseCode("WH-A")
                .locationCode("A-01")
                .lotCode("LOT-01")
                .toSiteCode("SITE-B")
                .toWarehouseCode("WH-B")
                .toLocationCode("B-01")
                .reqQuantity(10D)
                .executedQuantity(0D)
                .unit("EA")
                .build();
    }

    private WmsReference reference() {
        ItemDTO item = ItemDTO.builder().id(10L).code("ITEM-01").lotManaged(true).build();
        SiteDTO sourceSite = SiteDTO.builder().id(20L).code("SITE-A").build();
        SiteDTO targetSite = SiteDTO.builder().id(21L).code("SITE-B").build();
        WarehouseDTO sourceWarehouse = WarehouseDTO.builder()
                .id(30L).code("WH-A").siteId(20L).build();
        WarehouseDTO targetWarehouse = WarehouseDTO.builder()
                .id(31L).code("WH-B").siteId(21L).build();
        WarehouseLocationDTO sourceLocation = WarehouseLocationDTO.builder()
                .id(40L).code("A-01").warehouseId(30L).build();
        WarehouseLocationDTO targetLocation = WarehouseLocationDTO.builder()
                .id(41L).code("B-01").warehouseId(31L).build();
        LotMaster sourceLot = LotMaster.builder()
                .id(50L)
                .code("LOT-01")
                .itemId(10L)
                .siteId(20L)
                .warehouseId(30L)
                .locationId(40L)
                .build();

        return WmsReference.builder()
                .itemCodeMap(Map.of(item.getCode(), item))
                .siteCodeMap(Map.of(
                        sourceSite.getCode(), sourceSite,
                        targetSite.getCode(), targetSite
                ))
                .warehouseCodeMap(Map.of(
                        sourceWarehouse.getCode(), sourceWarehouse,
                        targetWarehouse.getCode(), targetWarehouse
                ))
                .locationCodeMap(Map.of(
                        sourceLocation.getCode(), sourceLocation,
                        targetLocation.getCode(), targetLocation
                ))
                .lotCodeMap(Map.of(sourceLot.getCode(), sourceLot))
                .build();
    }
}
