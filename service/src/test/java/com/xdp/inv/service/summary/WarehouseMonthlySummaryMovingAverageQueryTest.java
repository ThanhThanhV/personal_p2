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
                .contains("IN ('AVERAGE', 'MOVING_AVERAGE')")
                .contains("NOT IN ('AVERAGE', 'MOVING_AVERAGE')");
        assertThat(amountSql)
                .contains("IN ('AVERAGE', 'MOVING_AVERAGE')")
                .contains("NOT IN ('AVERAGE', 'MOVING_AVERAGE')");
    }
}
