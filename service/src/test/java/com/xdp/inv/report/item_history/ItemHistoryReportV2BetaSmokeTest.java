package com.xdp.inv.report.item_history;

import com.xdp.inv.report.item_history.dto.ItemHistoryReportRequest;
import com.xdp.inv.report.item_history.dto.ItemHistoryReportSort;
import com.xdp.inv.report.item_history.repository.ItemHistoryReportCustomRepository;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.springframework.test.util.ReflectionTestUtils;

import static org.assertj.core.api.Assertions.assertThat;

@EnabledIfEnvironmentVariable(named = "ITEM_HISTORY_BETA_DB_TEST", matches = "true")
class ItemHistoryReportV2BetaSmokeTest {
    @Test
    void filteredAndPagedSingleStatementRunsAgainstBeta() {
        DriverManagerDataSource dataSource = new DriverManagerDataSource(
                System.getenv("AUDIT_DB_URL"), System.getenv("AUDIT_DB_USER"), System.getenv("AUDIT_DB_PASSWORD"));
        dataSource.setDriverClassName("org.postgresql.Driver");
        ItemHistoryReportCustomRepository repository = new ItemHistoryReportCustomRepository(
                new NamedParameterJdbcTemplate(dataSource));
        ReflectionTestUtils.setField(repository, "dbSchema", "scm_inv_service");

        var result = repository.search(Long.parseLong(System.getenv("AUDIT_CID")), new ItemHistoryReportRequest(),
                0, 50, ItemHistoryReportSort.TRANSACTION_DATE, "DESC");

        assertThat(result.totalElements()).isPositive();
        assertThat(result.rows()).hasSize(50).allSatisfy(row -> {
            assertThat(row.itemCode()).isNotBlank();
            assertThat(row.itemName()).isNotBlank();
            assertThat(row.siteName()).isNotBlank();
            assertThat(row.warehouseName()).isNotBlank();
            assertThat(row.quantity()).isNotNull();
            assertThat(row.amount()).isNotNull();
        });
        System.out.println("ITEM_HISTORY_REPORT_V2_BETA pageRows=" + result.rows().size()
                + ", totalElements=" + result.totalElements());
        result.rows().stream().limit(5).forEach(row -> System.out.println(
                "ITEM_HISTORY_REPORT_V2_SAMPLE item=" + row.itemCode()
                        + ", transaction=" + row.transactionCode()
                        + ", type=" + row.transactionType()
                        + ", date=" + row.transactionDate()
                        + ", site=" + row.siteCode()
                        + ", warehouse=" + row.warehouseCode()
                        + ", batch=" + row.batchNumber()
                        + ", quantity=" + row.quantity()
                        + ", unitCost=" + row.unitCost()
                        + ", amount=" + row.amount()
                        + ", canceled=" + row.canceled()));
    }
}
