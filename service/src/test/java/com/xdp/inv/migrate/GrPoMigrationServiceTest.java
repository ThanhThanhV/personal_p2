package com.xdp.inv.migrate;

import com.xdp.inv.service.PoReceivingBalanceService;
import com.xdp.inv.service.external.ExecuteErpMdService;
import com.xdp.lib.dto.RequestContext;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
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
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;
import static org.mockito.ArgumentMatchers.anyMap;
import static org.mockito.ArgumentMatchers.contains;

class GrPoMigrationServiceTest {

    private GrPoMigrationService service;
    private NamedParameterJdbcTemplate jdbcTemplate;
    private Method validateBusiness;
    private Map<Long, Object> itemMap;

    @BeforeEach
    void setUp() throws Exception {
        jdbcTemplate = mock(NamedParameterJdbcTemplate.class);
        service = new GrPoMigrationService(
                jdbcTemplate,
                mock(ExecuteErpMdService.class),
                mock(PoReceivingBalanceService.class));

        validateBusiness = GrPoMigrationService.class.getDeclaredMethod(
                "validateBusinessInMemory", Map.class, List.class, Map.class, Map.class, Map.class);
        validateBusiness.setAccessible(true);

        Class<?> itemMetaClass = Class.forName(GrPoMigrationService.class.getName() + "$ItemMeta");
        var constructor = itemMetaClass.getDeclaredConstructor();
        constructor.setAccessible(true);
        Object itemMeta = constructor.newInstance();
        setField(itemMeta, "id", 10L);
        setField(itemMeta, "code", "ITEM-10");
        setField(itemMeta, "unit", "EA");
        itemMap = Map.of(10L, itemMeta);
    }

    @Test
    void rejectsTransactionWhenUnitCostIsNull() throws Exception {
        List<String> errors = validate(transaction(null));

        assertTrue(errors.stream().anyMatch(error -> error.contains("unit cost is required")));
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
        MigrateRequest.ResyncRequest request = MigrateRequest.ResyncRequest.builder().build();

        assertTrue(request.getCheck());
    }

    @Test
    void preflightRejectsReducingReceiptBelowAlreadyIssuedQuantity() {
        when(jdbcTemplate.queryForList(contains("FROM scm_inv_service.lot_history lh"), anyMap()))
                .thenReturn(List.of(
                        history(1L, 500L, 100L, "10", "INCREASE"),
                        history(2L, 500L, 200L, "10", "DECREASE")));

        List<String> errors = service.preflightLotResync(
                1L, Set.of(500L), Map.of(100L, new BigDecimal("9")));

        assertTrue(errors.stream().anyMatch(error -> error.contains("balance after=-1")));
    }

    @Test
    void preflightAcceptsIncreasingReceiptAfterLotWasFullyIssued() {
        when(jdbcTemplate.queryForList(contains("FROM scm_inv_service.lot_history lh"), anyMap()))
                .thenReturn(List.of(
                        history(1L, 500L, 100L, "10", "INCREASE"),
                        history(2L, 500L, 200L, "10", "DECREASE")));

        List<String> errors = service.preflightLotResync(
                1L, Set.of(500L), Map.of(100L, new BigDecimal("11")));

        assertTrue(errors.isEmpty());
    }

    @SuppressWarnings("unchecked")
    private List<String> validate(Map<String, Object> transaction) throws Exception {
        Map<String, Object> header = new HashMap<>();
        header.put("id", 1L);
        header.put("site_id", 20L);
        header.put("trans_code", "GR-PO");

        return (List<String>) validateBusiness.invoke(
                service,
                header,
                List.of(transaction),
                itemMap,
                Map.of("GR-PO", new Object()),
                Map.of());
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

    private Map<String, Object> history(Long id, Long lotId, Long transactionId,
                                        String quantity, String command) {
        Map<String, Object> history = new HashMap<>();
        history.put("id", id);
        history.put("lot_id", lotId);
        history.put("inv_transaction_id", transactionId);
        history.put("quantity", new BigDecimal(quantity));
        history.put("command", command);
        return history;
    }

    private void setField(Object target, String name, Object value) throws Exception {
        Field field = target.getClass().getDeclaredField(name);
        field.setAccessible(true);
        field.set(target, value);
    }
}
