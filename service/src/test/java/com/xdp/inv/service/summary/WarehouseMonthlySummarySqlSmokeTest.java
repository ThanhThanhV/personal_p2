package com.xdp.inv.service.summary;

import com.xdp.inv.repository.WarehouseMonthlySummaryRepo;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.data.jpa.repository.Query;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.jdbc.datasource.DriverManagerDataSource;

import java.time.Instant;
import java.sql.Timestamp;
import java.math.BigDecimal;
import java.time.YearMonth;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThat;

@EnabledIfEnvironmentVariable(named = "WAREHOUSE_MONTHLY_DB_TEST", matches = "true")
class WarehouseMonthlySummarySqlSmokeTest {

    @Test
    void betaSchemaIsReadyForMonthlySummaryPartitions() {
        NamedParameterJdbcTemplate jdbc = configuredJdbc();
        Map<String, Object> schemaState = jdbc.queryForMap("""
                SELECT EXISTS (
                           SELECT 1
                           FROM pg_partitioned_table pt
                           JOIN pg_class c ON c.oid = pt.partrelid
                           JOIN pg_namespace n ON n.oid = c.relnamespace
                           WHERE n.nspname = 'scm_inv_service'
                             AND c.relname = 'warehouse_monthly_summary'
                       ) AS partitioned,
                       (SELECT COUNT(*) FROM scm_inv_service.warehouse_monthly_summary) AS summary_rows,
                       (SELECT MIN(trans_date) FROM scm_inv_service.inv_header
                         WHERE company_id = :companyId AND status = 1) AS first_trans_date,
                       (SELECT MAX(trans_date) FROM scm_inv_service.inv_header
                         WHERE company_id = :companyId AND status = 1) AS last_trans_date
                """, Map.of("companyId", Long.parseLong(System.getenv("AUDIT_CID"))));

        assertThat(schemaState.get("partitioned"))
                .as("Beta schema state: %s", schemaState)
                .isEqualTo(true);
    }

    @Test
    void persistedMonthlySummaryHasNoNegativeData() {
        NamedParameterJdbcTemplate jdbc = configuredJdbc();
        long companyId = Long.parseLong(System.getenv("AUDIT_CID"));
        Map<String, Object> audit = jdbc.queryForMap("""
                SELECT COUNT(*) AS total_rows,
                       COUNT(*) FILTER (WHERE opening_qty < 0 OR import_qty < 0 OR export_qty < 0
                                                OR closing_qty < 0 OR opening_amount < 0
                                                OR import_amount < 0 OR export_amount < 0
                                                OR closing_amount < 0 OR average_cost < 0) AS negative_rows,
                       COUNT(DISTINCT month_date) AS rebuilt_months,
                       MIN(month_date) AS first_month,
                       MAX(month_date) AS last_month,
                       COALESCE(SUM(closing_qty) FILTER (WHERE month_date = (
                           SELECT MAX(month_date) FROM scm_inv_service.warehouse_monthly_summary
                           WHERE company_id = :companyId
                       )), 0) AS latest_closing_qty,
                       (SELECT COUNT(*) FROM pg_inherits i
                         JOIN pg_class p ON p.oid = i.inhparent
                         JOIN pg_class c ON c.oid = i.inhrelid
                         JOIN pg_namespace n ON n.oid = p.relnamespace
                        WHERE n.nspname = 'scm_inv_service'
                          AND p.relname = 'warehouse_monthly_summary') AS partition_count
                FROM scm_inv_service.warehouse_monthly_summary
                WHERE company_id = :companyId
                """, Map.of("companyId", companyId));

        System.out.println("WAREHOUSE_MONTHLY_PERSISTED_AUDIT=" + audit);
        assertThat(((Number) audit.get("total_rows")).longValue()).isPositive();
        assertThat(((Number) audit.get("negative_rows")).longValue()).isZero();
        long rebuiltMonths = ((Number) audit.get("rebuilt_months")).longValue();
        assertThat(rebuiltMonths).isPositive();
        assertThat(((Number) audit.get("partition_count")).longValue())
                .isGreaterThanOrEqualTo(rebuiltMonths);
    }

    @Test
    void exactNativeMovementQueriesRunAgainstConfiguredReadOnlyDatabase() throws Exception {
        NamedParameterJdbcTemplate jdbc = configuredJdbc();
        Map<String, Object> parameters = Map.of(
                "companyId", Long.parseLong(System.getenv("AUDIT_CID")),
                "fromDate", Timestamp.from(Instant.parse("2025-01-01T00:00:00Z")),
                "toDate", Timestamp.from(Instant.parse("2027-01-01T00:00:00Z")),
                "catalog", System.getenv("WAREHOUSE_MONTHLY_MD_CATALOG_JSON"));

        String quantitySql = WarehouseMonthlySummaryRepo.class
                .getMethod("sumQtyByMonth", Long.class, Instant.class, Instant.class, String.class)
                .getAnnotation(Query.class).value();
        String amountSql = WarehouseMonthlySummaryRepo.class
                .getMethod("sumAmountByMonth", Long.class, Instant.class, Instant.class, String.class)
                .getAnnotation(Query.class).value();

        assertThatCode(() -> jdbc.queryForList(quantitySql, parameters)).doesNotThrowAnyException();
        assertThatCode(() -> jdbc.queryForList(amountSql, parameters)).doesNotThrowAnyException();

        Map<BucketKey, MonthlyWarehouseValuation.Result> previous = new HashMap<>();
        List<String> errors = new ArrayList<>();
        ZoneId zone = ZoneId.of("Asia/Ho_Chi_Minh");
        for (YearMonth month = YearMonth.of(2025, 1);
             !month.isAfter(YearMonth.of(2026, 8)); month = month.plusMonths(1)) {
            Map<String, Object> monthParameters = Map.of(
                    "companyId", Long.parseLong(System.getenv("AUDIT_CID")),
                    "fromDate", Timestamp.from(month.atDay(1).atStartOfDay(zone).toInstant()),
                    "toDate", Timestamp.from(month.plusMonths(1).atDay(1).atStartOfDay(zone).toInstant()),
                    "catalog", System.getenv("WAREHOUSE_MONTHLY_MD_CATALOG_JSON"));
            Map<BucketKey, Map<String, Object>> quantities = index(jdbc.queryForList(quantitySql, monthParameters));
            Map<BucketKey, Map<String, Object>> amounts = index(jdbc.queryForList(amountSql, monthParameters));
            Set<BucketKey> keys = new HashSet<>(previous.keySet());
            keys.addAll(quantities.keySet());
            keys.addAll(amounts.keySet());
            Map<BucketKey, MonthlyWarehouseValuation.Result> next = new HashMap<>();
            for (BucketKey key : keys) {
                MonthlyWarehouseValuation.Result opening = previous.get(key);
                Map<String, Object> qty = quantities.getOrDefault(key, Map.of());
                Map<String, Object> amount = amounts.getOrDefault(key, Map.of());
                try {
                    next.put(key, MonthlyWarehouseValuation.calculate(
                            opening == null ? BigDecimal.ZERO : opening.closingQty(),
                            opening == null ? BigDecimal.ZERO : opening.closingAmount(),
                            decimal(qty.get("importQty")), decimal(amount.get("importAmount")),
                            decimal(qty.get("exportQty")), decimal(qty.get("fixedExportQty")),
                            decimal(amount.get("fixedExportAmount"))));
                } catch (IllegalArgumentException exception) {
                    errors.add(month + " " + key + " " + exception.getMessage());
                }
            }
            previous = next;
        }
        if (!errors.isEmpty()) {
            throw new AssertionError("Monthly valuation errors: " + errors.stream().limit(20).toList()
                    + "; total=" + errors.size());
        }
    }

    @Test
    void approvedTransferV2PairsCarryTheSameQuantityAndValueToTarget() {
        NamedParameterJdbcTemplate jdbc = configuredJdbc();
        long companyId = Long.parseLong(System.getenv("AUDIT_CID"));
        Map<String, Object> audit = jdbc.queryForMap("""
                WITH pair_data AS (
                    SELECT h.id header_id, lt.inv_transaction_id, lt.ref_code,
                           COUNT(*) FILTER (WHERE UPPER(lt.ref_type)='SOURCE') source_rows,
                           COUNT(*) FILTER (WHERE UPPER(lt.ref_type)='TARGET') target_rows,
                           SUM(lt.quantity) FILTER (WHERE UPPER(lt.ref_type)='SOURCE') source_qty,
                           SUM(lt.quantity) FILTER (WHERE UPPER(lt.ref_type)='TARGET') target_qty,
                           SUM(lt.quantity * COALESCE(lt.unit_cost, 0))
                               FILTER (WHERE UPPER(lt.ref_type)='SOURCE') source_amount,
                           SUM(lt.quantity * COALESCE(lt.unit_cost, 0))
                               FILTER (WHERE UPPER(lt.ref_type)='TARGET') target_amount,
                           BOOL_AND(lt.lot_id > 0)
                               FILTER (WHERE UPPER(lt.ref_type)='TARGET') target_has_lot
                    FROM scm_inv_service.inv_header h
                    JOIN scm_inv_service.lot_transaction lt
                      ON lt.company_id=h.company_id AND lt.inv_header_id=h.id AND lt.status<>0
                    WHERE h.company_id=:companyId AND h.status=1 AND h.transaction='TRANSFER'
                    GROUP BY h.id, lt.inv_transaction_id, lt.ref_code
                )
                SELECT COUNT(*) pair_count,
                       COUNT(*) FILTER (
                           WHERE source_rows<>1 OR target_rows<>1
                              OR source_qty IS DISTINCT FROM target_qty
                              OR source_amount IS DISTINCT FROM target_amount
                              OR NOT COALESCE(target_has_lot, FALSE)) invalid_pairs
                FROM pair_data
                """, Map.of("companyId", companyId));

        System.out.println("WAREHOUSE_MONTHLY_TRANSFER_AUDIT=" + audit);
        assertThat(((Number) audit.get("invalid_pairs")).longValue()).isZero();
    }

    private NamedParameterJdbcTemplate configuredJdbc() {
        DriverManagerDataSource dataSource = new DriverManagerDataSource(
                System.getenv("AUDIT_DB_URL"),
                System.getenv("AUDIT_DB_USER"),
                System.getenv("AUDIT_DB_PASSWORD"));
        return new NamedParameterJdbcTemplate(dataSource);
    }

    private Map<BucketKey, Map<String, Object>> index(List<Map<String, Object>> rows) {
        Map<BucketKey, Map<String, Object>> result = new HashMap<>();
        for (Map<String, Object> row : rows) result.put(BucketKey.from(row), row);
        return result;
    }

    private static BigDecimal decimal(Object value) {
        return value == null ? BigDecimal.ZERO : (BigDecimal) value;
    }

    private record BucketKey(long siteId, long warehouseId, String locationType, long locationId, long itemId) {
        static BucketKey from(Map<String, Object> row) {
            return new BucketKey(number(row.get("siteId")), number(row.get("warehouseId")),
                    String.valueOf(row.get("locationType")), number(row.get("locationId")), number(row.get("itemId")));
        }

        private static long number(Object value) {
            return value == null ? 0L : ((Number) value).longValue();
        }
    }
}
