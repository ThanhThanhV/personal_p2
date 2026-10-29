package com.xdp.inv.handler.import_data.gr;

import com.xdp.inv.config.JsonObjectConfig;
import com.xdp.inv.dto.response.RefTransactionResponse;
import com.xdp.inv.handler.import_data.dto.ImportErrors;
import com.xdp.inv.handler.import_data.dto.ImportRequest;
import com.xdp.inv.model.LotBinding;
import com.xdp.inv.model.LotCatalog;
import com.xdp.inv.repository.custom.ManualLotReceiptCustomRepo;
import com.xdp.inv.repository.custom.ManualLotReceiptCustomRepo.ReceiptCatalog;
import com.xdp.inv.service.InvAccountingService;
import com.xdp.inv.service.LotAssignmentPolicyService;
import com.xdp.inv.service.ReceiptExpiryPolicy;
import com.xdp.inv.service.external.ExecuteErpMdService;
import com.xdp.lib.dto.RequestContext;
import com.xdp.lib.utils.MessageContext;
import com.xdp.scm_inv.sdk.dto.InvHeaderDTO;
import com.xdp.scm_inv.sdk.dto.InvTransactionDTO;
import com.xdp.scm_inv.sdk.dto.ItemDTO;
import com.xdp.scm_inv.sdk.dto.erp.TransCoaDTO;
import com.xdp.scm_inv.sdk.utils.ApplicationConstants.ExpiryCalculationMethod;
import com.xdp.scm_inv.sdk.utils.ExpiryDates;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.mockito.MockedStatic;
import org.springframework.context.support.ResourceBundleMessageSource;

import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import java.util.Locale;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anySet;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.mockStatic;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

/**
 * Kiểm tra HSD qua handler import thật và policy lô thật; chỉ thay biên repository/kế toán.
 * Import tạo snapshot trên dòng nháp, không được ghi ngày catalog hoặc cộng tồn.
 */
class GrImportHandlerExpiryTest {

    private static final Instant TRANSACTION_TIME = Instant.parse("2026-10-10T03:00:00Z");
    private static final Instant MANUFACTURE_TIME = Instant.parse("2026-09-30T17:00:00Z");

    @Test
    void formulaErrorOnImportedRowIsTranslatedWithTheServerItemNameAndExpiryDay() {
        Fixture fixture = new Fixture(ExpiryCalculationMethod.MANUFACTURE_DATE, false);
        fixture.item.setName("Sữa mè đen");
        fixture.line.setManufacturedAt(MANUFACTURE_TIME);
        fixture.line.setExpiredAt(Instant.parse("2026-10-31T16:59:59.999Z"));
        ResourceBundleMessageSource source = new ResourceBundleMessageSource();
        source.setBasename("language/message");
        source.setDefaultEncoding("UTF-8");
        try (MockedStatic<MessageContext> messages = mockStatic(MessageContext.class)) {
            messages.when(() -> MessageContext.getMessage(anyString(), any(Object[].class)))
                    .thenAnswer(call -> source.getMessage(call.getArgument(0), call.getArgument(1),
                            Locale.forLanguageTag("vi")));

            ImportErrors errors = fixture.process();

            assertThat(errors.getTransactions().get(9001L)).singleElement().satisfies(error -> {
                assertThat(error.getField()).isEqualTo("expiredAt");
                assertThat(error.getMessage()).contains("VT-A", "Sữa mè đen", "30",
                        "31/10/2026").doesNotContain("lot_master.validate", "{0}", "expiredAt", "+07:00");
            });
            verifyNoInteractions(fixture.handler.accounting);
        }
    }

    @ParameterizedTest
    @ValueSource(strings = { ExpiryCalculationMethod.MANUFACTURE_DATE, ExpiryCalculationMethod.TRANSACTION_DATE,
            ExpiryCalculationMethod.MANUAL })
    void autoLotImportUsesServerPolicyForAllThreeMethods(String method) {
        assertValidReceipt(method, false, 1L);
    }

    @Test
    void inventoryImportUsesTransDateWhenDocumentDateIsDifferent() {
        Fixture fixture = new Fixture(ExpiryCalculationMethod.TRANSACTION_DATE, false);
        fixture.header.setDocumentDate(TRANSACTION_TIME.minusSeconds(19 * 86400));
        ImportErrors errors = fixture.process();

        assertThat(errors.hasError()).isFalse();
        assertThat(fixture.line.getExpiredAt()).isEqualTo(ExpiryDates.boundary(LocalDate.of(2026, 11, 9)));
        assertThat(ReceiptExpiryPolicy.snapshot(fixture.line).get("schemaVersion")).isEqualTo(3);
        assertThat(ReceiptExpiryPolicy.snapshot(fixture.line).containsKey("documentDate")).isFalse();
    }

    @ParameterizedTest
    @ValueSource(strings = { ExpiryCalculationMethod.MANUFACTURE_DATE, ExpiryCalculationMethod.TRANSACTION_DATE,
            ExpiryCalculationMethod.MANUAL })
    void manualLotImportCalculatesCandidateDatesWithoutMutatingCatalog(String method) {
        assertValidReceipt(method, true, 1L);
    }

    @ParameterizedTest
    @CsvSource({ "MANUFACTURE_DATE,false", "TRANSACTION_DATE,false", "MANUAL,false",
            "MANUFACTURE_DATE,true", "TRANSACTION_DATE,true", "MANUAL,true" })
    void nullItemVersionUsesBaselineForAutoAndManualLotImport(String method, boolean manualLot) {
        assertValidReceipt(method, manualLot, null);
    }

    private void assertValidReceipt(String method, boolean manualLot, Long version) {
        Fixture fixture = new Fixture(method, manualLot);
        fixture.item.setExpiryPolicyVersion(version);
        fixture.line.setManufacturedAt(MANUFACTURE_TIME);
        if (ExpiryCalculationMethod.MANUAL.equals(method)) {
            fixture.line.setExpiredAt(ExpiryDates.boundary(LocalDate.of(2026, 10, 31)));
        }
        // Snapshot nguồn tự gửi không được dùng thay cấu hình Inventory.
        fixture.line.setData(Map.of(ReceiptExpiryPolicy.KEY, Map.of("managed", false, "days", 999)));

        ImportErrors errors = fixture.process();

        assertThat(errors.hasError()).isFalse();
        LocalDate expectedDate = ExpiryCalculationMethod.TRANSACTION_DATE.equals(method)
                ? LocalDate.of(2026, 11, 9) : LocalDate.of(2026, 10, 31);
        assertThat(fixture.line.getExpiredAt()).isEqualTo(ExpiryDates.boundary(expectedDate));
        Map<?, ?> snapshot = ReceiptExpiryPolicy.snapshot(fixture.line);
        assertThat(snapshot.get("expiryManaged")).isEqualTo(true);
        assertThat(snapshot.get("expiryCalculationMethod")).isEqualTo(method);
        assertThat(snapshot.get("expiryPolicyVersion")).isEqualTo(1L);
        assertThat(snapshot.get("frozen")).isEqualTo(false);
        assertThat(fixture.item.getExpiryPolicyVersion()).isEqualTo(version);
        assertThat(fixture.line.getUseManualLot()).isEqualTo(manualLot);
        verify(fixture.receiptRepo, never()).processUpdateReceiptDates(any(), any(), any());
        verify(fixture.handler.accounting).buildInvAccounting(fixture.context, fixture.header, fixture.line,
                fixture.item, fixture.handler.transCoa, fixture.references.getInvAccountingDTOs(), errors,
                fixture.references.getPostableAccountCodes());
    }

    @ParameterizedTest
    @EnumSource(InvalidReceipt.class)
    void invalidImportReportsSourceLineBeforeAccounting(InvalidReceipt scenario) {
        String method = switch (scenario) {
            case MISSING_MANUAL_EXPIRY, EXPIRED -> ExpiryCalculationMethod.MANUAL;
            default -> ExpiryCalculationMethod.MANUFACTURE_DATE;
        };
        boolean manualLot = scenario == InvalidReceipt.USED_CATALOG_MISSING_DATES
                || scenario == InvalidReceipt.INACTIVE_BINDING
                || scenario == InvalidReceipt.WRONG_SCOPE;
        Fixture fixture = new Fixture(method, manualLot);
        fixture.line.setManufacturedAt(MANUFACTURE_TIME);
        switch (scenario) {
            case MISSING_MANUFACTURE -> fixture.line.setManufacturedAt(null);
            case MISSING_MANUAL_EXPIRY -> { }
            case WRONG_FORMULA -> fixture.line.setExpiredAt(ExpiryDates.boundary(LocalDate.of(2026, 11, 30)));
            case EXPIRED -> fixture.line.setExpiredAt(ExpiryDates.boundary(LocalDate.of(2026, 10, 9)));
            case FUTURE_MANUFACTURE -> fixture.line.setManufacturedAt(Instant.parse("2026-10-11T03:00:00Z"));
            case USED_CATALOG_MISSING_DATES -> fixture.binding = LotBinding.builder().id(601L).companyId(137L)
                    .itemId(10L).siteId(20L).warehouseId(30L).bindingLevel("WAREHOUSE")
                    .status(1).state("ACTIVE").build();
            case INACTIVE_BINDING -> {
                fixture.binding = LotBinding.builder().id(601L).companyId(137L)
                        .itemId(10L).siteId(20L).warehouseId(30L).bindingLevel("WAREHOUSE")
                        .status(0).state("INACTIVE").build();
                fixture.catalogManufacture = MANUFACTURE_TIME;
                fixture.catalogExpiry = ExpiryDates.boundary(LocalDate.of(2026, 10, 31));
                fixture.line.setExpiredAt(fixture.catalogExpiry);
            }
            case WRONG_SCOPE -> fixture.binding = LotBinding.builder().id(601L).companyId(137L)
                    .itemId(10L).siteId(20L).warehouseId(99L).bindingLevel("WAREHOUSE")
                    .status(1).state("ACTIVE").build();
        }

        ImportErrors errors = fixture.process();

        assertThat(errors.getTransactions()).containsOnlyKeys(9001L);
        assertThat(errors.getTransactions().get(9001L)).singleElement().satisfies(error -> {
            assertThat(error.getField()).isEqualTo(
                    scenario == InvalidReceipt.WRONG_SCOPE || scenario == InvalidReceipt.INACTIVE_BINDING
                            ? "selectedLotCatalogId" : "expiredAt");
            assertThat(error.getMessage()).isNotBlank();
        });
        verifyNoInteractions(fixture.handler.accounting);
        verify(fixture.receiptRepo, never()).processUpdateReceiptDates(any(), any(), any());
    }

    @Test
    void unmanagedItemMayImportWithoutDates() {
        Fixture fixture = new Fixture(ExpiryCalculationMethod.MANUAL, false);
        fixture.item.setExpiryManaged(false);
        fixture.item.setExpiryCalculationMethod(null);

        assertThat(fixture.process().hasError()).isFalse();
        assertThat(fixture.line.getExpiredAt()).isNull();
        assertThat(ReceiptExpiryPolicy.snapshot(fixture.line).get("expiryManaged")).isEqualTo(false);
        verifyNoInteractions(fixture.receiptRepo);
    }

    @ParameterizedTest
    @ValueSource(booleans = { false, true })
    void legacyItemWithoutConfigurationMustBeMigratedBeforeImport(boolean manualLot) {
        Fixture fixture = new Fixture(ExpiryCalculationMethod.MANUAL, manualLot);
        fixture.item.setExpiryManaged(null);
        fixture.item.setExpiryCalculationMethod(null);
        fixture.item.setExpiryDays(null);
        fixture.item.setExpiryPolicyVersion(null);
        fixture.item.setShelfLife(7);

        assertThat(fixture.process().hasError()).isTrue();

        assertThat(fixture.line.getManufacturedAt()).isNull();
        assertThat(fixture.line.getExpiredAt()).isNull();
        assertThat(fixture.line.getUseManualLot()).isEqualTo(manualLot);
        assertThat(ReceiptExpiryPolicy.snapshot(fixture.line)).isNull();
        verifyNoInteractions(fixture.handler.accounting);
        verify(fixture.receiptRepo, never()).processUpdateReceiptDates(any(), any(), any());
    }

    @ParameterizedTest
    @ValueSource(booleans = { false, true })
    void importedJsonKeepsManufactureExpiryAndMetadataThroughRealHandler(boolean manualLot) throws Exception {
        ImportRequest request = new JsonObjectConfig().objectMapper().readValue("""
                {"type":"GR","headers":[{"transCode":"IN001","transDate":"2026-10-10T10:00:00+07:00",
                  "transactions":[{"checkId":9001,"itemId":10,"itemCode":"VT-A","siteId":20,"warehouseId":30,
                    "selectedLotCatalogCode":"LOT-A","manufacturedAt":"2026-10-01T00:00:00+07:00",
                    "expiredAt":"2026-11-01T00:00:00+07:00","expiryDate":"2026-12-31",
                    "data":{"custom":"keep","serialPolicy":{"tracked":true}}}]}]}
                """, ImportRequest.class);
        InvHeaderDTO header = request.getHeaders().getFirst();
        InvTransactionDTO line = header.getTransactions().getFirst();
        Fixture fixture = new Fixture(ExpiryCalculationMethod.MANUAL, manualLot);

        ImportErrors errors = fixture.process(header, line);

        assertThat(errors.hasError()).isFalse();
        assertThat(line.getManufacturedAt()).isEqualTo(MANUFACTURE_TIME);
        assertThat(line.getExpiredAt()).isEqualTo(ExpiryDates.boundary(LocalDate.of(2026, 10, 31)));
        assertThat(line.getData()).containsEntry("custom", "keep")
                .containsEntry("serialPolicy", Map.of("tracked", true));
        assertThat(ReceiptExpiryPolicy.snapshot(line).get("expiryCalculationMethod")).isEqualTo(ExpiryCalculationMethod.MANUAL);
        assertThat(line.getSelectedLotCatalogId()).isEqualTo(manualLot ? 501L : null);
        verify(fixture.receiptRepo, never()).processUpdateReceiptDates(any(), any(), any());
    }

    private enum InvalidReceipt {
        MISSING_MANUFACTURE, MISSING_MANUAL_EXPIRY, WRONG_FORMULA, EXPIRED,
        FUTURE_MANUFACTURE, USED_CATALOG_MISSING_DATES, INACTIVE_BINDING, WRONG_SCOPE
    }

    private static final class Fixture {
        private final RequestContext context = mock(RequestContext.class);
        private final ManualLotReceiptCustomRepo receiptRepo = mock(ManualLotReceiptCustomRepo.class);
        private LotBinding binding;
        private Instant catalogManufacture;
        private Instant catalogExpiry;
        private final InvHeaderDTO header = InvHeaderDTO.builder().transDate(TRANSACTION_TIME).transCode("IN001").build();
        private final InvTransactionDTO line = InvTransactionDTO.builder()
                .checkId(9001L).itemId(10L).itemCode("VT-A").siteId(20L).warehouseId(30L).build();
        private final RefTransactionResponse references = new RefTransactionResponse();
        private final ItemDTO item;
        private final ExposedHandler handler;

        private Fixture(String method, boolean manualLot) {
            when(context.getCompanyId()).thenReturn(137L);
            when(context.getRequestTime()).thenReturn(TRANSACTION_TIME);
            item = ItemDTO.builder().id(10L).code("VT-A").expiryManaged(true)
                    .expiryCalculationMethod(method).expiryDays(ExpiryCalculationMethod.MANUAL.equals(method) ? null : 30)
                    .expiryPolicyVersion(1L).useManualLot(manualLot).status(1).build();
            references.setItemDTOMap(Map.of("VT-A", item));
            handler = new ExposedHandler(new LotAssignmentPolicyService(receiptRepo));
            if (manualLot) {
                line.setSelectedLotCatalogCode("LOT-A");
                when(receiptRepo.findReceiptCatalogsByCodes(context, Set.of("LOT-A")))
                        .thenAnswer(call -> List.of(new ReceiptCatalog(LotCatalog.builder().id(501L)
                                .companyId(137L).code("LOT-A").status(1).validFrom(MANUFACTURE_TIME)
                                .manufacturedAt(catalogManufacture).expiredAt(catalogExpiry)
                                .validTo(Instant.parse("2027-01-01T00:00:00Z")).build(), binding, null)));
            }
        }

        private ImportErrors process() {
            return process(header, line);
        }

        private ImportErrors process(InvHeaderDTO receipt, InvTransactionDTO transaction) {
            ImportErrors errors = new ImportErrors();
            handler.prepare(context, transaction, references);
            handler.processBusinessTransaction(context, receipt, transaction, references, errors);
            return errors;
        }
    }

    private static final class ExposedHandler extends GrImportHandler {
        private final InvAccountingService accounting = mock(InvAccountingService.class);
        private final TransCoaDTO transCoa = mock(TransCoaDTO.class);

        private ExposedHandler(LotAssignmentPolicyService policy) {
            lotAssignmentPolicyService = policy;
            invAccountingService = accounting;
            executeErpMdService = mock(ExecuteErpMdService.class);
            when(executeErpMdService.getTransByCode(any(), any())).thenReturn(transCoa);
        }

        private void prepare(RequestContext context, InvTransactionDTO line, RefTransactionResponse references) {
            references.setReceiptCatalogs(lotAssignmentPolicyService.prepareDraftCatalogs(
                    context, List.of(line), references.getItemDTOMap().values(), true));
        }
    }
}
