package com.xdp.inv.report;

import com.xdp.inv.report.inventory.repository.InventoryBalanceReportCustomRepo;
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
                ":companyId", ":fromMonth", ":toMonth", ":groupBy", ":limit", ":offset", "{schema}",
                "JOIN {schema}.site", "JOIN {schema}.warehouse", "LEFT JOIN {schema}.warehouse_location",
                "site_code", "warehouse_code", "location_code");
    }

    private void assertSql(String path, String... requiredTokens) throws Exception {
        ClassPathResource resource = new ClassPathResource(path);
        assertThat(resource.exists()).as("SQL resource %s", path).isTrue();
        String sql = resource.getContentAsString(StandardCharsets.UTF_8);
        assertThat(sql).isNotBlank();
        assertThat(List.of(requiredTokens)).allSatisfy(token -> assertThat(sql).contains(token));
    }
}
