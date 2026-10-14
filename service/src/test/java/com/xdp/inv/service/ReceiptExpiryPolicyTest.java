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
import org.junit.jupiter.params.provider.MethodSource;
import org.junit.jupiter.params.provider.NullSource;
import org.junit.jupiter.params.provider.ValueSource;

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
                .expiryCalculationMethod(method).expiryDays(days).expiryPolicyVersion(1L).shelfLife(7).build();
    }

    private InvTransactionDTO line() {
        return InvTransactionDTO.builder().itemId(10L).itemCode("VT-A").build();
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
        assertThat(ReceiptExpiryPolicy.snapshot(candidate).get("policyVersion")).isEqualTo(2L);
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
        assertThatCode(() -> ReceiptExpiryPolicy.validateStored(line(), now)).doesNotThrowAnyException();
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
        override.setExpiryDate(LocalDate.of(2026, 11, 15));
        assertThatThrownBy(() -> ReceiptExpiryPolicy.capture(override, null,
                item(ExpiryCalculationMethod.TRANSACTION_DATE, 30), now))
                .isInstanceOf(BusinessException.class);
        assertThatThrownBy(() -> ReceiptExpiryPolicy.capture(line(), null,
                item(ExpiryCalculationMethod.TRANSACTION_DATE, Integer.MAX_VALUE), now))
                .isInstanceOf(BusinessException.class);
    }

    @Test
    void clientPolicyIsIgnoredAndManualDateIsConvertedToExclusiveBoundary() {
        InvTransactionDTO line = line();
        line.setExpiryDate(LocalDate.of(2026, 10, 31));
        line.setData(new LinkedHashMap<>(Map.of("expiryPolicy", Map.of("managed", false, "days", 999))));
        ReceiptExpiryPolicy.capture(line, null, item(ExpiryCalculationMethod.MANUAL, 0), now);
        assertThat(line.getExpiredAt()).isEqualTo(ExpiryDates.boundary(LocalDate.of(2026, 10, 31)));
        assertThat(ReceiptExpiryPolicy.snapshot(line).get("managed")).isEqualTo(true);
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
                ItemDTO.builder().id(10L).expiryManaged(false).build(), now))
                .doesNotThrowAnyException();
    }

    @Test
    void legacyItemWithoutExpiryConfigurationDoesNotRequireDatesOrInventPolicyVersion() {
        ItemDTO legacy = ItemDTO.builder().id(10L).code("VT-A").shelfLife(7).build();
        InvTransactionDTO receipt = line();

        ReceiptExpiryPolicy.capture(receipt, null, legacy, now);
        ReceiptExpiryPolicy.validateDates(receipt, now, now);
        ReceiptExpiryPolicy.freeze(receipt);
        ReceiptExpiryPolicy.validateStored(receipt, now);

        Map<?, ?> policy = ReceiptExpiryPolicy.snapshot(receipt);
        assertThat(policy.get("managed")).isEqualTo(false);
        assertThat(policy.get("method")).isNull();
        assertThat(policy.get("days")).isNull();
        assertThat(policy.get("policyVersion")).isNull();
        assertThat(receipt.getManufacturedAt()).isNull();
        assertThat(receipt.getExpiredAt()).isNull();
    }

    @ParameterizedTest
    @ValueSource(booleans = { false, true })
    void restoringBaselineVersionWithoutConfigurationChangeDoesNotMakeDraftStale(boolean managed) {
        ItemDTO legacy = managed ? item(ExpiryCalculationMethod.TRANSACTION_DATE, 30)
                : ItemDTO.builder().id(10L).code("VT-A").build();
        legacy.setExpiryPolicyVersion(null);
        InvTransactionDTO stored = line();
        ReceiptExpiryPolicy.capture(stored, null, legacy, now);
        legacy.setExpiryPolicyVersion(1L);
        InvTransactionDTO candidate = line();
        candidate.setExpiredAt(stored.getExpiredAt());

        ReceiptExpiryPolicy.capture(candidate, stored, legacy, now);

        assertThat(ReceiptExpiryPolicy.snapshot(candidate).get("policyVersion")).isEqualTo(1L);
        assertThat(candidate.getExpiredAt()).isEqualTo(stored.getExpiredAt());
    }

    @ParameterizedTest
    @ValueSource(booleans = { false, true })
    void missingVersionsCannotHideChangedConfiguration(boolean baselineRestored) {
        ItemDTO legacy = item(ExpiryCalculationMethod.TRANSACTION_DATE, 30);
        legacy.setExpiryPolicyVersion(null);
        InvTransactionDTO stored = line();
        ReceiptExpiryPolicy.capture(stored, null, legacy, now);
        legacy.setExpiryDays(60);
        if (baselineRestored) {
            legacy.setExpiryPolicyVersion(1L);
        }
        InvTransactionDTO candidate = line();
        candidate.setExpiredAt(stored.getExpiredAt());

        assertThatThrownBy(() -> ReceiptExpiryPolicy.capture(candidate, stored, legacy, now))
                .isInstanceOfSatisfying(BusinessException.class, failure -> assertThat(failure.getCode())
                        .isEqualTo(ValidationCode.lot_master_expiry_policy_stale.getCode()));
        assertThat(candidate.getExpiredAt()).isEqualTo(stored.getExpiredAt());
        candidate.setRefreshExpiryPolicy(true);
        ReceiptExpiryPolicy.capture(candidate, stored, legacy, now);
        assertThat(candidate.getExpiredAt()).isEqualTo(ExpiryDates.boundary(LocalDate.of(2026, 12, 9)));
    }

    @Test
    void unknownVersionCannotBeSilentlyUpgradedToLaterHistoryVersion() {
        ItemDTO legacy = ItemDTO.builder().id(10L).code("VT-A").build();
        InvTransactionDTO stored = line();
        ReceiptExpiryPolicy.capture(stored, null, legacy, now);
        legacy.setExpiryPolicyVersion(2L);

        assertThatThrownBy(() -> ReceiptExpiryPolicy.capture(line(), stored, legacy, now))
                .isInstanceOfSatisfying(BusinessException.class, failure -> assertThat(failure.getCode())
                        .isEqualTo(ValidationCode.lot_master_expiry_policy_stale.getCode()));
    }

    @Test
    void enablingExpiryWithMissingVersionsRequiresExplicitDraftRefresh() {
        ItemDTO legacy = ItemDTO.builder().id(10L).code("VT-A").build();
        InvTransactionDTO stored = line();
        ReceiptExpiryPolicy.capture(stored, null, legacy, now);
        legacy.setExpiryManaged(true);
        legacy.setExpiryCalculationMethod(ExpiryCalculationMethod.TRANSACTION_DATE);
        legacy.setExpiryDays(30);

        assertThatThrownBy(() -> ReceiptExpiryPolicy.capture(line(), stored, legacy, now))
                .isInstanceOfSatisfying(BusinessException.class, failure -> assertThat(failure.getCode())
                        .isEqualTo(ValidationCode.lot_master_expiry_policy_stale.getCode()));
        // PENDING vẫn dùng bản đã chụp lúc chưa quản lý, kể cả thiếu số phiên bản.
        ReceiptExpiryPolicy.freeze(stored);
        assertThatCode(() -> ReceiptExpiryPolicy.validateStored(stored, now)).doesNotThrowAnyException();
        assertThat(stored.getExpiredAt()).isNull();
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
        policy.put("method", method);
        line.getData().put(ReceiptExpiryPolicy.KEY, policy);

        assertThatThrownBy(() -> ReceiptExpiryPolicy.validateStored(line, now))
                .isInstanceOfSatisfying(BusinessException.class, failure -> assertThat(failure.getCode())
                        .isEqualTo(ValidationCode.lot_master_expiry_dates_invalid.getCode()));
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
            line.setExpiryDate(LocalDate.of(2026, 10, 31));
        }
        ReceiptExpiryPolicy.capture(line, null, item, now);
        ReceiptExpiryPolicy.freeze(line);
        line.setData(mapper.readValue(mapper.writeValueAsString(line.getData()), new TypeReference<>() { }));

        LocalDate expectedDate = ExpiryCalculationMethod.TRANSACTION_DATE.equals(method)
                ? LocalDate.of(2026, 11, 9) : LocalDate.of(2026, 10, 31);
        assertThat(line.getExpiredAt()).isEqualTo(ExpiryDates.boundary(expectedDate));
        assertThat(ReceiptExpiryPolicy.snapshot(line).get("method")).isEqualTo(method).isInstanceOf(String.class);
        assertThatCode(() -> ReceiptExpiryPolicy.validateStored(line, now)).doesNotThrowAnyException();
    }
}
