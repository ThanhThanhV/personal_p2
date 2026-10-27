package com.xdp.inv.repository;

import com.xdp.inv.dto.projection.ItemExpiryPolicyVersionProjection;
import com.xdp.inv.model.Item;
import jakarta.persistence.EntityManager;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.SpringBootConfiguration;
import org.springframework.boot.autoconfigure.EnableAutoConfiguration;
import org.springframework.boot.data.jpa.test.autoconfigure.DataJpaTest;
import org.springframework.boot.jdbc.test.autoconfigure.AutoConfigureTestDatabase;
import org.springframework.boot.persistence.autoconfigure.EntityScan;
import org.springframework.context.annotation.Bean;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.jpa.repository.support.JpaRepositoryFactory;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;
import java.util.Set;
import java.util.stream.Stream;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;

/** Read-only smoke test for PostgreSQL syntax/binding used by Item suggest APIs. */
@DataJpaTest(properties = {
        "spring.jpa.hibernate.ddl-auto=none",
        "spring.flyway.enabled=false",
        "spring.data.jpa.repositories.enabled=false"
})
@AutoConfigureTestDatabase(replace = AutoConfigureTestDatabase.Replace.NONE)
@ActiveProfiles("dev")
@Transactional(readOnly = true)
@EnabledIfEnvironmentVariable(named = "ITEM_QUERY_DB_TEST", matches = "true")
class ItemSuggestPostgresDevSmokeTest {

    private static final Logger log = LoggerFactory.getLogger(ItemSuggestPostgresDevSmokeTest.class);

    private static final long COMPANY_ID = 137L;

    @Autowired
    private ItemRepo itemRepo;

    @Autowired
    private ItemExpiryPolicyHistoryRepo expiryHistoryRepo;

    @Autowired
    private EntityManager entityManager;

    @SpringBootConfiguration
    @EnableAutoConfiguration
    @EntityScan(basePackages = "com.xdp.inv")
    static class TestApplication {

        @Bean
        ItemRepo itemRepo(EntityManager entityManager) {
            return new JpaRepositoryFactory(entityManager).getRepository(ItemRepo.class);
        }

        @Bean
        ItemExpiryPolicyHistoryRepo expiryHistoryRepo(EntityManager entityManager) {
            return new JpaRepositoryFactory(entityManager).getRepository(ItemExpiryPolicyHistoryRepo.class);
        }
    }

    @Test
    void suggestDataAndCountQueriesExecuteWithDefaultAndRealKeyword() {
        var defaultPage = itemRepo.getSuggest(
                COMPANY_ID, "#", Set.of("#"), Set.of("#"), Set.of(-1L),
                PageRequest.of(0, 20));
        assertThat(defaultPage.getTotalElements()).isNotNegative();
        assertThat(defaultPage.getContent())
                .allSatisfy(item -> {
                    assertThat(item.getUseManualLot()).isNotNull();
                    assertThat(item.getLotManaged()).isNotNull();
                    assertThat(item.getSerialRequired()).isNotNull();
                    assertThat(item.getSerialSupplierRequired()).isNotNull();
                });

        assertThatCode(() -> itemRepo.getSuggest(
                COMPANY_ID, "a", Set.of("#"), Set.of("#"), Set.of(-1L),
                PageRequest.of(0, 1)).getTotalElements()).doesNotThrowAnyException();
    }

    @Test
    void everyItemSuggestRepositoryQueryExecutesAgainstDevPostgres() {
        assertThatCode(() -> itemRepo.getItemSiteSuggest(
                COMPANY_ID, -1L, -1L, -1L, Set.of(-1L), "#", "#",
                PageRequest.of(0, 1)).getTotalElements()).doesNotThrowAnyException();

        assertThatCode(() -> itemRepo.getByWarehouseSuggest(
                COMPANY_ID, -1L, -1L, Set.of(-1L), "#",
                PageRequest.of(0, 1)).getTotalElements()).doesNotThrowAnyException();

        assertThatCode(() -> itemRepo.searchItemWarehouse(
                COMPANY_ID, -1L, "#", PageRequest.of(0, 1)).getTotalElements())
                .doesNotThrowAnyException();

        assertThatCode(() -> itemRepo.searchItemWarehouseNoPage(
                COMPANY_ID, -1L, "#")).doesNotThrowAnyException();

        assertThatCode(() -> {
            try (Stream<?> rows = itemRepo.getItemSiteSuggestByCodes(
                    COMPANY_ID, Set.of("#"), Set.of("#"), Set.of("#"))) {
                rows.findFirst();
            }
        }).doesNotThrowAnyException();

        assertThatCode(() -> {
            try (Stream<?> rows = itemRepo.getItemSiteSuggestByIds(
                    COMPANY_ID, Set.of(-1L), Set.of(-1L), Set.of(-1L))) {
                rows.findFirst();
            }
        }).doesNotThrowAnyException();

        assertThatCode(() -> {
            try (Stream<?> rows = itemRepo.getItemWithInfoExchanges(
                    COMPANY_ID, Set.of(-1L))) {
                rows.findFirst();
            }
        }).doesNotThrowAnyException();

        assertThatCode(() -> {
            try (Stream<?> rows = itemRepo.getAll(COMPANY_ID, "#")) {
                rows.findFirst();
            }
        }).doesNotThrowAnyException();
    }

    @Test
    void itemDtoQueriesReturnLotAndSerialPolicies() {
        var page = itemRepo.findSearch(
                COMPANY_ID, "#", Set.of(-1L), Set.of(-1L), Set.of(-1L), Set.of(-1L),
                Set.of("#"), Set.of("#"), Set.of("#"), -1, PageRequest.of(0, 20));
        assertThat(page.getContent()).allSatisfy(item -> {
            assertThat(item.getLotManaged()).isNotNull();
            assertThat(item.getUseManualLot()).isNotNull();
            assertThat(item.getSerialRequired()).isNotNull();
            assertThat(item.getSerialSupplierRequired()).isNotNull();
        });

        if (!page.isEmpty()) {
            var first = page.getContent().getFirst();
            try (var byCodes = itemRepo.getItemDTOByCodes(COMPANY_ID, Set.of(first.getCode()));
                 var byIds = itemRepo.getItemDTOByIds(COMPANY_ID, Set.of(first.getId()))) {
                assertThat(byCodes.toList()).allSatisfy(item -> {
                    assertThat(item.getSerialRequired()).isNotNull();
                    assertThat(item.getSerialSupplierRequired()).isNotNull();
                });
                assertThat(byIds.toList()).allSatisfy(item -> {
                    assertThat(item.getSerialRequired()).isNotNull();
                    assertThat(item.getSerialSupplierRequired()).isNotNull();
                });
            }
        }
    }

    @Test
    void itemUsageAndStockQueriesExecuteOnDev137WithoutWritingData() {
        var page = itemRepo.findSearch(
                COMPANY_ID, "#", Set.of(-1L), Set.of(-1L), Set.of(-1L), Set.of(-1L),
                Set.of("#"), Set.of("#"), Set.of("#"), -1, PageRequest.of(0, 20));
        assertThat(page.getContent()).isNotEmpty();
        Set<Long> ids = page.getContent().stream().map(item -> item.getId())
                .collect(java.util.stream.Collectors.toSet());
        var repository = new ItemUnitUsageRepository(entityManager);

        var unitUsage = repository.findUsage(COMPANY_ID, ids, ids);
        var priceUsage = repository.findUsage(COMPANY_ID, ids, Set.of());
        assertThat(unitUsage.keySet()).containsExactlyInAnyOrderElementsOf(ids);
        assertThat(priceUsage.keySet()).containsExactlyInAnyOrderElementsOf(ids);
        priceUsage.forEach((id, usage) -> {
            assertThat(usage.storageSources()).isEmpty();
            assertThat(usage.headerCode()).isEqualTo(unitUsage.get(id).headerCode());
            assertThat(usage.status()).isEqualTo(unitUsage.get(id).status());
        });
        assertThat(repository.findBlockingStock(COMPANY_ID, ids).keySet()).isSubsetOf(ids);
        assertThat(repository.findUsage(-1L, ids, ids)).isEmpty();
        assertThat(repository.findBlockingStock(-1L, ids)).isEmpty();
    }

    /** Chỉ đọc Item/lịch sử/schema để đối chiếu lỗi thiếu phiên bản trên dev; không chạy migration hoặc sửa dữ liệu. */
    @Test
    void expiryVersionQueryExecutesForReportedItemAndKeepsCompanyScope() {
        long itemId = 693674585352448L;
        Item item = itemRepo.findByCompanyIdAndId(COMPANY_ID, itemId).orElseThrow();
        List<ItemExpiryPolicyVersionProjection> versions = expiryHistoryRepo.findLatestVersions(
                COMPANY_ID, Set.of(itemId));

        assertThat(versions).hasSizeLessThanOrEqualTo(1);
        assertThat(versions).allSatisfy(version -> {
            assertThat(version.getItemId()).isEqualTo(itemId);
            assertThat(version.getPolicyVersion()).isPositive();
        });
        assertThat(expiryHistoryRepo.findLatestVersions(-1L, Set.of(itemId))).isEmpty();
        Object[] column = (Object[]) entityManager.createNativeQuery("""
                SELECT is_nullable, column_default
                FROM information_schema.columns
                WHERE table_schema = 'scm_inv_service'
                  AND table_name = 'item'
                  AND column_name = 'expiry_policy_version'
                """).getSingleResult();
        log.info("Đối chiếu HSD chỉ đọc: company={}, item={}, storedVersion={}, historyVersion={}, nullable={}, default={}",
                COMPANY_ID, itemId, item.getExpiryPolicyVersion(),
                versions.isEmpty() ? null : versions.getFirst().getPolicyVersion(), column[0], column[1]);
    }
}
