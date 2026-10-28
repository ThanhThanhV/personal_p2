package com.xdp.inv.service;

import com.xdp.lib.exceptions.BusinessException;
import com.xdp.scm_inv.sdk.dto.InvTransactionDTO;
import com.xdp.scm_inv.sdk.dto.ItemDTO;
import com.xdp.scm_inv.sdk.utils.ApplicationConstants.ExpiryCalculationMethod;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.NullSource;
import org.junit.jupiter.params.provider.ValueSource;

import java.time.Instant;
import java.util.HashMap;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class LegacyReceiptPolicyTest {

    private static final Instant TIME = Instant.parse("2026-10-27T03:00:00Z");

    @ParameterizedTest
    @NullSource
    @ValueSource(booleans = {false, true})
    void preservesActualDatesAndAllOtherDataWithoutInventingHistoricalPolicy(Boolean managed) {
        ItemDTO item = item(managed);
        item.setExpiryCalculationMethod(ExpiryCalculationMethod.TRANSACTION_DATE);
        item.setExpiryDays(90);
        InvTransactionDTO line = line();
        line.setManufacturedAt(TIME.minusSeconds(86400));
        line.setExpiredAt(TIME.plusSeconds(86400));
        Map<String, Object> data = Map.of("serialPolicy", Map.of("required", false), "customKey", "unchanged");
        line.setData(data);

        assertThatCode(() -> ReceiptExpiryPolicy.validateStoredForApproval(line, TIME, item))
                .doesNotThrowAnyException();
        ReceiptExpiryPolicy.validateDates(line, TIME, TIME);

        assertThat(line.getManufacturedAt()).isEqualTo(TIME.minusSeconds(86400));
        assertThat(line.getExpiredAt()).isEqualTo(TIME.plusSeconds(86400));
        assertThat(line.getData()).isSameAs(data);
        assertThat(ReceiptExpiryPolicy.snapshot(line)).isNull();
        assertThat(item.getExpiryManaged()).isEqualTo(managed);
        assertThat(item.getExpiryDays()).isEqualTo(90);
    }

    @ParameterizedTest
    @CsvSource({"NULL_VALUE,false", "TEXT,false", "EMPTY,false", "UNFROZEN,false", "WRONG_ITEM,false",
            "NULL_VALUE,true", "TEXT,true", "EMPTY,true", "UNFROZEN,true", "WRONG_ITEM,true"})
    void neverConvertsAnExistingInvalidPolicyIntoLegacyData(String invalidShape, boolean currentlyManaged) {
        InvTransactionDTO line = line();
        ItemDTO item = item(false);
        ReceiptExpiryPolicy.capture(line, null, item, TIME);
        ReceiptExpiryPolicy.freeze(line);
        Object invalid = switch (invalidShape) {
            case "NULL_VALUE" -> null;
            case "TEXT" -> "invalid";
            case "EMPTY" -> Map.of();
            case "UNFROZEN", "WRONG_ITEM" -> {
                Map<String, Object> policy = new HashMap<>();
                ReceiptExpiryPolicy.snapshot(line).forEach((key, value) -> policy.put(key.toString(), value));
                policy.put("UNFROZEN".equals(invalidShape) ? "frozen" : "itemId",
                        "UNFROZEN".equals(invalidShape) ? false : 99L);
                yield policy;
            }
            default -> throw new IllegalArgumentException(invalidShape);
        };
        line.getData().put(ReceiptExpiryPolicy.KEY, invalid);

        assertThatThrownBy(() -> ReceiptExpiryPolicy.validateStoredForApproval(line, TIME, item(currentlyManaged)))
                .isInstanceOfSatisfying(BusinessException.class,
                        failure -> assertThat(failure.getCode()).isEqualTo("7608"));
        assertThat(line.getData().get(ReceiptExpiryPolicy.KEY)).isSameAs(invalid);
    }

    @Test
    void currentItemTurningExpiryOffDoesNotOverrideTheFrozenManagedPolicy() {
        InvTransactionDTO line = line();
        ItemDTO managed = item(true);
        managed.setExpiryCalculationMethod(ExpiryCalculationMethod.MANUAL);
        line.setExpiredAt(TIME.plusSeconds(86400));
        ReceiptExpiryPolicy.capture(line, null, managed, TIME);
        ReceiptExpiryPolicy.freeze(line);
        Map<?, ?> original = ReceiptExpiryPolicy.snapshot(line);
        line.setExpiredAt(null);

        assertThatThrownBy(() -> ReceiptExpiryPolicy.validateStoredForApproval(line, TIME, item(false)))
                .isInstanceOfSatisfying(BusinessException.class,
                        failure -> assertThat(failure.getCode()).isEqualTo("7602"));
        assertThat(ReceiptExpiryPolicy.snapshot(line)).isSameAs(original);
        line.setExpiredAt(TIME.plusSeconds(86400));
        assertThatCode(() -> ReceiptExpiryPolicy.validateStoredForApproval(line, TIME, item(false)))
                .doesNotThrowAnyException();
        assertThat(ReceiptExpiryPolicy.snapshot(line)).isSameAs(original);
    }

    @ParameterizedTest
    @ValueSource(strings = {"INACTIVE", "WRONG_ITEM", "NO_TRUSTED_ITEM"})
    void missingPolicyStillFailsWhenThereIsNoEligibleServerItem(String reason) {
        InvTransactionDTO line = line();
        ItemDTO item = item(false);
        if ("INACTIVE".equals(reason)) {
            item.setStatus(0);
        } else if ("WRONG_ITEM".equals(reason)) {
            item.setId(99L);
        }
        ItemDTO trusted = "NO_TRUSTED_ITEM".equals(reason) ? null : item;

        assertThatThrownBy(() -> ReceiptExpiryPolicy.validateStoredForApproval(line, TIME, trusted))
                .isInstanceOfSatisfying(BusinessException.class,
                        failure -> assertThat(failure.getCode()).isEqualTo("7607"));
        assertThat(line.getData()).isNull();
    }

    @Test
    void currentManagedItemDoesNotAddRequirementsToAnUnmanagedFrozenSnapshot() {
        InvTransactionDTO line = line();
        ReceiptExpiryPolicy.capture(line, null, item(false), TIME);
        ReceiptExpiryPolicy.freeze(line);
        Map<?, ?> original = ReceiptExpiryPolicy.snapshot(line);
        ItemDTO current = item(true);
        current.setExpiryCalculationMethod(ExpiryCalculationMethod.MANUFACTURE_DATE);
        current.setExpiryDays(30);
        current.setExpiryPolicyVersion(2L);

        assertThatCode(() -> ReceiptExpiryPolicy.validateStoredForApproval(line, TIME, current))
                .doesNotThrowAnyException();
        assertThat(ReceiptExpiryPolicy.snapshot(line)).isSameAs(original);
        assertThat(line.getExpiredAt()).isNull();
        assertThat(line.getManufacturedAt()).isNull();
    }

    @ParameterizedTest
    @ValueSource(strings = {"EXPIRED", "FUTURE_MANUFACTURE", "EXPIRY_BEFORE_MANUFACTURE"})
    void approvalCompatibilityDoesNotExemptInvalidDates(String reason) {
        InvTransactionDTO line = line();
        switch (reason) {
            case "EXPIRED" -> line.setExpiredAt(TIME);
            case "FUTURE_MANUFACTURE" -> line.setManufacturedAt(TIME.plusSeconds(86400));
            case "EXPIRY_BEFORE_MANUFACTURE" -> {
                line.setManufacturedAt(TIME.minusSeconds(86400));
                line.setExpiredAt(TIME.minusSeconds(86401));
            }
            default -> throw new IllegalArgumentException(reason);
        }
        ReceiptExpiryPolicy.validateStoredForApproval(line, TIME, item(null));
        assertThatThrownBy(() -> ReceiptExpiryPolicy.validateDates(line, TIME, TIME))
                .isInstanceOf(BusinessException.class);
    }

    private static ItemDTO item(Boolean managed) {
        return ItemDTO.builder().id(10L).code("STEEL-A").status(1).expiryManaged(managed).build();
    }

    private static InvTransactionDTO line() {
        return InvTransactionDTO.builder().itemId(10L).itemCode("STEEL-A").data(null).build();
    }
}
