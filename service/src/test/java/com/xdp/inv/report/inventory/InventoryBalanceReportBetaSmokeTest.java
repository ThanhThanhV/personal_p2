package com.xdp.inv.report.inventory;

import com.xdp.inv.report.inventory.dto.InventoryBalanceReportRequest;
import com.xdp.inv.report.inventory.dto.InventoryBalanceScope;
import com.xdp.inv.report.inventory.repository.InventoryBalanceReportCustomRepo;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.springframework.test.util.ReflectionTestUtils;

import java.math.BigDecimal;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

@EnabledIfEnvironmentVariable(named = "WAREHOUSE_MONTHLY_DB_TEST", matches = "true")
class InventoryBalanceReportBetaSmokeTest {

    @Test
    void nativeWarehouseReportReturnsReconciledBetaData() {
        InventoryBalanceReportCustomRepo repository = repository();
        long companyId = Long.parseLong(System.getenv("AUDIT_CID"));
        var latestMonth = repository.findLatestClosedMonth(companyId);
        assertThat(latestMonth).isNotNull();

        InventoryBalanceReportRequest request = new InventoryBalanceReportRequest();
        request.setScope(InventoryBalanceScope.WAREHOUSE);
        request.setPage(0);
        request.setSize(100);
        var fromMonth = latestMonth.minusMonths(8);
        var result = repository.search(companyId, fromMonth, latestMonth, request);

        assertThat(result.totalElements()).isPositive();
        assertThat(result.rows()).isNotEmpty();
        assertThat(result.dataFromMonth()).isEqualTo(fromMonth);
        assertThat(result.dataToMonth()).isEqualTo(latestMonth);
        assertThat(result.includedMonthCount()).isEqualTo(9);
        assertThat(result.rows()).allSatisfy(row -> {
            assertThat(row.locationId()).isNull();
            assertThat(row.openingQty().add(row.importQty()).subtract(row.exportQty()))
                    .isEqualByComparingTo(row.closingQty());
            assertThat(row.openingAmount().add(row.importAmount()).subtract(row.exportAmount()))
                    .isEqualByComparingTo(row.closingAmount());
        });
        assertThat(result.total().openingAmount()
                .add(result.total().importAmount())
                .subtract(result.total().exportAmount()))
                .isEqualByComparingTo(result.total().closingAmount());

        BigDecimal currentOnHand = jdbc().queryForObject("""
                SELECT COALESCE(SUM(on_hand), 0)
                FROM scm_inv_service.item_warehouse
                WHERE company_id = :companyId AND status = 1
                """, java.util.Map.of("companyId", companyId), BigDecimal.class);
        var audit = jdbc().queryForMap("""
                SELECT
                    COALESCE(SUM(s.closing_qty), 0) AS summary_total,
                    COALESCE(SUM(s.closing_qty) FILTER (WHERE s.location_id IS NULL), 0) AS summary_warehouse,
                    COALESCE(SUM(s.closing_qty) FILTER (WHERE s.location_id IS NOT NULL), 0) AS summary_location,
                    COUNT(*) AS summary_rows,
                    COUNT(*) FILTER (WHERE st.id IS NULL OR w.id IS NULL OR i.id IS NULL) AS missing_master_rows,
                    COALESCE(SUM(s.closing_qty) FILTER (WHERE st.id IS NULL OR w.id IS NULL OR i.id IS NULL), 0)
                        AS missing_master_qty
                FROM scm_inv_service.warehouse_monthly_summary s
                LEFT JOIN scm_inv_service.site st ON st.company_id = s.company_id AND st.id = s.site_id
                LEFT JOIN scm_inv_service.warehouse w ON w.company_id = s.company_id AND w.id = s.warehouse_id
                LEFT JOIN scm_inv_service.item i ON i.company_id = s.company_id AND i.id = s.item_id
                WHERE s.company_id = :companyId AND s.month_date = :monthDate AND s.closed = TRUE
                """, java.util.Map.of("companyId", companyId, "monthDate", latestMonth));
        var currentAudit = jdbc().queryForMap("""
                SELECT COALESCE(SUM(on_hand), 0) AS current_total,
                       COALESCE(SUM(on_hand) FILTER (WHERE location_id IS NULL), 0) AS current_warehouse,
                       COALESCE(SUM(on_hand) FILTER (WHERE location_id IS NOT NULL), 0) AS current_location,
                       COUNT(*) AS current_rows
                FROM scm_inv_service.item_warehouse
                WHERE company_id = :companyId AND status = 1
                """, java.util.Map.of("companyId", companyId));
        var keyAudit = jdbc().queryForMap("""
                WITH latest_summary AS (
                    SELECT site_id, warehouse_id, location_id, item_id, unit, closing_qty
                    FROM scm_inv_service.warehouse_monthly_summary
                    WHERE company_id = :companyId AND month_date = :monthDate AND closed = TRUE
                )
                SELECT COUNT(*) FILTER (WHERE s.item_id IS NULL) AS current_keys_missing_summary,
                       COALESCE(SUM(iw.on_hand) FILTER (WHERE s.item_id IS NULL), 0) AS qty_missing_summary,
                       COUNT(*) FILTER (WHERE s.item_id IS NOT NULL AND iw.on_hand <> s.closing_qty)
                           AS mismatched_existing_keys,
                       COALESCE(SUM(iw.on_hand - s.closing_qty)
                           FILTER (WHERE s.item_id IS NOT NULL), 0) AS existing_key_difference
                FROM scm_inv_service.item_warehouse iw
                LEFT JOIN latest_summary s
                  ON s.site_id = iw.site_id
                 AND s.warehouse_id = iw.warehouse_id
                 AND s.location_id IS NOT DISTINCT FROM iw.location_id
                 AND s.item_id = iw.item_id
                 AND LOWER(COALESCE(s.unit, '')) = LOWER(COALESCE(iw.unit, ''))
                WHERE iw.company_id = :companyId AND iw.status = 1
                """, java.util.Map.of("companyId", companyId, "monthDate", latestMonth));
        System.out.println("INVENTORY_BALANCE_BETA_AUDIT report=" + result.total().closingQty()
                + ", currentOnHand=" + currentOnHand + ", summary=" + audit
                + ", current=" + currentAudit + ", keys=" + keyAudit);
        assertThat(result.dataClosedAt()).isNotNull();
        assertThat(result.sourceLastModifiedAt()).isNotNull();
        if (result.staleData()) {
            assertThat(result.sourceLastModifiedAt()).isAfter(result.dataClosedAt());
        } else {
            assertThat(result.total().closingQty())
                    .as("Beta warehouse total audit: %s", audit)
                    .isEqualByComparingTo(currentOnHand);
        }

        var first = result.rows().get(0);
        InventoryBalanceReportRequest filtered = new InventoryBalanceReportRequest();
        filtered.setSiteIds(List.of(first.siteId()));
        filtered.setSiteCodes(List.of(first.siteCode()));
        filtered.setWarehouseIds(List.of(first.warehouseId()));
        filtered.setWarehouseCodes(List.of(first.warehouseCode()));
        filtered.setItemIds(List.of(first.itemId()));
        filtered.setItemCodes(List.of(first.itemCode()));
        filtered.setItemNames(List.of(first.itemName()));
        var filteredResult = repository.search(companyId, fromMonth, latestMonth, filtered);
        assertThat(filteredResult.rows()).isNotEmpty().allSatisfy(row -> {
            assertThat(row.siteId()).isEqualTo(first.siteId());
            assertThat(row.warehouseId()).isEqualTo(first.warehouseId());
            assertThat(row.itemId()).isEqualTo(first.itemId());
        });

        InventoryBalanceReportRequest pagePastEnd = new InventoryBalanceReportRequest();
        pagePastEnd.setPage(Integer.MAX_VALUE / pagePastEnd.getSize());
        var emptyPage = repository.search(companyId, fromMonth, latestMonth, pagePastEnd);
        assertThat(emptyPage.rows()).isEmpty();
        assertThat(emptyPage.totalElements()).isEqualTo(result.totalElements());
    }

    @Test
    void nativeLocationReportDoesNotMixWarehouseBuckets() {
        InventoryBalanceReportCustomRepo repository = repository();
        long companyId = Long.parseLong(System.getenv("AUDIT_CID"));
        var latestMonth = repository.findLatestClosedMonth(companyId);
        InventoryBalanceReportRequest request = new InventoryBalanceReportRequest();
        request.setScope(InventoryBalanceScope.LOCATION);
        request.setSize(100);

        var result = repository.search(companyId, latestMonth, latestMonth, request);

        assertThat(result.rows()).allSatisfy(row -> assertThat(row.locationId()).isNotNull());
    }

    private InventoryBalanceReportCustomRepo repository() {
        InventoryBalanceReportCustomRepo repository = new InventoryBalanceReportCustomRepo(jdbc());
        ReflectionTestUtils.setField(repository, "dbSchema", "scm_inv_service");
        return repository;
    }

    private NamedParameterJdbcTemplate jdbc() {
        DriverManagerDataSource dataSource = new DriverManagerDataSource(
                System.getenv("AUDIT_DB_URL"),
                System.getenv("AUDIT_DB_USER"),
                System.getenv("AUDIT_DB_PASSWORD"));
        return new NamedParameterJdbcTemplate(dataSource);
    }
}
