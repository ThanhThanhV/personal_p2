package com.xdp.inv.service.summary;

import com.xdp.inv.repository.WarehouseMonthlySummaryRepo;
import org.junit.jupiter.api.Test;
import org.springframework.data.jpa.repository.Query;

import java.time.Instant;

import static org.assertj.core.api.Assertions.assertThat;

class WarehouseMonthlySummaryMovingAverageQueryTest {

    @Test
    void movingAverageUsesTheSameQuantityAndAmountBucketsAsAverage() throws Exception {
        String quantitySql = WarehouseMonthlySummaryRepo.class
                .getMethod("sumQtyByMonth", Long.class, Instant.class, Instant.class)
                .getAnnotation(Query.class)
                .value();
        String amountSql = WarehouseMonthlySummaryRepo.class
                .getMethod("sumAmountByMonth", Long.class, Instant.class, Instant.class)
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
                .getMethod("sumAmountByMonth", Long.class, Instant.class, Instant.class)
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
                .getMethod("sumAmountByMonth", Long.class, Instant.class, Instant.class)
                .getAnnotation(Query.class)
                .value();

        assertThat(amountSql)
                .contains("COALESCE(it.pricing_method, item.pricing_method) = 'STANDARD_COST'")
                .contains("COALESCE(lh.quantity, 0) * COALESCE(it.standard_cost, item.standard_cost, 0)");
    }

    @Test
    void standardCostAdjustAndTransferNeverUseActualCostForMonthlyValuation() throws Exception {
        String amountSql = WarehouseMonthlySummaryRepo.class
                .getMethod("sumAmountByMonth", Long.class, Instant.class, Instant.class)
                .getAnnotation(Query.class)
                .value();

        assertThat(amountSql)
                .contains("COALESCE(lt.quantity, it.quantity, 0) * COALESCE(")
                .contains("lt.standard_cost, it.standard_cost, item.standard_cost, 0")
                .contains("WHEN COALESCE(lt.pricing_method, item.pricing_method) = 'STANDARD_COST'")
                .contains("THEN COALESCE(lt.standard_cost, item.standard_cost)");
    }

    @Test
    void manualSpecificCostGoodsIssueUsesStoredManualTransactionLayerCost() throws Exception {
        String amountSql = WarehouseMonthlySummaryRepo.class
                .getMethod("sumAmountByMonth", Long.class, Instant.class, Instant.class)
                .getAnnotation(Query.class)
                .value();

        assertThat(amountSql)
                .contains("COALESCE(it.pricing_method, i.pricing_method) = 'MANUAL_SPECIFIC_COST'")
                .contains("THEN COALESCE(lt.unit_cost_at_time, lt.unit_cost)");
    }

    @Test
    void standardCostSplitMergeResolvesOriginalLotLayerSnapshot() throws Exception {
        String amountSql = WarehouseMonthlySummaryRepo.class
                .getMethod("sumAmountByMonth", Long.class, Instant.class, Instant.class)
                .getAnnotation(Query.class)
                .value();

        assertThat(amountSql)
                .contains("layer.standard_cost, it.standard_cost, item.standard_cost, 0")
                .contains("ORDER BY lt1.create_date ASC, lt1.id ASC")
                .contains("lt1.standard_cost > 0");
    }
}
