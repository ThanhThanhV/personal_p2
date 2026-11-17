package com.xdp.inv.migrate.service.inventory;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.xdp.inv.migrate.dto.wac.WacRecalculateRequest;
import com.xdp.lib.dto.RequestContext;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

import java.math.BigDecimal;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/** Tái hiện schema số thực cũ của prod trên PostgreSQL riêng, không ALTER DB runtime. */
@EnabledIfEnvironmentVariable(named = "WAC_POSTGRES_TEST", matches = "true")
class InventoryUnitConversionPostgresTest {

    @Test
    void movementLookupsDoNotRescanAllCompanyConversionsForEveryRow() throws Exception {
        InventoryDocumentPostgresTest.runFixture((sql, jdbc, service) -> {
            sql.execute("INSERT INTO fixture.inv_header(id,company_id,code,transaction,trans_type)"
                    + " VALUES(1,137,'GR-CONVERSION-PERFORMANCE','GR','GR')");
            sql.execute("INSERT INTO fixture.inv_transaction"
                    + "(id,company_id,inv_header_id,item_id,unit,quantity,unit_cost,total_amount)"
                    + " SELECT n,137,1,20,'EA',10,20,200 FROM generate_series(101,1500) n");
            sql.execute("INSERT INTO fixture.item_exchange(id,company_id,item_id,from_unit,to_unit,rate)"
                    + " SELECT n,137,n+20,'BOX','EA',10 FROM generate_series(1,3352) n");
            // Phục hồi từ snapshot vẫn phải xuất hiện khi không có cấu hình; tenant khác không được chen vào.
            sql.execute("INSERT INTO fixture.inv_transaction"
                    + "(id,company_id,inv_header_id,item_id,unit,quantity,unit_cost,total_amount,"
                    + "base_unit,base_quantity)"
                    + " VALUES(2000,137,1,20,'BOX',2,60,120,'EA',6)");
            sql.execute("INSERT INTO fixture.lot_transaction"
                    + "(id,company_id,inv_header_id,inv_transaction_id,item_id,unit,quantity,unit_cost)"
                    + " VALUES(3000,137,1,2000,20,'EA',6,20)");
            sql.execute("INSERT INTO fixture.item_exchange(id,company_id,item_id,from_unit,to_unit,rate)"
                    + " VALUES(4000,138,20,'BOX','EA',999)");
            sql.execute("CREATE INDEX item_exchange_company_item_perf ON fixture.item_exchange(company_id,item_id)");

            String movements = InventoryDocumentMovements.rows("");
            Map<String, Object> params = Map.of("companyId", 137L, "headerIds", List.of(1L),
                    "mdItems", service.loadCatalog(RequestContext.of(137L, "tester")));
            String explain = jdbc.queryForObject("EXPLAIN (ANALYZE, FORMAT JSON) " + movements,
                    params, String.class);
            JsonNode plan = new ObjectMapper().readTree(explain).get(0).get("Plan");
            // Kiểm số row thực sự bị quét, không dùng ngưỡng thời gian phụ thuộc CPU/máy CI.
            assertThat(exchangeRowsScanned(plan)).isLessThan(50_000L);
            List<Map<String, Object>> rows = jdbc.queryForList(movements, params);
            assertThat(rows).hasSize(1401);
            Map<String, Object> recovered = rows.stream()
                    .filter(row -> Long.valueOf(2000L).equals(row.get("inv_transaction_id")))
                    .findFirst().orElseThrow();
            assertThat((BigDecimal) recovered.get("quantity")).isEqualByComparingTo("6");
            assertThat((BigDecimal) recovered.get("unit_factor")).isEqualByComparingTo("1");
            assertThat((BigDecimal) recovered.get("unit_cost")).isEqualByComparingTo("20");
            assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM scm_inv_service.item_exchange",
                    Map.of(), Long.class)).isEqualTo(3353L);
        });
    }

    private static long exchangeRowsScanned(JsonNode node) {
        boolean exchangeScan = "inventory_rebuild_exchange".equals(node.path("CTE Name").asText())
                || "item_exchange".equals(node.path("Relation Name").asText());
        long scanned = exchangeScan ? node.path("Actual Loops").asLong()
                * (node.path("Actual Rows").asLong() + node.path("Rows Removed by Filter").asLong()) : 0;
        for (JsonNode child : node.path("Plans")) {
            scanned += exchangeRowsScanned(child);
        }
        return scanned;
    }

    @ParameterizedTest
    @CsvSource({
            "numeric,numeric,numeric,numeric,numeric",
            "double precision,numeric,numeric,numeric,numeric",
            "numeric,double precision,numeric,numeric,numeric",
            "numeric,numeric,double precision,numeric,numeric",
            "numeric,numeric,numeric,double precision,numeric",
            "numeric,numeric,numeric,numeric,double precision",
            "double precision,double precision,double precision,double precision,double precision",
            "real,real,real,real,real"
    })
    void exactEvidenceRemainsNumericAcrossLegacyAndMixedSchemas(
            String transactionQuantity, String snapshotQuantity, String lotQuantity, String historyQuantity,
            String exchangeRate
    ) throws Exception {
        InventoryDocumentPostgresTest.runFixture((sql, jdbc, service) -> {
            // Tên/kiểu do fixture cố định, không có dữ liệu người dùng hoặc URL môi trường trong DDL.
            sql.execute("ALTER TABLE fixture.inv_transaction ALTER COLUMN quantity TYPE " + transactionQuantity);
            sql.execute("ALTER TABLE fixture.inv_transaction ALTER COLUMN base_quantity TYPE " + snapshotQuantity);
            sql.execute("ALTER TABLE fixture.lot_transaction ALTER COLUMN quantity TYPE " + lotQuantity);
            sql.execute("ALTER TABLE fixture.lot_history ALTER COLUMN quantity TYPE " + historyQuantity);
            sql.execute("ALTER TABLE fixture.item_exchange ALTER COLUMN rate TYPE " + exchangeRate);
            sql.execute("INSERT INTO fixture.inv_header(id,company_id,code,transaction,trans_type)"
                    + " VALUES(1,137,'GR-DECIMAL','GR','GR')");
            sql.execute("INSERT INTO fixture.inv_transaction"
                    + "(id,company_id,inv_header_id,item_id,unit,quantity,base_unit,base_quantity)"
                    + " VALUES(101,137,1,20,'BOX',0.3,'EA',0.9)");
            sql.execute("INSERT INTO fixture.lot_transaction"
                    + "(id,company_id,inv_header_id,inv_transaction_id,item_id,unit,quantity)"
                    + " SELECT n,137,1,101,20,'EA',0.3 FROM generate_series(201,203) n");
            sql.execute("INSERT INTO fixture.lot_history"
                    + "(id,company_id,inv_header_id,inv_transaction_id,item_id,unit,quantity,command)"
                    + " SELECT n,137,1,101,20,'EA',0.3,'INCREASE' FROM generate_series(301,303) n");
            sql.execute("INSERT INTO fixture.item(id,company_id,code,unit) VALUES(21,137,'OTHER','EA')");
            sql.execute("INSERT INTO fixture.item_site(id,company_id,item_id,unit) VALUES(21,137,21,'EA')");
            sql.execute("INSERT INTO fixture.item_exchange(id,company_id,item_id,from_unit,to_unit,rate)"
                    + " VALUES(401,137,21,'BOX','EA',0.25)");

            // Query validation thực tế trong log prod phải chạy được cả khi chưa có dòng invalid.
            service.validateTransactionUnits(RequestContext.of(137L, "tester"), new WacRecalculateRequest());
            Map<String, Object> snapshot = jdbc.queryForMap(InventoryUnitConversionSql.withCatalogEvidence("""
                    SELECT rate,pg_typeof(rate)::text AS rate_type
                    FROM inventory_unit_snapshots WHERE id=101
                    """), Map.of("companyId", 137L, "mdItems", service.loadCatalog(RequestContext.of(137L, "tester"))));
            assertThat(snapshot.get("rate")).isInstanceOf(BigDecimal.class);
            assertThat((BigDecimal) snapshot.get("rate")).isEqualByComparingTo("3");
            assertThat(snapshot.get("rate_type")).isEqualTo("numeric");

            List<Map<String, Object>> evidence = jdbc.queryForList(InventoryUnitConversionSql.withCatalogEvidence("""
                    SELECT evidence_source,base_quantity,pg_typeof(base_quantity)::text AS quantity_type
                    FROM inventory_unit_evidence WHERE id=101 ORDER BY evidence_source
                    """), Map.of("companyId", 137L, "mdItems", service.loadCatalog(RequestContext.of(137L, "tester"))));
            assertThat(evidence).hasSize(3);
            for (Map<String, Object> row : evidence) {
                assertThat(row.get("quantity_type")).isEqualTo("numeric");
                assertThat((BigDecimal) row.get("base_quantity")).isEqualByComparingTo("0.9");
            }

            List<Map<String, Object>> rates = jdbc.queryForList(InventoryUnitConversionSql.withCatalogEvidence("""
                    WITH selected AS (SELECT item_id,rate FROM inventory_rebuild_exchange)
                    SELECT item_id,rate,pg_typeof(rate)::text AS rate_type FROM selected ORDER BY item_id
                    """), Map.of("companyId", 137L, "mdItems", service.loadCatalog(RequestContext.of(137L, "tester"))));
            assertThat(rates).hasSize(2).allMatch(row -> "numeric".equals(row.get("rate_type")));
            assertThat((BigDecimal) rates.getFirst().get("rate")).isEqualByComparingTo("3");
            assertThat((BigDecimal) rates.getLast().get("rate")).isEqualByComparingTo("0.25");
            assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM scm_inv_service.item_exchange",
                    Map.of(), Long.class)).isEqualTo(1L);
        });
    }

    @Test
    void legacyFloatingPointDoesNotAllowNonTerminatingOrConflictingConversion() throws Exception {
        InventoryDocumentPostgresTest.runFixture((sql, jdbc, service) -> {
            sql.execute("ALTER TABLE fixture.inv_transaction ALTER COLUMN quantity TYPE double precision");
            sql.execute("ALTER TABLE fixture.inv_transaction ALTER COLUMN base_quantity TYPE double precision");
            sql.execute("INSERT INTO fixture.inv_header(id,company_id,code,transaction,trans_type)"
                    + " VALUES(1,137,'GR-NONTERMINATING','GR','GR')");
            sql.execute("INSERT INTO fixture.inv_transaction"
                    + "(id,company_id,inv_header_id,item_id,unit,quantity,base_unit,base_quantity)"
                    + " VALUES(101,137,1,20,'BOX',3,'EA',1)");
            assertThatThrownBy(() -> service.validateTransactionUnits(
                    RequestContext.of(137L, "tester"), new WacRecalculateRequest()))
                    .isInstanceOfSatisfying(InventoryWorkspaceValidationException.class,
                            failure -> assertThat(failure.getReport().toString())
                                    .contains("UNIT_CONVERSION", "GR-NONTERMINATING"));
            sql.execute("UPDATE fixture.inv_transaction SET quantity=2,base_quantity=6");
            sql.execute("INSERT INTO fixture.lot_transaction"
                    + "(id,company_id,inv_header_id,inv_transaction_id,item_id,unit,quantity)"
                    + " VALUES(201,137,1,101,20,'EA',8)");
            assertThatThrownBy(() -> service.validateTransactionUnits(
                    RequestContext.of(137L, "tester"), new WacRecalculateRequest()))
                    .isInstanceOf(InventoryWorkspaceValidationException.class);
            assertThat(jdbc.queryForObject("SELECT base_quantity::numeric FROM scm_inv_service.inv_transaction"
                    + " WHERE id=101", Map.of(), BigDecimal.class)).isEqualByComparingTo("6");
        });
    }
}
