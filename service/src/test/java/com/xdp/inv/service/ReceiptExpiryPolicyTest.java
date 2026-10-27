package com.xdp.inv.service;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.xdp.lib.exceptions.BusinessException;
import com.xdp.scm_inv.sdk.dto.InvHeaderDTO;
import com.xdp.scm_inv.sdk.dto.InvTransactionDTO;
import com.xdp.scm_inv.sdk.dto.ItemDTO;
import com.xdp.scm_inv.sdk.dto.LotMasterDTO;
import com.xdp.scm_inv.sdk.utils.ApplicationConstants.ExpiryCalculationMethod;
import com.xdp.scm_inv.sdk.utils.ApplicationConstants.ValidationCode;
import com.xdp.scm_inv.sdk.utils.ExpiryDates;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;
import org.junit.jupiter.params.provider.NullSource;
import org.junit.jupiter.params.provider.ValueSource;

import java.math.BigInteger;
import java.time.Instant;
import java.time.LocalDate;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.stream.Stream;

import static org.assertj.core.api.Assertions.*;

class ReceiptExpiryPolicyTest {
    private final Instant now = Instant.parse("2026-10-10T05:00:00Z");

    private ItemDTO item(String method, int days) {
        return ItemDTO.builder().id(10L).code("VT-A").expiryManaged(true)
                .expiryCalculationMethod(method).expiryDays(ExpiryCalculationMethod.MANUAL.equals(method) ? null : days)
                .expiryPolicyVersion(1L).shelfLife(7).build();
    }

    private InvTransactionDTO line() {
        return InvTransactionDTO.builder().itemId(10L).itemCode("VT-A").build();
    }

    @Test
    void nullItemVersionCapturesBaselineAndNormalizationDoesNotStaleDraftOrPending() {
        ItemDTO item = item(ExpiryCalculationMethod.TRANSACTION_DATE, 30);
        item.setExpiryPolicyVersion(null);
        InvTransactionDTO stored = line();
        ReceiptExpiryPolicy.capture(stored, null, item, now);
        assertThat(ReceiptExpiryPolicy.snapshot(stored).get("expiryPolicyVersion")).isEqualTo(1L);
        assertThat(item.getExpiryPolicyVersion()).isNull();
        InvTransactionDTO candidate = line();
        ReceiptExpiryPolicy.capture(candidate, stored, item, now);
        item.setExpiryPolicyVersion(1L);
        ReceiptExpiryPolicy.capture(candidate, stored, item, now);
        ReceiptExpiryPolicy.freeze(candidate);
        item.setExpiryDays(60);
        item.setExpiryPolicyVersion(2L);
        assertThatThrownBy(() -> ReceiptExpiryPolicy.capture(line(), stored, item, now))
                .isInstanceOf(BusinessException.class);
        assertThatCode(() -> ReceiptExpiryPolicy.validateStored(candidate, now)).doesNotThrowAnyException();
        assertThat(candidate.getExpiredAt()).isEqualTo(stored.getExpiredAt());
    }

    @Test
    void nullItemVersionStillChecksActualConfigurationAgainstDraft() {
        InvTransactionDTO stored = line();
        ReceiptExpiryPolicy.capture(stored, null, item(ExpiryCalculationMethod.TRANSACTION_DATE, 30), now);
        ItemDTO changed = item(ExpiryCalculationMethod.TRANSACTION_DATE, 60);
        changed.setExpiryPolicyVersion(null);
        assertThatThrownBy(() -> ReceiptExpiryPolicy.capture(line(), stored, changed, now))
                .isInstanceOf(BusinessException.class);
    }

    @Test
    void formulaUsesCalendarDaysAndEndOfExpiryDayInVietnam() {
        InvTransactionDTO line = line();
        line.setManufacturedAt(Instant.parse("2026-09-30T17:00:00Z"));
        ReceiptExpiryPolicy.capture(line, null, item(ExpiryCalculationMethod.MANUFACTURE_DATE, 30), now);
        assertThat(line.getExpiredAt()).isEqualTo(Instant.parse("2026-10-31T17:00:00Z"));
        assertThat(ExpiryDates.usable(line.getExpiredAt(), Instant.parse("2026-10-31T16:59:59.999Z"))).isTrue();
        assertThat(ExpiryDates.usable(line.getExpiredAt(), line.getExpiredAt())).isFalse();
        assertThat(LotMasterDTO.build(InvHeaderDTO.builder().build(), line, "LOT-A")
                .getExpiredDate())
                .isEqualTo(line.getExpiredAt());
    }

    @Test
    void transactionFormulaUsesPostingDateAndSupportsLeapYear() {
        InvTransactionDTO line = line();
        ReceiptExpiryPolicy.capture(line, null, item(ExpiryCalculationMethod.TRANSACTION_DATE, 60), now);
        assertThat(line.getExpiredAt()).isEqualTo(ExpiryDates.boundary(LocalDate.of(2026, 12, 9)));
        assertThat(ExpiryDates.calculate(Instant.parse("2028-02-28T05:00:00Z"), 1))
                .isEqualTo(ExpiryDates.boundary(LocalDate.of(2028, 2, 29)));
    }

    @Test
    void staleDraftRequiresExplicitRefreshAndPreservesOtherSnapshots() {
        InvTransactionDTO stored = line();
        ReceiptExpiryPolicy.capture(stored, null, item(ExpiryCalculationMethod.TRANSACTION_DATE, 30), now);
        stored.getData().put("serialPolicy", Map.of("required", true));
        ItemDTO newer = item(ExpiryCalculationMethod.TRANSACTION_DATE, 60);
        newer.setExpiryPolicyVersion(2L);
        InvTransactionDTO candidate = line();
        candidate.setExpiredAt(stored.getExpiredAt());
        assertThatThrownBy(() -> ReceiptExpiryPolicy.capture(candidate, stored, newer, now))
                .isInstanceOf(BusinessException.class);
        candidate.setRefreshExpiryPolicy(true);
        ReceiptExpiryPolicy.capture(candidate, stored, newer, now);
        assertThat(candidate.getExpiredAt()).isEqualTo(ExpiryDates.boundary(LocalDate.of(2026, 12, 9)));
        assertThat(candidate.getData()).containsEntry("serialPolicy", Map.of("required", true));
        assertThat(ReceiptExpiryPolicy.snapshot(candidate).get("expiryPolicyVersion")).isEqualTo(2L);
        ReceiptExpiryPolicy.freeze(candidate);
        assertThat(ReceiptExpiryPolicy.snapshot(candidate).get("frozen")).isEqualTo(true);
    }

    @Test
    void headerDateChangeRecalculatesFormulaButManufactureFormulaIsStable() {
        InvTransactionDTO stored = line();
        ReceiptExpiryPolicy.capture(stored, null, item(ExpiryCalculationMethod.TRANSACTION_DATE, 30), now);
        InvTransactionDTO candidate = line();
        candidate.setExpiredAt(stored.getExpiredAt());
        ReceiptExpiryPolicy.capture(candidate, stored, item(ExpiryCalculationMethod.TRANSACTION_DATE, 30),
                now.plusSeconds(86400));
        assertThat(candidate.getExpiredAt()).isEqualTo(stored.getExpiredAt().plusSeconds(86400));
    }

    @Test
    void pendingKeepsPolicyAndLegacyPendingDoesNotReadCurrentConfiguration() {
        InvTransactionDTO pending = line();
        ReceiptExpiryPolicy.capture(pending, null, item(ExpiryCalculationMethod.TRANSACTION_DATE, 30), now);
        ReceiptExpiryPolicy.freeze(pending);
        assertThatCode(() -> ReceiptExpiryPolicy.validateStored(pending, now)).doesNotThrowAnyException();
        assertThatThrownBy(() -> ReceiptExpiryPolicy.validateStored(line(), now)).isInstanceOf(BusinessException.class);
        assertThatThrownBy(() -> ReceiptExpiryPolicy.validateStored(pending, now.plusSeconds(86400)))
                .isInstanceOf(BusinessException.class);
    }

    @Test
    void rejectsMissingDatesManualFormulaOverrideAndOverflow() {
        assertThatThrownBy(
                () -> ReceiptExpiryPolicy.capture(line(), null, item(ExpiryCalculationMethod.MANUAL, 0), now))
                .isInstanceOf(BusinessException.class);
        assertThatThrownBy(() -> ReceiptExpiryPolicy.capture(line(), null,
                item(ExpiryCalculationMethod.MANUFACTURE_DATE, 30), now))
                .isInstanceOf(BusinessException.class);
        InvTransactionDTO override = line();
        override.setExpiredAt(ExpiryDates.boundary(LocalDate.of(2026, 11, 15)));
        assertThatThrownBy(() -> ReceiptExpiryPolicy.capture(override, null,
                item(ExpiryCalculationMethod.TRANSACTION_DATE, 30), now))
                .isInstanceOf(BusinessException.class);
        assertThatThrownBy(() -> ReceiptExpiryPolicy.capture(line(), null,
                item(ExpiryCalculationMethod.TRANSACTION_DATE, Integer.MAX_VALUE), now))
                .isInstanceOf(BusinessException.class);
    }

    @Test
    void clientPolicyIsIgnoredAndManualExpiryTimestampIsPreserved() {
        InvTransactionDTO line = line();
        line.setExpiredAt(ExpiryDates.boundary(LocalDate.of(2026, 10, 31)));
        line.setData(new LinkedHashMap<>(Map.of("expiryPolicy", Map.of("managed", false, "days", 999))));
        ReceiptExpiryPolicy.capture(line, null, item(ExpiryCalculationMethod.MANUAL, 0), now);
        assertThat(line.getExpiredAt()).isEqualTo(ExpiryDates.boundary(LocalDate.of(2026, 10, 31)));
        assertThat(ReceiptExpiryPolicy.snapshot(line).get("expiryManaged")).isEqualTo(true);
    }

    @Test
    void rejectsUnsupportedManualDatesBeforeWritingToPostgres() {
        InvTransactionDTO line = line();
        line.setExpiredAt(Instant.MAX);
        assertThatThrownBy(() -> ReceiptExpiryPolicy.validateDates(line, now, now))
                .isInstanceOf(BusinessException.class);
        line.setExpiredAt(ExpiryDates.boundary(LocalDate.of(294277, 1, 1)));
        assertThatThrownBy(() -> ReceiptExpiryPolicy.validateDates(line, now, now))
                .isInstanceOf(BusinessException.class);
    }

    @Test
    void rejectsExpiredReceiptAndFutureManufactureEvenWhenItemIsUnmanaged() {
        InvTransactionDTO line = line();
        line.setExpiredAt(now);
        assertThatThrownBy(() -> ReceiptExpiryPolicy.validateDates(line, now.minusSeconds(86400), now))
                .isInstanceOf(BusinessException.class);
        line.setExpiredAt(null);
        line.setManufacturedAt(now.plusSeconds(86400));
        assertThatThrownBy(() -> ReceiptExpiryPolicy.validateDates(line, now, now))
                .isInstanceOf(BusinessException.class);
        assertThatCode(() -> ReceiptExpiryPolicy.capture(line(), null,
                ItemDTO.builder().id(10L).expiryManaged(false).expiryPolicyVersion(1L).build(), now))
                .doesNotThrowAnyException();
    }

    @Test
    void missingEffectiveItemConfigurationIsRejectedBeforeSnapshotCapture() {
        ItemDTO legacy = ItemDTO.builder().id(10L).code("VT-A").shelfLife(7).build();
        InvTransactionDTO receipt = line();
        assertThatThrownBy(() -> ReceiptExpiryPolicy.capture(receipt, null, legacy, now))
                .isInstanceOf(BusinessException.class);
        assertThat(ReceiptExpiryPolicy.snapshot(receipt)).isNull();
        assertThat(receipt.getExpiredAt()).isNull();
    }

    @Test
    void migratedLegacyPendingPreservesDatesAndDraftMustUseCurrentItemPolicy() {
        InvTransactionDTO stored = line();
        stored.setData(new LinkedHashMap<>(Map.of(ReceiptExpiryPolicy.KEY, legacySnapshot())));
        assertThatCode(() -> ReceiptExpiryPolicy.validateStored(stored, now)).doesNotThrowAnyException();
        assertThatThrownBy(() -> ReceiptExpiryPolicy.freeze(stored)).isInstanceOf(BusinessException.class);

        InvTransactionDTO candidate = line();
        ReceiptExpiryPolicy.capture(candidate, stored, item(ExpiryCalculationMethod.TRANSACTION_DATE, 30), now);
        assertThat(ReceiptExpiryPolicy.snapshot(candidate).get("kind")).isEqualTo(ReceiptExpiryPolicy.ITEM_POLICY);
        assertThat(candidate.getExpiredAt()).isEqualTo(ExpiryDates.boundary(LocalDate.of(2026, 11, 9)));
        assertThat(stored.getExpiredAt()).isNull();
        assertThat(ReceiptExpiryPolicy.snapshot(stored).get("kind")).isEqualTo(ReceiptExpiryPolicy.LEGACY_PRESERVED);
    }

    @Test
    void replacingDraftItemCapturesNewServerPolicyAndPreservesOtherSnapshots() {
        InvTransactionDTO stored = line();
        ReceiptExpiryPolicy.capture(stored, null, item(ExpiryCalculationMethod.TRANSACTION_DATE, 30), now);
        stored.getData().put("serialPolicy", Map.of("required", false));
        ItemDTO replacement = ItemDTO.builder().id(20L).expiryManaged(false).expiryPolicyVersion(1L).build();
        InvTransactionDTO candidate = InvTransactionDTO.builder().itemId(20L).build();
        ReceiptExpiryPolicy.capture(candidate, stored, replacement, now);
        assertThat(ReceiptExpiryPolicy.snapshot(candidate).get("itemId")).isEqualTo(20L);
        assertThat(candidate.getData()).containsEntry("serialPolicy", Map.of("required", false));
        assertThat(ReceiptExpiryPolicy.snapshot(stored).get("itemId")).isEqualTo(10L);
    }

    @ParameterizedTest
    @ValueSource(strings = { "migrationId", "managed", "schemaVersion", "frozen", "itemId",
            "expiryManaged", "expiryCalculationMethod", "expiryDays", "expiryPolicyVersion" })
    void malformedLegacyMarkerCannotBypassStoredPolicyValidation(String field) {
        Map<String, Object> policy = new LinkedHashMap<>(legacySnapshot());
        policy.put(field, switch (field) {
            case "migrationId" -> "CLIENT";
            case "managed", "frozen" -> false;
            case "schemaVersion" -> 1;
            default -> 20L;
        });
        InvTransactionDTO pending = line();
        pending.setData(new LinkedHashMap<>(Map.of(ReceiptExpiryPolicy.KEY, policy)));
        assertThatThrownBy(() -> ReceiptExpiryPolicy.validateStored(pending, now)).isInstanceOf(BusinessException.class);
    }

    @ParameterizedTest
    @MethodSource("invalidSnapshotFields")
    void malformedSnapshotCannotBypassDisabledOrLegacyRules(String key, Object value) {
        InvTransactionDTO pending = line();
        ReceiptExpiryPolicy.capture(pending, null,
                ItemDTO.builder().id(10L).expiryManaged(false).expiryPolicyVersion(1L).build(), now);
        ReceiptExpiryPolicy.freeze(pending);
        Map<String, Object> policy = new LinkedHashMap<>();
        ReceiptExpiryPolicy.snapshot(pending).forEach((field, content) -> policy.put(field.toString(), content));
        policy.put(key, value);
        pending.getData().put(ReceiptExpiryPolicy.KEY, policy);
        assertThatThrownBy(() -> ReceiptExpiryPolicy.validateStored(pending, now))
                .isInstanceOf(BusinessException.class);
    }

    private static Stream<Arguments> invalidSnapshotFields() {
        return Stream.of(
                Arguments.of("expiryManaged", null),
                Arguments.of("expiryManaged", "false"),
                Arguments.of("frozen", false),
                Arguments.of("expiryPolicyVersion", null),
                Arguments.of("expiryPolicyVersion", 1.5),
                Arguments.of("expiryPolicyVersion", new BigInteger("9223372036854775808")),
                Arguments.of("schemaVersion", 4),
                Arguments.of("itemId", 20L),
                Arguments.of("timezone", "UTC"),
                Arguments.of("kind", "LEGACY_PRESERVED"),
                Arguments.of("expiryCalculationMethod", "MANUAL"),
                Arguments.of("transactionDate", "not-a-date"));
    }

    private Map<String, Object> legacySnapshot() {
        return Map.of("schemaVersion", 2, "kind", ReceiptExpiryPolicy.LEGACY_PRESERVED,
                "itemId", 10L, "frozen", true, "timezone", "Asia/Ho_Chi_Minh",
                "migrationId", ReceiptExpiryPolicy.CUTOVER_MIGRATION_ID);
    }

    @Test
    void schemaOneSnapshotStillValidatesWithoutRewritingItsHistory() {
        InvTransactionDTO pending = line();
        ReceiptExpiryPolicy.capture(pending, null, item(ExpiryCalculationMethod.TRANSACTION_DATE, 30), now);
        ReceiptExpiryPolicy.freeze(pending);
        Map<String, Object> policy = new LinkedHashMap<>();
        ReceiptExpiryPolicy.snapshot(pending).forEach((field, content) -> policy.put(field.toString(), content));
        policy.put("schemaVersion", 1);
        policy.remove("kind");
        policy.put("managed", policy.remove("expiryManaged"));
        policy.put("method", policy.remove("expiryCalculationMethod"));
        policy.put("days", policy.remove("expiryDays"));
        policy.put("policyVersion", policy.remove("expiryPolicyVersion"));
        pending.getData().put(ReceiptExpiryPolicy.KEY, policy);
        assertThatCode(() -> ReceiptExpiryPolicy.validateStored(pending, now)).doesNotThrowAnyException();
        assertThat(policy.get("schemaVersion")).isEqualTo(1);
    }

    @ParameterizedTest
    @NullSource
    @ValueSource(strings = { "", "   ", "OTHER", "0", "manufacture_date" })
    void invalidManagedItemMethodCannotFallThroughToTransactionFormula(String method) {
        InvTransactionDTO line = line();

        assertThatThrownBy(() -> ReceiptExpiryPolicy.capture(line, null, item(method, 30), now))
                .isInstanceOfSatisfying(BusinessException.class, failure -> assertThat(failure.getCode())
                        .isEqualTo(ValidationCode.lot_master_expiry_policy_invalid.getCode()));
        assertThat(line.getExpiredAt()).isNull();
        assertThat(ReceiptExpiryPolicy.snapshot(line)).isNull();
    }

    @ParameterizedTest
    @MethodSource("invalidStoredMethods")
    void pendingRejectsUnknownOrNonStringSnapshotMethod(Object method) {
        InvTransactionDTO line = line();
        ReceiptExpiryPolicy.capture(line, null, item(ExpiryCalculationMethod.TRANSACTION_DATE, 30), now);
        ReceiptExpiryPolicy.freeze(line);
        // Mô phỏng snapshot sai dữ liệu; PENDING không được chuẩn hóa/tính lại bằng cấu hình mới.
        Map<String, Object> policy = new LinkedHashMap<>();
        ReceiptExpiryPolicy.snapshot(line).forEach((key, value) -> policy.put(key.toString(), value));
        policy.put("expiryCalculationMethod", method);
        line.getData().put(ReceiptExpiryPolicy.KEY, policy);

        assertThatThrownBy(() -> ReceiptExpiryPolicy.validateStored(line, now))
                .isInstanceOfSatisfying(BusinessException.class, failure -> assertThat(failure.getCode())
                        .isEqualTo(ValidationCode.lot_master_expiry_snapshot_invalid.getCode()));
    }

    private static Stream<Object> invalidStoredMethods() {
        return Stream.of(null, 0, true, "OTHER", "", "manufacture_date", List.of("MANUAL"),
                Map.of("method", "MANUAL"));
    }

    @ParameterizedTest
    @ValueSource(strings = { ExpiryCalculationMethod.MANUFACTURE_DATE, ExpiryCalculationMethod.TRANSACTION_DATE,
            ExpiryCalculationMethod.MANUAL })
    void stringMethodSurvivesDtoAndFrozenSnapshotJsonRoundTrip(String method) throws Exception {
        ObjectMapper mapper = new ObjectMapper();
        // Chuỗi từ JSON không dựa vào tham chiếu hằng; các nhánh nghiệp vụ phải so sánh bằng giá trị.
        ItemDTO item = mapper.readValue("{\"expiryCalculationMethod\":\"" + method + "\"}", ItemDTO.class);
        item.setId(10L);
        item.setExpiryManaged(true);
        item.setExpiryDays(ExpiryCalculationMethod.isFormula(method) ? 30 : null);
        item.setExpiryPolicyVersion(1L);
        InvTransactionDTO line = line();
        line.setManufacturedAt(Instant.parse("2026-09-30T17:00:00Z"));
        if (ExpiryCalculationMethod.MANUAL.equals(method)) {
            line.setExpiredAt(ExpiryDates.boundary(LocalDate.of(2026, 10, 31)));
        }
        ReceiptExpiryPolicy.capture(line, null, item, now);
        ReceiptExpiryPolicy.freeze(line);
        line.setData(mapper.readValue(mapper.writeValueAsString(line.getData()), new TypeReference<>() { }));

        LocalDate expectedDate = ExpiryCalculationMethod.TRANSACTION_DATE.equals(method)
                ? LocalDate.of(2026, 11, 9) : LocalDate.of(2026, 10, 31);
        assertThat(line.getExpiredAt()).isEqualTo(ExpiryDates.boundary(expectedDate));
        assertThat(ReceiptExpiryPolicy.snapshot(line).get("expiryCalculationMethod")).isEqualTo(method).isInstanceOf(String.class);
        assertThatCode(() -> ReceiptExpiryPolicy.validateStored(line, now)).doesNotThrowAnyException();
    }
}
