package com.xdp.inv.service;

import com.xdp.lib.exceptions.BusinessException;
import com.xdp.scm_inv.sdk.dto.InvTransactionDTO;
import com.xdp.scm_inv.sdk.dto.ItemDTO;
import com.xdp.scm_inv.sdk.utils.ApplicationConstants.ExpiryCalculationMethod;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.context.support.ResourceBundleMessageSource;

import java.time.Instant;
import java.util.Locale;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.catchThrowableOfType;

class ReceiptExpiryDiagnosticsTest {

    private static final Instant TRANS_DATE = Instant.parse("2026-10-26T07:33:11Z");
    private static final Instant NOW = Instant.parse("2026-10-26T08:00:00Z");
    private static final Instant MANUFACTURED_AT = Instant.parse("2026-10-25T17:00:00Z");
    private static final Instant EXPECTED_EXPIRY = Instant.parse("2026-11-25T17:00:00Z");

    @ParameterizedTest
    @ValueSource(strings = {"vi", "en", "lo"})
    void formulaMismatchKeeps7604AndExplainsTheOneMillisecondDifference(String language) {
        InvTransactionDTO line = line();
        line.setItemName("Client supplied name");
        line.setExpiredAt(EXPECTED_EXPIRY.minusMillis(1));

        BusinessException failure = catchThrowableOfType(BusinessException.class,
                () -> ReceiptExpiryPolicy.capture(line, null, item(ExpiryCalculationMethod.MANUFACTURE_DATE),
                        TRANS_DATE));

        assertThat(failure).isNotNull();
        assertThat(failure.getCode()).isEqualTo("7604");
        String message = message(failure, language);
        assertThat(message).contains("TPS-000393", "Sữa mè đen", "30", "25/11/2026")
                .doesNotContain("Client supplied name", "{0}", "{1}", "expiredAt", "Asia/Ho_Chi_Minh", "+07:00");
        assertThat(failure.getArgs()).contains("2026-11-25T23:59:59.999+07:00",
                "2026-11-26T00:00:00+07:00", "25/11/2026");
        assertThat(messages().getMessage(failure.getTitle(), null, Locale.forLanguageTag(language)))
                .doesNotContain("{", "}");
        // Không tự nới công thức hoặc sửa dữ liệu gửi sai để làm validation thành công.
        assertThat(line.getExpiredAt()).isEqualTo(EXPECTED_EXPIRY.minusMillis(1));
        assertThat(line.getData()).doesNotContainKey(ReceiptExpiryPolicy.KEY);
    }

    @Test
    void exactBoundaryOrOmittedFormulaExpirySucceedsButManualTimestampIsPreserved() {
        for (Instant supplied : new Instant[]{null, EXPECTED_EXPIRY}) {
            InvTransactionDTO line = line();
            line.setExpiredAt(supplied);
            ReceiptExpiryPolicy.capture(line, null, item(ExpiryCalculationMethod.MANUFACTURE_DATE), TRANS_DATE);
            ReceiptExpiryPolicy.validateDates(line, TRANS_DATE, NOW);
            assertThat(line.getExpiredAt()).isEqualTo(EXPECTED_EXPIRY);
        }
        InvTransactionDTO manual = line();
        Instant supplied = Instant.parse("2026-10-26T16:59:59.999Z");
        manual.setExpiredAt(supplied);
        ReceiptExpiryPolicy.capture(manual, null, item(ExpiryCalculationMethod.MANUAL), TRANS_DATE);
        ReceiptExpiryPolicy.validateDates(manual, TRANS_DATE, NOW);
        assertThat(manual.getExpiredAt()).isEqualTo(supplied);
    }

    @Test
    void transactionFormulaExplainsHeaderDateAndExpectedExpiry() {
        InvTransactionDTO line = line();
        line.setExpiredAt(EXPECTED_EXPIRY.minusMillis(1));
        BusinessException failure = catchThrowableOfType(BusinessException.class,
                () -> ReceiptExpiryPolicy.capture(line, null, item(ExpiryCalculationMethod.TRANSACTION_DATE),
                        TRANS_DATE));
        assertThat(message(failure, "vi")).contains("TPS-000393", "Sữa mè đen", "ngày trên phiếu",
                "26/10/2026", "30", "25/11/2026");
    }

    @ParameterizedTest
    @CsvSource({
            "2026-10-27T00:00:00Z,2026-11-25T17:00:00Z,ngày hiện tại",
            "2026-10-26T00:00:00Z,2026-10-25T00:00:00Z,ngày sản xuất"
    })
    void invalidDateRelationshipsStateTheirActualCause(String manufacture, String expiry, String reason) {
        InvTransactionDTO line = line();
        line.setManufacturedAt(Instant.parse(manufacture));
        line.setExpiredAt(Instant.parse(expiry));
        BusinessException failure = catchThrowableOfType(BusinessException.class,
                () -> ReceiptExpiryPolicy.validateDates(line, TRANS_DATE, NOW));
        assertThat(failure.getCode()).isEqualTo("7604");
        assertThat(message(failure, "vi")).contains("TPS-000393", "Sữa mè đen", reason);
    }

    @Test
    void manufactureAfterPostingDateIsDifferentFromManufactureInTheFuture() {
        InvTransactionDTO line = line();
        BusinessException failure = catchThrowableOfType(BusinessException.class,
                () -> ReceiptExpiryPolicy.validateDates(line, TRANS_DATE.minusSeconds(86400), NOW));
        assertThat(message(failure, "vi")).contains("ngày trên phiếu", "26/10/2026", "25/10/2026");
    }

    @Test
    void missingTransactionDateHasItsOwnExplanation() {
        BusinessException failure = catchThrowableOfType(BusinessException.class,
                () -> ReceiptExpiryPolicy.capture(line(), null, item(ExpiryCalculationMethod.TRANSACTION_DATE), null));
        assertThat(failure.getCode()).isEqualTo("7604");
        assertThat(message(failure, "vi")).contains("TPS-000393", "Sữa mè đen", "bổ sung ngày trên phiếu");
    }

    @Test
    void unsupportedDateIsReportedBeforeAttemptingToFormatIt() {
        InvTransactionDTO line = line();
        line.setExpiredAt(Instant.MAX);
        BusinessException failure = catchThrowableOfType(BusinessException.class,
                () -> ReceiptExpiryPolicy.validateDates(line, TRANS_DATE, NOW));
        assertThat(failure.getCode()).isEqualTo("7604");
        assertThat(message(failure, "vi")).contains("TPS-000393", "Sữa mè đen", "hệ thống hỗ trợ");
    }

    @Test
    void frozenSnapshotFormulaMismatchIsExplainedWithoutRewritingIt() {
        InvTransactionDTO line = line();
        ReceiptExpiryPolicy.capture(line, null, item(ExpiryCalculationMethod.MANUFACTURE_DATE), TRANS_DATE);
        ReceiptExpiryPolicy.freeze(line);
        line.setExpiredAt(EXPECTED_EXPIRY.minusMillis(1));
        BusinessException failure = catchThrowableOfType(BusinessException.class,
                () -> ReceiptExpiryPolicy.validateStored(line, TRANS_DATE));
        assertThat(message(failure, "vi")).contains("TPS-000393", "Sữa mè đen", "30", "25/11/2026");
        assertThat(line.getExpiredAt()).isEqualTo(EXPECTED_EXPIRY.minusMillis(1));
    }

    @Test
    void expiredReceiptExplainsWhatToCheckAndKeepsDiagnosticTimesInArguments() {
        InvTransactionDTO line = line();
        line.setExpiredAt(NOW);
        BusinessException failure = catchThrowableOfType(BusinessException.class,
                () -> ReceiptExpiryPolicy.validateDates(line, TRANS_DATE, NOW));
        assertThat(failure.getCode()).isEqualTo("7605");
        assertThat(message(failure, "vi")).contains("TPS-000393", "Sữa mè đen", "đã hết hạn sử dụng",
                "ngày trên phiếu").doesNotContain("+07:00");
        assertThat(failure.getArgs()).contains("2026-10-26T15:00:00+07:00");
    }

    @Test
    void excessiveFormulaDaysHasAStorageRangeExplanation() {
        ItemDTO item = item(ExpiryCalculationMethod.TRANSACTION_DATE);
        item.setExpiryDays(Integer.MAX_VALUE);
        BusinessException failure = catchThrowableOfType(BusinessException.class,
                () -> ReceiptExpiryPolicy.capture(line(), null, item, TRANS_DATE));
        assertThat(failure.getCode()).isEqualTo("7604");
        assertThat(failure.getMessage()).isEqualTo("lot_master.validate.expiry.dates.unsupported");
        assertThat(message(failure, "vi")).contains("TPS-000393", "Sữa mè đen", "hệ thống hỗ trợ");
    }

    private static InvTransactionDTO line() {
        return InvTransactionDTO.builder().itemId(694733501727488L).itemCode("TPS-000393")
                .itemName("Sữa mè đen").manufacturedAt(MANUFACTURED_AT).build();
    }

    private static ItemDTO item(String method) {
        return ItemDTO.builder().id(694733501727488L).code("TPS-000393").name("Sữa mè đen")
                .expiryManaged(true).expiryCalculationMethod(method)
                .expiryDays(ExpiryCalculationMethod.MANUAL.equals(method) ? null : 30).expiryPolicyVersion(1L).build();
    }

    private static String message(BusinessException failure, String language) {
        assertThat(failure).isNotNull();
        return messages().getMessage(failure.getMessage(), failure.getArgs(), Locale.forLanguageTag(language));
    }

    private static ResourceBundleMessageSource messages() {
        ResourceBundleMessageSource source = new ResourceBundleMessageSource();
        source.setBasename("language/message");
        source.setDefaultEncoding("UTF-8");
        source.setFallbackToSystemLocale(false);
        return source;
    }
}
