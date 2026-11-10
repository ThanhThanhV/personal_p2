package com.xdp.inv.report.support.purchase_transaction;

import com.xdp.inv.integration.MdInventoryCatalog;
import com.xdp.inv.report.support.purchase_transaction.dto.PurchaseMovementRequest;
import com.xdp.inv.report.support.purchase_transaction.dto.PurchaseTransactionMovement;
import com.xdp.inv.report.support.purchase_transaction.repository.PurchaseMovementRepository;
import com.xdp.inv.report.support.purchase_transaction.service.PurchaseMovementService;
import com.xdp.lib.dto.RequestContext;
import com.xdp.md.sdk.dto.ItemDTO;
import com.xdp.md.sdk.dto.WarehouseDTO;
import com.xdp.md.sdk.shared.CategorySharedService;
import com.xdp.md.sdk.shared.ItemSharedService;
import com.xdp.md.sdk.shared.SiteSharedService;
import com.xdp.md.sdk.shared.WarehouseLocationSharedService;
import com.xdp.md.sdk.shared.WarehouseSharedService;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.jdbc.datasource.SingleConnectionDataSource;
import org.springframework.test.util.ReflectionTestUtils;

import java.math.BigDecimal;
import java.sql.DriverManager;
import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.*;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anySet;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/** Chỉ chạy với PostgreSQL local dành riêng cho fixture; không dùng application YAML hoặc DB runtime. */
@EnabledIfEnvironmentVariable(named = "SCM_INV_PURCHASE_REPORT_TEST", matches = "true")
class PurchaseMovementPostgresTest {
    @Test
    void realSqlPreservesMoneyDatesTenantSerialsAndReceiptOrigins() throws Exception {
        String url = System.getenv("PURCHASE_REPORT_TEST_URL");
        assertThat(url).matches("jdbc:postgresql://127\\.0\\.0\\.1:[0-9]+/purchase_report_test");
        String schema = "purchase_report_test_" + UUID.randomUUID().toString().replace("-", "");
        try (java.sql.Connection connection = DriverManager.getConnection(url, "postgres", "")) {
            SingleConnectionDataSource dataSource = new SingleConnectionDataSource(connection, true);
            JdbcTemplate fixture = new JdbcTemplate(dataSource);
            fixture.execute("CREATE SCHEMA " + schema);
            try {
                fixture.execute("SET search_path TO " + schema);
                fixture.execute("""
                    CREATE TABLE inv_header(id bigint, company_id bigint, document_date timestamptz, code text,
                        document_no text, transaction text, trans_type text, currency text, ref_type text, status int);
                    CREATE TABLE inv_transaction(id bigint, company_id bigint, inv_header_id bigint, status int,
                        item_id bigint, lot_id bigint, ref_header_code text, ref_id bigint, unit text, base_unit text,
                        quantity numeric, base_quantity numeric, unit_cost numeric, total_amount numeric);
                    CREATE TABLE item(id bigint, company_id bigint, code text, name text);
                    CREATE TABLE lot_transaction(id bigint, company_id bigint, inv_transaction_id bigint, status int,
                        lot_id bigint, quantity numeric, unit text, unit_cost numeric);
                    CREATE TABLE lot_master(id bigint, company_id bigint, code text);
                    CREATE TABLE serial(id bigint, company_id bigint, serial_code text, supplier_serial_code text);
                    CREATE TABLE serial_transaction(id bigint, company_id bigint, transaction_id bigint,
                        lot_id bigint, state text, serial_id bigint);
                    INSERT INTO item VALUES(1,137,'SPN001','Hạt nhựa'),(1,999,'FOREIGN','Other tenant');
                    INSERT INTO inv_header VALUES
                        (10,137,'2026-09-01Z','INV-OLD','PKT-OLD','GR','GR-PO','VND',NULL,1),
                        (20,137,'2026-10-14Z','INV-CUR','PKT-0011','GR','GR-PO','VND',NULL,1),
                        (30,137,'2026-10-14Z','ADJ-1','GL-00012','ADJ-IN','ADJ-IN','VND',NULL,1),
                        (40,137,'2026-10-13Z','ADJ-2','GL-00013','ADJ-OUT','ADJ-OUT','VND',NULL,1),
                        (50,137,'2026-10-15Z','INV-CANCEL','PKT-CANCEL','GR','GR-PO','VND','DOCUMENT-CANCEL',1),
                        (60,137,'2026-10-16Z','INV-DRAFT','DRAFT','GR','GR-PO','VND',NULL,2),
                        (70,137,'2026-11-01Z','INV-OUTSIDE','OUTSIDE','GR','GR-PO','VND',NULL,1),
                        (80,137,'2026-10-31 16:59:59Z','ADJ-END','GL-END','ADJ-IN','ADJ-IN','VND',NULL,1),
                        (20,999,'2026-10-14Z','FOREIGN','FOREIGN','GR','GR-PO','USD',NULL,1);
                    INSERT INTO inv_transaction VALUES
                        (100,137,10,1,1,1000,'GR-OLD',501,'KG','KG',10,10,50000,500000),
                        (200,137,20,1,1,2000,'GR-CUR',502,'BOX','KG',2,6,50,100),
                        (300,137,30,1,1,1000,NULL,NULL,'KG','KG',0,0,0,22000),
                        (400,137,40,1,1,1000,NULL,NULL,'KG','KG',0,0,0,-15000),
                        (500,137,50,1,1,2000,'INV-CUR',200,'BOX','KG',2,6,50,100),
                        (600,137,60,1,1,NULL,'GR-DRAFT',503,'KG','KG',1,1,1,1),
                        (700,137,70,1,1,NULL,'GR-OUTSIDE',504,'KG','KG',1,1,1,1),
                        (800,137,80,1,1,1000,NULL,NULL,'KG','KG',0,0,0,1),
                        (200,999,20,1,1,2000,'FOREIGN',999,'KG','KG',999,999,999,999999);
                    INSERT INTO lot_master VALUES (1000,137,'LOT-OLD-A'),(1001,137,'LOT-OLD-B'),
                        (2000,137,'LOT-CUR-A'),(2001,137,'LOT-CUR-B'),(2002,137,'LOT-CUR-C'),(2000,999,'FOREIGN');
                    INSERT INTO lot_transaction VALUES
                        (101,137,100,1,1000,6,'KG',50000),(102,137,100,1,1001,4,'KG',50000),
                        (201,137,200,1,2000,2,'KG',0),(202,137,200,1,2001,1,'KG',0),(203,137,200,1,2002,3,'KG',0),
                        (301,137,300,1,1000,0,'KG',0),(302,137,300,1,1001,0,'KG',0),
                        (401,137,400,1,1000,0,'KG',0),
                        (501,137,500,1,2000,2,'KG',0),(502,137,500,1,2001,1,'KG',0),(503,137,500,1,2002,3,'KG',0);
                    INSERT INTO serial VALUES (1,137,'S1','SUP1'),(2,137,'S2','SUP2'),(1,999,'FOREIGN','FOREIGN');
                    INSERT INTO serial_transaction VALUES
                        (1,137,200,2000,'ACTIVE',1),(2,137,200,2000,'ACTIVE',2),(1,999,200,2000,'ACTIVE',1);
                    """);
                fixture.execute("""
                    ALTER TABLE inv_header ADD COLUMN trans_date timestamptz, ADD COLUMN data text;
                    UPDATE inv_header SET trans_date=document_date;
                    ALTER TABLE inv_transaction ADD COLUMN warehouse_id bigint DEFAULT 1;
                    ALTER TABLE lot_master ADD COLUMN item_id bigint DEFAULT 1, ADD COLUMN inv_transaction_id bigint;
                    ALTER TABLE lot_transaction ADD COLUMN inv_header_id bigint, ADD COLUMN item_id bigint DEFAULT 1,
                        ADD COLUMN ref_type text, ADD COLUMN ref_code text, ADD COLUMN warehouse_id bigint DEFAULT 1;
                    UPDATE lot_transaction l SET inv_header_id=t.inv_header_id FROM inv_transaction t
                        WHERE t.company_id=l.company_id AND t.id=l.inv_transaction_id;
                    ALTER TABLE serial_transaction ADD COLUMN header_id bigint, ADD COLUMN to_lot_id bigint;
                    UPDATE serial_transaction s SET header_id=t.inv_header_id FROM inv_transaction t
                        WHERE t.company_id=s.company_id AND t.id=s.transaction_id;
                    CREATE TABLE warehouse(id bigint,company_id bigint,code text,name text);
                    INSERT INTO warehouse VALUES(1,137,'WH-1','Warehouse 1');
                    CREATE TABLE lot_history(id bigint,company_id bigint,status int,command text,action text,
                        lot_id bigint,parent_id bigint,parent_type text,item_id bigint,trans_date timestamptz,source_his_ids bigint[],create_date timestamptz);
                    """);
                NamedParameterJdbcTemplate fixtureJdbc = new NamedParameterJdbcTemplate(dataSource);
                PurchaseMovementRepository repository = new PurchaseMovementRepository(fixtureJdbc);
                ReflectionTestUtils.setField(repository, "schema", schema);
                PurchaseMovementService movementService = new PurchaseMovementService(repository,
                        PurchaseMovementPostgresTest.mdFixture(fixtureJdbc, schema));
                PurchaseMovementRequest request = request();
                List<PurchaseTransactionMovement> rows = movementService.find(RequestContext.of(137L, "test"), request);
                assertThat(rows).hasSize(10);
                assertThat(rows).noneMatch(row -> "FOREIGN".equals(row.itemCode()) || "USD".equals(row.currency()));
                List<PurchaseTransactionMovement> receipts = rows.stream().filter(row -> row.transactionId() == 200L).toList();
                assertThat(receipts).hasSize(3).allMatch(row -> "GR-CUR".equals(row.sourceGrCode()) && row.sourceGrTransactionId() == 502L);
                assertThat(receipts).allMatch(row -> row.transactionAmount().compareTo(new BigDecimal("100")) == 0 && !row.reversal());
                assertThat(receipts.stream().map(PurchaseTransactionMovement::quantity).reduce(BigDecimal.ZERO, BigDecimal::add))
                        .isEqualByComparingTo("6");
                assertThat(receipts).allMatch(row -> "KG".equals(row.unit()));
                assertThat(receipts.stream().filter(row -> "LOT-CUR-A".equals(row.lotCode())).findFirst().orElseThrow().serialNumbers())
                        .isEqualTo("SUP1, SUP2");
                List<PurchaseTransactionMovement> increases = rows.stream().filter(row -> row.transactionId() == 300L).toList();
                assertThat(increases).hasSize(2).allMatch(row -> row.quantity().signum() == 0);
                assertThat(increases).allMatch(row -> row.transactionAmount().compareTo(new BigDecimal("22000")) == 0);
                assertThat(increases).allMatch(row -> "GR-OLD".equals(row.sourceGrCode()) && row.sourceGrTransactionId() == 501L);
                assertThat(rows.stream().filter(row -> row.transactionId() == 400L).findFirst().orElseThrow().transactionAmount())
                        .isEqualByComparingTo("-15000");
                assertThat(rows).filteredOn(row -> row.transactionId() == 500L).allMatch(row -> row.reversal()
                        && row.transactionAmount().compareTo(new BigDecimal("100")) == 0);
                assertThat(rows).filteredOn(row -> row.transactionId() == 500L)
                        .allMatch(row -> "GR-CUR".equals(row.sourceGrCode()) && row.sourceGrTransactionId() == 502L);
                assertThat(rows).anyMatch(row -> row.documentDate().equals(request.getToDate()));
                assertThat(rows).allMatch(row -> !row.documentDate().isBefore(request.getFromDate()) && !row.documentDate().isAfter(request.getToDate()));

                // Payload dev 137 đã từng lỗi parser tại alias transaction: chỉ GR, không lọc hàng.
                PurchaseMovementRequest reportedFilter = request();
                reportedFilter.setToDate(Instant.parse("2026-10-22T16:59:59.999Z"));
                reportedFilter.setTransactions(List.of("GR"));
                reportedFilter.setItemCodes(List.of());
                reportedFilter.setItemKeyword("");
                assertThat(movementService.find(RequestContext.of(137L, "test"), reportedFilter))
                        .hasSize(6)
                        .allMatch(row -> "GR".equals(row.transaction()));

                request.setTransactions(List.of("ADJ-OUT"));
                assertThat(movementService.find(RequestContext.of(137L, "test"), request)).hasSize(1);
                request.setItemKeyword("hẠt nhỰa");
                assertThat(movementService.find(RequestContext.of(137L, "test"), request)).hasSize(1);
                request.setItemCodes(List.of("OTHER"));
                assertThat(movementService.find(RequestContext.of(137L, "test"), request)).isEmpty();

                fixture.execute("""
                    INSERT INTO inv_header(id,company_id,document_date,code,document_no,transaction,trans_type,currency,ref_type,status,trans_date)
                        VALUES (31,137,'2026-10-14Z','ADJ-MIX','GL-MIX','ADJ-IN','ADJ-IN','VND',NULL,1,'2026-10-14Z');
                    INSERT INTO inv_transaction(id,company_id,inv_header_id,status,item_id,lot_id,ref_header_code,ref_id,unit,base_unit,quantity,base_quantity,unit_cost,total_amount)
                        VALUES (350,137,31,1,1,1000,NULL,NULL,'KG','KG',5,5,0,100);
                    INSERT INTO lot_master(id,company_id,code) VALUES (9999,137,'NON-PURCHASE');
                    INSERT INTO lot_transaction(id,company_id,inv_transaction_id,status,lot_id,quantity,unit,unit_cost)
                        VALUES (351,137,350,1,1000,2,'KG',0),(352,137,350,1,9999,3,'KG',0);
                    """);
                assertThat(movementService.find(RequestContext.of(137L, "test"), request()).stream().filter(row -> row.transactionId() == 350L).toList())
                        .hasSize(2).extracting(PurchaseTransactionMovement::sourceCount).containsExactly(1, 0);

                fixture.execute("""
                    INSERT INTO inv_header(id,company_id,document_date,code,document_no,transaction,trans_type,currency,ref_type,status,trans_date)
                        VALUES (11,137,'2026-09-02Z','INV-MIX','PKT-MIX','GR','GR-PO','VND',NULL,1,'2026-09-02Z');
                    INSERT INTO inv_transaction(id,company_id,inv_header_id,status,item_id,lot_id,ref_header_code,ref_id,unit,base_unit,quantity,base_quantity,unit_cost,total_amount)
                        VALUES (110,137,11,1,1,1000,'GR-OTHER',599,'KG','KG',1,1,1,1);
                    """);
                assertThat(movementService.find(RequestContext.of(137L, "test"), request()))
                        .anyMatch(row -> row.transactionId() == 400L && row.sourceCount() == 2);
            } finally {
                fixture.execute("DROP SCHEMA " + schema + " CASCADE");
            }
        }
    }

    private PurchaseMovementRequest request() {
        PurchaseMovementRequest request = new PurchaseMovementRequest();
        request.setFromDate(Instant.parse("2026-09-30T17:00:00Z"));
        request.setToDate(Instant.parse("2026-10-31T16:59:59Z"));
        request.setTransactions(List.of("GR", "ADJ-IN", "ADJ-OUT"));
        return request;
    }
    /** Isolated fixture đóng vai response MD; production không đọc các bảng danh mục này. */
    static MdInventoryCatalog mdFixture(NamedParameterJdbcTemplate jdbc, String schema) {
        if (!schema.matches("[a-zA-Z_][a-zA-Z0-9_]*")) {
            throw new IllegalArgumentException("Invalid fixture schema");
        }
        ItemSharedService items = mock(ItemSharedService.class);
        WarehouseSharedService warehouses = mock(WarehouseSharedService.class);
        when(items.findMapByIds(anyLong(), anyString(), anySet())).thenAnswer(call -> {
            Map<Long, ItemDTO> result = new LinkedHashMap<>();
            for (ItemDTO item : jdbc.query("SELECT id, code, name FROM " + schema
                            + ".item WHERE company_id = :companyId AND id IN (:ids)",
                    Map.of("companyId", call.getArgument(0), "ids", call.getArgument(2)),
                    (row, index) -> ItemDTO.builder().id(row.getLong("id")).code(row.getString("code"))
                            .name(row.getString("name")).build())) {
                result.put(item.getId(), item);
            }
            return result;
        });
        when(warehouses.findMapByIds(anyLong(), anyString(), anySet())).thenAnswer(call -> {
            Map<Long, WarehouseDTO> result = new LinkedHashMap<>();
            for (WarehouseDTO warehouse : jdbc.query("SELECT id, code, name FROM " + schema
                            + ".warehouse WHERE company_id = :companyId AND id IN (:ids)",
                    Map.of("companyId", call.getArgument(0), "ids", call.getArgument(2)),
                    (row, index) -> WarehouseDTO.builder().id(row.getLong("id")).code(row.getString("code"))
                            .name(row.getString("name")).build())) {
                result.put(warehouse.getId(), warehouse);
            }
            return result;
        });
        return new MdInventoryCatalog(mock(CategorySharedService.class), items, mock(SiteSharedService.class),
                warehouses, mock(WarehouseLocationSharedService.class));
    }

}
