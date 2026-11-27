package com.xdp.inv.report.inventory;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.xdp.inv.report.inventory.dto.InventoryBalanceReportRequest;
import com.xdp.inv.report.inventory.repository.InventoryBalanceReportCustomRepo;
import com.xdp.inv.report.inventory.service.InventoryBalanceRealtimeReportService;
import com.xdp.inv.report.common.ReportScalePolicy;
import com.xdp.inv.report.warehouse_monthly.repository.WarehouseMonthlyReportRepository;
import com.xdp.inv.report.inventory.service.InventoryBalanceUnitEnricher;
import com.xdp.inv.repository.CategoryRepo;
import com.xdp.inv.repository.ItemRepo;
import com.xdp.inv.repository.SiteRepo;
import com.xdp.inv.repository.WarehouseLocationRepo;
import com.xdp.inv.repository.WarehouseMonthlySummaryRepo;
import com.xdp.inv.repository.WarehouseRepo;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.SpringBootConfiguration;
import org.springframework.boot.autoconfigure.EnableAutoConfiguration;
import org.springframework.boot.data.jpa.test.autoconfigure.DataJpaTest;
import org.springframework.boot.jdbc.test.autoconfigure.AutoConfigureTestDatabase;
import org.springframework.boot.persistence.autoconfigure.EntityScan;
import org.springframework.context.annotation.Bean;
import org.springframework.data.jpa.repository.support.JpaRepositoryFactory;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.transaction.annotation.Transactional;
import com.xdp.md.sdk.shared.UnitSharedService;

import java.time.Instant;
import java.time.LocalDate;

import static org.assertj.core.api.Assertions.assertThat;
import static com.xdp.inv.report.ReportV2Phase3DatabaseSmokeTest.mdCatalog;

@DataJpaTest(properties = {
        "spring.jpa.hibernate.ddl-auto=none",
        "spring.flyway.enabled=false",
        "spring.jpa.properties.hibernate.default_schema=scm_inv_service",
        "spring.data.jpa.repositories.enabled=false"
})
@AutoConfigureTestDatabase(replace = AutoConfigureTestDatabase.Replace.NONE)
@Transactional(readOnly = true)
@EnabledIfEnvironmentVariable(named = "WAREHOUSE_MONTHLY_DB_TEST", matches = "true")
class InventoryBalanceRealtimeBetaSmokeTest {

    @Autowired WarehouseMonthlySummaryRepo summaryRepo;
    @Autowired SiteRepo siteRepo;
    @Autowired WarehouseRepo warehouseRepo;
    @Autowired WarehouseLocationRepo locationRepo;
    @Autowired ItemRepo itemRepo;
    @Autowired CategoryRepo categoryRepo;
    @Autowired NamedParameterJdbcTemplate jdbc;

    @SpringBootConfiguration
    @EnableAutoConfiguration
    @EntityScan(basePackages = "com.xdp.inv")
    static class TestApplication {
        @Bean WarehouseMonthlySummaryRepo summaryRepo(jakarta.persistence.EntityManager em) {
            return new JpaRepositoryFactory(em).getRepository(WarehouseMonthlySummaryRepo.class);
        }
        @Bean SiteRepo siteRepo(jakarta.persistence.EntityManager em) {
            return new JpaRepositoryFactory(em).getRepository(SiteRepo.class);
        }
        @Bean WarehouseRepo warehouseRepo(jakarta.persistence.EntityManager em) {
            return new JpaRepositoryFactory(em).getRepository(WarehouseRepo.class);
        }
        @Bean WarehouseLocationRepo locationRepo(jakarta.persistence.EntityManager em) {
            return new JpaRepositoryFactory(em).getRepository(WarehouseLocationRepo.class);
        }
        @Bean ItemRepo itemRepo(jakarta.persistence.EntityManager em) {
            return new JpaRepositoryFactory(em).getRepository(ItemRepo.class);
        }
        @Bean CategoryRepo categoryRepo(jakarta.persistence.EntityManager em) {
            return new JpaRepositoryFactory(em).getRepository(CategoryRepo.class);
        }
    }

    @DynamicPropertySource
    static void databaseProperties(DynamicPropertyRegistry registry) {
        registry.add("spring.datasource.url", () -> System.getenv("AUDIT_DB_URL"));
        registry.add("spring.datasource.username", () -> System.getenv("AUDIT_DB_USER"));
        registry.add("spring.datasource.password", () -> System.getenv("AUDIT_DB_PASSWORD"));
        registry.add("spring.datasource.driver-class-name", () -> "org.postgresql.Driver");
    }

    @Test
    void checkpointPlusRealtimeMovementsAreBalancedAndNonNegative() {
        long cid = Long.parseLong(System.getenv("AUDIT_CID"));
        InventoryBalanceReportCustomRepo reportRepo = new InventoryBalanceReportCustomRepo(jdbc);
        ReflectionTestUtils.setField(reportRepo, "dbSchema", "scm_inv_service");
        InventoryBalanceRealtimeReportService service = new InventoryBalanceRealtimeReportService(
                reportRepo, new InventoryBalanceUnitEnricher(org.mockito.Mockito.mock(UnitSharedService.class)),
                scalePolicy(), mdCatalog(), new ObjectMapper());
        InventoryBalanceReportRequest request = new InventoryBalanceReportRequest();
        request.setPage(0);
        request.setSize(500);

        var response = service.search(com.xdp.lib.dto.RequestContext.of(cid, "audit"), LocalDate.of(2026, 7, 1), LocalDate.of(2026, 7, 1),
                Instant.parse("2026-08-01T00:00:00Z"), request);

        assertThat(response.totalElements()).isPositive();
        assertThat(response.content()).isNotEmpty();
        assertThat(response.total().importQty().add(response.total().exportQty())).isPositive();
        System.out.println("INVENTORY_BALANCE_REALTIME_BETA rows=" + response.totalElements()
                + ", openingQty=" + response.total().openingQty()
                + ", importQty=" + response.total().importQty()
                + ", exportQty=" + response.total().exportQty()
                + ", closingQty=" + response.total().closingQty()
                + ", openingAmount=" + response.total().openingAmount()
                + ", importAmount=" + response.total().importAmount()
                + ", exportAmount=" + response.total().exportAmount()
                + ", closingAmount=" + response.total().closingAmount());
        assertThat(response.content()).allSatisfy(row -> {
            assertThat(row.openingQty().add(row.importQty()).subtract(row.exportQty()))
                    .isEqualByComparingTo(row.closingQty());
            assertThat(row.openingAmount().add(row.importAmount()).subtract(row.exportAmount()))
                    .isEqualByComparingTo(row.closingAmount());
            assertThat(row.closingQty()).isNotNegative();
            assertThat(row.closingAmount()).isNotNegative();
        });
    }

    @Test
    void auditRequestedItemRange() {
        long cid = Long.parseLong(System.getenv("AUDIT_CID"));
        long itemId = 567679603092736L;
        System.out.println("INVENTORY_BALANCE_REQUEST_AUDIT=" + jdbc.queryForMap("""
                SELECT
                  (SELECT MIN(trans_date) FROM scm_inv_service.item_warehouse_history
                    WHERE company_id=:companyId AND item_id=:itemId AND status=1) AS first_history,
                  (SELECT COALESCE(SUM(ABS(quantity)),0) FROM scm_inv_service.item_warehouse_history
                    WHERE company_id=:companyId AND item_id=:itemId AND status=1
                      AND trans_date < '2025-08-01'::timestamptz) AS qty_before_start,
                  (SELECT MIN(month_date) FROM scm_inv_service.warehouse_monthly_summary
                    WHERE company_id=:companyId AND item_id=:itemId AND closed=true) AS first_summary,
                  (SELECT MAX(month_date) FROM scm_inv_service.warehouse_monthly_summary
                    WHERE company_id=:companyId AND item_id=:itemId AND closed=true) AS last_summary,
                  (SELECT COUNT(*) FROM scm_inv_service.warehouse_monthly_summary
                    WHERE company_id=:companyId AND item_id=:itemId AND closed=true
                      AND month_date BETWEEN '2025-08-01' AND '2026-08-01') AS summary_rows
                """, java.util.Map.of("companyId", cid, "itemId", itemId)));
        WarehouseMonthlyReportRepository monthlyRepository = new WarehouseMonthlyReportRepository(jdbc);
        ReflectionTestUtils.setField(monthlyRepository, "dbSchema", "scm_inv_service");
        var monthly = monthlyRepository.search(
                cid, LocalDate.of(2025, 8, 1), LocalDate.of(2026, 8, 1),
                java.util.List.of("SITE", "WAREHOUSE", "ITEM"), java.util.List.of(-1L),
                java.util.List.of(-1L), java.util.List.of("#"), java.util.List.of(-1L),
                java.util.List.of(itemId), 500, 0, System.getenv("WAREHOUSE_MONTHLY_MD_CATALOG_JSON"));
        InventoryBalanceReportCustomRepo reportRepo = new InventoryBalanceReportCustomRepo(jdbc);
        ReflectionTestUtils.setField(reportRepo, "dbSchema", "scm_inv_service");
        InventoryBalanceRealtimeReportService service = new InventoryBalanceRealtimeReportService(
                reportRepo, new InventoryBalanceUnitEnricher(org.mockito.Mockito.mock(UnitSharedService.class)),
                scalePolicy(), mdCatalog(), new ObjectMapper());
        InventoryBalanceReportRequest request = new InventoryBalanceReportRequest();
        request.setItemIds(java.util.List.of(itemId));
        request.setPage(0);
        request.setSize(500);
        var v2 = service.search(com.xdp.lib.dto.RequestContext.of(cid, "audit"), LocalDate.of(2025, 8, 1), LocalDate.of(2026, 8, 1),
                Instant.parse("2026-09-01T00:00:00Z"), request);
        var monthlyTotal = monthly.stream().collect(java.util.stream.Collectors.toMap(
                row -> "total", row -> new java.math.BigDecimal[]{row.openingQty(), row.openingAmount(),
                        row.importQty(), row.importAmount(), row.exportQty(), row.exportAmount(),
                        row.closingQty(), row.closingAmount()},
                (left, right) -> { for (int i = 0; i < left.length; i++) left[i] = left[i].add(right[i]); return left; }
        )).get("total");
        System.out.println("INVENTORY_BALANCE_MONTHLY_TOTAL=" + java.util.Arrays.toString(monthlyTotal));
        System.out.println("INVENTORY_BALANCE_V2_TOTAL=" + v2.total() + ", rows=" + v2.totalElements());
        assertThat(v2.totalElements()).isPositive();
        assertThat(v2.content()).allSatisfy(row -> {
            assertThat(row.itemCode()).isNotBlank();
            assertThat(row.itemName()).isNotBlank();
            assertThat(row.unit()).isNotBlank();
            assertThat(row.unitName()).isNotBlank();
            if (row.goodsTypeId() != null) {
                assertThat(row.goodsTypeCode()).isNotBlank();
                assertThat(row.goodsTypeName()).isNotBlank();
            }
            if (row.goodsGroupId() != null) {
                assertThat(row.goodsGroupCode()).isNotBlank();
                assertThat(row.goodsGroupName()).isNotBlank();
            }
        });
        assertThat(v2.total().openingQty()).isEqualByComparingTo(monthlyTotal[0]);
        assertThat(v2.total().importQty()).isEqualByComparingTo(monthlyTotal[2]);
        assertThat(v2.total().exportQty()).isEqualByComparingTo(monthlyTotal[4]);
        assertThat(v2.total().closingQty()).isEqualByComparingTo(monthlyTotal[6]);
        assertThat(v2.total().openingAmount()).isEqualByComparingTo(monthlyTotal[1]);
        assertThat(v2.total().importAmount()).isEqualByComparingTo(monthlyTotal[3]);
        assertThat(v2.total().exportAmount()).isEqualByComparingTo(monthlyTotal[5]);
        assertThat(v2.total().closingAmount()).isEqualByComparingTo(monthlyTotal[7]);
    }

    private ReportScalePolicy scalePolicy() {
        ReportScalePolicy policy = org.mockito.Mockito.mock(ReportScalePolicy.class);
        org.mockito.Mockito.when(policy.resolve(org.mockito.ArgumentMatchers.any()))
                .thenReturn(new ReportScalePolicy.Scale(0, 3));
        return policy;
    }

}
