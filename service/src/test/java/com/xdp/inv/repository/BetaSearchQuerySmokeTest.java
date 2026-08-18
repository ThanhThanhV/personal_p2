package com.xdp.inv.repository;

import com.xdp.inv.job.repo.JobExecutionLogRepo;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.SpringBootConfiguration;
import org.springframework.boot.autoconfigure.EnableAutoConfiguration;
import org.springframework.boot.persistence.autoconfigure.EntityScan;
import org.springframework.boot.jdbc.test.autoconfigure.AutoConfigureTestDatabase;
import org.springframework.boot.data.jpa.test.autoconfigure.DataJpaTest;
import org.springframework.context.annotation.Bean;
import org.springframework.data.jpa.repository.support.JpaRepositoryFactory;
import org.springframework.data.domain.PageRequest;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.test.util.ReflectionTestUtils;
import com.xdp.inv.report.warehouse_monthly.repository.WarehouseMonthlyReportRepository;

import java.time.Instant;
import java.time.LocalDate;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

@DataJpaTest(properties = {
        "spring.jpa.hibernate.ddl-auto=none",
        "spring.flyway.enabled=false",
        "spring.jpa.properties.hibernate.default_schema=scm_inv_service",
        "spring.data.jpa.repositories.enabled=false",
        "TZ=Asia/Ho_Chi_Minh",
        "spring.jackson.time-zone=Asia/Ho_Chi_Minh"
})
@AutoConfigureTestDatabase(replace = AutoConfigureTestDatabase.Replace.NONE)
@Transactional(readOnly = true)
@EnabledIfEnvironmentVariable(named = "WAREHOUSE_MONTHLY_DB_TEST", matches = "true")
class BetaSearchQuerySmokeTest {

    private static final long COMPANY_ID = 8399534749773824L;
    private static final LocalDate AUGUST_2026 = LocalDate.of(2026, 8, 1);

    @Autowired
    WarehouseMonthlySummaryRepo summaryRepo;

    @Autowired
    JobExecutionLogRepo jobRepo;

    @Autowired
    NamedParameterJdbcTemplate jdbcTemplate;

    @SpringBootConfiguration
    @EnableAutoConfiguration
    @EntityScan(basePackages = "com.xdp.inv")
    static class TestApplication {

        @Bean
        WarehouseMonthlySummaryRepo warehouseMonthlySummaryRepo(jakarta.persistence.EntityManager entityManager) {
            return new JpaRepositoryFactory(entityManager).getRepository(WarehouseMonthlySummaryRepo.class);
        }

        @Bean
        JobExecutionLogRepo jobExecutionLogRepo(jakarta.persistence.EntityManager entityManager) {
            return new JpaRepositoryFactory(entityManager).getRepository(JobExecutionLogRepo.class);
        }
    }

    @DynamicPropertySource
    static void databaseProperties(DynamicPropertyRegistry registry) {
        registry.add("TZ", () -> "Asia/Ho_Chi_Minh");
        registry.add("tz", () -> "Asia/Ho_Chi_Minh");
        registry.add("spring.jackson.time-zone", () -> "Asia/Ho_Chi_Minh");
        registry.add("spring.datasource.url", () -> System.getenv("AUDIT_DB_URL"));
        registry.add("spring.datasource.username", () -> System.getenv("AUDIT_DB_USER"));
        registry.add("spring.datasource.password", () -> System.getenv("AUDIT_DB_PASSWORD"));
        registry.add("spring.datasource.driver-class-name", () -> "org.postgresql.Driver");
    }

    @Test
    void summarySearchesReturnPersistedBetaData() {
        var page = summaryRepo.searchDataWithReferences(
                COMPANY_ID, AUGUST_2026, AUGUST_2026,
                true, 656148975712000L,
                true, 656232521692928L,
                false, -1L,
                true, 568052067835136L,
                PageRequest.of(0, 5));
        assertThat(page.getTotalElements()).isPositive();
        assertThat(page).allSatisfy(row -> {
            assertThat(row.getSiteCode()).isNotBlank();
            assertThat(row.getSiteName()).isNotBlank();
            assertThat(row.getWarehouseCode()).isNotBlank();
            assertThat(row.getWarehouseName()).isNotBlank();
            assertThat(row.getItemCode()).isNotBlank();
            assertThat(row.getItemName()).isNotBlank();
        });

        var aggregate = summaryRepo.aggregateByMonthPayload(
                COMPANY_ID, AUGUST_2026, AUGUST_2026,
                true, List.of(656148975712000L),
                true, List.of(656232521692928L),
                false, List.of("__none__"),
                false, List.of(-1L),
                true, List.of(568052067835136L));
        assertThat(aggregate).hasSize(1);
    }

    @Test
    void monthlyReportNativeQueryReturnsPersistedBetaData() {
        var report = reportRepository().search(
                COMPANY_ID, LocalDate.of(2025, 12, 1), AUGUST_2026,
                List.of("SITE", "WAREHOUSE", "ITEM"),
                List.of(-1L), List.of(-1L), List.of("#"), List.of(-1L), List.of(-1L),
                5, 0L
        );

        assertThat(report).isNotEmpty();
        assertThat(report.get(0).totalRows()).isPositive();
        assertThat(report).allMatch(row -> row.monthDate() == null);
        assertThat(report).allSatisfy(row -> {
            assertThat(row.siteCode()).isNotBlank();
            assertThat(row.siteName()).isNotBlank();
            assertThat(row.warehouseCode()).isNotBlank();
            assertThat(row.warehouseName()).isNotBlank();
            assertThat(row.itemId()).isNotNull();
            assertThat(row.itemCode()).isNotBlank();
            assertThat(row.itemName()).isNotBlank();
            assertThat(row.unit()).isNotBlank();
            if (row.goodsTypeId() != null) {
                assertThat(row.goodsTypeCode()).isNotBlank();
                assertThat(row.goodsTypeName()).isNotBlank();
            }
            if (row.goodsGroupId() != null) {
                assertThat(row.goodsGroupCode()).isNotBlank();
                assertThat(row.goodsGroupName()).isNotBlank();
            }
        });
    }

    @Test
    void latestClosedMonthCanBeUsedAsDefaultReportPeriod() {
        LocalDate latestMonth = summaryRepo.findLatestClosedMonth(COMPANY_ID);
        assertThat(latestMonth).isNotNull();

        var report = reportRepository().search(
                COMPANY_ID, latestMonth, latestMonth,
                List.of("SITE", "WAREHOUSE", "ITEM"),
                List.of(-1L), List.of(-1L), List.of("#"), List.of(-1L), List.of(-1L),
                5, 0L
        );

        assertThat(report).isNotEmpty();
    }

    private WarehouseMonthlyReportRepository reportRepository() {
        WarehouseMonthlyReportRepository repository = new WarehouseMonthlyReportRepository(jdbcTemplate);
        ReflectionTestUtils.setField(repository, "dbSchema", "scm_inv_service");
        return repository;
    }

    @Test
    void emptyJobExecutionSearchRunsWithoutDatabaseBindingError() {
        var page = jobRepo.searchExecutions(
                COMPANY_ID,
                false, "__none__",
                false, -1,
                false, "__none__",
                false, "__none__",
                Instant.EPOCH, Instant.parse("9999-12-31T23:59:59Z"),
                PageRequest.of(0, 5));
        assertThat(page).isEmpty();
    }
}
