package com.xdp.inv.event;

import com.xdp.inv.dto.AttributeDTO;
import com.xdp.scm_inv.sdk.dto.condition.ConditionConstants.DataType;
import io.vertx.core.json.JsonObject;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;

class ItemAttributeSyncTest {

    @Test
    void readsAttributesFromPayload() {
        JsonObject data = JsonObject.mapFrom(Map.of(
                "companyId", 1,
                "itemId", 55,
                "itemCode", "HH001",
                "attributes", List.of(Map.of(
                        "code", "HS_CODE",
                        "name", "Mã HS",
                        "dataType", "STRING",
                        "values", List.of("8471.30.20"),
                        "status", 1))));

        List<AttributeDTO> dtos = ItemAttributeSync.readAttributes(data);

        assertEquals(1, dtos.size());
        assertEquals("HS_CODE", dtos.get(0).getCode());
        assertEquals("Mã HS", dtos.get(0).getName());
        assertEquals(DataType.STRING, dtos.get(0).getDataType());
        assertEquals(List.of("8471.30.20"), dtos.get(0).getValues());
    }

    @Test
    void emptyAttributeListMeansDeleteAll() {
        JsonObject data = JsonObject.mapFrom(Map.of("companyId", 1, "itemId", 55, "attributes", List.of()));

        assertEquals(List.of(), ItemAttributeSync.readAttributes(data));
    }

    @Test
    void unknownDataTypeFallsBackToString() {
        JsonObject data = JsonObject.mapFrom(Map.of(
                "companyId", 1, "itemId", 55,
                "attributes", List.of(Map.of("code", "X", "dataType", "WEIRD", "values", List.of("1")))));

        assertEquals(DataType.STRING, ItemAttributeSync.readAttributes(data).get(0).getDataType());
    }

    @Test
    void entityNameMatchesMdPublisher() {
        assertEquals("scm_item_attribute", new ItemAttributeSync().getEntity());
    }
}