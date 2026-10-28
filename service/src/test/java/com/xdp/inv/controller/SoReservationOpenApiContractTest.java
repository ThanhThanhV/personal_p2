package com.xdp.inv.controller;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.xdp.scm_inv.sdk.dto.BaseTransactionDTO;
import io.swagger.v3.core.converter.ModelConverters;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.parameters.RequestBody;
import io.swagger.v3.oas.annotations.responses.ApiResponses;
import io.swagger.v3.oas.models.media.Schema;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import java.lang.reflect.Method;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class SoReservationOpenApiContractTest {
    @ParameterizedTest
    @ValueSource(strings = {"processSO", "processCancelSO"})
    void reservationOperationsDescribeArrayPayloadAndBothOutcomes(String name) throws Exception {
        Method method = ItemWarehouseAllocationController.class.getDeclaredMethod(name,
                Long.class, String.class, String.class, List.class);
        assertFalse(method.getAnnotation(Operation.class).description().isBlank());
        assertEquals(2, method.getAnnotation(ApiResponses.class).value().length);
        RequestBody body = method.getParameters()[3].getAnnotation(RequestBody.class);
        assertNotNull(body);
        assertTrue(body.required());
        assertEquals(BaseTransactionDTO.class, body.content()[0].array().schema().implementation());
        JsonNode example = new ObjectMapper().readTree(body.content()[0].examples()[0].value());
        assertTrue(example.isArray());
        JsonNode line = example.get(0);
        for (String field : List.of("headerId", "headerCode", "id", "code", "itemCode", "siteCode",
                "warehouseCode", "quantity", "unit")) {
            assertTrue(line.hasNonNull(field), field);
        }
        assertTrue(line.get("quantity").decimalValue().signum() > 0);
        assertFalse(line.hasNonNull("locationId"));
    }

    @Test
    void generatedTransactionSchemaExplainsTheFieldsTheSoBoundarySends() {
        Schema<?> schema = ModelConverters.getInstance().read(BaseTransactionDTO.class).get("BaseTransactionDTO");
        assertNotNull(schema);
        for (String field : List.of("headerId", "headerCode", "id", "code", "itemCode", "siteCode",
                "warehouseCode", "locationId", "quantity", "unit")) {
            Schema<?> property = (Schema<?>) schema.getProperties().get(field);
            assertNotNull(property, field);
            assertFalse(property.getDescription().isBlank(), field);
        }
    }
}
