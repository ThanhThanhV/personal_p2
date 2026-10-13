package com.xdp.inv.controller;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.xdp.inv.config.JsonObjectConfig;
import com.xdp.inv.dto.request.ItemRequest;
import com.xdp.scm_inv.sdk.utils.ApplicationConstants.ExpiryCalculationMethod;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * Dùng ObjectMapper cấu hình thực để kiểm tra DTO chung của create/update và list import.
 * Không cho JSON sai kiểu bị ép thành một cấu hình HSD hợp lệ ngoài ý người nhập.
 */
class ItemExpiryRequestValidationTest {

    private final ObjectMapper mapper = new JsonObjectConfig().objectMapper();

    @ParameterizedTest
    @ValueSource(strings = { "0", "1", "-1", "1.0", "\"true\"", "\"false\"", "\"\"", "[]", "{}" })
    void expiryManagedRequiresJsonBooleanForSingleAndImportPayloads(String value) {
        assertInvalidForBothPayloads("{\"expiryManaged\":" + value + "}");
    }

    @ParameterizedTest
    @ValueSource(strings = { "0", "1", "2", "\"0\"", "\"1\"", "\"2\"", "\"OTHER\"", "\"\"", "true", "[]", "{}" })
    void expiryMethodRejectsNumericAndUnknownCodesForSingleAndImportPayloads(String value) {
        assertInvalidForBothPayloads("{\"expiryCalculationMethod\":" + value + "}");
    }

    @ParameterizedTest
    @ValueSource(strings = { "1.5", "30.0", "\"30\"", "true", "2147483648", "[]", "{}" })
    void expiryDaysRequiresJsonIntegerForSingleAndImportPayloads(String value) {
        assertInvalidForBothPayloads("{\"expiryDays\":" + value + "}");
    }

    private void assertInvalidForBothPayloads(String json) {
        assertThatThrownBy(() -> mapper.readValue(json, ItemRequest.class))
                .isInstanceOf(JsonProcessingException.class);
        assertThatThrownBy(() -> mapper.readValue("[" + json + "]", new TypeReference<List<ItemRequest>>() { }))
                .isInstanceOf(JsonProcessingException.class);
    }

    @Test
    void acceptsDeclaredTypesAndNormalizesMethodCodes() throws Exception {
        ItemRequest request = mapper.readValue("""
                {"expiryManaged":true,"expiryCalculationMethod":" manufacture_date ","expiryDays":30}
                """, ItemRequest.class);

        assertThat(request.getExpiryManaged()).isTrue();
        assertThat(request.getExpiryCalculationMethod()).isEqualTo(ExpiryCalculationMethod.MANUFACTURE_DATE);
        assertThat(request.getExpiryDays()).isEqualTo(30);
        List<ItemRequest> imported = mapper.readValue("""
                [{"expiryManaged":false},{"expiryManaged":true,"expiryCalculationMethod":"MANUAL"}]
                """, new TypeReference<List<ItemRequest>>() { });
        assertThat(imported.getFirst().getExpiryManaged()).isFalse();
        assertThat(imported.get(1).getExpiryCalculationMethod()).isEqualTo(ExpiryCalculationMethod.MANUAL);
    }

    @Test
    void omittedOrNullFieldsRemainOmittedAndClientCannotSupplyPolicyVersion() throws Exception {
        ItemRequest request = mapper.readValue("""
                {"expiryManaged":null,"expiryCalculationMethod":null,"expiryDays":null,"expiryPolicyVersion":999}
                """, ItemRequest.class);

        assertThat(request.getExpiryManaged()).isNull();
        assertThat(request.getExpiryCalculationMethod()).isNull();
        assertThat(request.getExpiryDays()).isNull();
    }
}
