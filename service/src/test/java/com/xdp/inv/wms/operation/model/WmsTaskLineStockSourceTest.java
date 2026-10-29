package com.xdp.inv.wms.operation.model;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.xdp.inv.wms.operation.dto.WmsTaskLineDTO;
import com.xdp.lib.dto.RequestContext;
import com.xdp.lib.exceptions.BusinessException;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;

class WmsTaskLineStockSourceTest {

    private final RequestContext context = RequestContext.of(137L, "tester");

    @ParameterizedTest
    @ValueSource(strings = {PickingStockSource.ITEM_LOCATION, PickingStockSource.OFFICIAL_STOCK})
    void acceptsStockSourceFromJsonRequestAndPreservesItInResponse(String source) throws Exception {
        ObjectMapper mapper = new ObjectMapper();
        WmsTaskLineDTO request = mapper.readValue(
                "{\"stockSource\":\"" + source + "\"}", WmsTaskLineDTO.class);

        assertEquals(source, request.getStockSource());
        assertEquals(source, mapper.readTree(mapper.writeValueAsString(request)).get("stockSource").asText());
        assertEquals(source, WmsTaskLine.of(context, 20L, request, null, null, null, null).getStockSource());
    }

    @ParameterizedTest
    @ValueSource(strings = {PickingStockSource.ITEM_LOCATION, PickingStockSource.OFFICIAL_STOCK})
    void createsLineWithSelectedStockSource(String source) {
        WmsTaskLineDTO request = WmsTaskLineDTO.builder().stockSource(source).build();

        WmsTaskLine line = WmsTaskLine.of(context, 20L, request, null, null, null, null);

        assertEquals(source, line.getStockSource());
    }

    @ParameterizedTest
    @ValueSource(strings = {PickingStockSource.ITEM_LOCATION, PickingStockSource.OFFICIAL_STOCK})
    void updatesLineWithSelectedStockSource(String source) {
        WmsTaskLine line = WmsTaskLine.builder().build();

        line.updateFromDTO(context, WmsTaskLineDTO.builder().stockSource(source).build());

        assertEquals(source, line.getStockSource());
    }

    @ParameterizedTest
    @ValueSource(strings = {"", "INVALID", "official_stock"})
    void rejectsInvalidStockSourceOnCreate(String source) {
        WmsTaskLineDTO request = WmsTaskLineDTO.builder().stockSource(source).build();

        assertThrows(BusinessException.class,
                () -> WmsTaskLine.of(context, 20L, request, null, null, null, null));
    }

    @ParameterizedTest
    @ValueSource(strings = {"", "INVALID", "official_stock"})
    void rejectsInvalidStockSourceOnUpdate(String source) {
        WmsTaskLine line = WmsTaskLine.builder()
                .stockSource(PickingStockSource.OFFICIAL_STOCK)
                .build();

        assertThrows(BusinessException.class,
                () -> line.updateFromDTO(context, WmsTaskLineDTO.builder().stockSource(source).build()));
        assertEquals(PickingStockSource.OFFICIAL_STOCK, line.getStockSource());
    }

    @Test
    void partialUpdateKeepsExistingStockSourceWhenOmitted() {
        WmsTaskLine line = WmsTaskLine.builder()
                .stockSource(PickingStockSource.OFFICIAL_STOCK)
                .build();

        line.updateFromDTO(context, WmsTaskLineDTO.builder().description("Lay hang").build());

        assertEquals(PickingStockSource.OFFICIAL_STOCK, line.getStockSource());
    }

    @Test
    void omittedSourceKeepsLegacyPhysicalStockMeaning() {
        WmsTaskLine line = WmsTaskLine.of(
                context, 20L, new WmsTaskLineDTO(), null, null, null, null);

        assertNull(line.getStockSource());
        assertEquals(PickingStockSource.ITEM_LOCATION, PickingStockSource.normalize(line.getStockSource()));
    }
}
