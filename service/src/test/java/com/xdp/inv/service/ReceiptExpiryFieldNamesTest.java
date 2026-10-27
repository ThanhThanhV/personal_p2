package com.xdp.inv.service;

import com.xdp.lib.exceptions.BusinessException;
import com.xdp.scm_inv.sdk.dto.InvTransactionDTO;
import com.xdp.scm_inv.sdk.dto.ItemDTO;
import com.xdp.scm_inv.sdk.utils.ExpiryDates;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;

import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class ReceiptExpiryFieldNamesTest {

    private final Instant date = Instant.parse("2026-10-10T05:00:00Z");

    @Test
    void newSnapshotUsesItemFieldNamesAndPreservesOtherMetadata() {
        InvTransactionDTO line = InvTransactionDTO.builder().itemId(10L)
                .data(Map.of("custom", "keep", "serialPolicy", Map.of("required", true))).build();

        ReceiptExpiryPolicy.capture(line, null, item(), date);
        ReceiptExpiryPolicy.freeze(line);

        Map<?, ?> policy = ReceiptExpiryPolicy.snapshot(line);
        assertThat(policy.get("schemaVersion")).isEqualTo(3);
        assertThat(policy.get("expiryManaged")).isEqualTo(true);
        assertThat(policy.get("expiryCalculationMethod")).isEqualTo("TRANSACTION_DATE");
        assertThat(policy.get("expiryDays")).isEqualTo(30);
        assertThat(policy.get("expiryPolicyVersion")).isEqualTo(1L);
        assertThat(policy.containsKey("managed") || policy.containsKey("method")
                || policy.containsKey("days") || policy.containsKey("policyVersion")).isFalse();
        assertThat(line.getData()).containsEntry("custom", "keep")
                .containsEntry("serialPolicy", Map.of("required", true));
        assertThatCode(() -> ReceiptExpiryPolicy.validateStored(line, date)).doesNotThrowAnyException();
    }

    @ParameterizedTest
    @CsvSource({"1,MANUFACTURE_DATE", "1,TRANSACTION_DATE", "1,MANUAL",
            "2,MANUFACTURE_DATE", "2,TRANSACTION_DATE", "2,MANUAL"})
    void legacyFrozenSnapshotsRemainValidAndUnchanged(int schema, String method) {
        InvTransactionDTO pending = legacy(schema, method, true);
        Map<String, Object> original = new LinkedHashMap<>(pending.getData());

        assertThatCode(() -> ReceiptExpiryPolicy.validateStored(pending, date)).doesNotThrowAnyException();

        assertThat(pending.getData()).isEqualTo(original);
        assertThat(ReceiptExpiryPolicy.snapshot(pending).get("schemaVersion")).isEqualTo(schema);
        assertThat(ReceiptExpiryPolicy.snapshot(pending).get("policyVersion")).isEqualTo(1L);
        assertThat(ReceiptExpiryPolicy.snapshot(pending).containsKey("expiryPolicyVersion")).isFalse();
    }

    @ParameterizedTest
    @ValueSource(ints = {1, 2})
    void savingLegacyDraftUsesNewNamesWithoutChangingPolicyOrRequiringRefresh(int schema) {
        InvTransactionDTO stored = legacy(schema, "TRANSACTION_DATE", false);
        InvTransactionDTO updated = InvTransactionDTO.builder().itemId(10L).expiredAt(stored.getExpiredAt()).build();

        ReceiptExpiryPolicy.capture(updated, stored, item(), date);

        assertThat(ReceiptExpiryPolicy.snapshot(updated).get("schemaVersion")).isEqualTo(3);
        assertThat(ReceiptExpiryPolicy.snapshot(updated).get("expiryPolicyVersion")).isEqualTo(1L);
        assertThat(updated.getExpiredAt()).isEqualTo(stored.getExpiredAt());
        assertThat(updated.getData()).containsEntry("custom", "keep");
        assertThat(ReceiptExpiryPolicy.snapshot(stored).get("schemaVersion")).isEqualTo(schema);
    }

    @ParameterizedTest
    @ValueSource(strings = {"managed", "method", "days", "policyVersion"})
    void newSnapshotRejectsLegacyAliasesInsteadOfChoosingOneValue(String alias) {
        InvTransactionDTO line = InvTransactionDTO.builder().itemId(10L).build();
        ReceiptExpiryPolicy.capture(line, null, item(), date);
        ReceiptExpiryPolicy.freeze(line);
        Map<String, Object> policy = new LinkedHashMap<>();
        ReceiptExpiryPolicy.snapshot(line).forEach((key, value) -> policy.put(key.toString(), value));
        policy.put(alias, switch (alias) {
            case "managed" -> true;
            case "method" -> "TRANSACTION_DATE";
            case "days" -> 30;
            default -> 1L;
        });
        line.getData().put(ReceiptExpiryPolicy.KEY, policy);

        assertThatThrownBy(() -> ReceiptExpiryPolicy.validateStored(line, date))
                .isInstanceOf(BusinessException.class);
    }

    @ParameterizedTest
    @ValueSource(strings = {"expiryManaged", "expiryCalculationMethod", "expiryDays", "expiryPolicyVersion"})
    void legacySnapshotRejectsNewAliasesInsteadOfAcceptingAmbiguousConfiguration(String alias) {
        InvTransactionDTO line = legacy(2, "TRANSACTION_DATE", true);
        Map<String, Object> policy = new LinkedHashMap<>();
        ReceiptExpiryPolicy.snapshot(line).forEach((key, value) -> policy.put(key.toString(), value));
        policy.put(alias, null);
        line.getData().put(ReceiptExpiryPolicy.KEY, policy);

        assertThatThrownBy(() -> ReceiptExpiryPolicy.validateStored(line, date))
                .isInstanceOf(BusinessException.class);
    }

    private InvTransactionDTO legacy(int schema, String method, boolean frozen) {
        Map<String, Object> policy = new LinkedHashMap<>();
        policy.put("schemaVersion", schema);
        if (schema == 2) {
            policy.put("kind", "ITEM_POLICY");
        }
        policy.put("itemId", 10L);
        policy.put("policyVersion", 1L);
        policy.put("managed", true);
        policy.put("method", method);
        policy.put("days", "MANUAL".equals(method) ? null : 30);
        policy.put("timezone", "Asia/Ho_Chi_Minh");
        policy.put("transactionDate", date.toString());
        policy.put("frozen", frozen);
        return InvTransactionDTO.builder().itemId(10L).itemCode("ITEM")
                .manufacturedAt(date).expiredAt(ExpiryDates.calculate(date, 30))
                .data(new LinkedHashMap<>(Map.of("custom", "keep", ReceiptExpiryPolicy.KEY, policy))).build();
    }

    private ItemDTO item() {
        return ItemDTO.builder().id(10L).code("ITEM").expiryManaged(true)
                .expiryCalculationMethod("TRANSACTION_DATE").expiryDays(30).expiryPolicyVersion(1L).build();
    }
}
