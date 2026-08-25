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
                .contains("THEN lt.unit_cost ELSE price.unit_cost END");
    }

    @Test
    void standardCostGoodsReceiptUsesTransactionValuationInsteadOfActualLotHistoryCost() throws Exception {
        String amountSql = WarehouseMonthlySummaryRepo.class
                .getMethod("sumAmountByMonth", Long.class, Instant.class, Instant.class)
                .getAnnotation(Query.class)
                .value();

        assertThat(amountSql)
                .contains("COALESCE(it.pricing_method, item.pricing_method) = 'STANDARD_COST'")
                .contains("COALESCE(lh.quantity, 0) * COALESCE(it.unit_cost, 0)");
    }
}
