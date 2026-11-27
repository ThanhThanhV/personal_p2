package com.xdp.inv.service.summary;

import com.xdp.inv.repository.WarehouseMonthlySummaryRepo;
import org.junit.jupiter.api.Test;
import org.springframework.data.jpa.repository.Query;

import java.time.Instant;

import static org.assertj.core.api.Assertions.assertThat;

class WarehouseMonthlySummaryMovingAverageQueryTest {

    @Test
    void quantityAndAmountUseTheSameMdConfigurationWithoutCatalogTables() throws Exception {
        for (String method : new String[]{"sumQtyByMonth", "sumAmountByMonth"}) {
            String sql = WarehouseMonthlySummaryRepo.class
                    .getMethod(method, Long.class, Instant.class, Instant.class, String.class)
                    .getAnnotation(Query.class).value();
            assertThat(sql).contains("jsonb_to_recordset(CAST(:catalog AS jsonb))", "JOIN md_items")
                    .doesNotContain("scm_inv_service.item ", "scm_inv_service.item_exchange", "CAST(NULL");
        }
    }

    @Test
    void movingAverageUsesTheSameQuantityAndAmountBucketsAsAverage() throws Exception {
        String quantitySql = WarehouseMonthlySummaryRepo.class
                .getMethod("sumQtyByMonth", Long.class, Instant.class, Instant.class, String.class)
                .getAnnotation(Query.class)
                .value();
        String amountSql = WarehouseMonthlySummaryRepo.class
                .getMethod("sumAmountByMonth", Long.class, Instant.class, Instant.class, String.class)
                .getAnnotation(Query.class)
                .value();

        assertThat(quantitySql)
                .contains("= 'MOVING_AVERAGE'")
                .contains("<> 'MOVING_AVERAGE'");
        assertThat(amountSql)
                .contains("= 'MOVING_AVERAGE'")
                .contains("<> 'MOVING_AVERAGE'");
    }

    @Test
    void standardCostGoodsIssueUsesTransactionLotSnapshotInsteadOfActualLotHistoryCost() throws Exception {
        String amountSql = WarehouseMonthlySummaryRepo.class
                .getMethod("sumAmountByMonth", Long.class, Instant.class, Instant.class, String.class)
                .getAnnotation(Query.class)
                .value();

        assertThat(amountSql)
                .contains("COALESCE(it.pricing_method, i.pricing_method) = 'STANDARD_COST'")
                .contains("THEN COALESCE(lt.standard_cost, it.standard_cost, i.standard_cost)")
                .contains("ELSE price.unit_cost");
    }

    @Test
    void standardCostGoodsReceiptUsesTransactionValuationInsteadOfActualLotHistoryCost() throws Exception {
        String amountSql = WarehouseMonthlySummaryRepo.class
                .getMethod("sumAmountByMonth", Long.class, Instant.class, Instant.class, String.class)
                .getAnnotation(Query.class)
                .value();

        assertThat(amountSql)
                .contains("COALESCE(it.pricing_method, item.pricing_method) = 'STANDARD_COST'")
                .contains("COALESCE(lh.quantity, 0) * COALESCE(it.standard_cost, item.standard_cost, 0)");
    }

    @Test
    void standardCostAdjustAndTransferNeverUseActualCostForMonthlyValuation() throws Exception {
        String amountSql = WarehouseMonthlySummaryRepo.class
                .getMethod("sumAmountByMonth", Long.class, Instant.class, Instant.class, String.class)
                .getAnnotation(Query.class)
                .value();

        assertThat(amountSql)
                .contains("COALESCE(lt.quantity, it.quantity, 0) * COALESCE(")
                .contains("lt.standard_cost, it.standard_cost, item.standard_cost, 0")
                .contains("WHEN item.pricing_method = 'STANDARD_COST'")
                .contains("THEN COALESCE(lt.standard_cost, item.standard_cost)");
    }

    @Test
    void manualSpecificCostGoodsIssueUsesStoredManualTransactionLayerCost() throws Exception {
        String amountSql = WarehouseMonthlySummaryRepo.class
                .getMethod("sumAmountByMonth", Long.class, Instant.class, Instant.class, String.class)
                .getAnnotation(Query.class)
                .value();

        assertThat(amountSql)
                .contains("COALESCE(it.pricing_method, i.pricing_method) = 'MANUAL_SPECIFIC_COST'")
                .contains("THEN COALESCE(lt.unit_cost_at_time, lt.unit_cost)");
    }

    @Test
    void standardCostSplitMergeResolvesOriginalLotLayerSnapshot() throws Exception {
        String amountSql = WarehouseMonthlySummaryRepo.class
                .getMethod("sumAmountByMonth", Long.class, Instant.class, Instant.class, String.class)
                .getAnnotation(Query.class)
                .value();

        assertThat(amountSql)
                .contains("layer.standard_cost, it.standard_cost, item.standard_cost, 0")
                .contains("ORDER BY lt1.create_date ASC, lt1.id ASC")
                .contains("lt1.standard_cost > 0");
    }

    @Test
    void transferV2AmountUsesEachSourceAndTargetLotExactlyOnce() throws Exception {
        String amountSql = WarehouseMonthlySummaryRepo.class
                .getMethod("sumAmountByMonth", Long.class, Instant.class, Instant.class, String.class)
                .getAnnotation(Query.class)
                .value();

        assertThat(amountSql)
                .contains("ih.transaction = 'TRANSFER'")
                .contains("WHEN UPPER(lt.ref_type) = 'SOURCE'")
                .contains("WHEN UPPER(lt.ref_type) = 'TARGET'")
                .contains("JOIN scm_inv_service.lot_transaction lt")
                .doesNotContain("JOIN scm_inv_service.inv_transaction it\n                    ON it.inv_header_id = ih.id\n                   AND it.company_id = ih.company_id\n                JOIN scm_inv_service.lot_transaction lt\n                    ON lt.inv_header_id = ih.id");
    }

    @Test
    void transferV2AlwaysCarriesFixedLotValueInsteadOfBeingRepricedAsMonthlyWacExport() throws Exception {
        String quantitySql = WarehouseMonthlySummaryRepo.class
                .getMethod("sumQtyByMonth", Long.class, Instant.class, Instant.class, String.class)
                .getAnnotation(Query.class).value();
        String amountSql = WarehouseMonthlySummaryRepo.class
                .getMethod("sumAmountByMonth", Long.class, Instant.class, Instant.class, String.class)
                .getAnnotation(Query.class).value();

        assertThat(quantitySql)
                .contains("NOT IN ('SPLIT', 'MERGE', 'TRANSFER')")
                .contains("IN ('SPLIT', 'MERGE', 'TRANSFER')");
        assertThat(amountSql)
                .contains("-- 5. Điều chuyển: SOURCE giảm, TARGET tăng và phải mang cùng giá trị.")
                .contains("TRUE AS fixed_export");
    }
}
