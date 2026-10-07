package com.xdp.inv.report.item_history;

import org.junit.jupiter.api.Disabled;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.core.io.ClassPathResource;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.jdbc.datasource.DriverManagerDataSource;

import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

/** Executes the production movement/grouping CTEs; PostgreSQL JSON display CTEs are excluded. */
@Disabled("Khong chay test DB trong RAM; can thiet ke lai voi DB test rieng truoc khi bat lai")
class ItemHistoryAdjustmentSqlTest {
    private JdbcTemplate jdbc;
    private NamedParameterJdbcTemplate named;

    @BeforeEach
    void setup() {
        jdbc = new JdbcTemplate(new DriverManagerDataSource(
                "jdbc:h2:mem:history_" + UUID.randomUUID() + ";MODE=PostgreSQL;DB_CLOSE_DELAY=-1", "sa", ""));
        named = new NamedParameterJdbcTemplate(jdbc);
        jdbc.execute("CREATE SCHEMA scm_inv_service_h2");
        jdbc.execute("CREATE TABLE scm_inv_service_h2.inv_header (id bigint, company_id bigint, status int, transaction varchar, "
                + "type varchar, code varchar, document_no varchar, trans_date timestamp, canceled boolean, ref_code varchar, ref_type varchar)");
        jdbc.execute("CREATE TABLE scm_inv_service_h2.inv_transaction (id bigint, inv_header_id bigint, company_id bigint, status int, "
                + "item_id bigint, site_id bigint, warehouse_id bigint, lot_id bigint, unit varchar, quantity numeric(38,6), base_quantity numeric(38,6), "
                + "unit_cost numeric(38,6), total_amount numeric(38,6), ref_code varchar, ref_type varchar, ref_header_code varchar, ref_id bigint)");
        jdbc.execute("CREATE TABLE scm_inv_service_h2.lot_transaction (id bigint, inv_transaction_id bigint, inv_header_id bigint, company_id bigint, "
                + "status int, item_id bigint, site_id bigint, warehouse_id bigint, lot_id bigint, quantity numeric(38,6), unit_cost numeric(38,6), ref_type varchar)");
        jdbc.execute("CREATE TABLE scm_inv_service_h2.item (id bigint, company_id bigint, pricing_method varchar)");
        jdbc.execute("CREATE TABLE scm_inv_service_h2.site (id bigint, company_id bigint)");
        jdbc.execute("CREATE TABLE scm_inv_service_h2.warehouse (id bigint, company_id bigint)");
        jdbc.execute("CREATE TABLE scm_inv_service_h2.lot_master (id bigint, company_id bigint, item_id bigint, inv_header_id bigint)");
        jdbc.execute("CREATE TABLE scm_inv_service_h2.lot_history (id bigint, company_id bigint, inv_header_id bigint, inv_transaction_id bigint, "
                + "item_id bigint, lot_id bigint, site_id bigint, warehouse_id bigint, trans_date timestamp, "
                + "action varchar, command varchar, quantity numeric(38,6), unit_cost numeric(38,6), total_amount numeric(38,6))");
        jdbc.execute("CREATE TABLE scm_inv_service_h2.inv_audit (code varchar, company_id bigint)");
        jdbc.update("INSERT INTO scm_inv_service_h2.item VALUES (1,100,'MOVING_AVERAGE')");
        jdbc.update("INSERT INTO scm_inv_service_h2.site VALUES (1,100)");
        jdbc.update("INSERT INTO scm_inv_service_h2.warehouse VALUES (1,100)");
        jdbc.update("INSERT INTO scm_inv_service_h2.lot_master VALUES (1,100,1,1),(2,100,1,1)");
    }

    @AfterEach
    void closeDatabase() {
        jdbc.execute("SHUTDOWN");
    }

    @Test
    void equalMovementsWithSameAuditReferenceStillAccumulate() throws Exception {
        header(1, "ADJ-IN", "AUDIT", null, 100, 1);
        transaction(11, 1, 2, 20, "AUD-A", 101L, 1);
        transaction(12, 1, 2, 20, "AUD-A", 101L, 1);
        lot(11, 11, 1, 2, 10, 1);
        lot(12, 12, 1, 2, 10, 1);
        assertThat(rows()).hasSize(1);
        assertThat(sum(rows(), "QUANTITY")).isEqualByComparingTo("4");
        assertThat(sum(rows(), "AMOUNT")).isEqualByComparingTo("40");
    }

    @Test
    void activeTransactionWithOnlyInactiveLotIsExcluded() throws Exception {
        header(1, "ADJ-IN", "DIRECT", null, 100, 1);
        transaction(11, 1, 2, 20, null, null, 1);
        lot(11, 11, 1, 2, 10, 0);
        assertThat(rows()).isEmpty();
    }

    @Test
    void modernAuditDecreaseUsesLineReferencesAndNegativeAmounts() throws Exception {
        header(1, "ADJ-OUT", "AUDIT", null, 100, 1);
        transaction(11, 1, 2, 20, "AUD-A", 101L, 1);
        transaction(12, 1, 3, 30, "AUD-B", 102L, 1);
        lot(11, 11, 1, 2, 10, 1);
        lot(12, 12, 1, 3, 10, 1);
        assertThat(sum(rows(), "QUANTITY")).isEqualByComparingTo("-5");
        assertThat(sum(rows(), "AMOUNT")).isEqualByComparingTo("-50");
        assertThat(rows()).extracting(row -> row.get("REF_HEADER_CODE"))
                .containsExactlyInAnyOrder("AUD-A", "AUD-B");
        assertThat(rows()).allSatisfy(row -> assertThat(row.get("ADJUSTMENT_TYPE")).isEqualTo("AUDIT"));
    }

    @Test
    void lotSchemaWithoutAmountAllocatesTransactionTotalWithoutMultiplication() throws Exception {
        header(1, "ADJ-IN", "INVOICE", null, 100, 1);
        transaction(11, 1, 5, 70, null, null, 1);
        lot(11, 11, 1, 2, 10, 1);
        lot(12, 11, 2, 3, 10, 1);
        assertThat(sum(rows(), "AMOUNT")).isEqualByComparingTo("70");
        assertThat(rows()).extracting(row -> (BigDecimal) row.get("AMOUNT"))
                .usingComparatorForType(BigDecimal::compareTo, BigDecimal.class)
                .containsExactlyInAnyOrder(new BigDecimal("28"), new BigDecimal("42"));
    }

    @Test
    void equalAuditMovementsAreNotLostAndReferencesAreLineScoped() throws Exception {
        header(1, "ADJ-IN", "AUDIT", null, 100, 1);
        transaction(11, 1, 2, 20, "AUD-A", 101L, 1);
        transaction(12, 1, 2, 20, "AUD-B", 102L, 1);
        lot(11, 11, 1, 2, 10, 1);
        lot(12, 12, 1, 2, 10, 1);
        var rows = rows();
        assertThat(sum(rows, "QUANTITY")).isEqualByComparingTo("4");
        assertThat(sum(rows, "AMOUNT")).isEqualByComparingTo("40");
        assertThat(rows).extracting(row -> row.get("REF_HEADER_CODE")).containsExactlyInAnyOrder("AUD-A", "AUD-B");
        assertThat(rows).extracting(row -> row.get("REF_ID")).containsExactlyInAnyOrder(101L, 102L);
    }

    @Test
    void legacyAuditDecreaseAppearsOnceWithNegativeQuantityAndAmount() throws Exception {
        header(1, "ADJ-OUT", "AUDIT", "OLD-AUD", 100, 1);
        jdbc.update("INSERT INTO scm_inv_service_h2.inv_audit VALUES ('OLD-AUD',100)");
        transaction(11, 1, 3, 30, null, null, 1);
        lot(11, 11, 1, 3, 10, 1);
        assertThat(rows()).hasSize(1);
        assertThat(sum(rows(), "QUANTITY")).isEqualByComparingTo("-3");
        assertThat(sum(rows(), "AMOUNT")).isEqualByComparingTo("-30");
    }

    @Test
    void directMultiLotAmountIsCountedOnceAndValueOnlyInvoiceIsIncluded() throws Exception {
        header(1, "ADJ-IN", "DIRECT", null, 100, 1);
        transaction(11, 1, 5, 70, null, null, 1);
        lot(11, 11, 1, 2, 14, 1);
        lot(12, 11, 2, 3, 14, 1);
        header(2, "ADJ-OUT", "INVOICE", null, 100, 1);
        transaction(21, 2, 0, 15, null, null, 1);
        assertThat(sum(rows(), "QUANTITY")).isEqualByComparingTo("5");
        assertThat(sum(rows(), "AMOUNT")).isEqualByComparingTo("55");
    }

    @Test
    void valueOnlyAdjustmentWithMultipleZeroQuantityLotsCountsTransactionAmountOnce() throws Exception {
        header(1, "ADJ-IN", "INVOICE", null, 100, 1);
        transaction(11, 1, 0, 15, null, null, 1);
        lot(11, 11, 1, 0, 10, 1);
        lot(12, 11, 2, 0, 20, 1);
        var result = rows();
        assertThat(result).hasSize(2);
        assertThat(sum(result, "QUANTITY")).isEqualByComparingTo("0");
        assertThat(sum(result, "AMOUNT")).isEqualByComparingTo("15");
        assertThat(result).allSatisfy(row -> assertThat(row.get("UNIT_COST")).isNull());
        assertThat(result).filteredOn(row -> ((Number) row.get("LOT_ID")).longValue() == 1L)
                .singleElement().satisfies(row -> assertThat((BigDecimal) row.get("AMOUNT")).isEqualByComparingTo("15"));
        assertThat(result).filteredOn(row -> ((Number) row.get("LOT_ID")).longValue() == 2L)
                .singleElement().satisfies(row -> assertThat((BigDecimal) row.get("AMOUNT")).isEqualByComparingTo("0"));
        jdbc.update("UPDATE scm_inv_service_h2.inv_header SET transaction='ADJ-OUT'");
        assertThat(sum(rows(), "AMOUNT")).isEqualByComparingTo("-15");
        jdbc.update("UPDATE scm_inv_service_h2.inv_header SET ref_type='DOCUMENT-CANCEL'");
        assertThat(sum(rows(), "AMOUNT")).isEqualByComparingTo("15");
    }

    @Test
    void documentCancelReversesIncreaseAndDecreaseAmounts() throws Exception {
        header(1, "ADJ-IN", "DIRECT", null, 100, 1);
        header(2, "ADJ-OUT", "AUDIT", null, 100, 1);
        jdbc.update("UPDATE scm_inv_service_h2.inv_header SET ref_type='DOCUMENT-CANCEL'");
        transaction(11, 1, 5, 70, null, null, 1);
        transaction(21, 2, 5, 70, "AUD-A", 101L, 1);
        lot(11, 11, 1, 2, 10, 5);
        lot(12, 11, 2, 3, 10, 5);
        lot(21, 21, 1, 5, 10, 5);
        var result = rows();
        var reversedIncrease = result.stream().filter(row -> "ADJ-1".equals(row.get("TRANSACTION_CODE"))).toList();
        var reversedDecrease = result.stream().filter(row -> "ADJ-2".equals(row.get("TRANSACTION_CODE"))).toList();
        assertThat(sum(reversedIncrease, "QUANTITY")).isEqualByComparingTo("-5");
        assertThat(sum(reversedIncrease, "AMOUNT")).isEqualByComparingTo("-70");
        assertThat(sum(reversedDecrease, "QUANTITY")).isEqualByComparingTo("5");
        assertThat(sum(reversedDecrease, "AMOUNT")).isEqualByComparingTo("70");
    }

    @Test
    void missingTransactionAmountFallsBackToEachLotsQuantityTimesCost() throws Exception {
        header(1, "ADJ-IN", "DIRECT", null, 100, 1);
        transaction(11, 1, 5, 0, null, null, 1);
        jdbc.update("UPDATE scm_inv_service_h2.inv_transaction SET total_amount=NULL");
        lot(11, 11, 1, 2, 10, 1);
        lot(12, 11, 2, 3, 20, 1);
        assertThat(sum(rows(), "QUANTITY")).isEqualByComparingTo("5");
        assertThat(sum(rows(), "AMOUNT")).isEqualByComparingTo("80");
    }

    @Test
    void unapprovedInactiveAndOtherTenantMovementsAreExcluded() throws Exception {
        header(1, "ADJ-IN", "AUDIT", null, 100, 0);
        header(2, "ADJ-IN", "AUDIT", null, 200, 1);
        header(3, "ADJ-IN", "AUDIT", null, 100, 1);
        transaction(11, 1, 2, 20, null, null, 1);
        transaction(21, 2, 2, 20, null, null, 1);
        transaction(31, 3, 2, 20, null, null, 0);
        lot(11, 11, 1, 2, 10, 1);
        lot(21, 21, 1, 2, 10, 1);
        lot(31, 31, 1, 2, 10, 1);
        assertThat(rows()).isEmpty();
    }

    private List<Map<String, Object>> rows() throws Exception {
        String sql = new ClassPathResource("report/item_history/sql/item_history_report.sql")
                .getContentAsString(StandardCharsets.UTF_8);
        String movements = sql.substring(sql.indexOf("raw_transactions AS ("), sql.indexOf("filtered AS ("));
        // Comment hướng dẫn trước filtered không thuộc CTE; bỏ trước khi cắt dấu phẩy cuối.
        movements = movements.replaceAll("(?m)^\\s*--[^\\r\\n]*", "")
                .stripTrailing().replaceFirst(",\\s*$", "");
        return named.queryForList("WITH " + movements.replace("{schema}", "scm_inv_service_h2")
                + " SELECT * FROM grouped", Map.of("companyId", 100L));
    }

    private BigDecimal sum(List<Map<String, Object>> rows, String column) {
        return rows.stream().map(row -> (BigDecimal) row.get(column)).reduce(BigDecimal.ZERO, BigDecimal::add);
    }

    private void header(long id, String movement, String type, String ref, long tenant, int status) {
        jdbc.update("INSERT INTO scm_inv_service_h2.inv_header VALUES (?,?,?,?,?,?,?,CURRENT_TIMESTAMP,FALSE,?,?)",
                id, tenant, status, movement, type, "ADJ-" + id, "DOC-" + id, ref, ref == null ? null : "AUDIT");
    }

    private void transaction(long id, long header, int qty, int amount, String audit, Long detail, int status) {
        jdbc.update("INSERT INTO scm_inv_service_h2.inv_transaction VALUES (?,?,100,?,1,1,1,1,'EA',?,?,10,?,NULL,?,?,?)",
                id, header, status, qty, qty, amount, audit == null ? null : "AUDIT", audit, detail);
    }

    private void lot(long id, long transaction, long lot, int qty, int cost, int status) {
        Long headerId = jdbc.queryForObject(
                "SELECT inv_header_id FROM scm_inv_service_h2.inv_transaction WHERE id=? AND company_id=100",
                Long.class, transaction);
        jdbc.update("INSERT INTO scm_inv_service_h2.lot_transaction VALUES (?,?,?,100,?,1,1,1,?,?,?,NULL)",
                id, transaction, headerId, status, lot, qty, cost);
    }
}
