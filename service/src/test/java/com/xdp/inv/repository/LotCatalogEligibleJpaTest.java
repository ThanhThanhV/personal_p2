package com.xdp.inv.repository;

import com.xdp.inv.dto.response.EligibleLotCatalogResponse;
import com.xdp.inv.model.LotBinding;
import com.xdp.inv.model.LotCatalog;
import com.xdp.inv.model.LotMaster;
import jakarta.persistence.EntityManager;
import jakarta.persistence.PersistenceContext;
import org.junit.jupiter.api.Test;
import org.springframework.boot.SpringBootConfiguration;
import org.springframework.boot.autoconfigure.EnableAutoConfiguration;
import org.springframework.boot.data.jpa.test.autoconfigure.DataJpaTest;
import org.springframework.boot.jdbc.test.autoconfigure.AutoConfigureTestDatabase;
import org.springframework.boot.persistence.autoconfigure.EntityScan;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.annotation.ComponentScan;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.FilterType;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.jpa.repository.config.EnableJpaRepositories;
import org.springframework.test.context.TestPropertySource;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

@DataJpaTest
@AutoConfigureTestDatabase(replace = AutoConfigureTestDatabase.Replace.NONE)
@TestPropertySource(properties = {
        "spring.datasource.url=jdbc:h2:mem:lot_catalog_eligible;MODE=PostgreSQL;DATABASE_TO_LOWER=TRUE;INIT=CREATE SCHEMA IF NOT EXISTS scm_inv_service",
        "spring.datasource.driver-class-name=org.h2.Driver",
        "spring.datasource.username=sa",
        "spring.datasource.password=",
        "spring.jpa.hibernate.ddl-auto=create-drop",
        "spring.flyway.enabled=false"
})
class LotCatalogEligibleJpaTest {

    @Configuration(proxyBeanMethods = false)
    @SpringBootConfiguration
    @EnableAutoConfiguration
    @EntityScan(basePackages = "com.xdp.inv")
    @EnableJpaRepositories(
            basePackages = "com.xdp.inv.repository",
            includeFilters = @ComponentScan.Filter(
                    type = FilterType.ASSIGNABLE_TYPE, classes = LotCatalogRepo.class),
            excludeFilters = @ComponentScan.Filter(
                    type = FilterType.REGEX,
                    pattern = "com\\.xdp\\.inv\\.repository\\.(?!LotCatalogRepo).*"))
    static class TestApplication {
    }

    @PersistenceContext
    EntityManager entityManager;

    @Autowired
    LotCatalogRepo repository;

    @Test
    void returnsUnboundAndExactBindingButExcludesBindingFromOtherWarehouse() {
        Instant start = Instant.parse("2026-09-01T00:00:00Z");
        Instant end = Instant.parse("2026-10-01T00:00:00Z");
        persistCatalog(1L, "UNUSED", start, end);
        persistCatalog(2L, "MATCHED", start, end);
        persistCatalog(3L, "OTHER-WH", start, end);
        LotCatalog expired = LotCatalog.builder()
                .id(4L).companyId(1L).code("EXPIRED").normalizedCode("EXPIRED")
                .validFrom(start).validTo(end)
                .expiredAt(Instant.parse("2026-09-10T00:00:00Z"))
                .state("ACTIVE").status(1).build();
        entityManager.persist(expired);
        persistBinding(20L, 2L, 10L, 100L, 200L);
        persistBinding(30L, 3L, 10L, 100L, 999L);
        entityManager.persist(LotBinding.builder()
                .id(21L).companyId(1L).lotCatalogId(2L).itemId(10L)
                .siteId(100L).warehouseId(200L).bindingLevel("LOCATION")
                .locationId(400L).parentBindingId(20L)
                .state("ACTIVE").status(1).build());
        entityManager.persist(LotMaster.builder()
                .id(2000L).companyId(1L).lotCatalogId(2L).lotBindingId(20L)
                .code("MATCHED").itemId(10L).siteId(100L).warehouseId(200L)
                .quantity(BigDecimal.TEN).available(BigDecimal.TEN).unit("EA").status(1).build());
        entityManager.flush();

        List<EligibleLotCatalogResponse> result = repository.findEligible(
                1L, 10L, 100L, 200L, null, Instant.parse("2026-09-15T08:00:00Z"));

        assertThat(result).extracting(EligibleLotCatalogResponse::code)
                .containsExactly("MATCHED", "UNUSED");
        EligibleLotCatalogResponse matched = result.stream()
                .filter(value -> "MATCHED".equals(value.code())).findFirst().orElseThrow();
        EligibleLotCatalogResponse unused = result.stream()
                .filter(value -> "UNUSED".equals(value.code())).findFirst().orElseThrow();
        assertThat(unused.usageStatus()).isEqualTo("UNUSED");
        assertThat(matched.usageStatus()).isEqualTo("MATCHED");
        assertThat(matched.lotId()).isEqualTo(2000L);
        assertThat(repository.findEligible(1L, 10L, 100L, 200L, null, end)).isEmpty();

        List<EligibleLotCatalogResponse> atMatchedLocation = repository.findEligible(
                1L, 10L, 100L, 200L, 400L, Instant.parse("2026-09-15T08:00:00Z"));
        EligibleLotCatalogResponse locationMatched = atMatchedLocation.stream()
                .filter(value -> "MATCHED".equals(value.code())).findFirst().orElseThrow();
        assertThat(locationMatched.usageStatus()).isEqualTo("LOCATION_MATCHED");
        assertThat(locationMatched.bindingLevel()).isEqualTo("LOCATION");
        assertThat(locationMatched.warehouseBindingId()).isEqualTo(20L);
        assertThat(locationMatched.locationBindingId()).isEqualTo(21L);
        assertThat(locationMatched.matchedLocationId()).isEqualTo(400L);

        EligibleLotCatalogResponse warehouseMatched = repository.findEligible(
                        1L, 10L, 100L, 200L, 401L, Instant.parse("2026-09-15T08:00:00Z"))
                .stream().filter(value -> "MATCHED".equals(value.code())).findFirst().orElseThrow();
        assertThat(warehouseMatched.usageStatus()).isEqualTo("WAREHOUSE_MATCHED");
        assertThat(warehouseMatched.bindingLevel()).isEqualTo("WAREHOUSE");
        assertThat(warehouseMatched.locationBindingId()).isNull();
    }

    @Test
    void searchSupportsMultipleStatesAndStatuses() {
        Instant start = Instant.parse("2026-09-01T00:00:00Z");
        Instant end = Instant.parse("2026-10-01T00:00:00Z");
        persistCatalog(11L, "ACTIVE-LOT", start, end, "ACTIVE", 1);
        persistCatalog(12L, "DRAFT-LOT", start, end, "DRAFT", 0);
        persistCatalog(13L, "CLOSED-LOT", start, end, "CLOSED", 1);
        entityManager.flush();

        var result = repository.search(1L, "LOT", true, List.of("ACTIVE", "DRAFT"),
                true, List.of(1, 0), PageRequest.of(0, 20));

        assertThat(result.getContent()).extracting(LotCatalog::getCode)
                .containsExactlyInAnyOrder("ACTIVE-LOT", "DRAFT-LOT");
    }

    private void persistCatalog(Long id, String code, Instant from, Instant to) {
        persistCatalog(id, code, from, to, "ACTIVE", 1);
    }

    private void persistCatalog(Long id, String code, Instant from, Instant to,
                                String state, Integer status) {
        entityManager.persist(LotCatalog.builder()
                .id(id).companyId(1L).code(code).normalizedCode(code)
                .validFrom(from).validTo(to).state(state).status(status).build());
    }

    private void persistBinding(Long id, Long catalogId, Long itemId, Long siteId, Long warehouseId) {
        entityManager.persist(LotBinding.builder()
                .id(id).companyId(1L).lotCatalogId(catalogId).itemId(itemId)
                .siteId(siteId).warehouseId(warehouseId).bindingLevel("WAREHOUSE")
                .state("ACTIVE").status(1).build());
    }
}
