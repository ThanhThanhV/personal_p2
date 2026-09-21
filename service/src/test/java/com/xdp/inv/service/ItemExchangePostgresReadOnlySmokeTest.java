package com.xdp.inv.service;

import com.xdp.inv.service.support.ItemExchangeBidirectionalGraph;
import com.xdp.scm_inv.sdk.dto.ItemDTO;
import com.xdp.scm_inv.sdk.dto.ItemExchangeDTO;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import java.math.BigDecimal;
import java.sql.DriverManager;
import java.util.*;
import static org.assertj.core.api.Assertions.assertThat;

/** Audit tuy chon o che do READ ONLY, khong khoi dong Spring hoac Flyway. */
@EnabledIfEnvironmentVariable(named = "ITEM_EXCHANGE_DB_AUDIT", matches = "true")
class ItemExchangePostgresReadOnlySmokeTest {
    @Test void auditsMigrationAndConversionReleaseGates() throws Exception {
        long companyId = Long.parseLong(required("AUDIT_CID"));
        try (var connection = DriverManager.getConnection(required("AUDIT_DB_URL"), required("AUDIT_DB_USER"), required("AUDIT_DB_PASSWORD"))) {
            connection.setReadOnly(true);
            connection.setAutoCommit(false);
            try (var statement = connection.createStatement()) {
                statement.execute("SET TRANSACTION READ ONLY");
                statement.execute("SET LOCAL statement_timeout = '30s'");
                try (var result = statement.executeQuery("SHOW transaction_read_only")) {
                    assertThat(result.next()).isTrue();
                    assertThat(result.getString(1)).isEqualTo("on");
                }
                try (var result = statement.executeQuery("SELECT count(*) FROM information_schema.columns WHERE table_schema='scm_inv_service' AND ((table_name='item_exchange' AND column_name='whole_quantity_only' AND data_type='boolean') OR (table_name='item_exchange_history' AND column_name='whole_quantity_only' AND data_type='boolean') OR (table_name='item_exchange_history' AND column_name='rate' AND numeric_precision=38 AND numeric_scale=12) OR (table_name='inv_transaction' AND column_name IN ('base_quantity','base_unit')))")) {
                    result.next();
                    assertThat(result.getInt(1)).as("phase 1 schema columns").isEqualTo(5);
                }
                try (var result = statement.executeQuery("SELECT count(*) FROM pg_index idx JOIN pg_class tab ON tab.oid=idx.indrelid JOIN pg_namespace ns ON ns.oid=tab.relnamespace JOIN pg_class ind ON ind.oid=idx.indexrelid WHERE ns.nspname='scm_inv_service' AND idx.indisvalid AND ind.relname IN ('item_exchange_uq_company_item_units','item_exchange_history_item_idx','item_exchange_history_exchange_idx')")) {
                    result.next();
                    assertThat(result.getInt(1)).as("valid exchange indexes").isEqualTo(3);
                }
            }
            for (String table : List.of("lot_master", "item_location", "item_warehouse", "lot_transaction")) {
                // Ten bang la hang so, gia tri tenant van duoc bind qua JDBC.
                try (var query = connection.prepareStatement("SELECT id FROM scm_inv_service." + table + " WHERE company_id=? ORDER BY id LIMIT 5")) {
                    query.setLong(1, companyId);
                    try (var rows = query.executeQuery()) { while (rows.next()) assertThat(rows.getObject(1)).isNotNull(); }
                }
            }
            try (var query = connection.prepareStatement("SELECT t.quantity,t.unit,t.base_quantity,t.base_unit FROM scm_inv_service.inv_transaction t JOIN scm_inv_service.inv_header h ON h.company_id=t.company_id AND h.id=t.inv_header_id WHERE t.company_id=? AND h.transaction IN ('GR','GI') ORDER BY t.id DESC LIMIT 10")) {
                query.setLong(1, companyId);
                try (var rows = query.executeQuery()) { while (rows.next()) rows.getBigDecimal("base_quantity"); }
            }
            Map<Long, ItemDTO> items = new LinkedHashMap<>();
            try (var statement = connection.prepareStatement("SELECT id,code,unit,serial_required FROM scm_inv_service.item WHERE company_id=? ORDER BY id")) {
                statement.setLong(1, companyId);
                try (var result = statement.executeQuery()) {
                    while (result.next()) items.put(result.getLong(1), ItemDTO.builder().id(result.getLong(1)).code(result.getString(2)).unit(result.getString(3)).serialRequired(result.getBoolean(4)).exchanges(new ArrayList<>()).build());
                }
            }
            try (var statement = connection.prepareStatement("SELECT item_id,from_unit,to_unit,rate,whole_quantity_only,status FROM scm_inv_service.item_exchange WHERE company_id=? ORDER BY item_id,id")) {
                statement.setLong(1, companyId);
                try (var result = statement.executeQuery()) {
                    while (result.next()) {
                        var item = items.get(result.getLong(1));
                        assertThat(item).as("exchange must have a tenant-scoped item").isNotNull();
                        item.getExchanges().add(ItemExchangeDTO.builder().fromUnit(result.getString(2)).toUnit(result.getString(3)).rate(result.getBigDecimal(4)).wholeQuantityOnly(result.getBoolean(5)).status(result.getInt(6)).build());
                    }
                }
            }
            int missingBase = 0, conflicts = 0;
            for (var item : items.values()) {
                boolean base = item.getExchanges().stream().anyMatch(rule -> Objects.equals(rule.getFromUnit(), item.getUnit()) && Objects.equals(rule.getToUnit(), item.getUnit()) && Objects.equals(rule.getStatus(), 1) && rule.getRate().compareTo(BigDecimal.ONE) == 0);
                if (!base) missingBase++;
                try { ItemExchangeBidirectionalGraph.compile(item); } catch (com.xdp.lib.exceptions.BusinessException exception) { conflicts++; }
            }
            long missingSnapshots;
            try (var statement = connection.prepareStatement("SELECT count(*) FROM scm_inv_service.inv_transaction WHERE company_id=? AND (base_quantity IS NULL OR base_unit IS NULL OR btrim(base_unit)='')")) {
                statement.setLong(1, companyId);
                try (var result = statement.executeQuery()) { result.next(); missingSnapshots = result.getLong(1); }
            }
            org.slf4j.LoggerFactory.getLogger(getClass()).info("Conversion audit: items={}, missingBase={}, phase2InvalidGraphs={}, legacyMissingSnapshots={}", items.size(), missingBase, conflicts, missingSnapshots);
            connection.rollback();
            assertThat(items).as("tenant contains auditable items").isNotEmpty();
            assertThat(missingBase).as("phase 1 missing active base identities").isZero();
            assertThat(conflicts).as("phase 2 invalid or inconsistent graphs").isZero();
        }
    }
    private static String required(String name) {
        String value = System.getenv(name);
        if (value == null || value.isBlank()) throw new IllegalStateException("Missing environment variable: " + name);
        return value;
    }
}
