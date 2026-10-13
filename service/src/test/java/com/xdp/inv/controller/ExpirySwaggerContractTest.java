package com.xdp.inv.controller;

import com.xdp.inv.dto.request.ItemRequest;
import com.xdp.inv.dto.response.ItemTransactionResponse;
import com.xdp.inv.dto.response.ItemTransactionResponseDTO;
import com.xdp.inv.model.Item;
import com.xdp.inv.model.ItemExpiryPolicyHistory;
import com.xdp.scm_inv.sdk.dto.InvTransactionDTO;
import com.xdp.scm_inv.sdk.dto.ItemDTO;
import com.xdp.scm_inv.sdk.dto.LotMasterDTO;
import com.xdp.scm_inv.sdk.dto.response.ItemSuggestResponse;
import com.xdp.scm_inv.sdk.utils.ApplicationConstants.ExpiryCalculationMethod;
import io.swagger.v3.core.converter.AnnotatedType;
import io.swagger.v3.core.converter.ModelConverters;
import io.swagger.v3.core.util.Json;
import io.swagger.v3.oas.models.media.Schema;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

/** Kiểm tra OpenAPI thật, tránh annotation đặt nhầm NSX/HSD mà reflection vẫn báo đủ. */
class ExpirySwaggerContractTest {

    @Test
    void itemConfigurationAndVersionExposeUsableOpenApiContract() throws Exception {
        Schema<?> request = schema(ItemRequest.class);
        assertThat(property(request, "expiryManaged").getDescription()).contains("Quản lý HSD");
        assertThat(property(request, "expiryCalculationMethod").getEnum()).extracting(Object::toString)
                .containsExactly(ExpiryCalculationMethod.MANUFACTURE_DATE, ExpiryCalculationMethod.TRANSACTION_DATE,
                        ExpiryCalculationMethod.MANUAL);
        for (Class<?> type : List.of(ItemRequest.class, Item.class, ItemExpiryPolicyHistory.class, ItemDTO.class,
                ItemSuggestResponse.class)) {
            assertThat(type.getMethod("getExpiryCalculationMethod").getReturnType()).isEqualTo(String.class);
        }
        assertThat(property(request, "expiryDays").getMinimum()).isEqualByComparingTo("1");

        for (Class<?> type : List.of(ItemDTO.class, ItemSuggestResponse.class)) {
            Schema<?> item = schema(type);
            assertThat(property(item, "expiryCalculationMethod").getType()).isEqualTo("string");
            assertThat(property(item, "expiryCalculationMethod").getEnum()).extracting(Object::toString)
                    .containsExactly(ExpiryCalculationMethod.MANUFACTURE_DATE,
                            ExpiryCalculationMethod.TRANSACTION_DATE, ExpiryCalculationMethod.MANUAL);
            assertThat(property(item, "expiryDays").getDescription()).isNotBlank();
            assertThat(property(item, "expiryPolicyVersion").getReadOnly()).isTrue();
        }
    }

    @Test
    void receiptAndLotSchemasDistinguishManufactureExpiryAndDateInput() {
        for (Class<?> type : List.of(InvTransactionDTO.class, ItemTransactionResponse.class,
                ItemTransactionResponseDTO.class, LotMasterDTO.class)) {
            Schema<?> dto = schema(type);
            assertThat(property(dto, "manufacturedAt").getDescription()).contains("sản xuất");
            assertThat(property(dto, "manufacturedAt").getFormat()).isEqualTo("date-time");
            String expiryField = type == LotMasterDTO.class ? "expiredDate" : "expiredAt";
            assertThat(property(dto, expiryField).getDescription()).containsIgnoringCase("hạn");
            assertThat(property(dto, expiryField).getFormat()).isEqualTo("date-time");
        }
        Schema<?> receipt = schema(InvTransactionDTO.class);
        assertThat(property(receipt, "expiryDate").getFormat()).isEqualTo("date");
        // Swagger dùng Date nội bộ cho example; kiểm tra JSON được công bố cho client.
        assertThat(Json.mapper().valueToTree(property(receipt, "expiryDate")).get("example").asText())
                .isEqualTo("2026-10-31");
        assertThat(property(receipt, "refreshExpiryPolicy").getDescription()).contains("7601");
    }

    private Schema<?> schema(Class<?> type) {
        return ModelConverters.getInstance()
                .resolveAsResolvedSchema(new AnnotatedType(type).resolveAsRef(false)).schema;
    }

    private Schema<?> property(Schema<?> schema, String name) {
        assertThat(schema.getProperties()).containsKey(name);
        return schema.getProperties().get(name);
    }
}
