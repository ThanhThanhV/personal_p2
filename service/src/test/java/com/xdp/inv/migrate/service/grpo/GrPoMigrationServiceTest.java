package com.xdp.inv.migrate.service.grpo;

import com.xdp.inv.service.stock.StockCatalogTestFixture;
import com.xdp.inv.migrate.service.grpo.GrPoMigrationService;

import com.xdp.inv.migrate.dto.gr.GrAdjustRowRequest;
import com.xdp.inv.migrate.dto.grpo.GrPoResyncRequest;

import com.xdp.inv.service.AccountUsageValidator;
import com.xdp.inv.service.LogSyncDataService;
import com.xdp.inv.model.LogSyncData;
import com.xdp.inv.service.PoReceivingBalanceService;
import com.xdp.inv.service.RedisLockService;
import com.xdp.inv.service.external.ExecuteErpMdService;
import com.xdp.lib.dto.RequestContext;
import com.xdp.lib.exceptions.BusinessException;
import com.xdp.inv.service.ReceiptExpiryPolicy;
import com.xdp.scm_inv.sdk.dto.InvTransactionDTO;
import com.xdp.md.sdk.dto.ItemDTO;
import com.xdp.inv.integration.MdInventoryCatalog;
import com.xdp.md.sdk.shared.CategorySharedService;
import com.xdp.md.sdk.shared.ItemSharedService;
import com.xdp.md.sdk.shared.SiteSharedService;
import com.xdp.md.sdk.shared.WarehouseSharedService;
import com.xdp.md.sdk.shared.WarehouseLocationSharedService;
import com.xdp.scm_inv.sdk.utils.ApplicationConstants.ExpiryCalculationMethod;
import com.xdp.scm_inv.sdk.utils.ExpiryDates;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;

import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.math.BigDecimal;
import java.time.Instant;
import java.util.Date;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.verifyNoMoreInteractions;
import static org.mockito.ArgumentMatchers.anyMap;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.contains;
import static org.mockito.ArgumentMatchers.argThat;

class GrPoMigrationServiceTest {

    @Test
    void usageDiagnosticsUseOneInventoryQueryAndBatchMdAndOnlyMissingPoReferences() {
        RequestContext context = RequestContext.of(137L, "tester");
        ItemSharedService items = mock(ItemSharedService.class);
        MdInventoryCatalog catalog = new MdInventoryCatalog(mock(CategorySharedService.class), items,
                mock(SiteSharedService.class), mock(WarehouseSharedService.class),
                mock(WarehouseLocationSharedService.class));
        service = new GrPoMigrationService(jdbcTemplate, mock(ExecuteErpMdService.class),
                mock(PoReceivingBalanceService.class), mock(RedisLockService.class), mock(AccountUsageValidator.class),
                logSyncDataService, referenceSupport, null, null, null, catalog);
        Map<String, Object> first = new HashMap<>(Map.of("gr_code", "GR-1", "id", 1L,
                "item_id", 10L, "quantity", new BigDecimal("12"), "unit", "EA", "ref_id", 101L,
                "lot_present", 20L, "lot_code", "LOT-1", "lot_quantity", new BigDecimal("12"),
                "lot_available", new BigDecimal("6")));
        first.put("warehouse_present", 30L);
        first.put("warehouse_available", new BigDecimal("8.123456789012"));
        first.put("warehouse_on_hand", new BigDecimal("10"));
        first.put("site_present", 40L);
        first.put("site_available", new BigDecimal("9"));
        Map<String, Object> second = Map.of("gr_code", "GR-2", "id", 2L, "item_id", 10L,
                "quantity", BigDecimal.ZERO, "unit", "EA", "ref_id", 102L);
        Map<String, Object> third = Map.of("gr_code", "GR-2", "id", 3L, "item_id", 10L,
                "quantity", new BigDecimal("3"), "unit", "EA", "ref_id", 103L);
        when(jdbcTemplate.queryForList(contains("grpo_usage_details"), anyMap()))
                .thenReturn(List.of(first, second, third));
        when(items.findMapByIds(137L, "tester", Set.of(10L))).thenReturn(Map.of(10L,
                ItemDTO.builder().id(10L).code("MD-10").build()));
        when(referenceSupport.sourceLinesByIds(context, Set.of(103L))).thenReturn(Map.of(103L,
                Map.of("id", 103L, "quantity", BigDecimal.ONE, "unit", "BOX")));

        Map<String, List<Map<String, Object>>> result = ReflectionTestUtils.invokeMethod(service,
                "getBusinessUsageDetails", context, Set.of("GR-1", "GR-2"),
                List.of(Map.of("id", 101L, "quantity", new BigDecimal("2"), "unit", "BOX"),
                        Map.of("id", 102L, "quantity", BigDecimal.ONE, "unit", "EA")), "COMPANY");

        assertEquals("MD-10", result.get("GR-1").getFirst().get("itemCode"));
        assertEquals(new BigDecimal("1"), result.get("GR-1").getFirst().get("lotAvailableInPoUnit"));
        assertEquals(new BigDecimal("1"), result.get("GR-1").getFirst().get("lotUsedInPoUnit"));
        assertEquals(new BigDecimal("8.123456789012"), result.get("GR-1").getFirst().get("warehouseAvailable"));
        assertEquals(false, result.get("GR-2").getFirst().get("isLotUsed"));
        assertEquals(BigDecimal.ZERO, result.get("GR-2").getFirst().get("syncedQuantity"));
        assertEquals("BOX", result.get("GR-2").get(1).get("poUnit"));
        verify(items).findMapByIds(137L, "tester", Set.of(10L));
        verify(referenceSupport).sourceLinesByIds(context, Set.of(103L));
        verifyNoMoreInteractions(items, referenceSupport);
        verify(jdbcTemplate).queryForList(argThat(sql ->
                sql.contains("grpo_usage_details") && !sql.contains("scm_inv_service.item ")), anyMap());
    }

    @Test
    void newReceiptMigrationCapturesServerPolicyAndNeverUsesShelfLifeOrSourceSnapshot() {
        Instant date = Instant.parse("2026-10-10T05:00:00Z");
        RequestContext context = mock(RequestContext.class);
        when(context.getRequestTime()).thenReturn(date);
        ItemDTO item = ItemDTO.builder().id(10L).expiryManaged(true).expiryPolicyVersion(7L)
                .expiryCalculationMethod(ExpiryCalculationMethod.TRANSACTION_DATE).expiryDays(60).shelfLife(3).build();
        InvTransactionDTO line = GrPoMigrationService.prepareReceiptExpiry(context, date,
                Map.of("data", Map.of("expiryPolicy", Map.of("kind", "LEGACY_PRESERVED"))), item);
        assertEquals(ExpiryDates.calculate(date, 60), line.getExpiredAt());
        assertEquals(7L, ReceiptExpiryPolicy.snapshot(line).get("expiryPolicyVersion"));
        assertEquals(ReceiptExpiryPolicy.ITEM_POLICY, ReceiptExpiryPolicy.snapshot(line).get("kind"));
        assertDoesNotThrow(() -> ReceiptExpiryPolicy.validateStored(line, date));
        verifyNoInteractions(jdbcTemplate, referenceSupport);
    }

    @Test
    void adjustmentRefreshesDraftSnapshotAndKeepsOtherStoredDataBeforeAnyWrite() {
        Instant date = Instant.parse("2026-10-10T05:00:00Z");
        RequestContext context = mock(RequestContext.class);
        when(context.getRequestTime()).thenReturn(date);
        ItemDTO item = ItemDTO.builder().id(10L).expiryManaged(true).expiryPolicyVersion(1L)
                .expiryCalculationMethod(ExpiryCalculationMethod.TRANSACTION_DATE).expiryDays(30).build();
        InvTransactionDTO stored = GrPoMigrationService.prepareReceiptExpiry(context, date, Map.of(), item);
        stored.getData().put("serialPolicy", Map.of("required", true));
        item.setExpiryDays(60);
        item.setExpiryPolicyVersion(2L);
        InvTransactionDTO draft = GrPoMigrationService.prepareReceiptExpiry(context, date, Map.of(), item, stored, false);
        assertEquals(ExpiryDates.calculate(date, 60), draft.getExpiredAt());
        assertEquals(false, ReceiptExpiryPolicy.snapshot(draft).get("frozen"));
        assertEquals(Map.of("required", true), draft.getData().get("serialPolicy"));
        assertEquals(1L, ReceiptExpiryPolicy.snapshot(stored).get("expiryPolicyVersion"));
        assertEquals(ExpiryDates.calculate(date, 30), stored.getExpiredAt());
        verifyNoInteractions(jdbcTemplate, referenceSupport);
    }

    @Test
    void migrationRejectsInvalidCurrentConfigMissingBaseDateAndExpiredReceipts() {
        Instant date = Instant.parse("2026-10-10T05:00:00Z");
        RequestContext context = mock(RequestContext.class);
        when(context.getRequestTime()).thenReturn(date);
        ItemDTO item = ItemDTO.builder().id(10L).expiryManaged(null).expiryPolicyVersion(null).build();
        assertThrows(BusinessException.class,
                () -> GrPoMigrationService.prepareReceiptExpiry(context, date, Map.of(), item));
        item.setExpiryManaged(false);
        item.setExpiryPolicyVersion(1L);
        assertThrows(BusinessException.class,
                () -> GrPoMigrationService.prepareReceiptExpiry(context, null, Map.of(), item));
        assertThrows(BusinessException.class, () -> GrPoMigrationService.prepareReceiptExpiry(context, date,
                Map.of("expired_at", Date.from(date.minusSeconds(1))), item));
        verifyNoInteractions(jdbcTemplate, referenceSupport);
    }

    private GrPoMigrationService service;
    private NamedParameterJdbcTemplate jdbcTemplate;
    private LogSyncDataService logSyncDataService;
    private GrPoMigrationReferenceSupport referenceSupport;
    private Method validateBusiness;
    private Map<Long, Object> itemMap;

    @BeforeEach
    void setUp() throws Exception {
        jdbcTemplate = mock(NamedParameterJdbcTemplate.class);
        logSyncDataService = mock(LogSyncDataService.class);
        referenceSupport = mock(GrPoMigrationReferenceSupport.class);
        service = new GrPoMigrationService(
                jdbcTemplate,
                mock(ExecuteErpMdService.class),
                mock(PoReceivingBalanceService.class),
                mock(RedisLockService.class),
                mock(AccountUsageValidator.class), logSyncDataService, referenceSupport, null, null, null, StockCatalogTestFixture.emptyCatalog());

        validateBusiness = GrPoMigrationService.class.getDeclaredMethod(
                "validateBusinessInMemory", Map.class, List.class, Map.class, Map.class, Map.class, Set.class);
        validateBusiness.setAccessible(true);

        Class<?> itemMetaClass = Class.forName(GrPoMigrationService.class.getName() + "$ItemMeta");
        var constructor = itemMetaClass.getDeclaredConstructor();
        constructor.setAccessible(true);
        Object itemMeta = constructor.newInstance();
        setField(itemMeta, "id", 10L);
        setField(itemMeta, "code", "ITEM-10");
        setField(itemMeta, "unit", "EA");
        setField(itemMeta, "accountId", "1561");
        itemMap = Map.of(10L, itemMeta);
    }

    @Test
    void blocksDuplicateSourceHeadersAndPersistsDetailedFailureLog() {
        RequestContext context = RequestContext.of(137L, "tester");
        String code = "GR-PO-2026-09-30-000004";
        IllegalStateException failure = assertThrows(IllegalStateException.class,
                () -> service.validateUniqueSourceHeaders(context, List.of(
                        Map.of("id", 1L, "code", code), Map.of("id", 2L, "code", code))));
        assertTrue(failure.getMessage().contains("source_header_ids=[1, 2]"));
        ArgumentCaptor<LogSyncData> log = ArgumentCaptor.forClass(LogSyncData.class);
        verify(logSyncDataService).saveLog(log.capture());
        assertEquals(code, log.getValue().getCode());
        assertEquals(137L, log.getValue().getCompanyId());
        assertEquals("GR-PO", log.getValue().getType());
        assertEquals("FAILED", log.getValue().getState());
        assertTrue(log.getValue().getMessageError().contains("application=scm-po-service"));
        org.mockito.Mockito.verifyNoInteractions(jdbcTemplate);
    }

    @Test
    void acceptsDistinctSourceCodesWithoutFailureLogs() {
        service.validateUniqueSourceHeaders(RequestContext.of(137L, "tester"), List.of(
                Map.of("id", 1L, "code", "GR-01"), Map.of("id", 2L, "code", "GR-02")));
        org.mockito.Mockito.verifyNoInteractions(logSyncDataService, jdbcTemplate);
    }

    @Test
    void rejectsTransactionWhenUnitCostIsNull() throws Exception {
        List<String> errors = validate(transaction(null));

        assertTrue(errors.stream().anyMatch(error -> error.contains("unit cost is required")));
    }

    @Test
    void rejectsHeaderWithoutAnyTransaction() throws Exception {
        List<String> errors = validate(validHeader(), List.of(), itemMap, validCoaMap(),
                Set.of("1561", "3311"));

        assertTrue(errors.stream().anyMatch(error -> error.contains("at least one GR transaction")));
    }

    @Test
    void rejectsHeaderWithoutBusinessDate() throws Exception {
        Map<String, Object> header = validHeader();
        header.remove("document_date");
        header.remove("trans_date");

        List<String> errors = validate(header, List.of(transaction(BigDecimal.ONE)), itemMap,
                validCoaMap(), Set.of("1561", "3311"));

        assertTrue(errors.stream().anyMatch(error -> error.contains("document date or transaction date")));
    }

    @Test
    void rejectsMissingInventoryDebitAccountInsteadOfFallingBack() throws Exception {
        Object item = itemMap.get(10L);
        setField(item, "accountId", null);

        List<String> errors = validate(transaction(BigDecimal.ONE));

        assertTrue(errors.stream().anyMatch(error -> error.contains("inventory debit account is required")));
    }

    @Test
    void rejectsNonPostableCreditAccount() throws Exception {
        List<String> errors = validate(validHeader(), List.of(transaction(BigDecimal.ONE)), itemMap,
                validCoaMap(), Set.of("1561"));

        assertTrue(errors.stream().anyMatch(error -> error.contains("credit account '3311' is not an active posting account")));
    }

    @Test
    void rejectsHeaderTotalDifferentFromActiveTransactionTotal() throws Exception {
        Map<String, Object> header = validHeader();
        header.put("total_amount", new BigDecimal("99"));

        List<String> errors = validate(header, List.of(transaction(BigDecimal.TEN)), itemMap,
                validCoaMap(), Set.of("1561", "3311"));

        assertTrue(errors.stream().anyMatch(error -> error.contains("Header total amount mismatch")));
    }

    @Test
    void warehouseHistoryKeepsAllocationSnapshotAndAlwaysUsesWarehouseLevel() throws Exception {
        Class<?> stateClass = Class.forName(GrPoMigrationService.class.getName() + "$ItemWarehouseState");
        var constructor = stateClass.getDeclaredConstructor();
        constructor.setAccessible(true);
        Object state = constructor.newInstance();
        setField(state, "id", 99L);
        setField(state, "available", new BigDecimal("8"));
        setField(state, "onHand", new BigDecimal("10"));
        setField(state, "allocated", new BigDecimal("2"));
        setField(state, "allocatedSo", new BigDecimal("1.25"));
        setField(state, "allocatedGi", new BigDecimal("0.75"));
        Method method = GrPoMigrationService.class.getDeclaredMethod(
                "buildWarehouseHistoryParameters", List.class, Long.class, String.class, Instant.class,
                stateClass, Map.class, Long.class, Long.class, Long.class, Long.class,
                Class.forName(GrPoMigrationService.class.getName() + "$ItemMeta"),
                BigDecimal.class, Date.class, String.class);
        method.setAccessible(true);
        List<MapSqlParameterSource> rows = new ArrayList<>();
        Map<String, Object> tx = transaction(BigDecimal.ONE);
        tx.put("location_id", 777L); // PO location không được biến thành bucket vị trí INV.

        method.invoke(service, rows, 1L, "tester", Instant.parse("2026-08-29T00:00:00Z"),
                state, tx, 20L, 10L, 30L, 40L, itemMap.get(10L), BigDecimal.ONE,
                Date.from(Instant.parse("2026-08-29T00:00:00Z")), "{}");

        MapSqlParameterSource row = rows.getFirst();
        assertEquals(new BigDecimal("2"), row.getValue("allocated"));
        assertEquals(new BigDecimal("1.25"), row.getValue("allocatedSo"));
        assertEquals(new BigDecimal("0.75"), row.getValue("allocatedGi"));
        assertEquals(null, row.getValue("locationId"));
        assertEquals("warehouse", row.getValue("locationType"));
    }

    @Test
    void buildsStableTenantScopedGrPoMigrationLockKey() {
        assertEquals("lock:migration:gr-po:company:137",
                RedisLockService.LockKeyBuilder.grPoMigration(137L));
    }

    @Test
    void accountingUsesConfiguredDebitAndCreditWithEqualAmount() throws Exception {
        Method method = GrPoMigrationService.class.getDeclaredMethod(
                "buildAccountingParameters", List.class, Long.class, String.class, RequestContext.class,
                Long.class, Class.forName(GrPoMigrationService.class.getName() + "$ItemMeta"),
                String.class, Long.class, Long.class, BigDecimal.class);
        method.setAccessible(true);
        List<MapSqlParameterSource> rows = new ArrayList<>();

        method.invoke(service, rows, 137L, "tester", RequestContext.of(137L, "tester"),
                500L, itemMap.get(10L), "3311", 100L, 200L, new BigDecimal("250.50"));

        assertEquals(2, rows.size());
        assertEquals("DEBIT", rows.get(0).getValue("type"));
        assertEquals("1561", rows.get(0).getValue("accounting"));
        assertEquals("CREDIT", rows.get(1).getValue("type"));
        assertEquals("3311", rows.get(1).getValue("accounting"));
        assertEquals(new BigDecimal("250.50"), rows.get(0).getValue("amount"));
        assertEquals(rows.get(0).getValue("amount"), rows.get(1).getValue("amount"));
    }

    @Test
    void accountingPairValidationRejectsMissingCredit() {
        when(jdbcTemplate.queryForList(anyString(), anyMap())).thenReturn(List.of(Map.of(
                "inv_transaction_id", 500L,
                "total_amount", new BigDecimal("250.50"),
                "accounting_count", 1L,
                "debit_count", 1L,
                "credit_count", 0L,
                "debit_amount", new BigDecimal("250.50"),
                "invalid_account_count", 0L)));

        IllegalStateException exception = assertThrows(IllegalStateException.class,
                () -> service.validateAccountingPairs(RequestContext.of(137L, "tester"), Set.of(500L), "test"));

        assertTrue(exception.getMessage().contains("đúng 1 DEBIT và 1 CREDIT"));
    }

    @Test
    void accountingPairValidationRejectsUnequalMoney() {
        when(jdbcTemplate.queryForList(anyString(), anyMap())).thenReturn(List.of(Map.of(
                "inv_transaction_id", 500L,
                "total_amount", new BigDecimal("250.50"),
                "accounting_count", 2L,
                "debit_count", 1L,
                "credit_count", 1L,
                "debit_amount", new BigDecimal("250.50"),
                "credit_amount", new BigDecimal("240.00"),
                "invalid_account_count", 0L)));

        IllegalStateException exception = assertThrows(IllegalStateException.class,
                () -> service.validateAccountingPairs(RequestContext.of(137L, "tester"), Set.of(500L), "test"));

        assertTrue(exception.getMessage().contains("lệch tiền"));
    }

    @Test
    void accountingPairValidationAcceptsBalancedPair() {
        when(jdbcTemplate.queryForList(anyString(), anyMap())).thenReturn(List.of(Map.of(
                "inv_transaction_id", 500L,
                "total_amount", new BigDecimal("250.50"),
                "accounting_count", 2L,
                "debit_count", 1L,
                "credit_count", 1L,
                "debit_amount", new BigDecimal("250.50"),
                "credit_amount", new BigDecimal("250.50"),
                "invalid_account_count", 0L)));

        service.validateAccountingPairs(RequestContext.of(137L, "tester"), Set.of(500L), "test");
    }

    @Test
    void downstreamBarrierReturnsDetailedDocumentInformationForAnyMovement() {
        when(jdbcTemplate.queryForList(anyString(), anyMap())).thenReturn(List.of(Map.of(
                "source_transaction_id", 500L,
                "document_code", "ADJ-IN-0001",
                "document_type", "ADJ",
                "movement_date", "2026-08-29",
                "command", "INCREASE",
                "quantity", new BigDecimal("2"),
                "item_id", 10L,
                "item_site_id", 20L,
                "warehouse_id", 30L)));

        List<String> errors = service.findUnsafeDownstreamMovements(137L, Set.of(500L));

        assertEquals(1, errors.size());
        assertTrue(errors.getFirst().contains("ADJ-IN-0001"));
        assertTrue(errors.getFirst().contains("biến động=INCREASE"));
        assertTrue(errors.getFirst().contains("số lượng=2"));
    }

    @Test
    void grPoAdjustRejectsWhenPoAndInventoryAreIdentical() {
        IllegalStateException exception = assertThrows(IllegalStateException.class,
                () -> service.requirePoAdjustmentDifference("GR-PO-001", false));

        assertTrue(exception.getMessage().contains("nguồn PO và dữ liệu Kho đang hoàn toàn giống nhau"));
        assertTrue(exception.getMessage().contains("điều chỉnh và duyệt nguồn PO trước"));
    }

    @Test
    void dryRunOfManualSourceNeverCallsRuntimeSyncOrWritesStock() throws Exception {
        Class<?> metaClass = Class.forName(GrPoMigrationService.class.getName() + "$SyncMetadata");
        Class<?> batchClass = Class.forName(GrPoMigrationService.class.getName() + "$BatchParameterSources");
        var metaConstructor = metaClass.getDeclaredConstructor();
        metaConstructor.setAccessible(true);
        Object meta = metaConstructor.newInstance();
        setField(meta, "existingInvHeaders", Set.of());
        var batchConstructor = batchClass.getDeclaredConstructor();
        batchConstructor.setAccessible(true);
        Object batch = batchConstructor.newInstance();
        Method method = GrPoMigrationService.class.getDeclaredMethod("syncSingleBusiness", RequestContext.class,
                Long.class, Map.class, List.class, metaClass, String.class, Date.class, batchClass, List.class, boolean.class);
        method.setAccessible(true);
        List<Map<String, Object>> details = new ArrayList<>();
        assertEquals("success", method.invoke(service, RequestContext.of(137L, "tester"), 137L,
                Map.of("id", 10L, "code", "GR-01", "sync_auto", false), List.of(), meta, "SITE",
                new Date(), batch, details, false));
        assertEquals(false, details.getFirst().get("syncAuto"));
        org.mockito.Mockito.verifyNoInteractions(referenceSupport, jdbcTemplate, logSyncDataService);
        for (String fieldName : List.of("headerInserts", "txInserts", "lotMasterInserts", "refUsageInserts")) {
            Field field = batchClass.getDeclaredField(fieldName);
            field.setAccessible(true);
            assertTrue(((List<?>) field.get(batch)).isEmpty());
        }
    }

    @Test
    void sourceQueryOnlyLoadsActivePoTransactions() throws Exception {
        when(jdbcTemplate.queryForList(anyString(), anyMap())).thenReturn(List.of());
        Method method = GrPoMigrationService.class.getDeclaredMethod(
                "queryGrTransactions", Long.class, List.class);
        method.setAccessible(true);

        method.invoke(service, 137L, List.of(10L));

        verify(referenceSupport).sourceLines(137L, List.of(10L));
        org.mockito.Mockito.verifyNoInteractions(jdbcTemplate);

    }

    @Test
    void syncCandidateQueryIgnoresPoMarkerAndRequiresMissingInventoryCode() throws Exception {
        when(jdbcTemplate.queryForList(anyString(), anyMap())).thenReturn(List.of());
        Method method = GrPoMigrationService.class.getDeclaredMethod(
                "queryUnsyncedGrHeadersByCodes", Long.class, List.class);
        method.setAccessible(true);

        method.invoke(service, 137L, List.of("GR-PO-001"));

        verify(referenceSupport).sourceHeaders(137L, List.of("GR-PO-001"));
        ArgumentCaptor<String> sql = ArgumentCaptor.forClass(String.class);
        verify(jdbcTemplate).queryForList(sql.capture(), anyMap(), org.mockito.ArgumentMatchers.eq(String.class));
        assertTrue(sql.getValue().contains("company_id = :companyId"));
        assertTrue(sql.getValue().contains("application = :sourceApplication"));
        assertFalse(sql.getValue().contains("scm_po_service"));

    }

    @Test
    void schemaPreflightNeverRunsRuntimeDdl() {
        when(jdbcTemplate.queryForObject(anyString(), anyMap(), org.mockito.ArgumentMatchers.eq(Boolean.class)))
                .thenReturn(true);

        service.verifySchema();

        ArgumentCaptor<String> sql = ArgumentCaptor.forClass(String.class);
        verify(jdbcTemplate).queryForObject(sql.capture(), anyMap(),
                org.mockito.ArgumentMatchers.eq(Boolean.class));
        assertTrue(sql.getValue().contains("information_schema.columns"));
        assertFalse(sql.getValue().toUpperCase().contains("ALTER TABLE"));
    }

    @Test
    void acceptsTransactionWhenUnitCostIsPresent() throws Exception {
        List<String> errors = validate(transaction(BigDecimal.ZERO));

        assertFalse(errors.stream().anyMatch(error -> error.contains("unit cost")));
    }

    @Test
    void validatesNonTaxAmountUsingUnitCost() throws Exception {
        Map<String, Object> transaction = transaction(new BigDecimal("12.50"));
        transaction.put("quantity", new BigDecimal("2"));
        transaction.put("total_amount", new BigDecimal("24.99"));

        List<String> errors = validate(transaction);

        assertTrue(errors.stream().anyMatch(error -> error.contains("total amount mismatch")));
    }

    @Test
    void validatesTaxAmountUsingFinalUnitCostAndTotalAmount() throws Exception {
        Map<String, Object> transaction = transaction(new BigDecimal("10"));
        transaction.put("final_unit_cost", new BigDecimal("11"));
        transaction.put("quantity", new BigDecimal("2"));
        transaction.put("total_amount", new BigDecimal("22"));

        List<String> errors = validate(transaction);

        assertFalse(errors.stream().anyMatch(error -> error.contains("total amount")));
    }

    @Test
    void keepsUnitCostWhenBothCostsExistAndUnitCostMatchesTotalAmount() throws Exception {
        Map<String, Object> transaction = transaction(new BigDecimal("10"));
        transaction.put("final_unit_cost", new BigDecimal("11"));
        transaction.put("quantity", new BigDecimal("2"));
        transaction.put("total_amount", new BigDecimal("20"));

        List<String> errors = validate(transaction);

        assertFalse(errors.stream().anyMatch(error -> error.contains("total amount")));
    }

    @Test
    void validatesDiscountedTransactionUsingFinalUnitCostFallback() throws Exception {
        Map<String, Object> transaction = transaction(new BigDecimal("27000"));
        transaction.put("final_unit_cost", new BigDecimal("25000.00011"));
        transaction.put("quantity", BigDecimal.ONE);
        transaction.put("total_amount", new BigDecimal("25000.00011"));

        List<String> errors = validate(transaction);

        assertFalse(errors.stream().anyMatch(error -> error.contains("total amount")));
    }

    @Test
    void rejectsTaxAmountMismatch() throws Exception {
        Map<String, Object> transaction = transaction(new BigDecimal("10"));
        transaction.put("final_unit_cost", new BigDecimal("11"));
        transaction.put("quantity", new BigDecimal("2"));
        transaction.put("total_amount", new BigDecimal("21.99"));

        List<String> errors = validate(transaction);

        assertTrue(errors.stream().anyMatch(error -> error.contains("total amount mismatch")));
    }

    @Test
    void calculatesWeightedAverageCostForIncomingStock() {
        BigDecimal averageCost = service.calculateIncomingAverageCost(
                new BigDecimal("10"),
                new BigDecimal("100"),
                new BigDecimal("5"),
                new BigDecimal("130"));

        assertEquals(0, new BigDecimal("110").compareTo(averageCost));
    }

    @Test
    void acceptsZeroUnitCostInAverageCostCalculation() {
        BigDecimal averageCost = service.calculateIncomingAverageCost(
                new BigDecimal("10"),
                new BigDecimal("100"),
                new BigDecimal("5"),
                BigDecimal.ZERO);

        assertEquals(0, new BigDecimal("66.66666666666666666666666666666667").compareTo(averageCost));
    }

    @Test
    void lotTransactionMigrationPersistsReferencesAndCostSnapshot() {
        String sql = GrPoMigrationService.LOT_TRANSACTION_INSERT_SQL;

        assertTrue(sql.contains("inv_header_id"));
        assertTrue(sql.contains("inv_transaction_id"));
        assertTrue(sql.contains("item_id"));
        assertTrue(sql.contains("site_id"));
        assertTrue(sql.contains("warehouse_id"));
        assertTrue(sql.contains("quantity"));
        assertTrue(sql.contains("unit"));
        assertTrue(sql.contains("unit_cost"));
        assertTrue(sql.contains("unit_cost_at_time"));
        assertTrue(sql.contains("trans_code"));
    }

    @Test
    void lotTransactionMigrationBuildsResolvedValues() throws Exception {
        Class<?> itemMetaClass = Class.forName(GrPoMigrationService.class.getName() + "$ItemMeta");
        Object item = itemMap.get(10L);
        Method method = GrPoMigrationService.class.getDeclaredMethod(
                "buildLotTransactionParameters",
                List.class, Long.class, String.class, RequestContext.class,
                Long.class, Long.class, Long.class, Long.class, Long.class,
                Long.class, Long.class, String.class, BigDecimal.class,
                BigDecimal.class, String.class, itemMetaClass);
        method.setAccessible(true);
        List<MapSqlParameterSource> rows = new ArrayList<>();

        method.invoke(service, rows, 1L, "migrate", RequestContext.of(1L, "migrate"),
                40L, 50L, 60L, 10L, 20L, 30L, null, "warehouse",
                new BigDecimal("3"), new BigDecimal("12.5"), "GR-PO", item);

        MapSqlParameterSource row = rows.getFirst();
        assertEquals(50L, row.getValue("invHeaderId"));
        assertEquals(60L, row.getValue("invTransactionId"));
        assertEquals(10L, row.getValue("itemId"));
        assertEquals(20L, row.getValue("siteId"));
        assertEquals(30L, row.getValue("warehouseId"));
        assertEquals(new BigDecimal("3"), row.getValue("quantity"));
        assertEquals("EA", row.getValue("unit"));
        assertEquals(new BigDecimal("12.5"), row.getValue("unitCost"));
        assertEquals(new BigDecimal("12.5"), row.getValue("unitCostAtTime"));
        assertEquals("GR-PO", row.getValue("transCode"));
    }

    @Test
    void transactionMigrationSuppliesNormalizedQuantityParameters() throws Exception {
        Class<?> itemMetaClass = Class.forName(GrPoMigrationService.class.getName() + "$ItemMeta");
        Object item = itemMap.get(10L);
        Method method = GrPoMigrationService.class.getDeclaredMethod(
                "buildTransactionParameters",
                List.class, Long.class, Long.class, String.class, RequestContext.class,
                Long.class, Long.class, itemMetaClass, Long.class, Map.class, String.class,
                BigDecimal.class, BigDecimal.class, BigDecimal.class, String.class,
                Long.class, Long.class, Long.class);
        method.setAccessible(true);
        List<MapSqlParameterSource> rows = new ArrayList<>();

        method.invoke(service, rows, 60L, 1L, "migrate", RequestContext.of(1L, "migrate"),
                50L, 10L, item, 20L,
                Map.of("id", 70L, "warehouse_id", 30L, "ref_code", "PO-LINE-1"),
                "GR-PO-001", new BigDecimal("3"), new BigDecimal("12.5"),
                new BigDecimal("37.5"), "331", 80L, 90L, 40L);

        MapSqlParameterSource row = rows.getFirst();
        assertEquals(new BigDecimal("3"), row.getValue("quantity"));
        assertEquals(new BigDecimal("3"), row.getValue("baseQuantity"));
        assertEquals("EA", row.getValue("unit"));
        assertEquals("EA", row.getValue("unitBase"));
    }

    @Test
    void generatesGrDocumentNoWithCompactDateAndFiveDigitSequence() {
        String documentNo = service.buildDocumentNo(
                Date.from(Instant.parse("2026-08-18T00:00:00Z")), 42);

        assertEquals("GR-20260818-00042", documentNo);
    }

    @Test
    void rejectsDocumentNoSequenceBeyondFiveDigits() {
        Date receiverDate = Date.from(Instant.parse("2026-08-18T00:00:00Z"));

        assertThrows(IllegalStateException.class,
                () -> service.buildDocumentNo(receiverDate, 100_000));
    }

    @Test
    void assignsStrictlyIncreasingAuditTimeToHistoryRowsInOneBatch() throws Exception {
        Class<?> batchClass = Class.forName(
                GrPoMigrationService.class.getName() + "$BatchParameterSources");
        var constructor = batchClass.getDeclaredConstructor();
        constructor.setAccessible(true);
        Object batch = constructor.newInstance();
        Method nextHistoryAuditTime = batchClass.getDeclaredMethod(
                "nextHistoryAuditTime", Instant.class);
        nextHistoryAuditTime.setAccessible(true);
        Instant requestTime = Instant.parse("2026-08-19T01:02:03Z");

        Instant first = (Instant) nextHistoryAuditTime.invoke(batch, requestTime);
        Instant second = (Instant) nextHistoryAuditTime.invoke(batch, requestTime);
        Instant third = (Instant) nextHistoryAuditTime.invoke(batch, requestTime);

        assertEquals(requestTime, first);
        assertEquals(requestTime.plusMillis(1), second);
        assertEquals(requestTime.plusMillis(2), third);
        assertTrue(first.isBefore(second));
        assertTrue(second.isBefore(third));
    }

    @Test
    @SuppressWarnings("unchecked")
    void loadsMaximumSequenceFromNewAndLegacyDocumentNumbers() throws Exception {
        when(jdbcTemplate.queryForList(contains("SELECT document_no"), anyMap()))
                .thenReturn(List.of(
                        Map.of("document_no", "GR-20260818-00012"),
                        Map.of("document_no", "2026-08-18-00009"),
                        Map.of("document_no", "GR-20260818-00042")));
        Method method = GrPoMigrationService.class.getDeclaredMethod(
                "loadMaxDocSequences", Long.class, Set.class);
        method.setAccessible(true);

        Map<String, Integer> sequences = (Map<String, Integer>) method.invoke(
                service, 1L, Set.of("20260818"));

        assertEquals(42, sequences.get("20260818"));
    }

    @Test
    void rejectsInvalidAverageCostInputs() {
        assertThrows(IllegalArgumentException.class, () -> service.calculateIncomingAverageCost(
                BigDecimal.TEN, BigDecimal.ONE, BigDecimal.ZERO, BigDecimal.ONE));
        assertThrows(IllegalArgumentException.class, () -> service.calculateIncomingAverageCost(
                BigDecimal.TEN, BigDecimal.ONE, BigDecimal.ONE, null));
    }

    @Test
    void replaysHistoryMovementsInOrder() {
        BigDecimal balance = BigDecimal.ZERO;
        balance = service.applyHistoryMovement(balance, new BigDecimal("10"), "INCREASE", "history", 1L);
        balance = service.applyHistoryMovement(balance, new BigDecimal("3"), "DECREASE", "history", 2L);
        balance = service.applyHistoryMovement(balance, new BigDecimal("5"), "INCREASE", "history", 3L);

        assertEquals(0, new BigDecimal("12").compareTo(balance));
        BigDecimal currentBalance = balance;
        assertThrows(IllegalStateException.class,
                () -> service.applyHistoryMovement(currentBalance, BigDecimal.ONE, "UNKNOWN", "history", 4L));
    }

    @Test
    void replaysReceiptIssueCancelIssueAndCancelReceiptCommands() {
        BigDecimal balance = BigDecimal.ZERO;
        balance = service.applyHistoryMovement(balance, new BigDecimal("10"), "INCREASE", "history", 1L); // GR
        balance = service.applyHistoryMovement(balance, new BigDecimal("3"), "DECREASE", "history", 2L);  // GI
        balance = service.applyHistoryMovement(balance, new BigDecimal("3"), "INCREASE", "history", 3L);  // cancel GI
        balance = service.applyHistoryMovement(balance, new BigDecimal("4"), "DECREASE", "history", 4L);  // cancel GR

        assertEquals(0, new BigDecimal("6").compareTo(balance));
    }

    @Test
    void recalculatesWacAfterResyncedReceiptWithoutRounding() {
        BigDecimal firstReceiptCost = service.calculateIncomingAverageCost(
                BigDecimal.ZERO, BigDecimal.ZERO, new BigDecimal("3"), new BigDecimal("100"));
        BigDecimal afterIssueAvailable = service.applyHistoryMovement(
                new BigDecimal("3"), BigDecimal.ONE, "DECREASE", "history", 2L);
        BigDecimal resyncedCost = service.calculateIncomingAverageCost(
                afterIssueAvailable, firstReceiptCost, new BigDecimal("2"), new BigDecimal("101"));

        assertEquals(0, new BigDecimal("100.5").compareTo(resyncedCost));
    }

    @Test
    void resyncRequestDefaultsToDryRun() {
        GrPoResyncRequest request = GrPoResyncRequest.builder().build();

        assertTrue(request.getCheck());
    }

    @Test
    void grPoAdjustRejectsDeleteWhileSourcePoRowIsStillActive() throws Exception {
        Object plan = newSourceReconcilePlan(Set.of(100L));
        GrAdjustRowRequest request = GrAdjustRowRequest.builder()
                .transactionId(200L).sourceTransactionId(100L).delete(true).build();

        validateRequestedChanges(plan, List.of(request),
                Map.of(200L, Map.of("id", 200L, "ref_id", 100L)),
                Map.of(100L, transaction(new BigDecimal("25"))));

        assertTrue(planErrors(plan).stream().anyMatch(error -> error.contains("phải xóa bên PO trước")));
    }

    @Test
    void grPoAdjustRejectsPayloadMoneyDifferentFromPoSource() throws Exception {
        Object plan = newSourceReconcilePlan(Set.of(100L));
        GrAdjustRowRequest request = GrAdjustRowRequest.builder()
                .transactionId(200L).sourceTransactionId(100L)
                .newQuantity(java.math.BigDecimal.ONE)
                .newUnitCost(java.math.BigDecimal.valueOf(99)).build();

        validateRequestedChanges(plan, List.of(request),
                Map.of(200L, Map.of("id", 200L, "ref_id", 100L)),
                Map.of(100L, transaction(new BigDecimal("25"))));

        assertTrue(planErrors(plan).stream().anyMatch(error -> error.contains("lệch đơn giá")));
    }

    private Object newSourceReconcilePlan(Set<Long> changedSourceIds) throws Exception {
        Class<?> type = Class.forName(GrPoMigrationService.class.getName() + "$SourceReconcilePlan");
        var constructor = type.getDeclaredConstructor();
        constructor.setAccessible(true);
        Object plan = constructor.newInstance();
        Field changed = type.getDeclaredField("changedSourceIds");
        changed.setAccessible(true);
        @SuppressWarnings("unchecked")
        Set<Long> values = (Set<Long>) changed.get(plan);
        values.addAll(changedSourceIds);
        return plan;
    }

    private void validateRequestedChanges(
            Object plan, List<GrAdjustRowRequest> requests,
            Map<Long, Map<String, Object>> inventory, Map<Long, Map<String, Object>> source
    ) throws Exception {
        Method method = GrPoMigrationService.class.getDeclaredMethod("validateRequestedChangesAgainstPo",
                plan.getClass(), List.class, List.class, List.class);
        method.setAccessible(true);
        method.invoke(service, plan, requests,
                new ArrayList<>(inventory.values()), new ArrayList<>(source.values()));
    }

    @SuppressWarnings("unchecked")
    private List<String> planErrors(Object plan) throws Exception {
        Field errors = plan.getClass().getDeclaredField("validationErrors");
        errors.setAccessible(true);
        return (List<String>) errors.get(plan);
    }

    @SuppressWarnings("unchecked")
    private List<String> validate(Map<String, Object> transaction) throws Exception {
        Map<String, Object> header = validHeader();
        header.put("total_amount", transaction.get("total_amount"));
        return validate(header, List.of(transaction), itemMap, validCoaMap(),
                Set.of("1561", "3311"));
    }

    @SuppressWarnings("unchecked")
    private List<String> validate(
            Map<String, Object> header,
            List<Map<String, Object>> transactions,
            Map<Long, Object> items,
            Map<String, Object> coas,
            Set<String> postableAccounts
    ) throws Exception {
        return (List<String>) validateBusiness.invoke(
                service, header, transactions, items, coas, Map.of(), postableAccounts);
    }

    private Map<String, Object> validHeader() {
        Map<String, Object> header = new HashMap<>();
        header.put("id", 1L);
        header.put("site_id", 20L);
        header.put("trans_code", "GR-PO");
        header.put("code", "GR-001");
        header.put("trans_type", "GR");
        header.put("currency", "VND");
        header.put("period", "202608");
        header.put("exchange_rate", BigDecimal.ONE);
        header.put("total_amount", BigDecimal.ONE);
        header.put("document_date", Date.from(Instant.parse("2026-08-29T00:00:00Z")));
        return header;
    }

    private Map<String, Object> validCoaMap() throws Exception {
        Class<?> coaMetaClass = Class.forName(GrPoMigrationService.class.getName() + "$CoaMeta");
        var coaConstructor = coaMetaClass.getDeclaredConstructor();
        coaConstructor.setAccessible(true);
        Object coaMeta = coaConstructor.newInstance();
        setField(coaMeta, "accountCode", "3311");
        setField(coaMeta, "coaId", 100L);
        setField(coaMeta, "sobId", 200L);
        return Map.of("GR-PO", coaMeta);
    }

    private Map<String, Object> transaction(BigDecimal unitCost) {
        Map<String, Object> transaction = new HashMap<>();
        transaction.put("id", 100L);
        transaction.put("header_id", 1L);
        transaction.put("item_id", 10L);
        transaction.put("item_code", "ITEM-10");
        transaction.put("site_id", 20L);
        transaction.put("warehouse_id", 30L);
        transaction.put("quantity", BigDecimal.ONE);
        transaction.put("unit", "EA");
        transaction.put("unit_cost", unitCost);
        if (unitCost != null) {
            transaction.put("total_amount", unitCost);
        }
        return transaction;
    }

    private void setField(Object target, String name, Object value) throws Exception {
        Field field = target.getClass().getDeclaredField(name);
        field.setAccessible(true);
        field.set(target, value);
    }
}
