package com.xdp.inv.report.shift_handover;

import org.junit.jupiter.api.Disabled;

import com.xdp.inv.report.shift_handover.dto.*;
import com.xdp.inv.report.shift_handover.record.ShiftHandoverReportDataset;
import com.xdp.inv.report.shift_handover.repository.ShiftHandoverReportRepository;
import org.junit.jupiter.api.*;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.springframework.test.util.ReflectionTestUtils;
import java.math.BigDecimal;
import java.sql.Timestamp;
import java.time.Instant;
import java.util.UUID;
import static org.assertj.core.api.Assertions.assertThat;

// Chạy TOÀN BỘ SQL production + JDBC mapper; không mock công thức nguồn/tổng/paging.
// H2 in-memory riêng, không có DDL trên PostgreSQL dùng chung.
@Disabled("Khong chay test DB trong RAM; can thiet ke lai voi DB test rieng truoc khi bat lai")
class ShiftHandoverReportRepositoryTest {
    private JdbcTemplate jdbc;
    private ShiftHandoverReportRepository repo;
    private ShiftHandoverReportRequest request;
    private static final String S = "scm_inv_service_h2.";
    private static final Instant START = Instant.parse("2026-10-07T00:00:00Z");
    private static final Instant END = Instant.parse("2026-10-07T08:00:00Z");

    @BeforeEach
    void setup() {
        jdbc = new JdbcTemplate(new DriverManagerDataSource("jdbc:h2:mem:shift_" + UUID.randomUUID()
                + ";MODE=PostgreSQL;NON_KEYWORDS=TRANSACTION;DB_CLOSE_DELAY=-1", "sa", ""));
        jdbc.execute("CREATE SCHEMA scm_inv_service_h2");
        jdbc.execute("CREATE TABLE " + S + "inv_header (id bigint, company_id bigint, status int, transaction varchar, "
                + "type varchar, code varchar, document_no varchar, trans_date timestamp, canceled boolean, ref_code varchar, "
                + "ref_type varchar, create_by varchar, description varchar)");
        jdbc.execute("CREATE TABLE " + S + "inv_transaction (id bigint, company_id bigint, status int, inv_header_id bigint, "
                + "item_id bigint, site_id bigint, warehouse_id bigint, location_id bigint, lot_id bigint, unit varchar, "
                + "quantity numeric(38,6), unit_cost numeric(38,6), total_amount numeric(38,6), "
                + "standard_cost numeric(38,6), cost_variance_amount numeric(38,6), pricing_method varchar, "
                + "description varchar, ref_type varchar, ref_code varchar, ref_header_code varchar, ref_id bigint, "
                + "prd_ord_id bigint, prd_ord_code varchar)");
        jdbc.execute("CREATE TABLE " + S + "lot_transaction (id bigint, company_id bigint, status int, inv_header_id bigint, "
                + "inv_transaction_id bigint, item_id bigint, site_id bigint, warehouse_id bigint, location_id bigint, "
                + "lot_id bigint, unit varchar, quantity numeric(38,6), unit_cost numeric(38,6), unit_cost_at_time numeric(38,6), "
                + "standard_cost numeric(38,6), ref_type varchar, reason varchar, create_date timestamp)");
        jdbc.execute("CREATE TABLE " + S + "lot_history (id bigint, company_id bigint, status int, inv_header_id bigint, "
                + "inv_transaction_id bigint, item_id bigint, site_id bigint, warehouse_id bigint, location_id bigint, "
                + "lot_id bigint, unit varchar, trans_date timestamp, create_date timestamp, action varchar, command varchar, "
                + "quantity numeric(38,6), unit_cost numeric(38,6), total_amount numeric(38,6), create_by varchar, description varchar)");
        jdbc.execute("CREATE TABLE " + S + "item (id bigint, company_id bigint, code varchar, name varchar, "
                + "unit varchar, pricing_method varchar, standard_cost numeric(38,6))");
        jdbc.execute("CREATE TABLE " + S + "site (id bigint, company_id bigint, code varchar, name varchar)");
        jdbc.execute("CREATE TABLE " + S + "warehouse (id bigint, company_id bigint, code varchar, name varchar)");
        jdbc.execute("CREATE TABLE " + S + "warehouse_location (id bigint, company_id bigint, warehouse_id bigint, "
                + "parent_id bigint, code varchar, name varchar, path_name varchar, type varchar)");
        jdbc.execute("CREATE TABLE " + S + "lot_master (id bigint, company_id bigint, code varchar)");
        jdbc.update("INSERT INTO " + S + "item VALUES (1,100,'ITEM-1','Hàng 1','CAI','MOVING_AVERAGE',9)");
        jdbc.update("INSERT INTO " + S + "site VALUES (1,100,'SITE-1','Nhà máy 1')");
        jdbc.update("INSERT INTO " + S + "warehouse VALUES (1,100,'WH-1','Kho'),(2,100,'WH-2','Kho')");
        jdbc.update("INSERT INTO " + S + "lot_master VALUES (1,100,'L1'),(2,100,'L2')");
        repo = new ShiftHandoverReportRepository(new NamedParameterJdbcTemplate(jdbc));
        ReflectionTestUtils.setField(repo, "schema", "scm_inv_service_h2");
        request = new ShiftHandoverReportRequest(); request.setFromDate(START); request.setToDate(END);
    }

    @AfterEach
    void shutdown() { jdbc.execute("SHUTDOWN"); }

    @Test
    void auditAndInvoiceKeepTransactionMoneyOnceAndLineReferences() {
        header(1, "ADJ-IN"); tx(11, 1, 5, 70); lot(111, 11, 1, 2, 10); lot(112, 11, 2, 3, 10);
        jdbc.update("UPDATE " + S + "inv_transaction SET ref_type='AUDIT',ref_header_code='AUD-1',ref_id=101,prd_ord_id=99,prd_ord_code='LSX-1'");
        header(2, "ADJ-OUT"); tx(21, 2, 0, 15); lot(211, 21, 1, 0, 10); lot(212, 21, 2, 0, 20);
        jdbc.update("UPDATE " + S + "inv_header SET type='INVOICE' WHERE id=2");
        var result = search(0, 50);
        assertThat(result.totalElements()).isEqualTo(4);
        assertThat(result.totals().quantity()).isEqualByComparingTo("5");
        assertThat(result.totals().amount()).isEqualByComparingTo("55");
        assertThat(result.rows()).filteredOn(r -> r.getHeaderId() == 1).allSatisfy(r -> {
            assertThat(r.getRefHeaderCode()).isEqualTo("AUD-1"); assertThat(r.getRefId()).isEqualTo(101);
            assertThat(r.getPrdOrdCode()).isEqualTo("LSX-1");
        });
        assertThat(result.rows()).filteredOn(r -> r.getHeaderId() == 1)
                .extracting(ShiftHandoverReportRow::getTotalAmount).usingComparatorForType(BigDecimal::compareTo, BigDecimal.class)
                .containsExactlyInAnyOrder(new BigDecimal("28"), new BigDecimal("42"));
        assertThat(result.rows()).filteredOn(r -> r.getHeaderId() == 2).allSatisfy(r -> assertThat(r.getTotalUnitCost()).isNull());
        request.setLotCodes(java.util.List.of("L1"));
        assertThat(search(0, 50).totals().amount()).isEqualByComparingTo("13"); // 28 - 15, không phân bổ lại.
    }

    @Test
    void cancelInNextShiftDoesNotEraseOriginalShift() {
        header(1, "ADJ-OUT"); tx(11, 1, 5, 70); lot(111, 11, 1, 5, 14);
        jdbc.update("UPDATE " + S + "inv_header SET canceled=true WHERE id=1");
        header(2, "ADJ-OUT"); tx(21, 2, 5, 70); lot(211, 21, 1, 5, 14);
        jdbc.update("UPDATE " + S + "inv_header SET trans_date=?,ref_type='DOCUMENT-CANCEL' WHERE id=2", Timestamp.from(END));
        assertThat(search(0, 50).totals().amount()).isEqualByComparingTo("-70");
        request.setFromDate(END); request.setToDate(END.plusSeconds(3600));
        assertThat(search(0, 50).totals().amount()).isEqualByComparingTo("70");
        assertThat(search(0, 50).rows().getFirst().getCancellationDocument()).isTrue();
    }

    @Test
    void noLocationOrMissingMasterDoesNotDropMovementAndMixedUnitsHaveNoQuantityTotal() {
        header(1, "GR"); tx(11, 1, 2, 20); tx(12, 1, 3, 45);
        jdbc.update("UPDATE " + S + "inv_transaction SET unit='KG',item_id=999 WHERE id=12");
        var result = search(0, 50);
        assertThat(result.rows()).hasSize(2).anySatisfy(r -> {
            assertThat(r.getItemId()).isEqualTo(999); assertThat(r.getMissingMasterData()).isTrue();
        });
        assertThat(result.rows()).allSatisfy(r -> assertThat(r.getLocationId()).isNull());
        assertThat(result.totals().mixedUnits()).isTrue(); assertThat(result.totals().quantity()).isNull();
        assertThat(result.totals().amount()).isEqualByComparingTo("65");
    }

    @Test
    void inactiveLotDraftTransactionWrongTenantAndWrongHeaderNeverFallback() {
        header(1, "ADJ-IN"); tx(11, 1, 2, 20); lot(111, 11, 1, 2, 10);
        jdbc.update("UPDATE " + S + "lot_transaction SET status=0");
        tx(12, 1, 3, 30); jdbc.update("UPDATE " + S + "inv_transaction SET status=0 WHERE id=12");
        header(2, "GR"); tx(21, 2, 4, 40); jdbc.update("UPDATE " + S + "inv_header SET company_id=200 WHERE id=2");
        assertThat(search(0, 50).rows()).isEmpty();
        assertThat(search(0, 50).totalElements()).isZero();
    }

    @Test
    void manualAndStandardIssueUsePostedLotCostsRatherThanCurrentAverage() {
        header(1, "GI"); tx(11, 1, 3, 360); lot(111, 11, 1, 3, 120);
        jdbc.update("UPDATE " + S + "inv_transaction SET pricing_method='MANUAL_SPECIFIC_COST'");
        jdbc.update("UPDATE " + S + "lot_transaction SET unit_cost_at_time=100");
        var row = search(0, 50).rows().getFirst();
        assertThat(row.getTotalQuantity()).isEqualByComparingTo("-3");
        assertThat(row.getTotalAmount()).isEqualByComparingTo("-360");
        assertThat(row.getInventoryAmount()).isEqualByComparingTo("-300");
        assertThat(row.getCostVarianceAmount()).isEqualByComparingTo("-60");
        jdbc.update("UPDATE " + S + "inv_transaction SET pricing_method='STANDARD_COST'");
        jdbc.update("UPDATE " + S + "lot_transaction SET standard_cost=90");
        assertThat(search(0, 50).rows().getFirst().getInventoryAmount()).isEqualByComparingTo("-270");
    }

    @Test
    void transferHasExactlyTwoSidesAndCancellationReversesThem() {
        header(1, "TRANSFER"); tx(11, 1, 4, 40); lot(111, 11, 1, 4, 10); lot(112, 11, 2, 4, 10);
        jdbc.update("UPDATE " + S + "lot_transaction SET ref_type='source' WHERE id=111");
        jdbc.update("UPDATE " + S + "lot_transaction SET ref_type='target',warehouse_id=2 WHERE id=112");
        var result = search(0, 50);
        assertThat(result.rows()).hasSize(2); assertThat(result.totals().quantity()).isEqualByComparingTo("0");
        assertThat(result.totals().increaseQuantity()).isEqualByComparingTo("4");
        assertThat(result.totals().decreaseQuantity()).isEqualByComparingTo("4");
        request.setWarehouseCodes(java.util.List.of("WH-1"));
        assertThat(search(0, 50).totals().amount()).isEqualByComparingTo("-40");
        jdbc.update("UPDATE " + S + "inv_header SET ref_type='DOCUMENT-CANCEL'");
        assertThat(search(0, 50).totals().amount()).isEqualByComparingTo("40");
    }

    @Test
    void splitUsesHistoryTimeAndActorAndDoesNotDeleteOriginalReceipt() {
        header(1, "GR"); tx(11, 1, 5, 50);
        history(1, "GR", "INCREASE", 5, START);
        history(2, "SPLIT", "DECREASE", 2, END);
        history(3, "SPLIT", "INCREASE", 2, END);
        assertThat(search(0, 50).totals().quantity()).isEqualByComparingTo("5");
        request.setFromDate(END); request.setToDate(END.plusSeconds(3600));
        var result = search(0, 50);
        assertThat(result.rows()).hasSize(2); assertThat(result.totals().quantity()).isEqualByComparingTo("0");
        assertThat(result.rows()).allSatisfy(r -> {
            assertThat(r.getTransaction()).isEqualTo("SPLIT"); assertThat(r.getCreateBy()).isEqualTo("split-user");
            assertThat(r.getTransDate()).isEqualTo(END);
        });
    }

    @Test
    void identicalMergeHistoriesStaySeparateAndCloneIsNotAnotherReceipt() {
        header(1, "GR"); tx(11, 1, 5, 50);
        history(1, "MERGE", "INCREASE", 2, START);
        history(2, "MERGE", "INCREASE", 2, START);
        var result = search(0, 50);
        assertThat(result.rows()).hasSize(2);
        assertThat(result.rows()).extracting(ShiftHandoverReportRow::getRowKey)
                .containsExactlyInAnyOrder("LOT_HISTORY:1", "LOT_HISTORY:2");
        assertThat(result.rows()).allSatisfy(row -> {
            assertThat(row.getMovementCount()).isEqualTo(1);
            assertThat(row.getTotalQuantity()).isEqualByComparingTo("2");
            assertThat(row.getTotalAmount()).isEqualByComparingTo("20");
            assertThat(row.getLotHistoryId()).isNotNull();
            assertThat(row.getLotTransactionId()).isNull();
        });
        assertThat(result.totals().quantity()).isEqualByComparingTo("4");
        assertThat(result.rows().getFirst().getTotalUnitCost()).isEqualByComparingTo("10");
    }

    @Test
    void sameLotMovementsStaySeparateWithUnambiguousSourceIdsAndPaging() {
        header(1, "ADJ-IN"); tx(11, 1, 5, 70);
        lot(111, 11, 1, 2, 14); lot(112, 11, 1, 3, 14);
        header(2, "GR"); tx(111, 2, 1, 10); // ID transaction trùng ID lot_transaction, khác bảng.
        var result = search(0, 50);
        assertThat(result.totalElements()).isEqualTo(3);
        assertThat(result.totals().quantity()).isEqualByComparingTo("6");
        assertThat(result.totals().amount()).isEqualByComparingTo("80");
        assertThat(result.rows()).extracting(ShiftHandoverReportRow::getRowKey)
                .containsExactly("LOT_TRANSACTION:112", "LOT_TRANSACTION:111", "INV_TRANSACTION:111");
        assertThat(result.rows()).filteredOn(r -> r.getHeaderId() == 1).allSatisfy(row -> {
            assertThat(row.getLotTransactionId()).isEqualTo(row.getMovementId());
            assertThat(row.getLotHistoryId()).isNull();
            assertThat(row.getInvTransactionId()).isEqualTo(11);
            assertThat(row.getLotId()).isEqualTo(1);
            assertThat(row.getMovementCount()).isEqualTo(1);
        });
        assertThat(search(0, 1).rows().getFirst().getTotalAmount()).isEqualByComparingTo("42");
        assertThat(search(1, 1).rows().getFirst().getTotalAmount()).isEqualByComparingTo("28");
        assertThat(search(1, 1).totalElements()).isEqualTo(3);
        assertThat(search(1, 1).totals().amount()).isEqualByComparingTo("80");
    }

    @Test
    void pageBeyondDataKeepsTotalsAndSortingIsStable() {
        header(1, "GR"); tx(11, 1, 2, 20); tx(12, 1, 3, 30);
        var beyond = search(99, 1);
        assertThat(beyond.rows()).isEmpty(); assertThat(beyond.totalElements()).isEqualTo(2);
        assertThat(beyond.totals().amount()).isEqualByComparingTo("50");
        assertThat(search(0, 1).rows().getFirst().getInvTransactionId()).isEqualTo(12);
        assertThat(search(1, 1).rows().getFirst().getInvTransactionId()).isEqualTo(11);
        request.setCreatorIds(java.util.List.of("nobody"));
        assertThat(search(0, 50).totalElements()).isZero();
    }

    @Test
    void nullAmountFallsBackButExplicitZeroIsNotMissing() {
        header(1, "ADJ-IN"); tx(11, 1, 5, 0); lot(111, 11, 1, 2, 10); lot(112, 11, 2, 3, 20);
        assertThat(search(0, 50).totals().amount()).isEqualByComparingTo("0");
        jdbc.update("UPDATE " + S + "inv_transaction SET total_amount=NULL");
        assertThat(search(0, 50).totals().amount()).isEqualByComparingTo("80");
    }

    @Test
    void mergeUsesExecutionTimeEvenWhenHistoryCarriesOriginalReceiptDate() {
        header(1, "GR"); tx(11, 1, 5, 50);
        Instant oldReceipt = START.minusSeconds(86400);
        jdbc.update("UPDATE " + S + "inv_header SET trans_date=?", Timestamp.from(oldReceipt));
        history(101, "MERGE", "INCREASE", 2, oldReceipt);
        jdbc.update("UPDATE " + S + "lot_history SET create_date=?", Timestamp.from(START.plusSeconds(60)));
        var result = search(0, 50);
        assertThat(result.rows()).singleElement().satisfies(row -> {
            assertThat(row.getTransaction()).isEqualTo("MERGE");
            assertThat(row.getTransDate()).isEqualTo(START.plusSeconds(60));
            assertThat(row.getTotalQuantity()).isEqualByComparingTo("2");
        });
    }

    private ShiftHandoverReportDataset search(int page, int size) {
        var result = repo.search(100L, request, page, size, ShiftHandoverReportSort.QUANTITY, "DESC", "{}");
        assertThat(result.rows()).allSatisfy(row -> {
            assertThat(row.getHeaderCode()).isEqualTo("H-" + row.getHeaderId());
            assertThat(row.getTransactionCode()).isEqualTo(row.getHeaderCode());
        });
        return result;
    }

    private void header(long id, String transaction) {
        jdbc.update("INSERT INTO " + S + "inv_header VALUES (?,100,1,?,'AUDIT',?,'DOC',?,false,NULL,NULL,'user-1','Phiếu')",
                id, transaction, "H-" + id, Timestamp.from(START));
    }

    private void tx(long id, long header, int quantity, int amount) {
        jdbc.update("INSERT INTO " + S + "inv_transaction (id,company_id,status,inv_header_id,item_id,site_id,warehouse_id,"
                + "unit,quantity,unit_cost,total_amount) VALUES (?,100,1,?,1,1,1,'CAI',?,10,?)", id, header, quantity, amount);
    }

    private void lot(long id, long tx, long lot, int quantity, int cost) {
        long header = jdbc.queryForObject("SELECT inv_header_id FROM " + S + "inv_transaction WHERE id=?", Long.class, tx);
        jdbc.update("INSERT INTO " + S + "lot_transaction (id,company_id,status,inv_header_id,inv_transaction_id,item_id,"
                + "site_id,warehouse_id,lot_id,unit,quantity,unit_cost) VALUES (?,100,1,?,?,1,1,1,?,'CAI',?,?)",
                id, header, tx, lot, quantity, cost);
    }

    private void history(long id, String action, String command, int quantity, Instant time) {
        jdbc.update("INSERT INTO " + S + "lot_history (id,company_id,status,inv_header_id,inv_transaction_id,item_id,"
                + "site_id,warehouse_id,lot_id,unit,trans_date,action,command,quantity,unit_cost,total_amount,create_by) "
                + "VALUES (?,100,1,1,11,1,1,1,1,'CAI',?,?,?,?,10,?,'split-user')",
                id, Timestamp.from(time), action, command, quantity, quantity * 10);
    }
}
