package com.xdp.inv.dto.response;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

class SerialResponseContractTest {

    private final ObjectMapper objectMapper = new ObjectMapper();

    @Test
    void baseViTriGiuNguyenContractJsonPhang() {
        SerialByHeaderResponse response = SerialByHeaderResponse.builder()
                .id(1L)
                .itemId(10L).itemCode("ITEM-01").itemName("Hang hoa")
                .lotId(20L).lotCode("LOT-01")
                .siteId(30L).siteCode("SITE-01").siteName("Chi nhanh")
                .warehouseId(40L).warehouseCode("WH-01").warehouseName("Kho")
                .locationId(50L).locationCode("A-01").locationName("Ke A")
                .toSiteId(31L).toSiteCode("SITE-02").toSiteName("Chi nhanh dich")
                .toWarehouseId(41L).toWarehouseCode("WH-02").toWarehouseName("Kho dich")
                .toLocationId(51L).toLocationCode("B-01").toLocationName("Ke B")
                .toLotId(21L).toLotCode("LOT-02")
                .build();

        JsonNode json = objectMapper.valueToTree(response);

        assertThat(json.get("itemId").asLong()).isEqualTo(10L);
        assertThat(json.get("warehouseCode").asText()).isEqualTo("WH-01");
        assertThat(json.get("toLocationName").asText()).isEqualTo("Ke B");
        assertThat(json.get("toLotCode").asText()).isEqualTo("LOT-02");
        assertThat(json.has("item")).isFalse();
        assertThat(json.has("sourcePosition")).isFalse();
        assertThat(json.has("targetPosition")).isFalse();
    }
}
