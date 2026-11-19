package com.xdp.inv.handler.sync.gr;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.mockito.MockedStatic;
import com.xdp.lib.utils.StaticContextAccessor;
import com.xdp.inv.dto.response.StockLimitResult.Mode;
import com.xdp.inv.dto.response.StockLimitResult;
import com.xdp.inv.service.StockLimitService;
import com.xdp.inv.config.JsonObjectConfig;
import com.xdp.inv.handler.sync_calculation.CalculationHandlerFactory;
import com.xdp.inv.integration.MdInventoryCatalog;
import com.xdp.inv.model.CoElement;
import com.xdp.inv.model.InvHeader;
import com.xdp.inv.repository.InvHeaderRepo;
import com.xdp.inv.service.*;
import com.xdp.inv.service.external.ExecuteErpMdService;
import com.xdp.inv.service.support.SupportService;
import com.xdp.lib.dto.RequestContext;
import com.xdp.lib.exceptions.BusinessException;
import com.xdp.md.sdk.dto.ItemDTO;
import com.xdp.md.sdk.dto.ItemExpiryPolicyHistoryDTO;
import com.xdp.md.sdk.dto.request.ItemRequests.ChildrenRequest;
import com.xdp.md.sdk.shared.ItemSharedService;
import com.xdp.scm_inv.sdk.dto.*;
import com.xdp.scm_inv.sdk.dto.request.HeaderRequest;
import com.xdp.scm_inv.sdk.utils.ApplicationConstants.ExpiryCalculationMethod;
import com.xdp.scm_inv.sdk.utils.ApplicationConstants.ValidationCode;
import com.xdp.scm_inv.sdk.utils.ExpiryDates;
import io.vertx.core.json.JsonArray;
import io.vertx.core.json.JsonObject;
import io.vertx.core.json.jackson.DatabindCodec;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;
import org.junit.jupiter.params.provider.ValueSource;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.stream.Stream;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

// Kiểm tra routing thực tế; chỉ thay biên lưu DB, master data và gửi GL.
class GrPoSyncStatusTest {
    private MockedStatic<StaticContextAccessor> stockBeans;

    @BeforeEach
    void configureStockLimitBoundary() {
        StockLimitService stock = mock(StockLimitService.class);
        when(stock.check(any(), any(), any())).thenReturn(new StockLimitResult(Mode.WARN, List.of()));
        stockBeans = mockStatic(StaticContextAccessor.class);
        stockBeans.when(() -> StaticContextAccessor.getBean(StockLimitService.class)).thenReturn(stock);
    }

    @AfterEach
    void closeStockLimitBoundary() {
        stockBeans.close();
    }

    @BeforeAll
    static void configureSourceDateMapping() {
        // Unit test không khởi tạo Spring; dùng đúng codec runtime để đọc NSX/HSD dạng timestamp.
        new JsonObjectConfig().configureVertxCodec();
        // Worker full suite có thể đã cache DTO trước cấu hình, khác startup runtime.
        DatabindCodec.mapper().clearCaches();
    }

    @Test
    void thieuCoAutoHoacDongNhapPhaiDungTruocKhiLuu() {
        GrSyncHandler handler = new GrSyncHandler(org.mockito.Mockito.mock(GrPoRefService.class));
        RequestContext context = RequestContext.of(137L, "gr-test");
        InvHeaderDTO header = InvHeaderDTO.builder().transaction("GR").transType("GR-PO").syncAuto(null).build();
        assertThatThrownBy(() -> handler.processSync(context, header, new JsonArray().add(new JsonObject())))
                .isInstanceOf(BusinessException.class);
        header.setSyncAuto(false);
        assertThatThrownBy(() -> handler.processSync(context, header, new JsonArray()))
                .isInstanceOf(BusinessException.class);
    }

    static Stream<Arguments> statuses() {
        return Stream.of(true, false).flatMap(auto -> Stream.of(null, 0, 1, 2, 3, 4, 5, 6, 7, 8)
                .map(status -> Arguments.of(auto, status)));
    }

    @ParameterizedTest
    @MethodSource("statuses")
    void trangThaiNguonKhongDuocLamLechLifecycleKho(boolean auto, Integer sourceStatus) {
        TestHandler handler = new TestHandler();
        RequestContext context = RequestContext.of(137L, "gr-test");
        InvHeaderDTO header = InvHeaderDTO.builder().code("GR-PO-TEST").transaction("GR")
                .transType("GR-PO").transCode("IN001").syncAuto(auto).status(sourceStatus)
                .documentDate(Instant.parse("2026-09-01T00:00:00Z")).build();
        JsonObject row = new JsonObject().put("id", 10L).put("status", sourceStatus)
                .put("itemId", 20L).put("quantity", new BigDecimal("2"))
                .put("unitCost", new BigDecimal("10")).put("totalAmount", new BigDecimal("20"));

        assertThat(handler.processSync(context, header, new JsonArray().add(row)))
                .containsEntry("status", "success");
        int expected = auto ? 1 : 5;
        assertThat(header.getStatus()).isEqualTo(expected);
        assertThat(header.getTransactions()).singleElement().satisfies(line -> {
            assertThat(line.getStatus()).isEqualTo(expected);
            assertThat(line.getRefId()).isEqualTo(10L);
            assertThat(line.getQuantity()).isEqualByComparingTo("2");
            // Item cũ đã migrate có baseline tắt HSD rõ ràng.
            Map<?, ?> policy = ReceiptExpiryPolicy.snapshot(line);
            assertThat(policy.get("expiryManaged")).isEqualTo(false);
            assertThat(policy.get("expiryCalculationMethod")).isNull();
            assertThat(policy.get("expiryDays")).isNull();
            assertThat(policy.get("expiryPolicyVersion")).isEqualTo(1L);
            assertThat(policy.get("frozen")).isEqualTo(auto);
            assertThat(line.getManufacturedAt()).isNull();
            assertThat(line.getExpiredAt()).isNull();
        });
        if (auto) {
            verify(handler.factory).calculateSync(eq(context), eq("GR"), any(), eq(false));
            assertThat(handler.saved).isNull();
            assertThat(handler.glCalls).isEqualTo(1);
        } else {
            verifyNoInteractions(handler.factory);
            assertThat(handler.saved.getHeader()).isSameAs(header);
            assertThat(handler.saved.getInvTransactions().getFirst().getStatus()).isEqualTo(5);
            assertThat(handler.glCalls).isZero();
        }
    }

    static Stream<Arguments> validExpiryPolicies() {
        return Stream.of(true, false).flatMap(auto -> Stream.of(ExpiryCalculationMethod.MANUFACTURE_DATE,
                ExpiryCalculationMethod.TRANSACTION_DATE, ExpiryCalculationMethod.MANUAL)
                .flatMap(method -> Stream.<Long>of(null, 1L).map(version -> Arguments.of(auto, method, version))));
    }

    @ParameterizedTest
    @ValueSource(booleans = { false, true })
    void newSourceReceiptCannotUseMissingItemConfigOrForgedLegacyMarker(boolean auto) {
        TestHandler handler = new TestHandler();
        handler.item.setExpiryManaged(null);
        handler.item.setExpiryPolicyVersion(null);
        RequestContext context = expiryContext();
        JsonObject row = expiryRow().put("data", Map.of(ReceiptExpiryPolicy.KEY,
                Map.of("kind", ReceiptExpiryPolicy.LEGACY_PRESERVED, "frozen", true)));
        assertThatThrownBy(() -> handler.processSync(context,
                expiryHeader(auto, context.getRequestTime()), new JsonArray().add(row)))
                .isInstanceOf(BusinessException.class);
        assertThat(handler.saved).isNull();
        verifyNoInteractions(handler.factory, handler.accounting);
        handler.item.setExpiryManaged(false);
        handler.item.setExpiryPolicyVersion(1L);
        InvHeaderDTO header = expiryHeader(auto, context.getRequestTime());
        if (auto) {
            assertThatThrownBy(() -> handler.processSync(context, header, new JsonArray().add(row)))
                    .isInstanceOf(BusinessException.class);
            verifyNoInteractions(handler.factory);
            return;
        }
        handler.processSync(context, header, new JsonArray().add(row));
        assertThat(ReceiptExpiryPolicy.snapshot(header.getTransactions().getFirst()).get("kind"))
                .isEqualTo(ReceiptExpiryPolicy.ITEM_POLICY);
    }

    @ParameterizedTest
    @MethodSource("validExpiryPolicies")
    void managedItemUsesConfiguredRulesDuringSyncIncludingNullVersion(boolean auto, String method, Long version) {
        TestHandler handler = new TestHandler();
        handler.item.setExpiryPolicyVersion(version);
        handler.item.setExpiryManaged(true);
        handler.item.setExpiryCalculationMethod(method);
        handler.item.setExpiryDays(ExpiryCalculationMethod.isFormula(method) ? 30 : null);
        RequestContext context = expiryContext();
        InvHeaderDTO header = expiryHeader(auto, context.getRequestTime());
        JsonObject row = expiryRow().put("manufacturedAt", "2026-09-30T17:00:00Z");
        if (ExpiryCalculationMethod.MANUAL.equals(method)) {
            row.put("expiredAt", "2026-11-01T00:00:00+07:00");
        }
        row.put("data", Map.of("custom", "keep"));

        assertThat(handler.processSync(context, header, new JsonArray().add(row)))
                .containsEntry("status", "success");

        InvTransactionDTO receipt = header.getTransactions().getFirst();
        LocalDate expected = ExpiryCalculationMethod.TRANSACTION_DATE.equals(method)
                ? LocalDate.of(2026, 11, 9) : LocalDate.of(2026, 10, 31);
        assertThat(receipt.getExpiredAt()).isEqualTo(ExpiryDates.boundary(expected));
        assertThat(ReceiptExpiryPolicy.snapshot(receipt).get("expiryManaged")).isEqualTo(true);
        assertThat(ReceiptExpiryPolicy.snapshot(receipt).get("expiryCalculationMethod")).isEqualTo(method);
        assertThat(ReceiptExpiryPolicy.snapshot(receipt).get("expiryPolicyVersion")).isEqualTo(1L);
        assertThat(ReceiptExpiryPolicy.snapshot(receipt).get("frozen")).isEqualTo(auto);
        assertThat(handler.item.getExpiryPolicyVersion()).isEqualTo(version);
        assertThat(receipt.getData()).containsEntry("custom", "keep");
    }

    @ParameterizedTest
    @ValueSource(booleans = {true, false})
    void purchaseSyncMapsDocumentDateToInventoryTransactionDate(boolean auto) {
        TestHandler handler = new TestHandler();
        handler.item.setExpiryManaged(true);
        handler.item.setExpiryCalculationMethod(ExpiryCalculationMethod.TRANSACTION_DATE);
        handler.item.setExpiryDays(100);
        Instant transDate = Instant.parse("2026-10-26T09:23:12Z");
        Instant documentDate = Instant.parse("2026-10-06T17:00:00Z");
        RequestContext context = RequestContext.builder().companyId(137L).requester("gr-test")
                .requestTime(transDate).build();
        InvHeaderDTO header = expiryHeader(auto, documentDate);
        header.setTransDate(transDate);
        JsonObject row = expiryRow().put("expiredAt", "2027-01-15T17:00:00Z");

        assertThat(handler.processSync(context, header, new JsonArray().add(row)))
                .containsEntry("status", "success");
        assertThat(header.getTransDate()).isEqualTo(documentDate);
        assertThat(header.getDocumentDate()).isEqualTo(documentDate);
        InvTransactionDTO receipt = header.getTransactions().getFirst();
        assertThat(receipt.getExpiredAt()).isEqualTo(Instant.parse("2027-01-15T17:00:00Z"));
        assertThat(ReceiptExpiryPolicy.snapshot(receipt).get("schemaVersion")).isEqualTo(3);
        assertThat(ReceiptExpiryPolicy.snapshot(receipt).get("transactionDate")).isEqualTo(documentDate.toString());
        assertThat(ReceiptExpiryPolicy.snapshot(receipt).get("frozen")).isEqualTo(auto);
    }

    @Test
    void frozenPurchaseSnapshotUsesTheMappedTransactionDateWithoutRecalculating() {
        TestHandler handler = new TestHandler();
        handler.item.setExpiryManaged(true);
        handler.item.setExpiryCalculationMethod(ExpiryCalculationMethod.TRANSACTION_DATE);
        handler.item.setExpiryDays(100);
        Instant transDate = Instant.parse("2026-10-26T09:23:12Z");
        Instant documentDate = Instant.parse("2026-10-15T17:00:00Z");
        RequestContext context = RequestContext.builder().companyId(137L).requester("gr-test")
                .requestTime(transDate).build();
        InvTransactionDTO source = InvTransactionDTO.builder().itemId(20L).itemCode("ITEM")
                .data(Map.of("custom", "keep")).build();
        ReceiptExpiryPolicy.capture(source, null, handler.item, documentDate);
        ReceiptExpiryPolicy.freeze(source);
        InvHeaderDTO header = expiryHeader(true, documentDate);
        header.setTransDate(transDate);
        JsonObject row = expiryRow().put("expiredAt", source.getExpiredAt().toString())
                .put("data", source.getData());

        assertThat(handler.processSync(context, header, new JsonArray().add(row)))
                .containsEntry("status", "success");

        assertThat(header.getTransDate()).isEqualTo(documentDate);
        assertThat(header.getTransactions()).singleElement().satisfies(line -> {
            assertThat(line.getExpiredAt()).isEqualTo(Instant.parse("2027-01-24T17:00:00Z"));
            assertThat(ReceiptExpiryPolicy.snapshot(line)).isEqualTo(ReceiptExpiryPolicy.snapshot(source));
            assertThat(line.getData()).containsEntry("custom", "keep");
        });
        verifyNoInteractions(handler.history);
        verify(handler.factory).calculateSync(eq(context), eq("GR"), any(), eq(false));
    }

    static Stream<Arguments> invalidExpiryPolicies() {
        return Stream.of(true, false).flatMap(auto -> Stream.of(
                Arguments.of(auto, null, null, ValidationCode.lot_master_expiry_policy_invalid),
                Arguments.of(auto, ExpiryCalculationMethod.TRANSACTION_DATE, null,
                        ValidationCode.lot_master_expiry_policy_invalid),
                Arguments.of(auto, ExpiryCalculationMethod.TRANSACTION_DATE, 0,
                        ValidationCode.lot_master_expiry_policy_invalid),
                Arguments.of(auto, ExpiryCalculationMethod.MANUFACTURE_DATE, 30,
                        ValidationCode.lot_master_expiry_manufacture_required),
                Arguments.of(auto, ExpiryCalculationMethod.MANUAL, null, ValidationCode.lot_master_expiry_required))
                .filter(argument -> auto || argument.get()[3] == ValidationCode.lot_master_expiry_policy_invalid));
    }

    static Stream<Arguments> incompleteManualSyncCases() {
        return Stream.of(false, true).flatMap(manualLot -> Stream.of(
                ExpiryCalculationMethod.MANUFACTURE_DATE, ExpiryCalculationMethod.MANUAL)
                .map(method -> Arguments.of(manualLot, method)));
    }

    @ParameterizedTest
    @MethodSource("incompleteManualSyncCases")
    void manualSyncMayKeepMissingDatesAndCatalogForWarehouseToComplete(boolean manualLot, String method) {
        TestHandler handler = new TestHandler();
        handler.item.setUseManualLot(manualLot);
        handler.item.setExpiryManaged(true);
        handler.item.setExpiryCalculationMethod(method);
        handler.item.setExpiryDays(ExpiryCalculationMethod.isFormula(method) ? 30 : null);
        RequestContext context = expiryContext();
        InvHeaderDTO header = expiryHeader(false, context.getRequestTime());
        handler.processSync(context, header, new JsonArray().add(expiryRow()));
        assertThat(header.getStatus()).isEqualTo(5);
        assertThat(header.getTransactions()).singleElement().satisfies(line -> {
            assertThat(line.getExpiredAt()).isNull();
            assertThat(line.getManufacturedAt()).isNull();
            assertThat(line.getUseManualLot()).isEqualTo(manualLot);
            assertThat(line.getSelectedLotCatalogId()).isNull();
            assertThat(line.getSelectedLotCatalogCode()).isNull();
            assertThat(line.getLotId()).isNull();
            assertThat(line.getLotCode()).isNull();
            assertThat(ReceiptExpiryPolicy.snapshot(line).get("frozen")).isEqualTo(false);
        });
        assertThat(handler.saved).isNotNull();
        assertThat(handler.saved.getLotTransactions()).isNullOrEmpty();
        assertThat(handler.saved.getItemWarehouses()).isNullOrEmpty();
        assertThat(handler.glCalls).isZero();
        verifyNoInteractions(handler.factory);
    }

    @Test
    void autoSyncRetainsVerifiedFrozenSourcePolicyWhenCurrentItemHasChanged() {
        TestHandler handler = new TestHandler();
        RequestContext context = expiryContext();
        InvTransactionDTO source = InvTransactionDTO.builder().itemId(20L).itemCode("ITEM")
                .data(Map.of("custom", "keep")).build();
        ReceiptExpiryPolicy.capture(source, null, handler.item, context.getRequestTime());
        ReceiptExpiryPolicy.freeze(source);
        handler.item.setExpiryPolicyVersion(2L);
        handler.item.setExpiryManaged(true);
        handler.item.setExpiryCalculationMethod("MANUFACTURE_DATE");
        handler.item.setExpiryDays(30);
        when(handler.history.expiryHistoryV2(137L, context.getRequester(), new ChildrenRequest(Set.of(20L), Set.of(), null))).thenReturn(List.of(
                ItemExpiryPolicyHistoryDTO.builder().itemId(20L).companyId(137L)
                        .policyVersion(1L).expiryManaged(false).build()));
        InvHeaderDTO header = expiryHeader(true, context.getRequestTime());
        handler.processSync(context, header, new JsonArray().add(expiryRow().put("data", source.getData())));
        assertThat(header.getTransactions()).singleElement().satisfies(line -> {
            assertThat(ReceiptExpiryPolicy.snapshot(line).get("expiryManaged")).isEqualTo(false);
            assertThat(ReceiptExpiryPolicy.snapshot(line).get("expiryPolicyVersion")).isEqualTo(1L);
            assertThat(line.getData()).containsEntry("custom", "keep");
        });
        verify(handler.history).expiryHistoryV2(137L, context.getRequester(), new ChildrenRequest(Set.of(20L), Set.of(), null));
        verify(handler.factory).calculateSync(eq(context), eq("GR"), any(), eq(false));
    }

    @ParameterizedTest
    @MethodSource("invalidExpiryPolicies")
    void invalidManagedItemOrMissingDatesStopsSyncBeforeSaveAndCalculation(
            boolean auto, String method, Integer days, ValidationCode code
    ) {
        TestHandler handler = new TestHandler();
        handler.item.setExpiryManaged(true);
        handler.item.setExpiryCalculationMethod(method);
        handler.item.setExpiryDays(days);
        RequestContext context = expiryContext();
        InvHeaderDTO header = expiryHeader(auto, context.getRequestTime());

        assertThatThrownBy(() -> handler.processSync(context, header, new JsonArray().add(expiryRow())))
                .isInstanceOfSatisfying(BusinessException.class, failure -> assertThat(failure.getCode())
                        .isEqualTo(code.getCode()));

        assertThat(handler.saved).isNull();
        assertThat(handler.glCalls).isZero();
        verifyNoInteractions(handler.factory, handler.accounting);
    }

    @ParameterizedTest
    @ValueSource(booleans = { false, true })
    void transactionFormulaWithoutBothSourceDatesCannotUseRuntimeDate(boolean auto) {
        TestHandler handler = new TestHandler();
        handler.item.setExpiryManaged(true);
        handler.item.setExpiryCalculationMethod(ExpiryCalculationMethod.TRANSACTION_DATE);
        handler.item.setExpiryDays(30);
        RequestContext context = expiryContext();
        InvHeaderDTO header = expiryHeader(auto, null);

        assertThatThrownBy(() -> handler.processSync(context, header, new JsonArray().add(expiryRow())))
                .isInstanceOfSatisfying(BusinessException.class, failure -> assertThat(failure.getCode())
                        .isEqualTo(ValidationCode.lot_master_expiry_dates_invalid.getCode()));
        assertThat(handler.saved).isNull();
        verifyNoInteractions(handler.factory);
    }

    @ParameterizedTest
    @ValueSource(ints = {1, 2, 3, 5})
    void acceptedSourceRetryReturnsExistingLifecycleWithoutCreatingOrRecalculatingLots(int status) {
        TestHandler handler = new TestHandler();
        RequestContext context = expiryContext();
        InvHeaderDTO incoming = expiryHeader(true, context.getRequestTime());
        InvHeader stored = InvHeader.builder().id(1000L).code(incoming.getCode()).transType("GR-PO")
                .application("scm-po-service").status(status).build();
        when(handler.headers.findByCompanyIdAndCode(137L, incoming.getCode()))
                .thenReturn(Optional.of(stored));
        when(handler.refs.sourceCode(stored)).thenReturn(incoming.getCode());
        // Cấu hình đổi sau lần nhận đầu không được khiến retry tạo lô hoặc tính lại HSD.
        handler.item.setExpiryManaged(null);

        assertThat(handler.processSync(context, incoming, new JsonArray().add(expiryRow())))
                .containsEntry("status", "success");
        assertThat(incoming.getStatus()).isEqualTo(status);
        assertThat(handler.saved).isNull();
        assertThat(handler.glCalls).isZero();
        verify(handler.refs).lock(context);
        verifyNoInteractions(handler.factory, handler.itemLookup, handler.accounting, handler.history);
    }

    @ParameterizedTest
    @ValueSource(booleans = {false, true})
    void sourceCannotSelectOrChangeWarehouseLotModeThroughPayload(boolean auto) {
        TestHandler handler = new TestHandler();
        handler.item.setUseManualLot(true);
        RequestContext context = expiryContext();
        InvHeaderDTO header = expiryHeader(auto, context.getRequestTime());
        JsonObject row = expiryRow().put("useManualLot", false).put("selectedLotCatalogId", 999L)
                .put("selectedLotCatalogCode", "UNTRUSTED").put("lotId", 998L).put("lotCode", "UNTRUSTED");

        handler.processSync(context, header, new JsonArray().add(row));

        assertThat(header.getTransactions()).singleElement().satisfies(line -> {
            assertThat(line.getUseManualLot()).isTrue();
            assertThat(line.getSelectedLotCatalogId()).isNull();
            assertThat(line.getSelectedLotCatalogCode()).isNull();
            assertThat(line.getLotId()).isNull();
            assertThat(line.getLotCode()).isNull();
            assertThat(line.getRefId()).isEqualTo(10L);
            assertThat(line.getRefHeaderCode()).isEqualTo(header.getCode());
        });
    }

    private RequestContext expiryContext() {
        RequestContext context = mock(RequestContext.class);
        when(context.getCompanyId()).thenReturn(137L);
        when(context.getRequestTime()).thenReturn(Instant.parse("2026-10-10T05:00:00Z"));
        return context;
    }

    private InvHeaderDTO expiryHeader(boolean auto, Instant documentDate) {
        return InvHeaderDTO.builder().code("GR-PO-EXPIRY").transaction("GR").transType("GR-PO")
                .transCode("IN001").syncAuto(auto).documentDate(documentDate).build();
    }

    private JsonObject expiryRow() {
        return new JsonObject().put("id", 10L).put("itemId", 20L).put("quantity", new BigDecimal("2"))
                .put("unitCost", new BigDecimal("10")).put("totalAmount", new BigDecimal("20"));
    }

    private static class TestHandler extends GrSyncHandler {
        final GrPoRefService refs;
        final InvHeaderRepo headers = mock(InvHeaderRepo.class);
        final MdInventoryCatalog itemLookup = mock(MdInventoryCatalog.class);
        final ItemSharedService history = mock(ItemSharedService.class);
        final CalculationHandlerFactory factory = mock(CalculationHandlerFactory.class);
        final InvAccountingService accounting = mock(InvAccountingService.class);
        final ItemDTO item = ItemDTO.builder().id(20L).code("ITEM").unit("KG").status(1)
                .expiryManaged(false).expiryPolicyVersion(1L).build();
        HeaderRequest saved;
        int glCalls;

        TestHandler() {
            this(mock(GrPoRefService.class));
        }

        private TestHandler(GrPoRefService refs) {
            super(refs);
            this.refs = refs;
            invHeaderRepo = headers;
            supportService = mock(SupportService.class);
            mdCatalog = itemLookup;
            executeErpMdService = mock(ExecuteErpMdService.class);
            accountUsageValidator = mock(AccountUsageValidator.class);
            invAccountingService = accounting;
            coElementService = mock(CoElementService.class);
            when(mdCatalog.itemsWithExchangesByIds(any(), any())).thenReturn(Map.of(20L, item));
            when(factory.calculateSync(any(), eq("GR"), any(), eq(false)))
                    .thenReturn(Map.of("status", "success"));
        }

        @Override
        protected GrPoExpirySnapshotService sourceExpiry() {
            return new GrPoExpirySnapshotService(history);
        }

        @Override
        protected LotAssignmentPolicyService lotPolicy() {
            LotAssignmentPolicyService policy = mock(LotAssignmentPolicyService.class);
            when(policy.prepareDraftCatalogs(any(), any(), any(), eq(true)))
                    .thenReturn(LotAssignmentPolicyService.ReceiptCatalogs.empty());
            return policy;
        }

        @Override
        protected void lockExpiryItems(RequestContext context, Set<Long> ids) {
        }

        @Override protected Map<Long, ItemDTO> validateTransactionIds(
                RequestContext context, List<InvTransactionDTO> rows, String headerCode
        ) { return mdCatalog.itemsWithExchangesByIds(context, Set.of(20L)); }
        @Override protected CalculationHandlerFactory getCalculationHandlerFactory() { return factory; }
        @Override protected void saveBatchAll(RequestContext context, HeaderRequest request) { saved = request; }
        @Override protected void syncErpGL(RequestContext context, InvHeaderDTO header,
                List<InvAccountingDTO> accounts, List<CoElement> elements, Set<String> codes) { glCalls++; }
    }
}
