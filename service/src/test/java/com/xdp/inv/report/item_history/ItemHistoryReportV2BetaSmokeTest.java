package com.xdp.inv.report.item_history;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.xdp.inv.report.item_history.dto.ItemHistoryReportRequest;
import com.xdp.inv.report.item_history.dto.ItemHistoryReportSort;
import com.xdp.inv.report.item_history.repository.ItemHistoryReportCustomRepository;
import com.xdp.inv.report.item_history.service.ItemHistoryReportServiceV2;
import com.xdp.lib.dto.RequestContext;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.springframework.test.util.ReflectionTestUtils;

import static org.assertj.core.api.Assertions.assertThat;
import static com.xdp.inv.report.ReportV2Phase3DatabaseSmokeTest.mdCatalog;

import java.util.Map;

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

        ItemHistoryReportServiceV2 service = new ItemHistoryReportServiceV2(repository, mdCatalog(), new ObjectMapper());
        var result = service.search(RequestContext.of(Long.parseLong(System.getenv("AUDIT_CID")), "audit"), new ItemHistoryReportRequest(),
                0, 50, ItemHistoryReportSort.TRANSACTION_DATE, "DESC");

        assertThat(result.totalElements()).isPositive();
        assertThat(result.content()).hasSize(50).allSatisfy(row -> {
            assertThat(row.itemCode()).isNotBlank();
            assertThat(row.itemName()).isNotBlank();
            assertThat(row.siteName()).isNotBlank();
            assertThat(row.warehouseName()).isNotBlank();
            assertThat(row.quantity()).isNotNull();
            assertThat(row.amount()).isNotNull();
            assertThat(row.baseUnit()).isNotBlank();
            assertThat(row.unitExchanges()).isNotNull();
        });
        System.out.println("ITEM_HISTORY_REPORT_V2_BETA pageRows=" + result.content().size()
                + ", totalElements=" + result.totalElements());
        result.content().stream().limit(5).forEach(row -> System.out.println(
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
                        + ", baseUnit=" + row.baseUnit()
                        + ", unitExchanges=" + row.unitExchanges()
                        + ", canceled=" + row.canceled()));
    }

    @Test
    void auditAllLotAndHeaderCasesOnBeta() {
        DriverManagerDataSource dataSource = new DriverManagerDataSource(
                System.getenv("AUDIT_DB_URL"), System.getenv("AUDIT_DB_USER"), System.getenv("AUDIT_DB_PASSWORD"));
        dataSource.setDriverClassName("org.postgresql.Driver");
        NamedParameterJdbcTemplate jdbc = new NamedParameterJdbcTemplate(dataSource);
        long cid = Long.parseLong(System.getenv("AUDIT_CID"));
        Map<String, Object> params = Map.of("companyId", cid);

        System.out.println("ITEM_HISTORY_AUDIT_LOT_ACTIONS=" + jdbc.queryForList("""
                SELECT action, command, COUNT(*) row_count
                FROM scm_inv_service.lot_history
                WHERE company_id = :companyId AND status = 1
                GROUP BY action, command
                ORDER BY action, command
                """, params));
        System.out.println("ITEM_HISTORY_AUDIT_HEADER_TRANSACTIONS=" + jdbc.queryForList("""
                SELECT ih.transaction, COUNT(DISTINCT ih.id) header_count,
                       COUNT(DISTINCT lt.id) lot_transaction_count,
                       COUNT(DISTINCT lh.id) lot_history_count
                FROM scm_inv_service.inv_header ih
                LEFT JOIN scm_inv_service.lot_transaction lt
                  ON lt.inv_header_id = ih.id AND lt.company_id = :companyId
                LEFT JOIN scm_inv_service.lot_history lh
                  ON lh.inv_header_id = ih.id AND lh.company_id = :companyId
                WHERE ih.company_id = :companyId AND ih.status = 1
                  AND (lt.id IS NOT NULL OR lh.id IS NOT NULL)
                GROUP BY ih.transaction
                ORDER BY ih.transaction
                """, params));
        System.out.println("ITEM_HISTORY_AUDIT_LOT_REFS=" + jdbc.queryForList("""
                SELECT COALESCE(ref_type, '<NULL>') ref_type, COUNT(*) row_count
                FROM scm_inv_service.lot_transaction
                WHERE company_id = :companyId AND status IN (1, 2)
                GROUP BY ref_type
                ORDER BY ref_type
                """, params));
    }
}
