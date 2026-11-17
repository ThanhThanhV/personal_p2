package com.xdp.inv.report;

import com.xdp.inv.report.inventory.repository.InventoryBalanceReportCustomRepo;
import com.xdp.inv.report.goods_receipt.repository.GoodsReceiptReportRepository;
import com.xdp.inv.report.goods_issue.repository.GoodsIssueReportRepository;
import com.xdp.inv.report.inventory_alert.repository.InventoryAlertReportRepository;
import com.xdp.inv.report.item_history.repository.ItemHistoryReportCustomRepository;
import com.xdp.inv.report.warehouse_monthly.repository.WarehouseMonthlyReportRepository;
import org.junit.jupiter.api.Test;
import org.springframework.core.io.ClassPathResource;

import java.nio.charset.StandardCharsets;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

class ReportSqlResourceLayoutTest {

    @Test
    void everyV2ReportKeepsItsSqlUnderTheMatchingReportResourceFolder() throws Exception {
        assertSql(InventoryBalanceReportCustomRepo.SQL_RESOURCE,
                ":companyId", ":fromMonth", ":toMonth", ":asOf", "{schema}");
        assertSql(ItemHistoryReportCustomRepository.SQL_RESOURCE,
                ":companyId", ":limit", ":offset", "{schema}");
        assertSql(WarehouseMonthlyReportRepository.SQL_RESOURCE,
                ":companyId", ":fromMonth", ":toMonth", ":groupBy", ":limit", ":offset", "{schema}");
        assertSql(GoodsReceiptReportRepository.SQL_RESOURCE,
                ":companyId", ":fromDocumentDate", ":toDocumentDate", ":limit", ":offset", "{schema}");
        assertSql(GoodsIssueReportRepository.SQL_RESOURCE,
                ":companyId", ":fromDocumentDate", ":toDocumentDate", ":limit", ":offset", "{schema}");
        assertSql(InventoryAlertReportRepository.SQL_RESOURCE,
                ":companyId", ":checkpointMonth", ":deltaStart", ":asOf", ":limit", ":offset", "{schema}");
    }

    @Test
    void giReportsUseTransactionPricingSnapshotAndTheExactLotHistory() throws Exception {
        String inventorySql = readSql(InventoryBalanceReportCustomRepo.SQL_RESOURCE);
        assertThat(inventorySql)
                .contains("lth.inv_transaction_id = it.id", "lth.lot_id = lt.lot_id")
                .contains("COALESCE(it.pricing_method, i.pricing_method)")
                .contains("ORDER BY lh1.trans_date DESC")
                .contains("lt.standard_cost, it.standard_cost, i.standard_cost")
                .contains("lt.unit_cost_at_time, lt.unit_cost");

        String itemHistorySql = readSql(ItemHistoryReportCustomRepository.SQL_RESOURCE);
        assertThat(itemHistorySql)
                .contains("lth.inv_transaction_id = it.id", "lth.lot_id = lt.lot_id")
                .contains("COALESCE(lt.unit_cost, 0)")
                .doesNotContain("SELECT ish.average_cost", "SELECT history.unit_cost")
                .contains("ORDER BY create_date DESC, id DESC");
    }

    @Test
    void transferV2ReportsKeepSourceTargetAndAccountingSemantics() throws Exception {
        String issueSql = readSql(GoodsIssueReportRepository.SQL_RESOURCE);
        assertThat(issueSql)
                .contains("ih.transaction <> 'TRANSFER' OR UPPER(lt.ref_type) = 'SOURCE'")
                .contains("COALESCE(result.to_site_id, result.site_id) = result.site_id")
                .contains("THEN 'NOT_APPLICABLE'");

        String receiptSql = readSql(GoodsReceiptReportRepository.SQL_RESOURCE);
        assertThat(receiptSql)
                .containsPattern("SELECT\\s+candidate\\.site_id,\\s+candidate\\.warehouse_id")
                .contains("source.site_id IS DISTINCT FROM target.site_id")
                .contains("WHEN NOT line.requires_accounting")
                .contains("line.requires_accounting AND line.inv_transaction_id IS NOT NULL");
    }

    @Test
    void itemHistoryUsesWeightedUnitCostForGroupedMovements() throws Exception {
        assertThat(readSql(ItemHistoryReportCustomRepository.SQL_RESOURCE))
                .contains("SUM(COALESCE(amount, 0)) / SUM(COALESCE(quantity, 0))")
                .doesNotContain("SUM(COALESCE(unit_cost, 0)) unit_cost");
    }

    @Test
    void movingAverageUsesTheSameBranchesAsAverageInNewReportSql() throws Exception {
        assertThat(readSql(InventoryBalanceReportCustomRepo.SQL_RESOURCE))
                .contains("'MOVING_AVERAGE'");
        assertThat(readSql(ItemHistoryReportCustomRepository.SQL_RESOURCE))
                .contains("'MOVING_AVERAGE'");
        assertThat(readSql(InventoryAlertReportRepository.SQL_RESOURCE))
                .contains("'MOVING_AVERAGE', 'AVERAGE_PERIOD'");
        assertThat(readSql("report/closing_inventory/sql/closing_inventory_report.sql"))
                .contains("'MOVING_AVERAGE'");
    }

    @Test
    void closingInventoryUsesOnlyOfficialStandardCostMethod() throws Exception {
        String sql = readSql("report/closing_inventory/sql/closing_inventory_report.sql");
        assertThat(sql)
                .contains("= 'STANDARD_COST'")
                .contains("latest_standard_lot")
                .contains("SUM(available * standard_cost) AS amount")
                .contains("THEN COALESCE(swv.amount,")
                .contains("wc.raw_closing_qty * COALESCE(sc.valuation_cost, i.standard_cost, 0)")
                .doesNotContain("'SC'")
                .doesNotContain("='STANDARD'");
    }

    @Test
    void inventoryAlertCarriesStandardCostCheckpointAndLayerDelta() throws Exception {
        assertThat(readSql(InventoryAlertReportRepository.SQL_RESOURCE))
                .contains("layer.standard_cost, tx.standard_cost, i.standard_cost, 0")
                .contains("THEN COALESCE(cp.amount, 0)")
                .contains("+ COALESCE(lot.amount")
                .doesNotContain("THEN (COALESCE(cp.quantity, 0) + COALESCE(q.quantity, 0))\n                    * COALESCE(i.standard_cost, 0)");
    }

    @Test
    void runningV2SqlUsesMdInputsAndNeverReadsRetiredCatalogTables() throws Exception {
        List<String> resources = List.of(
                InventoryBalanceReportCustomRepo.SQL_RESOURCE,
                ItemHistoryReportCustomRepository.SQL_RESOURCE,
                WarehouseMonthlyReportRepository.SQL_RESOURCE,
                GoodsReceiptReportRepository.SQL_RESOURCE,
                GoodsIssueReportRepository.SQL_RESOURCE,
                InventoryAlertReportRepository.SQL_RESOURCE,
                "report/closing_inventory/sql/closing_inventory_report.sql",
                "report/support/purchase_transaction/sql/purchase_movements.sql",
                "report/shift_handover/sql/shift_handover_report.sql");
        for (String path : resources) {
            assertThat(readSql(path)).as("Running SQL %s", path)
                    .doesNotContainPattern("(?i)\\{schema}\\.(item|item_exchange|site|warehouse|warehouse_location|category)\\b");
        }
        assertThat(readSql("report/shift_handover/sql/shift_handover_locations.sql")).isBlank();
    }

    private void assertSql(String path, String... requiredTokens) throws Exception {
        String sql = readSql(path);
        assertThat(sql).isNotBlank();
        assertThat(List.of(requiredTokens)).allSatisfy(token -> assertThat(sql).contains(token));
    }

    private String readSql(String path) throws Exception {
        ClassPathResource resource = new ClassPathResource(path);
        assertThat(resource.exists()).as("SQL resource %s", path).isTrue();
        // SQL cũ được rào để đối chiếu; assertion phải kiểm tra câu SQL đang chạy.
        return resource.getContentAsString(StandardCharsets.UTF_8).replaceAll("(?s)/\\*.*?\\*/", "");
    }
}
