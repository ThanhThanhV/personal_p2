package com.xdp.inv.controller;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.xdp.inv.config.JsonObjectConfig;
import com.xdp.inv.dto.request.InvRequest;
import com.xdp.inv.handler.import_data.dto.ImportRequest;
import com.xdp.inv.service.ReceiptExpiryPolicy;
import com.xdp.lib.exceptions.BusinessException;
import com.xdp.scm_inv.sdk.dto.InvHeaderDTO;
import com.xdp.scm_inv.sdk.dto.InvTransactionDTO;
import com.xdp.scm_inv.sdk.dto.ItemDTO;
import com.xdp.scm_inv.sdk.utils.ApplicationConstants.ExpiryCalculationMethod;
import com.xdp.scm_inv.sdk.utils.ApplicationConstants.ValidationCode;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;

import java.time.Instant;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class ReceiptDateContractTest {

    private static final Instant TRANSACTION_TIME = Instant.parse("2026-10-10T03:00:00Z");
    private static final Instant MANUFACTURE_TIME = Instant.parse("2026-09-30T17:00:00Z");
    private static final Instant EXPIRY_TIME = Instant.parse("2026-10-31T17:00:00Z");

    private final ObjectMapper objectMapper = new JsonObjectConfig().objectMapper();
    private final ItemDTO item = ItemDTO.builder().id(10L).code("VT-A")
            .expiryManaged(true).expiryCalculationMethod(ExpiryCalculationMethod.MANUAL)
            .expiryPolicyVersion(1L).build();

    @ParameterizedTest
    @EnumSource(Payload.class)
    void createUpdateAndImportKeepTimestampInstantsAndOtherMetadata(Payload payload) throws Exception {
        InvTransactionDTO line = decode(payload, "\"expiredAt\":\"2026-11-01T00:00:00+07:00\"");

        ReceiptExpiryPolicy.capture(line, null, item, TRANSACTION_TIME);
        ReceiptExpiryPolicy.validateDates(line, TRANSACTION_TIME, TRANSACTION_TIME);

        assertThat(line.getManufacturedAt()).isEqualTo(MANUFACTURE_TIME);
        assertThat(line.getExpiredAt()).isEqualTo(EXPIRY_TIME);
        assertThat(line.getData()).containsEntry("custom", "keep");
        assertThat(line.getData().get("serialPolicy")).isEqualTo(Map.of("tracked", true));
        assertThat(ReceiptExpiryPolicy.snapshot(line).get("expiryManaged")).isEqualTo(true);
        assertThat(objectMapper.valueToTree(line).has("expiryDate")).isFalse();
    }

    @ParameterizedTest
    @EnumSource(Payload.class)
    void obsoleteDateFieldCannotOverrideExpiredAt(Payload payload) throws Exception {
        InvTransactionDTO line = decode(payload, """
                "expiredAt":"2026-11-01T00:00:00+07:00", "expiryDate":"2026-12-31"
                """);

        ReceiptExpiryPolicy.capture(line, null, item, TRANSACTION_TIME);

        assertThat(line.getExpiredAt()).isEqualTo(EXPIRY_TIME);
    }

    @ParameterizedTest
    @EnumSource(Payload.class)
    void obsoleteDateFieldDoesNotSatisfyRequiredExpiredAt(Payload payload) throws Exception {
        InvTransactionDTO line = decode(payload, "\"expiryDate\":\"2026-10-31\"");

        assertThatThrownBy(() -> ReceiptExpiryPolicy.capture(line, null, item, TRANSACTION_TIME))
                .isInstanceOfSatisfying(BusinessException.class, failure -> assertThat(failure.getCode())
                        .isEqualTo(ValidationCode.lot_master_expiry_required.getCode()));
    }

    private InvTransactionDTO decode(Payload payload, String expiryFields) throws Exception {
        String line = """
                {"itemId":10,"itemCode":"VT-A","manufacturedAt":"2026-10-01T00:00:00+07:00",
                 "data":{"custom":"keep","serialPolicy":{"tracked":true}},%s}
                """.formatted(expiryFields);
        // Ba request thực tế cùng dùng InvTransactionDTO; kiểm tra cả đường bọc JSON của từng API.
        return switch (payload) {
            case HEADER -> objectMapper.readValue("{\"transactions\":[" + line + "]}", InvHeaderDTO.class)
                    .getTransactions().getFirst();
            case CREATE_UPDATE -> objectMapper.readValue("{\"header\":{},\"item\":{\"transactions\":["
                    + line + "]}}", InvRequest.class).getItem().getTransactions().getFirst();
            case IMPORT -> objectMapper.readValue("{\"type\":\"GR\",\"headers\":[{\"transactions\":["
                    + line + "]}]}", ImportRequest.class).getHeaders().getFirst().getTransactions().getFirst();
        };
    }

    private enum Payload {
        HEADER, CREATE_UPDATE, IMPORT
    }
}
