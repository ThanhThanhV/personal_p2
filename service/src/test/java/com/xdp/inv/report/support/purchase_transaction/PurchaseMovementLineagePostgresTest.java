package com.xdp.inv.report.support.purchase_transaction;

import com.xdp.inv.report.support.purchase_transaction.dto.PurchaseMovementRequest;
import com.xdp.inv.report.support.purchase_transaction.dto.PurchaseTransactionMovement;
import com.xdp.inv.report.support.purchase_transaction.repository.PurchaseMovementRepository;
import com.xdp.inv.report.support.purchase_transaction.service.PurchaseMovementService;
import com.xdp.lib.dto.RequestContext;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.jdbc.datasource.SingleConnectionDataSource;
import org.springframework.test.util.ReflectionTestUtils;

import java.sql.Connection;
import java.sql.DriverManager;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.*;

/** Fixture PostgreSQL riêng: kiểm tra quan hệ nguồn, không giả lập query bằng H2. */
@EnabledIfEnvironmentVariable(named = "SCM_INV_PURCHASE_REPORT_TEST", matches = "true")
class PurchaseMovementLineagePostgresTest {
    @Test
    void followsMultiStepTransferSplitMergeAndLegacyWithoutUsingFutureOrForeignEdges() throws Exception {
        String url = System.getenv("PURCHASE_REPORT_TEST_URL");
        assertThat(url).matches("jdbc:postgresql://127\\.0\\.0\\.1:[0-9]+/purchase_report_test");
        String schema = "purchase_report_test_" + UUID.randomUUID().toString().replace("-", "");
        try (Connection connection = DriverManager.getConnection(url, "postgres", "")) {
            JdbcTemplate fixture = new JdbcTemplate(new SingleConnectionDataSource(connection, true));
            fixture.execute("CREATE SCHEMA " + schema);
            try {
                fixture.execute("SET search_path TO " + schema);
                fixture.execute("SET statement_timeout='5s'");
                fixture.execute("""
                    CREATE TABLE inv_header(id bigint,company_id bigint,document_date timestamptz,trans_date timestamptz,
                        code text,document_no text,transaction text,trans_type text,currency text,ref_type text,status int,data text);
                    CREATE TABLE inv_transaction(id bigint,company_id bigint,inv_header_id bigint,status int,item_id bigint,
                        lot_id bigint,ref_header_code text,ref_id bigint,unit text,base_unit text,quantity numeric,
                        unit_cost numeric,total_amount numeric,warehouse_id bigint);
                    CREATE TABLE item(id bigint,company_id bigint,code text,name text);
                    CREATE TABLE warehouse(id bigint,company_id bigint,code text,name text);
                    CREATE TABLE lot_master(id bigint,company_id bigint,code text,item_id bigint,inv_transaction_id bigint);
                    CREATE TABLE lot_transaction(id bigint,company_id bigint,inv_header_id bigint,inv_transaction_id bigint,
                        status int,item_id bigint,lot_id bigint,quantity numeric,unit text,unit_cost numeric,
                        warehouse_id bigint,ref_type text,ref_code text);
                    CREATE TABLE lot_history(id bigint,company_id bigint,status int,command text,action text,lot_id bigint,
                        parent_id bigint,parent_type text,item_id bigint,trans_date timestamptz,source_his_ids bigint[]);
                    CREATE TABLE serial(id bigint,company_id bigint,serial_code text,supplier_serial_code text);
                    CREATE TABLE serial_transaction(header_id bigint,transaction_id bigint,company_id bigint,lot_id bigint,
                        to_lot_id bigint,serial_id bigint,state text);
                    INSERT INTO item VALUES(1,137,'ITEM','Item'),(1,999,'FOREIGN','Foreign');
                    INSERT INTO warehouse VALUES(1,137,'WH1','One'),(2,137,'WH2','Two'),(3,137,'WH3','Three');
                    INSERT INTO inv_header VALUES
                        (1,137,'2026-09-01Z','2026-09-01Z','INV-A','PKT-A','GR','GR-PO','VND',NULL,1,NULL),
                        (2,137,'2026-09-01Z','2026-09-01Z','INV-B','PKT-B','GR','GR-PO','VND',NULL,1,NULL),
                        (3,137,'2026-10-01Z','2026-10-01Z','TR1','TRANSFER-1','TRANSFER','TRANSFER','VND',NULL,1,'{"erpGLCode":"GL-TR1"}'),
                        (4,137,'2026-10-02Z','2026-10-02Z','TR2','TRANSFER-2','TRN','TRN','VND',NULL,1,NULL),
                        (5,137,'2026-10-03Z','2026-10-03Z','ADJ1','ADJ-1','ADJ-IN','ADJ-IN','VND',NULL,1,'{"erpGLCode":"GL-ADJ1"}'),
                        (6,137,'2026-10-05Z','2026-10-05Z','ADJ2','ADJ-2','ADJ-IN','ADJ-IN','VND',NULL,1,NULL),
                        (7,137,'2026-10-07Z','2026-10-07Z','ADJ3','ADJ-3','ADJ-IN','ADJ-IN','VND',NULL,1,NULL),
                        (4,999,'2026-10-02Z','2026-10-02Z','FOREIGN','FOREIGN','TRN','TRN','USD',NULL,1,NULL);
                    INSERT INTO inv_transaction VALUES
                        (10,137,1,1,1,100,'GR-A',501,'KG','KG',10,10,100,1),
                        (20,137,2,1,1,200,'GR-B',502,'KG','KG',10,10,100,1),
                        (30,137,3,1,1,100,NULL,NULL,'KG','KG',4,10,40,1),
                        (50,137,5,1,1,102,NULL,NULL,'KG','KG',0,0,22,3),
                        (60,137,6,1,1,103,NULL,NULL,'KG','KG',0,0,33,3),
                        (70,137,7,1,1,104,NULL,NULL,'KG','KG',0,0,10,3);
                    INSERT INTO lot_master VALUES
                        (100,137,'ROOT-A',1,10),(200,137,'ROOT-B',1,20),(101,137,'TRANSFER-1',1,NULL),
                        (102,137,'TRANSFER-2',1,NULL),(103,137,'SPLIT',1,NULL),(104,137,'MERGE',1,NULL);
                    INSERT INTO lot_transaction VALUES
                        (301,137,3,30,1,1,100,4,'KG',10,1,'source','PAIR1'),
                        (302,137,3,30,1,1,101,4,'KG',10,2,'target','PAIR1'),
                        (401,137,4,NULL,1,1,101,4,'KG',10,2,'source','PAIR2'),
                        (402,137,4,NULL,1,1,102,4,'KG',10,3,'target','PAIR2'),
                        (401,999,4,NULL,1,1,200,4,'KG',10,2,'source','PAIR2');
                    INSERT INTO serial VALUES(1,137,'SERIAL','SUP-SERIAL'),(1,999,'FOREIGN','FOREIGN');
                    INSERT INTO serial_transaction VALUES(3,30,137,100,101,1,'ACTIVE');
                    INSERT INTO lot_history VALUES
                        (1,137,1,'INCREASE','SPLIT',103,102,'LotMasterDTO',1,'2026-10-04Z',NULL),
                        (2,137,1,'DECREASE','MERGE',103,103,'LotMasterDTO',1,'2026-10-06Z',NULL),
                        (3,137,1,'DECREASE','MERGE',200,200,'LotMasterDTO',1,'2026-10-06Z',NULL),
                        (4,137,1,'INCREASE','MERGE',104,NULL,'LotMasterDTO',1,'2026-10-06Z',ARRAY[2,3]::bigint[]),
                        (5,137,1,'INCREASE','MERGE',102,200,'LotMasterDTO',1,'2026-10-10Z',NULL),
                        (6,999,1,'INCREASE','MERGE',102,200,'LotMasterDTO',1,'2026-10-01Z',NULL),
                        (7,137,1,'INCREASE','TRANSFER',101,102,'LotMasterDTO',1,'2026-10-01 12:00Z',NULL),
                        (8,137,1,'INCREASE','TRANSFER',102,101,'LotMasterDTO',1,'2026-10-01 12:00Z',NULL);
                    ALTER TABLE lot_history ADD COLUMN create_date timestamptz;
                    UPDATE lot_history SET create_date=trans_date;
                    -- buildHistory(MERGE) giữ ngày phiếu gốc; cần dùng create_date để không gán nguồn tương lai.
                    UPDATE lot_history SET trans_date='2026-09-01Z' WHERE id IN (4,5);
                    """);
                NamedParameterJdbcTemplate fixtureJdbc = new NamedParameterJdbcTemplate(new SingleConnectionDataSource(connection, true));
                PurchaseMovementRepository repository = new PurchaseMovementRepository(fixtureJdbc);
                ReflectionTestUtils.setField(repository, "schema", schema);
                PurchaseMovementService movementService = new PurchaseMovementService(repository,
                        PurchaseMovementPostgresTest.mdFixture(fixtureJdbc, schema));
                PurchaseMovementRequest request = new PurchaseMovementRequest();
                request.setFromDate(Instant.parse("2026-10-01T00:00:00Z"));
                request.setToDate(Instant.parse("2026-10-07T23:59:59Z"));
                request.setTransactions(List.of("GR", "ADJ-IN", "ADJ-OUT", "TRANSFER"));
                List<PurchaseTransactionMovement> rows = movementService.find(RequestContext.of(137L, "test"), request);
                assertThat(rows).hasSize(7).noneMatch(row -> "USD".equals(row.currency()));
                assertThat(rows).filteredOn(row -> !"ADJ3".equals(row.documentCode()))
                        .allMatch(row -> row.sourceCount() == 1 && "GR-A".equals(row.sourceGrCode()) && row.sourceGrTransactionId() == 501L);
                assertThat(rows).filteredOn(row -> "ADJ3".equals(row.documentCode()))
                        .singleElement().satisfies(row -> assertThat(row.sourceCount()).isEqualTo(2));
                assertThat(rows).filteredOn(row -> "TR1".equals(row.documentCode())).hasSize(2)
                        .allMatch(row -> "GL-TR1".equals(row.glDocumentCode()) && "SUP-SERIAL".equals(row.serialNumbers()));
                assertThat(rows).filteredOn(row -> "TR1".equals(row.documentCode()) && "SOURCE".equals(row.movementDirection()))
                        .singleElement().satisfies(row -> {
                            assertThat(row.warehouseCode()).isEqualTo("WH1");
                            assertThat(row.relatedWarehouseCode()).isEqualTo("WH2");
                            assertThat(row.transactionAmount()).isEqualByComparingTo("40");
                        });
                assertThat(rows).filteredOn(row -> "TR2".equals(row.documentCode())).hasSize(2)
                        .allMatch(row -> "TRANSFER".equals(row.transaction()) && row.transactionAmount() == null);
                assertThat(rows).filteredOn(row -> "ADJ1".equals(row.documentCode()))
                        .singleElement().satisfies(row -> assertThat(row.glDocumentCode()).isEqualTo("GL-ADJ1"));
            } finally {
                fixture.execute("DROP SCHEMA " + schema + " CASCADE");
            }
        }
    }
}
