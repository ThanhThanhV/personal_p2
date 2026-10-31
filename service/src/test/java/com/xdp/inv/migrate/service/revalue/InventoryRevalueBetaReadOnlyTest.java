package com.xdp.inv.migrate.service.revalue;

import com.fasterxml.jackson.databind.node.ObjectNode;
import com.xdp.inv.migrate.dto.inventory.InventoryRevalueRequest;
import com.xdp.inv.migrate.service.inventory.InventoryWorkspaceValidationException;
import com.xdp.inv.service.header.InvHeaderWriter;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.springframework.jdbc.datasource.SingleConnectionDataSource;
import org.springframework.test.util.ReflectionTestUtils;

import java.nio.file.Files;
import java.nio.file.Path;
import java.sql.Connection;
import java.sql.Statement;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;

/** Chỉ khảo sát/check calculator trên beta được chỉ định, không service startup/DDL/DML hoặc apply. */
@EnabledIfEnvironmentVariable(named = "REVALUE_BETA_READONLY_TEST", matches = "true")
class InventoryRevalueBetaReadOnlyTest {

    private static final long COMPANY = 8399534749773824L;

    @Test
    void inspectAuthorizedCompanyWithReadOnlyTransactionAndRecordDataBlockers() throws Exception {
        Map<String, String> config = new HashMap<>();
        for (String line : Files.readAllLines(Path.of(System.getenv("REVALUE_BETA_CONFIG")))) {
            if (line.matches("^[A-Z_]+:.*")) {
                int at = line.indexOf(':');
                config.put(line.substring(0, at), line.substring(at + 1).split(" #", 2)[0].trim()
                        .replace("\"", "").replace("'", ""));
            }
        }
        assertThat(config.get("DB_NAME")).isEqualTo("nspace");
        assertThat(config.get("ROUTE_CONTEXT")).contains("beta-api");
        String url = "jdbc:postgresql://" + config.get("DB_HOST") + ":" + config.get("DB_PORT")
                + "/nspace?connectTimeout=10&socketTimeout=30";
        DriverManagerDataSource source = new DriverManagerDataSource(url, config.get("DB_USERNAME"), config.get("DB_PASSWORD"));
        ObjectNode result = RevalueRows.JSON.createObjectNode().put("companyId", COMPANY)
                .put("database", "nspace").put("mode", "READ_ONLY_SOURCE_AND_CALCULATOR_CHECK")
                .put("httpDeployedApiVerified", false).put("periodAndRedisIntegrationVerified", false);
        try (Connection connection = source.getConnection(); Statement statement = connection.createStatement()) {
            connection.setReadOnly(true);
            connection.setAutoCommit(false);
            statement.execute("SET LOCAL statement_timeout='20s'");
            // Dùng connection read-only này cho mọi query; không mở connection runtime có quyền ghi ngoài transaction.
            NamedParameterJdbcTemplate named = new NamedParameterJdbcTemplate(new SingleConnectionDataSource(connection, true));
            assertThat(named.queryForObject("SELECT current_database()", Map.of(), String.class)).isEqualTo("nspace");
            assertThat(named.queryForObject("SELECT current_setting('transaction_read_only')", Map.of(), String.class)).isEqualTo("on");
            InventoryRevalueRepository repository = new InventoryRevalueRepository(named, source, mock(InvHeaderWriter.class));
            ReflectionTestUtils.setField(repository, "schema", "scm_inv_service");
            List<Map<String, Object>> candidates = named.queryForList("""
                    SELECT h.code,t.id,t.item_id FROM scm_inv_service.inv_header h
                    JOIN scm_inv_service.inv_transaction t ON t.company_id=h.company_id AND t.inv_header_id=h.id AND t.status<>0
                    WHERE h.company_id=:companyId AND h.status=1 AND h.transaction='GR'
                      AND COALESCE(h.trans_type,'')<>'GR-PROD'
                    ORDER BY h.trans_date DESC,h.id,t.id LIMIT 1
                    """, Map.of("companyId", COMPANY));
            assertThat(candidates).hasSize(1);
            Map<String, Object> candidate = candidates.getFirst();
            String code = (String) candidate.get("code");
            long transaction = ((Number) candidate.get("id")).longValue();
            long item = ((Number) candidate.get("item_id")).longValue();
            String before = fingerprint(named, item);
            result.put("rootCode", code).put("transactionId", transaction).put("itemId", item);
            long start = System.nanoTime();
            try {
                RevalueRows snapshot = repository.snapshot(COMPANY, Set.of(item));
                InventoryRevalueRequest request = RevalueFixture.request(code, transaction, null);
                request.getDocuments().getFirst().setExpectedVersion(null);
                request.getDocuments().getFirst().getItems().getFirst().setExpectedVersion(null);
                InventoryRevalueCalculator.Calculation calculation = new InventoryRevalueCalculator(snapshot, Set.of(item)).calculate(request);
                result.put("sourceReady", true).put("movements", calculation.movements())
                        .put("changedRows", snapshot.changes().size()).put("pricingScope", calculation.pricingScope());
            } catch (InventoryWorkspaceValidationException blocker) {
                result.put("sourceReady", false).put("message", blocker.getMessage());
                result.set("report", RevalueRows.JSON.valueToTree(blocker.getReport()));
            }
            result.put("elapsedMs", (System.nanoTime() - start) / 1_000_000);
            assertThat(fingerprint(named, item)).isEqualTo(before);
            result.put("sourceFingerprintUnchanged", true);
            connection.rollback();
        }
        Files.writeString(Path.of(System.getenv("REVALUE_BETA_REPORT")), result.toPrettyString());
    }

    private String fingerprint(NamedParameterJdbcTemplate jdbc, long item) {
        return jdbc.queryForObject("""
                SELECT md5(COALESCE(string_agg(row_data::text,'' ORDER BY table_name,id),'')) FROM (
                  SELECT 'inv_transaction' table_name,t.id,to_jsonb(t) row_data FROM scm_inv_service.inv_transaction t
                    WHERE t.company_id=:companyId AND t.item_id=:item
                  UNION ALL SELECT 'lot_transaction',t.id,to_jsonb(t) FROM scm_inv_service.lot_transaction t
                    WHERE t.company_id=:companyId AND t.item_id=:item
                  UNION ALL SELECT 'lot_master',t.id,to_jsonb(t) FROM scm_inv_service.lot_master t
                    WHERE t.company_id=:companyId AND t.item_id=:item
                  UNION ALL SELECT 'item_site',t.id,to_jsonb(t) FROM scm_inv_service.item_site t
                    WHERE t.company_id=:companyId AND t.item_id=:item
                ) source
                """, Map.of("companyId", COMPANY, "item", item), String.class);
    }
}
