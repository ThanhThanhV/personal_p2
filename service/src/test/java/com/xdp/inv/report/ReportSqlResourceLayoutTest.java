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
    void giReportsUseTheCostAndHistoryOfTheExactLotTransaction() throws Exception {
        String inventorySql = readSql(InventoryBalanceReportCustomRepo.SQL_RESOURCE);
        assertThat(inventorySql)
                .contains("lth.inv_transaction_id = it.id", "lth.lot_id = lt.lot_id")
                .contains("COALESCE(lt.unit_cost, 0)")
                .doesNotContain("ORDER BY lh1.trans_date DESC", "ORDER BY h.create_date DESC");

        String itemHistorySql = readSql(ItemHistoryReportCustomRepository.SQL_RESOURCE);
        assertThat(itemHistorySql)
                .contains("lth.inv_transaction_id = it.id", "lth.lot_id = lt.lot_id")
                .contains("COALESCE(lt.unit_cost, 0)")
                .doesNotContain("SELECT ish.average_cost", "SELECT history.unit_cost")
                .contains("ORDER BY create_date DESC, id DESC");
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

    private void assertSql(String path, String... requiredTokens) throws Exception {
        String sql = readSql(path);
        assertThat(sql).isNotBlank();
        assertThat(List.of(requiredTokens)).allSatisfy(token -> assertThat(sql).contains(token));
    }

    private String readSql(String path) throws Exception {
        ClassPathResource resource = new ClassPathResource(path);
        assertThat(resource.exists()).as("SQL resource %s", path).isTrue();
        return resource.getContentAsString(StandardCharsets.UTF_8);
    }
}
