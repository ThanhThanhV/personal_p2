package com.xdp.inv.repository;

import org.junit.jupiter.api.Disabled;

import com.xdp.inv.model.Involve;
import com.xdp.inv.model.Site;
import com.xdp.inv.model.Warehouse;
import com.xdp.inv.model.WarehouseLocation;
import com.xdp.scm_inv.sdk.dto.WarehouseDTO;
import com.xdp.scm_inv.sdk.dto.WarehouseReferenceDTO;
import jakarta.persistence.EntityManager;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.autoconfigure.EnableAutoConfiguration;
import org.springframework.boot.data.jpa.test.autoconfigure.DataJpaTest;
import org.springframework.boot.jdbc.test.autoconfigure.AutoConfigureTestDatabase;
import org.springframework.boot.persistence.autoconfigure.EntityScan;
import org.springframework.boot.SpringBootConfiguration;
import org.springframework.context.annotation.ComponentScan;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.FilterType;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.jpa.repository.config.EnableJpaRepositories;
import org.springframework.test.context.TestPropertySource;

import java.util.List;
import java.util.Set;
import java.util.stream.Collectors;

import static org.assertj.core.api.Assertions.assertThat;

@DataJpaTest
@AutoConfigureTestDatabase(replace = AutoConfigureTestDatabase.Replace.NONE)
@TestPropertySource(properties = {
        "spring.datasource.url=jdbc:h2:mem:site_warehouse_location;MODE=PostgreSQL;DATABASE_TO_LOWER=TRUE;INIT=CREATE SCHEMA IF NOT EXISTS scm_inv_service",
        "spring.datasource.driver-class-name=org.h2.Driver",
        "spring.datasource.username=sa",
        "spring.datasource.password=",
        "spring.jpa.hibernate.ddl-auto=create-only",
        "spring.flyway.enabled=false"
})
@Disabled("Khong chay test DB trong RAM; can thiet ke lai voi DB test rieng truoc khi bat lai")
class WarehouseReferenceJpaTest {

    @Configuration(proxyBeanMethods = false)
    @SpringBootConfiguration
    @EnableAutoConfiguration
    @EntityScan(basePackages = "com.xdp.inv")
    @EnableJpaRepositories(
            basePackages = "com.xdp.inv.repository",
            includeFilters = @ComponentScan.Filter(
                    type = FilterType.ASSIGNABLE_TYPE,
                    classes = WarehouseRepo.class
            ),
            excludeFilters = @ComponentScan.Filter(
                    type = FilterType.REGEX,
                    pattern = "com\\.xdp\\.inv\\.repository\\.(?!WarehouseRepo).*"
            )
    )
    static class TestApplication {
    }

    @Autowired EntityManager entityManager;
    @Autowired WarehouseRepo repo;

    @Test
    void resolveJoinsAllNamesAndAppliesTenantSiteAndRoleFilters() {
        site(10L, 1L, "SITE-GROUP", "Group Site", "READ_GROUP");
        site(11L, 1L, "SITE-OWN", "Own Site", "READ_ONLY");
        site(12L, 2L, "OTHER-TENANT", "Other Tenant", "READ_GROUP");
        warehouse(20L, 1L, 10L, "WH-GROUP", "Group Warehouse", "creator");
        warehouse(21L, 1L, 11L, "WH-HIDDEN", "Hidden Warehouse", "other");
        warehouse(22L, 1L, 11L, "WH-OWN", "Own Warehouse", "reader");
        warehouse(23L, 2L, 12L, "WH-OTHER", "Other Warehouse", "reader");
        location(30L, 1L, 20L, "BIN-GROUP", "Group Bin");
        location(31L, 1L, 21L, "BIN-HIDDEN", "Hidden Bin");
        location(32L, 1L, 22L, "BIN-OWN", "Own Bin");
        location(33L, 2L, 23L, "BIN-OTHER", "Other Bin");
        location(34L, 1L, 20L, "#", "Sentinel Bin");
        involve(40L, 1L, 10L, "reader", "member");
        involve(41L, 1L, 10L, "creator", "member");
        involve(42L, 1L, 11L, "reader", "member");
        involve(43L, 1L, 10L, "admin", "admin");
        involve(44L, 1L, 11L, "admin", "admin");
        entityManager.flush();
        entityManager.clear();

        List<WarehouseReferenceDTO> unrestricted = resolve(false, Set.of(-1L));
        assertThat(unrestricted).extracting(WarehouseReferenceDTO::locationCode)
                .containsExactly("BIN-GROUP", "BIN-HIDDEN", "BIN-OWN");
        assertThat(unrestricted.getFirst()).satisfies(row -> {
            assertThat(row.siteId()).isEqualTo(10L);
            assertThat(row.siteCode()).isEqualTo("SITE-GROUP");
            assertThat(row.siteName()).isEqualTo("Group Site");
            assertThat(row.warehouseId()).isEqualTo(20L);
            assertThat(row.warehouseCode()).isEqualTo("WH-GROUP");
            assertThat(row.warehouseName()).isEqualTo("Group Warehouse");
            assertThat(row.locationId()).isEqualTo(30L);
            assertThat(row.locationName()).isEqualTo("Group Bin");
        });

        assertThat(resolve(true, Set.of(-1L)))
                .extracting(WarehouseReferenceDTO::locationCode)
                .containsExactly("BIN-GROUP", "BIN-OWN");
        assertThat(repo.findWarehouseSiteLocations(
                1L, "reader", Set.of(-1L),
                Set.of(-1L), Set.of("BIN-OWN"),
                false, PageRequest.of(0, 401)))
                .extracting(WarehouseReferenceDTO::locationCode)
                .containsExactly("BIN-OWN");
        assertThat(repo.findWarehouseSiteLocations(
                1L, "reader", Set.of(11L),
                Set.of(30L), Set.of("#"),
                false, PageRequest.of(0, 401))).isEmpty();
        assertThat(repo.findWarehouseSiteLocations(
                1L, "reader", Set.of(-1L),
                Set.of(30L), Set.of("BIN-OWN"),
                false, PageRequest.of(0, 401)))
                .extracting(WarehouseReferenceDTO::locationCode)
                .containsExactly("BIN-GROUP", "BIN-OWN");
        List<WarehouseReferenceDTO> warehouseReferences = repo.findWarehouseReferences(
                1L, "reader", Set.of(-1L),
                Set.of(20L, 21L, 22L, 23L),
                Set.of("#"), true, PageRequest.of(0, 401));
        assertThat(warehouseReferences)
                .extracting(WarehouseReferenceDTO::locationCode)
                .containsExactly("WH-GROUP", "WH-OWN");
        assertThat(warehouseReferences.getFirst().locationId())
                .isEqualTo(warehouseReferences.getFirst().warehouseId());

        assertThat(repo.findWarehouseReferences(
                1L, "reader", Set.of(-1L),
                Set.of(-1L), Set.of("WH-GROUP"),
                false, PageRequest.of(0, 401)))
                .extracting(WarehouseReferenceDTO::locationCode)
                .containsExactly("WH-GROUP");
        assertThat(resolve(false, Set.of(10L)))
                .extracting(WarehouseReferenceDTO::locationCode)
                .containsExactly("BIN-GROUP");

        for (String userId : List.of("admin", "reader", "creator", "stranger")) {
            assertRoleMatchesExistingWarehouseSearch(userId);
        }
    }

    private void assertRoleMatchesExistingWarehouseSearch(String userId) {
        Set<Long> allowedWarehouseIds = repo.searchBySiteReferencesWithRole(
                        1L, userId, Set.of(-1L), Set.of("#"), "#", -1, PageRequest.of(0, 401))
                .getContent().stream().map(WarehouseDTO::getId).collect(Collectors.toSet());
        Set<Long> locationWarehouseIds = repo.findWarehouseSiteLocations(
                        1L, userId, Set.of(-1L),
                        Set.of(30L, 31L, 32L, 33L), Set.of("#"),
                        true, PageRequest.of(0, 401))
                .stream().map(WarehouseReferenceDTO::warehouseId).collect(Collectors.toSet());
        Set<Long> warehouseReferenceIds = repo.findWarehouseReferences(
                        1L, userId, Set.of(-1L),
                        Set.of(20L, 21L, 22L, 23L), Set.of("#"),
                        true, PageRequest.of(0, 401))
                .stream().map(WarehouseReferenceDTO::warehouseId).collect(Collectors.toSet());

        assertThat(locationWarehouseIds).as("location rows for %s", userId).isEqualTo(allowedWarehouseIds);
        assertThat(warehouseReferenceIds).as("warehouse rows for %s", userId).isEqualTo(allowedWarehouseIds);
    }
    private List<WarehouseReferenceDTO> resolve(boolean permission, Set<Long> siteIds) {
        return repo.findWarehouseSiteLocations(1L, "reader", siteIds,
                Set.of(30L, 31L, 32L, 33L),
                Set.of("#"), permission, PageRequest.of(0, 401));
    }

    private void site(Long id, Long companyId, String code, String name, String permission) {
        entityManager.persist(Site.builder().id(id).companyId(companyId)
                .code(code).name(name).permission(permission).status(1).build());
    }

    private void warehouse(Long id, Long companyId, Long siteId, String code, String name, String creator) {
        entityManager.persist(Warehouse.builder().id(id).companyId(companyId)
                .siteId(siteId).code(code).name(name).createBy(creator).status(1).build());
    }

    private void location(Long id, Long companyId, Long warehouseId, String code, String name) {
        entityManager.persist(WarehouseLocation.builder().id(id).companyId(companyId)
                .warehouseId(warehouseId).code(code).name(name).status(1).build());
    }

    private void involve(Long id, Long companyId, Long siteId, String userId, String role) {
        entityManager.persist(Involve.builder().id(id).companyId(companyId)
                .entity("Site").entityId(siteId).involveId(userId).role(role).build());
    }
}