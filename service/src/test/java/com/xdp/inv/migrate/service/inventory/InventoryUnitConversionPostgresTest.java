package com.xdp.inv.migrate.service.inventory;

import com.xdp.inv.migrate.dto.wac.WacRecalculateRequest;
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
            sql.execute("INSERT INTO fixture.item_exchange(id,company_id,item_id,from_unit,to_unit,rate)"
                    + " VALUES(401,137,21,'BOX','EA',0.25)");

            // Query validation thực tế trong log prod phải chạy được cả khi chưa có dòng invalid.
            service.validateTransactionUnits(137L, new WacRecalculateRequest());
            Map<String, Object> snapshot = jdbc.queryForMap(InventoryUnitConversionSql.withEvidence("""
                    SELECT rate,pg_typeof(rate)::text AS rate_type
                    FROM inventory_unit_snapshots WHERE id=101
                    """), Map.of("companyId", 137L));
            assertThat(snapshot.get("rate")).isInstanceOf(BigDecimal.class);
            assertThat((BigDecimal) snapshot.get("rate")).isEqualByComparingTo("3");
            assertThat(snapshot.get("rate_type")).isEqualTo("numeric");

            List<Map<String, Object>> evidence = jdbc.queryForList(InventoryUnitConversionSql.withEvidence("""
                    SELECT evidence_source,base_quantity,pg_typeof(base_quantity)::text AS quantity_type
                    FROM inventory_unit_evidence WHERE id=101 ORDER BY evidence_source
                    """), Map.of("companyId", 137L));
            assertThat(evidence).hasSize(3);
            for (Map<String, Object> row : evidence) {
                assertThat(row.get("quantity_type")).isEqualTo("numeric");
                assertThat((BigDecimal) row.get("base_quantity")).isEqualByComparingTo("0.9");
            }

            List<Map<String, Object>> rates = jdbc.queryForList(InventoryUnitConversionSql.withEvidence("""
                    WITH selected AS (SELECT item_id,rate FROM scm_inv_service.item_exchange)
                    SELECT item_id,rate,pg_typeof(rate)::text AS rate_type FROM selected ORDER BY item_id
                    """), Map.of("companyId", 137L));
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
            assertThatThrownBy(() -> service.validateTransactionUnits(137L, new WacRecalculateRequest()))
                    .isInstanceOfSatisfying(InventoryWorkspaceValidationException.class,
                            failure -> assertThat(failure.getReport().toString())
                                    .contains("UNIT_CONVERSION", "GR-NONTERMINATING"));
            sql.execute("UPDATE fixture.inv_transaction SET quantity=2,base_quantity=6");
            sql.execute("INSERT INTO fixture.lot_transaction"
                    + "(id,company_id,inv_header_id,inv_transaction_id,item_id,unit,quantity)"
                    + " VALUES(201,137,1,101,20,'EA',8)");
            assertThatThrownBy(() -> service.validateTransactionUnits(137L, new WacRecalculateRequest()))
                    .isInstanceOf(InventoryWorkspaceValidationException.class);
            assertThat(jdbc.queryForObject("SELECT base_quantity::numeric FROM scm_inv_service.inv_transaction"
                    + " WHERE id=101", Map.of(), BigDecimal.class)).isEqualByComparingTo("6");
        });
    }
}
