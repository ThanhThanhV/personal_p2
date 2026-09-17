package com.xdp.inv.repository;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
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

    private static final long COMPANY_ID = 137L;

    @Autowired
    private ItemRepo itemRepo;

    @SpringBootConfiguration
    @EnableAutoConfiguration
    @EntityScan(basePackages = "com.xdp.inv")
    static class TestApplication {

        @Bean
        ItemRepo itemRepo(jakarta.persistence.EntityManager entityManager) {
            return new JpaRepositoryFactory(entityManager).getRepository(ItemRepo.class);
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
                    assertThat(item.getSupplierSerialRequired()).isNotNull();
                    assertThat(item.getSystemSerial()).isNotNull();
                });

        assertThatCode(() -> itemRepo.getSuggest(
                COMPANY_ID, "a", Set.of("#"), Set.of("#"), Set.of(-1L),
                PageRequest.of(0, 1)).getTotalElements()).doesNotThrowAnyException();
    }

    @Test
    void everyItemSuggestRepositoryQueryExecutesAgainstDevPostgres() {
        assertThatCode(() -> itemRepo.getItemSiteSuggest(
                COMPANY_ID, -1L, -1L, -1L, Set.of(-1L), "#",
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
            assertThat(item.getSupplierSerialRequired()).isNotNull();
            assertThat(item.getSystemSerial()).isNotNull();
        });

        if (!page.isEmpty()) {
            var first = page.getContent().getFirst();
            try (var byCodes = itemRepo.getItemDTOByCodes(COMPANY_ID, Set.of(first.getCode()));
                 var byIds = itemRepo.getItemDTOByIds(COMPANY_ID, Set.of(first.getId()))) {
                assertThat(byCodes.toList()).allSatisfy(item -> {
                    assertThat(item.getSerialRequired()).isNotNull();
                    assertThat(item.getSupplierSerialRequired()).isNotNull();
                    assertThat(item.getSystemSerial()).isNotNull();
                });
                assertThat(byIds.toList()).allSatisfy(item -> {
                    assertThat(item.getSerialRequired()).isNotNull();
                    assertThat(item.getSupplierSerialRequired()).isNotNull();
                    assertThat(item.getSystemSerial()).isNotNull();
                });
            }
        }
    }
}
