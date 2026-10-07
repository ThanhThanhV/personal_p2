package com.xdp.inv.repository;

import org.junit.jupiter.api.Disabled;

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
        // H2 in-memory starts empty; create only, never issue DROP at startup/shutdown.
        "spring.jpa.hibernate.ddl-auto=create-only",
        "spring.flyway.enabled=false"
})
@Disabled("Khong chay test DB trong RAM; can thiet ke lai voi DB test rieng truoc khi bat lai")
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
        persistCatalog(5L, "LOCATION-MATCHED", start, end);
        LotCatalog expired = LotCatalog.builder()
                .id(4L).companyId(1L).code("EXPIRED").normalizedCode("EXPIRED")
                .validFrom(start).validTo(end)
                .expiredAt(Instant.parse("2026-09-10T00:00:00Z"))
                .status(1).build();
        entityManager.persist(expired);
        persistBinding(20L, 2L, 10L, 100L, 200L);
        persistBinding(30L, 3L, 10L, 100L, 999L);
        entityManager.persist(LotBinding.builder()
                .id(21L).companyId(1L).lotCatalogId(5L).itemId(10L)
                .siteId(100L).warehouseId(200L).bindingLevel("LOCATION")
                .locationId(400L)
                .state("ACTIVE").status(1).build());
        entityManager.persist(LotMaster.builder()
                .id(2000L).companyId(1L).lotCatalogId(2L).lotBindingId(20L)
                .code("MATCHED").itemId(10L).siteId(100L).warehouseId(200L)
                .quantity(BigDecimal.TEN).available(BigDecimal.TEN).unit("EA").status(1).build());
        entityManager.persist(LotMaster.builder()
                .id(2001L).companyId(1L).lotCatalogId(5L).lotBindingId(21L)
                .code("LOCATION-MATCHED").itemId(10L).siteId(100L).warehouseId(200L)
                .locationId(400L).quantity(BigDecimal.TEN).available(BigDecimal.TEN)
                .unit("EA").status(1).build());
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
                .filter(value -> "LOCATION-MATCHED".equals(value.code())).findFirst().orElseThrow();
        assertThat(locationMatched.usageStatus()).isEqualTo("MATCHED");
        assertThat(locationMatched.bindingLevel()).isEqualTo("LOCATION");
        assertThat(locationMatched.warehouseBindingId()).isNull();
        assertThat(locationMatched.locationBindingId()).isEqualTo(21L);
        assertThat(locationMatched.matchedLocationId()).isEqualTo(400L);

        assertThat(repository.findEligible(
                        1L, 10L, 100L, 200L, 401L, Instant.parse("2026-09-15T08:00:00Z")))
                .extracting(EligibleLotCatalogResponse::code)
                .containsExactly("UNUSED");
    }

    @Test
    void searchSupportsMultipleStatuses() {
        Instant start = Instant.parse("2026-09-01T00:00:00Z");
        Instant end = Instant.parse("2026-10-01T00:00:00Z");
        persistCatalog(11L, "ACTIVE-LOT", start, end, 1);
        persistCatalog(12L, "INACTIVE-LOT", start, end, 0);
        persistCatalog(13L, "OTHER-ACTIVE-LOT", start, end, 1);
        entityManager.flush();

        var result = repository.search(
                1L, true, "LOT", true, List.of(1, 0), PageRequest.of(0, 20));

        assertThat(result.getContent()).extracting(LotCatalog::getCode)
                .containsExactlyInAnyOrder("ACTIVE-LOT", "INACTIVE-LOT", "OTHER-ACTIVE-LOT");

        var activeOnly = repository.search(
                1L, true, "LOT", true, List.of(1), PageRequest.of(0, 20));
        assertThat(activeOnly.getContent()).extracting(LotCatalog::getCode)
                .containsExactlyInAnyOrder("ACTIVE-LOT", "OTHER-ACTIVE-LOT");

        var withoutKeyword = repository.search(
                1L, false, "", false, List.of(-1), PageRequest.of(0, 20));
        assertThat(withoutKeyword.getContent()).extracting(LotCatalog::getCode)
                .containsExactlyInAnyOrder("ACTIVE-LOT", "INACTIVE-LOT", "OTHER-ACTIVE-LOT");
    }

    private void persistCatalog(Long id, String code, Instant from, Instant to) {
        persistCatalog(id, code, from, to, 1);
    }

    private void persistCatalog(Long id, String code, Instant from, Instant to,
                                Integer status) {
        entityManager.persist(LotCatalog.builder()
                .id(id).companyId(1L).code(code).normalizedCode(code)
                .validFrom(from).validTo(to).status(status).build());
    }

    private void persistBinding(Long id, Long catalogId, Long itemId, Long siteId, Long warehouseId) {
        entityManager.persist(LotBinding.builder()
                .id(id).companyId(1L).lotCatalogId(catalogId).itemId(itemId)
                .siteId(siteId).warehouseId(warehouseId).bindingLevel("WAREHOUSE")
                .state("ACTIVE").status(1).build());
    }
}
