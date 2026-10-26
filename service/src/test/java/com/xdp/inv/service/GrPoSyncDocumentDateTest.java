package com.xdp.inv.service;

import com.xdp.inv.repository.ItemExpiryPolicyHistoryRepo;
import com.xdp.lib.dto.RequestContext;
import com.xdp.lib.exceptions.BusinessException;
import com.xdp.scm_inv.sdk.dto.InvTransactionDTO;
import com.xdp.scm_inv.sdk.dto.ItemDTO;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.*;
import static org.mockito.Mockito.*;

class GrPoSyncDocumentDateTest {

    private static final Instant TRANSACTION = Instant.parse("2026-10-26T09:23:12Z");
    private static final Instant DOCUMENT = Instant.parse("2026-10-06T17:00:00Z");
    private static final Instant EXPIRY = Instant.parse("2027-01-15T17:00:00Z");

    @Test
    void defaultInventoryPolicyStillUsesTransDateAndSchemaThree() {
        InvTransactionDTO line = line();
        ReceiptExpiryPolicy.capture(line, null, item(), TRANSACTION);
        ReceiptExpiryPolicy.freeze(line);
        ReceiptExpiryPolicy.validateStored(line, TRANSACTION);

        assertThat(line.getExpiredAt()).isEqualTo(Instant.parse("2027-02-03T17:00:00Z"));
        assertThat(ReceiptExpiryPolicy.snapshot(line).get("schemaVersion")).isEqualTo(3);
        assertThat(ReceiptExpiryPolicy.snapshot(line).containsKey("documentDate")).isFalse();
    }

    @Test
    void originalPoExpiryUsesDocumentDateAndSurvivesFrozenSourceVerification() {
        InvTransactionDTO line = line();
        line.setExpiredAt(EXPIRY);
        line.setData(Map.of("custom", "keep"));
        ReceiptExpiryPolicy.captureFromPurchaseReceipt(line, null, item(), TRANSACTION, DOCUMENT, false);
        ReceiptExpiryPolicy.validateDates(line, TRANSACTION, TRANSACTION);
        ReceiptExpiryPolicy.freeze(line);

        assertThat(line.getExpiredAt()).isEqualTo(EXPIRY);
        assertThat(line.getData()).containsEntry("custom", "keep");
        assertThat(ReceiptExpiryPolicy.snapshot(line).get("schemaVersion")).isEqualTo(4);
        assertThat(ReceiptExpiryPolicy.snapshot(line).get("transactionDate")).isEqualTo(TRANSACTION.toString());
        assertThat(ReceiptExpiryPolicy.snapshot(line).get("documentDate")).isEqualTo(DOCUMENT.toString());
        ItemExpiryPolicyHistoryRepo history = mock(ItemExpiryPolicyHistoryRepo.class);
        assertThat(new GrPoExpirySnapshotService(history).verify(RequestContext.of(137L, "tester"),
                List.of(line), Map.of(10L, item()), TRANSACTION, DOCUMENT)).containsExactly(100L);
        verifyNoInteractions(history);
        // Overload cũ vẫn đọc đúng snapshot mới đã chốt, không suy đoán ngày mới.
        ReceiptExpiryPolicy.validateStored(line, TRANSACTION);
    }

    @Test
    void transactionBasedOverrideExplainsDocumentDateAndMissingDocumentDateIsExplicit() {
        InvTransactionDTO line = line();
        line.setExpiredAt(Instant.parse("2027-02-03T17:00:00Z"));
        assertThatThrownBy(() -> ReceiptExpiryPolicy.captureFromPurchaseReceipt(line, null, item(), TRANSACTION, DOCUMENT, false))
                .isInstanceOfSatisfying(BusinessException.class, error -> {
                    assertThat(error.getCode()).isEqualTo("7604");
                    assertThat(error.getMessage()).isEqualTo("lot_master.validate.expiry.dates.document.formula");
                    assertThat(error.getArgs()).contains("TPS-000390 - Nho sấy giòn", "07/10/2026", "15/01/2027");
                });
        assertThatThrownBy(() -> ReceiptExpiryPolicy.captureFromPurchaseReceipt(line(), null, item(), TRANSACTION, null, false))
                .isInstanceOfSatisfying(BusinessException.class, error -> assertThat(error.getMessage())
                        .isEqualTo("lot_master.validate.expiry.dates.document.required"));
    }

    @Test
    void manufactureFormulaAndChronologyStillUseTheirOwnDates() {
        InvTransactionDTO line = line();
        line.setManufacturedAt(Instant.parse("2026-10-25T17:00:00Z"));
        ItemDTO item = item();
        item.setExpiryCalculationMethod("MANUFACTURE_DATE");
        item.setExpiryDays(30);
        ReceiptExpiryPolicy.captureFromPurchaseReceipt(line, null, item, TRANSACTION, DOCUMENT, false);
        ReceiptExpiryPolicy.validateDates(line, TRANSACTION, TRANSACTION);
        assertThat(line.getExpiredAt()).isEqualTo(Instant.parse("2026-11-25T17:00:00Z"));
    }

    @Test
    void changingDocumentDateAfterFreezeIsRejectedWithoutChangingTheSnapshot() {
        InvTransactionDTO line = line();
        ReceiptExpiryPolicy.captureFromPurchaseReceipt(line, null, item(), TRANSACTION, DOCUMENT, false);
        ReceiptExpiryPolicy.freeze(line);
        Map<?, ?> original = new LinkedHashMap<>(ReceiptExpiryPolicy.snapshot(line));
        assertThatThrownBy(() -> ReceiptExpiryPolicy.validatePurchaseReceipt(line, TRANSACTION, DOCUMENT.plusSeconds(86400)))
                .isInstanceOf(BusinessException.class);
        assertThat(ReceiptExpiryPolicy.snapshot(line)).isEqualTo(original);
        assertThat(line.getExpiredAt()).isEqualTo(EXPIRY);
    }

    @ParameterizedTest
    @ValueSource(ints = {1, 2, 3})
    void oldFrozenSnapshotsRetainTheirFormulaUntilPurchaseDraftIsRecaptured(int schema) {
        InvTransactionDTO line = line();
        ReceiptExpiryPolicy.capture(line, null, item(), TRANSACTION);
        ReceiptExpiryPolicy.freeze(line);
        Map<String, Object> policy = new LinkedHashMap<>();
        ReceiptExpiryPolicy.snapshot(line).forEach((key, value) -> policy.put(key.toString(), value));
        policy.put("schemaVersion", schema);
        if (schema < 3) {
            policy.put("managed", policy.remove("expiryManaged"));
            policy.put("method", policy.remove("expiryCalculationMethod"));
            policy.put("days", policy.remove("expiryDays"));
            policy.put("policyVersion", policy.remove("expiryPolicyVersion"));
            if (schema == 1) policy.remove("kind");
        }
        line.getData().put(ReceiptExpiryPolicy.KEY, policy);
        Map<String, Object> original = new LinkedHashMap<>(policy);
        ReceiptExpiryPolicy.validatePurchaseReceipt(line, TRANSACTION, DOCUMENT);
        assertThat(line.getExpiredAt()).isEqualTo(Instant.parse("2027-02-03T17:00:00Z"));
        assertThat(ReceiptExpiryPolicy.snapshot(line)).isEqualTo(original);

        // Nguồn PO lưu lại nháp theo ngày chứng từ; giao dịch Kho vẫn dùng transDate.
        ReceiptExpiryPolicy.captureFromPurchaseReceipt(line, line, item(), TRANSACTION, DOCUMENT, false);
        assertThat(line.getExpiredAt()).isEqualTo(EXPIRY);
        assertThat(ReceiptExpiryPolicy.snapshot(line).get("schemaVersion")).isEqualTo(4);
    }

    @Test
    void schemaFourRequiresAValidDocumentDateField() {
        InvTransactionDTO line = line();
        ReceiptExpiryPolicy.captureFromPurchaseReceipt(line, null, item(), TRANSACTION, DOCUMENT, false);
        Map<String, Object> policy = new LinkedHashMap<>();
        ReceiptExpiryPolicy.snapshot(line).forEach((key, value) -> policy.put(key.toString(), value));
        line.getData().put(ReceiptExpiryPolicy.KEY, policy);
        policy.remove("documentDate");
        assertThatThrownBy(() -> ReceiptExpiryPolicy.freeze(line)).isInstanceOf(BusinessException.class);
        policy.put("documentDate", "not-a-date");
        assertThatThrownBy(() -> ReceiptExpiryPolicy.freeze(line)).isInstanceOf(BusinessException.class);
    }

    private static ItemDTO item() {
        return ItemDTO.builder().id(10L).code("TPS-000390").name("Nho sấy giòn")
                .expiryManaged(true).expiryCalculationMethod("TRANSACTION_DATE")
                .expiryDays(100).expiryPolicyVersion(8L).build();
    }

    private static InvTransactionDTO line() {
        return InvTransactionDTO.builder().id(100L).itemId(10L).itemCode("TPS-000390").build();
    }
}
