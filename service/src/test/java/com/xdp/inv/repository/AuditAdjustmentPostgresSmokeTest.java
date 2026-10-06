package com.xdp.inv.repository;

import com.xdp.inv.repository.custom.InvTransactionCustomRepo;
import com.xdp.lib.dto.RequestContext;
import com.xdp.scm_inv.sdk.dto.InvTransactionDTO;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.core.io.ByteArrayResource;
import org.springframework.jdbc.datasource.init.ScriptUtils;

import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.sql.DriverManager;
import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

/** Chi ghi vao schema fixture rieng tren PostgreSQL; rollback ca DDL va du lieu khi ket thuc. */
@EnabledIfEnvironmentVariable(named = "AUDIT_ADJUSTMENT_PG_TEST", matches = "true")
class AuditAdjustmentPostgresSmokeTest {
    @Test
    void migrateVaBatchTrenPostgresCompany137KhongDoiDuLieuNghiepVu() throws Exception {
        try (var connection = DriverManager.getConnection(System.getenv("AUDIT_DB_URL"),
                System.getenv("AUDIT_DB_USER"), System.getenv("AUDIT_DB_PASSWORD"))) {
            connection.setAutoCommit(false);
            String schema = "inv_audit_test_" + UUID.randomUUID().toString().replace("-", "");
            try {
                try (var statement = connection.createStatement()) {
                    statement.execute("SET LOCAL statement_timeout = '15s'");
                    statement.execute("CREATE SCHEMA " + schema);
                    // Sao chep cau truc hien tai, khong sao chep du lieu company tren dev/beta.
                    for (String table : List.of("inv_header", "inv_transaction", "inv_audit", "inv_audit_detail",
                            "item", "lot_master", "warehouse_location")) {
                        statement.execute("CREATE TABLE " + schema + "." + table
                                + " AS SELECT * FROM scm_inv_service." + table + " WITH NO DATA");
                    }
                    statement.execute("ALTER TABLE " + schema + ".inv_transaction ADD COLUMN IF NOT EXISTS ref_type VARCHAR(50)");
                    statement.execute("INSERT INTO " + schema + ".inv_audit(id,company_id,code,site_id,warehouse_id,status)"
                            + " VALUES (10,137,'AUDIT-TEST',2,3,1)");
                    statement.execute("INSERT INTO " + schema + ".inv_audit_detail(id,company_id,audit_id,item_id,lot_id)"
                            + " VALUES (11,137,10,1,4)");
                    statement.execute("INSERT INTO " + schema + ".inv_header(id,company_id,code,type,transaction,ref_code,status)"
                            + " VALUES (90,137,'ADJ-TEST','AUDIT','ADJ-OUT','AUDIT-TEST',1)");
                    statement.execute("INSERT INTO " + schema + ".inv_transaction(id,company_id,inv_header_id,item_id,lot_id,quantity,unit)"
                            + " VALUES (100,137,90,1,4,2,'KG')");
                }
                Path migration = Path.of("src/main/resources/db/migration/V20261002_01__audit_adjustment_and_location.sql");
                String script = Files.readString(migration).replace("scm_inv_service.", schema + ".");
                ScriptUtils.executeSqlScript(connection, new ByteArrayResource(script.getBytes(StandardCharsets.UTF_8)));
                // Thu lai migration de kiem tra IF EXISTS va backfill khong bi nhan doi.
                ScriptUtils.executeSqlScript(connection, new ByteArrayResource(script.getBytes(StandardCharsets.UTF_8)));
                try (var statement = connection.createStatement();
                     var result = statement.executeQuery("SELECT ref_type,ref_id,ref_header_code FROM " + schema + ".inv_transaction WHERE id=100")) {
                    assertThat(result.next()).isTrue();
                    assertThat(result.getString(1)).isEqualTo("AUDIT");
                    assertThat(result.getLong(2)).isEqualTo(11L);
                    assertThat(result.getString(3)).isEqualTo("AUDIT-TEST");
                }
                InvTransactionCustomRepo custom = new InvTransactionCustomRepo() {
                    @Override public String getDBSchema() { return schema; }
                };
                var row = InvTransactionDTO.builder().id(101L).isNew(true).invHeaderId(90L)
                        .itemId(1L).siteId(2L).warehouseId(3L).lotId(4L).pricingMethod("LOT")
                        .refType("AUDIT").refId(11L).refHeaderCode("AUDIT-TEST").refCode("AUDIT-TEST")
                        .quantity(BigDecimal.ONE).unit("KG").build();
                custom.processSaveAll(connection, RequestContext.of(137L, "audit-fixture"), List.of(row));
                row.setNew(false); row.setQuantity(new BigDecimal("3"));
                custom.processSaveAll(connection, RequestContext.of(137L, "audit-fixture"), List.of(row));
                try (var statement = connection.createStatement();
                     var result = statement.executeQuery("SELECT ref_type,ref_id,quantity FROM " + schema + ".inv_transaction WHERE id=101")) {
                    assertThat(result.next()).isTrue();
                    assertThat(result.getString(1)).isEqualTo("AUDIT");
                    assertThat(result.getLong(2)).isEqualTo(11L);
                    assertThat(result.getBigDecimal(3)).isEqualByComparingTo("3");
                }
                // Query picker that tren PostgreSQL, chi dung fixture company 137 trong schema rollback.
                try (var statement = connection.createStatement()) {
                    statement.execute("INSERT INTO " + schema + ".item(id,company_id,code) VALUES (1,137,'ITEM-TEST')");
                    statement.execute("INSERT INTO " + schema + ".lot_master(id,company_id,code,item_id,site_id,warehouse_id,location_id) VALUES (4,137,'LOT-TEST',1,2,3,5)");
                    statement.execute("INSERT INTO " + schema + ".warehouse_location(id,company_id,warehouse_id,code,name)"
                            + " VALUES (5,137,3,'LOC-TEST','Test location')");
                    statement.execute("UPDATE " + schema + ".inv_audit SET location_id=5 WHERE id=10");
                    statement.execute("UPDATE " + schema + ".inv_audit_detail SET unit='KG',unit_cost=1,discrepancy=-10 WHERE id=11");
                }
                var picker = new com.xdp.inv.repository.custom.AuditAdjustmentOptionsCustomRepo(
                        new org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate(
                                new org.springframework.jdbc.datasource.SingleConnectionDataSource(connection, true)));
                org.springframework.test.util.ReflectionTestUtils.setField(picker, "dbSchema", schema);
                var request = new com.xdp.inv.dto.request.AuditAdjustmentOptionsRequest();
                request.setDirection("ADJ-OUT"); request.setAuditCodes(java.util.Set.of("AUDIT-TEST")); request.setLocationId(5L);
                var ctx = RequestContext.of(137L, "audit-fixture"); var page = org.springframework.data.domain.PageRequest.of(0, 1);
                assertThat(picker.findHeaders(ctx, request, page, java.util.Map.of()).getContent())
                        .singleElement().satisfies(option -> {
                            assertThat(option.locationCode()).isEqualTo("LOC-TEST");
                            assertThat(option.locationName()).isEqualTo("Test location");
                        });
                assertThat(picker.findDetails(ctx, request, java.util.Map.of())).singleElement()
                        .satisfies(option -> {
                            assertThat(option.remainingQuantity()).isEqualByComparingTo("5");
                            assertThat(option.locationCode()).isEqualTo("LOC-TEST");
                            assertThat(option.locationName()).isEqualTo("Test location");
                        });
                try (var statement = connection.createStatement()) {
                    statement.execute("UPDATE " + schema + ".inv_audit SET location_id=6 WHERE id=10");
                }
                assertThat(picker.findHeaders(ctx, request, page, java.util.Map.of()).getTotalElements()).isZero();
                assertThat(picker.findDetails(ctx, request, java.util.Map.of())).isEmpty();
            } finally {
                // Rollback luon ca khi assertion/SQL loi; khong de lai schema test.
                connection.rollback();
            }
        }
    }
}
