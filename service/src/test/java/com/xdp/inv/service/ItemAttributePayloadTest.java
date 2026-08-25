package com.xdp.inv.service;

import com.xdp.inv.model.ItemAttribute;
import com.xdp.scm_inv.sdk.dto.condition.ConditionConstants.DataType;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;

class ItemAttributePayloadTest {

    private ItemAttribute row(String code, String name, List<Object> values) {
        return ItemAttribute.builder()
                .id(101L).companyId(1L).itemId(55L)
                .code(code).name(name).dataType(DataType.STRING).values(values)
                .status(1)
                .build();
    }

    @Test
    void payloadMatchesMdContract() {
        Map<String, Object> payload = ItemAttributeService.buildMdSyncPayload(
                1L, 55L, "HH001", List.of(row("HS_CODE", "Mã HS", List.of("8471.30.20"))));

        assertEquals(1L, payload.get("companyId"));
        assertEquals(55L, payload.get("itemId"));
        assertEquals("HH001", payload.get("itemCode"));

        @SuppressWarnings("unchecked")
        List<Map<String, Object>> attributes = (List<Map<String, Object>>) payload.get("attributes");
        assertEquals(1, attributes.size());
        assertEquals("HS_CODE", attributes.get(0).get("code"));
        assertEquals("STRING", attributes.get(0).get("dataType"));
        assertEquals(List.of("8471.30.20"), attributes.get(0).get("values"));
    }

    @Test
    void emptySetStillCarriesEmptyList() {
        Map<String, Object> payload = ItemAttributeService.buildMdSyncPayload(1L, 55L, "HH001", List.of());

        @SuppressWarnings("unchecked")
        List<Map<String, Object>> attributes = (List<Map<String, Object>>) payload.get("attributes");
        assertNotNull(attributes);
        assertTrue(attributes.isEmpty());
    }
}