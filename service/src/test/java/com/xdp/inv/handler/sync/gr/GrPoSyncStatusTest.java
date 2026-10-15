package com.xdp.inv.handler.sync.gr;

import com.xdp.inv.config.JsonObjectConfig;
import com.xdp.inv.handler.sync_calculation.CalculationHandlerFactory;
import com.xdp.inv.model.CoElement;
import com.xdp.inv.repository.InvHeaderRepo;
import com.xdp.inv.service.*;
import com.xdp.inv.service.external.ExecuteErpMdService;
import com.xdp.inv.service.support.SupportService;
import com.xdp.lib.dto.RequestContext;
import com.xdp.lib.exceptions.BusinessException;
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
import java.util.Set;
import java.util.stream.Stream;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

/** Kiểm tra routing thực tế; chỉ thay biên lưu DB, master data và gửi GL. */
class GrPoSyncStatusTest {
    @BeforeAll
    static void configureSourceDateMapping() {
        // Unit test không khởi tạo Spring; dùng đúng codec runtime để đọc expiryDate dạng YYYY-MM-DD.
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
            assertThat(policy.get("managed")).isEqualTo(false);
            assertThat(policy.get("method")).isNull();
            assertThat(policy.get("days")).isNull();
            assertThat(policy.get("policyVersion")).isEqualTo(1L);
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
            row.put("expiryDate", "2026-10-31");
        }
        row.put("data", Map.of(ReceiptExpiryPolicy.KEY, Map.of("managed", false, "days", 999)));

        assertThat(handler.processSync(context, header, new JsonArray().add(row)))
                .containsEntry("status", "success");

        InvTransactionDTO receipt = header.getTransactions().getFirst();
        LocalDate expected = ExpiryCalculationMethod.TRANSACTION_DATE.equals(method)
                ? LocalDate.of(2026, 11, 9) : LocalDate.of(2026, 10, 31);
        assertThat(receipt.getExpiredAt()).isEqualTo(ExpiryDates.boundary(expected));
        assertThat(ReceiptExpiryPolicy.snapshot(receipt).get("managed")).isEqualTo(true);
        assertThat(ReceiptExpiryPolicy.snapshot(receipt).get("method")).isEqualTo(method);
        assertThat(ReceiptExpiryPolicy.snapshot(receipt).get("policyVersion")).isEqualTo(1L);
        assertThat(ReceiptExpiryPolicy.snapshot(receipt).get("frozen")).isEqualTo(auto);
        assertThat(handler.item.getExpiryPolicyVersion()).isEqualTo(version);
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
                Arguments.of(auto, ExpiryCalculationMethod.MANUAL, null, ValidationCode.lot_master_expiry_required)));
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
        final CalculationHandlerFactory factory = mock(CalculationHandlerFactory.class);
        final InvAccountingService accounting = mock(InvAccountingService.class);
        final ItemDTO item = ItemDTO.builder().id(20L).code("ITEM").unit("KG").status(1)
                .expiryManaged(false).expiryPolicyVersion(1L).build();
        HeaderRequest saved;
        int glCalls;

        TestHandler() {
            super(mock(GrPoRefService.class));
            invHeaderRepo = mock(InvHeaderRepo.class);
            supportService = mock(SupportService.class);
            itemService = mock(ItemService.class);
            executeErpMdService = mock(ExecuteErpMdService.class);
            accountUsageValidator = mock(AccountUsageValidator.class);
            invAccountingService = accounting;
            coElementService = mock(CoElementService.class);
            when(itemService.findMapByIds(any(), any())).thenReturn(Map.of(20L, item));
            when(factory.calculateSync(any(), eq("GR"), any(), eq(false)))
                    .thenReturn(Map.of("status", "success"));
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

        @Override protected Map<Long, ItemDTO> validateTransactionIds(RequestContext context, List<InvTransactionDTO> rows) { return itemService.findMapByIds(context, Set.of(20L)); }
        @Override protected CalculationHandlerFactory getCalculationHandlerFactory() { return factory; }
        @Override protected void saveBatchAll(RequestContext context, HeaderRequest request) { saved = request; }
        @Override protected void syncErpGL(RequestContext context, InvHeaderDTO header,
                List<InvAccountingDTO> accounts, List<CoElement> elements, Set<String> codes) { glCalls++; }
    }
}
